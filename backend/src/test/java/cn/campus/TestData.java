package cn.campus;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

final class TestData {
    private TestData(){}
    static void reset(JdbcTemplate jdbc){
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("campus_test");
        assertThat(jdbc.queryForObject("SELECT CURRENT_USER()",String.class)).startsWith("campus_test@");
        // Deliberately retain Flyway history and the singleton transaction lock.
        for(String table:List.of("leave_action","leave_request","auth_login_guard","audit_log","notification","grade_change","grade","enrollment",
            "offering_slot_week","offering_slot","offering_prerequisite","offering_major","offering_entry_year",
            "course_offering","student_interest","course_tag","course_prerequisite","curriculum_plan",
            "period_definition","course","interest_tag","student","school_class","teacher","major","term","sys_user"))jdbc.update("DELETE FROM "+table);
    }
}
