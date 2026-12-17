package pt.glsmanagement.security;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import jakarta.servlet.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class OperationFilterTest {
    JdbcTemplate jdbc;
    OperationLedger ledger;
    OperationFilter filter;
    final String key="operation-test-0001";
    @BeforeEach void setup() {
        jdbc=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", ""));
        jdbc.execute("CREATE TABLE request_operations (owner_id VARCHAR(64), operation_key VARCHAR(100), fingerprint VARCHAR(64), permissions VARCHAR(64), state VARCHAR(16), created_at TIMESTAMP WITH TIME ZONE, response_status INTEGER, content_type VARCHAR(200), location TEXT, response_body BYTEA, PRIMARY KEY(owner_id,operation_key))");
        ledger=new OperationLedger(jdbc);filter=new OperationFilter(ledger);authenticate("admin","ROLE_ADMIN");
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    void authenticate(String subject,String role) {
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("http://issuer.test").subject(subject).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority(role))));
    }
    MockHttpServletResponse call(String body,boolean status,FilterChain chain) throws Exception {
        var request=new MockHttpServletRequest("POST","/api/example");
        request.addHeader("Idempotency-Key",key);request.setContentType("application/json");request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(status)request.addHeader("Idempotency-Status","true");
        var response=new MockHttpServletResponse();filter.doFilter(request,response,chain);return response;
    }
    @Test void lostResponseAndRestartReplayWithoutExecutingAgain() throws Exception {
        var calls=new AtomicInteger();FilterChain chain=(req,res)->{calls.incrementAndGet();assertThat(req.getReader().readLine()).isEqualTo("{}");res.setContentType("application/json");res.getWriter().write("{\"id\":1}");};
        call("{}",false,chain); // Imagine this response never reached the browser.
        filter=new OperationFilter(new OperationLedger(jdbc));
        var recovered=call("{}",true,chain);
        assertThat(recovered.getHeader("X-Operation-State")).isEqualTo("COMPLETE");
        assertThat(recovered.getContentAsString()).isEqualTo("{\"id\":1}");
        call("{}",false,chain);assertThat(calls.get()).isEqualTo(1);
    }
    @Test void changedPayloadAndPermissionsNeverReplay() throws Exception {
        FilterChain create=(req,res)->res.getWriter().write("private");
        call("{}",false,create);
        assertThat(call("{\"x\":1}",false,create).getStatus()).isEqualTo(409);
        authenticate("admin","ROLE_OPERATOR");
        assertThat(call("{}",true,create).getStatus()).isEqualTo(403);
        SecurityContextHolder.clearContext();
        assertThat(call("{}",true,create).getStatus()).isEqualTo(401);
    }
    @Test void anotherUserCannotQueryResult() throws Exception {
        call("{}",false,(req,res)->res.getWriter().write("private"));
        authenticate("other","ROLE_ADMIN");
        assertThat(call("{}",true,(req,res)->fail("Must not dispatch")).getHeader("X-Operation-State")).isEqualTo("ABSENT");
    }
    @Test void crashedOperationIsNotDispatchedAgain() throws Exception {
        var calls=new AtomicInteger();FilterChain broken=(req,res)->{calls.incrementAndGet();throw new ServletException("lost external result");};
        assertThat(call("{}",false,broken).getHeader("X-Operation-State")).isEqualTo("UNKNOWN");
        filter=new OperationFilter(new OperationLedger(jdbc));
        assertThat(call("{}",false,broken).getHeader("X-Operation-State")).isEqualTo("UNKNOWN");
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void databaseFailureNeverDispatches() throws Exception {
        jdbc.execute("DROP TABLE request_operations");
        assertThat(call("{}",false,(req,res)->fail("No durable reservation")).getStatus()).isEqualTo(503);
    }
    @Test void legacyReservationBlocksWritesAndStatusWithoutCreatingLocalReservation() throws Exception {
        filter=new OperationFilter(ledger,(operationKey,token)->{assertThat(operationKey).isEqualTo(key);assertThat(token).isEqualTo("test");return true;});
        var calls=new AtomicInteger(); FilterChain chain=(req,res)->calls.incrementAndGet();
        assertThat(call("{}",false,chain).getHeader("X-Operation-State")).isEqualTo("UNKNOWN");
        assertThat(call("{}",true,chain).getHeader("X-Operation-State")).isEqualTo("UNKNOWN");
        assertThat(calls.get()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM request_operations",Integer.class)).isZero();
    }
    @Test void unavailableLegacyCatalogueFailsClosed() throws Exception {
        filter=new OperationFilter(ledger,(operationKey,token)->{throw new IllegalStateException("unavailable");});
        assertThat(call("{}",false,(req,res)->fail("Must never dispatch")).getStatus()).isEqualTo(503);
        assertThat(call("{}",true,(req,res)->fail("Must never dispatch")).getHeader("X-Operation-State")).isEqualTo("UNAVAILABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM request_operations",Integer.class)).isZero();
    }
    @Test void newKeysRetainLocalAtMostOnceReplay() throws Exception {
        filter=new OperationFilter(ledger,(operationKey,token)->false);
        var calls=new AtomicInteger();FilterChain chain=(req,res)->{calls.incrementAndGet();res.getWriter().write("ok");};
        assertThat(call("{}",false,chain).getHeader("X-Operation-State")).isEqualTo("COMPLETE");
        assertThat(call("{}",true,chain).getContentAsString()).isEqualTo("ok");
        assertThat(call("{}",false,chain).getHeader("X-Operation-State")).isEqualTo("COMPLETE");
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void concurrentNewRequestsWithLegacyGuardDispatchOnce() throws Exception {
        filter=new OperationFilter(ledger,(operationKey,token)->false);
        var calls=new AtomicInteger(); var start=new CountDownLatch(1);
        FilterChain chain=(req,res)->{calls.incrementAndGet();res.getWriter().write("ok");};
        try(var pool=Executors.newFixedThreadPool(8)) {
            List<Callable<Integer>> tasks=new ArrayList<>();
            for(int i=0;i<8;i++)tasks.add(()->{authenticate("admin","ROLE_ADMIN");try{start.await();return call("{}",false,chain).getStatus();}finally{SecurityContextHolder.clearContext();}});
            var futures=tasks.stream().map(pool::submit).toList();start.countDown();
            for(var future:futures)assertThat(future.get()).isIn(200,202);
        }
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void concurrentReservationHasOneWinner() throws Exception {
        try(var pool=Executors.newFixedThreadPool(8)) {
            List<Callable<Boolean>> tasks=new ArrayList<>();
            for(int i=0;i<16;i++)tasks.add(()->ledger.reserve("owner",key,"fingerprint","permissions"));
            long winners=0;for(var future:pool.invokeAll(tasks))if(future.get())winners++;
            assertThat(winners).isEqualTo(1);
        }
    }
    @Test void expiredResponseIsPurgedButReservationRemains() throws Exception {
        call("{}",false,(req,res)->res.getWriter().write("personal data"));
        jdbc.update("UPDATE request_operations SET created_at=?",java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(90000)));
        ledger.purgeBodies();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM request_operations",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT response_body FROM request_operations",byte[].class)).isNull();
        assertThat(call("{}",false,(req,res)->fail("Never reuse keys")).getStatus()).isEqualTo(409);
    }
    @Test void oldCompletedAndPendingReservationsBehaveTheSameAsPermanentTombstones() throws Exception {
        var calls = new AtomicInteger();
        FilterChain create = (req,res) -> { calls.incrementAndGet(); res.getWriter().write("private"); };
        call("{}", false, create);
        for (String oldState : List.of("COMPLETE", "PENDING", "UNKNOWN", "EXPIRED")) {
            jdbc.update("UPDATE request_operations SET state=?,created_at=?", oldState,
                    java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(90000)));
            var before = call("{}", true, create);
            var conflictBefore = call("{\"changed\":true}", false, create);
            authenticate("admin", "ROLE_OPERATOR");
            var deniedBefore = call("{}", true, create);
            authenticate("admin", "ROLE_ADMIN");
            jdbc.update("UPDATE request_operations SET state='EXPIRED',response_status=NULL,content_type=NULL,location=NULL,response_body=NULL");
            var after = call("{}", true, create);
            var conflictAfter = call("{\"changed\":true}", false, create);
            authenticate("admin", "ROLE_OPERATOR");
            var deniedAfter = call("{}", true, create);
            authenticate("admin", "ROLE_ADMIN");
            assertThat(before.getStatus()).isEqualTo(409);
            assertThat(after.getStatus()).isEqualTo(before.getStatus());
            assertThat(after.getHeader("X-Operation-State")).isEqualTo(before.getHeader("X-Operation-State"));
            assertThat(conflictAfter.getStatus()).isEqualTo(conflictBefore.getStatus());
            assertThat(conflictAfter.getHeader("X-Operation-State")).isEqualTo("CONFLICT");
            assertThat(deniedAfter.getStatus()).isEqualTo(deniedBefore.getStatus()).isEqualTo(403);
            assertThat(call("{}", false, create).getHeader("X-Operation-State")).isEqualTo("UNKNOWN");
        }
        assertThat(calls.get()).isEqualTo(1);
    }
}
