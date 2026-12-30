package cn.testsystem;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.dao.DataIntegrityViolationException;
class ApiError extends RuntimeException {
 final int status;
 ApiError(int status,String message){super(message);this.status=status;}
 static void require(boolean ok,String message){if(!ok) throw new ApiError(400,message);}
}
@RestControllerAdvice
class Errors {
 @ExceptionHandler(ApiError.class) ResponseEntity<?> api(ApiError e){return ResponseEntity.status(e.status).body(java.util.Map.of("message",e.getMessage()));}
 @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<?> conflict(){return ResponseEntity.status(409).body(java.util.Map.of("message","记录重复或被其他记录引用"));}
 @ExceptionHandler({IllegalArgumentException.class,org.springframework.http.converter.HttpMessageNotReadableException.class,org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,org.springframework.web.bind.MissingServletRequestParameterException.class}) ResponseEntity<?> invalid(){return ResponseEntity.badRequest().body(java.util.Map.of("message","请求格式不正确"));}
}
