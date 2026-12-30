#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""为“知衡”系统初始化一套完整演示数据（课程 / 教学班 / 账号 / 知识点 / 题库 / 试卷 / 考试 / 答卷 / 成绩）。

特点：
- 业务数据全部通过后端 HTTP 接口写入：走完整校验、权限与审计日志，可在系统里直接体验各端功能。
- 只有“把已批阅的历史考试时间改到过去”这一步用 mysql 客户端直连数据库（考试发布要求已过结束时间）。
- 可重复执行：已存在的用户/课程/班级/知识点/题目/试卷/考试会按名称复用，不会重复插入。

用法（先启动后端，再执行）：
    python scripts/seed-demo-data.py --base http://127.0.0.1:8080 \
        --db-password "<exam_app 的密码>"
或设置环境变量 DB_PASSWORD 后直接运行。密码参数见 --help（默认值对应本机演示环境）。
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

HOUR = 3600 * 1000
DAY = 24 * HOUR

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

# ---------------------------------------------------------------------------
# 基础数据定义
# ---------------------------------------------------------------------------

COURSE_DEFS = [
    ("java", "Java 程序设计", ""),
    ("ds", "数据结构",
     "数据结构是计算机类专业的核心课程，系统讲授线性表、栈与队列、树与二叉树、图、查找与排序等经典结构与算法，"
     "强调逻辑结构、存储实现与算法复杂度分析，是后续操作系统、编译原理、数据库系统等课程的重要基础。"),
    ("db", "数据库原理",
     "数据库原理围绕关系数据库展开，系统讲授关系模型与关系代数、SQL 语言、数据库设计与范式、索引与查询优化、"
     "事务与并发控制、备份恢复与安全等内容，培养学生数据库建模、应用与初步管理能力。"),
]

TEACHER_DEFS = [
    ("teacher_li", "李老师"),
    ("teacher_zhao", "赵老师"),
]

# (键, 课程键, 班级名, 授课教师用户名)
CLASS_DEFS = [
    ("java1", "java", "大王班", "teacher"),
    ("java2", "java", "Java 2026 春季 2 班", "teacher"),
    ("ds1", "ds", "数据结构 2026 春季 1 班", "teacher_li"),
    ("db1", "db", "数据库 2026 春季 1 班", "teacher_zhao"),
]

# (用户名, 姓名, 班级名)；通过批量导入接口创建，统一初始密码
STUDENT_DEFS = [
    ("20260101", "陈晨", "大王班"),
    ("20260102", "李想", "大王班"),
    ("20260201", "王悦", "Java 2026 春季 2 班"),
    ("20260202", "赵磊", "Java 2026 春季 2 班"),
    ("20260203", "孙悦", "Java 2026 春季 2 班"),
    ("20260204", "周航", "Java 2026 春季 2 班"),
    ("20260301", "吴迪", "数据结构 2026 春季 1 班"),
    ("20260302", "郑爽", "数据结构 2026 春季 1 班"),
    ("20260303", "冯雪", "数据结构 2026 春季 1 班"),
    ("20260304", "蒋涛", "数据结构 2026 春季 1 班"),
    ("20260305", "沈梦", "数据结构 2026 春季 1 班"),
    ("20260401", "韩梅", "数据库 2026 春季 1 班"),
    ("20260402", "杨帆", "数据库 2026 春季 1 班"),
    ("20260403", "朱琳", "数据库 2026 春季 1 班"),
    ("20260404", "秦朗", "数据库 2026 春季 1 班"),
    ("20260405", "何静", "数据库 2026 春季 1 班"),
]

# (键, 名称, 描述, 创建者用户名)
KNOWLEDGE_DEFS = [
    # Java 程序设计
    ("j_syntax", "基础语法", "标识符、关键字、数据类型、运算符与基本输入输出。", "teacher"),
    ("j_flow", "流程控制", "分支（if/switch）与循环（for/while/do-while）语句及跳转控制。", "teacher"),
    ("j_array", "数组与方法", "一维与二维数组、方法定义与重载、参数传递与递归。", "teacher"),
    ("j_oop", "面向对象基础", "类与对象、成员变量与方法、构造方法、this 与 static 关键字。", "teacher"),
    ("j_inherit", "封装继承多态", "访问修饰符、继承与方法重写、多态与动态绑定、super 与 final。", "teacher"),
    ("j_interface", "抽象类与接口", "abstract 类与 interface 的定义、区别与使用场景。", "teacher"),
    ("j_exception", "异常处理", "try-catch-finally、throw 与 throws、受检异常与运行时异常。", "teacher"),
    ("j_collection", "集合框架", "List、Set、Map 常用实现类的特点与选用。", "teacher"),
    ("j_generic", "泛型", "泛型类、泛型方法、通配符与类型擦除。", "teacher"),
    ("j_io", "IO 流", "字节流、字符流、缓冲流与文件读写。", "teacher"),
    ("j_thread", "多线程", "线程的创建与启动、生命周期、同步与线程安全。", "teacher"),
    ("j_lambda", "Lambda 与 Stream", "函数式接口、Lambda 表达式与 Stream 流水线操作。", "teacher"),
    # 数据结构
    ("d_complexity", "算法复杂度分析", "时间复杂度与空间复杂度的表示和常见量级比较。", "teacher_li"),
    ("d_list", "线性表", "顺序表与链表的存储结构与基本操作。", "teacher_li"),
    ("d_stack", "栈与队列", "栈（LIFO）与队列（FIFO）的存储结构与典型应用。", "teacher_li"),
    ("d_string", "字符串与 KMP", "串的存储、模式匹配及 KMP 算法。", "teacher_li"),
    ("d_tree", "树与二叉树", "树的定义、二叉树性质、存储结构与遍历。", "teacher_li"),
    ("d_bst", "二叉搜索树与平衡树", "二叉搜索树操作、平衡二叉树（AVL）与调整。", "teacher_li"),
    ("d_heap", "堆与优先队列", "堆的定义、建堆与堆排序、优先队列应用。", "teacher_li"),
    ("d_graph", "图的基本概念", "图的定义、术语、存储结构（邻接矩阵与邻接表）。", "teacher_li"),
    ("d_traverse", "图的遍历", "深度优先搜索与广度优先搜索。", "teacher_li"),
    ("d_shortest", "最短路径", "Dijkstra 与 Floyd 算法的思想与适用条件。", "teacher_li"),
    ("d_mst", "最小生成树", "Prim 与 Kruskal 算法的思想与实现。", "teacher_li"),
    ("d_sort", "排序算法", "插入、交换、选择、归并、基数排序及性能比较。", "teacher_li"),
    ("d_hash", "哈希表", "哈希函数、冲突处理与查找效率。", "teacher_li"),
    # 数据库原理
    ("k_intro", "数据库系统概述", "数据库、DBMS 与数据库系统的三级模式结构。", "teacher_zhao"),
    ("k_relational", "关系模型与关系代数", "关系、元组、属性、主键与外键，选择、投影、连接等运算。", "teacher_zhao"),
    ("k_er", "ER 模型设计", "实体、属性、联系及 E-R 图向关系模式的转换。", "teacher_zhao"),
    ("k_ddl", "SQL 数据定义", "CREATE/ALTER/DROP 与常用数据类型。", "teacher_zhao"),
    ("k_query", "SQL 数据查询", "SELECT 语句、连接查询、子查询、分组与聚合。", "teacher_zhao"),
    ("k_integrity", "约束与完整性", "实体完整性、参照完整性与用户定义完整性。", "teacher_zhao"),
    ("k_index", "索引与 B+ 树", "索引的作用、B+ 树结构与查询优化。", "teacher_zhao"),
    ("k_normal", "范式与规范化", "函数依赖、1NF/2NF/3NF/BCNF 与规范化。", "teacher_zhao"),
    ("k_tx", "事务与 ACID", "事务的概念与 ACID 特性。", "teacher_zhao"),
    ("k_lock", "并发控制与锁", "并发问题、封锁协议与隔离级别。", "teacher_zhao"),
    ("k_backup", "备份与恢复", "备份类型、日志与故障恢复。", "teacher_zhao"),
    ("k_security", "数据库安全与权限", "用户管理、权限授予与回收。", "teacher_zhao"),
    # 通识（共享题库）
    ("g_system", "计算机系统基础", "计算机硬件组成、数制与数据表示的基础知识。", "admin"),
    ("g_network", "计算机网络基础", "网络分层、常见协议与端口。", "admin"),
    ("g_ethics", "信息素养与学术规范", "信息检索、引用规范与学术诚信。", "admin"),
]

