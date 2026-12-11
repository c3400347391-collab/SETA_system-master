# 本轮修复清单（后端 2 处 + 前端链接若干）

> 这些缺陷会让「作业」「登录跳转」主流程直接不可用，属于功能性问题，
> 修复均为最小改动：不改接口契约、不改前端调用方式、不改数据库结构。

## 一、后端（Java）

### 1. 学生在线/离线作业提交 500

- **文件**：`src/main/java/com/seta/student/HomeworkController.java`（两处：在线提交约 344 行、离线提交约 427 行）
- **现象**：`POST /student/Course_Homework_uploadOnline`、`/student/Course_Homework_uploadOffline` 返回 HTTP 500。
- **原因**：`SetaUtil.now().after((java.sql.Timestamp) hardDdl)` —— Connector/J 8.x 把 `DATETIME`
  映射为 `java.time.LocalDateTime`，强转 `Timestamp` 抛 `ClassCastException`。
- **修复**：`SetaUtil` 新增 `toTimestamp(Object)`（兼容 `Timestamp` / `LocalDateTime` /
  `LocalDate` / `java.util.Date` / 字符串），调用处改为空安全的
  `Timestamp ddl = SetaUtil.toTimestamp(hardDdl); if (ddl != null && now().after(ddl))`。

### 2. 教师修改作业必然失败（code 523）

- **文件**：`src/main/java/com/seta/teacher/TeacherHomeworkController.java`（`modify()`）
- **现象**：`POST /teacher/homework/modify` 返回 `{"code":523,"msg":"数据库操作错误"}`。
- **原因**：UPDATE 把 `punish_weight`、`finish_number` 显式写成 `NULL`，而这两列是
  `NOT NULL`（且无默认值），MySQL 严格模式直接报错。
- **修复**：UPDATE 不再覆盖这两列，保留原值。

## 二、前端（页面链接与跳转）

| 问题 | 位置 | 修复 |
| --- | --- | --- |
| 未登录访问论坛跳 `/common/login.html` → 404 | Java 端 `JsPageUtil.alertTo(..., "../common/login.html")` | 新增静态兜底页 `static/common/login.html`（自动跳 `/common/login/login.html`） |
| 未登录看帖子跳 `/BBS/login.html` → 404 | `BbsPageController` 详情分支 | 新增静态兜底页 `static/BBS/login.html`（自动跳 `/BBS/login`） |
| 注册成功跳 `login.html` → 404 | `static/common/register/register.html` | 改为 `../login/login.html`；页脚「直接登录」同改 |
| 找回密码成功/返回登录 → 404 | `static/common/passwordModify/find_pwd.html` | 改为 `../login/login.html` |
| 学生课程详情「登陆系统」→ `/student/common/login/...` 404 | `static/student/Course_detail.html` | 改为绝对路径 `/common/login/login.html` |
| 首页/课程/教师详情登录链接依赖相对路径 | `templates/home/*.html` | 统一改绝对路径 `/common/login/login.html` |
| 学生课程/教师详情留言表单 action → `/student/leaveMessage` 404 | `static/student/Course_detail.html`、`Course_TeacherInfo_detail.html`、`templates/home/*` | 改为 `/leaveMessage` |
| 教师信息页「私信」指向 `message_management`（目录名错） | `static/student/Course_TeacherInfo_detail.html` | 改为 `/common/messageManagement/message_manage.html` |
| 登录页默认不选身份，登录请求缺少 group | `static/common/login/login.html` | 默认选中「学生」 |

## 三、验证

```bash
node docs/qa/verify-fixes.test.js    # 14 项：上述修复点逐一回归
node docs/qa/link-check.test.js      # 45 个页面的全部本地链接（60 条）连通性
node docs/qa/auth-and-pages.test.js
node docs/qa/student-teacher-flow.test.js
node docs/qa/admin-bbs-timetable.test.js
```

当前结果：`14/14`、`0 死链`、`70/70`、`37/37`、`24/24`，页面级检查 `45/45`。
## 四、补充修复：未登录访问接口返回 500

- **文件**：`common/InfoModifyController.java`、`common/MessageManagementController.java`、
  `rubric/StudentRubricController.java`、`teacher/HomeworkRemindController.java`、`course/CourseSupport.java`
- **现象**：未登录（或 session 过期）时，页面里的 AJAX 打到 `/common/infoModify/get_student_info`、
  `find_message` 等接口会抛
  `NullPointerException: Cannot invoke "java.lang.Number.intValue()" because ... getAttribute(...) is null`，返回 500。
