package demo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:test"})
@AutoConfigureMockMvc
class AppTest {
    @Autowired MockMvc web;
    @Autowired JdbcTemplate db;
    @TempDir Path tmp;
    @Test void lifecycle()throws Exception{
        Flow f=new Flow(tmp,null);
        String id=f.plan("Build URL shortener",null);
        assertThrows(IllegalStateException.class,()->f.act(id,"release"));
        f.act(id,"approve"); f.act(id,"release");
        String next=f.plan("expire in 7 days",null);
        f.act(next,"approve");f.act(next,"release");
        assertEquals(7,new Flow(tmp,null).limit());
        f.act(next,"rollback");assertEquals(0,f.limit());
    }
    @Test void ambiguity()throws Exception{
        Flow f=new Flow(tmp,s->{throw new RuntimeException();});
        String id=f.plan("Make it secure",null);
        assertEquals("CLARIFY",f.view(id).get("state"));
        assertThrows(IllegalStateException.class,()->f.act(id,"approve"));
        String revised=f.plan("30 days",id);
        assertEquals("DESIGN",f.view(revised).get("state"));
        assertEquals("SUPERSEDED",f.view(id).get("state"));
    }
    @Test void links()throws Exception{
        web.perform(post("/links").contentType("application/json").content("{\"url\":\"https://example.org\"}")).andExpect(status().isOk());
        String code=db.queryForObject("select code from links",String.class);
        web.perform(get("/r/"+code)).andExpect(status().isFound()).andExpect(header().string("Location","https://example.org"));
        web.perform(get("/links/"+code+"/stats")).andExpect(jsonPath("$.clicks").value(1));
        db.update("update links set deadline=0");
        web.perform(get("/r/"+code)).andExpect(status().isGone());
    }
    @Test void insecure()throws Exception{
        web.perform(post("/links").contentType("application/json").content("{\"url\":\"javascript:alert(1)\"}")).andExpect(status().isBadRequest());
    }
    @Test void assets()throws Exception{
        web.perform(get("/webjars/react-dom/18.3.1/umd/react-dom.production.min.js")).andExpect(status().isOk());
    }
}
