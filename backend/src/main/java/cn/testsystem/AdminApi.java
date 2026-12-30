package cn.testsystem;

import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import static cn.testsystem.Values.*;

/** 管理员运维接口：平台总览、AI 配置。仅 ADMIN 可访问。 */
@RestController @RequestMapping("/api/admin")
class AdminApi {
 final Db db;final Auth auth;final AiConfig aiConfig;final DataSource ds;
 AdminApi(Db db,Auth auth,AiConfig aiConfig,DataSource ds){this.db=db;this.auth=auth;this.aiConfig=aiConfig;this.ds=ds;}

 @GetMapping("/overview") Object overview(HttpServletRequest r){
  auth.current(r,"ADMIN");
  long since=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
  long now=System.currentTimeMillis();
  Map<String,Object> counts=map(
   "users",db.count("SELECT COUNT(*) FROM app_user WHERE active=TRUE"),
   "admins",db.count("SELECT COUNT(*) FROM app_user WHERE role='ADMIN' AND active=TRUE"),
   "teachers",db.count("SELECT COUNT(*) FROM app_user WHERE role='TEACHER' AND active=TRUE"),
   "students",db.count("SELECT COUNT(*) FROM app_user WHERE role='STUDENT' AND active=TRUE"),
   "courses",db.count("SELECT COUNT(*) FROM course"),
   "classes",db.count("SELECT COUNT(*) FROM teaching_class"),
   "questions",db.count("SELECT COUNT(*) FROM question WHERE active=TRUE"),
   "sharedQuestions",db.count("SELECT COUNT(*) FROM question WHERE active=TRUE AND course_id IS NULL"),
   "exams",db.count("SELECT COUNT(*) FROM exam"),
   "runningExams",db.count("SELECT COUNT(*) FROM exam WHERE released=FALSE AND start_ms<=? AND end_ms>?",now,now),
   "attempts",db.count("SELECT COUNT(*) FROM attempt"),
   "graded",db.count("SELECT COUNT(*) FROM attempt WHERE state='GRADED'"));
  Map<String,Object> today=map(
   "loginSuccess",db.count("SELECT COUNT(*) FROM audit_log WHERE action='LOGIN' AND created_ms>=?",since),
   "loginFailed",db.count("SELECT COUNT(*) FROM audit_log WHERE action='LOGIN_FAIL' AND created_ms>=?",since),
   "loginBlocked",db.count("SELECT COUNT(*) FROM audit_log WHERE action='LOGIN_BLOCKED' AND created_ms>=?",since),
   "aiCalls",db.count("SELECT COUNT(*) FROM audit_log WHERE action IN ('AI_GENERATE','AI_PAPER','AI_REVIEW') AND created_ms>=?",since));
  var recent=db.all("SELECT l.id,l.actor_id,l.actor_role,l.action,l.detail,l.created_ms,u.display_name,u.username FROM audit_log l LEFT JOIN app_user u ON u.id=l.actor_id ORDER BY l.id DESC LIMIT 8");
  for(var row:recent)Db.markProxy(row);
  String product="未知",version="未知";
  try(var c=ds.getConnection()){var md=c.getMetaData();product=md.getDatabaseProductName();version=md.getDatabaseProductVersion();}catch(Exception ignored){}
  return map("counts",counts,"today",today,"recentLogs",recent,"ai",aiConfig.adminView(),"db",map("product",product,"version",version));
 }

 @GetMapping("/ai-config") Object aiConfig(HttpServletRequest r){auth.current(r,"ADMIN");return aiConfig.adminView();}

 @PutMapping("/ai-config") Object updateAi(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");aiConfig.update(m,u.id());return aiConfig.adminView();
 }
}
