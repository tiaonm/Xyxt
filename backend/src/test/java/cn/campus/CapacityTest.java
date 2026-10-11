package cn.campus;

import cn.campus.common.*;
import cn.campus.academic.GradeReadCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class CapacityTest {
    @Test void loginSaturationDoesNotBlockReadsAndPermitsAreReleased()throws Exception{
        var filter=new CapacityFilter(new ErrorWriter(new ObjectMapper()),1,2,1);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var pool=Executors.newSingleThreadExecutor()){
            var pending=pool.submit(()->{
                filter.doFilter(new MockHttpServletRequest("POST","/api/auth/login"),new MockHttpServletResponse(),(req,res)->{
                    entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException ex){throw new RuntimeException(ex);}
                });return null;
            });
            try{
                assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
                var rejected=new MockHttpServletResponse();
                filter.doFilter(new MockHttpServletRequest("POST","/api/auth/login"),rejected,(req,res)->{throw new AssertionError("must reject");});
                assertThat(rejected.getStatus()).isEqualTo(503);assertThat(rejected.getHeader("Retry-After")).isEqualTo("3");
                AtomicInteger queries=new AtomicInteger();
                filter.doFilter(new MockHttpServletRequest("GET","/api/student/grades"),new MockHttpServletResponse(),(req,res)->queries.incrementAndGet());
                assertThat(queries.get()).isEqualTo(1);
            }finally{release.countDown();}
            pending.get(5,TimeUnit.SECONDS);
        }
        AtomicInteger admitted=new AtomicInteger();
        filter.doFilter(new MockHttpServletRequest("POST","/api/auth/login"),new MockHttpServletResponse(),(req,res)->admitted.incrementAndGet());
        assertThat(admitted.get()).isEqualTo(1);
    }
    @Test void concurrentCacheMissesAreCoalescedAndOldGenerationCannotOverwriteNew()throws Exception{
        var cache=new GradeReadCache(2,15);AtomicInteger loads=new AtomicInteger();
        var old=new GradeReadCache.Key(1L,1L,1,20,1);var fresh=new GradeReadCache.Key(1L,1L,1,20,2);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(8)){
            List<Future<Object>> reads=new ArrayList<>();
            for(int i=0;i<8;i++)reads.add(pool.submit(()->cache.get(old,()->{
                loads.incrementAndGet();entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException ex){throw new RuntimeException(ex);}return "old";
            })));
            try{assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();assertThat(cache.get(fresh,()->"new")).isEqualTo("new");}finally{release.countDown();}
            for(var read:reads)assertThat(read.get(5,TimeUnit.SECONDS)).isEqualTo("old");
        }
        assertThat(loads.get()).isEqualTo(1);
        assertThat(cache.get(fresh,()->{throw new AssertionError("already cached");})).isEqualTo("new");
        cache.get(new GradeReadCache.Key(2L,1L,1,20,2),()->"another user");
        assertThat(cache.get(old,()->"reloaded after eviction")).isEqualTo("reloaded after eviction");
    }
}
