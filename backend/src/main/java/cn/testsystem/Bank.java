package cn.testsystem;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import static cn.testsystem.Values.*;
import static cn.testsystem.ApiError.require;
@RestController @RequestMapping("/api")
class Bank {
 final Db db; final Auth auth; final QuestionMapper questions; final Scope scope;
 Bank(Db db,Auth auth,QuestionMapper questions,Scope scope){this.db=db;this.auth=auth;this.questions=questions;this.scope=scope;}
 @GetMapping("/knowledge") Object graph(HttpServletRequest r){auth.current(r);return map("nodes",db.all("SELECT * FROM knowledge ORDER BY id"),"edges",db.all("SELECT * FROM knowledge_edge ORDER BY from_id,to_id"));}
 @PostMapping("/knowledge") @Transactional Object node(@RequestBody Map<String,Object> m,HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");long id=db.insert("INSERT INTO knowledge(name,description) VALUES(?,?)",str(m,"name",100,true),str(m,"description",1000,false));db.log(u.id(),"KNOWLEDGE_ADD","知识点 "+id);return map("id",id);}
 @PutMapping("/knowledge/{id}") @Transactional Object editNode(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");require(db.run("UPDATE knowledge SET name=?,description=? WHERE id=?",str(m,"name",100,true),str(m,"description",1000,false),id)==1,"知识点不存在");db.log(u.id(),"KNOWLEDGE_EDIT","知识点 "+id);return map("ok",true);}
 @PostMapping("/knowledge/edges") @Transactional Object edge(@RequestBody Map<String,Object> m,HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");long a=id(m,"fromId"),b=id(m,"toId");require(a!=b,"不可自关联");require(db.count("SELECT COUNT(*) FROM knowledge WHERE id IN (?,?)",a,b)==2,"知识点不存在");db.run("INSERT INTO knowledge_edge(from_id,to_id) VALUES(?,?)",a,b);db.log(u.id(),"EDGE_ADD",a+" → "+b);return map("ok",true);}
 @DeleteMapping("/knowledge/edges/{a}/{b}") @Transactional Object deleteEdge(@PathVariable long a,@PathVariable long b,HttpServletRequest r){var u=auth.current(r,"ADMIN","TEACHER");db.run("DELETE FROM knowledge_edge WHERE from_id=? AND to_id=?",a,b);db.log(u.id(),"EDGE_REMOVE",a+" → "+b);return map("ok",true);}

 @GetMapping("/questions") Object listQuestions(@RequestParam(required=false) Long knowledgeId,@RequestParam(required=false) String type,@RequestParam(required=false) Integer difficulty,@RequestParam(required=false) Long courseId,@RequestParam(defaultValue="") String search,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");
  var q=new QueryWrapper<Question>().eq("active",true);
  if(knowledgeId!=null)q.eq("knowledge_id",knowledgeId);
  if(type!=null&&!type.isBlank())q.eq("type",type);
  if(difficulty!=null)q.eq("difficulty",difficulty);
  if(!search.isBlank())q.like("stem",search.substring(0,Math.min(100,search.length())));
  if(courseId!=null){if(courseId==0)q.isNull("course_id");else q.eq("course_id",courseId);}
  if(!"ADMIN".equals(u.role())){
   long uid=u.id();List<Long> ids=scope.taughtCourseIds(uid);
   // 教师可见：共享题库、自己创建的题目、所负责课程下的题目。
   q.and(w->{w.isNull("course_id").or().eq("owner_id",uid);if(!ids.isEmpty())w.or().in("course_id",ids);});
  }
  q.orderByDesc("id");
  Map<Long,String> courseNames=new HashMap<>();for(var c:db.all("SELECT id,name FROM course"))courseNames.put(l(c,"id"),(String)c.get("name"));
  return questions.selectList(q).stream().map(item->{
   var v=view(item);v.put("courseName",item.courseId==null?"共享题库":courseNames.getOrDefault(item.courseId,"课程 "+item.courseId));
   v.put("canEdit",scope.canEditQuestion(u,item.courseId,item.ownerId));return v;
  }).toList();
 }
 static Map<String,Object> view(Question q){return map("id",q.id,"knowledgeId",q.knowledgeId,"type",q.type,"difficulty",q.difficulty,"stem",q.stem,"options",strings(q.optionsJson),"answer",q.answer,"rubric",q.rubric,"courseId",q.courseId==null?0L:q.courseId,"ownerId",q.ownerId);}
 Question validate(Map<String,Object> m){
  var q=new Question();q.knowledgeId=id(m,"knowledgeId");require(db.count("SELECT COUNT(*) FROM knowledge WHERE id=?",q.knowledgeId)==1,"知识点不存在");
  q.type=str(m,"type",20,true);require(List.of("SINGLE","TRUE_FALSE","SUBJECTIVE","MULTIPLE").contains(q.type),"不支持的题型");q.difficulty=(int)num(m,"difficulty",1,3);q.stem=str(m,"stem",3000,true);q.answer=str(m,"answer",3000,true);q.rubric=str(m,"rubric",3000,false);q.active=true;
  List<?> raw=m.get("options")==null?List.of():list(m,"options",8);List<String> opts=new ArrayList<>();
  for(Object o:raw){require(o instanceof String s&&!s.isBlank()&&s.length()<=500,"选项格式无效");opts.add(((String)o).strip());}
  if(q.type.equals("TRUE_FALSE")){opts=List.of("正确","错误");require(List.of("A","B").contains(q.answer),"判断题答案为 A 或 B");}
  else if(q.type.equals("SINGLE")||q.type.equals("MULTIPLE")){
   require(opts.size()>=2&&new HashSet<>(opts).size()==opts.size(),"客观题须有至少两个不同选项");String normalized=normalize(q.answer);
   require(!normalized.isEmpty()&&(q.type.equals("MULTIPLE")||normalized.length()==1),"答案无效");
   for(char c:normalized.toCharArray())require(c>='A'&&c<'A'+opts.size(),"答案超出选项范围");
   require(q.answer.toUpperCase(Locale.ROOT).replaceAll("[,，\\s]","").matches("[A-H]+"),"答案须为选项字母");q.answer=normalized;
  }else{require(!q.rubric.isBlank(),"主观题需填写评分要点");opts=List.of();}
  q.optionsJson=json(opts);return q;
 }
 static String normalize(String s){return s.toUpperCase(Locale.ROOT).replaceAll("[,，\\s]","").chars().distinct().sorted().collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString();}

 static Long rawCourseId(Object raw){
  if(raw==null||(raw instanceof String s&&s.isBlank()))return null;
  if(!(raw instanceof Number n)||n.doubleValue()!=n.longValue()||n.longValue()<0)throw new ApiError(400,"课程编号无效");
  return n.longValue()==0?null:n.longValue();
 }
 /** 解析并校验题目归属课程：null/0 表示共享题库；教师只能选择自己负责的课程。 */
 Long courseForWrite(Auth.User u,Object raw){
  Long cid=rawCourseId(raw);if(cid==null)return null;
  require(db.count("SELECT COUNT(*) FROM course WHERE id=? AND active=TRUE",cid)==1,"课程不存在或已停用");
  if(!"ADMIN".equals(u.role()))require(scope.teachesCourse(u.id(),cid),"只能选择自己负责的课程");
  return cid;
 }

 @PostMapping("/questions") @Transactional Object create(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var q=validate(m);q.courseId=courseForWrite(u,m.get("courseId"));q.ownerId=u.id();questions.insert(q);
  db.log(u.id(),"QUESTION_ADD","题目 "+q.id+(q.courseId==null?"（共享题库）":""));var v=view(q);v.put("canEdit",true);return v;
 }
 @PutMapping("/questions/{id}") @Transactional Object update(@PathVariable long id,@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var existing=questions.selectById(id);require(existing!=null,"题目不存在");require(Boolean.TRUE.equals(existing.active),"题目已归档，不能编辑");
  if(!scope.canEditQuestion(u,existing.courseId,existing.ownerId))throw new ApiError(403,"共享题库或他人课程的题目只读，不能编辑");
  var q=validate(m);q.id=id;q.active=true;q.ownerId=existing.ownerId;
  q.courseId=m.containsKey("courseId")?courseForWrite(u,m.get("courseId")):existing.courseId;
  questions.updateById(q);db.log(u.id(),"QUESTION_EDIT","题目 "+id);var v=view(q);v.put("canEdit",true);return v;
 }
 @DeleteMapping("/questions/{id}") @Transactional Object remove(@PathVariable long id,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var existing=questions.selectById(id);require(existing!=null,"题目不存在");
  if(!scope.canEditQuestion(u,existing.courseId,existing.ownerId))throw new ApiError(403,"共享题库或他人课程的题目只读，不能归档");
  if(db.run("UPDATE question SET active=FALSE WHERE id=? AND active=TRUE",id)==1)db.log(u.id(),"QUESTION_ARCHIVE","题目 "+id);return map("ok",true);
 }
 @PostMapping("/questions/import") @Transactional Object importQ(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var raw=list(m,"questions",200);require(!raw.isEmpty(),"导入不能为空");
  var all=raw.stream().map(Values::obj).map(this::validate).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
  Long cid=courseForWrite(u,m.get("courseId"));
  for(var q:all){q.courseId=cid;q.ownerId=u.id();questions.insert(q);}
  db.log(u.id(),"QUESTION_IMPORT","导入 "+all.size()+" 题"+(cid==null?"（共享题库）":""));return map("count",all.size());
 }
 @GetMapping("/papers") Object papers(HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");
  String base="SELECT p.id,p.title,p.creator_id,p.course_id,c.name AS course_name,COUNT(pq.question_id) AS question_count,COALESCE(SUM(pq.points),0) AS total FROM paper p LEFT JOIN paper_question pq ON p.id=pq.paper_id LEFT JOIN course c ON c.id=p.course_id";
  String group=" GROUP BY p.id,p.title,p.creator_id,p.course_id,c.name ORDER BY p.id DESC";
  if("ADMIN".equals(u.role()))return db.all(base+group);
  return db.all(base+" WHERE (p.creator_id=? OR p.course_id IN (SELECT course_id FROM teaching_class WHERE teacher_id=? AND active=TRUE))"+group,u.id(),u.id());
 }
 List<Map<String,Object>> items(long paper){return db.all("SELECT question_id,points,position,snapshot_json FROM paper_question WHERE paper_id=? ORDER BY position",paper);}
 @GetMapping("/papers/{id}") Object paper(@PathVariable long id,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var p=db.one("SELECT * FROM paper WHERE id=?",id);
  if(!scope.canAccessPaper(u,p))throw new ApiError(403,"没有权限查看该试卷");
  return map("paper",p,"questions",items(id).stream().map(x->{var q=parse((String)x.get("snapshot_json"));q.put("points",x.get("points"));return q;}).toList());
 }
 @PostMapping("/papers") @Transactional Object createPaper(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");var title=str(m,"title",150,true);List<?> raw=list(m,"questions",100);require(!raw.isEmpty(),"请添加题目");
  Long courseId=courseForWrite(u,m.get("courseId"));Set<Long> used=new HashSet<>();long paper=db.insert("INSERT INTO paper(title,creator_id,course_id) VALUES(?,?,?)",title,u.id(),courseId);int position=0,total=0;
  for(Object row:raw){var x=obj(row);long qid=id(x,"id");int points=(int)num(x,"points",1,100);require(used.add(qid),"试卷题目重复");var q=questions.selectById(qid);require(q!=null&&Boolean.TRUE.equals(q.active),"题目不可用");require(scope.canUseQuestion(u,q.courseId,q.ownerId),"不能使用共享范围之外的题目");total+=points;require(total<=1000,"总分不可超过 1000");db.run("INSERT INTO paper_question(paper_id,question_id,position,points,snapshot_json) VALUES(?,?,?,?,?)",paper,qid,++position,points,json(view(q)));}
  db.log(u.id(),"PAPER_CREATE","试卷 "+paper);return map("id",paper,"total",total);
 }
 record Rule(String type,long knowledgeId,int difficulty,int count,int points){}
 List<Rule> parseRules(Map<String,Object> m){
  var raw=list(m,"rules",20);require(!raw.isEmpty(),"请设置组卷规则");List<Rule> out=new ArrayList<>();int slots=0,total=0;
  for(Object rr:raw){var rule=obj(rr);int count=(int)num(rule,"count",1,100),point=(int)num(rule,"points",1,100);
   String type=str(rule,"type",20,true);require(List.of("SINGLE","MULTIPLE","TRUE_FALSE","SUBJECTIVE").contains(type),"题型无效");
   int diff=(int)num(rule,"difficulty",0,3);long kid=num(rule,"knowledgeId",0,Long.MAX_VALUE);
   out.add(new Rule(type,kid,diff,count,point));slots+=count;total+=count*point;
  }
  require(slots<=100&&total<=1000,"试卷超出上限");return out;
 }
 /** 规则候选题目：限定在教师可见的题库范围内（共享题库 + 自己创建的题目 + 所负责课程）。 */
 List<Question> candidates(Rule r,Auth.User u){
  var w=new QueryWrapper<Question>().eq("active",true).eq("type",r.type());if(r.difficulty()>0)w.eq("difficulty",r.difficulty());if(r.knowledgeId()>0)w.eq("knowledge_id",r.knowledgeId());
  if(!"ADMIN".equals(u.role())){
   long uid=u.id();List<Long> ids=scope.taughtCourseIds(uid);
   w.and(x->{x.isNull("course_id").or().eq("owner_id",uid);if(!ids.isEmpty())x.or().in("course_id",ids);});
  }
  return questions.selectList(w);
 }
 /** 为每个槽位寻找唯一题目的增广路径匹配；无解返回 null。 */
 Question[] choose(List<List<Question>> slots){
  Map<Long,Integer> matched=new HashMap<>();Question[] assigned=new Question[slots.size()];
  for(int k=0;k<slots.size();k++)if(!match(k,slots,matched,assigned,new HashSet<>()))return null;
  return assigned;
 }
 @PostMapping("/papers/suggest") Object suggest(@RequestBody Map<String,Object> m,HttpServletRequest r){
  var u=auth.current(r,"ADMIN","TEACHER");
  try{
   var rules=parseRules(m);List<List<Question>> slots=new ArrayList<>();List<Rule> slotRules=new ArrayList<>();int total=0;
   for(var rule:rules){
    var candidates=new ArrayList<>(candidates(rule,u));Collections.shuffle(candidates);require(candidates.size()>=rule.count(),"题库不足，请调整规则："+rule.type());
    for(int j=0;j<rule.count();j++){slots.add(candidates);slotRules.add(rule);}
    total+=rule.count()*rule.points();
   }
   var assigned=choose(slots);require(assigned!=null,"题库交叉规则无法满足，请调整");List<Map<String,Object>> picked=new ArrayList<>();
   for(int k=0;k<assigned.length;k++){var v=view(assigned[k]);v.put("points",slotRules.get(k).points());picked.add(v);}
   db.log(u.id(),"PAPER_SUGGEST","规则组卷 "+picked.size()+" 题");return map("questions",picked,"total",total);
  }catch(ApiError e){db.log(u.id(),"PAPER_SUGGEST_FAIL",Retriever.clip(e.getMessage(),200));throw e;}
 }
 boolean match(int slot,List<List<Question>> slots,Map<Long,Integer> matched,Question[] assigned,Set<Long> seen){
  for(var q:slots.get(slot)){if(!seen.add(q.id))continue;Integer old=matched.get(q.id);if(old==null||match(old,slots,matched,assigned,seen)){matched.put(q.id,slot);assigned[slot]=q;return true;}}return false;
 }
}
