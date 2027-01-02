package exchange;

import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.datasource.url=${TEST_URL:jdbc:h2:mem:test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE}",
    "spring.datasource.username=${TEST_USER:sa}","spring.datasource.password=${TEST_PASSWORD:}"})
class ExchangeTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    final ObjectMapper json = new ObjectMapper();
    static final String BOOK = """
        {"title":"Effective Java","author":"Bloch","subject":"Computing","quality":"Good","details":"Third edition"}
        """;
    static final String OFFER = "{\"message\":\"Swap for SQL?\"}";
    static final String ACCEPT = "{\"action\":\"accept\",\"pickup\":\"Library at noon\"}";

    class Student {
        final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf;
        Student(String name) throws Exception {
            csrf = get("session").get("csrf").asString();
            if(name==null)return;
            call("POST","register","{\"username\":\""+name+"\",\"password\":\"justForTests12\"}",201);
            call("POST","login","username="+name+"&password=justForTests12",204);
            var session = get("session");
            csrf = session.get("csrf").asString();
            assertEquals(name,session.get("handle").asString());
        }
        HttpResponse<String> send(String method,String path,String body) throws Exception {
            var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/"+path))
                .header("Content-Type",path.equals("login")?"application/x-www-form-urlencoded":"application/json")
                .method(method,HttpRequest.BodyPublishers.ofString(body));
            if(csrf!=null)req.header("X-CSRF-TOKEN",csrf);
            return client.send(req.build(),HttpResponse.BodyHandlers.ofString());
        }
        String call(String method,String path,String body,int expected) throws Exception {
            var r=send(method,path,body);
            assertEquals(expected,r.statusCode(),path+" "+r.body());
            return r.body();
        }
        JsonNode get(String path) throws Exception {return json.readTree(call("GET",path,"",200));}
        String list() throws Exception {
            call("POST","books",BOOK,201);
            return "books/"+get("desk").get("books").get(0).get("id");
        }
        String offer(String book) throws Exception {
            call("POST",book+"/requests",OFFER,201);
            return "requests/"+get("desk").get("requests").get(0).get("id");
        }
    }

    @Test void accessAndValidation() throws Exception {
        var anon=new Student(null);
        anon.call("GET","desk","",401);
        anon.call("POST","register","{}",400);
        anon.call("POST","login","username=bad&password=bad",401);
        var a=new Student("alex");
        a.call("POST","register","{\"username\":\"Alex\",\"password\":\"duplicate12\"}",409);
        a.call("POST","books",BOOK.replace("Good","Broken"),400);
        var token=a.csrf;
        a.csrf=null;
        a.call("POST","books",BOOK,403);
        a.csrf=token;
        a.call("POST","logout","",204);
        a.call("GET","desk","",401);
    }

    @Test void searchEditAndDelete() throws Exception {
        var a=new Student("bookworm");
        var b=new Student("other");
        String path=a.list();
        b.call("DELETE",path,"",403);
        b.call("PUT",path,BOOK,403);
        a.call("PUT",path,BOOK.replace("Effective Java","Refactoring"),200);
        assertEquals(1,a.get("books?q=FACTOR&subject=Computing").size());
        assertEquals(0,b.get("books?q=FACTOR&subject=Arts").size());
        a.call("DELETE",path,"",200);
        a.call("DELETE",path,"",404);
    }

    @Test void conditionCombinesWithSearchAndSubject() throws Exception {
        var seller=new Student("conditionowner");
        var visitor=new Student(null);
        String title=BOOK.replace("Effective Java","Condition Study");
        for (String quality : List.of("Fair","Good","Like new"))
            seller.call("POST","books",title.replace("Good",quality),201);
        String query="books?q=coNDiTion&subject=Computing";
        assertEquals(3,visitor.get(query).size());
        var result=visitor.get(query+"&quality=Like%20new");
        assertEquals(1,result.size());
        assertEquals("Like new",result.get(0).get("quality").asString());
        assertEquals(0,visitor.get("books?q=condition&subject=Arts&quality=Fair").size());
        assertEquals(0,visitor.get("books?q=missingtitle&quality=Good").size());
        visitor.call("GET","books?quality=Damaged","",400);
    }

    @Test void cancellationReopensBook() throws Exception {
        var a=new Student("owner");
        var b=new Student("reader");
        var c=new Student("outsider");
        String book=a.list();
        a.call("POST",book+"/requests",OFFER,403);
        String r=b.offer(book);
        b.call("POST",book+"/requests",OFFER,409);
        a.call("DELETE",book,"",409);
        b.call("PATCH",r,ACCEPT,403);
        a.call("PATCH",r,"{\"action\":\"accept\"}",400);
        a.call("PATCH",r,ACCEPT,200);
        assertFalse(c.get("desk").toString().contains("Library"));
        assertTrue(b.get("desk").toString().contains("Library"));
        c.call("POST",book+"/requests",OFFER,409);
        b.call("PATCH",r,"{\"action\":\"cancel\"}",200);
        a.call("PATCH",c.offer(book),"{\"action\":\"decline\"}",200);
        a.call("DELETE",book,"",200);
    }

    @Test void exactlyOneApprovalWins() throws Exception {
        var owner=new Student("host");
        String book=owner.list();
        String x=new Student("first").offer(book);
        String y=new Student("second").offer(book);
        var gate=new CyclicBarrier(2);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var results=List.of(x,y).stream().map(path->pool.submit(()->{
                gate.await(5,TimeUnit.SECONDS);
                return owner.send("PATCH",path,ACCEPT).statusCode();
            })).toList();
            int left=results.get(0).get(), right=results.get(1).get();
            assertEquals(Set.of(200,409),Set.of(left,right));
            assertTrue(owner.get("desk").toString().contains("Declined"));
            String winner=left==200?x:y;
            owner.call("PATCH",winner,"{\"action\":\"complete\"}",200);
            owner.call("PATCH",winner,"{\"action\":\"cancel\"}",409);
            assertTrue(owner.get("desk").toString().contains("Exchanged"));
        }
    }
}
