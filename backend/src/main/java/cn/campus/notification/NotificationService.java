package cn.campus.notification;

import cn.campus.academic.CampusStore;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {
    private final CampusStore db;
    public NotificationService(CampusStore db){this.db=db;}
    public void send(long recipient,String event,String entity,long id,String title,String body){db.update("INSERT INTO notification(recipient_id,event_type,entity_type,entity_id,title,body) VALUES(?,?,?,?,?,?)",recipient,event,entity,id,title,body);}
    public void offering(long offering,String event,String title,String body){for(var r:db.rows("SELECT s.user_id FROM enrollment e JOIN student s ON s.id=e.student_id WHERE e.offering_id=? AND e.status='ENROLLED'",offering))send(r.id("user_id"),event,"OFFERING",offering,title,body);}
    public Object list(long user,int page,int size){return db.page("SELECT * FROM notification WHERE recipient_id=? ORDER BY id DESC",List.of(user),page,size);}
    public long unread(long user){return db.count("SELECT COUNT(*) FROM notification WHERE recipient_id=? AND read_at IS NULL",user);}
    @Transactional public void read(long user,long id){db.one("SELECT id FROM notification WHERE id=? AND recipient_id=?",id,user);db.update("UPDATE notification SET read_at=COALESCE(read_at,UTC_TIMESTAMP(3)) WHERE id=? AND recipient_id=?",id,user);}
    @Transactional public void readAll(long user){long max=db.count("SELECT COALESCE(MAX(id),0) FROM notification WHERE recipient_id=?",user);db.update("UPDATE notification SET read_at=UTC_TIMESTAMP(3) WHERE recipient_id=? AND id<=? AND read_at IS NULL",user,max);}
}
