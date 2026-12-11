# SETA 教学辅助系统 · 项目与代码导读

本文档面向第一次接触本项目的开发者和答辩评审：从整体架构、目录职责、请求链路、
认证权限、各模块功能到典型业务流程，逐层说明代码“为什么这样写、请求从哪里来、到哪里去”。

> 配套文档：
> - 接口逐条清单：[INTERFACE_MAP.md](INTERFACE_MAP.md)
> - 注释规范：[COMMENTING_GUIDE.md](COMMENTING_GUIDE.md)
> - 演示步骤：[DEMO.md](DEMO.md)
> - 数据库补充脚本：[../src/main/resources/sql/extra-schema.sql](../src/main/resources/sql/extra-schema.sql)

---

## 1. 项目定位

SETA 是一个面向高校课程教学的辅助系统，覆盖：

- 门户：课程介绍、教师介绍、游客留言、登录入口；
- 学生端：我的课程、课程通知、教学资料、在线/离线/小组作业、成绩与量规、课表、私信、论坛、个人中心；
- 教师端：课程与班级、通知发布、资料上传、作业布置/修改/批改、成绩导出、量规评价、课表；
- 助教端：在教师授权范围内协助管理课程、批改作业、回复论坛；
- 管理端：课程/教师/学生/班级/选课维护、论坛与游客留言管理；
- 公共能力：登录注册、找回密码、个人资料、站内信、文件上传下载、24 小时作业提醒、统一「返回主页」。

技术栈：

| 层 | 技术 |
| --- | --- |
| 后端 | Java 17、Spring Boot 3.3.5、Spring MVC、JdbcTemplate |
| 数据库 | MySQL 8，库名 `software_eng` |
| 模板 | Thymeleaf（管理端、论坛、门户详情页） |
| 前端 | 原生 HTML + jQuery + Bootstrap 3，统一主题 `seta-theme.css`、交互脚本 `seta-ui.js` |
| 构建 | Maven |

项目不依赖 JPA/MyBatis，所有 SQL 直接写在 Controller/Service 中，便于对照表结构阅读。

---

## 2. 目录结构与职责

```text
seta-java/
├─ pom.xml                          Maven 依赖与打包配置
├─ README.md                        快速启动
├─ PORTING_GUIDE.md                 Java 开发规范（接口、分层、SQL、权限约定）
├─ docs/
│  ├─ INTERFACE_MAP.md              全部接口的“从哪来 → 到哪去”总表
│  ├─ PROJECT_GUIDE.md              本文档
│  ├─ COMMENTING_GUIDE.md           注释规范
│  ├─ DEMO.md                       演示路线与账号
│  ├─ FIXES.md                      历史修复记录
│  ├─ UI-GUIDE.md                   页面结构与样式规范
│  ├─ RUBRIC_FEATURE.md             量规功能说明
│  ├─ TIMETABLE_FEATURE.md          课表功能说明
│  ├─ qa/                           Node 接口/页面回归脚本
│  └─ screenshots/                  页面截图
├─ src/main/java/com/seta/
│  ├─ SetaApplication.java          启动类（@EnableScheduling）
│  ├─ admin/                        管理端：登录、首页、课程、教师、学生、导入
│  ├─ bbs/                          论坛：登录、页面、发帖/回帖/删除
│  ├─ common/                       公共：登录、注册、找回密码、资料、私信、返回主页
│  ├─ config/                       Web 配置、Jackson 日期格式
│  ├─ course/                       课程公共：通知、资料、助教权限
│  ├─ home/                         游客门户：课程详情、教师详情、留言
│  ├─ rubric/                       量规：模板、评分项、评分、发布、分析
│  ├─ student/                      学生：课程、小组、小组文件、作业提交
│  ├─ teacher/                      教师：课程、作业、批改、截止提醒
│  ├─ timetable/                    课表：周次、导入、同步、导出
│  └─ util/                         公共工具：JSON、MD5、时间、上传目录、JS 提示
└─ src/main/resources/
   ├─ application.yml               端口、数据源、上传目录、提醒小时数
   ├─ sql/extra-schema.sql          补充建表（留言、量规、课表、提醒日志等）
   ├─ sql/demo-data.sql             演示数据时间保鲜
   ├─ templates/                    Thymeleaf 页面（admin、bbs、home）
   └─ static/                       静态页面、CSS、JS、图片
```

