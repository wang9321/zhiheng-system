package cn.testsystem;
import com.baomidou.mybatisplus.annotation.*;
@TableName("question")
public class Question {
 @TableId(type=IdType.AUTO) public Long id;
 public Long knowledgeId;
 public String type;
 public Integer difficulty;
 public String stem;
 public String optionsJson;
 public String answer;
 public String rubric;
 public Boolean active;
 public Long courseId;
 public Long ownerId;
}
