## 学生端（课程 / 小组 / 小组文件 / 作业 / 截止提醒）

覆盖 `com.seta.student` 的 `StudentController`、`GroupController`、`GroupFileController`、
`HomeworkController`，以及 `com.seta.teacher.HomeworkRemindController`（其中学生端提醒端点），
共 22 个 `@GetMapping` / `@PostMapping`；页面为 `static/student/` 下 7 个 HTML。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/student/Course_list` | GET | 当前学生姓名 + 已选课程列表 | `static/student/Course_list.html` 页面加载的 `$.ajax`（`dataType:'text'`） | `StudentController#courseList` | `student_info`、`class`/`course`/`teacher`/`attend` | 纯文本「姓名&&&课程数组 JSON」→ `createCourseBlock()` 渲染 `.course-card`；未登录 `fail_select_error` |
| `/student/Course_detail` | POST | 按 coid 取课程完整档案 | `static/student/Course_detail.html?coid=` 的 `$.ajax`（JSON 串 `{coid}`，`contentType: application/text`） | `StudentController#courseDetail` | `course` | JSON 对象（16 列）→ 回填 `#coname`/`#cocode`/`#credit` 等；查不到 `fail_error_result` |
| `/student/Class_detail` | GET | 教学班 + 课程合并信息 | `static/student/Course_main.html` 的 `show_info()`（地址栏 `clid`） | `StudentController#classDetail` | `course`、`class` | JSON 对象 → `addInfo()` 写入 `#info_div`；未登录 `fail_no_user` |
| `/student/Course_Notice_list` | GET | 课程公告，重要通知 `type='e'` 置顶 | `Course_main.html`「课程通知」折叠区 `show_notice()`（`coid`+`tid`） | `StudentController#noticeList` | `anouncement` | JSON 数组 → `singleNoticeString()` 渲染通知卡片；无公告 `fail_no_notice` |
| `/student/Course_Material_list` | GET | 资料目录浏览（面包屑 + 当前目录子项） | `Course_main.html`「资源列表」`get_show_material_folder()`；点目录行 `select_material(mid)` / 面包屑时以 `dir=mid` 重发，根目录为 `dir=root` | `StudentController#materialList` | `material`（沿 `father` 回溯） | 「面包屑数组 JSON&&&子项数组 JSON」→ `refresh_mid_path()` + `show_materials()`；无子项 `fail_no_material` |
| `/student/Course_TeacherInfo_detail` | POST | 授课教师公开信息 | `Course_main.html`「查看教师信息」→ 新窗口 `Course_TeacherInfo_detail.html?tid=` 的 `$.ajax`（JSON 串 `{tid}`） | `StudentController#teacherInfoDetail` | `teacher`（`desc_achive` 别名 `desc_achieve`） | JSON 对象 → 15 处 `#name`/`#achieve` 等回填；无教师 `fail_no_teacher`；无登录校验 |
| `/student/Group_list` | GET | 本班全部小组（组长姓名/学号、组员人数） | `Course_main.html` 的 `show_grouplist()`（由 `show_mygroup()` 末尾调用） | `GroupController#groupList` | `study_group`、`student_info`、`student`、`attend` | JSON 数组 → `singleGroupListString()` 小组卡片；无组 `fail_no_group` |
| `/student/Group_showMyGroup` | GET | 我的小组 + 全体组员明细 | `Course_main.html` 的 `show_mygroup()`（页面加载及建组/加入/退出后重调） | `GroupController#showMyGroup` | `attend`、`study_group`、`student_info`、`student` | 「组 JSON&&&组员数组」→ `createMyGroupBlock()`；未入组 `fail_no_group`（页面改显示「创建小组」卡片） |
| `/student/Group_create` | POST | 建组并把本人设为组长 | `Course_main.html`「创建小组」弹窗（`#groupNameInput`）确认 `create_group()` | `GroupController#groupCreate` | `study_group`（insert）、`attend`（update `gid`） | `"success"` → alert「创建小组成功！」后 `show_mygroup()` 刷新；`fail_no_gname/fail_sid_repeat/fail_group_repeat` |
| `/student/Group_join` | POST | 加入指定小组 | `Course_main.html` 可加入小组卡片「加入小组」按钮 `join_group(gid)` | `GroupController#groupJoin` | `study_group`（读）、`attend`（update `gid`） | `"success"` → alert + `show_mygroup()` 刷新；`fail_no_group/fail_group_repeat` |
| `/student/Group_dropout` | POST | 退出小组；组长退出即解散 | `Course_main.html` 本组卡片「退出小组」按钮 `drop_group()` | `GroupController#groupDropout` | `study_group`（读/delete）、`attend`（update `gid=null`） | `"success"` → alert「退出小组成功！」+ 刷新；无组 `fail_no_group` |
| `/student/group/file/list` | GET | 小组共享文件列表 + 可删标记 | `static/student/Group_files.html?gid=` 的 `load()`（页面加载、上传成功后、点「刷新」） | `GroupFileController#list` | `group_file`、`student_info`、`study_group`、`attend` | JSON `{code:0,body:{group,is_leader,files[{file_id,name,size,url,uploadtime,uploader_name,can_delete}]}}` → `render()` 写 `#fileRows`；410/601/605 显示「无法访问」 |
| `/student/group/file/upload` | POST | 上传共享文件（≤200MB） | `Group_files.html` 的 `upload()`（选择文件/拖拽 `#dropZone`，FormData `gid`+`file`） | `GroupFileController#upload` | `group_file`（insert）；文件落盘 `upload/group/{32位随机串}` | JSON `{code:0,body:{file_id,msg}}` → toast「上传成功」+ `load()`；601/602/605 → toast 失败原因 |
| `/student/group/file/download` | GET | 下载共享文件（附件流） | `Group_files.html` 文件名链接与「下载」按钮（`?file_id=`） | `GroupFileController#download` | `group_file`（`name/url/gid`）、`upload/group/{url}` | `ResponseEntity` 附件流（`Content-Disposition: attachment`）；401/400/403/404 返回 `fail_no_user`/`fail_no_file`/`fail_no_permission` 纯文本 |
| `/student/group/file/delete` | POST | 删除共享文件（记录 + 物理文件） | `Group_files.html` `#fileRows` 上 `.btn-del`（confirm 后 fetch，JSON 体 `{file_id}`） | `GroupFileController#delete` | `group_file`（select/delete）、`upload/group/{url}` | JSON `{code:0,msg:"ok"}` → toast「已删除」+ `load()`；410/411/600/601/605/606 |
| `/student/Course_Homework_list` | GET | 本班作业列表 + 本人提交摘要 | `Course_main.html`「课程作业」区块 `show_homework()` | `HomeworkController#homeworkList` | `homework`、`hw_result` | JSON 数组（未交 `result:null`）→ `singleHomeworkString()` 作业卡片；无作业 `fail_no_homework` |
| `/student/Course_Homework_detail` | GET | 作业详情 + 题目（在线作业回显作答） | `Course_Homework_detail.html?clid=&hid=&type=` 页面加载（由 `Course_main.html` 的 `jump_hw()` 打开） | `HomeworkController#homeworkDetail` | `homework`、`hw_result`、`study_group`、`attend`、`upload/hw_t/{url}.XML`、`upload/hw_stu/{答案}` | 「作业 JSON&&&题目 JSON」→ `createQuestionBlock()` 渲染题目并决定按钮禁用；题目文件缺失 `fail_no_file` |
| `/student/Course_Homework_uploadOnline` | POST | 在线作业提交（答案存 XML） | `Course_Homework_detail.html` 的 `#submitButton`（`type_int==1`）→ `uploadAnswer()` 组装 `answer[i][qid]/answer[i][answer]` | `HomeworkController#uploadOnline` | `homework`（`hard_ddl` 校验）、`hw_result`（insert `type='O'` / update `uploadtime`）、`upload/hw_stu/{sid}_{hid}.XML` | `"success"` → alert「提交成功！」；`fail_overtime`/`fail_no_homework`/`fail_no_user` |
| `/student/Course_Homework_uploadOffline` | POST | 离线/小组作业文件提交 | `Course_Homework_detail.html` 的 `#submitButton`（`type_int` 0/2）→ `FormData(#uploadForm)`+`hid`+`type_int` | `HomeworkController#uploadOffline` | `homework`、`study_group`+`attend`（组长校验）、`hw_result`（insert `type='F'/'G'`）、`upload/hw_stu/{sid}_{hid}_{原始文件名}` | `"success"`；`fail_not_groupleader`（非组长）/`fail_cannot_save`/`fail_overtime` |
| `/teacher/homework/result/unsubmitted` | GET | 未交名单（应交 ∖ 已交） | 无直接前端入口：`static/` 下无页面或 JS 调用，仅 `docs/qa/student-teacher-flow.test.js` 以 `?hid=1` 调用 | `HomeworkRemindController#unsubmitted` | `homework`、`attend`、`hw_result`、`student_info`、`study_group` | JSON `{code:0,body:{homework,total,submitted,unsubmitted_count,unsubmitted[{sid,name,gid,gname,is_leader}]}}`；600「作业不存在」 |
| `/teacher/homework/result/remind` | POST | 一键催交（批量站内信） | 无直接前端入口：`static/` 下无页面或 JS 调用（QA 脚本/手工 POST JSON `{hid,sids,content}`） | `HomeworkRemindController#remind` | `homework`、`attend`、`hw_result`、`message`（insert） | JSON `{code:0,body:{sent,msg}}`，无目标学生时 `sent:0` 并提示「没有需要催交的学生」；600「作业不存在」 |
| `/student/reminder/list` | GET | 24h 内截止作业 + 未读站内信（登录提醒） | `static/js/seta-ui.js` 的 `initDeadlineReminder()`，学生端各页均引入 `seta-ui.js`，页头提醒条据此渲染 | `HomeworkRemindController#studentReminders` | `message`、`homework`、`attend`、`hw_result`、`study_group`、`course`、`class` | JSON `{code:0,body:{unread,due_24h,due_soon}}` → `renderDeadlineAlert(due_24h)`；非学生 `code:410`「没有登录的学生」 |

### 备注

- 上述 22 个端点之外，本模块页面还调用了其他模块的接口，均不在本片段范围内：
  `Course_main.html` 的资料下载/预览 `../course/material/student_download?mid=`、
  `../course/material/student_preview?mid=`（`MaterialController#studentDownload/#studentPreview`）；
  `Homework_result.html` 的 `/rubric/student/detail?hid=`（由 `/js/rubric-student.js` 调用，
  `StudentRubricController`）；`Course_detail.html`、`Course_TeacherInfo_detail.html` 的游客留言
  `POST /leaveMessage`（`HomePageController#leaveMessage`，写入 `passby_message`）。
- `Group_files.html` 只从地址栏读取 `?gid=\d+`，`static/` 目录内没有任何页面链接到它（当前无站内入口）。
- `HomeworkRemindController` 位于 `com.seta.teacher` 包，但 `/student/reminder/list` 是学生端点，
  鉴权走 `session.userType == "student"` 分支，与教师端 `requireAccess()` 无关。