package cn.testsystem;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;
import static cn.testsystem.Values.*;
import static cn.testsystem.ApiError.require;
@RestController @RequestMapping("/api")
class ExamApi {
 final Db db;final Auth auth;final Bank bank;final ExamService exams;final Analytics analytics;final Scope scope;
 ExamApi(Db db,Auth auth,Bank bank,ExamService exams,Analytics analytics,Scope scope){this.db=db;this.auth=auth;this.bank=bank;this.exams=exams;this.analytics=analytics;this.scope=scope;}

 @GetMapping("/exams") Object list(HttpServletRequest r){
  var u=auth.current(r);
  String sql="SELECT e.*,p.title AS paper_title,c.name AS course_name,tc.name AS class_name,(SELECT COALESCE(SUM(points),0) FROM paper_question WHERE paper_id=e.paper_id) AS total FROM exam e JOIN paper p ON p.id=e.paper_id LEFT JOIN course c ON c.id=e.course_id LEFT JOIN teaching_class tc ON tc.id=e.class_id";
  if("STUDENT".equals(u.role())){
   List<Object> params=new ArrayList<>();params.add(u.id());
   String visible=Scope.studentExamVisibleSql("e",u.id(),params);
   var rows=db.all(sql+" WHERE EXISTS(SELECT 1 FROM exam_invitee v WHERE v.exam_id=e.id AND v.user_id=?) OR (e.parent_id IS NULL AND "+visible+") ORDER BY e.start_ms DESC",params.toArray());
   if(!rows.isEmpty()){
    List<Object> marks=new ArrayList<>();marks.add(u.id());StringBuilder in=new StringBuilder();
    for(var row:rows){if(in.length()>0)in.append(',');in.append('?');marks.add(l(row,"id"));}
    Map<Long,Map<String,Object>> mine=new HashMap<>();
    for(var a:db.all("SELECT id,exam_id,state,deadline_ms,score FROM attempt WHERE student_id=? AND exam_id IN ("+in+")",marks.toArray()))mine.put(l(a,"exam_id"),a);
    for(var row:rows){var a=mine.get(l(row,"id"));if(a!=null){if(!Boolean.TRUE.equals(row.get("released")))a.put("score",null);row.put("attempt",a);}}
   }
   return rows;
  }
  if("ADMIN".equals(u.role()))return db.all(sql+" ORDER BY e.id DESC");
  List<Object> params=new ArrayList<>();String cond=Scope.teacherExamSql("e",u.id(),params);
  return db.all(sql+" WHERE "+cond+" ORDER BY e.id DESC",params.toArray());
 }

