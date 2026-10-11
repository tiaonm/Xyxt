import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Runs only against the isolated migration builder, never the live port 3307. */
class ResetMigrationPasswords {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Account list output required");
        var output=Path.of(args[0]);
        if (Files.exists(output)) throw new IllegalStateException("Refusing to overwrite account list");
        var passwords=new BCryptPasswordEncoder(12);
        var random=new SecureRandom();
        var lines=new ArrayList<String>();
        lines.add("账号\t角色\t状态\t初始密码\t首次登录必须改密");
        try(var db=DriverManager.getConnection("jdbc:mysql://127.0.0.1:13309/campus?allowPublicKeyRetrieval=true&sslMode=DISABLED", "campus_app",System.getenv("MIGRATION_DB_PASSWORD"))) {
            try(var s=db.createStatement();var r=s.executeQuery("SELECT @@port,DATABASE(),CURRENT_USER()")) {
                r.next(); if(r.getInt(1)!=13309 || !"campus".equals(r.getString(2)) || !r.getString(3).startsWith("campus_app@")) throw new IllegalStateException("Not isolated migration builder");
            }
            db.setAutoCommit(false);
            try {
                var found=new HashSet<String>();
                try(var select=db.createStatement();var rows=select.executeQuery("SELECT id,username,role,enabled FROM sys_user ORDER BY id");var update=db.prepareStatement("UPDATE sys_user SET password_hash=?,must_change_password=TRUE,credential_version=credential_version+1 WHERE id=?")) {
                    while(rows.next()) {
                        String username=rows.getString("username"); String normalized=username.toLowerCase(Locale.ROOT);
                        String password;
                        if(Set.of("guangliyuan","jiaoshi").contains(normalized)) {password="admin";found.add(normalized);}
                        else if(normalized.equals("fengkaimao")) {password="123456";found.add(normalized);}
                        else {byte[] bytes=new byte[18];random.nextBytes(bytes);password="Move9!"+HexFormat.of().formatHex(bytes);}
                        String hash=passwords.encode(password);
                        if(!passwords.matches(password,hash)) throw new IllegalStateException("Password hash verification failed");
                        update.setString(1,hash);update.setLong(2,rows.getLong("id"));update.executeUpdate();
                        lines.add(username+"\t"+rows.getString("role")+"\t"+(rows.getBoolean("enabled")?"启用":"停用")+"\t"+password+"\t是");
                    }
                }
                if(found.size()!=3) throw new IllegalStateException("Requested accounts are missing");
                try(var s=db.createStatement()) {s.executeUpdate("DELETE FROM auth_login_guard");}
                // Save before commit: a file error must not leave unrecorded random passwords.
                Files.write(output,lines,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
                db.commit();
                System.out.println("PASS: initialized "+(lines.size()-1)+" passwords, verified BCrypt hashes; all accounts require first password change. Existing enabled flags preserved.");
            } catch(Exception e) {db.rollback();throw e;}
        }
    }
}
