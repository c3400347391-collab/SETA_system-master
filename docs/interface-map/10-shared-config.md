## 全局脚本/样式/配置/SQL/启动（shared-config）

后端（本模块范围内，**均不含 `@GetMapping/@PostMapping`**）：`com.seta.SetaApplication`（启动装配）、`com.seta.config.WebConfig`（路由重定向）、`com.seta.util.SetaUtil`、`com.seta.util.JsPageUtil`、`com.seta.util.UploadDir`
前端：`static/index.html`（门户首页）、`static/js/seta-ui.js`（全站增强：返回主页 / 24h 提醒条）、`static/js/seta-chart.js`（量规图表库）、`static/css/seta-theme.css`、`static/css/sticky-footer-navbar.css`
配置/SQL：`application.yml`、`sql/extra-schema.sql`、`sql/demo-data.sql`、`pom.xml`

> 本模块是“被所有模块共用”的底座，本身只有 1 个由 `ViewControllerRegistry` 注册的重定向路由；其余 HTTP 入口是它提供的静态资源。
> 由本模块的 JS 发起、但实现在别的模块的端点单列在第 2 张表，避免与 01/03/04/07 等片段的归属重复。

### 1. 本模块注册 / 提供的 HTTP 入口

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/index` | GET | 历史根目录首页地址，兼容旧链接 | `templates/admin/index.html` 底部「返回门户首页」链接 `../index`；浏览器地址栏/收藏夹里指向站点根的旧地址 | `WebConfig#addViewControllers` → `registry.addRedirectViewController("/index","/index.html")`（非注解端点，不看 session） | 无 | 302 → `/index.html` |
| `/` | GET | 站点根，落到门户首页 | 浏览器地址栏 `http://localhost:8080/`；`LogoutController#logout` 等登出后的重定向落点 | Spring Boot 静态资源处理器（`classpath:/static/`）→ `static/index.html` | 无 | HTML（门户首页） |
| `/index.html` | GET | 门户首页：登录弹窗、游客留言、平台/教师/课程三个锚点区块 | 地址栏直接访问；`/index` 302；`HomeRedirectController#home` 的游客分支 `redirect:/index.html` | 静态资源 `static/index.html`（页面内脚本 `lgn_btn()` / `#sendMessage`） | 无（页面自身不查库） | HTML；页内按钮见第 2 张表 |
| `/js/seta-ui.js` | GET | 全站增强脚本：图标替换、导航高亮、表格包裹、toast、回到顶部、`返回主页`按钮、24h 提醒条、`alert`→toast | 51 个页面中 48 个以 `<script src="/js/seta-ui.js" defer></script>` 引入（如 `static/index.html`、`static/student/Course_list.html`、`templates/admin/*.html`）；未引入的仅 `static/BBS/login.html`、`static/common/login.html` 两个旧登录页 | 静态资源（`static/js/seta-ui.js`） | 无 | JS 文件；运行后注入 `a#seta-home-btn` 与 `section#seta-deadline-alert` |
| `/js/seta-chart.js` | GET | Canvas 雷达图/折线图/柱状图（`window.SetaChart`） | `static/teacher/rubric.html`（配 `rubric-teacher.js`）、`static/student/Homework_result.html`（配 `rubric-student.js`） | 静态资源（`static/js/seta-chart.js`） | 无 | JS 文件；绘图数据由页面脚本另行请求（`/rubric/teacher/analysis`、`/rubric/student/detail`，见量规模块片段） |
| `/css/seta-theme.css` | GET | 全站主题（Bootstrap 3 之上的覆盖层，含 `.seta-home-btn` / `.seta-deadline-alert` / `.seta-toast` 等） | 51 个页面中 50 个的 `<link href="/css/seta-theme.css">`，须在 `bootstrap.min.css` 之后（唯一例外是 Thymeleaf 片段文件 `templates/admin/fragments.html`） | 静态资源 | 无 | CSS |
| `/css/sticky-footer-navbar.css` | GET | 页脚贴底兜底（`html/body/.footer` 三个选择器） | 目前仅 `static/index.html` 在 `seta-theme.css` 之后引入 | 静态资源 | 无 | CSS |