EDGE_DEFS = [
    ("j_syntax", "j_flow"), ("j_flow", "j_array"), ("j_array", "j_oop"), ("j_oop", "j_inherit"),
    ("j_inherit", "j_interface"), ("j_oop", "j_exception"), ("j_inherit", "j_collection"),
    ("j_collection", "j_generic"), ("j_generic", "j_lambda"), ("j_interface", "j_lambda"),
    ("j_oop", "j_io"), ("j_inherit", "j_thread"), ("j_interface", "j_thread"),
    ("d_complexity", "d_list"), ("d_list", "d_stack"), ("d_list", "d_string"), ("d_list", "d_sort"),
    ("d_stack", "d_tree"), ("d_tree", "d_bst"), ("d_tree", "d_heap"), ("d_bst", "d_hash"),
    ("d_tree", "d_graph"), ("d_graph", "d_traverse"), ("d_traverse", "d_shortest"),
    ("d_traverse", "d_mst"), ("d_heap", "d_sort"),
    ("k_intro", "k_relational"), ("k_relational", "k_er"), ("k_relational", "k_ddl"),
    ("k_ddl", "k_query"), ("k_ddl", "k_integrity"), ("k_relational", "k_normal"),
    ("k_query", "k_index"), ("k_integrity", "k_security"), ("k_tx", "k_lock"), ("k_tx", "k_backup"),
    ("g_system", "g_network"),
]

JAVA_Q = [
    dict(key="J1", kid="j_syntax", type="SINGLE", diff=1,
         stem="下列选项中，属于合法 Java 标识符的是（ ）。",
         options=["2var", "_count", "class", "my-var"], answer="B"),
    dict(key="J2", kid="j_flow", type="SINGLE", diff=1,
         stem="下列循环语句中，循环体至少会被执行一次的是（ ）。",
         options=["while 语句", "do-while 语句", "for 语句", "增强 for 语句"], answer="B"),
    dict(key="J3", kid="j_inherit", type="SINGLE", diff=2,
         stem="关于 Java 中的继承，下列说法错误的是（ ）。",
         options=["Java 类只支持单继承", "子类可以直接访问父类中 private 修饰的成员",
                  "构造方法不能被继承", "子类可以通过 super 调用父类的构造方法"], answer="B"),
    dict(key="J4", kid="j_collection", type="SINGLE", diff=2,
         stem="下列集合中，允许存储重复元素且能保持元素插入顺序的是（ ）。",
         options=["HashSet", "TreeSet", "ArrayList", "HashMap"], answer="C"),
    dict(key="J5", kid="j_exception", type="SINGLE", diff=2,
         stem="关于受检异常（checked exception），下列说法正确的是（ ）。",
         options=["RuntimeException 及其子类都属于受检异常", "必须捕获或声明抛出，否则编译无法通过",
                  "Error 属于受检异常", "可以忽略不管，编译和运行都不受影响"], answer="B"),
    dict(key="J6", kid="j_thread", type="SINGLE", diff=2,
         stem="下列关于 Java 线程启动的说法，错误的是（ ）。",
         options=["继承 Thread 类重写 run() 后调用 start() 可启动新线程",
                  "实现 Runnable 接口重写 run()，交给 Thread 对象执行",
                  "直接调用 run() 方法即可启动一个新线程", "可以把任务提交给线程池执行"], answer="C"),
    dict(key="J7", kid="j_inherit", type="MULTIPLE", diff=2,
         stem="面向对象程序设计的三项基本特征是（ ）。",
         options=["封装", "继承", "多态", "编译"], answer="ABC"),
    dict(key="J8", kid="j_collection", type="MULTIPLE", diff=2,
         stem="关于 HashMap，下列说法正确的有（ ）。",
         options=["允许最多一个 null 键", "允许存储 null 值", "是线程安全的", "遍历顺序一定与插入顺序一致"], answer="AB"),
    dict(key="J9", kid="j_exception", type="MULTIPLE", diff=2,
         stem="关于 finally 块，下列说法正确的有（ ）。",
         options=["在 try 或 catch 之后执行", "try 中有 return 时仍会执行",
                  "只能与 catch 同时出现，不能单独与 try 搭配", "常用于释放资源"], answer="ABD"),
    dict(key="J10", kid="j_lambda", type="MULTIPLE", diff=3,
         stem="关于 Java 8 的 Lambda 表达式与 Stream，说法正确的有（ ）。",
         options=["Lambda 可用于实现只有一个抽象方法的函数式接口", "Stream 的中间操作会立即执行",
                  "filter、map 属于中间操作", "可通过 parallelStream() 获取并行流"], answer="ACD"),
    dict(key="J11", kid="j_syntax", type="TRUE_FALSE", diff=1,
         stem="一个 Java 源文件中可以定义多个类，但最多只能有一个 public 类。", answer="A"),
    dict(key="J12", kid="j_inherit", type="TRUE_FALSE", diff=2,
         stem="final 修饰的类不能被继承，final 修饰的方法不能被重写。", answer="A"),
    dict(key="J13", kid="j_interface", type="TRUE_FALSE", diff=2,
         stem="一个 Java 类可以同时继承多个类，并实现多个接口。", answer="B"),
    dict(key="J14", kid="j_generic", type="TRUE_FALSE", diff=2,
         stem="Java 泛型存在类型擦除，List<String> 与 List<Integer> 在运行时具有相同的类型。", answer="A"),
    dict(key="J15", kid="j_oop", type="SUBJECTIVE", diff=2,
         stem="简述类与对象的关系，并说明封装、继承、多态的作用。",
         answer="类是对一类事物共有的属性和行为的抽象描述，是创建对象的模板；对象是类的一个具体实例。"
                "封装把属性和操作隐藏在类内部、只暴露必要接口，提高安全性和可维护性；"
                "继承让子类复用父类的属性和方法并建立 is-a 关系；"
                "多态指同一方法调用在不同对象上表现出不同行为，通过方法重写和父类引用指向子类对象实现，提高程序的可扩展性。",
         rubric="类与对象的关系 4 分；封装、继承、多态各 2 分，说明作用再 5 分。"),
    dict(key="J16", kid="j_thread", type="SUBJECTIVE", diff=3,
         stem="简述线程的生命周期状态，并说明启动线程的正确方式以及直接调用 run() 不能启动新线程的原因。",
         answer="线程生命周期包括新建（NEW）、就绪/运行（RUNNABLE）、阻塞（BLOCKED）、等待（WAITING）、"
                "限时等待（TIMED_WAITING）和终止（TERMINATED）等状态。启动线程应调用 start() 方法，"
                "由 JVM 创建新的线程并在新线程中回调 run() 方法；如果直接调用 run()，它只是当前线程中的一次普通方法调用，"
                "不会创建新线程，也就不能实现并发执行。",
         rubric="状态答出 3 个以上 6 分；正确启动方式 4 分；run() 原因说明清楚 5 分。"),
    dict(key="J17", kid="j_collection", type="SUBJECTIVE", diff=2,
         stem="简述 ArrayList 与 LinkedList 的区别及各自适用场景。",
         answer="ArrayList 底层是动态数组，支持按索引 O(1) 随机访问，但中间插入删除需要移动元素，可能触发扩容；"
                "LinkedList 底层是双向链表，按索引访问需要遍历为 O(n)，但头尾插入删除效率高。"
                "频繁按索引读取、元素数量较稳定时用 ArrayList；频繁在头部或中间插入删除时用 LinkedList。",
         rubric="底层结构各 2 分，性能差异各 3 分，适用场景各 5 分。"),
    dict(key="J18", kid="j_interface", type="SUBJECTIVE", diff=2,
         stem="简述抽象类与接口的区别，并说明各自的适用场景。",
         answer="抽象类可以有构造方法、成员变量和普通方法，子类只能单继承；接口用于定义行为规范，一个类可以实现多个接口，"
                "接口中的成员变量默认是 public static final，方法默认是 public abstract（Java 8 起支持 default、static 方法）。"
                "抽象类适合表达 is-a 关系并复用代码，接口适合表达 can-do 能力约定、实现解耦。",
         rubric="语法区别 10 分，适用场景 10 分。"),
]

