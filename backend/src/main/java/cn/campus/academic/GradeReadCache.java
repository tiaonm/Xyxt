package cn.campus.academic;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Bounded LRU, monotonic TTL and striped single-flight; stores published, user-scoped results only. */
@Component
public class GradeReadCache {
    public record Key(long student,Long term,int page,int size,long generation) {}
    private record Entry(long expires,Object value) {}
    private final LinkedHashMap<Key,Entry> entries=new LinkedHashMap<>(64,0.75f,true);
    private final Object[] stripes=new Object[256];
    private final long ttl;
    private final int maximum;
    public GradeReadCache(@Value("${campus.capacity.grade-cache-entries:5000}") int maximum,
                          @Value("${campus.capacity.grade-cache-seconds:15}") int seconds) {
        if (maximum<1 || seconds<1) throw new IllegalArgumentException("Cache bounds must be positive");
        this.maximum=maximum; ttl=Duration.ofSeconds(seconds).toNanos();
        Arrays.setAll(stripes,i->new Object());
    }
    private synchronized Object cached(Key key) {
        Entry e=entries.get(key);
        if (e==null) return null;
        if (System.nanoTime()-e.expires()>=0) { entries.remove(key); return null; }
        return e.value();
    }
    public Object get(Key key,Supplier<Object> query) {
        Object hit=cached(key); if (hit!=null) return hit;
        synchronized (stripes[Math.floorMod(key.hashCode(),stripes.length)]) {
            hit=cached(key); if (hit!=null) return hit;
            Object result=query.get();
            synchronized (this) {
                entries.put(key,new Entry(System.nanoTime()+ttl,result));
                while (entries.size()>maximum) entries.remove(entries.keySet().iterator().next());
            }
            return result;
        }
    }
}