### 2. 本模块前端资产实际发起的端点（实现位于其他模块）

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/home`（兼容 `/home`） | GET | 按当前登录身份回对应主页 | `seta-ui.js#initHomeButton()` 注入的左下角按钮 `a#seta-home-btn`；每个页面都有，首页 `/`、`/index.html`、`/index` 除外 | `HomeRedirectController#home`（见 01 片段），只读 session | 无（不查库） | 302：`admin`+username → `/admin/admin_main`；`teacher`/`TA` → `/teacher/teacher-center.html`；`student` → `/student/Course_list.html`；其余（含仅 BBS `identity` 兜底） → 对应主页或 `/index.html` |
| `/student/reminder/list` | GET | 取 24 小时内截止且未交的作业，供全局提醒条渲染 | `seta-ui.js#initDeadlineReminder()`：学生端页面加载 500ms 后 `fetch`（`credentials:'same-origin'`）；管理端 `/admin/` 与首页跳过 | `HomeworkRemindController#studentReminders`（见 04 片段） | `homework`、`attend`、`hw_result`、`course`、`class`、`message` | JSON `{code:0,msg:"ok",body:{unread,due_24h:[{hid,clid,type,name,end_t,minutes_left,coname}],due_soon:[...]}}`；非学生 `code=410`「没有登录的学生」→ 前端静默；条目跳 `/student/Course_Homework_detail.html?clid=&hid=&type=`（`F→0`、`O→1`、其余`→2`） |
| `/common/login/login` | POST | 门户首页登录弹窗（学生/教师/助教三选一） | `static/index.html` 的 `lgn_btn()` → `postJSON("common/login/login")`，body `{username,password,group}`，`contentType:"application/text"` | `LoginController#login`（见 01 片段） | `teacher`、`student`、`ta_assist` | JSON `code=200`「登录成功。」/`1`「用户名合法。」/`2`「不存在该账户。」；成功时 `location.href` 到 `student/Course_list.html`（group=student）或 `teacher/teacher-center.html`（教师/助教），失败写 `#lgn-ret` |
| `/leaveMessage` | POST | 门户首页「游客留言」提交 | `static/index.html` 留言弹窗表单 `form#leaveMessage`（`method=POST action=leaveMessage`，字段 `message_text`/`email`），`#sendMessage` 点击触发 `submit()` | `HomePageController#leaveMessage`（见 07 片段） | `passby_message`（INSERT） | HTML 片段：`alert('留言成功'/'留言失败')` + `history.go(-1)` 回首页 |
| `/courseInfo?name=` | GET | 首页课程卡片「查看课程详情」 | `static/index.html` 两张 `media-card` 的链接 `courseInfo?name=软件需求工程`、`?name=软件测试技术` | `HomePageController#courseInfo`（见 07 片段） | 由 07 片段说明 | 模板 `home/courseInfo.html` |

### 3. 无 HTTP 入口的启动 / 定时 / 工具链路

