package cn.testsystem;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import static cn.testsystem.Values.*;
@Component
class Auth implements HandlerInterceptor {
 final Db db; final byte[] key; final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(); final String dummyHash;
 record User(long id,String username,String displayName,String role,int version){}
 Auth(Db db,@Value("${app.jwt-secret}") String secret){
  this.db=db;
  if(secret==null||secret.isBlank())throw new IllegalStateException("请设置 JWT_SECRET（至少 32 字符）");
  if(secret.length()<32)throw new IllegalStateException("JWT_SECRET 至少 32 字符");
  key=secret.getBytes(StandardCharsets.UTF_8);
  dummyHash=passwords.encode("timing-equalization-dummy");
 }
 static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
 String signature(String s){try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));return b64(mac.doFinal(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 String token(User u){String s=b64("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))+"."+b64(json(map("sub",u.id(),"ver",u.version(),"exp",System.currentTimeMillis()/1000+28800)).getBytes(StandardCharsets.UTF_8));return s+"."+signature(s);}
 User from(Map<String,Object> r){return new User(l(r,"id"),(String)r.get("username"),(String)r.get("display_name"),(String)r.get("role"),i(r,"token_version"));}
 User current(HttpServletRequest r,String... roles){User u=(User)r.getAttribute("user");if(u==null)throw new ApiError(401,"请登录");if(roles.length>0&&!Arrays.asList(roles).contains(u.role()))throw new ApiError(403,"没有权限");return u;}
 @Override public boolean preHandle(HttpServletRequest r,HttpServletResponse s,Object handler){
  if(r.getRequestURI().equals("/api/login")||r.getRequestURI().equals("/api/health")||r.getMethod().equals("OPTIONS"))return true;
  String h=r.getHeader("Authorization");if(h==null||!h.startsWith("Bearer ")||h.length()>2048)throw new ApiError(401,"请登录");
  long uid;int ver;
  // 只把令牌解析/验签错误归为 401；数据库故障应向上抛成 500，不能被伪装成登录失效。
  try{
   String[] p=h.substring(7).split("\\.",-1);if(p.length!=3||!MessageDigest.isEqual(signature(p[0]+"."+p[1]).getBytes(StandardCharsets.UTF_8),p[2].getBytes(StandardCharsets.UTF_8)))throw new IllegalArgumentException();
   var claims=parse(new String(Base64.getUrlDecoder().decode(p[1]),StandardCharsets.UTF_8));if(l(claims,"exp")<=System.currentTimeMillis()/1000)throw new IllegalArgumentException();
   uid=l(claims,"sub");ver=i(claims,"ver");
  }catch(Exception e){throw new ApiError(401,"登录失效，请重新登录");}
  var rows=db.all("SELECT * FROM app_user WHERE id=? AND active=TRUE",uid);
  if(rows.size()!=1)throw new ApiError(401,"登录失效，请重新登录");
  var u=from(rows.get(0));if(u.version()!=ver)throw new ApiError(401,"登录失效，请重新登录");
  r.setAttribute("user",u);return true;
 }
}
@org.springframework.context.annotation.Configuration
class WebConfig implements WebMvcConfigurer {
 final Auth auth; WebConfig(Auth auth){this.auth=auth;}
 public void addInterceptors(InterceptorRegistry r){r.addInterceptor(auth).addPathPatterns("/api/**");}
}
