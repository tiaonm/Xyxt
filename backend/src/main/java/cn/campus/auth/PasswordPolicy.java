package cn.campus.auth;

import cn.campus.common.BusinessException;
import java.util.Locale;
import java.util.Set;

public final class PasswordPolicy {
    private PasswordPolicy() {}
    private static final Set<String> COMMON = Set.of("password123", "password1234", "password12345", "password123456",
        "admin123456", "administrator123", "qwerty123456", "qwertyuiop123", "abc12345678", "welcome123", "welcome123456", "changeme123");
    public static void check(String password) {
        check(password, null);
    }
    public static void check(String password, String username) {
        if (password == null || !password.matches("[\\x21-\\x7E]{10,72}")
            || !password.matches(".*[A-Z].*") || !password.matches(".*[a-z].*")
            || !password.matches(".*[0-9].*") || !password.matches(".*[^A-Za-z0-9].*")) {
            throw new BusinessException(400, "WEAK_PASSWORD", "密码须为10–72位，包含大小写英文字母、数字和半角特殊符号，不允许空格、空白或其他字符");
        }
        String normalized = normalize(password);
        String account = username == null ? "" : normalize(username);
        if (COMMON.contains(normalized) || (account.length() >= 3 && normalized.contains(account))) {
            throw new BusinessException(400, "WEAK_PASSWORD", "请勿使用常见弱密码或包含账号名称的密码");
        }
    }
    private static String normalize(String value) { return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }
}
