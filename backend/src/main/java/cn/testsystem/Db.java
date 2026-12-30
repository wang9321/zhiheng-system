package cn.testsystem;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

@Component
class Db {
 final JdbcTemplate j;
 Db(JdbcTemplate j){this.j=j;}
 List<Map<String,Object>> all(String sql,Object... p){return j.queryForList(sql,p);}
 Map<String,Object> one(String sql,Object... p){var rows=all(sql,p);if(rows.size()!=1)throw new ApiError(404,"记录不存在");return rows.get(0);}
 long count(String sql,Object... p){return j.queryForObject(sql,Long.class,p);}
 int run(String sql,Object... p){return j.update(sql,p);}
 long insert(String sql,Object... p){var h=new GeneratedKeyHolder();j.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<p.length;i++)s.setObject(i+1,p[i]);return s;},h);return Objects.requireNonNull(h.getKey()).longValue();}

 /** 关键操作审计：记录操作者及其当时的角色，角色随 actor_id 反查，调用方无需重复传。 */
 void log(Long actor,String action,String detail){
  String d=detail==null?"":detail;if(d.length()>300)d=d.substring(0,300);
  run("INSERT INTO audit_log(actor_id,actor_role,action,detail,created_ms) VALUES(?,(SELECT role FROM app_user WHERE id=?),?,?,?)",actor,actor,action,d,System.currentTimeMillis());
 }

 static final Set<String> TEACHING_ACTIONS=Set.of(
  "QUESTION_ADD","QUESTION_EDIT","QUESTION_ARCHIVE","QUESTION_IMPORT","PAPER_CREATE","PAPER_SUGGEST","PAPER_SUGGEST_FAIL",
  "EXAM_PUBLISH","MANUAL_REVIEW","RESULT_RELEASE","AI_GENERATE","AI_GENERATE_FAIL","AI_PAPER","AI_PAPER_FAIL","AI_REVIEW","AI_REVIEW_FAIL",
  "KNOWLEDGE_ADD","KNOWLEDGE_EDIT","EDGE_ADD","EDGE_REMOVE");

 /** 管理员进入教学业务页操作时标记为“代管”，便于与教师本人操作区分。 */
 static void markProxy(Map<String,Object> row){
  if("ADMIN".equals(row.get("actor_role"))&&TEACHING_ACTIONS.contains(String.valueOf(row.get("action"))))row.put("proxy",true);
 }
}
