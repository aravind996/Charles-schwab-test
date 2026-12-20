package demo;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.mock.web.*;
import org.springframework.web.servlet.HandlerMapping;

class ChangeTest {
    @TempDir Path dir;
    @Test void releaseUsesGeneratedCode()throws Exception{
        var f=new Flow(dir,null);
        var id=f.plan("Allow only example.org",null);
        f.act(id,"approve");f.act(id,"release");
        var accepts=f.current().getMethod("accepts",String.class);
        assertEquals(true,accepts.invoke(null,"https://example.org"));
        assertEquals(false,accepts.invoke(null,"https://example.org.evil.test"));
        String b=f.plan("Expire in 3 days",null);
        f.act(b,"approve");f.act(b,"release");
        assertEquals(3,f.current().getField("DAYS").get(null));
        assertEquals(false,f.current().getMethod("accepts",String.class).invoke(null,"https://example.com"));
    }
    @Test void editedEvidenceCannotShip()throws Exception{
        var f=new Flow(dir,null);
        var id=f.plan("7 days",null);
        f.act(id,"approve");
        Files.writeString(f.dir(id).resolve("README.md"),"changed");
        assertThrows(IllegalStateException.class,()->f.act(id,"release"));
        assertEquals("",f.active());
    }
    @Test void stalePlanRegenerates()throws Exception{
        var f=new Flow(dir,null);
        var id=f.plan("7 days",null);
        var stale=f.plan("Allow only example.org",null);
        f.act(id,"approve");f.act(id,"release");
        f.act(stale,"approve");
        String next=f.view(stale).get("replacement");
        assertEquals("DESIGN",f.view(next).get("state"));
        assertTrue(f.view(next).get("plan").contains("7 days"));
    }
    @Test void auditEditBlocksApproval()throws Exception{
        var f=new Flow(dir,null);
        var id=f.plan("7 days",null);
        Files.writeString(f.dir(id).resolve("history"),"edited");
        assertThrows(IllegalStateException.class,()->f.act(id,"approve"));
    }
    @Test void enforceReviewer()throws Exception{
        String a="a".repeat(32),b="b".repeat(32);
        var gate=new Governance(a,b);
        for(String key:new String[]{"",a,b}){
            var req=new MockHttpServletRequest("POST","/runs/1/release");
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,"/runs/{id}/{action}");
            req.addHeader("Authorization","Bearer "+key);
            var response=new MockHttpServletResponse();
            assertEquals(key.equals(b),gate.preHandle(req,response,null));
            assertEquals(key.equals(b)?200:key.isEmpty()?401:403,response.getStatus());
        }
    }
    @Test void retryAndRecovery()throws Exception{
        var f=new Flow(dir,null){
            void run(Path d,String stage)throws Exception{
                if(stage.equals("generate"))throw new java.io.IOException("injected fault");
                super.run(d,stage);
            }
        };
        String failed=f.plan("7 days",null);
        assertThrows(Exception.class,()->f.act(failed,"approve"));
        assertEquals("STOPPED",f.view(failed).get("state"));
        var restored=new Flow(dir,null);
        String id=restored.plan("7 days",failed);
        restored.act(id,"approve");restored.act(id,"release");
        assertEquals(1L,restored.metrics().get("retries"));
        assertTrue(restored.metrics().containsKey("mttrMs"));
    }
}