 @PostMapping("/exams") @Transactional Object create(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");boolean admin="ADMIN".equals(u.role());
  long pid=id(m,"paperId");var paper=db.one("SELECT * FROM paper WHERE id=?",pid);if(!scope.canAccessPaper(u,paper))throw new ApiError(403,"不能使用该试卷发布考试");
  require(db.count("SELECT COUNT(*) FROM paper_question WHERE paper_id=?",pid)>0,"试卷为空");
  String title=str(m,"title",150,true);long start=num(m,"startMs",0,4102444800000L),end=num(m,"endMs",1,4102444800000L);int duration=(int)num(m,"durationMin",1,600);
  require(end>start&&end>System.currentTimeMillis(),"考试时间无效");require(end-start>=duration*60000L,"考试窗口短于考试时长");
  Long parent=m.get("parentId")==null?null:id(m,"parentId");
  Long courseId=Bank.rawCourseId(m.get("courseId")),classId=Bank.rawCourseId(m.get("classId"));
  List<Long> invitees=new ArrayList<>();
  if(parent!=null){
   var old=scope.requireExamAccess(u,parent);require(Boolean.TRUE.equals(old.get("released")),"原考试尚未发布成绩");
   if(courseId==null)courseId=Scope.nullableLong(old,"course_id");
   if(classId==null)classId=Scope.nullableLong(old,"class_id");
   for(Object o:Values.list(m,"studentIds",500)){long sid=id(map("id",o),"id");require(db.count("SELECT COUNT(*) FROM app_user WHERE id=? AND role='STUDENT' AND active=TRUE",sid)==1,"补考学生无效");if(!admin)require(scope.teacherHasStudent(u.id(),sid),"补考学生须在自己负责的班级内");if(!invitees.contains(sid))invitees.add(sid);}
   require(!invitees.isEmpty(),"请选择补考学生");
  }
  if(classId!=null){var cls=db.one("SELECT * FROM teaching_class WHERE id=?",classId);require(Boolean.TRUE.equals(cls.get("active")),"班级已停用");if(courseId==null)courseId=l(cls,"course_id");else require(l(cls,"course_id")==courseId,"班级不属于所选课程");}
  if(courseId!=null){require(db.count("SELECT COUNT(*) FROM course WHERE id=? AND active=TRUE",courseId)==1,"课程不存在或已停用");if(!admin)require(scope.teachesCourse(u.id(),courseId),"只能为自己负责的课程发布考试");}
  if(classId!=null&&!admin)require(scope.teachesClass(u.id(),classId),"只能为自己负责的班级发布考试");
  long id=db.insert("INSERT INTO exam(paper_id,title,creator_id,start_ms,end_ms,duration_min,parent_id,course_id,class_id) VALUES(?,?,?,?,?,?,?,?,?)",pid,title,u.id(),start,end,duration,parent,courseId,classId);
  for(long sid:invitees)db.run("INSERT INTO exam_invitee(exam_id,user_id) VALUES(?,?)",id,sid);
  db.log(u.id(),"EXAM_PUBLISH","考试 "+id);return map("id",id);
 }
 @PostMapping("/exams/{id}/start") Object start(@PathVariable long id,HttpServletRequest r){var u=auth.current(r,"STUDENT");return map("id",exams.start(id,u.id()));}
 @GetMapping("/attempts/{id}") Object detail(@PathVariable long id,HttpServletRequest r){return exams.detail(id,auth.current(r,"STUDENT").id());}
 @PutMapping("/attempts/{id}/answers") Object save(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){return exams.save(id,auth.current(r,"STUDENT").id(),obj(m.get("answers")),false);}
 @PostMapping("/attempts/{id}/submit") Object submit(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){return exams.save(id,auth.current(r,"STUDENT").id(),obj(m.getOrDefault("answers",Map.of())),true);}
 @Scheduled(fixedDelay=5000) void expired(){for(var a:db.all("SELECT id FROM attempt WHERE state='IN_PROGRESS' AND deadline_ms<=? LIMIT 200",System.currentTimeMillis())){try{exams.timeout(l(a,"id"));}catch(Exception e){System.err.println("自动交卷重试: "+l(a,"id"));}}}
 @GetMapping("/exams/{id}/attempts") Object attempts(@PathVariable long id,HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");scope.requireExamAccess(u,id);return db.all("SELECT a.*,u.username,u.display_name FROM attempt a JOIN app_user u ON u.id=a.student_id WHERE a.exam_id=? ORDER BY a.id",id);}
 @GetMapping("/review/{aid}") Object review(@PathVariable long aid,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var a=db.one("SELECT * FROM attempt WHERE id=?",aid);scope.requireExamAccess(u,l(a,"exam_id"));
  require(!"IN_PROGRESS".equals(a.get("state")),"尚未交卷");
  return map("attempt",a,"released",exams.exam(l(a,"exam_id")).get("released"),"questions",exams.fullRows(a).stream().map(row->{var q=parse((String)row.get("snapshot_json"));row.remove("snapshot_json");row.put("question",q);return row;}).toList());
 }
 @PutMapping("/review/{aid}/{qid}") Object grade(@PathVariable long aid,@PathVariable long qid,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var a=db.one("SELECT * FROM attempt WHERE id=?",aid);scope.requireExamAccess(u,l(a,"exam_id"));
  return exams.review(aid,qid,(int)num(m,"score",0,100),str(m,"reason",1000,true),u.id());
 }
 @PostMapping("/exams/{id}/release") Object release(@PathVariable long id,HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");scope.requireExamAccess(u,id);return exams.release(id,u.id());}
 @PostMapping("/exams/{id}/end") @Transactional Object end(@PathVariable long id,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var e=scope.requireExamAccess(u,id);
  require(!Boolean.TRUE.equals(e.get("released")),"成绩已发布，不能修改考试");
  long now=System.currentTimeMillis();require(now>=l(e,"start_ms"),"考试尚未开始，不能结束");
  if(now<l(e,"end_ms"))db.run("UPDATE exam SET end_ms=? WHERE id=?",now,id);
  exams.finishExamAttempts(id);db.log(u.id(),"EXAM_END","提前结束考试 "+id);
  return map("ok",true,"endMs",Math.min(now,l(e,"end_ms")));
 }
 @GetMapping("/students") Object students(HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");if("ADMIN".equals(u.role()))return db.all("SELECT id,display_name,username FROM app_user WHERE active=TRUE AND role='STUDENT' ORDER BY id");return scope.teacherStudents(u.id());}
 @GetMapping("/statistics") Object statistics(HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");return analytics.overview(u);}

 @GetMapping("/learning") Object learning(HttpServletRequest r){
  var u=auth.current(r,"STUDENT");var results=db.all("SELECT a.id,e.title,a.score,(SELECT SUM(points) FROM paper_question WHERE paper_id=e.paper_id) AS total,a.submitted_ms FROM attempt a JOIN exam e ON a.exam_id=e.id WHERE a.student_id=? AND a.state='GRADED' AND e.released=TRUE ORDER BY a.submitted_ms DESC",u.id());
  var rows=db.all("SELECT r.*,pq.points,pq.snapshot_json,e.title FROM response r JOIN attempt a ON a.id=r.attempt_id JOIN exam e ON e.id=a.exam_id JOIN paper_question pq ON pq.paper_id=e.paper_id AND pq.question_id=r.question_id WHERE a.student_id=? AND a.state='GRADED' AND e.released=TRUE",u.id());
  var nodes=db.all("SELECT * FROM knowledge ORDER BY id");Map<Long,String> knowledgeNames=new HashMap<>();for(var node:nodes)knowledgeNames.put(l(node,"id"),(String)node.get("name"));
  Map<Long,int[]> sums=new LinkedHashMap<>();List<Map<String,Object>> wrong=new ArrayList<>();
  for(var row:rows){var q=parse((String)row.get("snapshot_json"));long kid=l(q,"knowledgeId");int[] tally=sums.computeIfAbsent(kid,k->new int[2]);tally[0]+=i(row,"score");tally[1]+=i(row,"points");if(i(row,"score")<i(row,"points"))wrong.add(map("attemptId",row.get("attempt_id"),"question",q,"response",row.get("response_text"),"score",row.get("score"),"points",row.get("points"),"reason",row.get("review_reason"),"exam",row.get("title"),"knowledgeId",kid,"knowledgeName",knowledgeNames.getOrDefault(kid,"知识点 "+kid)));}
  List<Map<String,Object>> mastery=new ArrayList<>();for(var node:nodes){long kid=l(node,"id");int[] t=sums.get(kid);if(t!=null)mastery.add(map("id",kid,"name",node.get("name"),"mastery",Math.round(100.0*t[0]/t[1]),"earned",t[0],"possible",t[1]));}
  mastery.sort(Comparator.comparingLong(x->l(x,"mastery")));List<Map<String,Object>> weak=new ArrayList<>();
  for(var k:mastery){if(l(k,"mastery")>=80||weak.size()>=5)break;weak.add(k);}
  Map<Long,List<Map<String,Object>>> preMap=new HashMap<>();
  if(!weak.isEmpty()){
   List<Object> params=new ArrayList<>();StringBuilder marks=new StringBuilder();
   for(var k:weak){if(marks.length()>0)marks.append(',');marks.append('?');params.add(l(k,"id"));}
   for(var row:db.all("SELECT e.from_id AS kid,k.id,k.name FROM knowledge_edge e JOIN knowledge k ON k.id=e.to_id WHERE e.from_id IN ("+marks+") ORDER BY e.from_id,k.id",params.toArray()))
    preMap.computeIfAbsent(l(row,"kid"),x->new ArrayList<>()).add(map("id",row.get("id"),"name",row.get("name")));
  }
  List<Map<String,Object>> rec=new ArrayList<>();
  for(var k:weak){
   long kid=l(k,"id");
   List<Object> pv=new ArrayList<>();pv.add(kid);
   String visible=Scope.studentExamVisibleSql("e",u.id(),pv);
   long practiceCount=db.count("SELECT COUNT(*) FROM question q WHERE q.active=TRUE AND q.knowledge_id=? AND EXISTS(SELECT 1 FROM paper_question pq JOIN exam e ON e.paper_id=pq.paper_id WHERE pq.question_id=q.id AND e.released=TRUE AND "+visible+") AND NOT EXISTS(SELECT 1 FROM paper_question pq JOIN exam e ON e.paper_id=pq.paper_id WHERE pq.question_id=q.id AND e.released=FALSE)",pv.toArray());
   rec.add(map("id",kid,"name",k.get("name"),"mastery",k.get("mastery"),"prerequisites",preMap.getOrDefault(kid,List.of()),"practiceCount",practiceCount,"reason","已发布考试得分率低于 80%，建议复习该知识点和关联基础。"));
  }
  return map("results",results,"wrong",wrong,"mastery",mastery,"recommendations",rec);
 }
 @GetMapping("/practice/{kid}") Object practice(@PathVariable long kid,HttpServletRequest r){
  var u=auth.current(r,"STUDENT");
  // 只开放：学生所在课程/通用考试中已发布，且不属于任何未发布考试的题目。
  List<Object> pv=new ArrayList<>();pv.add(kid);
  String visible=Scope.studentExamVisibleSql("e",u.id(),pv);
  String sql="SELECT q.id,q.stem,q.type,q.difficulty,q.options_json FROM question q WHERE q.active=TRUE AND q.knowledge_id=? AND EXISTS(SELECT 1 FROM paper_question pq JOIN exam e ON e.paper_id=pq.paper_id WHERE pq.question_id=q.id AND e.released=TRUE AND "+visible+") AND NOT EXISTS(SELECT 1 FROM paper_question pq JOIN exam e ON e.paper_id=pq.paper_id WHERE pq.question_id=q.id AND e.released=FALSE) ORDER BY q.id LIMIT 10";
  return db.all(sql,pv.toArray()).stream().map(row->{row.put("options",strings((String)row.remove("options_json")));return row;}).toList();
 }
 @PostMapping("/practice/{qid}") Object check(@PathVariable long qid,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"STUDENT");
  List<Object> pv=new ArrayList<>();pv.add(qid);
  String visible=Scope.studentExamVisibleSql("e",u.id(),pv);
  var q=db.one("SELECT q.* FROM question q WHERE q.id=? AND q.active=TRUE AND EXISTS(SELECT 1 FROM paper_question pq JOIN exam e ON e.paper_id=pq.paper_id WHERE pq.question_id=q.id AND e.released=TRUE AND "+visible+") AND NOT EXISTS(SELECT 1 FROM paper_question pq JOIN exam e ON e.paper_id=pq.paper_id WHERE pq.question_id=q.id AND e.released=FALSE)",pv.toArray());
  String response=str(m,"answer",10000,false);return map("answer",q.get("answer"),"rubric",q.get("rubric"),"correct",q.get("type").equals("SUBJECTIVE")?null:Bank.normalize(response).equals(q.get("answer")));
 }
}
