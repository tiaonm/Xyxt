package cn.campus.identity;

public record UserView(String id, String username, String role, boolean enabled, boolean mustChangePassword) {
    public static UserView from(UserRecord user) {
        return new UserView(user.id().toString(), user.username(), user.role(), user.enabled(), user.mustChangePassword());
    }
}
