package cn.campus;

import cn.campus.auth.LoginLimiter;
import cn.campus.auth.LoginRateLimitException;
import cn.campus.common.BusinessException;
import cn.campus.identity.UserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LoginSecurityIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired MockMvc mvc;
    @Autowired UserMapper users;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    MutableClock clock;
    LoginLimiter limiter;
    static class MutableClock extends Clock {
        Instant now=Instant.parse("2026-10-10T00:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
        public Instant instant(){return now;}
    }
    @BeforeEach void prepare(){TestData.reset(jdbc);clock=new MutableClock();limiter=new LoginLimiter(jdbc,manager,clock);}
    static String wrong(){throw new BusinessException(401,"INVALID_CREDENTIALS","账号或密码不正确");}
    record Browser(MockHttpSession session,String csrf){}
    Browser csrf(MockHttpSession session)throws Exception{
        var request=get("/api/auth/csrf");if(session!=null)request.session(session);
        var result=mvc.perform(request).andExpect(status().isOk()).andReturn();
        return new Browser((MockHttpSession)result.getRequest().getSession(),json.readTree(result.getResponse().getContentAsByteArray()).at("/data/token").asText());
    }
    Browser login(String username,String password)throws Exception{
        var browser=csrf(null);
        mvc.perform(post("/api/auth/login").session(browser.session()).header("X-CSRF-TOKEN",browser.csrf())
            .contentType("application/json").content(json.writeValueAsBytes(Map.of("username",username,"password",password))))
            .andExpect(status().isOk());
        return csrf(browser.session());
    }
    @ParameterizedTest
    @CsvSource({"Guangliyuan,ADMIN,admin","Jiaoshi,TEACHER,admin","Fengkaimao,STUDENT,123456"})
    void temporaryPasswordsOnlyAllowChangeAndCannotBeReused(String name,String role,String temporary)throws Exception{
        users.insert(name,encoder.encode(temporary),role,true);
        var browser=login(name,temporary);
        mvc.perform(get("/api/auth/me").session(browser.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.mustChangePassword").value(true));
        for(String path:List.of("/api/me/profile","/api/admin/users","/api/student/grades","/api/teacher/offerings"))
            mvc.perform(get(path).session(browser.session())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        for(String weak:List.of("alllowercase1!","ALLUPPERCASE1!","NoNumbersHere!","NoSymbols1234","Abc123 456!","Password123!",name+"123!abc"))
            mvc.perform(put("/api/auth/password").session(browser.session()).header("X-CSRF-TOKEN",browser.csrf()).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("oldPassword",temporary,"newPassword",weak))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        assertThat(users.byUsername(name).mustChangePassword()).isTrue();
        mvc.perform(put("/api/auth/password").session(browser.session()).header("X-CSRF-TOKEN",browser.csrf()).contentType("application/json")
            .content(json.writeValueAsBytes(Map.of("oldPassword",temporary,"newPassword","CampusChanged2026!")))).andExpect(status().isOk());
        assertThat(browser.session().isInvalid()).isTrue();
        assertThat(users.byUsername(name).mustChangePassword()).isFalse();
        var guest=csrf(null);
        mvc.perform(post("/api/auth/login").session(guest.session()).header("X-CSRF-TOKEN",guest.csrf()).contentType("application/json")
            .content(json.writeValueAsBytes(Map.of("username",name,"password",temporary)))).andExpect(status().isUnauthorized());
        var signedIn=login(name,"CampusChanged2026!");
        mvc.perform(get("/api/auth/me").session(signedIn.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.mustChangePassword").value(false));
    }
    @Test void accountLockSurvivesNewInstanceCaseChangesAndDifferentSources(){
        for(int i=0;i<4;i++){
            final int source=i;
            assertThatThrownBy(()->limiter.attempt("Student","source"+source,LoginSecurityIntegrationTest::wrong))
                .isInstanceOf(BusinessException.class).isNotInstanceOf(LoginRateLimitException.class);
        }
        assertThatThrownBy(()->limiter.attempt("STUDENT","fifth",LoginSecurityIntegrationTest::wrong)).isInstanceOf(LoginRateLimitException.class);
        var restarted=new LoginLimiter(jdbc,manager,clock);
        assertThatThrownBy(()->restarted.attempt("student","different",()->"correct")).isInstanceOf(LoginRateLimitException.class);
        clock.now=clock.now.plusSeconds(899);
        assertThatThrownBy(()->restarted.attempt("student","different",()->"correct")).isInstanceOf(LoginRateLimitException.class);
        clock.now=clock.now.plusSeconds(1);
        assertThat(restarted.attempt("student","different",()->"correct")).isEqualTo("correct");
    }
    @Test void successClearsAccountFailuresButNotSourceAttempts(){
        for(int i=0;i<4;i++)assertThatThrownBy(()->limiter.attempt("student","source",LoginSecurityIntegrationTest::wrong)).isInstanceOf(BusinessException.class);
        limiter.attempt("student","source",()->"ok");
        for(int i=0;i<4;i++)assertThatThrownBy(()->limiter.attempt("student","source",LoginSecurityIntegrationTest::wrong)).isNotInstanceOf(LoginRateLimitException.class);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM auth_login_guard WHERE scope='SOURCE'",Integer.class)).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM auth_login_guard WHERE scope='ACCOUNT'",Integer.class)).isEqualTo(4);
    }
    @Test void sourceLimitCoversDistinctAccountsAndExpires(){
        for(int i=0;i<50;i++)limiter.attempt("account"+i,"same-source",()->"ok");
        assertThatThrownBy(()->limiter.attempt("new-account","same-source",()->"ok")).isInstanceOf(LoginRateLimitException.class);
        clock.now=clock.now.plus(Duration.ofMinutes(5));
        assertThat(limiter.attempt("new-account","same-source",()->"ok")).isEqualTo("ok");
    }
    @Test void concurrentFailuresCannotBypassFiveAttemptLimit()throws Exception{
        AtomicInteger verified=new AtomicInteger();
        try(var pool=Executors.newFixedThreadPool(8)){
            var start=new CountDownLatch(1);List<Future<?>> futures=new ArrayList<>();
            for(int i=0;i<8;i++){int source=i;futures.add(pool.submit(()->{
                try{start.await();limiter.attempt("same-account","source"+source,()->{verified.incrementAndGet();return wrong();});}
                catch(BusinessException expected){}catch(InterruptedException ex){throw new RuntimeException(ex);}
            }));}
            start.countDown();for(var future:futures)future.get(15,TimeUnit.SECONDS);
        }
        assertThat(verified.get()).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM auth_login_guard WHERE scope='ACCOUNT'",Integer.class)).isEqualTo(5);
    }
    @Test void httpLockReturnsRetryAfterAndUnknownAccountsAreLimitedToo()throws Exception{
        var browser=csrf(null);
        for(int i=0;i<6;i++){
            var result=mvc.perform(post("/api/auth/login").session(browser.session()).header("X-CSRF-TOKEN",browser.csrf()).contentType("application/json")
                .content(json.writeValueAsBytes(Map.of("username","unknown-account","password","wrong"))));
            if(i<4)result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
            else result.andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("LOGIN_RATE_LIMITED")).andExpect(header().exists("Retry-After"));
        }
    }
    @Test void loginRejectsUnicodeAliasesThatWouldBypassAccountNormalization()throws Exception{
        var browser=csrf(null);
        mvc.perform(post("/api/auth/login").session(browser.session()).header("X-CSRF-TOKEN",browser.csrf()).contentType("application/json")
            .content(json.writeValueAsBytes(Map.of("username","studént","password","wrong")))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_login_guard",Integer.class)).isZero();
    }
    @Test void verificationDoesNotHoldAnyTransactionOrConnection(){
        limiter.attempt("student","source",()->{
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(jdbc.getDataSource())).isFalse();
            return "ok";
        });
    }
    @Test void campusNatAllowsOneThousandDifferentAccounts(){
        var campusLimiter=new LoginLimiter(jdbc,manager,clock,5000);
        for(int i=0;i<1000;i++)assertThat(campusLimiter.attempt("student"+i,"campus-nat",()->"ok")).isEqualTo("ok");
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM auth_login_guard WHERE scope='SOURCE'",Integer.class)).isEqualTo(1000);
    }
    @Test void infrastructureFailureDoesNotConsumePasswordFailure(){
        assertThatThrownBy(()->limiter.attempt("student","source",()->{throw new IllegalStateException("unavailable");})).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM auth_login_guard WHERE scope='ACCOUNT'",Integer.class)).isZero();
        assertThat(limiter.attempt("student","source",()->"ok")).isEqualTo("ok");
    }
    @Test void expiredVerifierCannotClearNewAccountState(){
        assertThatThrownBy(()->limiter.attempt("student","source",()->{
            clock.now=clock.now.plusSeconds(121);
            var another=new LoginLimiter(jdbc,manager,clock);
            assertThatThrownBy(()->another.attempt("student","source2",LoginSecurityIntegrationTest::wrong)).isInstanceOf(BusinessException.class);
            return "ok";
        })).isInstanceOf(cn.campus.common.ServerBusyException.class);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM auth_login_guard WHERE scope='ACCOUNT'",Integer.class)).isEqualTo(2);
    }
}
