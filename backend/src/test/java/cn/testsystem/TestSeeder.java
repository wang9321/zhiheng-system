package cn.testsystem;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static cn.testsystem.Values.*;
/** 仅测试环境使用的固定夹具：教师/学生账号、课程班级与知识点题库。生产启动不会加载。 */
@Component
@Order(2)
@ConditionalOnProperty(name="app.test-seed",havingValue="true")
class TestSeeder implements ApplicationRunner {
 final Db db;final Auth auth;final Bank bank;final QuestionMapper mapper;
 TestSeeder(Db db,Auth auth,Bank bank,QuestionMapper mapper){this.db=db;this.auth=auth;this.bank=bank;this.mapper=mapper;}
 @Override @Transactional public void run(ApplicationArguments args){
  add("teacher","王老师","TEACHER","Teacher123!");
  add("student","李同学","STUDENT","Student123!");
  Long teacherId=userId("teacher"),studentId=userId("student"),courseId=null;
  if(teacherId!=null&&db.count("SELECT COUNT(*) FROM course")==0){
   courseId=db.insert("INSERT INTO course(name,description) VALUES(?,?)","Java 程序设计","测试课程：面向对象、集合、异常与 Spring 基础");
   long classId=db.insert("INSERT INTO teaching_class(course_id,name,teacher_id) VALUES(?,?,?)",courseId,"Java 2026 春季 1 班",teacherId);
   if(studentId!=null)db.run("INSERT INTO class_student(class_id,student_id) VALUES(?,?)",classId,studentId);
  }
  if(db.count("SELECT COUNT(*) FROM knowledge")>0)return;
  String[][] groups={{"Java 基础","变量与数据类型","运算符","流程控制","数组","方法","字符串","异常处理","泛型","集合框架"},{"面向对象","类与对象","封装","继承","多态","抽象类","接口","构造方法","静态成员","访问控制"},{"数据库","关系模型","主键与外键","SELECT 查询","JOIN 连接","聚合函数","索引","事务","隔离级别","SQL 注入防护"},{"Spring Boot","依赖注入","自动配置","REST API","MVC","参数校验","异常处理机制","MyBatis-Plus","配置管理","单元测试"},{"Web 开发","HTTP","JSON","Vue 响应式","组件","路由","状态管理","JWT","RBAC","跨域"}};
  Map<String,Long> nodes=new LinkedHashMap<>();
  for(String[] group:groups){long center=0;for(int i=0;i<group.length;i++){long n=db.insert("INSERT INTO knowledge(name,description) VALUES(?,?)",group[i],group[0]+" · "+group[i]);nodes.put(group[i],n);if(i==0)center=n;else db.run("INSERT INTO knowledge_edge(from_id,to_id) VALUES(?,?)",n,center);}}
  Object[][] examples={
   {"变量与数据类型","SINGLE",1,"Java 中用于表示真假值的类型是？",List.of("int","boolean","double","String"),"B",""},
   {"流程控制","TRUE_FALSE",1,"while 循环可能一次也不执行。",List.of(),"A",""},
   {"数组","SINGLE",1,"长度为 5 的 Java 数组最后一个元素的下标是？",List.of("5","4","1","0"),"B",""},
   {"异常处理","MULTIPLE",2,"以下哪些关键字用于 Java 异常处理？",List.of("try","catch","finally","package"),"ABC",""},
   {"继承","SINGLE",1,"Java 类使用什么关键字继承父类？",List.of("implements","extends","import","new"),"B",""},
   {"多态","SUBJECTIVE",2,"简述 Java 运行时多态及其应用。",List.of(),"父类引用指向子类对象，运行时按实际类型调用重写方法。","说明父类引用和子类实例；说明方法重写和动态绑定；给出合理示例。"},
   {"接口","TRUE_FALSE",2,"一个 Java 类可以实现多个接口。",List.of(),"A",""},
   {"主键与外键","SINGLE",1,"主键用于？",List.of("唯一标识记录","允许重复记录","加密所有记录","删除表"),"A",""},
   {"JOIN 连接","SINGLE",2,"保留左表全部记录的连接是？",List.of("INNER JOIN","LEFT JOIN","CROSS JOIN","RIGHT JOIN"),"B",""},
   {"事务","SUBJECTIVE",3,"解释数据库事务的 ACID 四个特性。",List.of(),"原子性、一致性、隔离性、持久性。","每个正确解释各占四分之一；仅列名称酌情给分。"},
   {"SQL 注入防护","MULTIPLE",2,"哪些做法有助于防止 SQL 注入？",List.of("参数化查询","拼接用户输入","预编译语句","最小权限"),"ACD",""},
   {"依赖注入","SINGLE",2,"Spring IoC 容器主要负责什么？",List.of("管理 Bean 与依赖","生成图片","管理硬盘","执行浏览器脚本"),"A",""},
   {"REST API","TRUE_FALSE",1,"GET 请求通常用于读取资源。",List.of(),"A",""},
   {"JWT","SUBJECTIVE",2,"说明 JWT 签名的用途及局限。",List.of(),"签名保证完整性和来源真实性，不代表加密，需校验有效期。","完整性；验证签名与有效期；载荷不保密。"},
   {"RBAC","SINGLE",1,"RBAC 权限管理的基本思想是？",List.of("随机分配","按角色授权","按颜色授权","共享密码"),"B",""},
   {"Vue 响应式","SINGLE",2,"Vue 3 中用于声明响应式原始值的 API 是？",List.of("ref","alert","fetch","parseInt"),"A",""},
   {"HTTP","MULTIPLE",2,"以下哪些通常为 HTTP 成功状态码？",List.of("200","201","404","500"),"AB",""},
  };
  for(Object[] e:examples){var q=bank.validate(map("knowledgeId",nodes.get(e[0]),"type",e[1],"difficulty",e[2],"stem",e[3],"options",e[4],"answer",e[5],"rubric",e[6]));q.courseId=courseId;q.ownerId=teacherId;q.active=true;mapper.insert(q);}
 }
 Long userId(String name){var rows=db.all("SELECT id FROM app_user WHERE username=?",name);return rows.isEmpty()?null:l(rows.get(0),"id");}
 long add(String name,String display,String role,String pass){return db.insert("INSERT INTO app_user(username,display_name,password_hash,role) VALUES(?,?,?,?)",name,display,auth.passwords.encode(pass),role);}
}