- **修复**：`SetaUtil` 新增 `sessionInt(Object)`（非 Number 一律返回 0），所有
  `((Number) session.getAttribute("userID")).intValue()` 改为安全取值；
  个人信息、私信、量规、提醒等写接口在 id<=0 时直接返回
  `{"code":1,"message":"未登录。"}` / 空列表，不再抛异常。
- **验证**：`docs/qa/anon-api.test.js` 未登录遍历全部 147 个接口，5xx = 0。

## 五、测试工具的安全约束（重要）

第一版死链爬虫会把页面里所有 `<a href>` 都 GET 一遍，其中包含
`admin_teacher_delete?id1=…`、`admin_course_delete?id1=…` 等**有副作用的链接**，
在管理员会话下实际执行了删除（教师 → 班级 → 小组/选课的级联删除），
造成演示数据丢失。

现已修复：

- `docs/qa/link-check.test.js` 会跳过包含 `delete / logout / save / publish / modify / upload /
  create / join / reply / post / login / register …` 的链接，只探测只读页面与静态资源；
- 仍然只把 HTTP 404/410 判为死链（400/401/403/405 说明路由存在，只是缺参数或缺权限）。

演示数据已按项目自带的 `init-v2.5.6.sql`（种子数据）恢复，并重建了账号、班级、选课、助教等记录；
恢复后的基线：课程 5、班级 7、教师 2、学生 2、助教 1、小组 2、作业 7、通知 3、帖子 3、私信 3。
数据库快照见 `docs/qa/backup/software_eng.sql`（可直接 `mysql software_eng < software_eng.sql` 恢复）。

## 六、本轮新增修复（跳转 + 时间）

### 1. 助教个人中心串号（跳转/资料）

- **现象**：助教 `zhujiao` 登录后点右上「个人中心」，进入的是教师资料页，显示的是
  「教师」而不是「助教」；保存时还会写到 `teacher` 表 tid=1 上。
- **原因**：教师与助教是两张表，主键都从 1 开始；`get_teacher_info` 只按
  session 的 `userID` 查 `teacher`，助教 taid=1 正好撞上教师 tid=1。
- **修复**：
  - `InfoModifyController` 的学生/教师/助教 6 个读写接口统一按 `userType` 校验身份；
  - `teacher-center.html` 根据 `info` 返回的 `type`，助教自动把「个人中心」
    链接切到 `ta_info_modify.html`。

### 2. 助教从论坛「返回个人中心」空白页

- **现象**：助教在论坛点「返回个人中心」，`returnCenter` 原逻辑只处理
  student/teacher，助教得到空白页。
- **修复**：`BbsActionController.returnCenter` 增加 `TA → /teacher/teacher-center.html`。

### 3. 接口时间带 `T`、且显示 2016 年

- **现象**：私信列表显示 `2016-12-07T00:00:00`；论坛帖子、私信、作业提交等日期是 2016 年。
- **原因 1**：Connector/J 8 把 DATETIME 映射为 `LocalDateTime`，
  `spring.jackson.date-format` 对 java.time 不生效，JSON 输出 ISO 的 `T` 格式。
- **原因 2**：种子数据里的旧日期没有更新。
- **修复**：
  - 新增 `config/JacksonConfig.java`，把 `LocalDateTime/LocalDate/LocalTime`
    统一序列化为 `yyyy-MM-dd HH:mm:ss` / `yyyy-MM-dd` / `HH:mm:ss`；
  - 新增 `sql/demo-data.sql`，启动时自动把 30 天前的论坛帖、私信、作业提交、
    公告、资料刷新到最近 1~7 天；已截止的种子作业重排到未来 7~11 天；
    学期结束时把课表第 1 周重锚到 2 周前（当前第 3 周）。

### 4. 演示账号与 QA 脚本对齐

- 当前数据库使用学号登录：学生 `2414500055 / 2414500055`（`2414500056` 同）。
- 已同步 `docs/qa/*.test.js` 与 `docs/qa/README.md`；新增 `docs/DEMO.md` 演示指引。

### 5. 本轮验证结果

