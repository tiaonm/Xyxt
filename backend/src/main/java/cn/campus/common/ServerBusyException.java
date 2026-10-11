package cn.campus.common;

public class ServerBusyException extends BusinessException {
    public ServerBusyException() { super(503, "SERVER_BUSY", "当前访问人数较多，请稍候重试，输入已保留"); }
}
