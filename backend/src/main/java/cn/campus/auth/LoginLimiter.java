package cn.campus.auth;

import cn.campus.common.BusinessException;
import cn.campus.common.ServerBusyException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class LoginLimiter {
    private static final long SOURCE_WINDOW = Duration.ofMinutes(5).toMillis();
    private static final long ACCOUNT_WINDOW = Duration.ofMinutes(15).toMillis();
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final AtomicInteger requests = new AtomicInteger();
    private final int sourceLimit;

    @Autowired
    public LoginLimiter(JdbcTemplate jdbc, PlatformTransactionManager manager,
                        @Value("${campus.capacity.login-source-limit:5000}") int sourceLimit) {
        this(jdbc,manager,Clock.systemUTC(),sourceLimit);
    }
    public LoginLimiter(JdbcTemplate jdbc, PlatformTransactionManager manager, Clock clock) {
        this(jdbc,manager,clock,50);
    }
    public LoginLimiter(JdbcTemplate jdbc, PlatformTransactionManager manager, Clock clock,int sourceLimit) {
        if(sourceLimit<1)throw new IllegalArgumentException("Source limit must be positive");
        this.jdbc = jdbc; this.clock = clock; this.sourceLimit=sourceLimit;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    private record Bucket(long started, int count, long lockedUntil, long leaseUntil, String token) {}

    public <T> T attempt(String username, String remoteAddress, Supplier<T> verify) {
        if (requests.incrementAndGet() % 100 == 0)
            jdbc.update("DELETE FROM auth_login_guard WHERE updated_at < ?", clock.millis() - Duration.ofDays(1).toMillis());
        // Commit source consumption independently, including rejected or unknown accounts.
        BusinessException sourceError = transaction.execute(status -> {
            String key = hash(remoteAddress);
            Bucket bucket = lock("SOURCE", key);
            long now = clock.millis();
            if (now - bucket.started() >= SOURCE_WINDOW) bucket = new Bucket(now, 0, 0,0,null);
            if (bucket.count() >= sourceLimit) return new LoginRateLimitException(bucket.started() + SOURCE_WINDOW - now);
            save("SOURCE", key, bucket.started(), bucket.count() + 1, 0, now);
            return null;
        });
        if (sourceError != null) throw sourceError;
        String key=hash(username.toLowerCase(Locale.ROOT)),token=UUID.randomUUID().toString();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        while(!reserve(key,token)) {
            if(System.nanoTime()-deadline>=0 || Thread.currentThread().isInterrupted())throw new ServerBusyException();
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
        // The lease persists across instances; BCrypt runs after both transactions released their connections.
        T value;
        try { value=verify.get(); }
        catch (RuntimeException error) {
            boolean invalid=error instanceof BusinessException business && business.code().equals("INVALID_CREDENTIALS");
            BusinessException limit=finish(key,token,false,invalid);
            if(limit!=null)throw limit;
            throw error;
        }
        BusinessException limit=finish(key,token,true,false);
        if(limit!=null)throw limit;
        return value;
    }
    private boolean reserve(String key,String token) {
        return Boolean.TRUE.equals(transaction.execute(status->{
            Bucket b=lock("ACCOUNT",key);long now=clock.millis();
            if(b.leaseUntil()>now)return false;
            if(b.lockedUntil()>now)throw new LoginRateLimitException(b.lockedUntil()-now);
            if(b.lockedUntil()!=0 || now-b.started()>=ACCOUNT_WINDOW)b=new Bucket(now,0,0,0,null);
            int count=b.count()+1;
            // A crashed verifier conservatively consumes one attempt, but never holds a database lock.
            save("ACCOUNT",key,b.started(),count,count>=5?now+ACCOUNT_WINDOW:0,now);
            jdbc.update("UPDATE auth_login_guard SET lease_token=?,lease_until=? WHERE scope='ACCOUNT' AND key_hash=?",token,now+TimeUnit.MINUTES.toMillis(2),key);
            return true;
        }));
    }
    private BusinessException finish(String key,String token,boolean success,boolean invalid) {
        return transaction.execute(status->{
            Bucket b=lock("ACCOUNT",key);long now=clock.millis();
            if(!token.equals(b.token()) || b.leaseUntil()<=now)return new ServerBusyException();
            int count=success?0:invalid?b.count():Math.max(0,b.count()-1);
            long until=count>=5?b.lockedUntil():0;
            save("ACCOUNT",key,success?now:b.started(),count,until,now);
            jdbc.update("UPDATE auth_login_guard SET lease_token=NULL,lease_until=0 WHERE scope='ACCOUNT' AND key_hash=?",key);
            return invalid && until>now?new LoginRateLimitException(until-now):null;
        });
    }
    private Bucket lock(String scope, String key) {
        long now = clock.millis();
        jdbc.update("INSERT INTO auth_login_guard(scope,key_hash,window_started,updated_at) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE key_hash=key_hash", scope, key, now, now);
        return jdbc.queryForObject("SELECT window_started,attempt_count,locked_until,lease_until,lease_token FROM auth_login_guard WHERE scope=? AND key_hash=? FOR UPDATE",
            (rs, row) -> new Bucket(rs.getLong(1), rs.getInt(2), rs.getLong(3),rs.getLong(4),rs.getString(5)), scope, key);
    }
    private void save(String scope, String key, long started, int count, long lockedUntil, long now) {
        jdbc.update("UPDATE auth_login_guard SET window_started=?,attempt_count=?,locked_until=?,updated_at=? WHERE scope=? AND key_hash=?",
            started, count, lockedUntil, now, scope, key);
    }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