DS_Q = [
    dict(key="D1", kid="d_complexity", type="SINGLE", diff=1,
         stem="在长度为 n 的顺序表中按位序查找元素的时间复杂度为（ ）。",
         options=["O(1)", "O(log n)", "O(n)", "O(n²)"], answer="A"),
    dict(key="D2", kid="d_stack", type="SINGLE", diff=1,
         stem="下列数据结构中，遵循“先进先出”原则的是（ ）。",
         options=["栈", "队列", "二叉树", "哈希表"], answer="B"),
    dict(key="D3", kid="d_list", type="SINGLE", diff=2,
         stem="在长度为 n 的单链表中，已知指针 p 指向某个结点，删除 p 的后继结点的时间复杂度为（ ）。",
         options=["O(1)", "O(n)", "O(log n)", "O(n²)"], answer="A"),
    dict(key="D4", kid="d_tree", type="SINGLE", diff=2,
         stem="一棵有 5 个结点的完全二叉树中，叶子结点的个数为（ ）。",
         options=["2", "3", "4", "5"], answer="B"),
    dict(key="D5", kid="d_shortest", type="SINGLE", diff=3,
         stem="Dijkstra 算法用于求解带非负权值图的（ ）。",
         options=["任意两点间最短路径", "单源最短路径", "最小生成树", "拓扑排序序列"], answer="B"),
    dict(key="D6", kid="d_sort", type="SINGLE", diff=2,
         stem="下列排序算法中，平均时间复杂度为 O(n log n) 且属于稳定排序的是（ ）。",
         options=["快速排序", "堆排序", "归并排序", "直接选择排序"], answer="C"),
    dict(key="D7", kid="d_string", type="MULTIPLE", diff=3,
         stem="关于 KMP 算法，下列说法正确的有（ ）。",
         options=["利用 next 数组（前缀函数）避免主串指针回退", "匹配的时间复杂度为 O(m+n)",
                  "暴力匹配的最坏时间复杂度为 O(m×n)", "需要 O(n) 的辅助空间保存模式串的前缀信息"], answer="ABCD"),
    dict(key="D8", kid="d_tree", type="MULTIPLE", diff=2,
         stem="关于二叉树的遍历，下列说法正确的有（ ）。",
         options=["中序遍历二叉搜索树可得到递增序列", "后序遍历序列的最后一个结点是根结点",
                  "前序遍历序列的第一个结点是根结点", "层次遍历通常借助队列实现"], answer="ABCD"),
    dict(key="D9", kid="d_hash", type="MULTIPLE", diff=2,
         stem="关于哈希表处理冲突的方法，下列说法正确的有（ ）。",
         options=["链地址法把同义词组织成链表", "开放地址法可能产生聚集现象",
                  "装填因子越大，发生冲突的可能性越小", "除留余数法是常用的哈希函数构造方法"], answer="ABD"),
    dict(key="D10", kid="d_graph", type="MULTIPLE", diff=2,
         stem="关于图的基本概念，下列说法正确的有（ ）。",
         options=["n 个顶点的无向完全图有 n(n-1)/2 条边", "n 个顶点的有向完全图有 n(n-1) 条弧",
                  "无向图中所有顶点的度之和等于边数的 2 倍", "邻接矩阵适合存储稠密图"], answer="ABCD"),
    dict(key="D11", kid="d_stack", type="TRUE_FALSE", diff=1,
         stem="栈是后进先出的线性结构，插入和删除都在栈顶进行。", answer="A"),
    dict(key="D12", kid="d_traverse", type="TRUE_FALSE", diff=2,
         stem="广度优先搜索通常借助队列实现，可用于求解无权图的单源最短路径。", answer="A"),
    dict(key="D13", kid="d_heap", type="TRUE_FALSE", diff=2,
         stem="大根堆中任一结点的值都不小于其左右孩子结点的值。", answer="A"),
    dict(key="D14", kid="d_bst", type="TRUE_FALSE", diff=2,
         stem="在二叉搜索树中删除有两个孩子的结点时，可用其中序前驱或后继结点替代。", answer="A"),
    dict(key="D15", kid="d_sort", type="SUBJECTIVE", diff=2,
         stem="从平均时间复杂度、最坏时间复杂度、稳定性和辅助空间四个方面比较快速排序与归并排序。",
         answer="快速排序平均时间复杂度 O(n log n)，最坏（如序列基本有序且取端点为基准）为 O(n²)，不稳定，"
                "递归栈平均 O(log n)、最坏 O(n)；归并排序最好、最坏、平均均为 O(n log n)，稳定，需要 O(n) 辅助空间。"
                "数据量大且要求稳定时适合归并排序，平均性能要求高、空间受限时常用快速排序。",
         rubric="四个维度各 3 分，结论 3 分。"),
    dict(key="D16", kid="d_shortest", type="SUBJECTIVE", diff=3,
         stem="简述 Dijkstra 与 Floyd 算法的适用场景和主要区别，并说明 Dijkstra 为什么不能处理负权边。",
         answer="Dijkstra 求单源最短路径，要求边权非负，时间复杂度 O(V²) 或 O(E log V)，采用贪心策略逐次确定最近顶点；"
                "Floyd 求每对顶点之间的最短路径，允许负权边但不能有负权回路，时间复杂度 O(V³)，采用动态规划。"
                "若存在负权边，已经确定的最短路径可能被后续经过负权边的路径更新，破坏贪心选择的正确性，因此 Dijkstra 不能处理负权边。",
         rubric="适用场景与复杂度各 3 分，区别 4 分，负权边原因 5 分。"),
]

