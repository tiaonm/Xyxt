package cn.campus.academic;

import cn.campus.common.BusinessException;
import java.sql.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/** Parameterized repository for the academic transaction boundary. SQL identifiers come only from code. */
@Repository
public class CampusStore {
    private final JdbcTemplate jdbc;
    private final ReadModelVersion readVersion;
    public CampusStore(JdbcTemplate jdbc, ReadModelVersion readVersion) { this.jdbc=jdbc; this.readVersion=readVersion; }
    public static class Row extends LinkedHashMap<String,Object> {
        public long id(String key) { return ((Number)get(key)).longValue(); }
        public int number(String key) { return ((Number)get(key)).intValue(); }
        public String text(String key) { return Objects.toString(get(key),""); }
        public BigDecimal decimal(String key) { return new BigDecimal(get(key).toString()); }
        public boolean yes(String key) { return Boolean.TRUE.equals(get(key)) || get(key) instanceof Number n && n.intValue()!=0; }
        public Instant instant(String key) { Object v=get(key); return v instanceof Timestamp t?t.toInstant():((LocalDateTime)v).toInstant(ZoneOffset.UTC); }
    }
    public List<Row> rows(String sql,Object... args) {
        return jdbc.query(sql,(rs,n)-> { Row r=new Row(); var m=rs.getMetaData(); for(int i=1;i<=m.getColumnCount();i++) r.put(m.getColumnLabel(i),rs.getObject(i)); return r; },args);
    }
    public Row optional(String sql,Object... args) { var rows=rows(sql,args); return rows.isEmpty()?null:rows.getFirst(); }
    public Row one(String sql,Object... args) { Row r=optional(sql,args); if(r==null) throw BusinessException.missing(); return r; }
    public long count(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    public int update(String sql,Object... args) { int count=jdbc.update(sql,args); if(count>0)readVersion.changed(); return count; }
    public long insert(String sql,Object... args) {
        var key=new GeneratedKeyHolder();
        jdbc.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS); for(int i=0;i<args.length;i++) s.setObject(i+1,args[i]); return s;},key);
        readVersion.changed();
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    public void gate() { one("SELECT id FROM academic_write_lock WHERE id=1 FOR UPDATE"); }
    public void sharedGate() { one("SELECT id FROM academic_write_lock WHERE id=1 FOR SHARE"); }
    public void lockStudent(long id) { one("SELECT id FROM student WHERE id=? FOR UPDATE",id); }
    public Row lockOffering(long id) { return one("SELECT * FROM course_offering WHERE id=? FOR UPDATE",id); }
    public Row term(long id) { return one("SELECT * FROM term WHERE id=? FOR UPDATE",id); }
    public static void version(Row row,long expected) {
        if(row.id("version")!=expected) throw BusinessException.conflict("VERSION_CONFLICT","数据已更新，请刷新后重试");
    }
    public static Map<String,Object> view(Row row) {
        Map<String,Object> result=new LinkedHashMap<>();
        row.forEach((k,v)-> {
            StringBuilder camel=new StringBuilder(); boolean upper=false;
            for(char c:k.toCharArray()) { if(c=='_') {upper=true;continue;} camel.append(upper?Character.toUpperCase(c):c); upper=false; }
            Object value=v;
            if(v!=null && (k.equals("id") || k.endsWith("_id") || k.equals("updated_by") || k.equals("reviewed_by"))) value=v.toString();
            else if(v instanceof Timestamp t) value=t.toInstant().toString();
            else if(v instanceof LocalDateTime t) value=t.toInstant(ZoneOffset.UTC).toString();
            else if(v instanceof java.sql.Date || v instanceof Time) value=v.toString();
            result.put(camel.toString(),value);
        });
        return result;
    }
    public static List<Map<String,Object>> views(List<Row> rows) { return rows.stream().map(CampusStore::view).toList(); }
    public Map<String,Object> page(String sql,List<Object> args,int page,int pageSize) {
        if(page<1 || page>1000000 || pageSize<1 || pageSize>100) throw new BusinessException(400,"INVALID_PAGINATION","页码或每页数量不正确，每页最多100条");
        long total=count("SELECT COUNT(*) FROM ("+sql+") counted",args.toArray());
        var values=new ArrayList<>(args); values.add(pageSize); values.add((page-1)*pageSize);
        return Map.of("items",views(rows(sql+" LIMIT ? OFFSET ?",values.toArray())),"page",page,"pageSize",pageSize,"total",total);
    }
}
