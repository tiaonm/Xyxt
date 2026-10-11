package cn.campus.common;

import cn.campus.auth.LoginRateLimitException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private ResponseEntity<ApiError> error(int status, String code, String message, List<ApiError.FieldError> fields, HttpServletRequest req) {
        return ResponseEntity.status(status).body(new ApiError(code, message, fields, (String) req.getAttribute("requestId")));
    }
    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ApiError> business(BusinessException ex, HttpServletRequest req) {
        if (ex instanceof ServerBusyException) return busy(req);
        if (ex instanceof LoginRateLimitException limit)
            return ResponseEntity.status(429).header("Retry-After", String.valueOf(limit.retryAfterSeconds()))
                .body(new ApiError(ex.code(), ex.getMessage(), ex.fields(), (String) req.getAttribute("requestId")));
        return error(ex.status(), ex.code(), ex.getMessage(), ex.fields(), req);
    }
    @ExceptionHandler({org.springframework.dao.TransientDataAccessException.class,
        org.springframework.jdbc.CannotGetJdbcConnectionException.class,
        org.springframework.transaction.CannotCreateTransactionException.class})
    ResponseEntity<ApiError> unavailable(Exception ex, HttpServletRequest req) { return busy(req); }
    private ResponseEntity<ApiError> busy(HttpServletRequest req) {
        return ResponseEntity.status(503).header("Retry-After","3")
            .body(new ApiError("SERVER_BUSY","当前访问人数较多，请稍候重试，输入已保留",List.of(),(String)req.getAttribute("requestId")));
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex, HttpServletRequest req) {
        var fields = ex.getBindingResult().getFieldErrors().stream()
            .map(e -> new ApiError.FieldError(e.getField(), e.getDefaultMessage())).toList();
        return error(400, "VALIDATION_ERROR", "请检查输入内容", fields, req);
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, ConstraintViolationException.class})
    ResponseEntity<ApiError> malformed(Exception ex, HttpServletRequest req) {
        return error(400, "INVALID_REQUEST", "请求格式或参数不正确", List.of(), req);
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> integrity(Exception ex, HttpServletRequest req) {
        return error(409, "DATA_CONFLICT", "数据重复或仍有关联记录，请检查后重试", List.of(), req);
    }
    @ExceptionHandler(UncategorizedSQLException.class)
    ResponseEntity<ApiError> databaseConstraint(UncategorizedSQLException ex, HttpServletRequest req) {
        if (ex.getSQLException() != null && ex.getSQLException().getErrorCode() == 3819)
            return error(409, "DATA_CONFLICT", "数据不符合约束，请检查输入", List.of(), req);
        return unexpected(ex, req);
    }
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> method(Exception ex, HttpServletRequest req) {
        return error(405, "METHOD_NOT_ALLOWED", "此接口不支持该请求方法", List.of(), req);
    }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> forbidden(Exception ex, HttpServletRequest req) {
        return error(403, "FORBIDDEN", "没有操作权限", List.of(), req);
    }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> missing(Exception ex, HttpServletRequest req) {
        return error(404, "NOT_FOUND", "接口不存在", List.of(), req);
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception ex, HttpServletRequest req) {
        // Do not log raw request bodies, SQL, credentials or exception messages.
        log.error("Unhandled error type={} requestId={}", ex.getClass().getName(), req.getAttribute("requestId"));
        return error(500, "INTERNAL_ERROR", "系统暂时无法处理请求，请稍后重试", List.of(), req);
    }
}
