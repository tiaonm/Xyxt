package cn.campus.auth;

import cn.campus.identity.UserRecord;
import java.io.Serializable;

// The session never contains a password or password hash.
public record CampusPrincipal(long id, String username, String role, long credentialVersion) implements Serializable {
    public static CampusPrincipal from(UserRecord u) {
        return new CampusPrincipal(u.id(), u.username(), u.role(), u.credentialVersion());
    }
}