| 名称 | 触发方式 | 作用 | 涉及表 / 文件 |
| --- | --- | --- | --- |
| `SetaApplication#main` | 进程启动 `java -jar seta-java-1.0.0.jar` | 扫描 `com.seta` 下全部 `@Controller` 注册端点；端口取 `server.port: 8080` | — |
| `spring.sql.init` | 每次启动（`mode: always`） | 依次执行 `sql/extra-schema.sql`（建 `passby_message`、`rubric`、`rubric_item`、`hw_score_item`、`timetable_setting`、`timetable_entry`、`timetable_sync_token`、`homework_remind_log`、`group_file`、`teacher_intro`，并补 `group_post(_floor)`/`homework_post(_floor).name`、`timetable_setting.school_key` 列与 admin 种子）、`sql/demo-data.sql`（演示时间保鲜）、可选 `repair-seed.sql` | `software_eng` 库 |
| `@EnableScheduling` + `HomeworkDeadlineReminder#scanAndRemind` | 启动后 `ApplicationReadyEvent` 一次 + 每小时整点 `cron 0 0 * * * ?` | 扫 `ahead-hours` 小时内截止且未交作业，写站内信并去重 | 读 `homework`/`hw_result`/`attend`/`homework_remind_log`；写 `message`、`homework_remind_log` |
| `SetaUtil` | 被各 Controller 调用 | `parseJson/getStr/getInt` 解析前端原始 JSON；`json` 拼有序响应；`md5` 注册密码；`randomKey` 生成 32 位作业/课件/小组文件/CSV 名与 24 位课表同步令牌；`toTimestamp` 兼容时间类型；`sessionInt` 取 userID | 无（工具） |
| `JsPageUtil` | 被 BBS 与根目录“只弹窗/跳转”的端点调用 | 输出统一的的 `alert(...);history.go(-1)` / `window.location.href='...'` 片段，包成 `text/html;charset=UTF-8` | 无（不查库） |
| `UploadDir#resolve` | 被上传/下载/导出类端点调用 | 按 `seta.upload-dir`（默认 `./upload`）解析并创建 `hw_t`、`hw_stu`、`material`、`group`、`csv` 子目录 | 文件系统（`upload/`） |

### 4. 配置项 → 实际使用方

| `application.yml` 配置 | 值 | 使用方 / 影响 |
| --- | --- | --- |
| `server.port` | `8080` | 内嵌 Tomcat 监听端口；门户 `http://localhost:8080/` |
| `spring.datasource.*` | `software_eng` / `sem` / `sem2016` | 全站 JDBC；与数据库连接配置一致 |
| `spring.servlet.multipart.max-file-size/max-request-size` | `200MB` / `500MB` | 课件、作业、小组文件、课表导入上传上限 |
| `spring.thymeleaf.cache` | `false` | `templates/**` 修改后无需重启 |
| `spring.jackson.date-format/time-zone` | `yyyy-MM-dd HH:mm:ss` / `Asia/Shanghai` | JSON 时间格式与前端展示格式一致 |
| `spring.sql.init.mode/encoding/schema-locations` | `always` / `UTF-8` / 三个脚本 | 启动建表补列 + 演示数据保鲜 |
| `seta.upload-dir` | `./upload` | `UploadDir#resolve` 的根目录 |
| `seta.register.enabled` | `false` | `RegisterController#status`（`/common/register/status`）返回 `body.enabled=false`；`RegisterController#register` 直接返回 `code=403`「系统已关闭自主注册，账号由管理员统一导入，请联系任课教师或教务管理员」。注意 `static/index.html` 的「注册」入口与 `static/common/register/register.html` 都未调用 status，所以入口仍会显示 |
| `seta.homework-remind.ahead-hours` | `24` | `HomeworkDeadlineReminder` 定时扫描窗口（`/student/reminder/list` 的 `due_24h` 固定 24h，不受此项影响） |

### 说明

- `pom.xml` 只描述构建：Spring Boot 3.3.5 父工程、Java 17、`spring-boot-starter-web/thymeleaf/jdbc`、`mysql-connector-j`（runtime）、`poi-ooxml 5.2.5`（`AdminExcelImportService`、`TimetableImporter` 读 Excel）、`spring-boot-maven-plugin` 打可执行 jar；不产生端点。
- 本模块 CSS 不含接口与跳转；所有交互行为集中在 `seta-ui.js`，因此样式类名（`.seta-home-btn`、`.seta-deadline-alert`、`.seta-toast`、`.seta-top`）与 JS 中的 DOM id 一一对应，改类名需同步两边。