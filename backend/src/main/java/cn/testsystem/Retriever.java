package cn.testsystem;

import java.util.*;
import java.util.regex.*;
import org.springframework.stereotype.Component;
import static cn.testsystem.Values.*;

/**
 * 轻量检索（RAG 的检索部分）：不依赖向量库，用中文二元切词 + 英文单词匹配知识点与题库。
 * 检索结果作为上下文注入大模型提示词，用于关联知识点补充和避免重复出题。
 */
@Component
class Retriever {
 final Db db;
 Retriever(Db db){this.db=db;}
 static final Pattern WORD=Pattern.compile("[A-Za-z][A-Za-z0-9+#._-]{1,30}");
 static final Pattern HAN=Pattern.compile("[\\u4e00-\\u9fff]{2,}");

 static Set<String> tokens(String text){
  Set<String> out=new HashSet<>();
  if(text==null||text.isBlank())return out;
  var w=WORD.matcher(text);
  while(w.find())out.add(w.group().toLowerCase(Locale.ROOT));
  var h=HAN.matcher(text);
  while(h.find()){
   String s=h.group();
   for(int i=0;i+1<s.length();i++)out.add(s.substring(i,i+2));
  }
  return out;
 }

 static String clip(String s,int max){
  if(s==null)return "";
  s=s.strip();
  return s.length()<=max?s:s.substring(0,max)+"…";
 }

 Map<String,Object> context(long knowledgeId,String query,int knowledgeLimit,int questionLimit){
  return context(knowledgeId,query,knowledgeLimit,questionLimit,null);
 }

 /** 传入当前操作者时，检索已有题目也限定在其可见的题库范围（共享题库 + 自己创建的题目 + 所负责课程）。 */
 Map<String,Object> context(long knowledgeId,String query,int knowledgeLimit,int questionLimit,Auth.User viewer){
  Set<String> qTokens=tokens(query);
  var nodes=db.all("SELECT id,name,description FROM knowledge ORDER BY id");
  var edges=db.all("SELECT from_id,to_id FROM knowledge_edge");
  Set<Long> neighbors=new HashSet<>();
  for(var e:edges){
   long a=l(e,"from_id"),b=l(e,"to_id");
   if(a==knowledgeId)neighbors.add(b);
   if(b==knowledgeId)neighbors.add(a);
  }
  record Scored(Map<String,Object> node,double score){}
  List<Scored> scored=new ArrayList<>();
  for(var n:nodes){
   long id=l(n,"id");
   if(id==knowledgeId)continue;
   Set<String> nt=tokens(String.valueOf(n.get("name")));
   Set<String> dt=tokens(String.valueOf(n.get("description")));
   int nameHits=0,descHits=0;
   for(var t:qTokens){if(nt.contains(t))nameHits++;else if(dt.contains(t))descHits++;}
   double score=nameHits*2.0+descHits;
   if(neighbors.contains(id))score+=1.5;
   if(score>0)scored.add(new Scored(n,score));
  }
  scored.sort(Comparator.comparingDouble((Scored s)->s.score()).reversed().thenComparingLong(s->l(s.node(),"id")));
  List<Map<String,Object>> related=new ArrayList<>();
  for(var s:scored){
   if(related.size()>=knowledgeLimit)break;
   var n=s.node();
   related.add(map("id",n.get("id"),"name",n.get("name"),"description",clip(String.valueOf(n.get("description")),240),"score",Math.round(s.score()*10)/10.0));
  }
  List<Map<String,Object>> questions=new ArrayList<>();
  if(questionLimit>0){
   List<Map<String,Object>> rows;
   if(viewer==null||"ADMIN".equals(viewer.role())){
    rows=db.all("SELECT id,knowledge_id,type,difficulty,stem FROM question WHERE active=TRUE ORDER BY id DESC LIMIT 1000");
   }else{
    rows=db.all("SELECT id,knowledge_id,type,difficulty,stem FROM question WHERE active=TRUE AND (course_id IS NULL OR owner_id=? OR course_id IN (SELECT course_id FROM teaching_class WHERE teacher_id=? AND active=TRUE)) ORDER BY id DESC LIMIT 1000",viewer.id(),viewer.id());
   }
   record Q(Map<String,Object> row,int score){}
   List<Q> ranked=new ArrayList<>();
   for(var row:rows){
    int hits=0;
    for(var t:tokens(String.valueOf(row.get("stem"))))if(qTokens.contains(t))hits++;
    int score=hits+(l(row,"knowledge_id")==knowledgeId?2:0);
    if(score>0)ranked.add(new Q(row,score));
   }
   ranked.sort(Comparator.comparingInt((Q q)->q.score()).reversed().thenComparingLong(q->l(q.row(),"id")));
   for(var q:ranked){
    if(questions.size()>=questionLimit)break;
    var row=q.row();
    questions.add(map("id",row.get("id"),"knowledgeId",row.get("knowledge_id"),"type",row.get("type"),"difficulty",row.get("difficulty"),"stem",clip(String.valueOf(row.get("stem")),160)));
   }
  }
  return map("relatedKnowledge",related,"relatedQuestions",questions);
 }
}