### 2.1 Java 包的分层约定

每个模块一般由三类类组成：

1. **Controller**：一个类对应一组页面/接口，负责取参、校验登录、调用 SQL、返回 JSON 或模板名。
2. **Service / 工具**：跨多个端点复用的逻辑，例如 `RubricService`、`AdminExcelImportService`、
   `TimetableImporter`、`TeacherAuth`、`CourseSupport`、`SetaUtil`。
3. **ResponseAdvice / Exception**：把业务异常统一转成 `{"code","msg","body"}` JSON，
   例如 `TeacherResponseAdvice`、`CourseResponseAdvice`、`RubricResponseAdvice`。

### 2.2 前端页面的三类资源

- **静态页面** `static/**/*.html`：学生/教师/公共页面，页面内 JS 直接 `$.ajax` 调用接口；
- **Thymeleaf 模板** `templates/**/*.html`：管理端、论坛、门户详情，服务端渲染 + 少量 JS；
- **共享资源**：
  - `static/css/seta-theme.css`：全站主题、按钮、提醒条、返回主页按钮；
  - `static/js/seta-ui.js`：图标替换、导航高亮、返回主页按钮、24 小时提醒条、toast；
  - `static/js/timetable.js`、`rubric-*.js`：课表/量规专用脚本。

---

## 3. 一次请求的完整链路

以“学生打开我的课程”为例：

```text
浏览器 GET /student/Course_list.html
  → 静态页加载 /js/seta-ui.js
  → 页面 $(document).ready 里的 $.ajax 调 GET /student/Course_list
  → StudentController#courseList(HttpSession)
      → 从 session 取 userID（学生 sid）
      → 查 attend/class/course/teacher
      → 拼成“姓名&&&课程JSON数组”
  → 页面 split("&&&") 后渲染 .course-card
  → seta-ui.js 再并行请求 /student/reminder/list
      → HomeworkRemindController#studentReminders
      → 查 homework/attend/hw_result
      → 返回 due_24h，页面顶部渲染黄色提醒条
```

后端处理一个请求时通常遵循同一顺序：

1. **取参**：`@RequestParam` / `@RequestBody String raw` + `SetaUtil.parseJson`；
2. **鉴权**：读 `HttpSession` 的 `userID/userName/userType`，教师/助教再查归属或权限位；
3. **查/写库**：`JdbcTemplate.queryForList` / `update`，表名与字段直接写在 SQL 中；
4. **组装返回**：
   - JSON 接口：`SetaUtil.json("code", 0, "msg", "ok", "body", data)`；
   - 页面接口：返回 Thymeleaf 模板名 + `Model` 数据；
   - 表单处理：返回 `alert(...) + window.location` 的 HTML 片段；
   - 跳转：`redirect:/...`（302）。

所有接口路径统一使用**无扩展名**形式，例如 `/student/Course_list`、`/admin/admin_login`。
前端 HTML/JS、测试脚本、文档中的路径与后端 `@GetMapping/@PostMapping` 完全一致。

---

## 4. 登录、会话与权限

### 4.1 会话键

| 场景 | 键 | 说明 |
| --- | --- | --- |
| 主站学生 | `userID` / `userName` / `userType=student` | `userID` 是 `student.sid` |
| 主站教师 | `userID` / `userName` / `userType=teacher` | `userID` 是 `teacher.tid` |
| 主站助教 | `userID` / `userName` / `userType=TA` | `userID` 是 `ta_assist.taid` |
| 管理端 | `username` / `userName` / `userID` / `userType=admin` | 与主站共用同一个 HttpSession |
| 论坛 | `id` / `name` / `identity` | 学生/教师/助教身份，主站登录后自动写入 |

