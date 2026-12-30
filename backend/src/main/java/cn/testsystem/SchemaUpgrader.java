package cn.testsystem;

import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 旧库增量升级：CREATE TABLE IF NOT EXISTS 不会给已存在的表补列，这里在启动时按元数据幂等补列与索引。
 * 必须先于 Seed 执行（@Order(0)）。新库由 schema.sql 直接建好，这里不会产生变更。
 */
@Component
@Order(0)
class SchemaUpgrader implements ApplicationRunner {
 final DataSource ds;
 SchemaUpgrader(DataSource ds){this.ds=ds;}
 @Override public void run(ApplicationArguments args)throws Exception{
  try(Connection c=ds.getConnection()){
   addColumn(c,"question","course_id","BIGINT");
   addColumn(c,"question","owner_id","BIGINT");
   addColumn(c,"paper","course_id","BIGINT");
   addColumn(c,"exam","course_id","BIGINT");
   addColumn(c,"exam","class_id","BIGINT");
   addColumn(c,"audit_log","actor_role","VARCHAR(20)");

   addIndex(c,"question","idx_question_course","CREATE INDEX idx_question_course ON question(course_id)");
   addIndex(c,"question","idx_question_owner","CREATE INDEX idx_question_owner ON question(owner_id)");
   addIndex(c,"paper","idx_paper_creator","CREATE INDEX idx_paper_creator ON paper(creator_id)");
   addIndex(c,"paper","idx_paper_course","CREATE INDEX idx_paper_course ON paper(course_id)");
   addIndex(c,"exam","idx_exam_creator","CREATE INDEX idx_exam_creator ON exam(creator_id)");
   addIndex(c,"exam","idx_exam_course","CREATE INDEX idx_exam_course ON exam(course_id)");
   addIndex(c,"audit_log","idx_audit_actor","CREATE INDEX idx_audit_actor ON audit_log(actor_id, created_ms)");
   addIndex(c,"audit_log","idx_audit_created","CREATE INDEX idx_audit_created ON audit_log(created_ms)");
  }
 }
 void addColumn(Connection c,String table,String column,String ddl)throws SQLException{
  if(hasColumn(c,table,column))return;
  try(Statement s=c.createStatement()){s.execute("ALTER TABLE "+table+" ADD COLUMN "+column+" "+ddl);}
  catch(SQLException e){throw new IllegalStateException("旧库升级失败：无法为 "+table+" 表补充列 "+column+"。请用数据库管理员账号执行 scripts/mysql-upgrade.sql，或为该账号授予 ALTER 权限后重启。原始错误："+e.getMessage(),e);}
 }
 boolean hasColumn(Connection c,String table,String column)throws SQLException{
  for(String t:variants(table)){
   try(ResultSet rs=c.getMetaData().getColumns(c.getCatalog(),null,t,null)){
    while(rs.next())if(column.equalsIgnoreCase(rs.getString("COLUMN_NAME")))return true;
   }
  }
  return false;
 }
 void addIndex(Connection c,String table,String index,String sql)throws SQLException{
  if(hasIndex(c,table,index))return;
  try(Statement s=c.createStatement()){s.execute(sql);}
  catch(SQLException e){throw new IllegalStateException("旧库升级失败：无法为 "+table+" 表创建索引 "+index+"。请用数据库管理员账号执行 scripts/mysql-upgrade.sql 后重启。原始错误："+e.getMessage(),e);}
 }
 boolean hasIndex(Connection c,String table,String index)throws SQLException{
  for(String t:variants(table)){
   try(ResultSet rs=c.getMetaData().getIndexInfo(c.getCatalog(),null,t,false,false)){
    while(rs.next()){String name=rs.getString("INDEX_NAME");if(name!=null&&index.equalsIgnoreCase(name))return true;}
   }
  }
  return false;
 }
 static String[] variants(String table){return new String[]{table,table.toUpperCase(Locale.ROOT)};}
}
