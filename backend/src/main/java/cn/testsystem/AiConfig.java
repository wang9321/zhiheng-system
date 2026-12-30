package cn.testsystem;

import java.net.URI;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static cn.testsystem.Values.*;
import static cn.testsystem.ApiError.require;

/** AI 运行配置：数据库 system_config 覆盖环境变量；密钥只写不读，接口不返回明文。 */
@Service
class AiConfig {
 static final String KEY_URL="ai_base_url",KEY_KEY="ai_api_key",KEY_MODEL="ai_model",KEY_QUOTA="ai_quota_5min";
 final Db db;final String envUrl,envKey,envModel;
 AiConfig(Db db,@Value("${app.ai.url}")String url,@Value("${app.ai.key}")String key,@Value("${app.ai.model}")String model){this.db=db;this.envUrl=url;this.envKey=key;this.envModel=model;}

 String dbValue(String key){var rows=db.all("SELECT config_value FROM system_config WHERE config_key=?",key);return rows.isEmpty()?null:(String)rows.get(0).get("config_value");}
 String url(){String v=dbValue(KEY_URL);return v==null?envUrl:v;}
 String key(){String v=dbValue(KEY_KEY);return v==null?envKey:v;}
 String model(){String v=dbValue(KEY_MODEL);return v==null?envModel:v;}
 int quota(){String v=dbValue(KEY_QUOTA);try{return v==null?30:Math.max(1,Math.min(500,Integer.parseInt(v)));}catch(Exception e){return 30;}}
 boolean ready(){return !url().isBlank()&&!key().isBlank()&&!model().isBlank();}
 String keySource(){return dbValue(KEY_KEY)!=null?"database":(envKey.isBlank()?"none":"environment");}
 String source(){boolean dbAny=dbValue(KEY_URL)!=null||dbValue(KEY_KEY)!=null||dbValue(KEY_MODEL)!=null;return dbAny?"database":(ready()?"environment":"none");}

 Map<String,Object> adminView(){
  String dbUrl=dbValue(KEY_URL),dbModel=dbValue(KEY_MODEL),dbQuota=dbValue(KEY_QUOTA);
  return map("configured",ready(),"baseUrl",url(),"model",model(),"hasKey",!key().isBlank(),"keySource",keySource(),"source",source(),"quota",quota(),
   "override",map("baseUrl",dbUrl==null?"":dbUrl,"model",dbModel==null?"":dbModel,"keySet",dbValue(KEY_KEY)!=null,"quotaSet",dbQuota!=null),
   "env",map("baseUrl",envUrl,"model",envModel,"hasKey",!envKey.isBlank()));
 }

 void update(Map<String,Object> m,long admin){
  if(Boolean.TRUE.equals(m.get("resetToEnv"))){
   db.run("DELETE FROM system_config WHERE config_key IN (?,?,?,?)",KEY_URL,KEY_KEY,KEY_MODEL,KEY_QUOTA);
   db.log(admin,"AI_CONFIG_UPDATE","恢复环境变量配置");return;
  }
  if(m.containsKey("baseUrl")){String v=str(m,"baseUrl",500,false);if(!v.isBlank())validateUrl(v);set(KEY_URL,v.isBlank()?null:v,admin);}
  if(m.containsKey("model")){String v=str(m,"model",100,false);set(KEY_MODEL,v.isBlank()?null:v,admin);}
  if(Boolean.TRUE.equals(m.get("clearKey")))set(KEY_KEY,null,admin);
  else if(m.containsKey("apiKey")){String k=secret(m,"apiKey",500,false);if(!k.isBlank())set(KEY_KEY,k,admin);}
  if(m.containsKey("quota")){int q=(int)num(m,"quota",1,500);set(KEY_QUOTA,String.valueOf(q),admin);}
  String effective=url();if(!effective.isBlank())validateUrl(effective);
  db.log(admin,"AI_CONFIG_UPDATE","更新 AI 配置：模型 "+Retriever.clip(model(),80)+"，配额 "+quota()+"/5 分钟");
 }

 static void validateUrl(String url){
  URI uri;
  try{uri=URI.create(url);}catch(IllegalArgumentException e){throw new ApiError(400,"AI 地址无效");}
  require("https".equals(uri.getScheme())||("http".equals(uri.getScheme())&&List.of("localhost","127.0.0.1","::1").contains(uri.getHost())),"AI 地址必须为 HTTPS 或本机 HTTP");
  require(uri.getUserInfo()==null&&uri.getQuery()==null&&uri.getFragment()==null,"AI 地址无效");
 }

 void set(String key,String value,long admin){
  if(value==null){db.run("DELETE FROM system_config WHERE config_key=?",key);return;}
  long now=System.currentTimeMillis();
  if(db.run("UPDATE system_config SET config_value=?,updated_ms=?,updated_by=? WHERE config_key=?",value,now,admin,key)==0)
   db.run("INSERT INTO system_config(config_key,config_value,updated_ms,updated_by) VALUES(?,?,?,?)",key,value,now,admin);
 }
}
