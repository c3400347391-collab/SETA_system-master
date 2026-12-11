# 课表与教学增强功能

本文件记录两部分内容：
1. **我的课表**（学生 / 教师 / 助教，含教务系统同步）
2. **教学功能增强**（按调研问卷补齐的 7 项功能，见文末「附：教学增强功能」）

> 增量模块：不修改任何既有 ``端点的 URL、参数与返回结构；
> 新表由 `extra-schema.sql` 幂等补建。

## 1. 功能

- 学生、教师、助教各自登录后看到**自己的课表**（数据按 session 中的身份与 id 隔离）。
- 按教学周展示：可选择第 1–N 周，上一周/下一周/回到本周。
- 可设置「第 1 周从哪一天开始」与「学期总周数」，系统据此自动计算当前第几周。
- 两种录入方式：
  1. **手动添加/编辑/删除**：课程、星期、节次、周次范围、单/双周；
  2. **从教务系统导入**：上传教务系统导出的 `.csv/.txt/.xls/.xlsx`，或直接粘贴课表文本，支持追加/覆盖。
- 学生课表卡片显示：**课程名称、教师姓名、上课教室、学分**。
- 教师课表卡片显示：**课程名称、上课教室、上课班级、学分**。
- 支持导出当前课表 CSV、下载导入模板。

## 4. 时间冲突校验与渲染稳定性

新增 / 编辑课程时后端会先做冲突检测，**冲突则拒绝写入**（返回码 `607`），

冲突判定同时满足三条：

1. 同一天；
2. 节次区间有交集（`start1 ≤ end2 && start2 ≤ end1`）；
3. 周次区间有交集，且不是「单周 vs 双周」这种互斥组合。

例：周一 1-2 节已有全周课程时，再添加周一 2-3 节、或周一 1-2 节单周/双周，都会被拒绝：

```
时间冲突：周一第2-3节 与「软件工程」（周一 第1-2节，1-16周）重叠，请调整节次或周次
```

前端在保存前也用同一规则做一次本地校验，给出即时提示。

**渲染稳定性**：课表表格用 `rowspan` 合并连续节次，若数据重叠会导致整张表错位
（表现为"课表顺序被打乱"）。因此：

- 渲染前按 `星期 → 起始节次 → 结束节次 → id` 显式排序，新增课程不会打乱原有顺序；
- 若存在历史重叠数据，冲突课程不参与 `rowspan`，改为在表格下方列出提示，
  并提供「修改」入口，保证布局不错乱、数据不丢失。

## 5. 数据模型

```sql
timetable_setting(owner_type, owner_id, term_start, total_weeks, updated_at)
timetable_entry(id, owner_type, owner_id, course_name, teacher_name, class_name,
                classroom, credits, day_of_week, start_section, end_section,
                start_week, end_week, week_type, source, created_at, updated_at)
```

- `owner_type`：`student` / `teacher` / `TA`；`owner_id` 对应 `sid` / `tid` / `taid`；
- `week_type`：`all`（全周）/ `odd`（单周）/ `even`（双周）；
- `source`：`manual` / `import`；
- 索引 `(owner_type, owner_id)` 保证按人查询。

## 3. 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/timetable/detail?week=` | 课表 + 学期设置 + 当前周 |
| POST | `/timetable/save` | 新增/编辑课程（JSON） |
| POST | `/timetable/delete` | 删除课程 |
| POST | `/timetable/setting` | 设置第 1 周日期、总周数 |
| POST | `/timetable/import` | 教务系统导入（multipart：file/content/mode） |
| GET | `/timetable/template` | 导入模板 CSV（UTF-8 BOM） |
| GET | `/timetable/export` | 导出我的课表 CSV |

返回统一为 `{"code":0,"msg":"ok","body":...}`；未登录返回 410。

## 4. 教务系统导入格式

固定列顺序（有表头时按表头自动识别，支持常见别名）：

```
课程名称,教师,上课班级,教室,学分,星期,开始节次,结束节次,起始周,结束周,周类型
```

示例（学生）：

```
软件需求工程,邢卫,,紫金港东1-101,4.0,周一,1,2,1,16,全周
计算机网络,邱劲松,,紫金港西2-205,2.0,周三,3,4,1,16,单周
```

示例（教师）：

```
软件需求工程,,软件工程2101班,紫金港东1-101,4.0,周一,1,2,1,16,全周
```

兼容写法：

- 星期支持 `周一/星期一/1/Mon`；
- 节次支持 `3-4`、`3-4节`；
- 周次支持 `1-16`、`1-8,10-16`、`1-16周(单)`；多个区间会拆成多条记录；
- 教务系统导出常带标题行/表头行，系统会在前 5 行内自动寻找包含「课程」的表头；
- CSV 支持 UTF-8（含 BOM）与 GBK；Excel 使用 POI 读取第一个工作表。

