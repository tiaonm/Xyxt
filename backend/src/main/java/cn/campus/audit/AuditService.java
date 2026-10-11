package cn.campus.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    public AuditService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public void record(long actor, String event, String entity, long id, String reason) {
        jdbc.update("INSERT INTO audit_log(actor_id,event_type,entity_type,entity_id,reason) VALUES(?,?,?,?,?)",
            actor, event, entity, id, reason);
    }
}