DB_Q = [
    dict(key="K1", kid="k_intro", type="SINGLE", diff=1,
         stem="数据库系统的核心是（ ）。",
         options=["数据库", "数据库管理系统", "数据库管理员", "应用程序"], answer="B"),
    dict(key="K2", kid="k_query", type="SINGLE", diff=1,
         stem="在 SQL 中，用于去除查询结果中重复行的关键字是（ ）。",
         options=["UNIQUE", "DISTINCT", "GROUP BY", "ORDER BY"], answer="B"),
    dict(key="K3", kid="k_tx", type="SINGLE", diff=2,
         stem="事务的“一致性”指的是（ ）。",
         options=["事务中的操作要么全部执行要么全部不执行", "事务提交后结果永久保存",
                  "事务执行前后数据库都处于合法一致的状态", "并发事务之间互不干扰"], answer="C"),
    dict(key="K4", kid="k_index", type="SINGLE", diff=2,
         stem="MySQL InnoDB 存储引擎中索引默认采用的数据结构是（ ）。",
         options=["哈希表", "B+ 树", "红黑树", "线段树"], answer="B"),
    dict(key="K5", kid="k_normal", type="SINGLE", diff=2,
         stem="若关系模式 R 属于第二范式，则下列说法正确的是（ ）。",
         options=["R 中所有属性都不可再分", "R 中不存在非主属性对码的部分函数依赖",
                  "R 中不存在非主属性对码的传递函数依赖", "R 中所有属性都是主属性"], answer="B"),
    dict(key="K6", kid="k_lock", type="SINGLE", diff=2,
         stem="关于共享锁（S 锁）与排他锁（X 锁），下列说法正确的是（ ）。",
         options=["多个事务可同时对同一数据项加 X 锁", "持有 S 锁的事务可以读取数据，但不能修改数据",
                  "S 锁与 X 锁可由不同事务在同一数据项上同时持有", "X 锁只允许其他事务读取，不允许修改"], answer="B"),
    dict(key="K7", kid="k_query", type="MULTIPLE", diff=2,
         stem="关于 SQL 中的 LEFT JOIN，下列说法正确的有（ ）。",
         options=["返回左表中的所有行", "右表无匹配时，对应列取 NULL", "与 INNER JOIN 的结果完全相同",
                  "结果行数一定不少于左表行数"], answer="ABD"),
    dict(key="K8", kid="k_tx", type="MULTIPLE", diff=2,
         stem="数据库事务具有的 ACID 特性包括（ ）。",
         options=["原子性", "一致性", "隔离性", "持久性"], answer="ABCD"),
    dict(key="K9", kid="k_index", type="MULTIPLE", diff=3,
         stem="关于 B+ 树索引，下列说法正确的有（ ）。",
         options=["所有数据都存放在叶子结点中", "叶子结点之间通过指针相连，便于范围查询",
                  "非叶子结点只存放键值和指针", "从根结点到任一叶子结点的路径长度相同"], answer="ABCD"),
    dict(key="K10", kid="k_normal", type="MULTIPLE", diff=2,
         stem="关于关系数据库的范式，下列说法正确的有（ ）。",
         options=["第一范式要求属性不可再分", "第二范式消除非主属性对码的部分函数依赖",
                  "第三范式消除非主属性对码的传递函数依赖", "BC 范式的条件比第三范式更严格"], answer="ABCD"),
    dict(key="K11", kid="k_ddl", type="TRUE_FALSE", diff=1,
         stem="SQL 中 DROP TABLE 会删除表结构和数据，而 TRUNCATE TABLE 只删除数据并保留表结构。", answer="A"),
    dict(key="K12", kid="k_relational", type="TRUE_FALSE", diff=2,
         stem="关系代数中的投影运算用于选取满足条件的元组。", answer="B"),
    dict(key="K13", kid="k_lock", type="TRUE_FALSE", diff=2,
         stem="脏读是指一个事务读取了另一个事务尚未提交的数据。", answer="A"),
    dict(key="K14", kid="k_backup", type="TRUE_FALSE", diff=2,
         stem="逻辑备份通常把数据导出为 SQL 脚本，物理备份则直接复制数据库文件。", answer="A"),
    dict(key="K15", kid="k_er", type="SUBJECTIVE", diff=2,
         stem="简述将 E-R 图转换为关系模式时，实体、1:N 联系和 M:N 联系分别如何处理。",
         answer="每个实体转换为一个关系模式，实体的属性作为关系的属性，实体码作为主键；"
                "1:N 联系一般把 1 方的主键作为外键加入 N 方对应的关系模式，联系上的属性也并入 N 方；"
                "M:N 联系需要单独转换为一个关系模式，两端实体的主键共同组成该关系的复合主键，联系自身的属性也放入其中。",
         rubric="实体转换 5 分，1:N 转换 5 分，M:N 转换 5 分。"),
    dict(key="K16", kid="k_tx", type="SUBJECTIVE", diff=3,
         stem="什么是事务？请说明事务的 ACID 特性，并列举隔离性被破坏时可能出现的并发问题。",
         answer="事务是用户定义的一组不可分割的数据库操作序列，这些操作要么全部执行成功，要么全部不执行。"
                "ACID 指原子性（操作不可分割）、一致性（事务前后数据库都处于合法一致状态）、隔离性（并发事务互不干扰）、"
                "持久性（提交后的修改永久保存）。隔离性被破坏可能出现丢失修改、读脏数据、不可重复读和幻读等并发问题。",
         rubric="事务定义 3 分，ACID 每项 2 分共 8 分，并发问题答出 2 个以上 4 分。"),
]

