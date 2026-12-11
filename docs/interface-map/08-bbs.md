## 论坛 BBS（`com.seta.bbs`：`BbsLoginController`、`BbsPageController`、`BbsActionController`）

覆盖三个控制器共 **10 个端点**：登录入口 1 个（`/BBS/login`，`@RequestMapping` 同时受理 GET/POST）、
页面渲染 5 个（`/BBS/index`、`detail`、`myposts`、`myreply`、`manage`）、
表单与动作 4 个（`post`、`reply` 为 POST；`delete`、`returnCenter` 为 GET）。

BBS 与主站共用一个 `HttpSession`：BBS 会话键 `id`/`name`/`identity`，主站会话键 `userID`/`userName`/`userType`
（主站登录后访问 `BBS/login` 会把主站身份写成 BBS 键）。页面方法一律用 BBS 键鉴权；
`BbsPageController#manage` 与 `BbsActionController#delete` 的管理员分支例外，只认主站键并回退读取。
`templates/bbs/*.html` 只能经 `/BBS/*` 渲染，静态目录下只有 `static/BBS/login.html` 一个文件（纯跳转页）。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/BBS/login` | GET / POST | 论坛入口：主站会话直通、BBS 账号表单登录、未登录提示三个分支 | 主站各页顶部导航“论坛”：`static/student/Course_list.html`、`static/student/Course_main.html`、`static/student/Course_Homework_detail.html`、`static/student/Course_TeacherInfo_detail.html`、`static/teacher/teacher-center.html`、`static/teacher/course.html`、`static/teacher/homework.html`、`static/teacher/class.html`、`static/teacher/check.html`、`static/teacher/check2.html`、`static/common/messageManagement/message_manage.html`、`static/common/infoModify/student_info_modify.html`、`teacher_info_modify.html`、`ta_info_modify.html` 中的 `../BBS/login` 链接；`static/BBS/login.html` 的 `meta refresh` 与“立即前往登录”按钮。POST 分支无站内表单（见说明 3） | `BbsLoginController#login`：①主站分支读 `userType`/`userName`/`userID`，按身份 `teacher.tid`、`student_info.sid`、`ta_info.taid` 查姓名；②表单分支只支持 `teacher`/`student`，`select * from 表 where username=? and password=?` 明文比对；③未登录/身份不匹配 | teacher、student、student_info、ta_info；写 HttpSession `id`/`name`/`identity`（表单分支另回填 `userID`/`userName`/`userType`） | 成功：`<script>window.location.href='index';</script>` → `/BBS/index`；表单账号密码不匹配：`alert('用户名或密码不正确！')` → `../common/login.html`；身份非 teacher/student：`alert('密码或者账号不正确！')` → `login.html`（相对 `/BBS/`，即 `/BBS/login.html` 跳转页）；未登录：`alert('请先登录')` → `../common/login.html` |
| `/BBS/index` | GET | 论坛首页：学生按所在小组+所选课程、教师按所授课程分板块展示帖子 | 登录成功后的 `index` 跳转；`post`/`delete` 处理完回跳；`templates/bbs/index.html` 的“论坛首页”导航与面包屑；`detail.html`、`myposts.html`、`myreply.html` 面包屑“课程论坛”；`static/BBS/login.html` 跳转链路的终点 | `BbsPageController#index`：学生查 `study_group`+`attend`、`course`+`class`，教师查 `course`+`class`；再查两类帖子（`frozon=0`，`order by post_date DESC`），按 gid/coid 分组为 `groupSections`/`hwSections`，并标 `canDelete`、拼 `href` | study_group、attend、course、class、group_post、homework_post | 模板 `bbs/index`（model：`id`、`name`、`identity`、`groups`、`courses`、`groupSections`、`hwSections`）；未登录 → `alert('请先登录')` + `../common/login.html` |
| `/BBS/detail` | GET | 帖子详情：小组帖/作业帖正文 + 楼层分页（每页 5 条）+ 楼中楼引用 | `templates/bbs/index.html` 帖子标题与“查看细节”（`type=group&post_id=&gid=`，教师链接多带 `coid`；作业帖 `type=homework&post_id=&coid=`）；`myposts.html` 与 `myreply.html` 的“查看详情”；`myreply.html` 删除回复后回到本页 | `BbsPageController#detail`：`type=group` 查 `group_post where frozon=0 and post_id=?` + `study_group.gname`；`type=homework` 查 `homework_post where post_id=?`（无 frozon 过滤）+ `course.coname` + 一条未使用的 `teacher.name`；楼层走 `queryFloors()`（`count(*)` + `order by ref_count limit ?,?`，`utype` T/S → 教师/学生，按 `ref_fid` 拼 `quoteLine`） | group_post、homework_post、group_post_floor、homework_post_floor、study_group、course、teacher | 模板 `bbs/detail`（model：`type`、`postId`、`title`、`content`、`postUname`、`postDate`、`hotness`、`gname`、`coname`、`canDelete`、`floors`）；未登录 → `alert('请先登录')` + `login.html` |
| `/BBS/myposts` | GET | 我的发表：学生自己的小组帖按日期分组，教师自己的作业帖按课程分组 | `templates/bbs/index.html` 顶部“帖子管理 → 我的发表”；`myposts.html` 自身导航高亮 | `BbsPageController#myposts`：学生查 `group_post where sid=? and frozon=0 order by post_date DESC`，`group_post natural join class natural join course` 取 gname/coname；教师查 `homework_post where tid=? and frozon=0 order by coid ASC, post_date DESC`，`class natural join course` 取 coname；预计算 `showHeader`/`header` 分组标记 | group_post、homework_post、study_group、class、course | 模板 `bbs/myposts`（model：`identity`、`posts`：`title`/`content`/`postDateStr`/`courseName`/`groupName`/`hotness`/`showHeader`/`header`）；未登录 → `alert('请先登录')` + `../common/login.html` |
| `/BBS/myreply` | GET | 我的回复：我在两类楼层表里的回复 + 对应原帖内容 | `templates/bbs/index.html` 顶部“帖子管理 → 我的回复”；`myreply.html` 自身导航高亮 | `BbsPageController#myreply`：学生 `idtype=sid`、教师 `idtype=tid`；以 `(select * from group_post_floor where idtype=?)`、`(select * from homework_post_floor where idtype=?)` 为主表联 `group_post`/`homework_post`，过滤原帖 `frozon=0`，`order by F.post_date DESC` | group_post_floor、homework_post_floor、group_post、homework_post | 模板 `bbs/myreply`（model：`groupRows`、`hwRows`：`post_id`/`post_title`/`post_sname` 或 `post_tname`/`post_date`/`post_content`/`floor_id`/`floor_date`/`floor_content`）；未登录 → `alert('请先登录')` + `../common/login.html` |
| `/BBS/manage` | GET | 管理员论坛管理：全部未冻结帖子列表 + 删除入口 | `templates/admin/admin_main.html` 功能卡“论坛管理”、`templates/admin/fragments.html` 侧栏、`templates/home/ManagePassbyMsg.html` 顶部导航、`templates/bbs/manage.html` 自身导航 | `BbsPageController#manage`：校验主站会话 `userType`/`userName`/`userID` 且 `userType='admin'`；`select * from group_post WHERE frozon=0`、`select * from homework_post WHERE frozon=0` | group_post、homework_post | 模板 `bbs/manage`（model：`rowsGroup`、`rowsHomework`）；校验失败 → `alert('管理员请先登录')` + `../admin/admin_login` |
| `/BBS/post` | POST | 发帖：学生写小组帖、教师写作业帖 | `templates/bbs/index.html` 发帖弹窗表单 `#send_post`（底部“发表”按钮 `#send_btn` 触发 submit），字段 `id`、`identity`、`select_group`（学生）或 `select_course`（教师）、`title`、`content` | `BbsActionController#post`：未登录（无 `id`/`name`/`identity`）直接提示；学生按 `gname` 反查 `study_group.gid` 后 `insert into group_post`；教师按 `coname` 反查 `course.coid` 后 `insert into homework_post`；姓名分别取 `student_info`、`teacher` | group_post、study_group、student_info、homework_post、course、teacher | `alert('发表成功')` + `window.location.href='index'`；未登录 `alert('请先登录')` → `../common/login.html`；无小组/无课程 `alert('发表失败：请先在小组管理中创建或加入小组' / '发表失败：请先选择课程')` + `history.go(-1)`；异常 `alert('发表失败')` + `history.go(-1)` |
| `/BBS/reply` | POST | 回帖：写楼层表并把原帖热度 +1（支持 `ref_fid` 楼中楼） | `templates/bbs/detail.html` 回复弹窗 `#submit_button`（JS 动态拼 `reply_text`/`post_id`/`post_type`，`ref_fid` 来自楼层“回复此楼” `.btn-quote`）；弹窗内 `form[action=reply]` 为同名字段兜底 | `BbsActionController#reply`：按身份映射 `idType`（sid/tid）与 `uType`（S/T），按 `post_type` 选楼层表与原帖表；校验 `ref_fid` 属于本帖后 `insert into 楼层表(post_id,utype,name,idType,post_date,content,ref_fid)`，再 `update 原帖 set hotness=hotness+1` | group_post_floor、group_post、homework_post_floor、homework_post | 成功 `alert('回复成功~')` + `history.go(-1)`；热度更新失败 `alert('系统有一点小问题，但是回复成功了')` + `history.go(-1)`；未登录 `alert('请先登录')` → `../common/login.html`；身份非学生/教师或 `post_type` 非 group/homework、插入异常 `alert('回复失败！')` + `history.go(-1)` |
| `/BBS/delete` | GET | 删除帖子（软删除 `frozon=1`）或删除回复（物理删除楼层） | `templates/bbs/index.html` 帖子行“删除”（`delType=post&entry=group` 或 `homework&id=&back=index`）；`detail.html` “删除帖子”（`entry` 随 `type`）；`myposts.html` 帖子卡“删除”（`back=myposts`）；`myreply.html` “删除”（`delType=reply&entry=group` 或 `homework&id=floor_id&back=myreply`）；`manage.html` 行内“删除”（`back=/BBS/manage`） | `BbsActionController#delete`：BBS 键缺失时回退主站 `userID`/`userType`；`delType=post` → `deletePost()`（学生仅本人组帖；教师按 `class.tid` 校验课程归属；管理员 `select * from admin` 后按 entry 软删除）；`delType=reply` → `deleteReply()`（学生/教师校验本人 sid/tid；管理员直接删）；返回地址由 `backUrl()` 补 `_r` 时间戳防缓存 | group_post、homework_post、group_post_floor、homework_post_floor、class、attend、admin | `alert('删除帖子成功'/'删除帖子失败')`、`alert('删除回复成功'/'删除回复失败')` + JS 跳 `back` 页（默认 `index`，附 `_r=`）；未登录 `alert('请先登录')` → `../common/login.html`；`delType` 不匹配时输出空脚本 |
| `/BBS/returnCenter` | GET | 按身份 302 回个人中心 | `templates/bbs/index.html`、`detail.html`、`myposts.html`、`myreply.html` 导航“返回个人中心” | `BbsActionController#returnCenter`：读 BBS 会话 `id`/`identity`/`name`，学生 → 学生课程页，教师与 TA → 教师中心 | 无（仅读 HttpSession） | 302 → `/student/Course_list.html`（student）、`/teacher/teacher-center.html`（teacher、TA）；未登录 302 → `/common/login/login.html`；其他身份输出空脚本 |

