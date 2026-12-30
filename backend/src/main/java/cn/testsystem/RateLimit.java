package cn.testsystem;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/** 固定窗口计数器，仅用于内存级限流；多实例部署时各实例独立计数。限额可动态读取配置。 */
final class RateLimit {
 private final long windowMs;
 private final IntSupplier limit;
 private final ConcurrentHashMap<String,long[]> buckets=new ConcurrentHashMap<>();
 RateLimit(long windowMs,int limit){this(windowMs,()->limit);}
 RateLimit(long windowMs,IntSupplier limit){this.windowMs=windowMs;this.limit=limit;}
 private long[] bucket(String key,long now){return buckets.compute(key,(k,v)->v==null||now-v[0]>=windowMs?new long[]{now,0}:v);}
 int limit(){return Math.max(1,limit.getAsInt());}
 boolean blocked(String key){long now=System.currentTimeMillis();long[] b=bucket(key,now);synchronized(b){return b[1]>=limit();}}
 int hit(String key){long now=System.currentTimeMillis();long[] b=bucket(key,now);int count;synchronized(b){count=(int)++b[1];}if(buckets.size()>10000)purge(now);return count;}
 int used(String key){long now=System.currentTimeMillis();long[] b=buckets.get(key);if(b==null)return 0;synchronized(b){return now-b[0]>=windowMs?0:(int)b[1];}}
 int remaining(String key){return Math.max(0,limit()-used(key));}
 void reset(String key){buckets.remove(key);}
 private void purge(long now){buckets.entrySet().removeIf(e->now-e.getValue()[0]>=windowMs);}
}