SHARED_Q = [
    dict(key="S1", kid="g_system", type="SINGLE", diff=1,
         stem="二进制数 1011 转换为十进制数是（ ）。",
         options=["9", "11", "13", "15"], answer="B"),
    dict(key="S2", kid="g_network", type="SINGLE", diff=1,
         stem="HTTP 协议默认使用的端口号是（ ）。",
         options=["21", "53", "80", "443"], answer="C"),
    dict(key="S3", kid="g_ethics", type="MULTIPLE", diff=1,
         stem="下列行为属于学术不端的有（ ）。",
         options=["直接复制他人论文内容且不注明出处", "编造或篡改实验数据", "请他人代写课程论文",
                  "在论文中规范引用并标注参考文献"], answer="ABC"),
    dict(key="S4", kid="g_ethics", type="TRUE_FALSE", diff=1,
         stem="引用他人的观点、数据或图表时应当注明出处，遵守学术规范。", answer="A"),
    dict(key="S5", kid="g_network", type="SINGLE", diff=2,
         stem="在 TCP/IP 协议族中，提供面向连接、可靠数据传输服务的协议是（ ）。",
         options=["UDP", "IP", "TCP", "ARP"], answer="C"),
]

# 每套题：(题库列表, 创建者用户名, 课程键；None 表示共享题库)
QUESTION_GROUPS = [
    (JAVA_Q, "teacher", "java"),
    (DS_Q, "teacher_li", "ds"),
    (DB_Q, "teacher_zhao", "db"),
    (SHARED_Q, "admin", None),
]

PAPER_DEFS = [
    dict(key="P1", title="Java 程序设计期中测验", course="java", owner="teacher",
         items=[("J1", 10), ("J2", 10), ("J3", 10), ("J4", 10), ("J5", 10), ("J7", 10),
                ("J11", 5), ("J12", 5), ("J15", 15), ("J16", 15)]),
    dict(key="P2", title="Java 程序设计期末模拟卷", course="java", owner="teacher",
         items=[("J1", 10), ("J6", 10), ("J8", 10), ("J9", 10), ("J10", 10), ("J13", 5),
                ("J14", 5), ("J17", 20), ("J18", 20)]),
    dict(key="P3", title="Java 程序设计补考卷", course="java", owner="teacher",
         items=[("J6", 20), ("J8", 15), ("J9", 15), ("J13", 10), ("J14", 10), ("J17", 15), ("J18", 15)]),
    dict(key="P4", title="数据结构单元测验", course="ds", owner="teacher_li",
         items=[("D1", 8), ("D2", 8), ("D3", 8), ("D4", 8), ("D6", 8), ("D8", 10), ("D9", 10),
                ("D11", 5), ("D12", 5), ("D15", 15), ("D16", 15)]),
    dict(key="P5", title="数据结构期末模拟卷", course="ds", owner="teacher_li",
         items=[("D1", 10), ("D2", 10), ("D5", 10), ("D7", 10), ("D10", 10), ("D13", 5),
                ("D14", 5), ("D15", 20), ("D16", 20)]),
    dict(key="P6", title="数据库原理期中测验", course="db", owner="teacher_zhao",
         items=[("K1", 10), ("K2", 10), ("K3", 10), ("K4", 10), ("K5", 10), ("K7", 10),
                ("K11", 5), ("K12", 5), ("K15", 15), ("K16", 15)]),
    dict(key="P7", title="数据库原理期末模拟卷", course="db", owner="teacher_zhao",
         items=[("K1", 10), ("K3", 10), ("K6", 10), ("K8", 10), ("K9", 10), ("K10", 10),
                ("K13", 5), ("K14", 5), ("K15", 15), ("K16", 15)]),
]

# 历史考试：已结束、已批阅并发布成绩（用于统计、学习推荐、补考前置）
HISTORY_EXAMS = [
    dict(key="E1", title="Java 程序设计期中测验", paper="P1", owner="teacher",
         course="java", cls="java1", duration=120, backdate_days=8,
         submissions={
             "student": dict(wrong=["J3", "J4", "J7"], subj={"J15": 6, "J16": 8}),
             "20260101": dict(wrong=["J5"], subj={"J15": 12, "J16": 13}),
             "20260102": dict(wrong=["J4", "J7", "J11"], subj={"J15": 9, "J16": 10}),
         }),
    dict(key="E2", title="数据结构单元测验", paper="P4", owner="teacher_li",
         course="ds", cls="ds1", duration=90, backdate_days=5,
         submissions={
             "20260301": dict(wrong=["D4", "D9"], subj={"D15": 12, "D16": 13}),
             "20260302": dict(wrong=["D3", "D11"], subj={"D15": 12, "D16": 12}),
             "20260303": dict(wrong=["D1", "D2", "D6", "D8"], subj={"D15": 10, "D16": 11}),
             "20260304": dict(wrong=["D4"], subj={"D15": 13, "D16": 14}),
             "20260305": dict(wrong=["D6", "D9", "D12"], subj={"D15": 11, "D16": 9}),
         }),
    dict(key="E3", title="数据库原理期中测验", paper="P6", owner="teacher_zhao",
         course="db", cls="db1", duration=90, backdate_days=3,
         submissions={
             "20260401": dict(wrong=["K5", "K7"], subj={"K15": 11, "K16": 12}),
             "20260402": dict(wrong=["K3", "K12"], subj={"K15": 13, "K16": 14}),
             "20260403": dict(wrong=[], subj={"K15": 14, "K16": 14}),
             "20260404": dict(wrong=["K2", "K4", "K11"], subj={"K15": 10, "K16": 8}),
             "20260405": dict(wrong=["K7"], subj={"K15": 11, "K16": 10}),
         }),
]

DEFAULT_MYSQL_CANDIDATES = [
    r"C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe",
    r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe",
]


# ---------------------------------------------------------------------------
# 工具函数
# ---------------------------------------------------------------------------

