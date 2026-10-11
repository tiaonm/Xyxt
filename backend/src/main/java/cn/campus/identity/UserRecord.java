package cn.campus.identity;

public record UserRecord(Long id, String username, String passwordHash, String role, boolean enabled,
                         long credentialVersion, boolean mustChangePassword) {}