### 说明（发现但未改的代码问题）

1. **明文密码**：`BbsLoginController#login` 表单分支用 `password=?` 直接比对 `teacher`/`student` 表明文口令
   （沿用原有行为），且论坛独立登录后会把 `userType` 回填主站会话，等于绕过主站登录。站内无登录表单，
   该分支目前只能由外部构造 POST 触发。
2. **`/BBS/login` 没有登录页**：原 `BBS/login` 会渲染用户名/密码/身份表单，迁移后只保留处理逻辑；
   `static/BBS/login.html` 是纯跳转页，所以“BBS 独立登录”在站内实际不可达（只能靠地址栏或外部表单 POST）。
3. **详情页作业帖不过滤 `frozon`**：`detail()` 的 `type=homework` 查询是 `select * from homework_post where post_id=?`
   （与原有行为一致），管理员删除（`frozon=1`）后的作业帖仍能用直链打开；小组帖则会显示空页。
   同时 `myreply()` 联表过滤了 `frozon=0`，已删帖的回复不会出现在“我的回复”里。
4. **楼层分页没有翻页入口**：`queryFloors()` 执行了 `count(*)` 但结果丢弃，`templates/bbs/detail.html`
   也没有上一页/下一页链接，回复超过 5 条时只能手工在地址栏改 `page`；`page` 无上限校验。