## 5. 页面

- 入口：`/timetable.html`（学生首页导航「课表」、教师中心导航「课表」均可进入）。
- 页面根据登录角色自动切换卡片字段与编辑表单：
  - 学生：教师姓名输入框；
  - 教师：上课班级输入框。

## 6. 周次计算

```
当前周 = floor((今天 - 第1周起始日期) / 7) + 1
```

- 未设置起始日期时默认第 1 周；
- 结果会限制在 `1..总周数`；
- 页面展示所选周的日期范围。

## 7. 验证记录（2026-11-20，本机 MySQL 8.0）

- 学生登录 → 设置第 1 周为 2026-09-01 → 添加课程 → 查询第 12 周可见；
- 教师登录 → 添加带「上课班级」的课程 → 卡片显示班级；
- 导入 CSV（含表头、单周、多周次区间）成功，错误行返回行号；
- 覆盖导入会清空本人旧课表后再写入；
- 课表接口按 `owner_type + owner_id` 隔离，学生之间、教师之间互不可见；
- 模板下载、CSV 导出可用；
- `mvn -DskipTests package` 构建通过。

## 8. 学校选择与教务系统一键同步（包头师范学院）

**进入课表页不再弹窗**：学生第一次打开课表页时，系统静默把学校设为「包头师范学院」，
直接展示课表与同步卡片。需要换学校时，点同步卡片右上角「更换学校」即可。

- **包头师范学院**（正方教务系统 jwglxt，默认）：支持一键同步；
- **其他学校**：手动录入 / 导入 CSV、Excel。

同步卡片给出三步引导：

> 工具栏的「从教务系统导入」按钮点击后**直接打开**学校教务系统登录页
> （`http://222.74.42.218/jwglxt/xtgl/login_slogin.html`，新标签页打开，不丢失当前课表页）；
> CSV / Excel / 粘贴导入则收在旁边的「手动导入文件」里。

### 「添加课表」一键导入（推荐）

工具栏的「添加课表」按钮打开一个对话框，输入教务系统学号 / 密码后，
**后端代替浏览器登录一次教务系统并直接把课表写入我的课表**，无需粘贴脚本。

-端点：`POST /timetable/sync-login`，请求 `{username, password, mode}`；
- 登录链路与教务系统前端一致：
  1. GET `xtgl/login_slogin.html` → 取 `JSESSIONID` 与 `csrftoken`
  2. GET `xtgl/login_getPublicKey.html` → 取 RSA `modulus` / `exponent`
  3. 用 **RSA/PKCS#1 v1.5** 加密密码并 Base64
  4. POST `xtgl/login_slogin.html`（`csrftoken` / `language` / `yhm` / `mm`）
  5. POST `kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151`（`xnm=&xqm=`）→ `kbList`
- 若课表接口返回 HTML（会话未建立），自动 GET 一次 `xtgl/index_initMenu.html` 后重试；
- **密码安全**：只在本次请求内存中用于加密提交，不落库、不写日志、不回显；
  提交后前端立即清空密码框；
- 学校启用登录验证码时（连续输错触发），返回"请改用同步脚本"的提示，
  此时用「从教务系统导入」+ 脚本方式（密码完全不经过本系统）。

1. **登录教务系统** — 打开 `http://222.74.42.218/jwglxt/xtgl/login_slogin.html`（密码只提交给学校系统，本系统不接触）；
2. **进入我的课表** — 打开 `http://222.74.42.218/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default`，确认页面能看到课表；
3. **运行同步脚本** — 复制页面生成的脚本，在教务系统课表页按 F12 打开控制台粘贴执行。

### 为什么用脚本而不是后台抓取

教务系统的登录态是 `JSESSIONID`，存在学生自己的浏览器里，本系统无法（也不应该）持有学生密码。
脚本运行在教务系统的源（`http://222.74.42.218`）上，用学生已有的登录态同源调用课表接口，
再把结果回传给本系统，因此**不需要安装任何插件或远程控制软件**。

### 已知坑：`Failed to fetch`

同步脚本运行在教务系统页面（公网 `222.74.42.218`），回传目标却是 `127.0.0.1`。
Chrome/Edge 的**私有网络访问（Private Network Access）**策略会拦截
「公网页面 → 本机地址」的 `fetch`，浏览器直接抛 `Failed to fetch`。

**解决方式**：回传改为「隐藏 iframe + form POST」。表单提交属于页面导航，
不受该策略限制。因此：

- 脚本不再用 `fetch` 回传，而是动态创建 `<form target="seta_sync_frame">` 提交；
- 页面右下角会出现一个 320×120 的小窗口显示后端返回结果；
- `POST /timetable/sync` 同时接受 **JSON** 与 **form-urlencoded**
  两种请求体（form 提交时 `payload` 是 URL 编码的字符串）。

