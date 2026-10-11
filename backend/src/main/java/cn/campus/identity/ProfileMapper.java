package cn.campus.identity;

import org.apache.ibatis.annotations.*;

@Mapper
public interface ProfileMapper {
    record Profile(String userId, String username, String role, String name, String studentNo,
                   String teacherNo, String classId, String className, String majorName, Integer entryYear) {}
    @Select("""
        SELECT CAST(u.id AS CHAR) user_id,u.username,u.role,COALESCE(s.name,t.name,u.username) name,
        s.student_no,t.teacher_no,CAST(c.id AS CHAR) class_id,c.name class_name,m.name major_name,c.entry_year
        FROM sys_user u LEFT JOIN student s ON s.user_id=u.id LEFT JOIN teacher t ON t.user_id=u.id
        LEFT JOIN school_class c ON c.id=s.class_id LEFT JOIN major m ON m.id=c.major_id WHERE u.id=#{userId}
        """)
    Profile byUserId(long userId);
    @Select("SELECT COUNT(*) FROM school_class c JOIN major m ON m.id=c.major_id WHERE c.id=#{id} AND c.enabled=TRUE AND m.enabled=TRUE")
    long activeClass(long id);
    @Insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(#{userId},#{number},#{name},#{classId})")
    void student(@Param("userId") long userId, @Param("number") String number, @Param("name") String name, @Param("classId") long classId);
    @Insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(#{userId},#{number},#{name})")
    void teacher(@Param("userId") long userId, @Param("number") String number, @Param("name") String name);
}
