package cn.campus.auth;

import cn.campus.common.BusinessException;

public final class LoginRateLimitException extends BusinessException {
    private final long retryAfterSeconds;
    public LoginRateLimitException(long remainingMillis) {
        super(429, "LOGIN_RATE_LIMITED", "登录尝试过于频繁，请等待倒计时结束后重试");
        retryAfterSeconds = Math.max(1, (remainingMillis + 999) / 1000);
    }
    public long retryAfterSeconds() { return retryAfterSeconds; }
}