### 实现细节

- 同步令牌：`GET /timetable/sync-token` 发放 24 位随机令牌，30 分钟有效、**用后即删**；
  因为跨源请求带不上本系统的 Cookie，用「一次性令牌 → 账号」映射识别身份。
- 回传接口：`POST /timetable/sync`，请求体 `{"token","mode","payload"}`，
  `Content-Type: text/plain` 以避开 CORS 预检，响应带 `Access-Control-Allow-Origin: *`。
- 教务接口：`POST /jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151`，`xnm=&xqm=` 取当前学期；
  未登录时返回 302 到登录页，脚本检测到 HTML 会提示「未登录或会话已过期」。
- 解析器 `ZfsoftTimetableParser`：读取 `kbList`，映射
  `kcmc`→课程名、`xm`→教师、`cdmc`→教室、`xf`→学分、`xqj`→星期、
  `jcs`→节次、`zcd`→周次、`jxbmc`→教学班（教师端作「上课班级」）；
  兼容 `1-16周`、`1-16周(单)`、`1-8周,10-16周`、`1-2节` 等写法。
- 同步默认 `mode=replace`：先清空本人旧课表再写入，避免重复堆积。
- 从教务系统标签页切回本页时（`window.focus`），课表自动刷新。

## 9. 验证记录（2026-11-20，本机 MySQL 8.0 + 真实教务处地址）

学校选择与同步：

- 进入 `/timetable.html` **不弹学校窗口**，默认学校 `btsfxy`（包头师范学院）静默写入 `timetable_setting`；
- 顶部显示学校标签、同步卡片自动展开、脚本自动生成；
- 「更换学校」弹窗仅在主动点击时出现，两张卡片可选；
- `timetable_setting.school_key` 幂等补列成功，`timetable_sync_token` 表自动创建；
- 用一份符合正方 `kbList` 结构的样本数据执行 `POST /timetable/sync`：
  5 条课程正确入库（`1-8周,10-16周` 自动拆成两条），学生姓名/学号/学期解析正确；
- 响应带 `Access-Control-Allow-Origin: *`，跨源可读；
- 同一令牌第二次调用返回 `603 同步令牌无效或已被使用`；
- 真实教务接口 `POST xskbcx_cxXsKb.html?gnmkdm=N2151` 探测：未登录返回 302 → 登录页（说明路径正确）。

课表基础功能（上一轮）：

- 学生登录 → 设置第 1 周为 2026-09-07 → 添加课程 → 查询第 11 周可见；
- 教师登录 → 添加带「上课班级」的课程 → 卡片显示班级；
- 导入 CSV（含表头、单周、多周次区间）成功，错误行返回行号；
- 覆盖导入会清空本人旧课表后再写入；
- 课表接口按 `owner_type + owner_id` 隔离，学生之间、教师之间互不可见；
- 模板下载、CSV 导出可用；
- `mvn -DskipTests package` 构建通过。

## 10. 已知限制

- 同步脚本需要学生在教务系统页面手动粘贴执行一次（浏览器安全策略不允许外部页面直接操作教务系统标签页）。
  若学校后续开放统一接口或提供课表导出文件，可直接复用 `ZfsoftTimetableParser` 或 CSV 导入，无需改数据结构。
- 「第三方登录换取成绩单」类接口未实现，也不建议实现：本系统不保存学生教务系统密码。
- 课表为自由文本课程，不强制关联 `course/class` 表，避免与既有选课数据耦合。

---

# 附：教学增强功能（按调研问卷补齐）

以下 7 项均来自问卷中「项目缺失或半成品」的需求，逐项落地。

## 1. 作业未交名单 + 一键催交（问卷第 49、66 题）

-端点：`GET /teacher/homework/result/unsubmitted?hid=`
  → 应交（`attend` 教学班全体）减去已交（`hw_result`），得未交名单；
-端点：`POST /teacher/homework/result/remind`
  → 批量给未交学生发站内信（可传 `sids` 指定，不传则自动全选）；
-端点：`GET /student/reminder/list`
  → 学生端返回「未读站内信数 + 3 天内即将截止且未交的作业」，供登录弹窗提醒；
- 权限：教师按作业归属校验，助教需 `p_hw_review`。

实测：3 名学生中 1 人已交 → 未交名单精确列出 2 人，催交返回「已向 2 名学生发送催交通知」，
站内信表正确写入。

## 2. 作业截止前自动提醒（问卷第 49、65 题）