class Api:
    def __init__(self, base: str):
        self.base = base.rstrip("/")
        self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def call(self, method: str, path: str, body=None, token: str | None = None):
        if not path.startswith("/api"):
            path = "/api" + path
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers = {"Content-Type": "application/json; charset=utf-8"}
        if token:
            headers["Authorization"] = "Bearer " + token
        req = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with self.opener.open(req, timeout=60) as resp:
                code = resp.status
                raw = resp.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            code = e.code
            raw = e.read().decode("utf-8", "replace")
        try:
            parsed = json.loads(raw) if raw else None
        except ValueError:
            parsed = raw
        if not (200 <= code < 300):
            raise RuntimeError(f"{method} {path} 失败（HTTP {code}）：{parsed}")
        return parsed

    def get(self, path, token=None):
        return self.call("GET", path, None, token)

    def post(self, path, body=None, token=None):
        return self.call("POST", path, body, token)

    def put(self, path, body=None, token=None):
        return self.call("PUT", path, body, token)


def wait_ready(api: Api, timeout: int = 20):
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            if api.get("/api/health").get("status") == "ok":
                return
        except Exception:
            time.sleep(0.5)
    raise SystemExit("后端未就绪，请先启动服务并确认 --base 地址正确")


def login(api: Api, username: str, password: str) -> str:
    return api.call("POST", "/api/login", {"username": username, "password": password})["token"]


def find_exam(api: Api, admin_token: str, title: str):
    for e in api.get("/api/exams", admin_token):
        if e.get("title") == title:
            return e
    return None


def wrong_answer(q: dict) -> str:
    """生成一个与正确答案不同的合法作答。"""
    tpe, ans = q["type"], q["answer"]
    if tpe == "TRUE_FALSE":
        return "B" if ans == "A" else "A"
    if tpe == "MULTIPLE":
        if len(ans) > 1:
            return ans[:-1]
        tpe = "SINGLE"
    opts = q.get("options") or ["A", "B", "C", "D"]
    for letter in "ABCDEFGH":
        if letter != ans and ord(letter) - 65 < len(opts):
            return letter
    return "B" if ans != "B" else "A"


def make_answers(items, qdefs, wrong_keys, subj_scores) -> dict:
    answers = {}
    for qkey, pts in items:
        q = qdefs[qkey]
        qid = str(q["_id"])
        if q["type"] == "SUBJECTIVE":
            text = q["answer"]
            score = (subj_scores or {}).get(qkey)
            if score is not None and score / pts < 0.6:
                cut = max(30, int(len(text) * 0.55))
                text = text[:cut].rstrip("，。；、") + "……"
            answers[qid] = text
        elif qkey in wrong_keys:
            answers[qid] = wrong_answer(q)
        else:
            answers[qid] = q["answer"]
    return answers


def review_reason(score: int, pts: int) -> str:
    ratio = score / pts
    if ratio >= 0.85:
        return "概念准确、要点完整，表述清晰。"
    if ratio >= 0.6:
        return "要点基本完整，个别表述不够准确，建议加强理解。"
    return "要点缺失较多，核心概念掌握不牢，建议结合教材复习。"


def mysql_exec(ctx, sql: str):
    cmd = [ctx["mysql"], "-u", ctx["db_user"], "-h", ctx["db_host"], "--default-character-set=utf8mb4",
           ctx["db_name"], "-e", sql]
    env = dict(os.environ)
    env["MYSQL_PWD"] = ctx["db_password"]
    proc = subprocess.run(cmd, env=env, capture_output=True, text=True)
    if proc.returncode != 0:
        raise RuntimeError("MySQL 更新失败：" + (proc.stderr or proc.stdout).strip())


def find_mysql(arg: str | None) -> str:
    normalized = [p for p in (arg, os.environ.get("MYSQL_BIN")) if p]
    for cand in normalized + DEFAULT_MYSQL_CANDIDATES:
        if Path(cand).exists():
            return cand
    which = shutil.which("mysql")
    if which:
        return which
    raise SystemExit("未找到 mysql 客户端，请用 --mysql 指定 mysql.exe 路径")


def student_token(api: Api, ctx, uname: str) -> str:
    tokens = ctx["tokens"]
    if uname not in tokens:
        pw = ctx["args"].zhang_password if uname == "student" else ctx["args"].new_student_password
        tokens[uname] = login(api, uname, pw)
    return tokens[uname]


def ensure_exam(api: Api, ctx, owner: str, payload: dict):
    existing = find_exam(api, ctx["tokens"]["admin"], payload["title"])
    if existing:
        print(f"[跳过] 考试已存在：{payload['title']}（id={existing['id']}）")
        return existing["id"], False
    res = api.post("/api/exams", payload, ctx["tokens"][owner])
    print(f"[创建] 考试：{payload['title']}（id={res['id']}）")
    return res["id"], True


# ---------------------------------------------------------------------------
# 主流程
# ---------------------------------------------------------------------------

