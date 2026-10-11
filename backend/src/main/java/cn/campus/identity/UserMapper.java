package cn.campus.identity;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface UserMapper {
    String COLUMNS = "id, username, password_hash, role, enabled, credential_version, must_change_password";
    @Select("SELECT " + COLUMNS + " FROM sys_user WHERE username=#{username}")
    UserRecord byUsername(String username);
    @Select("SELECT " + COLUMNS + " FROM sys_user WHERE id=#{id}")
    UserRecord byId(long id);
    @Select("SELECT id,username,NULL password_hash,role,enabled,credential_version,must_change_password FROM sys_user WHERE id=#{id}")
    UserRecord sessionState(long id);
    @Select("SELECT " + COLUMNS + " FROM sys_user WHERE id=#{id} FOR UPDATE")
    UserRecord lock(long id);
    @Select("SELECT id FROM sys_user WHERE role='ADMIN' ORDER BY id FOR UPDATE")
    List<Long> lockAdmins();
    @Select("SELECT COUNT(*) FROM sys_user WHERE role='ADMIN' AND enabled=TRUE")
    long enabledAdmins();
    @Select("SELECT COUNT(*) FROM sys_user")
    long countAll();
    @Select("SELECT COUNT(*) FROM sys_user WHERE username LIKE CONCAT('%',#{query},'%')")
    long count(String query);
    @Select("SELECT " + COLUMNS + " FROM sys_user WHERE username LIKE CONCAT('%',#{query},'%') ORDER BY id LIMIT #{limit} OFFSET #{offset}")
    List<UserRecord> list(@Param("query") String query, @Param("limit") int limit, @Param("offset") int offset);
    @Insert("INSERT INTO sys_user(username,password_hash,role,enabled,must_change_password) VALUES(#{username},#{hash},#{role},TRUE,#{mustChange})")
    void insert(@Param("username") String username, @Param("hash") String hash, @Param("role") String role, @Param("mustChange") boolean mustChange);
    @Update("UPDATE sys_user SET password_hash=#{hash},credential_version=credential_version+1,must_change_password=#{mustChange} WHERE id=#{id}")
    void password(@Param("id") long id, @Param("hash") String hash, @Param("mustChange") boolean mustChange);
    @Update("UPDATE sys_user SET enabled=#{enabled},credential_version=credential_version+1 WHERE id=#{id}")
    void status(@Param("id") long id, @Param("enabled") boolean enabled);
}
