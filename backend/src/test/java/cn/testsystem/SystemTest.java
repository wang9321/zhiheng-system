package cn.testsystem;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.*;
import static cn.testsystem.Values.*;
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:examtest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","app.test-seed=true","app.admin-password=Admin123!","app.jwt-secret=integration-test-secret-at-least-32-characters"})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SystemTest {
 @Autowired MockMvc mvc; @Autowired Db db; @Autowired ExamService exams; @Autowired Retriever retriever; @Autowired AiApi aiApi;
 static HttpServer provider; static AtomicInteger aiCalls=new AtomicInteger();static AtomicReference<String> lastPrompt=new AtomicReference<>();static AtomicReference<String> lastAuth=new AtomicReference<>();static AtomicReference<String> aiOverride=new AtomicReference<>();
 static {
  try {
   provider=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   provider.createContext("/v1/chat/completions",exchange->{aiCalls.incrementAndGet();lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));String input=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);lastPrompt.set(input);
    String content=input.contains("辅助阅卷员")?json(map("score",3,"reason","回答包含核心要点")):json(map("questions",List.of(map("stem","测试模型生成题","options",List.of("甲","乙"),"answer","A","rubric",""))));
    String custom=aiOverride.get();if(custom!=null)content=custom;
    byte[] b=json(map("choices",List.of(map("message",map("content",content))))).getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(200,b.length);try(var out=exchange.getResponseBody()){out.write(b);}
   });provider.start();
  }catch(Exception e){throw new RuntimeException(e);}
 }
 @DynamicPropertySource static void ai(DynamicPropertyRegistry r){r.add("app.ai.url",()->"http://127.0.0.1:"+provider.getAddress().getPort()+"/v1");r.add("app.ai.key",()->"fake-test-key");r.add("app.ai.model",()->"fixture");}
 @AfterAll static void stop(){provider.stop(0);}
 Map<String,Object> response(MockHttpServletRequestBuilder request,String token,Object body,int status)throws Exception{
  if(token!=null)request.header("Authorization","Bearer "+token);if(body!=null)request.contentType("application/json").content(json(body));
  var result=mvc.perform(request).andReturn().getResponse();assertEquals(status,result.getStatus(),result.getContentAsString(StandardCharsets.UTF_8));
  if(result.getContentAsString().startsWith("["))return map("items",JSON.readValue(result.getContentAsString(StandardCharsets.UTF_8),List.class));
  return parse(result.getContentAsString(StandardCharsets.UTF_8));
 }
 String login(String name,String pass)throws Exception{return (String)response(post("/api/login"),null,map("username",name,"password",pass),200).get("token");}
 String teacher,student,admin;long studentId,teacherId,kid,objective,subjective,paper,exam,attempt,courseId,classId,outsiderId,sharedQ,courseQ,scopedPaper,scopedExam,scopedAttempt;String teacher2;
 @BeforeEach void auth()throws Exception{teacher=login("teacher","Teacher123!");student=login("student","Student123!");admin=login("admin","Admin123!");studentId=db.count("SELECT id FROM app_user WHERE username='student'");teacherId=db.count("SELECT id FROM app_user WHERE username='teacher'");kid=db.count("SELECT MIN(id) FROM knowledge");
  // JUnit 每个用例使用新的测试实例，跨用例共享的数据通过数据库按名称回查。
  var crs=db.all("SELECT id FROM course WHERE name='软件工程'");if(!crs.isEmpty()){courseId=l(crs.get(0),"id");classId=db.count("SELECT id FROM teaching_class WHERE name='软件 1 班'");}
  var outs=db.all("SELECT id FROM app_user WHERE username='outsider'");if(!outs.isEmpty())outsiderId=l(outs.get(0),"id");
 }
 long question(String type,String stem,String answer,String rubric)throws Exception{return l(response(post("/api/questions"),teacher,map("knowledgeId",kid,"type",type,"difficulty",2,"stem",stem,"options",type.equals("SUBJECTIVE")?List.of():List.of("甲","乙","丙"),"answer",answer,"rubric",rubric),200),"id");}
 long createPaper(long... ids)throws Exception{var rows=Arrays.stream(ids).mapToObj(x->map("id",x,"points",5)).toList();return l(response(post("/api/papers"),teacher,map("title","集成测试试卷","questions",rows),200),"id");}
 long createExam(long paper,Long parent,List<Long> invites)throws Exception{
  long now=System.currentTimeMillis();return l(response(post("/api/exams"),teacher,map("paperId",paper,"title","集成测试考试","startMs",now-120000,"endMs",now+120000,"durationMin",2,"parentId",parent,"studentIds",invites),200),"id");
 }
 long start(long e,String token)throws Exception{return l(response(post("/api/exams/"+e+"/start"),token,null,200),"id");}
 @Test @Order(1) void permissionsAndSeed()throws Exception{
  response(get("/api/users"),null,null,401);response(get("/api/users"),teacher,null,403);response(get("/api/questions"),student,null,403);response(get("/api/statistics"),student,null,403);
  response(post("/api/login"),null,map("username","student","password","invalid"),401);
  response(get("/api/me"),student+"tampered",null,401);assertEquals(50,db.count("SELECT COUNT(*) FROM knowledge"));assertTrue(db.count("SELECT COUNT(*) FROM question")>=17);
  assertEquals("STUDENT",response(get("/api/me"),student,null,200).get("role"));response(get("/api/knowledge"),student,null,200);response(get("/api/logs"),admin,null,200);
  response(get("/api/attempts/abc"),student,null,400);
  var health=mvc.perform(get("/api/health")).andReturn().getResponse();assertEquals("nosniff",health.getHeader("X-Content-Type-Options"));assertEquals("DENY",health.getHeader("X-Frame-Options"));assertTrue(health.getHeader("Content-Security-Policy").contains("default-src 'self'"));assertEquals("no-referrer",health.getHeader("Referrer-Policy"));
 }
 @Test @Order(2) void userAdministrationAndRevocation()throws Exception{
  long uid=l(response(post("/api/users"),admin,map("username","integration","displayName","测试","role","STUDENT","password","TestPass123!"),200),"id");
  String tok=login("integration","TestPass123!");
  response(put("/api/users/"+uid),admin,map("displayName","更新", "active",false,"password",""),200);response(get("/api/me"),tok,null,401);
  response(put("/api/users/"+uid),admin,map("displayName","更新", "active",true,"password","NewPass123!"),200);String revised=login("integration","NewPass123!");
  response(post("/api/password"),revised,map("oldPassword","NewPass123!","password","Changed123!"),200);response(get("/api/me"),revised,null,401);login("integration","Changed123!");
  response(post("/api/users"),admin,map("username","spaceuser","displayName","空格密码","role","STUDENT","password"," Pass123! "),200);
  login("spaceuser"," Pass123! ");response(post("/api/login"),null,map("username","spaceuser","password","Pass123!"),401);
  // 课程/班级组织关系：教师负责“软件 1 班”，student 在班内；outsider 未分班。
  courseId=l(response(post("/api/courses"),admin,map("name","软件工程","description","测试课程"),200),"id");
  classId=l(response(post("/api/classes"),admin,map("courseId",courseId,"name","软件 1 班","teacherId",teacherId),200),"id");
  response(post("/api/classes/"+classId+"/students"),admin,map("studentIds",List.of(studentId)),200);
  outsiderId=l(response(post("/api/users"),admin,map("username","outsider","displayName","班外同学","role","STUDENT","password","Outsider123!"),200),"id");
 }
 @Test @Order(3) void bankAndSmartPaper()throws Exception{
  long a=question("SINGLE","规则精确匹配","A","");long b=question("MULTIPLE","多选","AB","");
  var invalid=map("knowledgeId",kid,"type","SINGLE","difficulty",1,"stem","非法", "options",List.of("甲","乙"),"answer","Z","rubric","");
  long before=db.count("SELECT COUNT(*) FROM question");response(post("/api/questions"),teacher,invalid,400);
  var valid=new LinkedHashMap<>(invalid);valid.put("answer","A");response(post("/api/questions/import"),teacher,map("questions",List.of(valid,invalid)),400);assertEquals(before,db.count("SELECT COUNT(*) FROM question"));
  var result=response(post("/api/papers/suggest"),teacher,map("rules",List.of(map("type","SINGLE","knowledgeId",0,"difficulty",0,"count",2,"points",3),map("type","MULTIPLE","knowledgeId",kid,"difficulty",2,"count",1,"points",4))),200);
  assertEquals(10,l(result,"total"));assertEquals(3,list(result,"questions",100).size());response(post("/api/papers/suggest"),teacher,map("rules",List.of(map("type","SUBJECTIVE","knowledgeId",kid,"difficulty",1,"count",100,"points",1))),400);
  long pid=createPaper(a,b);response(delete("/api/questions/"+a),teacher,null,200);var preview=response(get("/api/papers/"+pid),teacher,null,200);assertEquals("规则精确匹配",obj(list(preview,"questions",100).get(0)).get("stem"));
  var archived=map("knowledgeId",kid,"type","SINGLE","difficulty",1,"stem","归档后编辑","options",List.of("甲","乙"),"answer","A","rubric","");
  response(put("/api/questions/"+a),teacher,archived,400);response(delete("/api/questions/999999"),teacher,null,400);
  response(post("/api/papers"),teacher,map("title","重复", "questions",List.of(map("id",b,"points",5),map("id",b,"points",5))),400);
 }
 @Test @Order(4) void endToEndAndAi()throws Exception{
  objective=question("SINGLE","客观题","A","");subjective=question("SUBJECTIVE","简述事务","参考答案","评分规则");paper=createPaper(objective,subjective);exam=createExam(paper,null,List.of());attempt=start(exam,student);
  assertEquals(attempt,start(exam,student));var detail=response(get("/api/attempts/"+attempt),student,null,200);var q=obj(list(detail,"questions",100).get(0));assertFalse(q.containsKey("answer"));assertFalse(q.containsKey("rubric"));
  response(get("/api/review/"+attempt),teacher,null,400);response(post("/api/practice/"+objective),student,map("answer","A"),404);
  String other=login("integration","Changed123!");response(get("/api/attempts/"+attempt),other,null,404);
  response(put("/api/attempts/"+attempt+"/answers"),student,map("answers",map(String.valueOf(objective),"Z")),400);
  response(put("/api/attempts/"+attempt+"/answers"),student,map("answers",map(String.valueOf(objective),"A")),200);
  var submission=response(post("/api/attempts/"+attempt+"/submit"),student,map("answers",map(String.valueOf(subjective),"这是作答")),200);assertEquals("SUBMITTED",submission.get("state"));
  response(post("/api/attempts/"+attempt+"/submit"),student,map("answers",map(String.valueOf(objective),"B")),200);
  response(post("/api/exams/"+exam+"/release"),teacher,null,400);
  int calls=aiCalls.get();response(post("/api/ai/review/"+attempt+"/"+subjective),teacher,map("consent",false),400);assertEquals(calls,aiCalls.get());
  var suggested=response(post("/api/ai/review/"+attempt+"/"+subjective),teacher,map("consent",true),200);assertEquals(3,l(suggested,"score"));assertFalse(lastPrompt.get().contains("李同学"));assertEquals("SUBMITTED",db.one("SELECT state FROM attempt WHERE id=?",attempt).get("state"));
  response(put("/api/review/"+attempt+"/"+subjective),teacher,map("score",6,"reason","超分"),400);response(put("/api/review/"+attempt+"/"+subjective),teacher,map("score",4,"reason","人工核对"),200);
  assertEquals(9,db.count("SELECT score FROM attempt WHERE id=?",attempt));
  assertFalse(Boolean.TRUE.equals(response(get("/api/attempts/"+attempt),student,null,200).get("released")));
  db.run("UPDATE exam SET end_ms=? WHERE id=?",System.currentTimeMillis()-1,exam);
  response(post("/api/exams/"+exam+"/release"),teacher,null,200);var released=response(get("/api/attempts/"+attempt),student,null,200);assertEquals(9,l(released,"score"));assertTrue(obj(list(released,"questions",100).get(0)).containsKey("answer"));
  response(put("/api/review/"+attempt+"/"+subjective),teacher,map("score",1,"reason","发布后修改"),400);
  var analytics=response(get("/api/learning"),student,null,200);assertTrue(list(analytics,"wrong",100).size()>=1);
  response(post("/api/practice/"+objective),student,map("answer","A"),200);
  long retake=createExam(paper,exam,List.of(studentId));response(post("/api/exams/"+retake+"/start"),other,null,400);assertTrue(start(retake,student)>0);
 }
 @Test @Order(5) void timeoutAndConcurrentSubmit()throws Exception{
  long q=question("SINGLE","并发交卷题","A","");long p=createPaper(q);long e=createExam(p,null,List.of());ExecutorService pool=Executors.newFixedThreadPool(8);
  try {
   var starts=new ArrayList<Callable<Long>>();for(int j=0;j<8;j++)starts.add(()->exams.start(e,studentId));var futures=pool.invokeAll(starts);long a=futures.get(0).get();for(var f:futures)assertEquals(a,f.get());assertEquals(1,db.count("SELECT COUNT(*) FROM attempt WHERE exam_id=? AND student_id=?",e,studentId));
   exams.save(a,studentId,map(String.valueOf(q),"A"),false);var submits=new ArrayList<Callable<Object>>();for(int j=0;j<8;j++)submits.add(()->exams.save(a,studentId,Map.of(),true));for(var f:pool.invokeAll(submits))f.get();assertEquals(5,db.count("SELECT score FROM attempt WHERE id=?",a));assertEquals(1,db.count("SELECT COUNT(*) FROM response WHERE attempt_id=?",a));
   long e2=createExam(p,null,List.of());long a2=start(e2,student);exams.save(a2,studentId,map(String.valueOf(q),"A"),false);db.run("UPDATE attempt SET deadline_ms=? WHERE id=?",System.currentTimeMillis()-1,a2);exams.timeout(a2);assertEquals("GRADED",db.one("SELECT state FROM attempt WHERE id=?",a2).get("state"));assertEquals(5,db.count("SELECT score FROM attempt WHERE id=?",a2));assertEquals(false,response(put("/api/attempts/"+a2+"/answers"),student,map("answers",map(String.valueOf(q),"B")),200).get("saved"));
  }finally{pool.shutdownNow();}
 }
 @Test @Order(6) void aiDraftValidationAndConsent()throws Exception{
  int n=aiCalls.get();var payload=map("knowledgeId",kid,"type","SINGLE","difficulty",2,"count",1,"requirements","测试", "consent",false);
  response(post("/api/ai/generate"),teacher,payload,400);assertEquals(n,aiCalls.get());payload.put("consent",true);long count=db.count("SELECT COUNT(*) FROM question");var data=response(post("/api/ai/generate"),teacher,payload,200);assertEquals(1,list(data,"questions",10).size());assertEquals(count,db.count("SELECT COUNT(*) FROM question"));
  response(post("/api/questions/import"),teacher,data,200);assertEquals(count+1,db.count("SELECT COUNT(*) FROM question"));
  aiOverride.set(json(map("questions",List.of(map("stem","缺少选项")))));
  response(post("/api/ai/generate"),teacher,payload,502);
  aiOverride.set(json(map("questions",List.of(map("stem","判断归一","answer","正确")))));
  var tf=response(post("/api/ai/generate"),teacher,map("knowledgeId",kid,"type","TRUE_FALSE","difficulty",2,"count",1,"consent",true),200);
  assertEquals("A",obj(list(tf,"questions",10).get(0)).get("answer"));
  aiOverride.set(null);
  long sq=question("SUBJECTIVE","模型评分容错","参考答案","评分要点");long sp=createPaper(sq);long se=createExam(sp,null,List.of());long sa=start(se,student);
  response(post("/api/attempts/"+sa+"/submit"),student,map("answers",map(String.valueOf(sq),"我的作答")),200);
  aiOverride.set(json(map("score","abc","reason","x")));
  response(post("/api/ai/review/"+sa+"/"+sq),teacher,map("consent",true),502);aiOverride.set(null);
 }
 @Test @Order(7) void loginRateLimitAndSecretPolicy()throws Exception{
  assertThrows(IllegalStateException.class,()->new Auth(null,""));
  assertThrows(IllegalStateException.class,()->new Auth(null,"short"));
  assertThrows(IllegalStateException.class,()->new Auth(null,null));
  assertNotNull(new Auth(null,"integration-test-secret-at-least-32-characters"));
  for(int i=0;i<10;i++)mvc.perform(post("/api/login").with(req->{req.setRemoteAddr("10.77.0.1");return req;}).contentType("application/json").content(json(map("username","nobody-ratelimit","password","WrongPass123!")))).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/login").with(req->{req.setRemoteAddr("10.77.0.1");return req;}).contentType("application/json").content(json(map("username","nobody-ratelimit","password","WrongPass123!")))).andExpect(status().isTooManyRequests());
 }
 @Test @Order(8) void aiPaperRetrievalAndAnalytics()throws Exception{
  // 轻量检索：关联知识点与已有题目能够被召回，并实际注入 AI 出题提示词。
  var context=retriever.context(kid,"Java 变量 数据类型 类型",3,3);
  assertFalse(list(context,"relatedKnowledge",10).isEmpty());assertFalse(list(context,"relatedQuestions",10).isEmpty());
  int calls=aiCalls.get();aiOverride.set(json(map("questions",List.of(map("stem","RAG 注入测试","options",List.of("甲","乙"),"answer","A","rubric","")))));
  response(post("/api/ai/generate"),teacher,map("knowledgeId",kid,"type","SINGLE","difficulty",2,"count",1,"requirements","检索测试","consent",true),200);
  assertTrue(aiCalls.get()>calls);assertTrue(lastPrompt.get().contains("relatedKnowledge"));aiOverride.set(null);

  // 大模型组卷：仅允许从候选选题，严格校验数量与重复。
  long q1=question("SINGLE","AI组卷题一","A",""),q2=question("SINGLE","AI组卷题二","B",""),q3=question("SINGLE","AI组卷题三","A","");
  var rule=map("type","SINGLE","knowledgeId",kid,"difficulty",2,"count",3,"points",4);
  calls=aiCalls.get();response(post("/api/ai/paper"),teacher,map("rules",List.of(rule),"consent",false),400);assertEquals(calls,aiCalls.get());
  aiOverride.set(json(map("items",List.of(map("id",q1),map("id",q2),map("id",q3)))));
  var aiPaper=response(post("/api/ai/paper"),teacher,map("rules",List.of(rule),"consent",true),200);
  assertEquals("AI",aiPaper.get("source"));assertEquals(12,l(aiPaper,"total"));assertEquals(3,list(aiPaper,"questions",10).size());
  assertEquals(1,db.count("SELECT COUNT(*) FROM audit_log WHERE action='AI_PAPER'"));
  aiOverride.set(json(map("items",List.of(map("id",q1),map("id",q1),map("id",q2)))));
  response(post("/api/ai/paper"),teacher,map("rules",List.of(rule),"consent",true),502);
  aiOverride.set(json(map("items",List.of(map("id",q1),map("id",q2)))));
  response(post("/api/ai/paper"),teacher,map("rules",List.of(rule),"consent",true),502);
  assertTrue(db.count("SELECT COUNT(*) FROM audit_log WHERE action='AI_PAPER_FAIL'")>=2);aiOverride.set(null);

  // 薄弱知识点推荐与错题本：含可练习题目数量、知识点名称。
  long kid2=l(db.one("SELECT id FROM knowledge WHERE id<>? ORDER BY id LIMIT 1",kid),"id");
  long weakQ=l(response(post("/api/questions"),teacher,map("knowledgeId",kid2,"type","SINGLE","difficulty",1,"stem","推荐练习测试题","options",List.of("甲","乙"),"answer","A","rubric",""),200),"id");
  long weakPaper=createPaper(weakQ);long weakExam=createExam(weakPaper,null,List.of());long weakAttempt=start(weakExam,student);
  response(post("/api/attempts/"+weakAttempt+"/submit"),student,map("answers",map(String.valueOf(weakQ),"B")),200);
  db.run("UPDATE exam SET end_ms=? WHERE id=?",System.currentTimeMillis()-1,weakExam);response(post("/api/exams/"+weakExam+"/release"),teacher,null,200);
  var learn=response(get("/api/learning"),student,null,200);var wrong=list(learn,"wrong",100);assertTrue(wrong.size()>=1);assertTrue(obj(wrong.get(wrong.size()-1)).containsKey("knowledgeName"));
  var recs=list(learn,"recommendations",20);var weakRec=recs.stream().map(x->obj(x)).filter(x->l(x,"id")==kid2).findFirst().orElseThrow();
  assertTrue(l(weakRec,"practiceCount")>=1);
  response(get("/api/practice/"+kid2),student,null,200);

  // 统计报表：成绩分布、知识点/题型、AI 一致率与流程成功率。
  var adminStats=response(get("/api/statistics"),admin,null,200);var ac=obj(adminStats.get("counts"));
  assertEquals(db.count("SELECT COUNT(*) FROM app_user WHERE active=TRUE"),l(ac,"users"));
  assertEquals(db.count("SELECT COUNT(*) FROM app_user WHERE active=TRUE AND role='STUDENT'"),l(ac,"students"));
  // 教师统计仅限自己班级：当前仅 student 在“软件 1 班”，其它学生不计入。
  var stats=response(get("/api/statistics"),teacher,null,200);
  var counts=obj(stats.get("counts"));assertEquals(1,l(counts,"students"));assertEquals(1,l(counts,"users"));
  assertEquals(5,list(stats,"scoreDistribution",10).size());assertFalse(list(stats,"knowledgeMastery",1000).isEmpty());assertFalse(list(stats,"typeAccuracy",10).isEmpty());
  assertNotNull(stats.get("aiAgreement"));assertTrue(((Map<?,?>)stats.get("process")).containsKey("aiPaper"));
  var examRows=list(stats,"exams",1000);var weakRow=examRows.stream().map(x->obj(x)).filter(x->l(x,"id")==weakExam).findFirst().orElseThrow();assertEquals(0.0,d(weakRow,"passRate"),0.01);
  var logs=response(get("/api/logs"),admin,null,200);var items=list(logs,"items",1000);var paperLog=items.stream().map(x->obj(x)).filter(x->"AI_PAPER".equals(x.get("action"))).findFirst().orElseThrow();assertEquals("王老师",paperLog.get("display_name"));
 }

 @Test @Order(9) void courseScopedIsolation()throws Exception{
  long t2id=l(response(post("/api/users"),admin,map("username","teacher2","displayName","李老师","role","TEACHER","password","Teacher2Pass!"),200),"id");
  teacher2=login("teacher2","Teacher2Pass!");
  // 课程/班级可见范围：管理员全部，教师仅自己负责的班级，学生仅所在班级，其他教师不可见
  var adminCourses=list(response(get("/api/courses"),admin,null,200),"items",100);
  assertTrue(adminCourses.stream().map(x->obj(x)).anyMatch(x->"软件工程".equals(x.get("name"))));
  var teacherCourses=list(response(get("/api/courses"),teacher,null,200),"items",100);
  var software=teacherCourses.stream().map(x->obj(x)).filter(x->l(x,"id")==courseId).findFirst().orElseThrow();
  assertEquals(1,list(software,"classes",100).size());
  assertTrue(list(response(get("/api/courses"),student,null,200),"items",100).stream().map(x->obj(x)).anyMatch(x->l(x,"id")==courseId));
  assertTrue(list(response(get("/api/courses"),teacher2,null,200),"items",100).isEmpty());
  response(post("/api/courses"),teacher,map("name","越权课程"),403);
  // 题库归属：课程题仅本课程教师可见可改；共享题所有教师可读，仅创建者/管理员可改
  courseQ=l(response(post("/api/questions"),teacher,map("knowledgeId",kid,"type","SINGLE","difficulty",1,"stem","课程内题目","options",List.of("甲","乙"),"answer","A","rubric","","courseId",courseId),200),"id");
  sharedQ=l(response(post("/api/questions"),admin,map("knowledgeId",kid,"type","SINGLE","difficulty",1,"stem","共享题目","options",List.of("甲","乙"),"answer","A","rubric","","courseId",0),200),"id");
  var t2questions=list(response(get("/api/questions"),teacher2,null,200),"items",1000);
  assertTrue(t2questions.stream().map(x->obj(x)).noneMatch(x->l(x,"id")==courseQ));
  var sharedView=t2questions.stream().map(x->obj(x)).filter(x->l(x,"id")==sharedQ).findFirst().orElseThrow();
  assertEquals("共享题库",sharedView.get("courseName"));assertEquals(false,sharedView.get("canEdit"));
  var courseView=list(response(get("/api/questions"),teacher,null,200),"items",1000).stream().map(x->obj(x)).filter(x->l(x,"id")==courseQ).findFirst().orElseThrow();
  assertEquals(true,courseView.get("canEdit"));assertEquals("软件工程",courseView.get("courseName"));
  var editBody=map("knowledgeId",kid,"type","SINGLE","difficulty",1,"stem","篡改","options",List.of("甲","乙"),"answer","A","rubric","");
  response(put("/api/questions/"+courseQ),teacher2,editBody,403);
  response(delete("/api/questions/"+courseQ),teacher2,null,403);
  response(put("/api/questions/"+sharedQ),teacher,editBody,403);
  response(delete("/api/questions/"+sharedQ),teacher,null,403);
  response(post("/api/questions"),teacher2,map("knowledgeId",kid,"type","SINGLE","difficulty",1,"stem","越权归属","options",List.of("甲","乙"),"answer","A","rubric","","courseId",courseId),400);
  assertEquals(0,db.count("SELECT COUNT(*) FROM question WHERE stem='篡改'"));
  // 管理员创建共享题目按“代管”记录（actor_role=ADMIN 且 proxy=true）
  var adminLogs=list(response(get("/api/logs"),admin,null,200),"items",1000).stream().map(x->obj(x)).toList();
  var sharedLog=adminLogs.stream().filter(x->"QUESTION_ADD".equals(x.get("action"))&&String.valueOf(x.get("detail")).contains("共享题库")).findFirst().orElseThrow();
  assertEquals("ADMIN",sharedLog.get("actor_role"));assertEquals(true,sharedLog.get("proxy"));
  // 试卷与考试范围
  scopedPaper=l(response(post("/api/papers"),teacher,map("title","软件工程期末卷","courseId",courseId,"questions",List.of(map("id",courseQ,"points",10))),200),"id");
  assertTrue(list(response(get("/api/papers"),teacher2,null,200),"items",100).isEmpty());
  response(get("/api/papers/"+scopedPaper),teacher2,null,403);
  response(post("/api/papers"),teacher2,map("title","自建共享卷","questions",List.of(map("id",sharedQ,"points",5))),200);
  long now=System.currentTimeMillis();
  response(post("/api/exams"),teacher2,map("paperId",scopedPaper,"title","越权考试","startMs",now-60000,"endMs",now+600000,"durationMin",10),403);
  scopedExam=l(response(post("/api/exams"),teacher,map("paperId",scopedPaper,"title","软件工程期末考试","courseId",courseId,"classId",classId,"startMs",now-60000,"endMs",now+600000,"durationMin",10),200),"id");
  scopedAttempt=start(scopedExam,student);
  assertTrue(list(response(get("/api/exams"),student,null,200),"items",1000).stream().map(x->obj(x)).anyMatch(x->l(x,"id")==scopedExam));
  assertTrue(list(response(get("/api/exams"),teacher2,null,200),"items",1000).stream().map(x->obj(x)).noneMatch(x->l(x,"id")==scopedExam));
  String outsider=login("outsider","Outsider123!");
  assertTrue(list(response(get("/api/exams"),outsider,null,200),"items",1000).stream().map(x->obj(x)).noneMatch(x->l(x,"id")==scopedExam));
  response(post("/api/exams/"+scopedExam+"/start"),outsider,null,400);
  response(get("/api/exams/"+scopedExam+"/attempts"),teacher2,null,403);
  response(get("/api/review/"+scopedAttempt),teacher2,null,403);
  response(put("/api/review/"+scopedAttempt+"/"+courseQ),teacher2,map("score",1,"reason","越权"),403);
  response(post("/api/ai/review/"+scopedAttempt+"/"+courseQ),teacher2,map("consent",true),403);
  response(post("/api/exams/"+scopedExam+"/release"),teacher2,null,403);
  response(get("/api/exams/"+scopedExam+"/attempts"),teacher,null,200);
  // 学生列表、日志与统计范围
  assertEquals(1,list(response(get("/api/students"),teacher,null,200),"items",1000).size());
  assertTrue(list(response(get("/api/students"),teacher2,null,200),"items",1000).isEmpty());
  var t2logs=list(response(get("/api/logs"),teacher2,null,200),"items",1000);
  assertFalse(t2logs.isEmpty());assertTrue(t2logs.stream().map(x->obj(x)).allMatch(x->l(x,"actor_id")==t2id));
  assertTrue(list(response(get("/api/logs"),teacher,null,200),"items",1000).stream().map(x->obj(x)).allMatch(x->l(x,"actor_id")==teacherId));
  var t2stats=obj(response(get("/api/statistics"),teacher2,null,200).get("counts"));
  assertEquals(0,l(t2stats,"students"));assertEquals(0,l(t2stats,"exams"));
 }

 @Test @Order(10) void studentBulkImportAndRoster()throws Exception{
  teacher2=login("teacher2","Teacher2Pass!");
  long before=db.count("SELECT COUNT(*) FROM app_user");
  var imported=response(post("/api/users/import"),admin,map("users",List.of(map("username","imp1","displayName","导入一","className","软件 1 班"),map("username","imp2","displayName","导入二","className",""))),200);
  assertEquals(2,l(imported,"count"));assertEquals(1,l(imported,"enrolled"));
  var creds=list(imported,"credentials",10);assertEquals(2,creds.size());
  String p1=(String)creds.stream().map(x->obj(x)).filter(x->"imp1".equals(x.get("username"))).findFirst().orElseThrow().get("initialPassword");
  assertTrue(p1.length()>=8);login("imp1",p1);
  assertEquals(before+2,db.count("SELECT COUNT(*) FROM app_user"));
  var roster=list(response(get("/api/classes/"+classId+"/students"),teacher,null,200),"items",100);
  assertTrue(roster.stream().map(x->obj(x)).anyMatch(x->"imp1".equals(x.get("username"))));
  response(get("/api/classes/"+classId+"/students"),teacher2,null,403);
  response(post("/api/classes/"+classId+"/students"),teacher,map("studentIds",List.of(outsiderId)),403);
  // 任一行失败整批回滚
  response(post("/api/users/import"),admin,map("users",List.of(map("username","imp3","displayName","回滚一"),map("username","student","displayName","重复"))),400);
  assertEquals(0,db.count("SELECT COUNT(*) FROM app_user WHERE username='imp3'"));
  // 统一初始密码
  var fixed=response(post("/api/users/import"),admin,map("users",List.of(map("username","imp4","displayName","导入四")),"password","Import123!"),200);
  assertTrue(list(fixed,"credentials",10).isEmpty());login("imp4","Import123!");
  response(post("/api/users/import"),student,map("users",List.of(map("username","x1","displayName","x"))),403);
  response(post("/api/users/import"),admin,map("users",List.of(map("username","imp5","displayName","弱密码")),"password","123"),400);
 }

 @Test @Order(11) void aiConfigAndQuota()throws Exception{
  response(get("/api/admin/ai-config"),teacher,null,403);response(put("/api/admin/ai-config"),teacher,map("quota",5),403);
  var cfg=response(get("/api/admin/ai-config"),admin,null,200);
  assertEquals(true,cfg.get("configured"));assertEquals("environment",cfg.get("keySource"));assertEquals(30,l(cfg,"quota"));
  assertFalse(json(cfg).contains("fake-test-key"));
  response(put("/api/admin/ai-config"),admin,map("baseUrl","http://example.com/v1"),400);
  response(put("/api/admin/ai-config"),admin,map("baseUrl","ftp://127.0.0.1/v1"),400);
  String providerUrl="http://127.0.0.1:"+provider.getAddress().getPort()+"/v1";
  var updated=response(put("/api/admin/ai-config"),admin,map("baseUrl",providerUrl,"model","fixture-db","apiKey","db-secret-key","quota",2),200);
  assertEquals("fixture-db",updated.get("model"));assertEquals("database",updated.get("keySource"));assertEquals(2,l(updated,"quota"));
  assertFalse(json(updated).contains("db-secret-key"));
  aiApi.aiLimits.reset("user:"+teacherId);
  var st=response(get("/api/ai/status"),teacher,null,200);assertEquals(2,l(st,"quota"));assertEquals(2,l(st,"remaining"));
  var payload=map("knowledgeId",kid,"type","SINGLE","difficulty",1,"count",1,"consent",true);
  response(post("/api/ai/generate"),teacher,payload,200);
  assertTrue(lastPrompt.get().contains("fixture-db"));assertEquals("Bearer db-secret-key",lastAuth.get());
  assertEquals(1,l(response(get("/api/ai/status"),teacher,null,200),"remaining"));
  response(post("/api/ai/generate"),teacher,payload,200);
  assertEquals(0,l(response(get("/api/ai/status"),teacher,null,200),"remaining"));
  response(post("/api/ai/generate"),teacher,payload,429);
  var reset=response(put("/api/admin/ai-config"),admin,map("resetToEnv",true),200);
  assertEquals("fixture",reset.get("model"));assertEquals("environment",reset.get("keySource"));assertEquals(30,l(reset,"quota"));
 }

 @Test @Order(12) void adminOverviewAndScopedCounts()throws Exception{
  teacher2=login("teacher2","Teacher2Pass!");
  response(get("/api/admin/overview"),teacher,null,403);response(get("/api/admin/overview"),student,null,403);
  var overview=response(get("/api/admin/overview"),admin,null,200);
  var counts=obj(overview.get("counts"));
  assertEquals(db.count("SELECT COUNT(*) FROM course"),l(counts,"courses"));assertTrue(l(counts,"courses")>=1);
  assertTrue(l(counts,"classes")>=1);assertTrue(l(counts,"teachers")>=2);assertTrue(l(counts,"sharedQuestions")>=1);
  var today=obj(overview.get("today"));assertTrue(l(today,"loginFailed")>=10);assertTrue(l(today,"loginBlocked")>=1);assertTrue(l(today,"loginSuccess")>=1);
  assertFalse(String.valueOf(obj(overview.get("db")).get("product")).isBlank());
  assertEquals(true,obj(overview.get("ai")).get("configured"));
  assertFalse(list(overview,"recentLogs",20).isEmpty());
  // 教师统计只覆盖自己班级与课程：导入后班级学生数增加，非任课教师仍为 0
  long inClass=db.count("SELECT COUNT(DISTINCT cs.student_id) FROM class_student cs JOIN teaching_class tc ON tc.id=cs.class_id JOIN app_user us ON us.id=cs.student_id WHERE tc.teacher_id=? AND tc.active=TRUE AND us.active=TRUE AND us.role='STUDENT'",teacherId);
  var tCounts=obj(response(get("/api/statistics"),teacher,null,200).get("counts"));
  assertEquals(inClass,l(tCounts,"students"));assertTrue(inClass>=2);assertEquals(inClass,l(tCounts,"users"));
  var t2Counts=obj(response(get("/api/statistics"),teacher2,null,200).get("counts"));
  assertEquals(0,l(t2Counts,"students"));assertEquals(0,l(t2Counts,"exams"));
  assertEquals(db.count("SELECT COUNT(*) FROM question WHERE active=TRUE AND course_id IS NULL"),l(t2Counts,"questions"));
 }
 @Test @Order(13) void earlyEndAndResultFlow()throws Exception{
  long q=question("SINGLE","提前结束题","A","");long p=createPaper(q);long e=createExam(p,null,List.of());
  long a=start(e,student);
  response(put("/api/attempts/"+a+"/answers"),student,map("answers",map(String.valueOf(q),"A")),200);
  // 考试窗口未结束时不能直接发布，但教师可提前结束；学生无权结束考试
  response(post("/api/exams/"+e+"/release"),teacher,null,400);
  response(post("/api/exams/"+e+"/end"),student,null,403);
  response(post("/api/exams/"+e+"/end"),teacher,null,200);
  assertTrue(System.currentTimeMillis()>=db.count("SELECT end_ms FROM exam WHERE id=?",e));
  assertEquals("GRADED",db.one("SELECT state FROM attempt WHERE id=?",a).get("state"));
  assertEquals(5,db.count("SELECT score FROM attempt WHERE id=?",a));
  // 未发布前学生看不到得分；发布后学生能看到分数与参考答案，考试列表也返回已公布分数
  var hidden=response(get("/api/attempts/"+a),student,null,200);
  assertFalse(obj(list(hidden,"questions",100).get(0)).containsKey("answer"));assertFalse(Boolean.TRUE.equals(hidden.get("released")));
  // 未发布时考试列表也不能带出分数
  var preExam=list(response(get("/api/exams"),student,null,200),"items",100).stream().map(x->obj(x)).filter(x->l(x,"id")==e).findFirst().orElseThrow();
  assertNull(obj(preExam.get("attempt")).get("score"));
  response(post("/api/exams/"+e+"/release"),teacher,null,200);
  var shown=response(get("/api/attempts/"+a),student,null,200);
  assertEquals(5,l(shown,"score"));assertTrue(obj(list(shown,"questions",100).get(0)).containsKey("answer"));
  var mine=list(response(get("/api/exams"),student,null,200),"items",100).stream().map(x->obj(x)).filter(x->l(x,"id")==e).findFirst().orElseThrow();
  assertEquals(5,l(obj(mine.get("attempt")),"score"));
  response(post("/api/exams/"+e+"/end"),teacher,null,400);
 }
}