### 4.2 登录入口

- 学生/教师/助教：`POST /common/login/login`，按 `group` 查对应表，写主站会话；
- 管理员：`POST /admin/admin_login`，写管理端会话并 302 到 `/admin/admin_main`；
- 论坛：`GET/POST /BBS/login`，主站已登录时自动写论坛会话，否则显示登录入口。

### 4.3 权限校验方式

- 学生接口：`userType=student` + `userID` 即 sid；
- 教师接口：`TeacherAuth.teacherInClass/teacherHasHomework/...` 校验课程/作业归属；
- 助教接口：先 `getTidFromTA` 找到所属教师，再 `needPermission` 校验 11 个权限位，
  最后校验班级/作业归属；
- 管理端：页面型端点用 `AdminPageUtil.logged(session)`，未登录 302 到 `/admin/index`；
- 游客接口：`courseInfo`、`teacherInfo`、`leaveMessage` 不校验登录。

> 安全提示：部分表单处理端点沿用历史行为，未做登录校验；这些已在
> `INTERFACE_MAP.md` 各模块“说明/问题”中标注，后续可单独加固。

---

## 5. 模块功能清单

### 5.1 `common` 公共模块

| 类 | 功能 |
| --- | --- |
| `LoginController` | 三种身份登录，写主站会话，返回 code 200/1/2 |
| `RegisterController` | 注册开关、用户名/手机/邮箱验证、学生自主注册 |
| `PasswordModifyController` | 按用户名查手机/邮箱、发验证码、重置密码 |
| `InfoModifyController` | 学生/教师/助教资料读取与保存（按 userType 隔离） |
| `MessageManagementController` | 私信列表、详情、发送/回复/转发、删除、按姓名/账号搜索 |
| `HomeRedirectController` | `/home` 按身份分流到学生/教师/管理/门户 |
| `LogoutController` | `/logout/logout`、`/css/logout` 清会话并回首页 |
| `VerifyCodeService` | 短信/邮件验证码生成、存 session、校验（日志模拟发送） |

### 5.2 `student` 学生模块

| 类 | 功能 |
| --- | --- |
| `StudentController` | 我的课程、课程主页信息、课程详情、教师详情、通知/资料/作业聚合 |
| `GroupController` | 小组列表、创建、加入、退出、我的小组 |
| `GroupFileController` | 小组文件上传、列表、下载、删除 |
| `HomeworkController` | 作业列表/详情、在线答案 XML 提交、离线文件提交、成绩查询 |
| `HomeworkRemindController`（teacher 包） | 学生 24 小时提醒列表；教师未交名单与一键催交 |

### 5.3 `teacher` 教师模块

| 类 | 功能 |
| --- | --- |
| `TeacherController` | 教师中心、课程/班级信息、课程资料根目录 |
| `TeacherHomeworkController` | 作业发布/修改/删除/列表/详情，生成题目 XML |
| `HomeworkResultController` | 未交/已交名单、批改、成绩明细、CSV 导出、答案下载 |
| `HomeworkDeadlineReminder` | 启动 + 每小时扫描 24 小时内截止作业，发站内信 |
| `TeacherAuth` | 教师/助教登录、课程/作业归属、权限位校验 |
| `HwXmlUtil` | 题目 XML 生成与解析 |

### 5.4 `admin` 管理模块

| 类 | 功能 |
| --- | --- |
| `AdminLoginPage` | 管理员登录/登出/登录页 |
| `AdminMainController` | 管理首页、个人信息、改资料、改密码 |
| `AdminCourseController` | 课程列表/新增/详情/修改/删除、班级新增/删除、选课名单导入 |
| `AdminTeacherController` | 教师列表/详情/新增/删除、任课班级、导入学生 |
| `AdminStudentController` | 学生列表/查询/详情/导入/删除/退选 |
| `AdminExcelImportService` | Excel 批量导入学生、选课名单 |
| `AdminPageUtil` | 管理端登录判断、alert + 跳转 HTML 片段 |

