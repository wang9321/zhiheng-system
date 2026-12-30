package cn.testsystem;

import java.util.*;
import org.springframework.stereotype.Component;
import static cn.testsystem.Values.*;

/** 数据范围（数据级权限）统一入口：教师仅限所负责的课程/班级，学生仅限所在课程与本人数据。 */
@Component
class Scope {
 final Db db;
 Scope(Db db){this.db=db;}

 List<Long> taughtCourseIds(long teacher){
  return db.all("SELECT DISTINCT course_id FROM teaching_class WHERE teacher_id=? AND active=TRUE ORDER BY course_id",teacher).stream().map(r->l(r,"course_id")).toList();
 }
 boolean teachesCourse(long teacher,long courseId){
  return db.count("SELECT COUNT(*) FROM teaching_class WHERE teacher_id=? AND course_id=? AND active=TRUE",teacher,courseId)>0;
 }
 boolean teachesClass(long teacher,long classId){
  return db.count("SELECT COUNT(*) FROM teaching_class WHERE id=? AND teacher_id=? AND active=TRUE",classId,teacher)>0;
 }
 boolean teacherHasStudent(long teacher,long student){
  return db.count("SELECT COUNT(*) FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id WHERE tc.teacher_id=? AND tc.active=TRUE AND cs.student_id=?",teacher,student)>0;
 }
 List<Map<String,Object>> teacherStudents(long teacher){
  return db.all("SELECT DISTINCT u.id,u.display_name,u.username FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id JOIN app_user u ON u.id=cs.student_id WHERE tc.teacher_id=? AND tc.active=TRUE AND u.active=TRUE AND u.role='STUDENT' ORDER BY u.id",teacher);
 }

 /** 题目可编辑：管理员全部；教师限自己创建的题目，或自己负责课程下的题目；共享题库中他人创建的只读。 */
 boolean canEditQuestion(Auth.User u,Long courseId,Long ownerId){
  if("ADMIN".equals(u.role()))return true;
  if(ownerId!=null&&ownerId==u.id())return true;
  return courseId!=null&&teachesCourse(u.id(),courseId);
 }
 /** 题目可用于组卷/读取：共享题库所有教师可用；课程题库仅该课程教师可用（自己的题目始终可用）。 */
 boolean canUseQuestion(Auth.User u,Long courseId,Long ownerId){
  if("ADMIN".equals(u.role()))return true;
  if(courseId==null)return true;
  if(ownerId!=null&&ownerId==u.id())return true;
  return teachesCourse(u.id(),courseId);
 }

 boolean canAccessPaper(Auth.User u,Map<String,Object> paper){
  if("ADMIN".equals(u.role()))return true;
  if(l(paper,"creator_id")==u.id())return true;
  Long cid=nullableLong(paper,"course_id");
  return cid!=null&&teachesCourse(u.id(),cid);
 }

 /** 校验并返回考试记录；越权返回 403。 */
 Map<String,Object> requireExamAccess(Auth.User u,long examId){
  var e=db.one("SELECT * FROM exam WHERE id=?",examId);
  if("ADMIN".equals(u.role()))return e;
  if(l(e,"creator_id")==u.id())return e;
  Long cid=nullableLong(e,"course_id");
  if(cid!=null&&teachesCourse(u.id(),cid))return e;
  throw new ApiError(403,"没有权限操作该考试");
 }

 /** 学生是否可参加考试：补考须在邀请名单；正式考试为通用考试，或所在班级属于考试范围。 */
 boolean canTakeExam(long student,Map<String,Object> e){
  if(e.get("parent_id")!=null)return db.count("SELECT COUNT(*) FROM exam_invitee WHERE exam_id=? AND user_id=?",l(e,"id"),student)>0;
  Long cid=nullableLong(e,"course_id");
  if(cid==null)return true;
  Long classId=nullableLong(e,"class_id");
  if(classId!=null)return db.count("SELECT COUNT(*) FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id WHERE cs.student_id=? AND tc.id=? AND tc.active=TRUE",student,classId)>0;
  return db.count("SELECT COUNT(*) FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id WHERE cs.student_id=? AND tc.course_id=? AND tc.active=TRUE",student,cid)>0;
 }

 /** 教师考试范围 SQL：自己发布，或自己负责课程下的考试。参数追加到 out。 */
 static String teacherExamSql(String alias,long teacher,List<Object> out){
  out.add(teacher);out.add(teacher);
  return "("+alias+".creator_id=? OR "+alias+".course_id IN (SELECT course_id FROM teaching_class WHERE teacher_id=? AND active=TRUE))";
 }
 /** 学生可见正式考试 SQL（不含补考邀请）：通用考试，或所在班级属于该课程/班级。参数追加到 out。 */
 static String studentExamVisibleSql(String alias,long student,List<Object> out){
  out.add(student);
  return "("+alias+".course_id IS NULL OR EXISTS(SELECT 1 FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id WHERE cs.student_id=? AND tc.course_id="+alias+".course_id AND tc.active=TRUE AND ("+alias+".class_id IS NULL OR "+alias+".class_id=tc.id)))";
 }

 static Long nullableLong(Map<String,Object> row,String key){
  Object v=row.get(key);return v instanceof Number n?n.longValue():null;
 }
}
