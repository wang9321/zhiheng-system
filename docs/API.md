# REST API

前缀 `/api`；除登录和 health 外，使用 `Authorization: Bearer <JWT>`。
JSON 请求和响应；错误返回 `{"message":"..." }`。400 参数/状态无效、401 未登录、403 权限不足（含越权访问其他教师/班级的数据）、404 资源未找到、409 数据冲突、429 登录尝试过多或 AI 调用超出配额、502/503 模型故障或未配置。

**数据范围**：除特别说明外，“教师/管理员”接口中教师只能访问自己数据范围内的资源（自己创建的，或自己负责的启用教学班所属课程下的），范围外统一返回 403；管理员不受范围限制，但在教学页面的操作会在日志中标记“代管”。学生接口均只返回本人数据或本人可见考试/题目。

| 方法与路径 | 权限 | 用途 |
|---|---|---|
| POST /login | 公开 | username,password -> token,user；失败/限流写 `LOGIN_FAIL` / `LOGIN_BLOCKED` 日志 |
| GET /health | 公开 | 健康检查 |
| GET /me | 登录 | 当前账号 |
| POST /password | 登录 | oldPassword,password |
| GET/POST /users | 管理员 | 查询/创建用户（username,displayName,role,password） |
| PUT /users/{id} | 管理员 | displayName,active,password（可空） |
| POST /users/import | 管理员 | 批量导入学生：`{users:[{username,displayName,className}],password?}`；最多 500 行，班级须已存在的启用教学班且名称唯一；`password` 留空则为每人生成随机 10 位初始密码；整批事务，任一行非法全部回滚；返回 `{count,enrolled,credentials:[{username,displayName,initialPassword}]}`（统一密码时 credentials 为空） |
| GET /logs | 管理员/教师 | 管理员：最近 500 条全部日志；教师：仅 `actor_id=本人` 的日志。每行含 `actor_id,actor_role,action,detail,created_ms,display_name,username`，管理员在教学页面的操作带 `proxy:true`（前端显示“代管”标签） |
| GET /courses | 登录 | 按角色返回可见课程及班级：管理员全部课程/班级；教师仅启用且 `teacher_id=本人` 的班级（及其课程）；学生仅所在启用班级（及其课程）；每个班级含 `teacher_name,student_count` |
| POST /courses | 管理员 | `{name,description}` 创建课程（名称唯一） |
| PUT /courses/{id} | 管理员 | `{name,description,active}` 编辑/停用课程 |
| POST /classes | 管理员 | `{courseId,name,teacherId}` 创建教学班（名称全局唯一，课程须启用，教师须为启用 TEACHER） |
| PUT /classes/{id} | 管理员 | `{name,teacherId,active}` 编辑/停用教学班 |
| GET /classes/{id}/students | 管理员/本班教师 | 班级学生名单；非本班教师 403 |
| POST /classes/{id}/students | 管理员 | `{studentIds:[...]}` 批量加入启用学生，返回 `{added}` |
| DELETE /classes/{id}/students/{sid} | 管理员 | 从班级移除学生 |
| GET /admin/overview | 管理员 | 平台总览：`counts{users,admins,teachers,students,courses,classes,questions,sharedQuestions,exams,runningExams,attempts,graded}`、`today{loginSuccess,loginFailed,loginBlocked,aiCalls}`、`recentLogs`（8 条，含角色与 proxy）、`ai`（同 /admin/ai-config 视图）、`db{product,version}` |
| GET /admin/ai-config | 管理员 | AI 配置：`configured,baseUrl,model,hasKey,keySource(environment/database/none),source,quota,override{baseUrl,model,keySet,quotaSet},env{baseUrl,model,hasKey}`；任何情况下不返回密钥明文 |
| PUT /admin/ai-config | 管理员 | 更新 AI 配置：`{baseUrl?,model?,apiKey?,clearKey?,quota?,resetToEnv?}`；URL 仅允许 HTTPS 或 localhost/127.0.0.1/::1 的 HTTP；quota 1–500；`resetToEnv:true` 删除数据库覆盖回退环境变量；立即生效 |
| POST /knowledge; PUT /knowledge/{id} | 教师/管理员 | nodes,edges；知识点为全校共享资源 |
| GET /knowledge | 登录 | nodes,edges |
| POST /knowledge/edges | 教师/管理员 | fromId,toId |
| DELETE /knowledge/edges/{a}/{b} | 教师/管理员 | 删除关联 |
| GET /questions | 教师/管理员 | query: `knowledgeId,type,difficulty,search,courseId`（`courseId=0` 表示共享题库）；教师仅返回可见范围（共享题 + 自己创建的题 + 自己负责课程题）；每行含 `courseId,courseName,ownerId,canEdit` |
| POST /questions; PUT /questions/{id} | 教师/管理员 | `knowledgeId,type,difficulty,stem,options,answer,rubric,courseId`（0 表示共享题库；教师只能选自己负责的课程，否则 400）；新建自动记录 `ownerId`；共享题/他人题非创建者且非管理员 403；归档题禁止编辑 |
| DELETE /questions/{id} | 教师/管理员 | 归档；仅创建者或管理员 |
| POST /questions/import | 教师/管理员 | `{questions:[...],courseId?}`，归属同新建规则；整批原子 |
| GET/POST /papers | 教师/管理员 | 教师仅可见自己创建或自己负责课程的试卷；创建 `{title,courseId?,questions:[{id,points}]}`，每题须在本人可用题库范围内 |
| GET /papers/{id} | 教师/管理员 | 快照预览；范围外 403 |
| POST /papers/suggest | 教师/管理员 | `{rules:[{type,knowledgeId,difficulty,count,points}]}`，候选题按教师范围过滤；knowledgeId/difficulty=0 不限制 |
| GET /exams | 登录 | 学生：可见的正式考试（通用考试、所在启用班级所属课程考试、限定班级须在本班）+ 被指定补考；教师：自己创建或自己负责课程/班级的考试；管理员：全部。含 `course_name,class_name` |
| POST /exams | 教师/管理员 | `title,paperId,startMs,endMs,durationMin,courseId?,classId?,parentId?,studentIds?`；`courseId=0`/`classId=0` 表示通用/不限班级；试卷须可访问（403）；教师只能选自己负责的课程/班级；班级须启用且属于该课程；补考沿用原考试课程/班级，指定学生须为教师本班学生（管理员不限） |
| POST /exams/{id}/start | 学生 | 创建或续用答卷；不在考试范围内（通用/课程/班级）或不在补考名单返回 400 明确原因 |
| GET /attempts/{id} | 本人 | 答卷和服务端时间、状态；公布后含评分 |
| PUT /attempts/{id}/answers | 本人 | `{answers:{"题目ID":"答案"}}` |
| POST /attempts/{id}/submit | 本人 | `{answers:{...}}`，幂等 |
| GET /exams/{id}/attempts | 教师/管理员 | 答卷列表；教师范围外 403 |
| GET /review/{aid} | 教师/管理员 | 答卷原文和评分；教师范围外 403 |
| PUT /review/{aid}/{qid} | 教师/管理员 | score,reason（人工确认）；教师范围外 403 |
| POST /exams/{id}/release | 教师/管理员 | 发布成绩（须考试窗口已结束且答卷均已评分）；教师范围外 403 |
| POST /exams/{id}/end | 教师/管理员 | 提前结束考试：结束时间提前到当前时间，未交卷答卷立即自动交卷；已发布或未开始返回 400；教师范围外 403 |
| GET /students | 教师/管理员 | 管理员：全部启用学生；教师：仅自己启用教学班内的启用学生 |
| GET /statistics | 教师/管理员 | 管理员为全局口径；教师为自身范围口径：`counts{users,students,questions,exams,graded,passRate}`（教师 `students`=所授启用班级内启用学生去重数，`users` 与 `students` 相同）、`exams`（含 average/max/min/passRate/avgRate）、`scoreDistribution`、`knowledgeMastery`、`typeAccuracy`、`process`（教师仅统计本人操作）、`aiAgreement` |
| GET /learning | 学生 | results,wrong（含 knowledgeId/knowledgeName）,mastery,recommendations（含 prerequisites/practiceCount，仅统计学生可见考试范围内已发布的题目） |
| GET /practice/{knowledgeId} | 学生 | 已公布且不在进行中/未公布考试题目；仅学生可见考试范围内题目 |
| POST /practice/{qid} | 学生 | `{answer}` 核对答案 |
| GET /ai/status | 教师/管理员 | `configured,model,quota,used,remaining,windowSeconds`（按账号统计 5 分钟窗口，无密钥和地址） |
| POST /ai/generate | 教师/管理员 | `knowledgeId,type,difficulty,count,requirements,consent:true,courseId?`；检索上下文按教师可见题库过滤；入库时 `courseId` 归属规则同新建题目；受配额限制（429） |
| POST /ai/paper | 教师/管理员 | `rules:[...],consent:true`；候选题仅来自教师范围/可用题库；模型从候选题选题并排序，服务端严格校验，返回 `{questions,total,source:"AI"}`；受配额限制 |
| POST /ai/review/{aid}/{qid} | 教师/管理员 | `consent:true`；先校验教师对答卷所属考试的访问范围（403）；建议分数/理由，不自动计分；受配额限制 |

题型 SINGLE/MULTIPLE/TRUE_FALSE/SUBJECTIVE，难度 1–3；客观题答案 A–H 字母，判断题 A 正确、B 错误。主观题需评分要点。时间为 Unix 毫秒。JSON 导入原子执行，一题非法则整批回滚。日志不记录密码、密钥或学生作答内容。
