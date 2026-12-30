package cn.testsystem;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.core.type.TypeReference;
final class Values {
 static final ObjectMapper JSON=new ObjectMapper();
 static Map<String,Object> obj(Object value){if(!(value instanceof Map<?,?>)) throw new ApiError(400,"需要对象");return JSON.convertValue(value,new TypeReference<Map<String,Object>>(){});}
 static String str(Map<String,Object> m,String key,int max,boolean required){Object o=m.get(key);if(o==null&&!required)return "";if(!(o instanceof String s)||s.length()>max||(required&&s.isBlank()))throw new ApiError(400,key+" 格式或长度无效");return ((String)o).strip();}
 /** 密码类字段保留首尾空格，避免“设置时被裁剪、登录时不一致”。 */
 static String secret(Map<String,Object> m,String key,int max,boolean required){Object o=m.get(key);if(o==null&&!required)return "";if(!(o instanceof String s)||s.length()>max||(required&&s.isBlank()))throw new ApiError(400,key+" 格式或长度无效");return s;}
 static long num(Map<String,Object> m,String k,long low,long high){Object o=m.get(k);if(!(o instanceof Number n)||n.doubleValue()!=n.longValue()||n.longValue()<low||n.longValue()>high)throw new ApiError(400,k+" 数值无效");return ((Number)o).longValue();}
 static long id(Map<String,Object> m,String key){return num(m,key,1,Long.MAX_VALUE);}
 static long l(Map<String,Object> m,String k){return ((Number)m.get(k)).longValue();}
 static int i(Map<String,Object> m,String k){return ((Number)m.get(k)).intValue();}
 static double d(Map<String,Object> m,String k){Object o=m.get(k);return o instanceof Number n?n.doubleValue():0;}
 static List<?> list(Map<String,Object> m,String key,int max){Object v=m.get(key);if(!(v instanceof List<?> a)||a.size()>max)throw new ApiError(400,key+" 列表无效");return (List<?>)v;}
 static String json(Object o){try{return JSON.writeValueAsString(o);}catch(Exception e){throw new IllegalStateException(e);}}
 static Map<String,Object> parse(String s){try{return JSON.readValue(s,new TypeReference<Map<String,Object>>(){});}catch(Exception e){throw new ApiError(400,"无效 JSON");}}
 static List<String> strings(String s){try{return JSON.readValue(s,new TypeReference<List<String>>(){});}catch(Exception e){throw new ApiError(400,"无效选项");}}
 static Map<String,Object> map(Object... keys){Map<String,Object> m=new LinkedHashMap<>();for(int i=0;i<keys.length;i+=2)m.put((String)keys[i],keys[i+1]);return m;}
}
