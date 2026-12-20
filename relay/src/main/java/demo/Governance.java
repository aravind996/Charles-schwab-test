package demo;

import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
class Governance implements WebMvcConfigurer,HandlerInterceptor {
    private final String engineer,reviewer;
    private final AtomicInteger writes=new AtomicInteger();
    private long window;
    Governance(@Value("${relay.engineer:}")String engineer,@Value("${relay.reviewer:}")String reviewer){
        this.engineer=engineer;this.reviewer=reviewer;
        if(!(engineer.isBlank()&&reviewer.isBlank())&&(engineer.strip().length()<24||reviewer.strip().length()<24||engineer.equals(reviewer)))
            throw new IllegalArgumentException("Set two distinct keys of at least 24 characters");
    }
    public void addInterceptors(InterceptorRegistry registry){registry.addInterceptor(this);}
    private boolean matches(String key,String value){
        return MessageDigest.isEqual(("Bearer "+key).getBytes(StandardCharsets.UTF_8),value.getBytes(StandardCharsets.UTF_8));
    }
    synchronized boolean allowed(){
        long minute=System.currentTimeMillis()/60000;
        if(window!=minute){window=minute;writes.set(0);}
        return writes.incrementAndGet()<=120;
    }
    public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler)throws Exception{
        res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("Referrer-Policy","no-referrer");
        res.setHeader("Content-Security-Policy","default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'");
        String route=String.valueOf(req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        boolean post="POST".equals(req.getMethod());
        if(post&&!allowed()){res.sendError(429);return false;}
        String actor="local";
        if(!engineer.isBlank()&&(route.startsWith("/runs")||route.startsWith("/links")||route.equals("/metrics"))){
            String auth=Objects.toString(req.getHeader("Authorization"),"");
            actor=matches(engineer,auth)?"engineer":matches(reviewer,auth)?"reviewer":"";
            if(actor.isEmpty()){res.sendError(401);return false;}
            if(post&&route.startsWith("/runs")&&!actor.equals(route.equals("/runs")?"engineer":"reviewer")){
                res.sendError(403);return false;
            }
        }
        req.setAttribute("actor",actor);
        return true;
    }
}