### 5.5 `course` 课程公共模块

| 类 | 功能 |
| --- | --- |
| `NoticeController` | 课程通知列表/详情/发布/修改/删除 |
| `MaterialController` | 课程资料目录、上传、下载、预览、重命名、删除、下载计数 |
| `TaController` | 助教列表、添加/删除、权限查询/修改 |
| `CourseSupport` | 课程归属、助教权限、资料归属等公共校验 |
| `CourseResponseAdvice` / `RespException` | 课程模块统一 JSON 错误出口 |

### 5.6 `bbs` 论坛模块

| 类 | 功能 |
| --- | --- |
| `BbsLoginController` | 主站直通、论坛独立登录、未登录提示 |
| `BbsPageController` | 论坛首页、帖子详情、我的发表、我的回复、管理页 |
| `BbsActionController` | 发帖、回帖、删除、返回个人中心 |

### 5.7 `home` 门户模块

| 类 | 功能 |
| --- | --- |
| `HomePageController` | 游客课程详情、教师详情、游客留言、留言管理/删除 |

### 5.8 `timetable` 课表模块

| 类 | 功能 |
| --- | --- |
| `TimetableController` | 周课表、学校列表/选择、同步令牌、同步、增删课程、学期设置、导入、模板/导出 |
| `TimetableImporter` | 解析上传的课表文件/文本，批量写 `timetable_entry` |
| `JwglxtClient` / `ZfsoftTimetableParser` | 对接教务系统的登录与课表解析 |
| `SchoolRegistry` | 学校标识与教务系统地址映射 |

### 5.9 `rubric` 量规模块

| 类 | 功能 |
| --- | --- |
| `RubricController` | 量规详情、保存、删除、学生列表、评分、发布、分析 |
| `StudentRubricController` | 学生查看自己的量规评分 |
| `RubricService` | 量规/评分项/档位/得分的读写与统计 |
| `RubricResponseAdvice` | 量规模块统一 JSON 错误出口 |

### 5.10 `config` / `util`

| 类 | 功能 |
| --- | --- |
| `SetaApplication` | 启动类，开启定时任务 |
| `WebConfig` | `/index` → `/index.html` 兼容跳转 |
| `JacksonConfig` | 统一日期时间 JSON 格式 |
| `SetaUtil` | JSON 解析/构造、MD5、随机串、当前时间、session 取值、类型转换 |
| `JsPageUtil` | 生成 `alert(...) + history.go(-1)` / `window.location` 的 HTML 片段 |
| `UploadDir` | 上传根目录与 `hw_stu/hw_t/material` 子目录管理 |

---

## 6. 数据库表与关系

核心表：

| 表 | 作用 |
| --- | --- |
| `student` / `teacher` / `ta_assist` / `admin` | 四类登录账号 |
| `student_info` / `teacher_info` / `ta_info` | 三类用户资料，分别用 sid/tid/taid 关联 |
| `course` / `class` / `attend` | 课程、教学班、选课关系 |
| `homework` / `hw_result` | 作业定义、学生提交结果 |
| `material` / `material_statics` | 课程资料目录/文件、下载统计 |
| `anouncement` | 课程通知 |
| `message` | 站内信（fromtype/totype：0 学生、1 教师、2 助教） |
| `study_group` / `group_file` | 学习小组、小组文件 |
| `group_post` / `group_post_floor` | 小组论坛帖子、楼层 |
| `homework_post` / `homework_post_floor` | 作业问答帖子、楼层 |
| `ta_permission` | 助教 11 个权限位（按 clid 一行） |
| `rubric` / `rubric_item` / `hw_score_item` | 量规、评分项、学生得分 |
| `timetable_setting` / `timetable_entry` | 课表学期设置、课程条目 |
| `timetable_sync_token` | 教务系统同步一次性令牌 |
| `homework_remind_log` | 作业截止提醒去重记录 |
| `passby_message` | 游客留言 |

