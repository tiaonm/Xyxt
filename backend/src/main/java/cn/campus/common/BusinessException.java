package cn.campus.common;

public class BusinessException extends RuntimeException {
    private final int status;
    private final String code;
    private final java.util.List<ApiError.FieldError> fields;
    public BusinessException(int status, String code, String message) {
        this(status,code,message,java.util.List.of());
    }
    public BusinessException(int status, String code, String message, java.util.List<ApiError.FieldError> fields) {
        super(message); this.status = status; this.code = code; this.fields=java.util.List.copyOf(fields);
    }
    public java.util.List<ApiError.FieldError> fields() { return fields; }
    public int status() { return status; }
    public String code() { return code; }
    public static BusinessException missing() { return new BusinessException(404, "NOT_FOUND", "记录不存在"); }
    public static BusinessException conflict(String code, String message) { return new BusinessException(409, code, message); }
}
