package cn.testsystem;

import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import static cn.testsystem.Values.*;
import static cn.testsystem.ApiError.require;

/** 课程、教学班与学生名单：管理员维护组织关系，教师只读自己负责的班级。 */
@RestController @RequestMapping("/api")
class Courses {
 final Db db;final Auth auth;final Scope scope;
 Courses(Db db,Auth auth,Scope scope){this.db=db;this.auth=auth;this.scope=scope;}

 @GetMapping("/courses") Object courses(HttpServletRequest r){
  var u=auth.current(r);
  var courses=db.all("SELECT * FROM course ORDER BY id");
  var classes=db.all("SELECT tc.*,u.display_name AS teacher_name,(SELECT COUNT(*) FROM class_student cs JOIN app_user s ON s.id=cs.student_id WHERE cs.class_id=tc.id AND s.active=TRUE) AS student_count FROM teaching_class tc LEFT JOIN app_user u ON u.id=tc.teacher_id ORDER BY tc.id");
  Set<Long> enrolledClassIds=new HashSet<>();
  if("STUDENT".equals(u.role()))for(var row:db.all("SELECT class_id FROM class_student WHERE student_id=?",u.id()))enrolledClassIds.add(l(row,"class_id"));
  List<Map<String,Object>> out=new ArrayList<>();
  for(var course:courses){
   long cid=l(course,"id");List<Map<String,Object>> visible=new ArrayList<>();
   for(var cls:classes){
    if(l(cls,"course_id")!=cid)continue;
    boolean ok;
    if("ADMIN".equals(u.role()))ok=true;
    else if("TEACHER".equals(u.role()))ok=Boolean.TRUE.equals(cls.get("active"))&&cls.get("teacher_id")!=null&&l(cls,"teacher_id")==u.id();
    else ok=Boolean.TRUE.equals(cls.get("active"))&&enrolledClassIds.contains(l(cls,"id"));
    if(ok)visible.add(cls);
   }
   if(!"ADMIN".equals(u.role())&&visible.isEmpty())continue;
   out.add(map("id",cid,"name",course.get("name"),"description",course.get("description"),"active",course.get("active"),"classes",visible));
  }
  return out;
 }

 @PostMapping("/courses") @Transactional Object addCourse(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");String name=str(m,"name",120,true),desc=str(m,"description",500,false);
  require(db.count("SELECT COUNT(*) FROM course WHERE name=?",name)==0,"课程名称已存在");
  long id=db.insert("INSERT INTO course(name,description) VALUES(?,?)",name,desc);db.log(u.id(),"COURSE_ADD","课程 "+name);return map("id",id);
 }

 @PutMapping("/courses/{id}") @Transactional Object editCourse(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");String name=str(m,"name",120,true),desc=str(m,"description",500,false);boolean active=Boolean.TRUE.equals(m.get("active"));
  require(db.count("SELECT COUNT(*) FROM course WHERE id=?",id)==1,"课程不存在");
  require(db.count("SELECT COUNT(*) FROM course WHERE name=? AND id<>?",name,id)==0,"课程名称已存在");
  db.run("UPDATE course SET name=?,description=?,active=? WHERE id=?",name,desc,active,id);db.log(u.id(),"COURSE_EDIT","课程 "+id);return map("ok",true);
 }

 void validTeacher(long teacherId){require(db.count("SELECT COUNT(*) FROM app_user WHERE id=? AND role='TEACHER' AND active=TRUE",teacherId)==1,"授课教师无效");}

 @PostMapping("/classes") @Transactional Object addClass(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");long courseId=id(m,"courseId"),teacherId=id(m,"teacherId");String name=str(m,"name",120,true);
  require(db.count("SELECT COUNT(*) FROM course WHERE id=? AND active=TRUE",courseId)==1,"课程不存在或已停用");
  require(db.count("SELECT COUNT(*) FROM teaching_class WHERE name=?",name)==0,"班级名称已存在（需全局唯一）");
  validTeacher(teacherId);
  long id=db.insert("INSERT INTO teaching_class(course_id,name,teacher_id) VALUES(?,?,?)",courseId,name,teacherId);db.log(u.id(),"CLASS_ADD","班级 "+name);return map("id",id);
 }

 @PutMapping("/classes/{id}") @Transactional Object editClass(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");String name=str(m,"name",120,true);long teacherId=id(m,"teacherId");boolean active=Boolean.TRUE.equals(m.get("active"));
  require(db.count("SELECT COUNT(*) FROM teaching_class WHERE id=?",id)==1,"班级不存在");
  require(db.count("SELECT COUNT(*) FROM teaching_class WHERE name=? AND id<>?",name,id)==0,"班级名称已存在（需全局唯一）");
  validTeacher(teacherId);
  db.run("UPDATE teaching_class SET name=?,teacher_id=?,active=? WHERE id=?",name,teacherId,active,id);db.log(u.id(),"CLASS_EDIT","班级 "+id);return map("ok",true);
 }

 @GetMapping("/classes/{id}/students") Object roster(@PathVariable long id,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var cls=db.one("SELECT * FROM teaching_class WHERE id=?",id);
  if(!"ADMIN".equals(u.role())&&!scope.teachesClass(u.id(),id))throw new ApiError(403,"没有权限查看该班级");
  return db.all("SELECT s.id,s.username,s.display_name FROM class_student cs JOIN app_user s ON s.id=cs.student_id WHERE cs.class_id=? ORDER BY s.id",id);
 }

 @PostMapping("/classes/{id}/students") @Transactional Object enroll(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");var cls=db.one("SELECT * FROM teaching_class WHERE id=?",id);require(Boolean.TRUE.equals(cls.get("active")),"班级已停用");
  var raw=list(m,"studentIds",500);int added=0;
  for(Object o:raw){
   long sid=((Number)o).longValue();require(db.count("SELECT COUNT(*) FROM app_user WHERE id=? AND role='STUDENT' AND active=TRUE",sid)==1,"学生账号无效："+sid);
   if(db.count("SELECT COUNT(*) FROM class_student WHERE class_id=? AND student_id=?",id,sid)==0){db.run("INSERT INTO class_student(class_id,student_id) VALUES(?,?)",id,sid);added++;}
  }
  db.log(u.id(),"CLASS_STUDENTS_ADD","班级 "+id+" 加入 "+added+" 人");return map("added",added);
 }

 @DeleteMapping("/classes/{id}/students/{sid}") @Transactional Object remove(@PathVariable long id,@PathVariable long sid,HttpServletRequest r){
  var u=auth.current(r,"ADMIN");
  int removed=db.run("DELETE FROM class_student WHERE class_id=? AND student_id=?",id,sid);
  require(removed==1,"学生不在此班级");
  db.log(u.id(),"CLASS_STUDENT_REMOVE","班级 "+id+" 移除学生 "+sid);return map("ok",true);
 }
}