关系要点：

- `student_info.sid` / `teacher_info.tid` / `ta_info.taid` 与登录表主键一一对应；
- `attend(sid, clid, gid)` 把学生、教学班、小组关联起来；
- `homework.clid` 指向教学班；`hw_result(hid, sid)` 表示某学生某作业的提交；
- `material.father` 指向父目录 mid，`type='ROOT'` 是课程资料根目录；
- `message.refer_mid` 用于回复链，`ifread` 表示已读；
- `timetable_entry.owner_type/owner_id` 区分学生/教师课表。

---

## 7. 文件上传与下载

- 上传根目录由 `seta.upload-dir` 配置，默认 `./upload`；
- `UploadDir.resolve("hw_t"/"hw_stu"/"material")` 确保目录存在；
- 作业题目 XML：`upload/hw_t/<32位随机串>.XML`，由 `HwXmlUtil` 生成/解析；
- 学生在线答案：`upload/hw_stu/<...>.XML`；离线作业：`upload/hw_stu/<...>_answer.<ext>`；
- 课程资料：`upload/material/<32位随机串>`，数据库 `material.url` 保存文件名；
- 下载统一设置 `Content-Disposition`，中文文件名用 RFC5987 的 `filename*` + ASCII 兜底。

---

## 8. 前端页面与共享脚本

### 8.1 页面头注释

每个 HTML 顶部都有一段说明，包含：

```text
页面：页面路径与角色
功能：本页做什么
接口：本页调用的接口清单
跳转：按钮/链接会去哪里
后端：对应的 Controller 类/方法
```

### 8.2 全局脚本 `seta-ui.js`

- `initFavicon`：统一站点图标；
- `replaceIcons`：把 glyphicon/fa 替换为内联 SVG；
- `markActiveNav`：按当前文件名高亮导航；
- `initScrollTop`：右下角回到顶部；
- `initHomeButton`：左下角「返回主页」按钮，统一指向 `/home`；
- `initDeadlineReminder`：学生页面拉取 24 小时内截止作业，渲染顶部黄色提醒条；
- `SETA.toast`：统一轻提示；同时兜底原生 `alert()`。

### 8.3 课表/量规脚本

- `timetable.js`：周次切换、课程增删改、导入、同步令牌；
- `rubric-teacher.js`：量规模板/评分项/档位编辑、学生评分、发布；
- `rubric-student.js`：学生查看量规评分明细。

---

## 9. 典型业务流程

### 9.1 登录

```text
登录页 → POST /common/login/login
  → LoginController 按 group 查表比对密码
  → 写 session userID/userName/userType
  → 前端按身份跳 /student/Course_list.html 或 /teacher/teacher-center.html
```

### 9.2 学生提交在线作业

```text
课程主页 → 作业列表 → 作业详情
  → 页面渲染题目 XML（HwXmlUtil 解析）
  → 学生作答 → POST /student/Course_Homework_uploadOnline
  → HomeworkController 校验截止时间/是否已交
  → 写 hw_result + upload/hw_stu/<...>.XML
  → 返回提交结果，页面刷新状态
```

### 9.3 教师布置与批改

```text
教师中心 → 课程 → 作业
  → POST /teacher/homework/publish
  → TeacherHomeworkController 生成 32 位 url + 题目 XML + insert homework
  → 学生在作业列表看到新作业
  → 教师 /teacher/check 查看提交
  → POST /teacher/homework/result/... 打分/评语 → update hw_result
```

### 9.4 24 小时截止提醒