def main():
    p = argparse.ArgumentParser(description="初始化知衡系统演示数据")
    p.add_argument("--base", default="http://127.0.0.1:8080", help="后端地址")
    p.add_argument("--admin-user", default="admin")
    p.add_argument("--admin-password", default=os.environ.get("ADMIN_PASSWORD", "12345678"))
    p.add_argument("--wang-password", default="12345678", help="现有教师 teacher（王老师）的密码")
    p.add_argument("--zhang-password", default="12345678", help="现有学生 student（张同学）的密码")
    p.add_argument("--new-teacher-password", default="Teacher123!", help="新建教师（李老师、赵老师）的初始密码")
    p.add_argument("--new-student-password", default="Student123!", help="批量导入学生的统一初始密码")
    p.add_argument("--mysql", default=None, help="mysql.exe 路径（用于把历史考试时间改到过去）")
    p.add_argument("--mysql-host", default="127.0.0.1")
    p.add_argument("--db-name", default="exam")
    p.add_argument("--db-user", default="exam_app")
    p.add_argument("--db-password", default=os.environ.get("DB_PASSWORD", ""))
    args = p.parse_args()

    if not args.db_password:
        raise SystemExit("请通过 --db-password 或环境变量 DB_PASSWORD 提供数据库密码（用于回填历史考试时间）")

    api = Api(args.base)
    wait_ready(api)
    try:
        admin_tok = login(api, args.admin_user, args.admin_password)
    except RuntimeError as e:
        raise SystemExit(f"管理员登录失败：{e}")
    print(f"已连接后端 {args.base}，管理员登录成功")

    # ---- 1. 账号 ----
    users = {u["username"]: u for u in api.get("/api/users", admin_tok)}
    created = 0
    for uname, disp in TEACHER_DEFS:
        if uname not in users:
            api.post("/api/users", {"username": uname, "displayName": disp, "role": "TEACHER",
                                    "password": args.new_teacher_password}, admin_tok)
            created += 1
    if created:
        print(f"[创建] 教师账号 {created} 个")
        users = {u["username"]: u for u in api.get("/api/users", admin_tok)}

    tokens = {"admin": admin_tok}
    for uname, label, pw in (("teacher", "王老师", args.wang_password),
                             ("teacher_li", "李老师", args.new_teacher_password),
                             ("teacher_zhao", "赵老师", args.new_teacher_password)):
        try:
            tokens[uname] = login(api, uname, pw)
        except RuntimeError as e:
            raise SystemExit(f"教师 {label}（{uname}）登录失败，请检查密码参数：{e}")

    # ---- 2. 课程 ----
    existing = {c["name"]: c for c in api.get("/api/courses", admin_tok)}
    created = 0
    for key, name, desc in COURSE_DEFS:
        if name not in existing:
            api.post("/api/courses", {"name": name, "description": desc}, admin_tok)
            created += 1
    if created:
        print(f"[创建] 课程 {created} 门")
        existing = {c["name"]: c for c in api.get("/api/courses", admin_tok)}
    course_ids = {key: existing[name]["id"] for key, name, _ in COURSE_DEFS}

    # ---- 3. 教学班 ----
    class_by_name = {}
    for c in existing.values():
        for cl in c.get("classes") or []:
            class_by_name[cl["name"]] = cl
    created = 0
    for key, ckey, name, owner in CLASS_DEFS:
        if name not in class_by_name:
            api.post("/api/classes", {"courseId": course_ids[ckey], "name": name,
                                      "teacherId": users[owner]["id"]}, admin_tok)
            created += 1
    if created:
        print(f"[创建] 教学班 {created} 个")
        class_by_name = {}
        for c in api.get("/api/courses", admin_tok):
            for cl in c.get("classes") or []:
                class_by_name[cl["name"]] = cl
    class_ids = {key: class_by_name[name]["id"] for key, _, name, _ in CLASS_DEFS}

    # ---- 4. 批量导入学生 ----
    rows = [{"username": u, "displayName": d, "className": c} for u, d, c in STUDENT_DEFS if u not in users]
    if rows:
        res = api.post("/api/users/import", {"users": rows, "password": args.new_student_password}, admin_tok)
        print(f"[导入] 学生 {res['count']} 人，加入班级 {res['enrolled']} 人次")
        users = {u["username"]: u for u in api.get("/api/users", admin_tok)}
    else:
        print("[跳过] 学生账号已存在")

    # ---- 5. 知识点与关联 ----
    graph = api.get("/knowledge", admin_tok)
    node_id = {n["name"]: n["id"] for n in graph["nodes"]}
    edge_set = {(e["from_id"], e["to_id"]) for e in graph["edges"]}
    owner_of = {}
    created = 0
    for key, name, desc, owner in KNOWLEDGE_DEFS:
        owner_of[key] = owner
        if name in node_id:
            continue
        res = api.post("/knowledge", {"name": name, "description": desc}, tokens[owner])
        node_id[name] = res["id"]
        created += 1
    key_to_nid = {k: node_id[name] for k, name, _, _ in KNOWLEDGE_DEFS}
    created_edges = 0
    for a, b in EDGE_DEFS:
        # EDGE_DEFS 按“基础 → 后续”书写；系统里边的语义是“知识点 → 它的基础”，因此入库时反转
        pair = (key_to_nid[b], key_to_nid[a])
        if pair in edge_set:
            continue
        api.post("/knowledge/edges", {"fromId": pair[0], "toId": pair[1]}, tokens[owner_of[a]])
        edge_set.add(pair)
        created_edges += 1
    print(f"[知识点] 新建 {created} 个知识点、{created_edges} 条关联，共 {len(node_id)} 个知识点")

    # ---- 6. 题库 ----
    existing_q = {q["stem"]: q["id"] for q in api.get("/questions", admin_tok)}
    qdefs = {}
    created_q = 0
    for qlist, owner, ckey in QUESTION_GROUPS:
        for q in qlist:
            d = {"type": q["type"], "answer": q["answer"], "options": q.get("options") or []}
            if q["stem"] in existing_q:
                d["_id"] = existing_q[q["stem"]]
            else:
                payload = {"knowledgeId": key_to_nid[q["kid"]], "type": q["type"], "difficulty": q["diff"],
                           "stem": q["stem"], "options": d["options"], "answer": q["answer"],
                           "rubric": q.get("rubric", ""),
                           "courseId": 0 if ckey is None else course_ids[ckey]}
                res = api.post("/questions", payload, tokens[owner])
                d["_id"] = res["id"]
                existing_q[q["stem"]] = res["id"]
                created_q += 1
            qdefs[q["key"]] = d
    print(f"[题库] 新建 {created_q} 道题（Java {len(JAVA_Q)} / 数据结构 {len(DS_Q)} / 数据库 {len(DB_Q)} / 共享 {len(SHARED_Q)}）")

    # ---- 7. 试卷 ----
    existing_p = {p_["title"]: p_["id"] for p_ in api.get("/papers", admin_tok)}
    paper_ids, paper_items = {}, {}
    created_p = 0
    for pdef in PAPER_DEFS:
        paper_items[pdef["key"]] = pdef["items"]
        if pdef["title"] in existing_p:
            paper_ids[pdef["key"]] = existing_p[pdef["title"]]
            continue
        payload = {"title": pdef["title"], "courseId": course_ids[pdef["course"]],
                   "questions": [{"id": qdefs[k]["_id"], "points": pts} for k, pts in pdef["items"]]}
        res = api.post("/papers", payload, tokens[pdef["owner"]])
        if res.get("total") != 100:
            print(f"[提醒] 试卷《{pdef['title']}》总分 {res.get('total')}，期望 100")
        paper_ids[pdef["key"]] = res["id"]
        created_p += 1
    print(f"[试卷] 新建 {created_p} 套试卷")

    ctx = {"tokens": tokens, "args": args, "qdefs": qdefs, "paper_items": paper_items,
           "mysql": find_mysql(args.mysql), "db_host": args.mysql_host, "db_name": args.db_name,
           "db_user": args.db_user, "db_password": args.db_password}

    # ---- 8. 历史考试：作答 → 人工复核主观题 → 回填时间 → 发布成绩 ----
    exam_ids = {}
    for spec in HISTORY_EXAMS:
        existing_e = find_exam(api, admin_tok, spec["title"])
        if existing_e:
            exam_ids[spec["key"]] = existing_e["id"]
            print(f"[跳过] 历史考试已存在：{spec['title']}（id={existing_e['id']}）")
            continue
        now = int(time.time() * 1000)
        owner_tok = tokens[spec["owner"]]
        payload = {"title": spec["title"], "paperId": paper_ids[spec["paper"]],
                   "courseId": course_ids[spec["course"]], "classId": class_ids[spec["cls"]],
                   "startMs": now - 5 * 60 * 1000, "endMs": now + 2 * HOUR, "durationMin": spec["duration"]}
        eid = api.post("/api/exams", payload, owner_tok)["id"]
        items = paper_items[spec["paper"]]
        point_of = dict(items)
        for uname, sub in spec["submissions"].items():
            st = student_token(api, ctx, uname)
            aid = api.post(f"/api/exams/{eid}/start", None, st)["id"]
            answers = make_answers(items, qdefs, set(sub.get("wrong", [])), sub.get("subj", {}))
            api.post(f"/api/attempts/{aid}/submit", {"answers": answers}, st)
            for qkey, score in sub.get("subj", {}).items():
                qid = qdefs[qkey]["_id"]
                api.put(f"/api/review/{aid}/{qid}",
                        {"score": score, "reason": review_reason(score, point_of[qkey])}, owner_tok)
        start_ms = now - int(spec["backdate_days"] * DAY)
        end_ms = start_ms + 2 * HOUR
        mysql_exec(ctx, f"UPDATE exam SET start_ms={start_ms}, end_ms={end_ms} WHERE id={eid}")
        # 答卷的作答时间也落到考试窗口内，避免“考试在 8 天前、交卷在今天”的割裂
        for idx, a in enumerate(api.get(f"/api/exams/{eid}/attempts", owner_tok)):
            a_start = start_ms + (5 + idx * 3) * 60000
            a_deadline = min(end_ms, a_start + spec["duration"] * 60000)
            a_submit = min(a_deadline, a_start + (28 + idx * 9) * 60000)
            mysql_exec(ctx, f"UPDATE attempt SET started_ms={a_start}, deadline_ms={a_deadline}, submitted_ms={a_submit} WHERE id={a['id']}")
        api.post(f"/api/exams/{eid}/release", None, owner_tok)
        exam_ids[spec["key"]] = eid
        print(f"[完成] 历史考试《{spec['title']}》：{len(spec['submissions'])} 份答卷已完成批阅并发布成绩")

    # ---- 9. 进行中的考试（部分学生已交卷，张同学可继续作答） ----
    now = int(time.time() * 1000)
    eid4, created = ensure_exam(api, ctx, "teacher", {
        "title": "Java 程序设计期末模拟测验", "paperId": paper_ids["P2"],
        "courseId": course_ids["java"], "classId": class_ids["java1"],
        "startMs": now - 25 * 60 * 1000, "endMs": now + 2 * HOUR, "durationMin": 90})
    if created:
        for uname, sub in (("20260101", {"wrong": ["J9"]}), ("20260102", {"wrong": ["J6", "J10"]})):
            st = student_token(api, ctx, uname)
            aid = api.post(f"/api/exams/{eid4}/start", None, st)["id"]
            answers = make_answers(paper_items["P2"], qdefs, set(sub["wrong"]), {})
            api.post(f"/api/attempts/{aid}/submit", {"answers": answers}, st)
        print("[完成] 进行中考试已有 2 份待复核答卷（陈晨、李想）")

    # ---- 10. 补考（仅邀请张同学） ----
    ensure_exam(api, ctx, "teacher", {
        "title": "Java 程序设计期中补考", "paperId": paper_ids["P3"],
        "parentId": exam_ids["E1"], "studentIds": [users["student"]["id"]],
        "startMs": now - HOUR, "endMs": now + 2 * DAY, "durationMin": 60})

    # ---- 11. 未来考试 ----
    ensure_exam(api, ctx, "teacher", {
        "title": "Java 2026 春季 2 班期末模拟测验", "paperId": paper_ids["P2"],
        "courseId": course_ids["java"], "classId": class_ids["java2"],
        "startMs": now + DAY, "endMs": now + DAY + 2 * HOUR, "durationMin": 90})
    ensure_exam(api, ctx, "teacher_li", {
        "title": "数据结构期末考试", "paperId": paper_ids["P5"],
        "courseId": course_ids["ds"], "classId": class_ids["ds1"],
        "startMs": now + 2 * DAY, "endMs": now + 2 * DAY + 2 * HOUR, "durationMin": 120})
    ensure_exam(api, ctx, "teacher_zhao", {
        "title": "数据库原理期末考试", "paperId": paper_ids["P7"],
        "courseId": course_ids["db"], "classId": class_ids["db1"],
        "startMs": now + 3 * DAY, "endMs": now + 3 * DAY + 2 * HOUR, "durationMin": 120})

    # ---- 12. 汇总核验 ----
    print("\n===== 数据汇总 =====")
    ov = api.get("/api/admin/overview", admin_tok)
    cnt = ov["counts"]
    print(f"用户 {cnt['users']}（管理员 {cnt['admins']} / 教师 {cnt['teachers']} / 学生 {cnt['students']}），"
          f"课程 {cnt['courses']}，教学班 {cnt['classes']}，题目 {cnt['questions']}（共享 {cnt['sharedQuestions']}），"
          f"考试 {cnt['exams']}（进行中 {cnt['runningExams']}），答卷 {cnt['attempts']}（已批阅 {cnt['graded']}）")
    for uname, label in (("teacher", "王老师"), ("teacher_li", "李老师"), ("teacher_zhao", "赵老师")):
        stats = api.get("/api/statistics", tokens[uname])
        c = stats.get("counts", {})
        print(f"教师统计 {label}：学生 {c.get('students')}，题目 {c.get('questions')}，考试 {c.get('exams')}，"
              f"已批阅 {c.get('graded')}，及格率 {c.get('passRate')}")
    zhang = api.get("/api/learning", student_token(api, ctx, "student"))
    rec_names = [r["name"] for r in zhang.get("recommendations", [])]
    print(f"张同学学习数据：已出成绩 {len(zhang.get('results', []))} 场，错题 {len(zhang.get('wrong', []))} 道，"
          f"薄弱推荐 {rec_names}")

    print("\n===== 登录账号 =====")
    print(f"  管理员   {args.admin_user} / {args.admin_password}")
    print(f"  王老师   teacher / {args.wang_password}（Java 程序设计，大王班 + Java 2 班）")
    print(f"  李老师   teacher_li / {args.new_teacher_password}（数据结构）")
    print(f"  赵老师   teacher_zhao / {args.new_teacher_password}（数据库原理）")
    print(f"  张同学   student / {args.zhang_password}（大王班）")
    print(f"  其余学生 20260101~20260405 / {args.new_student_password}")
    print("提示：以上为本地演示账号，公网部署前请修改所有密码。")


if __name__ == "__main__":
    main()
