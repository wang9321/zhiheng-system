package cn.testsystem;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import static cn.testsystem.Values.*;
import static cn.testsystem.ApiError.require;
@RestController @RequestMapping("/api")
class Users {
 final Db db; final Auth auth; final org.springframework.boot.availability.ApplicationAvailability availability;
 // 账号维度防定向爆破；IP 维度只做宽松兜底，避免 NAT/反向代理下误伤全站。
 final RateLimit userLimits=new RateLimit(5*60_000,10), ipLimits=new RateLimit(60_000,100);
 static final SecureRandom RANDOM=new SecureRandom();
 static final String PASSWORD_ALPHABET="ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
 Users(Db db,Auth auth,org.springframework.boot.availability.ApplicationAvailability availability){this.db=db;this.auth=auth;this.availability=availability;}
 @PostMapping("/login") Object login(@RequestBody Map<String,Object> m,HttpServletRequest r){
  checkReady();String user=str(m,"username",64,true),pass=secret(m,"password",72,true),ip=r.getRemoteAddr(),ukey=user.toLowerCase(Locale.ROOT);
  if(userLimits.blocked(ukey)||ipLimits.blocked(ip)){db.log(null,"LOGIN_BLOCKED",Retriever.clip(user,80)+" 尝试过多");throw new ApiError(429,"尝试过多，请稍后重试");}
  var rows=db.all("SELECT * FROM app_user WHERE username=? AND active=TRUE",user);
  String hash=rows.isEmpty()?auth.dummyHash:(String)rows.get(0).get("password_hash");
  // BCrypt 校验放在锁外，避免并发登录串行化；不存在的账号也做一次等时校验，降低账号枚举的时间差。
  boolean ok=pass.getBytes(StandardCharsets.UTF_8).length<=72&&auth.passwords.matches(pass,hash);
  if(rows.isEmpty()||!ok){userLimits.hit(ukey);ipLimits.hit(ip);db.log(rows.isEmpty()?null:l(rows.get(0),"id"),"LOGIN_FAIL","账号或密码错误");throw new ApiError(401,"账号或密码错误");}
  userLimits.reset(ukey);var u=auth.from(rows.get(0));db.log(u.id(),"LOGIN","登录");return map("token",auth.token(u),"user",u);
 }
 void checkReady(){if(availability.getReadinessState()!=org.springframework.boot.availability.ReadinessState.ACCEPTING_TRAFFIC)throw new ApiError(503,"系统正在初始化，请稍后重试");}
 @GetMapping("/health") Object health(){checkReady();return map("status","ok");}
 @GetMapping("/me") Object me(HttpServletRequest r){return auth.current(r);}
 @PostMapping("/password") @Transactional Object password(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r);String old=secret(m,"oldPassword",72,true),next=secret(m,"password",72,true);validPassword(next);
  var row=db.one("SELECT * FROM app_user WHERE id=? FOR UPDATE",u.id());
  require(old.getBytes(StandardCharsets.UTF_8).length<=72&&auth.passwords.matches(old,(String)row.get("password_hash")),"旧密码错误");
  db.run("UPDATE app_user SET password_hash=?,token_version=token_version+1 WHERE id=?",auth.passwords.encode(next),u.id());db.log(u.id(),"PASSWORD","修改密码");return map("ok",true);
 }
 static void validPassword(String p){require(p.length()>=8&&p.getBytes(StandardCharsets.UTF_8).length<=72,"密码需 8–72 字节");}
 @GetMapping("/users") Object users(HttpServletRequest r){auth.current(r,"ADMIN");return db.all("SELECT id,username,display_name,role,active FROM app_user ORDER BY id");}
 @PostMapping("/users") @Transactional Object add(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");String name=str(m,"username",64,true),display=str(m,"displayName",80,true),role=str(m,"role",20,true),pass=secret(m,"password",72,true);require(name.matches("[A-Za-z0-9_.-]{3,64}"),"用户名仅允许字母数字及 _.-");require(List.of("TEACHER","STUDENT","ADMIN").contains(role),"无效角色");validPassword(pass);
  long id=db.insert("INSERT INTO app_user(username,display_name,password_hash,role) VALUES(?,?,?,?)",name,display,auth.passwords.encode(pass),role);db.log(u.id(),"USER_CREATE","用户 "+id);return map("id",id);
 }
 /** 学生批量导入：可选择统一初始密码，留空则逐人生成随机密码并在响应中一次性返回。 */
 @PostMapping("/users/import") @Transactional Object importStudents(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");var raws=list(m,"users",500);require(!raws.isEmpty(),"导入名单不能为空");
  String shared=secret(m,"password",72,false);if(!shared.isBlank())validPassword(shared);
  Set<String> seen=new HashSet<>();List<Map<String,Object>> credentials=new ArrayList<>();int enrolled=0;
  for(int idx=0;idx<raws.size();idx++){
   int line=idx+1;var row=obj(raws.get(idx));
   String name=str(row,"username",64,true),display=str(row,"displayName",80,true),className=str(row,"className",120,false);
   require(name.matches("[A-Za-z0-9_.-]{3,64}"),"第 "+line+" 行：用户名仅允许字母数字及 _.-");
   require(seen.add(name.toLowerCase(Locale.ROOT)),"第 "+line+" 行：名单内用户名重复 "+name);
   require(db.count("SELECT COUNT(*) FROM app_user WHERE username=?",name)==0,"第 "+line+" 行：用户名已存在 "+name);
   Long classId=null;
   if(!className.isBlank()){
    var classes=db.all("SELECT id FROM teaching_class WHERE name=? AND active=TRUE",className);
    require(classes.size()==1,"第 "+line+" 行：班级不存在或重名 "+className);
    classId=l(classes.get(0),"id");
   }
   String pass=shared.isBlank()?randomPassword(10):shared;validPassword(pass);
   long id=db.insert("INSERT INTO app_user(username,display_name,password_hash,role) VALUES(?,?,?,?)",name,display,auth.passwords.encode(pass),"STUDENT");
   if(classId!=null){db.run("INSERT INTO class_student(class_id,student_id) VALUES(?,?)",classId,id);enrolled++;}
   if(shared.isBlank())credentials.add(map("username",name,"displayName",display,"initialPassword",pass));
  }
  db.log(u.id(),"USER_IMPORT","批量导入学生 "+raws.size()+" 人，加入班级 "+enrolled+" 人次");
  return map("count",raws.size(),"enrolled",enrolled,"credentials",credentials);
 }
 static String randomPassword(int length){StringBuilder b=new StringBuilder();for(int i=0;i<length;i++)b.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));return b.toString();}
 @PutMapping("/users/{id}") @Transactional Object edit(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");require(u.id()!=id,"请不要停用或重置当前管理员");var row=db.one("SELECT * FROM app_user WHERE id=? FOR UPDATE",id);boolean active=Boolean.TRUE.equals(m.get("active"));String display=str(m,"displayName",80,true),pass=secret(m,"password",72,false);if(!pass.isBlank()){validPassword(pass);db.run("UPDATE app_user SET password_hash=? WHERE id=?",auth.passwords.encode(pass),id);}
  db.run("UPDATE app_user SET display_name=?,active=?,token_version=token_version+1 WHERE id=?",display,active,id);db.log(u.id(),"USER_EDIT","用户 "+id);return map("ok",true);
 }
 /** 管理员看全部日志；教师仅看自己的操作记录（含管理员代管标记）。 */
 @GetMapping("/logs") Object logs(HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");
  String base="SELECT l.*,u.display_name,u.username FROM audit_log l LEFT JOIN app_user u ON u.id=l.actor_id";
  var rows="ADMIN".equals(u.role())?db.all(base+" ORDER BY l.id DESC LIMIT 500"):db.all(base+" WHERE l.actor_id=? ORDER BY l.id DESC LIMIT 500",u.id());
  for(var row:rows)Db.markProxy(row);
  return rows;
 }
}
