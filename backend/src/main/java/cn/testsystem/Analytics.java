package cn.testsystem;

import java.util.*;
import org.springframework.stereotype.Service;
import static cn.testsystem.Values.*;

/** 教学统计报表：按角色限定数据范围（管理员全局，教师仅自己所负责的课程/班级），聚合成绩、知识点、题型与 AI 流程指标。 */
@Service
class Analytics {
 final Db db;
 Analytics(Db db){this.db=db;}

 static double round1(double v){return Math.round(v*10.0)/10.0;}

 Map<String,Object> rate(String successAction,String failAction,Long actor){
  long success=actor==null?db.count("SELECT COUNT(*) FROM audit_log WHERE action=?",successAction):db.count("SELECT COUNT(*) FROM audit_log WHERE action=? AND actor_id=?",successAction,actor);
  long failed=actor==null?db.count("SELECT COUNT(*) FROM audit_log WHERE action=?",failAction):db.count("SELECT COUNT(*) FROM audit_log WHERE action=? AND actor_id=?",failAction,actor);
  long total=success+failed;
  return map("success",success,"failed",failed,"total",total,"rate",total>0?round1(success*100.0/total):null);
 }

 Map<String,Object> overview(Auth.User u){
  boolean admin="ADMIN".equals(u.role());long uid=u.id();
  long students=admin?db.count("SELECT COUNT(*) FROM app_user WHERE active=TRUE AND role='STUDENT'")
   :db.count("SELECT COUNT(DISTINCT cs.student_id) FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id JOIN app_user us ON us.id=cs.student_id WHERE tc.teacher_id=? AND tc.active=TRUE AND us.active=TRUE AND us.role='STUDENT'",uid);
  long users=admin?db.count("SELECT COUNT(*) FROM app_user WHERE active=TRUE"):students;
  long questions=admin?db.count("SELECT COUNT(*) FROM question WHERE active=TRUE")
   :db.count("SELECT COUNT(*) FROM question q WHERE q.active=TRUE AND (q.course_id IS NULL OR q.owner_id=? OR q.course_id IN (SELECT course_id FROM teaching_class WHERE teacher_id=? AND active=TRUE))",uid,uid);
  long exams,graded,attempts;
  if(admin){
   exams=db.count("SELECT COUNT(*) FROM exam");
   graded=db.count("SELECT COUNT(*) FROM attempt WHERE state='GRADED'");
   attempts=db.count("SELECT COUNT(*) FROM attempt");
  }else{
   List<Object> p1=new ArrayList<>();String c1=Scope.teacherExamSql("e",uid,p1);
   exams=db.count("SELECT COUNT(*) FROM exam e WHERE "+c1,p1.toArray());
   List<Object> p2=new ArrayList<>();String c2=Scope.teacherExamSql("e",uid,p2);
   graded=db.count("SELECT COUNT(*) FROM attempt a JOIN exam e ON e.id=a.exam_id WHERE a.state='GRADED' AND "+c2,p2.toArray());
   List<Object> p3=new ArrayList<>();String c3=Scope.teacherExamSql("e",uid,p3);
   attempts=db.count("SELECT COUNT(*) FROM attempt a JOIN exam e ON e.id=a.exam_id WHERE "+c3,p3.toArray());
  }

  List<Object> ep=new ArrayList<>();String examWhere=admin?"":" WHERE "+Scope.teacherExamSql("e",uid,ep);
  var examRows=db.all("SELECT e.id,e.title,e.released,e.end_ms,(SELECT COALESCE(SUM(points),0) FROM paper_question WHERE paper_id=e.paper_id) AS total FROM exam e"+examWhere+" ORDER BY e.id DESC",ep.toArray());
  List<Map<String,Object>> attemptAgg;
  if(admin){
   attemptAgg=db.all("SELECT exam_id,COUNT(*) AS participants,SUM(CASE WHEN state='GRADED' THEN 1 ELSE 0 END) AS graded_count,SUM(CASE WHEN state='SUBMITTED' THEN 1 ELSE 0 END) AS pending,AVG(CASE WHEN state='GRADED' THEN score ELSE NULL END) AS average,MAX(CASE WHEN state='GRADED' THEN score ELSE NULL END) AS max_score,MIN(CASE WHEN state='GRADED' THEN score ELSE NULL END) AS min_score FROM attempt GROUP BY exam_id");
  }else{
   List<Object> ap=new ArrayList<>();String cond=Scope.teacherExamSql("e",uid,ap);
   attemptAgg=db.all("SELECT a.exam_id,COUNT(*) AS participants,SUM(CASE WHEN a.state='GRADED' THEN 1 ELSE 0 END) AS graded_count,SUM(CASE WHEN a.state='SUBMITTED' THEN 1 ELSE 0 END) AS pending,AVG(CASE WHEN a.state='GRADED' THEN a.score ELSE NULL END) AS average,MAX(CASE WHEN a.state='GRADED' THEN a.score ELSE NULL END) AS max_score,MIN(CASE WHEN a.state='GRADED' THEN a.score ELSE NULL END) AS min_score FROM attempt a JOIN exam e ON e.id=a.exam_id WHERE "+cond+" GROUP BY a.exam_id",ap.toArray());
  }
  Map<Long,Map<String,Object>> agg=new HashMap<>();
  for(var a:attemptAgg)agg.put(l(a,"exam_id"),a);

  List<Map<String,Object>> examList=new ArrayList<>();
  long passTotal=0,passed=0;
  for(var e:examRows){
   long id=l(e,"id"),total=l(e,"total");
   var row=map("id",id,"title",e.get("title"),"released",e.get("released"),"total",total);
   var a=agg.get(id);
   if(a!=null){
    long g=l(a,"graded_count");
    long passCount=total>0?db.count("SELECT COUNT(*) FROM attempt WHERE exam_id=? AND state='GRADED' AND score*10>=?*6",id,total):0;
    row.put("participants",l(a,"participants"));row.put("graded",g);row.put("pending",l(a,"pending"));
    if(a.get("average") instanceof Number n)row.put("average",round1(n.doubleValue()));
    if(a.get("max_score") instanceof Number n)row.put("max",n.intValue());
    if(a.get("min_score") instanceof Number n)row.put("min",n.intValue());
    row.put("passCount",passCount);
    if(g>0)row.put("passRate",round1(passCount*100.0/g));
    if(g>0&&total>0&&a.get("average") instanceof Number n)row.put("avgRate",round1(n.doubleValue()*100.0/total));
    passTotal+=g;passed+=passCount;
   }else{
    row.put("participants",0);row.put("graded",0);row.put("pending",0);
   }
   examList.add(row);
  }

  // 成绩分布：按得分率分段统计已评分答卷。
  String[] labels={"0–59","60–69","70–79","80–89","90–100"};
  long[] buckets=new long[5];
  List<Object> dp=new ArrayList<>();String distWhere=admin?"":" AND "+Scope.teacherExamSql("e",uid,dp);
  for(var r:db.all("SELECT a.score,(SELECT COALESCE(SUM(points),0) FROM paper_question pq WHERE pq.paper_id=e.paper_id) AS total FROM attempt a JOIN exam e ON e.id=a.exam_id WHERE a.state='GRADED'"+distWhere,dp.toArray())){
   long total=l(r,"total");if(total<=0)continue;
   double pct=l(r,"score")*100.0/total;
   buckets[pct<60?0:pct<70?1:pct<80?2:pct<90?3:4]++;
  }
  long gradedTotal=graded;
  List<Map<String,Object>> distribution=new ArrayList<>();
  for(int i=0;i<5;i++)distribution.add(map("range",labels[i],"count",buckets[i],"rate",gradedTotal>0?round1(buckets[i]*100.0/gradedTotal):0.0));

  // 知识点掌握度、题型得分率、AI 与人工评分一致率来自已评分答卷。
  Map<Long,String> names=new HashMap<>();
  for(var n:db.all("SELECT id,name FROM knowledge ORDER BY id"))names.put(l(n,"id"),(String)n.get("name"));
  Map<Long,int[]> sums=new LinkedHashMap<>();
  Map<String,int[]> typeSums=new LinkedHashMap<>();
  long aiCount=0,aiClose=0;double diffSum=0,diffRateSum=0;
  List<Object> rp=new ArrayList<>();String respWhere=admin?"":" AND "+Scope.teacherExamSql("e",uid,rp);
  for(var row:db.all("SELECT r.score,r.ai_score,pq.points,pq.snapshot_json FROM response r JOIN attempt a ON a.id=r.attempt_id JOIN exam e ON e.id=a.exam_id JOIN paper_question pq ON pq.paper_id=e.paper_id AND pq.question_id=r.question_id WHERE a.state='GRADED' AND r.score IS NOT NULL"+respWhere,rp.toArray())){
   var q=parse((String)row.get("snapshot_json"));int score=i(row,"score"),points=i(row,"points");
   long kid=l(q,"knowledgeId");
   int[] t=sums.computeIfAbsent(kid,k->new int[]{0,0,0});t[0]+=score;t[1]+=points;t[2]++;
   int[] tt=typeSums.computeIfAbsent(String.valueOf(q.get("type")),k->new int[2]);tt[0]+=score;tt[1]+=points;
   if(row.get("ai_score") instanceof Number ai){
    int diff=Math.abs(ai.intValue()-score);aiCount++;diffSum+=diff;if(points>0)diffRateSum+=diff*100.0/points;
    if(diff<=Math.max(1,(int)Math.round(points*0.1)))aiClose++;
   }
  }
  List<Map<String,Object>> mastery=new ArrayList<>();
  for(var entry:sums.entrySet()){
   int[] t=entry.getValue();int masteryPct=t[1]>0?(int)Math.round(100.0*t[0]/t[1]):0;
   mastery.add(map("id",entry.getKey(),"name",names.getOrDefault(entry.getKey(),"知识点 "+entry.getKey()),"mastery",masteryPct,"earned",t[0],"possible",t[1],"count",t[2]));
  }
  mastery.sort(Comparator.comparingInt((Map<String,Object> x)->i(x,"mastery")).thenComparingLong(x->l(x,"id")));
  List<Map<String,Object>> typeAccuracy=new ArrayList<>();
  for(String type:List.of("SINGLE","MULTIPLE","TRUE_FALSE","SUBJECTIVE")){
   int[] t=typeSums.get(type);if(t==null||t[1]<=0)continue;
   typeAccuracy.add(map("type",type,"earned",t[0],"possible",t[1],"accuracy",round1(t[0]*100.0/t[1])));
  }
  Map<String,Object> agreement=null;
  if(aiCount>0)agreement=map("count",aiCount,"closeCount",aiClose,"closeRate",round1(aiClose*100.0/aiCount),"avgDiff",round1(diffSum/aiCount),"avgDiffRate",round1(diffRateSum/aiCount),"tolerance","与人工最终评分差值不超过满分的 10%（至少 1 分）");

  Long actor=admin?null:uid;
  return map(
   "counts",map("users",users,"students",students,"questions",questions,"exams",exams,"graded",graded,"attempts",attempts,"passRate",passTotal>0?round1(passed*100.0/passTotal):null),
   "exams",examList,
   "scoreDistribution",distribution,
   "knowledgeMastery",mastery,
   "typeAccuracy",typeAccuracy,
   "aiAgreement",agreement,
   "process",map(
    "aiGenerate",rate("AI_GENERATE","AI_GENERATE_FAIL",actor),
    "aiPaper",rate("AI_PAPER","AI_PAPER_FAIL",actor),
    "paperSuggest",rate("PAPER_SUGGEST","PAPER_SUGGEST_FAIL",actor),
    "aiReview",rate("AI_REVIEW","AI_REVIEW_FAIL",actor)));
 }
}
