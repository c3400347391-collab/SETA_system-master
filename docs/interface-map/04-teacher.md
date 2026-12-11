## 教师端

> 范围：`src/main/java/com/seta/teacher/` 下 TeacherController、TeacherHomeworkController、
> HomeworkResultController、HomeworkDeadlineReminder、HwXmlUtil、TeacherAuth，以及
> `src/main/resources/static/teacher/` 的 teacher-center / course / class / homework / check / check2 六个页面。
> URL 统一使用无扩展名路径，实际由 Spring Controller 处理。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/teacher/info` | POST | 当前登录者身份、姓名与本人课程列表 | `static/teacher/teacher-center.html` 的 `$(document).ready` → `postJSON("info")`；`static/js/rubric-teacher.js` 初始化课程下拉 | `TeacherController#info`（`TeacherAuth.requireTeacherOrTA`，教师/助教分查） | teacher、ta_info、course、class、ta_assist | JSON `body{type:"teacher"\|"TA", name, courses[{coid,coname,college,cotype,plan}]}` → 问候区姓名/身份 + “我的课程”卡片 |
| `/teacher/course` | POST | 课程信息 + 班级列表 + 资料根目录 | `static/teacher/course.html?coid=` 的 `postJSON("course")`；`rubric-teacher.js` 切换课程时 | `TeacherController#course` | course、class、material | JSON `body{course_info,classes[{clid,cltime,place,student_num}],root_mid}`；缺 ROOT 时 `INSERT material(... 'ROOT','根目录' ...)` |
| `/teacher/class` | POST | 班级信息（课程名、时间、地点、人数） | `static/teacher/class.html?clid=` 的 `get_class_info`；`static/teacher/homework.html` 的 `get_class_info` | `TeacherController#classInfo` | class、course | JSON `body{coid,cltime,place,student_num,coname}` → 面包屑课程链接、作业卡应交人数 |
| `/teacher/check` | POST | 作业所属课程/班级（批改页面包屑） | `static/teacher/check.html` 与 `check2.html` 的 `get_bkg_info`（地址栏 hid） | `TeacherController#check` | homework、class、course | JSON `body{coid,clid,coname}` → 面包屑 `course.html?coid=`、`class.html?clid=` |
| `/teacher/homework/publish` | POST | 布置作业并生成题目 XML | `static/teacher/homework.html?clid=&type=publish` 的“提交作业”`submit_problem` | `TeacherHomeworkController#publish` → `HwXmlUtil#saveHomeworkXml` | homework（INSERT，hid 自增）；文件 upload/hw_t/{url}.XML | JSON `{"code":0,"msg":"ok","body":""}` → `alert("成功发布！")` 后跳 `class.html?clid=` |
| `/teacher/homework/modify` | POST | 修改作业并重写题目 XML | `static/teacher/homework.html?clid=&type=edit&hid=` 的“更新作业”`submit_problem` | `TeacherHomeworkController#modify` → `HwXmlUtil#saveHomeworkXml` | homework（UPDATE type/name/end_t/hard_ddl/begin_t/score_face/score_weight/url）；文件 upload/hw_t/{新url}.XML | JSON ok → `alert("成功修改！")` 后跳 `class.html?clid=` |
| `/teacher/homework/delete` | POST | 删除作业 | `static/teacher/class.html` 作业卡片“删除作业”`delete_homework`（confirm 后） | `TeacherHomeworkController#delete` | homework（DELETE；不级联 hw_result、upload/hw_t XML、upload/hw_stu 文件） | JSON ok → 前端重新调 `list` 刷新作业列表 |
| `/teacher/homework/list` | POST | 班级作业列表，并按当前时间给出 timetype | `static/teacher/class.html` 的 `get_show_homework`；`static/js/rubric-teacher.js` 选择作业下拉 | `TeacherHomeworkController#list` | homework | JSON `body.info[{hid,type,name,end_t,hard_ddl,begin_t,score_face,score_weight,finish_number,timetype}]`，timetype：0 未开始/1 进行中/2 补交期/3 已截止 → 作业卡片状态色 |
| `/teacher/homework/detail` | POST | 作业详情 + 解析题目 XML | `static/teacher/homework.html?type=edit` 的 `get_show_homework`；`check.html`/`check2.html` 的 `get_homework_info` | `TeacherHomeworkController#detail` → `HwXmlUtil#load`/`children`/`childText` | homework；文件 upload/hw_t/{url}.XML | JSON `body{type,name,end_t,hard_ddl,begin_t,score_face,score_weight,finish_number,homework[{qid,score,type,name,describe,choiceA-D,answer}]}` → 编辑页题目列表、批改页按钮显隐 |
| `/teacher/homework/result/list` | POST | 某作业的学生提交记录 | `static/teacher/check.html` 与 `check2.html` 的 `get_show_results` | `HomeworkResultController#list` | hw_result、student_info；type=G 时 attend、study_group | JSON `body.info[{rid,sid,checked,type,uploadtime,score,comment,name[,gname,gid]}]` → 提交记录表 |
| `/teacher/homework/result/checkAnswer` | POST | 提交评分（离线总分 / 在线逐题） | `static/teacher/check.html` 与 `check2.html` 批改弹窗“提交”`review_btn` | `HomeworkResultController#checkAnswer` | hw_result（UPDATE ifcorrected/score/comment）；在线作业回写 upload/hw_stu/{rurl} 每题 `<score>` | JSON ok → 前端重载 `result/list` |
| `/teacher/homework/result/viewAnswer` | POST | 批改弹窗数据（题目 + 学生答案 + 已给分） | `static/teacher/check.html` 与 `check2.html` 表格“批改”`review` | `HomeworkResultController#viewAnswer` → `HwXmlUtil#load` 等 | hw_result、homework；文件 upload/hw_t/{hurl}.XML、upload/hw_stu/{rurl} | JSON `body{score,ifchecked,comment,homework[...]}`；在线作业每题附 `content`/`re_score` |
| `/teacher/homework/result/download` | GET | 学生文件打包 zip 下载 | `static/teacher/check.html` 与 `check2.html` 的“下载所有作业”（type=A）/“下载未批改作业”（type=U）/单份“下载”（type=S&rids[]）→ `window.open` | `HomeworkResultController#download` | hw_result；文件 upload/hw_stu | 附件 `download.zip`（文件缺失跳过、无匹配返回空 zip）；在线作业返回码 302“在线作业不提供下载” |
| `/teacher/homework/result/downloadCSV` | GET | 下载成绩导入模板 | `static/teacher/check.html` 与 `check2.html` 的“下载学生成绩模板”`download_template` → `window.open` | `HomeworkResultController#downloadCSV` | attend、homework、student_info | 附件 `template.csv`，GB2312 编码，表头“学号,姓名,成绩,评语” |
| `/teacher/homework/result/exportCSV` | POST | 上传 CSV 批量导入成绩 | `static/teacher/check.html` 与 `check2.html`“批量导入成绩”弹窗 `upload_csv`（FormData：hid + file[]） | `HomeworkResultController#exportCSV` | hw_result（UPDATE score/comment/ifcorrected，type<>'O'）；临时文件 upload/csv/{32 位随机名} | JSON ok → 前端重载 `result/list`；上传失败码 307，成功后删除临时文件 |

