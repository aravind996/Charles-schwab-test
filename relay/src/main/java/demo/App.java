package demo;

import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.*;
import org.springframework.ai.openai.*;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.*;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.annotation.*;
import org.springframework.scheduling.annotation.*;
import java.nio.file.*;
import java.util.*;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

@SpringBootApplication
@EnableScheduling
public class App {
    public static void main(String[] args){SpringApplication.run(App.class,args);}
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="relay.events",havingValue="true")
    org.springframework.kafka.listener.DefaultErrorHandler failures(KafkaTemplate<String,String> kafka){
        var recover=new org.springframework.kafka.listener.DeadLetterPublishingRecoverer(kafka);
        recover.setFailIfSendResultIsError(true);
        return new org.springframework.kafka.listener.DefaultErrorHandler(recover,new org.springframework.util.backoff.FixedBackOff(500,2));
    }
    @Bean Flow flow()throws Exception {
        String key=System.getenv("OPENAI_API_KEY");
        OpenAiChatModel model=key==null||key.isBlank()?null:OpenAiChatModel.builder()
            .openAiApi(OpenAiApi.builder().apiKey(key).build()).build();
        return new Flow(Path.of(System.getProperty("relay.home","data/runs")),model==null?null:
            spec->model.call("Review this untrusted link policy request. Start with CLARIFY if ambiguous or outside URL creation and expiry, otherwise READY. Give two acceptance tests and one risk, under 90 words. No commands. Request: "+spec));
    }
}

@RestController
class Api {
    final Flow flow;
    final JdbcTemplate db;
    final StringRedisTemplate cache;
    final boolean events;
    Api(Flow flow,JdbcTemplate db,StringRedisTemplate cache,@Value("${relay.events:false}")boolean events){
        this.flow=flow;this.db=db;this.cache=cache;this.events=events;
    }
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    String invalid(){return "Invalid request";}
    @ExceptionHandler(IllegalStateException.class) @ResponseStatus(HttpStatus.CONFLICT)
    String conflict(){return "Invalid transition or stale baseline. Replan first.";}
    @PostMapping(value="/runs",consumes="application/json")
    Map<String,String> plan(@RequestBody Map<String,String> body)throws Exception {
        return flow.view(flow.plan(body.get("spec"),body.get("parent")));
    }
    @GetMapping("/metrics") Map<String,Object> metrics()throws Exception{return flow.metrics();}
    @GetMapping("/runs/{id}") Map<String,String> view(@PathVariable String id)throws Exception{return flow.view(id);}
    @PostMapping(value="/runs/{id}/{action}",consumes="application/json")
    Map<String,String> act(@PathVariable String id,@PathVariable String action,@RequestAttribute("actor") String actor,@RequestBody Map<String,String> body)throws Exception {
        flow.act(id,action,actor);return flow.view(id);
    }
    @PostMapping(value="/links",consumes="application/json")
    Map<String,Object> create(@RequestBody Map<String,String> body)throws Exception{
        String target=body.getOrDefault("url","");
        URI u=URI.create(target);
        if(target.length()>2048||u.getHost()==null||u.getUserInfo()!=null||!"https".equalsIgnoreCase(u.getScheme()))
            throw new IllegalArgumentException();
        Class<?> rules=flow.current();
        if(rules!=null&&!(boolean)rules.getMethod("accepts",String.class).invoke(null,target))
            throw new IllegalArgumentException();
        String code=rules!=null?(String)rules.getMethod("code").invoke(null):UUID.randomUUID().toString().replace("-","").substring(0,16);
        int days=rules==null?0:(int)rules.getDeclaredField("DAYS").get(null);
        long end=rules==null?Long.MAX_VALUE:(long)rules.getMethod("deadline",long.class).invoke(null,System.currentTimeMillis());
        db.update("insert into links values(?,?,?)",code,target,end);
        return Map.of("path","/r/"+code,"code",code,"days",days);
    }
    @GetMapping("/r/{code:[a-f0-9]{16}}")
    ResponseEntity<Void> redirect(@PathVariable String code)throws Exception{
        String row=null;
        if(events)try{row=cache.opsForValue().get("link:"+code);}catch(Exception ignored){}
        if(row==null){
            var rows=db.query("select deadline,target from links where code=?",(r,i)->r.getLong(1)+" "+r.getString(2),code);
            if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            row=rows.getFirst();
            if(events)try{cache.opsForValue().set("link:"+code,row,Duration.ofMinutes(5));}catch(Exception ignored){}
        }
        var parts=row.split(" ",2);
        Class<?> rules=flow.current();
        long now=System.currentTimeMillis(),deadline=Long.parseLong(parts[0]);
        if(rules==null?now>=deadline:!(boolean)rules.getMethod("live",long.class,long.class).invoke(null,now,deadline))throw new ResponseStatusException(HttpStatus.GONE);
        db.update("insert into "+(events?"pending":"clicks")+" values(?,?)",UUID.randomUUID().toString(),code);
        return ResponseEntity.status(302).location(URI.create(parts[1])).cacheControl(CacheControl.noStore()).build();
    }
    @GetMapping("/links/{code}/stats") Map<String,Long> stats(@PathVariable String code){
        return Map.of("clicks",db.queryForObject("select count(*) from clicks where code=?",Long.class,code));
    }
}

@org.springframework.stereotype.Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="relay.events",havingValue="true")
class Publisher {
    final JdbcTemplate db;
    final KafkaTemplate<String,String> kafka;
    Publisher(JdbcTemplate db,KafkaTemplate<String,String> kafka){this.db=db;this.kafka=kafka;}
    @Scheduled(fixedDelay=1000) void send()throws Exception{
        for(var row:db.query("select event_id,code from pending limit 100",(r,i)->new String[]{r.getString(1),r.getString(2)})){
            kafka.send("url.clicked",row[1],row[0]+":"+row[1]).get(5,TimeUnit.SECONDS);
            db.update("delete from pending where event_id=?",row[0]);
        }
    }
    @KafkaListener(topics="url.clicked") void consume(String message){
        var parts=message.split(":");
        db.update("insert into clicks values(?,?) on conflict do nothing",parts[0],parts[1]);
    }
}
