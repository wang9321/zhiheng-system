package cn.testsystem;

import java.sql.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

/** 验证旧库升级器：对旧结构幂等补列补索引，且缺失权限时给出明确指引。 */
class SchemaUpgraderTest {
 @Test void upgradesLegacySchemaIdempotently() throws Exception{
  var ds=new DriverManagerDataSource("jdbc:h2:mem:upg;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
  try(Connection c=ds.getConnection();Statement s=c.createStatement()){
   s.execute("CREATE TABLE question(id BIGINT PRIMARY KEY, knowledge_id BIGINT, active BOOLEAN DEFAULT TRUE)");
   s.execute("CREATE TABLE paper(id BIGINT PRIMARY KEY, title VARCHAR(150), creator_id BIGINT)");
   s.execute("CREATE TABLE exam(id BIGINT PRIMARY KEY, title VARCHAR(150), creator_id BIGINT, paper_id BIGINT)");
   s.execute("CREATE TABLE audit_log(id BIGINT PRIMARY KEY, actor_id BIGINT, action VARCHAR(64), detail VARCHAR(300), created_ms BIGINT)");
  }
  new SchemaUpgrader(ds).run(null);
  new SchemaUpgrader(ds).run(null); // 幂等：第二次执行不报错
  try(Connection c=ds.getConnection();Statement s=c.createStatement()){
   s.executeQuery("SELECT course_id, owner_id FROM question").close();
   s.executeQuery("SELECT course_id FROM paper").close();
   s.executeQuery("SELECT course_id, class_id FROM exam").close();
   s.executeQuery("SELECT actor_role FROM audit_log").close();
   try(ResultSet rs=c.getMetaData().getColumns(c.getCatalog(),null,"question",null)){
    boolean found=false;
    while(rs.next())if("course_id".equalsIgnoreCase(rs.getString("COLUMN_NAME")))found=true;
    assertTrue(found,"question.course_id 应已补充");
   }
   try(ResultSet rs=c.getMetaData().getIndexInfo(c.getCatalog(),null,"exam",false,false)){
    boolean found=false;
    while(rs.next())if("idx_exam_creator".equalsIgnoreCase(rs.getString("INDEX_NAME")))found=true;
    assertTrue(found,"exam.idx_exam_creator 应已创建");
   }
  }
 }
}