- `HomeworkDeadlineReminder` 每天 **08:00 / 20:00** 扫描（`@Scheduled`）；
- 找出 24 小时内截止、学生未交的作业，逐人发站内信；
- 用新表 `homework_remind_log(hid, sid, kind)` 去重，同一作业同一学生只提醒一次；
- 提前小时数可在 `application.yml` 的 `seta.homework-remind.ahead-hours` 配置（默认 24）。

## 3. 公告置顶（问卷第 38 题）

`anouncement.type` 原本已有 `e`（重要）/ `n`（普通）但没有排序。
现改为：重要公告优先，其次按时间倒序。

```sql
ORDER BY CASE WHEN type = 'e' THEN 0 ELSE 1 END, adate DESC
```

教师端 `course/notice/list` 与学生端 `student/Course_Notice_list` 同步生效。
实测：2026-01-01 的重要公告排在 2026-12-01 的普通公告之前 ✅

## 4. 关闭自主注册（问卷第 34 题，83% 要求管理员统一导入）

- 新配置项 `seta.register.enabled`，**默认 false**；
- `register` 直接返回 403 与提示文案；
- 新增 `GET /common/register/status` 供前端决定是否显示注册入口；
- 需要开放时把配置改成 `true` 即可。

## 5. 页面去 CDN 依赖（问卷第 54 题「移动端可访问」）

21 个静态页面的 Bootstrap / jQuery 引用从 `cdn.staticfile.org` 改为本地
`/css/bootstrap.min.css`、`/js/jquery.min.js` 等（项目内已有这些文件）。
断网或校园网受限时页面仍可正常渲染与交互。

> jquery-ui / font-awesome / html5shiv 本地无对应文件，保持原引用未动。

## 6. 小组文件共享区（问卷第 71 题，100% 需要）

- 新表 `group_file`，文件存 `upload/group/`，与作业提交、课程资料隔离；
-端点：`list / upload / download / delete`（`/student/group/file/*`）；
- 权限：必须属于该小组；删除限上传者本人或组长；
- 页面：`/student/Group_files.html?gid=1`（支持拖拽上传、下载、删除）。

实测：上传 → 列表 → 下载内容一致；非本组成员访问返回 605；未登录返回 410。

## 7. 楼中楼回复（问卷第 70 题，83% 需要）

- `group_post_floor` / `homework_post_floor` 本就有 `ref_fid` 字段但一直写 NULL；
- `BBS/reply` 新增 `ref_fid` 参数，校验被引用楼层属于本帖后写入；
- 详情页显示「回复 @某人：被引用内容摘要」，并提供「回复此楼」按钮；
- **不修改 `ref_count`**：原系统用它做楼层排序，改动会打乱已有帖子顺序。

实测：带 `ref_fid` 的回复正确写入 `ref_fid=1`，普通回复为 NULL；
详情页渲染出「回复 @该楼层：回去认真看看教材怎么说的」。

## 顺带修复的两个历史 Bug

这两个问题导致 **BBS 全部 5 个页面长期渲染为空白**：

1. **model 未注入**：`index/detail/myposts/myreply/manage` 里都是
   `Map<String,Object> model = new LinkedHashMap<>()`（方法内局部变量），
   `put` 的值根本传不到 Thymeleaf。已改为方法参数，由 Spring 注入。
2. **日期类型不匹配**：MySQL 8 驱动把 `DATETIME` 映射为 `LocalDateTime`，
   而模板用 `#dates.format()`（只接受 `java.util.Date`），一渲染就抛
   `Method format(LocalDateTime,String) cannot be found` → 500。
   已在 `toDates()` 里统一转成 `Timestamp`，并在各 `model.put` 前调用。

修复后实测：`index` 200（含小组名）、`detail` 200（含楼中楼）、
`myreply` 200（含分类标题）。

## 新增/修改文件清单

新增：
- `com/seta/teacher/HomeworkRemindController.java`（未交名单 / 催交 / 学生提醒）
- `com/seta/teacher/HomeworkDeadlineReminder.java`（定时扫描）
- `com/seta/student/GroupFileController.java`（小组文件）
- `static/student/Group_files.html`（小组文件页）

修改：
- `SetaApplication.java`（`@EnableScheduling`）
- `RegisterController.java`（注册开关）
- `course/NoticeController.java`、`student/StudentController.java`（公告置顶）
- `bbs/BbsActionController.java`（ref_fid）、`bbs/BbsPageController.java`（model + 日期 + 引用）
- `templates/bbs/detail.html`（楼中楼 UI）
- `application.yml`、`sql/extra-schema.sql`
- 21 个静态页面（CDN → 本地）

## 配置项汇总

```yaml
seta:
  upload-dir: ./upload
  register:
    enabled: false          # 关闭自主注册（问卷第 34 题）
  homework-remind:
    ahead-hours: 24        # 截止前多少小时提醒（问卷第 65 题）
```