package cn.campus.common;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.web.filter.OncePerRequestFilter;

/** Separate bounded admission before authentication/database access. No unbounded application queue. */
public final class CapacityFilter extends OncePerRequestFilter {
    private final Semaphore authentication, reads, writes;
    private final ErrorWriter errors;
    public CapacityFilter(ErrorWriter errors, int authentication, int reads, int writes) {
        if (authentication < 1 || reads < 1 || writes < 1) throw new IllegalArgumentException("Capacity must be positive");
        this.errors=errors; this.authentication=new Semaphore(authentication,true);
        this.reads=new Semaphore(reads,true); this.writes=new Semaphore(writes,true);
    }
    @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws IOException, ServletException {
        String path=req.getRequestURI();
        if (!path.startsWith("/api/") || path.equals("/api/health")) { chain.doFilter(req,res); return; }
        boolean expensive=path.equals("/api/auth/login") || path.equals("/api/auth/password")
            || path.startsWith("/api/admin/users") && !req.getMethod().equals("GET");
        Semaphore permits=expensive?authentication:req.getMethod().equals("GET")?reads:writes;
        boolean acquired=false;
        try {
            acquired=permits.tryAcquire(100,TimeUnit.MILLISECONDS);
            if (!acquired) { busy(req,res); return; }
            chain.doFilter(req,res);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt(); busy(req,res);
        } catch (org.springframework.dao.TransientDataAccessException | org.springframework.jdbc.CannotGetJdbcConnectionException | org.springframework.transaction.CannotCreateTransactionException ex) {
            if (res.isCommitted()) throw ex;
            busy(req,res);
        } finally { if (acquired) permits.release(); }
    }
    private void busy(HttpServletRequest req,HttpServletResponse res) throws IOException {
        res.setHeader("Retry-After","3");
        errors.write(req,res,503,"SERVER_BUSY","当前访问人数较多，请稍候重试，输入已保留");
    }
}