5. **删除按钮与后端权限不一致**：`index()`/`detail()` 对教师把 `canDelete` 一律置 `true`
   （`index()` 里小组帖教师恒定 `true`、`detail()` 里作业帖教师恒定 `true`），但 `deletePost()`
   还要校验课程归属（`class.tid`），非本课程的帖子会先显示“删除”再提示“删除帖子失败”。
   反之，`deletePost()` 对教师允许删除本课程下他人发表的小组帖/作业帖，比原有规则（只删本人帖）更宽。
6. **助教无回复/发帖通道**：`reply()` 只识别 `student`/`teacher`，`identity='TA'` 直接返回
   `alert('回复失败！')`；`index()` 对 TA 不组装任何板块 → 首页“暂无帖子”。
   `ta_permission.p_BBS_reply`（论坛回复权限）在整个 BBS 模块中从未被校验。
7. **发帖人取自表单而非会话**：`post()` 用 POST 的 `id`/`identity`（弹窗隐藏域）决定写谁的名字与 `sid`/`tid`，
   可被篡改；`group_post.gid`、`homework_post.coid` 又按小组名/课程名反查（同名取第一条）。
8. **管理员删除不校验管理员存在**：`deletePost()`/`deleteReply()` 只执行 `select * from admin where aid=?`
   而不检查结果行（原有行为），`userType='admin'` 即视为有删除权。
9. **`manage` 列表不分页**：`select * from group_post WHERE frozon=0` 全表返回，帖子多时页面会很长。
10. **`index()` 教师小组帖可见性依赖 `attend`**：SQL 用 `attend.sid=group_post.sid and attend.gid=group_post.gid`
    且 `attend.clid` 必须落在自己任课的 `class` 中，学生退组/换班后旧帖对教师不可见（原有逻辑）。