```text
应用启动 + 每小时
  → HomeworkDeadlineReminder 扫描 24 小时内截止且未提交的作业
  → 写 message（发件人“系统通知”）+ homework_remind_log 去重
学生任意页面
  → seta-ui.js 调 /student/reminder/list
  → 返回 due_24h → 顶部黄色提醒条 → 点击进入作业详情
```

### 9.5 论坛发帖/回帖

```text
/BBS/index 发帖弹窗 → POST /BBS/post
  → 学生写 group_post，教师写 homework_post
/BBS/detail 回复弹窗 → POST /BBS/reply
  → 写楼层表 + 原帖热度 +1
删除 → GET /BBS/delete → 帖子软删除（frozon=1）/ 楼层物理删除
```

### 9.6 课表导入

```text
/timetable.html
  → 手动添加：POST /timetable/save
  → 文件导入：POST /timetable/import（TimetableImporter 解析）
  → 教务系统：GET /timetable/sync-token → 同步脚本 → POST /timetable/sync
  → 统一写 timetable_entry，按 owner_type/owner_id 区分学生/教师
```

---

## 10. 如何阅读源码注释

1. **类头**：先看「接口链路总览」，了解这个类负责哪些接口、被哪些页面调用、读写哪些表；
2. **方法上方**：看 `// 链路：...`，四行分别回答“从哪来 / 功能 / 到哪去 / 权限”；
3. **HTML 顶部**：看页面角色、接口清单、跳转目标；
4. **JS 顶部**：看脚本职责、调用的接口、页面入口；
5. **SQL 脚本**：看每张表的写入方/读取方/关键字段；
6. 需要逐接口对照时，打开 `docs/INTERFACE_MAP.md` 按模块查表。

---

## 11. 运行与验证

```bash
cd seta-java
mvn -o -DskipTests package
java -jar target/seta-java-1.0.0.jar --server.port=8081
```

打开 <http://127.0.0.1:8081/>。

回归脚本见 `docs/qa/README.md`，包括：

- `auth-and-pages.test.js`：登录/门户/学生/教师/管理/论坛基础接口；
- `student-teacher-flow.test.js`：资料、私信、小组、作业、批改、资料库、量规、课表；
- `admin-bbs-timetable.test.js`：管理端 CRUD、论坛、课表；
- `verify-fixes.test.js`：修复点专项；
- `home-reminder.test.js`：返回主页 / 24 小时提醒；
- `anon-api.test.js`：未登录接口 5xx 检查；
- `link-check.test.js`：浏览器死链爬取。

---

## 12. 关键代码模式（读代码时先看这几类）

### 12.1 JSON 接口：取参 → 鉴权 → 查库 → 统一返回

```java
@PostMapping(value = "/student/Course_list", produces = "application/json;charset=UTF-8")
public Map<String, Object> courseList(HttpSession session) {
    // 1) 取登录身份：学生 sid；未登录直接返回空/错误码
    int sid = SetaUtil.sessionInt(session.getAttribute("userID"));
    if (sid <= 0) {
        return SetaUtil.json("code", 410, "msg", "没有登录的学生");
    }
    // 2) 查库：JdbcTemplate 直接写 SQL，列名即 JSON 键
    List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT ... FROM attend a JOIN class c ... WHERE a.sid = ?", sid);
    // 3) 返回：code/msg/body 三段式，前端按 code 判断
    return SetaUtil.json("code", 0, "msg", "ok", "body", rows);
}
```

要点：

- 路径不带扩展名；
- 参数少用 `@RequestParam`，JSON 体用 `@RequestBody String raw` + `SetaUtil.parseJson`；
- `JdbcTemplate.queryForList` 返回 `List<Map<String,Object>>`，键名就是 SQL 列名；
- 返回统一 `code`：0 成功、410 未登录、其他业务码见各 Controller 注释。

### 12.2 表单处理：alert + 跳转

管理端和部分公共表单不使用 JSON，而是返回一段 HTML：

```java
return AdminPageUtil.html(AdminPageUtil.alert("添加课程成功", "admin_course"));
```