```text
node docs/qa/auth-and-pages.test.js       total=70 passed=70 failed=0
node docs/qa/student-teacher-flow.test.js total=37 passed=37 failed=0
node docs/qa/admin-bbs-timetable.test.js  total=24 passed=24 failed=0
node docs/qa/verify-fixes.test.js         total=14 passed=14 failed=0
node docs/qa/anon-api.test.js             148 个接口，5xx=0
node docs/qa/link-check.test.js           45 个页面 / 76 条链接，死链 0
```

## 七、本轮新增功能（返回主页 + 24 小时作业提醒）

### 1. 每个页面「返回主页」按钮

- **实现**：`static/js/seta-ui.js` 在所有页面注入左下角浮动胶囊按钮
  「返回主页」，指向新增的 `/home`；所有页面都引用 `seta-ui.js`，
  因此无需逐页改 HTML。
- **`/home`**：`HomeRedirectController` 按 session 身份分流：
  管理员 → `admin_main`；教师/助教 → `teacher-center.html`；
  学生 → `Course_list.html`；游客 → `index.html`。
- **首页本身不显示**；BBS、管理后台、登录页、个人中心等页面均显示。

### 2. 作业截止前一天提醒

- **后台扫描**：`HomeworkDeadlineReminder`
  - 应用启动后立即扫描一次，之后每小时整点扫描；
  - 提前小时数读取 `seta.homework-remind.ahead-hours`（默认 24）；
  - 给「24 小时内截止且未提交」的学生发站内信，`homework_remind_log` 去重；
  - 小组作业组内任意一人提交即视为全组已交，不再提醒组员。
- **学生端提醒条**：`/student/reminder/list` 新增 `due_24h` 分组
  （含 `hid/clid/type/name/end_t/minutes_left`），`seta-ui.js` 在所有学生页面
  顶部渲染黄色提醒条，点击可直接进入作业；同一批提醒可在本次会话关闭。
- **站内信兼容**：系统提醒的 `fromid` 为 NULL，修复了私信列表/详情对
  `fromid` 强转导致的 500，系统消息显示为「系统通知」。
- **演示数据**：`demo-data.sql` 在没有 24 小时内截止作业时，自动把一条
  学生未提交的种子作业排到 20 小时后，保证提醒条和站内信可直接演示。

### 3. 验证

```text
登录/门户/学生/教师/管理/论坛  70/70
学生-教师深度流程              37/37
管理端/论坛/课表               24/24
修复点专项                     14/14
匿名接口 150 个                5xx=0
浏览器死链爬取 45 页/77 链     死链 0
返回主页 / 24h 提醒专项        11/11
浏览器 UI 检查：学生 9 个页面均有「返回主页」+ 24h 提醒条；
              教师 5 页、管理 5 页均有「返回主页」且无学生提醒；
              门户首页不显示返回按钮。
```

## 八、全量接口注释与接口地图

本轮对整个项目做了「接口从哪来 → 到哪去」的全量注释，未改动任何业务代码。

- **接口全景图**：`docs/INTERFACE_MAP.md`
  - 覆盖全部 165 个 HTTP端点/别名，按 10 个模块分表；
  - 每行包含：接口、方法、功能、前端入口、后端类#方法、数据表、返回/跳转。
- **注释规范**：`docs/COMMENTING_GUIDE.md`
- **源码注释**：
  - 所有 Controller 类头补「接口链路总览」；
  - 每个 `@GetMapping/@PostMapping` 上方补 2~4 行 `// 链路：...`（来处/功能/去向/权限）；
  - 全部 50 个页面 HTML 顶部补「页面/角色/功能/接口/跳转/后端」说明；
  - 5 个自研 JS 文件顶部补「文件/用途/接口/页面入口/跳转」说明；
  - `extra-schema.sql` 每张表补「谁写入/谁读取/关键字段」，`demo-data.sql` 每段补「为什么改/影响哪个页面」；
  - `application.yml`、`pom.xml` 补配置项用途说明。
- **覆盖率自查**：
  - 源码 165 个端点 ↔ 地图 165 个端点，无遗漏；
  - 所有真实映射端点均有链路注释；
  - 50/50 个 HTML 有页面头注释，5/5 个自研 JS 有文件头注释；
  - `mvn compile` 通过，5 个 JS `node --check` 通过，页面注释配对检查通过。

> 注释过程中发现若干既有代码问题（如注册页校验缺陷、部分管理端写接口缺少登录校验、
> 课程资料下载无归属校验等）。本轮按要求**只加注释、不改业务逻辑**，这些问题已在
> 对应模块的接口地图「说明/问题」段落中记录，便于后续单独修复。