### 非 HTTP端点（定时任务，无前端入口）

| 任务 | 触发 | 功能 | 读取 | 写入 | 学生侧感知 |
| --- | --- | --- | --- | --- | --- |
| `HomeworkDeadlineReminder#scanAndRemind` | Spring Boot `ApplicationReadyEvent` 启动后一次；cron `0 0 * * * ?` 每小时整点 | 扫描 ahead-hours（默认 24）小时内截止且未提交的作业，逐学生发站内信；小组作业组内任一人提交视为全组已交；同一学生同一作业只发一次 | homework、hw_result、attend、homework_remind_log | message（fromtype=1 教师身份、totype=0 学生、ifread=0）、homework_remind_log（hid+sid+kind='deadline'） | `seta-ui.js` 拉取 `/student/reminder/list` 的 `unread` 计数与提醒条；学生私信页可见 |

### 说明

- 本片段覆盖 15 个端点：GET 2 个（download、downloadCSV），POST 13 个。
- 同包 `HomeworkRemindController` 的 `/teacher/homework/result/unsubmitted`、`/teacher/homework/result/remind`、`/student/reminder/list` 不在本片段改动的文件范围内，链路见该类类头注释。
- `course.html` 内的通知与教学资源接口（`/course/notice/*`、`/course/material/*`、`/course/ta/getPermissionByTA`）由课程模块处理；`class.html` 的助教管理接口（`/course/ta/*`）由课程模块处理，本片段仅标注调用位置。