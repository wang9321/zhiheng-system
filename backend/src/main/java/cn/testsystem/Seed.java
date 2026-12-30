package cn.testsystem;
import org.springframework.boot.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
@Component
@Order(1)
class Seed implements ApplicationRunner {
 final Db db;final Auth auth;final String password;
 Seed(Db db,Auth auth,@Value("${app.admin-password}") String password){this.db=db;this.auth=auth;this.password=password;}
 @Override @Transactional public void run(ApplicationArguments args){
  if(db.count("SELECT COUNT(*) FROM app_user")>0)return;
  if(password==null||password.isBlank())throw new IllegalStateException("首次启动请设置 ADMIN_PASSWORD（至少 8 字节）后重试");
  Users.validPassword(password);
  db.insert("INSERT INTO app_user(username,display_name,password_hash,role) VALUES(?,?,?,?)","admin","系统管理员",auth.passwords.encode(password),"ADMIN");
 }
}
