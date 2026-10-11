package cn.campus.academic;

import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.campus.academic.Input.*;

@Service
public class ScheduleService {
    public record Slot(@Min(1)@Max(7) int weekday,@Min(1)@Max(24)int startPeriod,@Min(1)@Max(24)int endPeriod,
                       @NotBlank @Size(max=100)String classroom,@NotNull @Size(min=1,max=53)List<@NotNull @Min(1)@Max(53)Integer> weeks){}
    private final CampusStore db;
    public ScheduleService(CampusStore db){this.db=db;}
    public List<Slot> slots(long offering){return db.rows("SELECT * FROM offering_slot WHERE offering_id=? ORDER BY weekday,start_period,id",offering).stream().map(r->new Slot(r.number("weekday"),r.number("start_period"),r.number("end_period"),r.text("classroom"),db.rows("SELECT week_no FROM offering_slot_week WHERE slot_id=? ORDER BY week_no",r.id("id")).stream().map(w->w.number("week_no")).toList())).toList();}
    public static boolean overlaps(Slot a,Slot b){return a.weekday()==b.weekday()&&a.startPeriod()<=b.endPeriod()&&b.startPeriod()<=a.endPeriod()&&a.weeks().stream().anyMatch(b.weeks()::contains);}
    public static boolean conflict(List<Slot>a,List<Slot>b){return a.stream().anyMatch(x->b.stream().anyMatch(y->overlaps(x,y)));}
    public void validate(CampusStore.Row term,List<Slot> slots){
        require(slots!=null&&slots.size()<=20,"INVALID_SCHEDULE","最多允许20个时段");
        Set<Integer> periods=new HashSet<>(db.rows("SELECT period_no FROM period_definition WHERE term_id=?",term.id("id")).stream().map(r->r.number("period_no")).toList());
        for(int i=0;i<slots.size();i++){
            Slot s=slots.get(i);require(s!=null&&s.weekday()>=1&&s.weekday()<=7&&s.startPeriod()>0&&s.endPeriod()>=s.startPeriod()&&s.endPeriod()<=24&&s.classroom()!=null&&!s.classroom().isBlank()&&s.classroom().length()<=100,"INVALID_SCHEDULE","上课时段无效");
            require(s.weeks()!=null&&!s.weeks().isEmpty()&&s.weeks().size()<=53&&new HashSet<>(s.weeks()).size()==s.weeks().size()&&s.weeks().stream().allMatch(w->w!=null&&w>=1&&w<=term.number("week_count")),"INVALID_WEEKS","周次重复或超出学期范围");
            for(int p=s.startPeriod();p<=s.endPeriod();p++)require(periods.contains(p),"INVALID_PERIODS","请先定义使用到的全部节次");
            for(int j=0;j<i;j++)require(!overlaps(s,slots.get(j)),"TIME_CONFLICT","同一开课班的上课时段重叠");
        }
    }
    public void replace(long offering,List<Slot> slots){
        db.update("DELETE w FROM offering_slot_week w JOIN offering_slot s ON s.id=w.slot_id WHERE s.offering_id=?",offering);
        db.update("DELETE FROM offering_slot WHERE offering_id=?",offering);
        for(Slot s:slots){long id=db.insert("INSERT INTO offering_slot(offering_id,weekday,start_period,end_period,classroom) VALUES(?,?,?,?,?)",offering,s.weekday(),s.startPeriod(),s.endPeriod(),s.classroom().trim());for(int week:s.weeks())db.update("INSERT INTO offering_slot_week VALUES(?,?)",id,week);}
    }
    public void ensureAvailable(long offering,long term,long teacher,List<Slot> desired){
        for(var other:db.rows("SELECT id,teacher_id,code FROM course_offering WHERE term_id=? AND id<>? AND status IN ('PUBLISHED','CLOSED')",term,offering)){
            List<Slot> existing=slots(other.id("id"));
            boolean teacherConflict=other.id("teacher_id")==teacher&&conflict(desired,existing);
            boolean roomConflict=desired.stream().anyMatch(a->existing.stream().anyMatch(b->a.classroom().trim().equalsIgnoreCase(b.classroom().trim())&&overlaps(a,b)));
            if(teacherConflict||roomConflict)throw cn.campus.common.BusinessException.conflict("TIME_CONFLICT",(teacherConflict?"教师":"教室")+"与开课班"+other.text("code")+"时间冲突");
            if(conflict(desired,existing)&&db.count("SELECT COUNT(*) FROM enrollment a JOIN enrollment b ON b.student_id=a.student_id WHERE a.offering_id=? AND b.offering_id=? AND a.status='ENROLLED' AND b.status='ENROLLED'",offering,other.id("id"))>0)
                throw cn.campus.common.BusinessException.conflict("STUDENT_TIME_CONFLICT","调整会导致已选学生与其他课程冲突");
        }
    }
}
