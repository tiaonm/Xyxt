package cn.campus.academic;

import cn.campus.common.BusinessException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class Input {
    private Input() {}
    public static void require(boolean ok,String code,String message) { if(!ok) throw new BusinessException(400,code,message); }
    public static void keys(Map<String,Object> body,String... keys) { var allowed=Set.of(keys); require(allowed.containsAll(body.keySet()),"INVALID_FIELD","请求包含不支持的字段"); }
    public static String text(Map<String,Object> b,String key,int max) {
        Object v=b.get(key); require(v instanceof String && !((String)v).isBlank() && ((String)v).length()<=max,"INVALID_FIELD",key+"不能为空且不得超过"+max+"字"); return ((String)v).trim();
    }
    public static long integer(Map<String,Object> b,String key,long min,long max) {
        try { Object v=b.get(key); require(v!=null,"INVALID_FIELD",key+"不能为空"); long n=new BigDecimal(v.toString()).longValueExact(); require(n>=min&&n<=max,"INVALID_FIELD",key+"超出范围"); return n; }
        catch(NumberFormatException|ArithmeticException e) { throw new BusinessException(400,"INVALID_FIELD",key+"必须是整数"); }
    }
    public static long id(Map<String,Object> b,String key) { return integer(b,key,1,Long.MAX_VALUE); }
    public static BigDecimal decimal(Map<String,Object> b,String key,BigDecimal min,BigDecimal max,boolean half) {
        try { BigDecimal d=new BigDecimal(Objects.toString(b.get(key),"")); require(d.compareTo(min)>=0&&d.compareTo(max)<=0&&d.stripTrailingZeros().scale()<=1&&(!half||d.remainder(new BigDecimal("0.5")).signum()==0),"INVALID_FIELD",key+"范围或精度不正确"); return d; }
        catch(NumberFormatException e) { throw new BusinessException(400,"INVALID_FIELD",key+"必须是数字"); }
    }
    public static boolean enabled(Map<String,Object> b) { Object v=b.getOrDefault("enabled",true); require(v instanceof Boolean,"INVALID_FIELD","enabled必须为布尔值"); return (Boolean)v; }
    public static String choice(Map<String,Object> b,String key,String... choices) { String s=text(b,key,32); require(Set.of(choices).contains(s),"INVALID_FIELD",key+"取值无效"); return s; }
    public static Instant instant(Map<String,Object> b,String key) { try{return OffsetDateTime.parse(text(b,key,40)).toInstant();}catch(java.time.format.DateTimeParseException e){throw new BusinessException(400,"INVALID_DATE",key+"必须包含时区");} }
    public static LocalDate date(Map<String,Object> b,String key) {try{return LocalDate.parse(text(b,key,10));}catch(java.time.format.DateTimeParseException e){throw new BusinessException(400,"INVALID_DATE",key+"日期无效");}}
    public static List<Long> ids(List<Long> ids) { require(ids!=null&&ids.size()<=100&&ids.stream().allMatch(x->x!=null&&x>0)&&new HashSet<>(ids).size()==ids.size(),"INVALID_LIST","列表含空值、重复值或超出100项"); return ids; }
}
