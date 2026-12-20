package demo;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;
import javax.tools.ToolProvider;
import java.net.URLClassLoader;
import java.io.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import static java.nio.file.StandardOpenOption.*;

public class Flow {
    public static void main(String[] args)throws Exception {
        Flow f=new Flow(Files.createTempDirectory("relay-demo"),null);
        String a=f.plan("Build URL shortener",null);
        f.act(a,"approve");f.act(a,"release");
        String b=f.plan("Expire in 7 days",null);
        f.act(b,"approve");f.act(b,"release");
        if(f.limit()!=7)throw new AssertionError();
        f.act(b,"rollback");
        String c=f.plan("Make links more secure",null);
        System.out.println(f.view(c));
        System.out.println(f.metrics());
        System.out.println("Artifacts in "+f.root);
    }
    public synchronized Map<String,Object> metrics()throws IOException {
        long recovered=0,repairTime=0; long released=0, stopped=0, retries=0, rollbacks=0, elapsed=0, recovery=0;
        try(var paths=Files.list(root)){
            for(Path d:paths.filter(Files::isDirectory).toList()){
                long start=0, release=0;
                for(String row:read(d.resolve("history")).lines().toList()){
                    var pair=row.split(" ",2);
                    long now=Long.parseLong(pair[0]);
                    if(start==0)start=now;
                    if(pair[1].startsWith("retry "))retries++;
                    switch(pair[1]){
                        case "RELEASED" -> {
                            String parent=read(d.resolve("parent"));
                            if(!parent.isBlank()){
                                String failure=read(dir(parent).resolve("failure"));
                                if(!failure.isBlank()){recovered++;repairTime+=now-Long.parseLong(failure);}
                            }
                            released++;elapsed+=now-start;release=now;}
                        case "STOPPED" -> stopped++;
                        case "ROLLED_BACK" -> {rollbacks++;recovery+=now-release;}
                    }
                }
            }
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("releases",released);out.put("stops",stopped);out.put("retries",retries);out.put("rollbacks",rollbacks);
        if(released+stopped>0)out.put("releaseFraction",(double)released/(released+stopped));
        if(released>0)out.put("meanRequestToReleaseMs",elapsed/released);
        if(rollbacks>0)out.put("meanReleaseToRollbackMs",recovery/rollbacks);
        out.put("recoveredFailures",recovered);
        if(recovered>0)out.put("mttrMs",repairTime/recovered);
        if(released>0)out.put("rollbackFraction",(double)rollbacks/released);
        if(released+stopped>0)out.put("retriesPerOutcome",(double)retries/(released+stopped));
        return out;
    }
    final Path root;
    final Function<String,String> advisor;
    public Flow(Path root, Function<String,String> advisor) throws IOException {
        this.root=Files.createDirectories(root);
        this.advisor=advisor;
        try(var dirs=Files.list(root)){
            for(Path d:dirs.filter(Files::isDirectory).toList()){
                if(read(d.resolve("state")).equals("RUNNING")){
                    save(d.resolve("failure"),""+System.currentTimeMillis());log(d,"interrupted by restart");
                    state(d,"STOPPED");
                }
            }
        }
    }
    static final Map<String,List<String>> graph=Map.of(
        "inspect",List.of(),"generate", List.of("inspect"), "test",List.of("generate"),
        "policy",List.of("generate"),"docs",List.of("generate"),
        "review",List.of("test","policy","docs"));
    String signature(Path d)throws IOException{
        String key=System.getenv("RELAY_AUDIT_KEY");
        String data=d.getFileName()+"|"+seal(d,"history","state","design","proof");
        if(key==null||key.isBlank())return digest(data);
        try{
            var mac=javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    void verify(Path d)throws IOException{
        if(!signature(d).equals(read(d.resolve("signature")))||!design(d).equals(read(d.resolve("design"))))
            throw new IllegalStateException("Audit integrity check failed");
    }
    private final Object journal=new Object();
    private void log(Path d,String msg) throws IOException {
        synchronized(journal){Files.writeString(d.resolve("history"),System.currentTimeMillis()+" "+msg.replaceAll("[\\r\\n]"," ")+"\n",CREATE,APPEND);}
    }
    static String read(Path p) throws IOException {return Files.exists(p)?Files.readString(p):"";}
    static void save(Path p,String text) throws IOException {
        var tmp=Files.createTempFile(p.getParent(),"write",null);
        Files.writeString(tmp,text);
        Files.move(tmp,p,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    Path dir(String id){return root.resolve(UUID.fromString(id).toString());}
    String active() throws IOException {return read(root.resolve("active"));}
    static String digest(String input){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    static String seal(Path d,String... files)throws IOException{
        StringBuilder b=new StringBuilder();
        for(String f:files)b.append(digest(read(d.resolve(f))));
        return digest(b.toString());
    }
    static String design(Path d)throws IOException{return seal(d,"spec","plan","base","ttl","host","parent");}
    static String evidence(Path d)throws IOException{return seal(d,"design","LinkRules.java","Check.java","README.md","impact","diff");}
    static String host(Path d)throws IOException{return read(d.resolve("host"));}
    private String loaded="";
    private Class<?> rules;
    public synchronized Class<?> current()throws Exception{
        String id=active();
        if(id.isEmpty())return null;
        if(!id.equals(loaded)){
            Path d=dir(id);
            verify(d);validate(d);
            if(!evidence(d).equals(read(d.resolve("proof"))))throw new IllegalStateException("Evidence changed");
            rules=compile(d);loaded=id;
        }
        return rules;
    }
    public int limit() throws IOException {
        String id=active();
        return id.isEmpty()?0:Integer.parseInt(read(dir(id).resolve("ttl")));
    }
    public synchronized String plan(String spec,String parent) throws IOException {
        if(spec==null||spec.isBlank()||spec.length()>800) throw new IllegalArgumentException();
        String base=active();
        if(parent!=null&&!parent.isBlank()) {
            Path old=dir(parent);verify(old);
            if(!Set.of("DESIGN","CLARIFY","REVIEW","STOPPED").contains(read(old.resolve("state")))) throw new IllegalStateException();
            
        }
        String id=UUID.randomUUID().toString();
        Path d=Files.createDirectory(dir(id));
        save(d.resolve("base"),base);save(d.resolve("parent"),parent==null?"":parent);
        save(d.resolve("spec"),spec);
        log(d,"actor=author request parent="+parent+" base="+base);
        var matcher=java.util.regex.Pattern.compile("(?i)\\b(\\d+) days?\\b").matcher(spec);
        boolean known=matcher.find();
        int days=known?Integer.parseInt(matcher.group(1)):limit();
        var domain=java.util.regex.Pattern.compile("(?i)only ([a-z0-9.-]+[a-z])(?:\\s|$)").matcher(spec);
        boolean restrict=domain.find();
        String host=restrict?domain.group(1).toLowerCase(Locale.ROOT):base.isEmpty()?"":host(dir(base));
        boolean invalid=restrict&&!validHost(host);
        if(invalid)host="";
        save(d.resolve("host"),host);
        boolean create=spec.toLowerCase(Locale.ROOT).contains("shortener")&&base.isEmpty();
        boolean unclear=invalid||(!known&&!create&&!restrict)||days>365||known&&days<1||matcher.find()||domain.find()
            ||spec.matches("(?is).*(?:more secure|faster|improve performance|disable|remove|delete|never expire).*");
        String advice="Local planner. Review redirect safety, expiry boundaries and compatibility.";
        if(advisor!=null) try {advice=CompletableFuture.supplyAsync(()->advisor.apply(spec)).get(15,TimeUnit.SECONDS);log(d,"AI analysis");
            if(!advice.stripLeading().startsWith("READY"))unclear=true;}
        catch(Exception e){log(d,"advisor unavailable, local fallback");}
        save(d.resolve("ttl"),""+days);
        save(d.resolve("plan"),(unclear?"Specify lifetime (1–365 days) or an exact host using “only example.org”.":
            (base.isEmpty()?"Create link rules":"Modify active LinkRules "+base)+
            ". Allowed host "+(host.isEmpty()?"any HTTPS host":host)+". Max lifetime "+days+" days (0 = unlimited). Apply to new links only. Preserve GET redirect and stored deadlines.\n"+graph)+"\n"+advice);
        save(d.resolve("design"),design(d));
        if(parent!=null&&!parent.isBlank())state(dir(parent),"SUPERSEDED");
        state(d,unclear?"CLARIFY":"DESIGN");
        return id;
    }
    void state(Path d,String s)throws IOException {log(d,s);save(d.resolve("state"),s);save(d.resolve("signature"),signature(d));}
    public void act(String id,String action)throws Exception {act(id,action,"local");}
    public synchronized void act(String id,String action,String actor)throws Exception {
        Path d=dir(id);
        String s=read(d.resolve("state"));
        verify(d);
        if(!Set.of("approve","reject","rollback","release").contains(action))throw new IllegalArgumentException();
        log(d,"actor="+actor+" requested "+action);
        save(d.resolve("signature"),signature(d));
        if(!design(d).equals(read(d.resolve("design"))))throw new IllegalStateException("Plan changed");
        if(action.equals("reject")&&Set.of("DESIGN","REVIEW","CLARIFY").contains(s)){state(d,"STOPPED");return;}
        if(action.equals("rollback")&&active().equals(id)){
            String prior=read(d.resolve("base"));
            if(!prior.isEmpty()){verify(dir(prior));validate(dir(prior));}
            save(root.resolve("active"),read(d.resolve("base")));
            state(d,"ROLLED_BACK");return;
        }
        if(!read(d.resolve("base")).equals(active())){
            if(Set.of("DESIGN","REVIEW").contains(s)){
                String replacement=plan(read(d.resolve("spec")),id);
                save(d.resolve("replacement"),replacement);
                return;
            }
            throw new IllegalStateException("Stale baseline");
        }
        if(action.equals("release")&&s.equals("REVIEW")){
            validate(d);
            if(!evidence(d).equals(read(d.resolve("proof"))))throw new IllegalStateException();
            compile(d);
            save(root.resolve("active"),id);state(d,"RELEASED");return;
        }
        if(!action.equals("approve")||!s.equals("DESIGN"))throw new IllegalStateException();
        state(d,"RUNNING");
        Set<String> done=new HashSet<>();
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            while(done.size()<graph.size()){
                var ready=graph.keySet().stream().filter(k->!done.contains(k)&&done.containsAll(graph.get(k))).toList();
                if(ready.isEmpty())throw new IllegalStateException();
                var jobs=ready.stream().map(k->pool.submit(()->{
                    for(int i=0;;i++)try{
                        log(d,"start "+k);run(d,k);log(d,"pass "+k);return true;
                    }catch(IOException e){if(i==1)throw e;log(d,"retry "+k);}
                })).toList();
                for(var job:jobs)job.get(30,TimeUnit.SECONDS);
                done.addAll(ready);
            }
            save(d.resolve("proof"),evidence(d));log(d,"sha256 "+evidence(d));state(d,"REVIEW");
        }catch(Exception e){save(d.resolve("failure"),""+System.currentTimeMillis());log(d,"failed "+e.getClass().getSimpleName());state(d,"STOPPED");throw e;}
    }
    int days(Path d)throws IOException{return Integer.parseInt(read(d.resolve("ttl")));}
    static boolean validHost(String h){
        return h.length()<=253&&h.matches("([a-z0-9][a-z0-9-]{0,62}\\.)+[a-z]{2,63}");
    }
    static String source(int n,String h){return """
        import java.net.URI;
        import java.util.UUID;
        public final class LinkRules {
            public static final int DAYS = %d;
            static final String HOST = "%s";
            public static String code(){
                return UUID.randomUUID().toString().replace("-","").substring(0,16);
            }
            public static boolean accepts(String url){
                URI u=URI.create(url);
                return url.length()<=2048 && u.getHost()!=null && u.getUserInfo()==null
                    && "https".equalsIgnoreCase(u.getScheme())
                    && (HOST.isEmpty() || HOST.equalsIgnoreCase(u.getHost()));
            }
            public static long deadline(long now) {
                return DAYS == 0 ? Long.MAX_VALUE : Math.addExact(now,DAYS * 86400000L);
            }
            public static boolean live(long now,long deadline){return now<deadline;}
        }
        """.formatted(n,h);}
    String tests(int n,String h){return """
        public class Check {
            public static void main(String[] args){
                long end=LinkRules.deadline(1000);
                if(end!=%dL || !LinkRules.live(end-1,end) || LinkRules.live(end,end)
                   || !LinkRules.code().matches("[a-f0-9]{16}")
                   || !LinkRules.accepts("https://%s/path")
                   || LinkRules.accepts("http://example.org")
                   || LinkRules.accepts("https://user@example.org")
                   || LinkRules.accepts("https://%s.invalid")!=%s)
                    throw new AssertionError();
            }
        }
        """.formatted(n==0?Long.MAX_VALUE:1000+java.time.Duration.ofDays(n).toMillis(),
                h.isEmpty()?"example.org":h,h.isEmpty()?"example":h,h.isEmpty());}
    void validate(Path d)throws Exception{
        int n=days(d);String h=host(d);
        if(n<0||n>365||!h.isEmpty()&&!validHost(h)||!read(d.resolve("LinkRules.java")).equals(source(n,h))
            ||!read(d.resolve("Check.java")).equals(tests(n,h)))throw new IllegalStateException("Unapproved source");
    }
    Class<?> compile(Path d)throws Exception{
        validate(d);
        Path tmp=Files.createTempDirectory("relay-build");
        try{
            Path impl=tmp.resolve("LinkRules.java"),check=tmp.resolve("Check.java");
            save(impl,source(days(d),host(d)));save(check,tests(days(d),host(d)));
            if(ToolProvider.getSystemJavaCompiler().run(null,null,null,"-proc:none","-classpath",tmp.toString(),impl.toString(),check.toString())!=0)
                throw new IllegalStateException("Compilation failed");
            var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-Xmx64m","-cp",tmp.toString(),"Check");
            builder.directory(tmp.toFile());builder.environment().clear();
            var process=builder.start();
            try{
                if(!process.waitFor(8,TimeUnit.SECONDS)||process.exitValue()!=0)throw new IllegalStateException("Checks failed");
            }finally{process.destroyForcibly();}
            try(var loader=new URLClassLoader(new java.net.URL[]{tmp.toUri().toURL()},ClassLoader.getPlatformClassLoader())){
                return loader.loadClass("LinkRules");
            }
        }finally{
            try(var files=Files.list(tmp)){for(Path p:files.toList())Files.delete(p);}
            Files.delete(tmp);
        }
    }
    void run(Path d,String k)throws Exception {
        int n=days(d);String h=host(d);
        String base=read(d.resolve("base"));
        String old=base.isEmpty()?"":read(dir(base).resolve("LinkRules.java"));
        switch(k){
            case "inspect" -> {
                if(!base.isEmpty()){verify(dir(base));validate(dir(base));}
                String impact=base.isEmpty()?"New link domain module":"Prior source SHA256 "+digest(old)+
                    "\n"+old.lines().filter(l->l.contains("public static")).toList();
                save(d.resolve("impact"),impact+"\nPOST /links calls accepts, code and deadline. GET /r calls live. SQL deadlines and event payloads remain compatible.");
            }
            case "generate" -> {
                String next=source(n,h);
                if(!old.isEmpty()){
                    Path prior=dir(base);
                    next=old.replace("DAYS = "+days(prior)+";","DAYS = "+n+";")
                        .replace("HOST = \""+host(prior)+"\";","HOST = \""+h+"\";");
                }
                save(d.resolve("LinkRules.java"),next);
                save(d.resolve("Check.java"),tests(n,h));
                StringBuilder diff=new StringBuilder();
                for(String l:old.lines().toList())if(!next.lines().toList().contains(l))diff.append("- ").append(l).append("\n");
                for(String l:next.lines().toList())if(!old.lines().toList().contains(l))diff.append("+ ").append(l).append("\n");
                save(d.resolve("diff"),diff.toString());
            }
            case "policy" -> validate(d);
            case "docs" -> save(d.resolve("README.md"),"POST /links accepts HTTPS for "+(h.isEmpty()?"all hosts":h)+" with "+(n==0?"no expiry":n+" days lifetime")+". GET /r/{code} returns 302 or 410 after expiry.");
            case "test" -> compile(d);
            case "review" -> {
                if(!active().equals(base)||read(d.resolve("README.md")).isBlank())throw new IllegalStateException();
                validate(d);
            }
            default -> throw new IllegalArgumentException();
        }
    }
    public synchronized Map<String,String> view(String id)throws IOException {
        Path d=dir(id);
        var out=new LinkedHashMap<String,String>();
        out.put("replacement",read(d.resolve("replacement")));out.put("id",id);out.put("active",active());
        for(String f:List.of("spec","state","plan","impact","diff","proof","LinkRules.java","Check.java","README.md","history"))
            out.put(f,read(d.resolve(f)));
        String base=read(d.resolve("base"));
        if(!base.isEmpty())out.put("previous",read(dir(base).resolve("LinkRules.java")));
        return out;
    }
}
