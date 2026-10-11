package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.audit.AuditService;
import cn.campus.common.BusinessException;
import cn.campus.identity.UserService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.campus.academic.Input.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class CatalogService {
    private static final Map<String,String> TABLES=Map.of("majors","major","classes","school_class","students","student","teachers","teacher","terms","term","courses","course","curriculum-plans","curriculum_plan","interest-tags","interest_tag");
    private final CampusStore db; private final AuditService audit; private final UserService users;
    public CatalogService(CampusStore db,AuditService audit,UserService users){this.db=db;this.audit=audit;this.users=users;}
    private String table(String type){String t=TABLES.get(type);if(t==null)throw BusinessException.missing();return t;}
    public Map<String,Object> list(String type,int page,int size,String query,Long classId) {
        return list(type,page,size,query,classId,null);
    }
    public Map<String,Object> list(String type,int page,int size,String query,Long classId,Boolean enabled) {
        String t=table(type); require(query.length()<=100,"INVALID_QUERY","查询词过长");
        String searchable=switch(type){case "students"->"CONCAT(student_no,' ',name)";case "teachers"->"CONCAT(teacher_no,' ',name)";case "curriculum-plans"->"CAST(entry_year AS CHAR)";default->"CONCAT(code,' ',name)";};
        var args=new ArrayList<Object>();args.add("%"+query+"%"); String sql="SELECT * FROM "+t+" WHERE "+searchable+" LIKE ?";
        if(type.equals("students")&&classId!=null){sql+=" AND class_id=?";args.add(classId);}
        if(enabled!=null){require(Set.of("students","teachers","classes","majors","courses").contains(type),"INVALID_FILTER","此类资料不支持启用状态筛选");sql+=" AND enabled=?";args.add(enabled);}
        return db.page(sql+" ORDER BY id",args,page,size);
    }
    public Map<String,Object> get(String type,long id){return CampusStore.view(db.one("SELECT * FROM "+table(type)+" WHERE id=?",id));}
    public Map<String,Object> save(CampusPrincipal actor,String type,Long id,Map<String,Object> b) {
        db.gate(); String t=table(type); CampusStore.Row old=id==null?null:db.one("SELECT * FROM "+t+" WHERE id=? FOR UPDATE",id);
        if(old!=null)CampusStore.version(old,integer(b,"version",0,Long.MAX_VALUE));
        if(id==null&&(type.equals("students")||type.equals("teachers"))) {
            keys(b,"username","password","name","studentNo","teacherNo","classId");
            var role=type.equals("students")?UserService.Role.STUDENT:UserService.Role.TEACHER;
            String name=text(b,"name",80),username=text(b,"username",64),password=text(b,"password",72);
            require(username.matches("[a-zA-Z0-9_.-]{3,64}"),"INVALID_USERNAME","账号格式不正确");
            String studentNo=role==UserService.Role.STUDENT?text(b,"studentNo",32):null;
            String teacherNo=role==UserService.Role.TEACHER?text(b,"teacherNo",32):null;
            Long cls=role==UserService.Role.STUDENT?id(b,"classId"):null;
            var u=users.create(actor,new UserService.CreateUser(username,password,role,name,studentNo,teacherNo,cls));
            return CampusStore.view(db.one("SELECT * FROM "+t+" WHERE user_id=?",u.id()));
        }
        LinkedHashMap<String,Object> fields=new LinkedHashMap<>();
        switch(type) {
            case "majors" -> {keys(b,"code","name","enabled","version");fields.put("code",text(b,"code",32));fields.put("name",text(b,"name",100));fields.put("enabled",enabled(b));}
            case "interest-tags" -> {keys(b,"code","name","version");fields.put("code",text(b,"code",32));fields.put("name",text(b,"name",80));}
            case "classes" -> {
                keys(b,"code","name","majorId","entryYear","enabled","version","mentorTeacherId");fields.put("code",text(b,"code",32));fields.put("name",text(b,"name",100));
                long major=id(b,"majorId"); active("major",major); fields.put("major_id",major);fields.put("entry_year",integer(b,"entryYear",2000,2200));fields.put("enabled",enabled(b));
                if(b.containsKey("mentorTeacherId")){
                    Object mentor=b.get("mentorTeacherId");Long mentorId=mentor==null||mentor.toString().isBlank()?null:id(b,"mentorTeacherId");
                    if(mentorId!=null)require(db.count("SELECT COUNT(*) FROM teacher t JOIN sys_user u ON u.id=t.user_id WHERE t.id=? AND t.enabled=TRUE AND u.enabled=TRUE",mentorId)==1,"INACTIVE_REVIEWER","班级负责教师须为启用账号");
                    fields.put("mentor_teacher_id",mentorId);
                }
                if(old!=null&&db.count("SELECT COUNT(*) FROM student WHERE class_id=?",id)>0&&(old.id("major_id")!=major||old.id("entry_year")!=((Number)fields.get("entry_year")).longValue()))throw BusinessException.conflict("CLASS_IN_USE","已有学生的班级不能直接修改专业或入学年份");
            }
            case "students","teachers" -> {
                keys(b,"name","studentNo","teacherNo","classId","enabled","version");fields.put("name",text(b,"name",80));fields.put(type.equals("students")?"student_no":"teacher_no",text(b,type.equals("students")?"studentNo":"teacherNo",32));fields.put("enabled",enabled(b));
                if(type.equals("students")){long cls=id(b,"classId");active("school_class",cls);fields.put("class_id",cls);}
                if(old.yes("enabled")!=enabled(b))db.update("UPDATE sys_user SET enabled=?,credential_version=credential_version+1 WHERE id=?",enabled(b),old.id("user_id"));
            }
            case "courses" -> {
                keys(b,"code","name","description","credits","category","enabled","version");fields.put("code",text(b,"code",32));fields.put("name",text(b,"name",100));
                Object desc=b.getOrDefault("description","");require(desc instanceof String&&((String)desc).length()<=2000,"INVALID_FIELD","课程说明过长");fields.put("description",desc);
                fields.put("credits",decimal(b,"credits",new BigDecimal("0.5"),new BigDecimal("99.5"),true));fields.put("category",choice(b,"category","REQUIRED","ELECTIVE"));fields.put("enabled",enabled(b));
            }
            case "curriculum-plans" -> {keys(b,"majorId","entryYear","electiveCreditTarget","version");long major=id(b,"majorId");active("major",major);fields.put("major_id",major);fields.put("entry_year",integer(b,"entryYear",2000,2200));fields.put("elective_credit_target",decimal(b,"electiveCreditTarget",BigDecimal.ZERO,new BigDecimal("999.5"),true));}
            case "terms" -> termFields(b,old,fields);
            default -> throw BusinessException.missing();
        }
        if(id==null) {
            id=db.insert("INSERT INTO "+t+"("+String.join(",",fields.keySet())+") VALUES("+String.join(",",Collections.nCopies(fields.size(),"?"))+")",fields.values().toArray());
        } else {
            List<Object> values=new ArrayList<>(fields.values());values.add(id);
            db.update("UPDATE "+t+" SET "+String.join(",",fields.keySet().stream().map(k->k+"=?").toList())+",version=version+1 WHERE id=?",values.toArray());
        }
        audit.record(actor.id(),old==null?"CATALOG_CREATED":"CATALOG_UPDATED",t.toUpperCase(Locale.ROOT),id,null);
        return get(type,id);
    }
    public void active(String table,long id) {var row=db.one("SELECT * FROM "+table+" WHERE id=?",id);require(row.yes("enabled"),"INACTIVE_RECORD","关联资料已停用");}
    private void termFields(Map<String,Object>b,CampusStore.Row old,Map<String,Object> f) {
        keys(b,"code","name","startDate","weekCount","selectionStart","selectionEnd","dropEnd","gradingStart","creditLimit","passScore","status","version");
        if(old!=null&&old.text("status").equals("ARCHIVED"))throw BusinessException.conflict("TERM_ARCHIVED","归档学期不能修改");
        f.put("code",text(b,"code",32));f.put("name",text(b,"name",100));f.put("start_date",java.sql.Date.valueOf(date(b,"startDate")));f.put("week_count",integer(b,"weekCount",1,53));
        Instant begin=instant(b,"selectionStart"),end=instant(b,"selectionEnd"),drop=instant(b,"dropEnd"),grade=instant(b,"gradingStart");
        require(begin.isBefore(end)&&!end.isAfter(drop)&&!drop.isAfter(grade),"INVALID_WINDOW","选课、退课和成绩时间顺序不正确");
        f.put("selection_start",Timestamp.from(begin));f.put("selection_end",Timestamp.from(end));f.put("drop_end",Timestamp.from(drop));f.put("grading_start",Timestamp.from(grade));
        f.put("credit_limit",decimal(b,"creditLimit",new BigDecimal("0.5"),new BigDecimal("999.5"),true));f.put("pass_score",decimal(b,"passScore",BigDecimal.ZERO,new BigDecimal("100"),false));
        String state=choice(b,"status","PLANNED","ACTIVE","ARCHIVED"); if(old==null)require(state.equals("PLANNED"),"INVALID_STATE","新建学期从计划状态开始");
        if(old!=null) {
            long id=old.id("id");
            if(old.text("status").equals("ACTIVE")&&state.equals("PLANNED"))throw BusinessException.conflict("INVALID_STATE","已启用学期不能退回计划状态");
            if(state.equals("ARCHIVED")) {
                require(old.text("status").equals("ACTIVE"),"INVALID_STATE","只能归档已启用学期");
                long pending=db.count("SELECT COUNT(*) FROM enrollment e JOIN course_offering o ON o.id=e.offering_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE o.term_id=? AND e.status='ENROLLED' AND g.published_at IS NULL",id);
                if(pending>0)throw BusinessException.conflict("GRADES_PENDING","还有"+pending+"条有效修读成绩未发布");
            }
            if(db.count("SELECT COUNT(*) FROM course_offering WHERE term_id=? AND status<>'DRAFT'",id)>0) {
                require(old.get("start_date").toString().equals(f.get("start_date").toString())&&old.id("week_count")==((Number)f.get("week_count")).longValue(),"SCHEDULE_IN_USE","已有发布课程，不能更改教学周定义");
                require(old.decimal("credit_limit").compareTo((BigDecimal)f.get("credit_limit"))==0&&old.decimal("pass_score").compareTo((BigDecimal)f.get("pass_score"))==0,"TERM_RULES_FROZEN","发布课程后的学分上限和及格线不可更改");
            }
            if(db.count("SELECT COUNT(*) FROM grade g JOIN enrollment e ON e.id=g.enrollment_id JOIN course_offering o ON o.id=e.offering_id WHERE o.term_id=?",id)>0)
                require(!drop.isAfter(old.instant("drop_end"))&&!grade.isAfter(old.instant("grading_start")),"GRADING_STARTED","已有成绩后不能重新开放退课或推迟录分时间");
        }
        f.put("status",state);
    }
    public void delete(CampusPrincipal actor,String type,long id,long version) {
        db.gate();String t=table(type);var old=db.one("SELECT * FROM "+t+" WHERE id=? FOR UPDATE",id);CampusStore.version(old,version);
        if(Set.of("students","teachers").contains(type))throw BusinessException.conflict("ARCHIVE_ONLY","人员档案请停用，不直接删除");
        if(type.equals("terms")&&!old.text("status").equals("PLANNED"))throw BusinessException.conflict("ARCHIVE_ONLY","只有计划学期可以删除");
        db.update("DELETE FROM "+t+" WHERE id=?",id);audit.record(actor.id(),"CATALOG_DELETED",t.toUpperCase(Locale.ROOT),id,null);
    }
    public List<Map<String,Object>> prerequisites(long id){get("courses",id);return CampusStore.views(db.rows("SELECT c.id,c.code,c.name FROM course_prerequisite p JOIN course c ON c.id=p.prerequisite_course_id WHERE p.course_id=? ORDER BY c.id",id));}
    public void prerequisites(CampusPrincipal actor,long id,long version,List<Long> targets) {
        db.gate();var course=db.one("SELECT * FROM course WHERE id=?",id);CampusStore.version(course,version);ids(targets);
        for(long target:targets){active("course",target);require(target!=id,"PREREQUISITE_CYCLE","先修课程不能自引用");}
        Map<Long,List<Long>> graph=new HashMap<>();for(var r:db.rows("SELECT * FROM course_prerequisite"))graph.computeIfAbsent(r.id("course_id"),k->new ArrayList<>()).add(r.id("prerequisite_course_id"));graph.put(id,targets);
        require(!cycle(id,graph,new HashSet<>(),new HashSet<>()),"PREREQUISITE_CYCLE","先修关系不能形成循环");
        db.update("DELETE FROM course_prerequisite WHERE course_id=?",id);for(long target:targets)db.update("INSERT INTO course_prerequisite VALUES(?,?)",id,target);
        db.update("UPDATE course SET version=version+1 WHERE id=?",id);audit.record(actor.id(),"PREREQUISITES_UPDATED","COURSE",id,null);
    }
    private boolean cycle(long node,Map<Long,List<Long>> graph,Set<Long> path,Set<Long> visited){if(path.contains(node))return true;if(!visited.add(node))return false;path.add(node);for(long next:graph.getOrDefault(node,List.of()))if(cycle(next,graph,path,visited))return true;path.remove(node);return false;}
    public List<Map<String,Object>> periods(long term){get("terms",term);return CampusStore.views(db.rows("SELECT * FROM period_definition WHERE term_id=? ORDER BY period_no",term));}
    public record Period(int periodNo,LocalTime startTime,LocalTime endTime){}
    public void periods(CampusPrincipal actor,long id,long version,List<Period> periods){
        db.gate();var term=db.term(id);CampusStore.version(term,version);require(!term.text("status").equals("ARCHIVED"),"TERM_ARCHIVED","归档学期不能修改");
        require(db.count("SELECT COUNT(*) FROM course_offering WHERE term_id=? AND status<>'DRAFT'",id)==0,"SCHEDULE_IN_USE","已有发布课程，节次定义不能更改");
        require(periods!=null&&!periods.isEmpty()&&periods.size()<=24,"INVALID_PERIODS","必须定义1至24个节次");var sorted=new ArrayList<>(periods);require(sorted.stream().allMatch(Objects::nonNull),"INVALID_PERIODS","节次不能为空");sorted.sort(Comparator.comparingInt(Period::periodNo));
        Period previous=null;for(var p:sorted){require(p.periodNo()>0&&p.periodNo()<=24&&p.startTime()!=null&&p.endTime()!=null&&p.startTime().isBefore(p.endTime()),"INVALID_PERIODS","节次时间无效");if(previous!=null)require(p.periodNo()>previous.periodNo()&&!p.startTime().isBefore(previous.endTime()),"INVALID_PERIODS","节次重复或时间重叠");previous=p;}
        db.update("DELETE FROM period_definition WHERE term_id=?",id);for(var p:sorted)db.update("INSERT INTO period_definition(term_id,period_no,start_time,end_time) VALUES(?,?,?,?)",id,p.periodNo(),p.startTime(),p.endTime());
        db.update("UPDATE term SET version=version+1 WHERE id=?",id);audit.record(actor.id(),"PERIODS_UPDATED","TERM",id,null);
    }
    public void tags(CampusPrincipal actor,long course,long version,List<Long> tags){db.gate();CampusStore.version(db.one("SELECT * FROM course WHERE id=?",course),version);ids(tags);for(long tag:tags)db.one("SELECT id FROM interest_tag WHERE id=?",tag);db.update("DELETE FROM course_tag WHERE course_id=?",course);for(long tag:tags)db.update("INSERT INTO course_tag VALUES(?,?)",course,tag);db.update("UPDATE course SET version=version+1 WHERE id=?",course);audit.record(actor.id(),"TAGS_UPDATED","COURSE",course,null);}
}