浏览器收到后执行 `alert(...)`，再 `window.location` 跳到目标页。
`JsPageUtil` 提供同类能力：`alertGoBack`（提示后返回上一页）、`alertTo`（提示后跳指定页）、
`redirectTo`（直接跳转）。

### 12.3 页面渲染：Controller 返回模板名

```java
@GetMapping("/admin/admin_course")
public String courseList(HttpSession session, Map<String, Object> model) {
    if (!AdminPageUtil.logged(session)) {
        return "redirect:/admin/index";
    }
    model.put("courses", jdbc.queryForList("SELECT ... FROM course"));
    return "admin/admin_course"; // → templates/admin/admin_course.html
}
```

模板里用 `th:each` / `th:text` / `th:href` 渲染；新增字段时同时改 SQL 列、`model.put` 键、模板表达式。

### 12.4 权限校验

```java
// 教师/助教二选一
TeacherAuth.requireTeacherOrTA(session);
int uid = TeacherAuth.getUserId(session);
if (TeacherAuth.hasLogin(session, "teacher")) {
    TeacherAuth.teacherHasHomework(jdbc, uid, hid);      // 教师只能操作自己的作业
} else {
    TeacherAuth.getTidFromTA(jdbc, uid);                  // 助教先找所属教师
    TeacherAuth.needPermission(jdbc, session, "p_hw_review");
    TeacherAuth.TAHasHomework(jdbc, uid, hid);            // 再校验班级归属
}
```

### 12.5 文件上传与下载

```java
// 上传：MultipartFile → UploadDir.resolve("material") → Files.copy
Path dir = uploadDir.resolve("material");
String stored = SetaUtil.randomKey(32);
file.transferTo(dir.resolve(stored).toFile());

// 下载：设置 Content-Disposition，中文文件名用 RFC5987
return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
        .body(new FileSystemResource(path));
```

### 12.6 定时任务

```java
@Component
public class HomeworkDeadlineReminder {
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() { scanAndRemind(); }       // 启动即扫一次

    @Scheduled(cron = "0 0 * * * ?")
    public void scanAndRemind() {                    // 之后每小时扫一次
        // 查 24 小时内截止的作业 → 排除已提交 → 写 message + homework_remind_log
    }
}
```

### 12.7 前端 Ajax 与动态渲染

```javascript
$.ajax({
  url: 'Course_list',          // 与后端 @GetMapping 完全一致
  type: 'GET',
  dataType: 'text',
  success: function (data) {
    var name = data.split('&&&')[0];
    var courses = eval('(' + data.split('&&&')[1] + ')');
    // 拼 HTML 或调用 render 函数
  }
});
```

新增页面时：

1. 页面顶部写「页面/功能/接口/跳转/后端」注释；
2. `$.ajax` 的 URL 不带扩展名；
3. 后端返回的键名与页面读取的键名保持一致；
4. 成功后按业务跳 `.html` 静态页或刷新当前列表。

---

## 13. 新增功能时的落地步骤

1. **加接口**：在对应模块 Controller 中加 `@GetMapping/@PostMapping`，路径使用无扩展名形式；
2. **写注释**：类头补接口链路，方法上方写“来处/功能/去向/权限”；
3. **加页面/JS 调用**：在 HTML/JS 中使用同一路径，页面顶部补接口清单；
4. **补权限**：按学生/教师/助教/管理员选择 `TeacherAuth`、`AdminPageUtil` 或 session 判断；
5. **补表/字段**：在 `extra-schema.sql` 用 `CREATE TABLE IF NOT EXISTS` 或动态 `ALTER`；
6. **补测试**：在 `docs/qa` 增加/扩展脚本，至少覆盖成功、未登录、无权限三条路径；
7. **更新文档**：`INTERFACE_MAP.md` 增加一行，`docs/PROJECT_GUIDE.md` 如涉及新模块则补一段。