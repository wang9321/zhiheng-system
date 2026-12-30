package cn.testsystem;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.testsystem.Values.*;
import static cn.testsystem.ApiError.require;
@Service
class ExamService {
 final Db db;final Bank bank;final Scope scope;
 ExamService(Db db,Bank bank,Scope scope){this.db=db;this.bank=bank;this.scope=scope;}
 Map<String,Object> exam(long id){return db.one("SELECT * FROM exam WHERE id=?",id);}
 boolean eligible(Map<String,Object> e,long student){return scope.canTakeExam(student,e);}
 Map<String,Object> getAttempt(long id,long student,boolean lock){return db.one("SELECT * FROM attempt WHERE id=? AND student_id=?"+(lock?" FOR UPDATE":""),id,student);}
 @Transactional public long start(long examId,long student){
  var e=db.one("SELECT * FROM exam WHERE id=? FOR UPDATE",examId);require(eligible(e,student),e.get("parent_id")==null?"不在该考试范围内":"不在补考名单内");
  var rows=db.all("SELECT * FROM attempt WHERE exam_id=? AND student_id=?",examId,student);if(!rows.isEmpty())return l(rows.get(0),"id");
  long now=System.currentTimeMillis();require(!Boolean.TRUE.equals(e.get("released"))&&now>=l(e,"start_ms")&&now<l(e,"end_ms"),"考试尚未开始或已经结束");
  long id=db.insert("INSERT INTO attempt(exam_id,student_id,started_ms,deadline_ms,state) VALUES(?,?,?,?,?)",examId,student,now,Math.min(l(e,"end_ms"),now+l(e,"duration_min")*60000),"IN_PROGRESS");
  for(var q:bank.items(l(e,"paper_id")))db.run("INSERT INTO response(attempt_id,question_id,response_text) VALUES(?,?,?)",id,l(q,"question_id"),"");
  db.log(student,"EXAM_START","考试 "+examId);return id;
 }
 List<Map<String,Object>> fullRows(Map<String,Object> a){return db.all("SELECT r.*,pq.snapshot_json,pq.points,pq.position FROM response r JOIN attempt a ON a.id=r.attempt_id JOIN exam e ON e.id=a.exam_id JOIN paper_question pq ON pq.paper_id=e.paper_id AND pq.question_id=r.question_id WHERE r.attempt_id=? ORDER BY pq.position",l(a,"id"));}
 @Transactional public Object detail(long id,long student){
  var a=getAttempt(id,student,true);if(expired(a)){finishLocked(a);a=getAttempt(id,student,false);}
  var e=exam(l(a,"exam_id"));boolean results=Boolean.TRUE.equals(e.get("released"))&&"GRADED".equals(a.get("state"));
  var questions=new ArrayList<Map<String,Object>>();for(var row:fullRows(a)){var q=parse((String)row.get("snapshot_json"));if(!results){q.remove("answer");q.remove("rubric");}q.put("points",row.get("points"));q.put("response",row.get("response_text"));if(results){q.put("score",row.get("score"));q.put("reviewReason",row.get("review_reason"));}questions.add(q);}
  return map("id",id,"examId",a.get("exam_id"),"title",e.get("title"),"deadlineMs",a.get("deadline_ms"),"serverMs",System.currentTimeMillis(),"state",a.get("state"),"released",results,"score",results?a.get("score"):null,"questions",questions);
 }
 boolean expired(Map<String,Object> a){return "IN_PROGRESS".equals(a.get("state"))&&System.currentTimeMillis()>=l(a,"deadline_ms");}
 @Transactional public Object save(long id,long student,Map<String,Object> answers,boolean submit){
  var a=getAttempt(id,student,true);
  if(!"IN_PROGRESS".equals(a.get("state")))return map("state",a.get("state"),"saved",false);
  if(expired(a)){finishLocked(a);return map("state",db.one("SELECT state FROM attempt WHERE id=?",id).get("state"),"saved",false);}
  require(answers.size()<=100,"回答数量过多");
  var rows=fullRows(a);Map<String,Map<String,Object>> allowed=new HashMap<>();for(var row:rows)allowed.put(String.valueOf(l(row,"question_id")),row);
  for(var entry:answers.entrySet()){require(allowed.containsKey(entry.getKey()),"非法题目");require(entry.getValue() instanceof String,"答案必须为文本");String v=(String)entry.getValue();require(v.length()<=10000,"回答过长");
   var q=parse((String)allowed.get(entry.getKey()).get("snapshot_json"));if(!q.get("type").equals("SUBJECTIVE")&&!v.isBlank()){String normalized=Bank.normalize(v);require(v.toUpperCase(Locale.ROOT).replaceAll("[,，\\s]","").matches("[A-H]+"),"选项无效");require(q.get("type").equals("MULTIPLE")||normalized.length()==1,"仅允许单选");for(char ch:normalized.toCharArray())require(ch<'A'+((List<?>)q.get("options")).size(),"选项无效");v=normalized;}
   db.run("UPDATE response SET response_text=? WHERE attempt_id=? AND question_id=?",v,id,Long.parseLong(entry.getKey()));
  }
  if(submit)finishLocked(a);return map("state",db.one("SELECT state FROM attempt WHERE id=?",id).get("state"),"saved",true);
 }
 // Invoked only with locked attempt; both explicit and timed submissions use the persisted answers.
 private void finishLocked(Map<String,Object> a){if(!"IN_PROGRESS".equals(a.get("state")))return;long id=l(a,"id");
  for(var row:fullRows(a)){var q=parse((String)row.get("snapshot_json"));String response=(String)row.get("response_text");Integer score=null;
   if(!q.get("type").equals("SUBJECTIVE"))score=Bank.normalize(response).equals(q.get("answer"))?i(row,"points"):0;
   else if(response.isBlank())score=0;
   db.run("UPDATE response SET score=?,review_reason=? WHERE attempt_id=? AND question_id=?",score,score==null?null:q.get("type").equals("SUBJECTIVE")?"未作答":"客观题自动评分",id,l(row,"question_id"));
  }
  db.run("UPDATE attempt SET state='SUBMITTED',submitted_ms=? WHERE id=?",Math.min(System.currentTimeMillis(),l(a,"deadline_ms")),id);refreshScore(id);db.log(l(a,"student_id"),"EXAM_SUBMIT","考试 "+l(a,"exam_id"));
 }
 void refreshScore(long id){long missing=db.count("SELECT COUNT(*) FROM response WHERE attempt_id=? AND score IS NULL",id);long total=db.count("SELECT COALESCE(SUM(score),0) FROM response WHERE attempt_id=?",id);db.run("UPDATE attempt SET state=?,score=? WHERE id=?",missing==0?"GRADED":"SUBMITTED",total,id);}
 @Transactional public void timeout(long id){var a=db.one("SELECT * FROM attempt WHERE id=? FOR UPDATE",id);if(expired(a))finishLocked(a);}
 @Transactional public void finishExamAttempts(long examId){for(var a:db.all("SELECT * FROM attempt WHERE exam_id=? AND state='IN_PROGRESS' FOR UPDATE",examId)){finishLocked(a);}}
 @Transactional public Object review(long aid,long qid,int score,String reason,long teacher){
  var a=db.one("SELECT * FROM attempt WHERE id=? FOR UPDATE",aid);var e=exam(l(a,"exam_id"));require(!Boolean.TRUE.equals(e.get("released")),"成绩已发布，不能修改");require(!"IN_PROGRESS".equals(a.get("state")),"尚未交卷");
  var row=fullRows(a).stream().filter(x->l(x,"question_id")==qid).findFirst().orElseThrow(()->new ApiError(404,"题目不存在"));require("SUBJECTIVE".equals(parse((String)row.get("snapshot_json")).get("type")),"只允许复核主观题");require(score>=0&&score<=i(row,"points"),"评分超出范围");
  db.run("UPDATE response SET score=?,review_reason=? WHERE attempt_id=? AND question_id=?",score,reason,aid,qid);refreshScore(aid);db.log(teacher,"MANUAL_REVIEW","答卷 "+aid+" 题目 "+qid);return map("ok",true);
 }
 @Transactional public Object release(long eid,long teacher){
  var e=db.one("SELECT * FROM exam WHERE id=? FOR UPDATE",eid);require(System.currentTimeMillis()>=l(e,"end_ms"),"考试结束后才能发布成绩");
  // Lock attempts before checking state, so a concurrent review or timeout cannot race publication.
  var attempts=db.all("SELECT * FROM attempt WHERE exam_id=? FOR UPDATE",eid);
  for(var a:attempts){if(expired(a)){finishLocked(a);}require("GRADED".equals(db.one("SELECT state FROM attempt WHERE id=?",l(a,"id")).get("state")),"仍有待复核的主观题");}
  db.run("UPDATE exam SET released=TRUE WHERE id=?",eid);db.log(teacher,"RESULT_RELEASE","考试 "+eid);return map("ok",true);
 }
}
