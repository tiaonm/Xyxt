import java.sql.*;
import java.util.List;
/** Deletes fixtures only; retains the isolated test schema and Flyway migrations. */
class ClearIsolatedTestData {
    public static void main(String[] args) throws Exception {
        try(var db=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3307/campus_test?allowPublicKeyRetrieval=true&sslMode=DISABLED","campus_test",System.getenv("CAMPUS_TEST_DB_PASSWORD"))) {
            try(var s=db.createStatement();var r=s.executeQuery("SELECT DATABASE(),CURRENT_USER(),@@port")) {r.next();if(!r.getString(1).equals("campus_test") || !r.getString(2).startsWith("campus_test@") || r.getInt(3)!=3307)throw new IllegalStateException("Not isolated test schema");}
            db.setAutoCommit(false); int deleted=0;
            try(var s=db.createStatement()) {
                for(String table:List.of("leave_action","leave_request","auth_login_guard","audit_log","notification","grade_change","grade","enrollment","offering_slot_week","offering_slot","offering_prerequisite","offering_major","offering_entry_year","course_offering","student_interest","course_tag","course_prerequisite","curriculum_plan","period_definition","course","interest_tag","student","school_class","teacher","major","term","sys_user")) deleted+=s.executeUpdate("DELETE FROM "+table);
                db.commit();
                System.out.println("PASS: removed "+deleted+" fixture rows only from campus_test; schema, migrations and lock row retained.");
            } catch(Exception e) {db.rollback();throw e;}
        }
    }
}
