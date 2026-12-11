# SETA 教学辅助系统 · 接口全景图（从哪来 → 到哪去）

> 本文档按模块列出项目全部 HTTP 接口，回答三个问题：
> **① 从哪个页面/JS 来？ ② 后端哪个类/方法处理？ ③ 读写哪些表、返回或跳转到哪里？**
>
> 对应的源码注释规范见 [COMMENTING_GUIDE.md](COMMENTING_GUIDE.md)。
> 每个模块的源码里，类头有「接口链路总览」，每个 `@GetMapping/@PostMapping`
> 上方有 2~4 行 `// 链路：...` 注释，可与本文档对照阅读。

## 目录

1. 公共：登录 / 注册 / 找回密码
2. 公共：个人资料 / 私信 / 返回主页
3. 学生端
4. 教师端
5. 管理端：登录 / 首页 / 课程 / 个人信息
6. 管理端：教师 / 学生
7. 课程公共功能 / 游客门户
8. 论坛 BBS
9. 课表 / 量规
10. 全局脚本 / 配置 / SQL / 启动

## 阅读约定

- **来处**：浏览器实际加载的页面或脚本，例如
  `static/student/Course_list.html` 的 `$.ajax`、表单 `action`、`<a href>`、
  或控制器 302/JS 跳转。
- **后端**：`类名#方法名`，可直接在源码里搜索。
- **数据表**：该方法主要读写的表；复杂 SQL 只列主表。
- **返回/跳转**：JSON 键名、Thymeleaf 模板名、302 目标或 `alert` 后跳转的页面。
- 接口 URL 统一使用无扩展名路径（由 Spring Controller 映射），不是静态文件。

---

## 1. 公共：登录 / 注册 / 找回密码

后端：`com.seta.common.LoginController`、`RegisterController`、`PasswordModifyController`、`LogoutController`、`VerifyCodeService`
前端：`static/common/login/login.html`、`static/common/register/register.html`、`static/common/passwordModify/find_pwd.html`、`static/common/login.html`（跳转页）、`static/index.html`（首页登录卡）

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/common/login/login` | POST | 按身份校验用户名密码并写登录态 | `static/common/login/login.html` 的 `#login` 点击（ajax url `login`）；`static/index.html` 的 `lgn_btn()`（`postJSON("common/login/login")`） | `LoginController#login`，按 `group` 分支查三张登录表并明文比对密码，写 session `userID/userName/userType`（助教写 `"TA"`） | `teacher`、`student`、`ta_assist` | JSON `code=200`（登录成功）/`1`（密码错）/`2`（无此账号）；前端按身份跳 `../../student/Course_list.html` 或 `../../teacher/teacher-center.html` |
| `/common/register/status` | GET | 查询是否开放学生自主注册 | 无直接前端入口：当前 `register.html` 未调用，保留给前端判断注册入口是否展示 | `RegisterController#status`，读配置项 `seta.register.enabled`（默认 false） | 无 | JSON `{"code":0,"message":"ok","body":{"enabled":bool,"message":".."}}` |
| `/common/register/verify_username` | POST | 校验用户名是否存在（注册第一步） | `static/common/register/register.html` 的 `#username` 输入事件 → `verifyUsername()` | `RegisterController#verifyUsername`，查 `student`，命中后写 session `sid` | `student` | JSON `code=200`「用户名合法。」/`code=1`「不存在该用户名。」→ 页面写 `#usernameResult` |
| `/common/register/send_message` | POST | 生成短信验证码并保存 | `register.html` 的「发送短信验证码」`#sendMessage` → `sendMessage()` | `RegisterController#sendMessage` → `VerifyCodeService#sendSmsCode`（6 位随机码 `log.info` 输出，写 session `phone/phoneCode`） | 无 | JSON `{"code":200,"message":"发送成功。"}`；页面启动 120 秒倒计时 |
| `/common/register/verify_phone` | POST | 校验短信验证码 | `register.html` 的 `#phoneCode` 输入事件 → `verifyPhone()` | `RegisterController#verifyPhone` → `VerifyCodeService#checkSmsCode`（与 session `phoneCode` 比对） | 无 | JSON `code=200`「验证成功。」/`code=1`「验证失败。」→ 页面 `#phoneResult` 与 `phone_en` 标记 |
| `/common/register/send_mail` | POST | 保存邮件验证码（验证码由前端本地生成） | `register.html` 的「发送验证邮件」`#sendMail` → `sendMail()`，提交 `subject/body/mail` | `RegisterController#sendMail` → `VerifyCodeService#sendMailCode`（写 session `mail/mailCode`，`log.info` 输出） | 无 | JSON `{"code":200,"message":"发送成功。"}`；页面启动 120 秒倒计时 |
| `/common/register/verify_mail` | POST | 校验邮件验证码 | `register.html` 的 `#mailCode` 输入事件 → `verifyMail()` | `RegisterController#verifyMail` → `VerifyCodeService#checkMailCode`（与 session `mailCode` 比对） | 无 | JSON `code=200`「验证成功。」/`code=1`「验证失败。」→ 页面 `#mailResult` 与 `mail_en` 标记 |
| `/common/register/register` | POST | 学生自主注册，写档案并置验证标记 | `register.html` 的「提交注册」`#submitInfo` → `submitInfo()` | `RegisterController#register`：写 `student_info`（INSERT 7 列），更新 `student.password`（MD5）、`verified_email=1`、`verified_phone=1`；`sid` 取 session | `student_info`、`student` | JSON `code=200`「注册成功。」→ 页面 alert 后跳 `../login/login.html`；`code=403`（自主注册已关闭）/`code=1`「注册失败」→ 仅 alert「注册失败！」 |
| `/common/passwordModify/find_mail` | POST | 找回密码-按用户名取绑定邮箱 | `static/common/passwordModify/find_pwd.html` 邮箱 tab 的 `#username_2` 输入、`#group_2` 切换 → `verify_mail()` | `PasswordModifyController#findMail`：查 `teacher.email` / `student_info.email`（学生需 `verified_phone`+`verified_email` 均为 1）/ `ta_info.email`，记 session `passwordReset*` | `teacher`、`student`、`student_info`、`ta_assist`、`ta_info` | JSON `{"code":200,"message":"合法用户名","mail":".."}` / `code=1`（不存在该用户名 / 未认证用户 / 未绑定邮箱）；页面存 `mail` 变量 |
| `/common/passwordModify/find_phone` | POST | 找回密码-按用户名取绑定手机号 | `find_pwd.html` 手机 tab 的 `#username_1` 输入、`#group_1` 切换 → `verify_phone()` | `PasswordModifyController#findPhone`：查 `teacher.phone` / `student_info.phone`（学生同上需双验证）/ `ta_info.phone`，记 session `passwordReset*` | `teacher`、`student`、`student_info`、`ta_assist`、`ta_info` | JSON `{"code":200,"message":"合法用户名","phone":".."}` / `code=1`；页面存 `phone` 变量 |
| `/common/passwordModify/send_message` | POST | 找回密码-发送短信验证码 | `find_pwd.html` 手机 tab「发送验证码」`#sendMessage` 的匿名 `$.ajax("send_message")` | `PasswordModifyController#sendMessage`：先用 session 待找回手机号做 `pendingMatches`，再 `VerifyCodeService#sendSmsCode` | 无 | JSON `code=200`「发送成功。」/`code=1`「请先确认需要找回密码的账号。」；页面仅按 HTTP 成功启动倒计时 |
| `/common/passwordModify/send_mail` | POST | 找回密码-发送邮件验证码 | `find_pwd.html` 邮箱 tab「发送验证码」`#sendMail` 的 `$.ajax("send_mail")`，提交 `subject/body/mail` | `PasswordModifyController#sendMail`：`pendingMatches` 校验待找回邮箱后生成本地 6 位码，`VerifyCodeService#sendMailCode` 写 session `mail/mailCode` | 无 | JSON `code=200`「发送成功。」/`code=1`「请先确认需要找回密码的账号。」 |
| `/common/passwordModify/verified_phone` | POST | 手机验证码校验通过后置“已验证” | `find_pwd.html` 手机 tab「确定」`#submit_1` → `phone_submit()`（url 无扩展名，提交 `{phone,code}`） | `PasswordModifyController#verifiedPhone`：`VerifyCodeService#checkSmsCode` + `markVerified`（session `passwordResetVerified=true`） | 无 | JSON `code=200` → 页面清空 `#phonePanel` 并注入新密码表单（`#password_1`/`#password_again_1`/`#reset_1`）；否则 alert「您输入的验证码有误！」 |
| `/common/passwordModify/verified_mail` | POST | 邮箱验证码校验通过后置“已验证” | `find_pwd.html` 邮箱 tab「确定」`#submit_2` → `mail_submit()`（提交 `{mail,code}`） | `PasswordModifyController#verifiedMail`：`VerifyCodeService#checkMailCode` + `markVerified` | 无 | JSON `code=200` → 页面清空 `#mailPanel` 并注入新密码表单（`#password_2`/`#password_again_2`/`#reset_2`）；否则 alert「您输入的验证码有误！」 |
| `/common/passwordModify/verify_phone` | POST | 短信验证码校验（兼容保留） | 无直接前端入口：`find_pwd.html` 当前未调用（页面走 `verified_phone`），供短信校验链路复用 | `PasswordModifyController#verifyPhone` → `VerifyCodeService#checkSmsCode` | 无 | JSON `code=200`「验证成功。」/`code=1`「验证失败。」 |
| `/common/passwordModify/verify_mail` | POST | 邮件验证码校验（兼容保留） | 无直接前端入口：`find_pwd.html` 当前未调用（页面走 `verified_mail`） | `PasswordModifyController#verifyMail` → `VerifyCodeService#checkMailCode` | 无 | JSON `code=200`「验证成功。」/`code=1`「验证失败。」 |
| `/common/passwordModify/reset_pwd` | POST | 重置登录密码 | `find_pwd.html` 注入表单的「确定」`#reset_1`（`phone_reset()`）/ `#reset_2`（`mail_reset()`） | `PasswordModifyController#resetPwd`：先校验 session `passwordResetVerified/Username/Group`，再 `UPDATE teacher/student/ta_assist SET password=?`（明文存储），最后 `clearReset` | `teacher`、`student`、`ta_assist` | JSON `code=200`「修改成功。」/`code=1`「修改失败。」「请先完成身份验证。」；页面 alert 后跳 `../login/login.html` |
| `/logout/logout` | GET | 退出登录，清会话后回首页 | 各页面导航栏「登出」链接 `<a href="../logout/logout">`：`static/student/Course_list.html`、`static/student/Course_main.html`、`static/teacher/teacher-center.html`、`static/timetable.html`、`static/common/infoModify/*.html`、`templates/bbs/*.html` 等 | `LogoutController#logout` → `clearSession` 移除 `userID/userType/uesrName/userName` | 无 | 302 重定向 `/`（站点首页 `static/index.html`） |
| `/css/logout` | GET | 与 `/logout/logout` 等价的兼容登出入口 | 无直接前端入口：原 `css/logout` 副本入口，供仍在用旧路径的历史链接 | `LogoutController#logoutFromCssDir` → `clearSession` | 无 | 302 重定向 `/`（站点首页） |

### 说明

- `VerifyCodeService` 不暴露 HTTP端点，全部由 `RegisterController`、`InfoModifyController`、`PasswordModifyController` 的 `send_message/verify_phone/send_mail/verify_mail` 转调；验证码只存 `HttpSession`（键 `phone/phoneCode/mail/mailCode`），发送动作改为 `log.info` 输出，短信/邮件由日志模拟发送。
- 登录态键：`userID`、`userName`、`userType`（`teacher` / `student` / `TA`）；`HomeRedirectController#home` 依据 `userType` 决定 `/home` 的跳转落点。
- 本模块所有前端调用均为**相对路径**，因此依赖页面所在目录：登录页在 `/common/login/`、注册页在 `/common/register/`、找回密码页在 `/common/passwordModify/`。

---

## 2. 公共：个人资料 / 私信 / 返回主页

> 页面目录 `src/main/resources/static/common/infoModify/`、`static/common/messageManagement/`；
> 控制器 `com.seta.common.InfoModifyController`、`MessageManagementController`、`HomeRedirectController`。
> 资料类端点按 `session("userID")` + `session("userType")`（student/teacher/TA）取本人记录；
> 私信类端点按 `session("userID")` 过滤收发件，消息人类型 0=学生 1=教师 2=助教。
> 三张资料表主键各自独立（sid/tid/taid），因此同号不同角色必须靠 userType 区分。
> 资料页的 `send_message` / `verify_phone` / `send_mail` / `verify_mail` 统一走
> `VerifyCodeService`：验证码写 session，发送动作只打日志（不连网易云信 / 163 SMTP）。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/common/infoModify/get_student_info` | POST | 读取当前学生资料（个人中心回填） | `common/infoModify/student_info_modify.html` 的 `$(document).ready`（打开页面即调用，空 JSON 体） | `InfoModifyController#getStudentInfo`（`session.userType` 必须为 `student`） | 读 `student`（username）、`student_info`（name/gender/college/major/phone/email） | JSON `{code:200,username,name,college,major,phone,mail}` → 表单回填；无学生行 `{code:1,message:"用户ID错误。"}`；无资料行 `{code:1,message:"不存在该用户名。"}` |
| `/common/infoModify/get_teacher_info` | POST | 读取当前教师资料（含职称/学历/研究方向/5 段长文本） | `student_info_modify.html` 的教师版：`teacher_info_modify.html` 的 `$(document).ready` | `InfoModifyController#getTeacherInfo`（`userType` 必须为 `teacher`） | 读 `teacher` 16 列（含 past_evaluation/desc_achive/desc_teach_type/desc_publish/desc_honor/desc_more） | JSON `{code:200,username,name,gender,college,department,phone,mail,position,education,direction,evalution,achive,teach_type,publish,honor,more}`（`evalution` 为原文件拼写，前端读同名键可用）；无行 `{code:1,message:"不存在该用户名。"}` |
| `/common/infoModify/get_ta_info` | POST | 读取当前助教资料 | `ta_info_modify.html` 的 `$(document).ready`（`teacher-center.html` 识别 TA 后把“个人中心”指向本页） | `InfoModifyController#getTaInfo`（`userType` 必须为 `TA`） | 读 `ta_assist`（username）、`ta_info`（name/gender/college/major/phone/email，条件 `taid`） | JSON `{code:200,username,name,college,major,phone,mail}` → 表单回填；无行 `{code:1,message:"不存在该用户名。"}` |
| `/common/infoModify/student_info_modify` | POST | 保存学生资料 | `student_info_modify.html` 底部“确认修改”按钮 `#submitInfo` → `submitInfo()`（前端先校验姓名/学院/专业、手机验证码、邮箱验证码） | `InfoModifyController#studentInfoModify`（`userType=student`，`sid=session.userID`，`gender: male→'M' 否则 'F'`） | 写 `student_info`（name/gender/college/major/phone/email，`WHERE sid`）；`username` 前端传但不使用 | JSON `{code:200,message:"修改成功。"}` → 页面 alert 后跳 `../../student/Course_list.html`；异常 `{code:1,message:"修改失败"}`（无句号） |
| `/common/infoModify/teacher_info_modify` | POST | 保存教师资料 | `teacher_info_modify.html` 底部“确认修改”按钮 `#submitInfo` → `submitInfo()`（手机/邮箱 cookie 校验在本页被注释，仅校验姓名等必填） | `InfoModifyController#teacherInfoModify`（`userType=teacher`，`tid=session.userID`；写库逻辑已恢复） | 写 `teacher`（name/gender/college/department/phone/email/position/education/direction/past_evaluation/desc_achive/desc_teach_type/desc_publish/desc_honor/desc_more，`WHERE tid`） | JSON `{code:200,message:"修改成功。"}` → alert 后跳 `../../teacher/teacher-center.html`；影响行数≠1 或异常返回 `{code:1,message:"修改失败。"}` |
| `/common/infoModify/ta_info_modify` | POST | 保存助教资料 | `ta_info_modify.html` 底部“确认修改”按钮 `#submitInfo` → `submitInfo()` | `InfoModifyController#taInfoModify`（`userType=TA`，`taid=session.userID`） | 写 `ta_info`（name/gender/college/major/phone/email，`WHERE taid`）；`username` 传了但 SQL 不用 | JSON `{code:200,message:"修改成功。"}` → alert 后跳 `../../teacher/teacher-center.html`；异常 `{code:1,message:"修改失败"}` |
| `/common/infoModify/verify_username` | POST | 校验用户名是否存在（仅提示） | 三页 `infoModify` 的 `#username` 输入框 `input propertychange` → `verifyUsername()`（学生/助教版页面加载后会 `disabled`，实际只在未回填时触发） | `InfoModifyController#verifyUsername`（无角色校验，固定查 `student`；命中则写 `session("sid")`） | 读 `student`（username/password） | JSON `{code:200,message:"用户名合法。"}` → 页面绿字“合法用户名”/`{code:1,message:"不存在该用户名。"}` → 红字提示；不阻断保存 |
| `/common/infoModify/send_message` | POST | 发送短信验证码（本地模拟） | 三页 `infoModify` 换绑手机时点“发送短信验证码” `#sendMessage` → `sendMessage()` | `InfoModifyController#sendMessage` → `VerifyCodeService#sendSmsCode`（生成 6 位码写 session，`log.info` 输出） | 无（session 键 `phone`/`phoneCode`，不写数据库） | JSON `{code:200,message:"发送成功。"}` → 按钮禁用并开始 120 秒倒计时 |
| `/common/infoModify/verify_phone` | POST | 校验短信验证码 | 三页 `infoModify` 的 `#phoneCode` 输入 ≥4 位后 → `verifyPhone()`（JSON 同时带 phone，服务端只取 phoneCode） | `InfoModifyController#verifyPhone` → `VerifyCodeService#checkSmsCode`（比对 session `phoneCode`） | 无（session 比对） | JSON `{code:200,message:"验证成功。"}` → 页面 `phone_en=true`、绿字“验证成功”；失败 `{code:1,message:"验证失败。"}` → 红字，且 `submitInfo()` 拒绝提交 |
| `/common/infoModify/send_mail` | POST | 发送邮箱验证码（本地模拟） | 三页 `infoModify` 换绑邮箱时点“发送验证邮件” `#sendMail` → `sendMail()`（前端随机生成 6 位码作为 `body`，主题写死“包头师范学院软件工程课程网站邮件验证”） | `InfoModifyController#sendMail` → `VerifyCodeService#sendMailCode`（`body`→session `mailCode`，`mail`→session `mail`，打日志） | 无（session 键 `mail`/`mailCode`） | JSON `{code:200,message:"发送成功。"}` → 按钮禁用并开始倒计时 |
| `/common/infoModify/verify_mail` | POST | 校验邮箱验证码 | 三页 `infoModify` 的 `#mailCode` 输入 6 位后 → `verifyMail()` | `InfoModifyController#verifyMail` → `VerifyCodeService#checkMailCode`（比对 session `mailCode`） | 无（session 比对） | JSON `{code:200,message:"验证成功。"}` → `mail_en=true`、绿字提示；失败 `{code:1,message:"验证失败。"}` → 红字并阻止提交 |
| `/common/messageManagement/find_message` | POST | 私信列表（收件箱 / 已发送） | `message_manage.html` 打开页面 `refreshList()`、切换 `#receivedSection`/`#sendedSection`、发送或删除后刷新 | `MessageManagementController#findMessage`（`type=send` 查 `fromid`，否则查 `toid`；逐条按对方类型查姓名） | 读 `message`（mid/toid/totype/mdate/title/ifread 或 fromid/fromtype）；姓名查 `student_info`/`teacher`/`ta_info` | 裸 JSON 数组 `[{mid,number,name,title,date,ifread}]` → 渲染 `#receiveTable`/`#sendTable`（未读行加 `.warning`）；`fromid` 为 NULL 的系统提醒 `name="系统通知"`；未登录返回 `[]` |
| `/common/messageManagement/display_message` | POST | 查看单条私信详情 | `message_manage.html` 行内“查看” → `checkMessage(mid,type)` 填充 `#msg-view-*` 弹窗；`check_message.html?mid=&type=` 打开时 `$(document).ready` 调用 | `MessageManagementController#displayMessage`（receive 方向 `UPDATE message SET ifread=1`；按 tftype 查对方 name 与 username） | 读/写 `message`；读 `student_info`/`teacher`/`ta_info`（姓名）、`student`/`teacher`/`ta_assist`（账号） | JSON `{mid,content,name,title,date,tfid,tftype,username}`；`name` 取不到（fromid=NULL）为“系统通知”；`mid` 不存在时返回空响应体 |
| `/common/messageManagement/delete_message` | POST | 删除私信 | `message_manage.html` 行内“删除” → `addDeleteEvent` → `deleteMessage(mid)`（响应被忽略，直接刷新列表）；`check_message.html` 的 `#delete` → 成功后 `window.close()` | `MessageManagementController#deleteMessage`（`DELETE FROM message WHERE mid=?`，不校验归属人） | 删 `message`（mid） | JSON `{code:200,message:"删除成功。"}`；异常 `{code:1,message:"删除失败。"}`；`check_message.html` 里 alert 后关闭窗口 |
| `/common/messageManagement/forward_message` | POST | 发送私信（新发 / 回复 / 转发） | `forward_message.html` 的“发送”按钮 `#send` → `forward_message()`（`action=response` 时 `fid=原 mid`，否则 `fid=-1`）；`message_manage.html` 发信弹窗“发送” → `msg_send_btn()`（`fid` 恒 -1） | `MessageManagementController#forwardMessage`（按 `totype`+`touser` 查收件人 id；`fid=-1` 不写 `refer_mid`，否则写入作回复链） | 读 `student`/`teacher`/`ta_assist`（username→id）；写 `message`（fromid/toid/fromtype/totype/mdate/content/title/ifread=b'0'，回复时含 refer_mid） | JSON `{code:200,result:"发送成功！"}`（键名为 `result`）→ 页面 alert；未登录 `{code:1,result:"未登录。"}`；异常 `{code:1,result:"发送失败！"}` |
| `/common/messageManagement/search_name` | POST | 校验收件人并回显姓名 | `forward_message.html` 的 `#touser` 输入/`#totype` change → `checkToUser()`；`message_manage.html` 发信弹窗 `#touser` oninput、身份单选 onclick → `check_to_user()` | `MessageManagementController#searchName`（先查账号表得 id，再查资料表 name） | 读 `student`+`student_info` / `teacher` / `ta_assist`+`ta_info` | JSON `{code:200,name:"姓名"}` → 页面显示“消息将发送给…”并置 `to_en=true`；`{code:1,name:""}` → “无效收件人”，发送按钮被拦 |
| `/common/messageManagement/search_username` | POST | 按对方 id 反查用户名（回复时回填收件人） | `check_message.html` 点“回复” → 打开 `forward_message.html?action=response&toid=&tftype=` → `init()` 取 URL 参数后调用 | `MessageManagementController#searchUsername`（`totype` 0/1/2 选表） | 读 `student`（sid）/`teacher`（tid）/`ta_assist`（taid） | JSON `{code:200,username:"账号"}` → 回填 `#touser`；失败 `{code:1,username:"错误的用户id"}`（键名仍是 username）→ 页面 alert |
| `/home`（同时映射 `/home`） | GET | 按登录身份返回对应主页（各页“返回主页”按钮的统一落点） | 无直接页面入口：`static/js/seta-ui.js` 统一注入的“返回主页”按钮 `a.href='/home'`（各页左下角），也支持地址栏直接访问 `/home` | `HomeRedirectController#home`（`getSession(false)`，只读 `userType`/`username`/`identity`，不查库） | 无（仅 session） | 302 跳转：`admin` 且有 username → `/admin/admin_main`；`teacher`/`TA` → `/teacher/teacher-center.html`；`student` → `/student/Course_list.html`；仅 BBS 登录按 `identity` 兜底；其余（未登录/游客）→ `/index.html` |

---

## 3. 学生端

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

---

## 4. 教师端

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

---

## 5. 管理端：登录 / 首页 / 课程 / 个人信息

覆盖范围：`com/seta/admin` 下 `AdminLoginPage`、`AdminMainController`、`AdminCourseController`
（共 19 个映射方法、20 个 URL 路径），以及被复用的 `AdminPageUtil`、`AdminExcelImportService`。
模板：`templates/admin/` 下 index、admin_main、admin_course、admin_course_detail、
admin_course_modify、admin_course_student_insert、admin_info、admin_info_modify、
admin_info_password、fragments。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/admin/index`（别名 `/admin/index`） | GET | 管理端登录页渲染 | 门户首页 `static/index.html` 的「管理员登录」链接；各管理页登录态失效的 302；`fragments.html` 登出后的 302 | `AdminLoginPage#index` → `templates/admin/index.html` | 无 | HTML 模板 `admin/index`（登录表单，post 到 `admin_login`） |
| `/admin/admin_login` | POST | 管理员登录校验（admin 表明文密码） | `templates/admin/index.html` 的 `<form method="post" action="admin_login">`（`username`/`password`） | `AdminLoginPage#login` → 查 admin 表 → 写 session（userType/username/userName/userID） | admin | 成功 302 `/admin/admin_main`；失败 `alert('Wrong username or password! Re-login, please!')` + `window.location.href='index'`；异常 `alert('Error!')` 同上 |
| `/admin/admin_logout` | GET | 管理员登出（仅清 username/userName） | 管理端导航片段 `templates/admin/fragments.html` 的「登出」链接，所有引用该片段的管理页 | `AdminLoginPage#logout` → 移除 session 的 username、userName（userID/userType 保留） | 无 | 302 `/admin/index` |
| `/admin/admin_main` | GET | 管理端首页/概览渲染 | 登录成功的 302；`fragments.html` 品牌链接；各管理页面包屑「管理后台」 | `AdminMainController#main` → 登录校验 `AdminPageUtil#logged` → `templates/admin/admin_main.html` | 无 | HTML 模板 `admin/admin_main`；未登录 302 `/admin/index` |
| `/admin/admin_info` | GET | 个人信息页，列出**全部**管理员账号 | `admin_main.html` 快捷入口「个人信息管理」；`fragments.html` 下拉「查看个人信息」；`admin_info_modify1`/`admin_info_password1` 成功后的跳转 | `AdminMainController#info` → `select aid,username,name,phone,email from admin` → model 键 `admins` | admin | HTML 模板 `admin/admin_info`（账号表格）；未登录 302 `/admin/index` |
| `/admin/admin_info_modify` | GET | 修改个人信息表单页 | `admin_info.html` 工具条「修改个人信息」按钮、表格每行操作列；`fragments.html` 下拉项 | `AdminMainController#infoModify` → 仅登录校验 | 无 | HTML 模板 `admin/admin_info_modify`；未登录 302 `/admin/index` |
| `/admin/admin_info_modify1` | POST | 保存管理员姓名/电话/邮箱 | `admin_info_modify.html` 的 `<form method="post" action="admin_info_modify1">`（`name`/`phone`/`email`） | `AdminMainController#infoModify1` → `update admin set name,phone,email where username=session.username` | admin | 成功 `alert('修改成功')` → `admin_info`；异常 `alert('Error!')` → `admin_info_modify` |
| `/admin/admin_info_password` | GET | 修改密码表单页 | `admin_info.html` 工具条「修改密码」按钮、表格每行操作列；`fragments.html` 下拉「修改密码」 | `AdminMainController#infoPassword` → 仅登录校验 | 无 | HTML 模板 `admin/admin_info_password`；未登录 302 `/admin/index` |
| `/admin/admin_info_password1` | POST | 修改管理员密码（旧密码校验 + 两次新密码比对） | `admin_info_password.html` 的 `<form method="post" action="admin_info_password1">`（`old_password`/`new_password1`/`new_password2`） | `AdminMainController#infoPassword1` → `select password from admin` 校验 → `update admin set password` | admin | 成功 `alert('修改成功')` → `admin_info`；账号缺失/旧密码错(`alert('旧密码错误')`)/新密码不一致(`alert('新密码不一致')`)/异常 → `admin_info_password` |
| `/admin/admin_course` | GET | 课程列表 + 添加课程表单 | `admin_main.html` 快捷入口「课程管理」；`fragments.html` 导航「课程管理」；各课程页面包屑；`admin_course_insert`/`admin_course_modify1`/`admin_course_delete` 完成后的跳转 | `AdminCourseController#courseList` → `select coid,coname,cocode,cotype,semster,college,credit,week_learn_time,weight from course` → model 键 `courses` | course | HTML 模板 `admin/admin_course`（课程表格）；未登录 302 `/admin/index` |
| `/admin/admin_course_insert` | POST | 新增课程（15 个字段全量插入） | `admin_course.html` 底部「添加课程」面板表单（`coname`/`textbook`/`cocode`/`cotype`/`semster`/`coname_en`/`college`/`credit`/`week_learn_time`/`weight`/`pre_learning`/`plan`/`background`/`assessment`/`project_info`） | `AdminCourseController#courseInsert` → `insert into course (...)`，coid 传 null 由库自增 | course | 成功 `alert('添加课程成功')` → `admin_course`；异常 `alert('Error!')` → `admin_course` |
| `/admin/admin_course_detail` | GET | 课程详情：开课班级列表 + 课程信息 + 添加班级表单；同时写 session.coid | `admin_course.html` 行内「详情」；`classInsert`/`classDelete`/`studentInsert1` 的回跳 | `AdminCourseController#courseDetail` → 班级 `select clid,coname,name,cltime,place,student_num from class natural join course join teacher`；课程信息 `select textbook,coname_en,pre_learning,plan,background,assessment,project_info from course` → model 键 `classes`/`detail`/`coid` | class、course、teacher | HTML 模板 `admin/admin_course_detail`；未登录 302 `/admin/index` |
| `/admin/admin_course_modify` | GET | 修改课程表单页（15 列下拉 + 新内容），写 session.coid | `admin_course.html` 行内「修改」；`admin_course_detail.html` 底部「修改课程」按钮（均带 `id1=coid`） | `AdminCourseController#courseModify` → 仅存 session.coid | 无 | HTML 模板 `admin/admin_course_modify`；未登录 302 `/admin/index` |
| `/admin/admin_course_modify1` | POST | 单列修改课程字段 | `admin_course_modify.html` 表单（`option` 为列名、`content` 为新内容） | `AdminCourseController#courseModify1` → 列名经 `COURSE_COLUMNS` 白名单校验 → `update course set <option>=? where coid=session.coid` | course | 成功 `alert('修改成功')` → `admin_course`；列名非法/异常 `alert('Error!')` → `admin_course` |
| `/admin/admin_course_delete` | GET | 删除课程（仅删 course 主表） | `admin_course.html` 行内「删除」链接（`id1=coid`） | `AdminCourseController#courseDelete` → `delete from course where coid=?` | course | 成功 `alert('删除成功')` → `admin_course`；异常 `alert('Error!')` → `admin_course` |
| `/admin/admin_course_class_insert` | POST | 为当前课程新增开课班级 | `admin_course_detail.html`「添加班级」表单（`name`/`cltime`/`place`/`student_num`） | `AdminCourseController#classInsert` → `select tid from teacher where name=?` → 命中则 `insert into class (coid,tid,cltime,place,student_num)`（coid 取自 session） | teacher、class | 固定 `alert('添加课程成功')` → `admin_course_detail?id1=coid`；异常 `alert('Error!')` → 同一页（教师姓名查不到时不插入但仍提示成功） |
| `/admin/admin_course_class_delete` | GET | 删除开课班级 | `admin_course_detail.html` 班级行「删除」链接（`id1=coid&id2=clid`） | `AdminCourseController#classDelete` → `delete from class where clid=?`（id1 仅用于拼回跳地址） | class | 成功 `alert('删除成功')` → `admin_course_detail?id1=coid`；异常 `alert('Error!')` → 同一页 |
| `/admin/admin_course_student_insert` | GET | 导入选课名单上传页，写 session.coid / session.clid | `admin_course_detail.html` 班级行「导入选课名单」链接（`id1=coid&id2=clid`） | `AdminCourseController#studentInsertPage` → 仅存 session 并渲染 | 无 | HTML 模板 `admin/admin_course_student_insert`；未登录 302 `/admin/index` |
| `/admin/admin_course_student_insert1` | POST | 解析 Excel 选课名单并写入 attend | `admin_course_student_insert.html` 的 `<form enctype="multipart/form-data">`（字段 `file`） | `AdminCourseController#studentInsert1` → `AdminExcelImportService#importAttendList` → 每行按 A 列学号 `select sid from student where username=?`，`select * from attend` 去重后 `insert into attend (sid,clid,gid=null)`（clid 取自 session） | student、attend | 成功 `alert('添加学生成功')` → `admin_course_detail?id1=coid`；无文件/解析失败 `alert('Error!')` → 同一页 |

### 复用工具类（非端点）

| 类 | 作用 | 被谁使用 | 涉及数据表 |
| --- | --- | --- | --- |
| `AdminPageUtil` | `alert(message, redirect)` 输出 `<meta charset><script>alert(...);window.location.href=...</script>` 片段；`html(body)` 以 `text/html;charset=UTF-8` 包装；`logged(session)` 判断 `session.username` 是否为空 | 本模块全部 POST/删除端点；`AdminStudentController`、`AdminTeacherController` 的导入/新增/删除端点；所有管理页的登录校验 | 无 |
| `AdminExcelImportService` | `readRows` 用 POI 读第 0 个 sheet（跳过第 1 行表头）；`importAttendList` 写 attend；`importStudents` 写 student + student_info（初始密码=学号、性别 'X'、学院/专业 '未填写'） | `AdminCourseController#studentInsert1`、`AdminTeacherController#studentInsert1`、`AdminStudentController#studentInsert1` | attend、student、student_info |

---

## 6. 管理端：教师 / 学生

> 模板目录 `src/main/resources/templates/admin/`；页面端点统一前缀 `/admin/`，由 `com.seta.admin.AdminStudentController` / `AdminTeacherController` 处理。
> 页面型端点先经 `AdminPageUtil.logged(session)` 校验管理端 session（未登录 302 → `/admin/index`）；`*_insert*`、`*_delete*` 等 alert 跳转型端点沿用原有交互，控制器内未做登录校验。
> 所有 alert端点返回 `AdminPageUtil.alert(...)` 生成的 HTML 片段，浏览器先 `alert()` 再由 `window.location.href` 跳转。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/admin/admin_student` | GET | 学生管理首页（查询/批量导入/单个导入三面板） | `admin/admin_student.html` 自身；`admin/fragments` 导航“学生管理”、`admin_main` 概览入口 | `AdminStudentController#student`（仅登录校验，不查库） | 无 | 模板 `admin/admin_student`；未登录 302 `/admin/index` |
| `/admin/admin_student_query` | GET | 按学号/姓名模糊查询学生 | `admin/admin_student.html` 顶部“查询学生”表单（`option`=username\|name、`keyword`）；`admin_student_query.html` 工具条“继续筛选”表单（隐藏 `option`） | `AdminStudentController#query`（option 白名单 + keyword 参数化，`like %keyword%`） | `student` natural join `student_info` | 模板 `admin/admin_student_query`，`model.students` → 表格（sid/name/gender/college/major/email/phone/verified_email/verified_phone）；无结果只渲染空状态 |
| `/admin/admin_student_detail` | GET | 学生已选课程明细 | `admin/admin_student_query.html` 每行“已选课程”链接 `?id1=sid` | `AdminStudentController#detail` | `attend` natural join `class` natural join `course` join `teacher`（`class.tid=teacher.tid`） | 模板 `admin/admin_student_detail`，`model.sid`、`model.courses` → 课程/教师/时间/地点/容量表格 |
| `/admin/admin_student_insert1` | POST | Excel 批量导入学生 | `admin/admin_student.html`“批量导入学生”表单（multipart，字段 `file`） | `AdminStudentController#insert1` → `AdminExcelImportService#importStudents`（跳过已存在学号） | 写 `student`（password=学号、verified_email/verified_phone=0）、`student_info`（gender='X'、college/major='未填写'） | `alert('添加学生成功')` → `admin_student`；无文件/解析异常 `alert('Error!')` → 同页 |
| `/admin/admin_student_insert2` | POST | 单个导入学生 | `admin/admin_student.html`“单个导入学生”表单（`username`、`name`） | `AdminStudentController#insert2`（已存在学号也按成功返回） | 读/写 `student`、写 `student_info` | `alert('添加学生成功')` → `admin_student`；异常 `alert('Error!')` → 同页 |
| `/admin/admin_student_delete` | GET | 删除学生 | `admin/admin_student_query.html` 每行“删除”链接 `?id1=sid` | `AdminStudentController#delete` | 删 `student`（sid） | `alert('删除成功')` → `admin_student`；异常 `alert('Error!')` → 同页 |
| `/admin/admin_student_class_delete` | GET | 删除学生选课记录（退选） | `admin/admin_student_detail.html` 每行“删除”链接 `?id1=sid&id2=clid` | `AdminStudentController#classDelete` | 删 `attend`（sid + clid） | `alert('删除成功')` → `admin_student_detail?id1=sid`；异常 `alert('Error!')` → 同页 |
| `/admin/admin_teacher` | GET | 教师列表 + 添加教师面板 | `admin/admin_teacher.html` 自身；`admin/fragments` 导航“教师管理”、`admin_main` 概览入口 | `AdminTeacherController#teacher` | 读 `teacher` 全表（tid/name/gender/college/department/email/phone/verified_email/verified_phone） | 模板 `admin/admin_teacher`，`model.teachers` → 表格 + 底部 `#teacher-create` 表单；未登录 302 `/admin/index` |
| `/admin/admin_teacher_detail` | GET | 教师详情（任课班级 + 档案） | `admin/admin_teacher.html` 每行“详情”链接 `?id1=tid` | `AdminTeacherController#detail`（两次查询） | `class` natural join `course` join `teacher`（任课班级）；`teacher`（position/education/direction/past_evaluation/desc_achive/desc_teach_type/desc_publish/desc_honor/desc_more） | 模板 `admin/admin_teacher_detail`，`model.tid`、`model.classes`、`model.detail`；未登录 302 `/admin/index` |
| `/admin/admin_teacher_insert` | POST | 添加教师 | `admin/admin_teacher.html`“添加教师”表单（`username`、`name`） | `AdminTeacherController#insert` | 写 `teacher`（password=username、verified_email/verified_phone=0） | `alert('添加教师成功')` → `admin_teacher`；异常 `alert('Error!')` → 同页 |
| `/admin/admin_teacher_delete` | GET | 删除教师 | `admin/admin_teacher.html` 每行“删除”链接 `?id1=tid` | `AdminTeacherController#delete` | 删 `teacher`（tid） | `alert('删除成功')` → `admin_teacher`；异常 `alert('Error!')` → 同页 |
| `/admin/admin_teacher_class_delete` | GET | 删除教师任课班级 | `admin/admin_teacher_detail.html` 任课班级行“删除”链接 `?id1=tid&id2=clid` | `AdminTeacherController#classDelete`（id1 仅用于回跳） | 删 `class`（clid） | `alert('删除成功')` → `admin_teacher_detail?id1=tid`；异常 `alert('Error!')` → 同页 |
| `/admin/admin_teacher_student_insert` | GET | 导入选课名单上传页（写 session 的 tid/clid） | `admin/admin_teacher_detail.html` 任课班级行“导入选课名单”链接 `?id1=tid&id2=clid` | `AdminTeacherController#studentInsertPage`（`session.tid`/`session.clid`） | 无 | 模板 `admin/admin_teacher_student_insert`；未登录 302 `/admin/index` |
| `/admin/admin_teacher_student_insert1` | POST | 按 Excel 名单导入班级选课 | `admin/admin_teacher_student_insert.html` 上传表单（multipart，字段 `file`） | `AdminTeacherController#studentInsert1`（tid/clid 取自 session）→ `AdminExcelImportService#importAttendList` | 读 `student`（username→sid）、读/写 `attend`（不重复则 `insert (sid,clid,gid=null)`） | `alert('添加学生成功')` → `admin_teacher_detail?id1=tid`；无文件/异常 `alert('Error!')` → 同页 |

---

## 7. 课程公共功能 / 游客门户

覆盖 `com.seta.course` 的 `MaterialController`（8 个端点）、`NoticeController`（5 个）、
`TaController`（7 个）与 `com.seta.home.HomePageController`（5 个），共 25 个端点。
`CourseSupport`、`CourseResponseAdvice`、`RespException` 是这三类 JSON 接口共用的
校验/异常出口，本身不暴露 URL。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/course/material/list` | POST | 列出某目录下的课程资料（教师/助教） | `static/teacher/course.html` 的 `get_show_material_folder()`（资料面板刷新/进入子目录），`postJSON` 传 `{father,coid}` | `MaterialController#list`：教师 `teacherHasMaterial`，助教 `getTidFromTA`+`TAInCourse`，`father=-1` 时回退到 ROOT 目录 `mid` | material（`uploadtime AS upload_time`） | JSON `{"code":0,"msg":"ok","body":{"info":[{mid,type,size,download,name,upload_time}]}}` → `#material_list` 表格行 |
| `/course/material/upload` | POST | 上传课程资料（教师/助教） | `static/teacher/course.html` 的 `upload_material()`（“上传”按钮 `#upload_btn` 打开的 `#modal-container-upload` 弹窗，FormData：`file[]`、`mid`、`coid`） | `MaterialController#upload`：教师 `teacherHasMaterial`；助教 `getTidFromTA`+`p_ma_upload`+`TAHasMaterial`；文件落盘 `upload/material/{32 位随机名}` 后 `INSERT material` | material | `{"code":0,"msg":"ok","body":""}`；无文件/超 102400000 字节 → `{"code":308,"msg":"上传课程资料失败"}` |
| `/course/material/download` | GET | 教师/助教下载资料 | `static/teacher/course.html` 的 `select_material(mid)` / `download_material()` → `window.open("../course/material/download?mid="+mid)` | `MaterialController#download`：教师 `teacherHasMaterial`，助教 `p_ma` 归属 `TAHasMaterial`；读 `upload/material/{url}` | material | 成功：`application/octet-stream` + `Content-Disposition: attachment`（含 `Accpet-Ranges`/`Accept-Length` 原版头）；目录 → JSON 311「无法下载整个目录」；无文件 → 纯文本 `Error when creating file, maybe no file selected...` |
| `/course/material/student_download` | GET | 学生下载课程资料 | `static/student/Course_main.html` 的 `download_material(mid)`（资料行“下载”）→ `window.open("../course/material/student_download?mid="+mid)` | `MaterialController#studentDownload`：仅校验 session `userID`；`UPDATE material SET download = ? + 1`（原版无 WHERE）+ 读文件 | material | 成功：文件流 `application/octet-stream`；未登录 → 文本 `fail_no_user`；缺 mid → `fail_select_error`；无记录 → `fail_no_material` |
| `/course/material/student_preview` | GET | 学生在线预览资料（PDF） | `static/student/Course_main.html` 的 `material_preview(mid)`（仅 `type=DOCUMENT` 且文件名含 `.pdf` 时显示“预览”） | `MaterialController#studentPreview`：把 `upload/material/{url}` 复制成 `upload/material/{原文件名}` 后整份读出 | material | 成功：`application/pdf` 字节流 + 响应头 `filename: ../../upload/material/{name}`；未登录/缺参/无记录同上文本 |
| `/course/material/delete` | POST | 删除资料/目录 | `static/teacher/course.html` 的 `delete_material(mid)`（资料表格行内“删除”），`postJSON` 传 `{mid}` | `MaterialController#delete`：教师 `teacherHasMaterial`；助教 `p_ma_delete`+`TAHasMaterial` | material（`DELETE FROM material WHERE mid=?`，子项外键级联） | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 531「数据库操作错误」 |
| `/course/material/rename` | POST | 重命名资料/目录 | `static/teacher/course.html` 的 `edit_material(mid)`（资料行“重命名”弹窗），`postJSON` 传 `{mid,new_name}` | `MaterialController#rename`：教师 `teacherHasMaterial`；助教 `p_ma_modify`+`TAHasMaterial` | material（`UPDATE material SET name=? WHERE mid=?`） | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 534 |
| `/course/material/addFolder` | POST | 新建子文件夹 | `static/teacher/course.html` 的 `add_folder_material()`（“新建文件夹”按钮 `#add_folder_btn` 弹窗），`postJSON` 传 `{mid,folder_name,coid}` | `MaterialController#addFolder`：教师 `teacherHasMaterial`+`teacherInCourse`；助教 `p_ma_modify`+`TAInCourse`+`TAHasMaterial` | material（`INSERT ... type='FOLDER', father=mid`） | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 532 |
| `/course/notice/list` | POST | 课程通知列表（重要通知置顶） | `static/teacher/course.html` 的 `get_show_notice()`（通知面板加载），传 `{coid}` | `NoticeController#list`：教师 `teacherInCourse`；助教 `getTidFromTA`+`TAInCourse`；`ORDER BY type='e' 优先, adate DESC, anid DESC` | anouncement | `{"code":0,"msg":"ok","body":{"info":[{anid,adate,title,content,type}]}}` → `addAnnouncement()` 渲染通知卡片 |
| `/course/notice/detail` | POST | 单条通知详情 | 无直接前端入口：`static/teacher/course.html` 只用 `list` 返回的 `content`，未调用本端点；供外部/调试按 `anid` 读取 | `NoticeController#detail`：教师 `teacherHasAnnouncement`；助教 `getTidFromTA`+`TAHasAnnouncement`（原版传 taid） | anouncement | JSON `{"code":0,"msg":"ok","body":{anid,adate,title,content}}`；查不到时四个键均为 `null` |
| `/course/notice/delete` | POST | 删除课程通知 | `static/teacher/course.html` 的 `delete_notice_btn()`（通知弹窗 `#modal-container-modify-notice` 的 `#delete_btn`），传 `{anid}` | `NoticeController#delete`：教师 `teacherHasAnnouncement`；助教 `p_nt_delete`+`TAHasAnnouncement(tid,anid)` | anouncement（`DELETE FROM anouncement WHERE anid=?`） | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 540 |
| `/course/notice/modify` | POST | 修改课程通知 | `static/teacher/course.html` 的 `modify_notice_btn()`（`#modify_btn`，弹窗先由 `modify_notice(anid)` 预填标题/内容/重要勾选），传 `{title,content,anid,type}` | `NoticeController#modify`：教师 `teacherHasAnnouncement`；助教 `p_nt_modify`+`TAHasAnnouncement`；`adate` 刷新为当前时间 | anouncement | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 537 |
| `/course/notice/publish` | POST | 发布课程通知 | `static/teacher/course.html` 的 `publish_notice()`（“发布通知”按钮 `#publish_notice_btn` 打开同一弹窗），传 `{title,content,type,coid}`（`type`：`e` 重要 / `n` 普通） | `NoticeController#publish`：教师 `teacherInCourse`；助教 `p_nt_deliver`+`TAInCourse` | anouncement（`INSERT ... read_count=0`） | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 541 |
| `/course/ta/list` | POST | 班级助教列表 | `static/teacher/class.html` 的 `get_show_TAs()`（助教表格刷新），传 `{clid}` | `TaController#list`：仅教师（412），`teacherInClass` 校验 | ta_assist | `{"code":0,"msg":"ok","body":{"info":[{taid,username}]}}` → `#ta-table-body` |
| `/course/ta/addTA` | POST | 添加助教账号 | `static/teacher/class.html` 的 `add_ta_ok_btn()`（“添加助教”按钮 → `#modal-container-add-ta` 弹窗“确定”），传 `{username,password,clid}` | `TaController#addTA`：仅教师（412），`teacherInClass` → 用户名查重 → 明文入库 | ta_assist | `{"code":0,"msg":"ok","body":""}`；重名 → `{"code":310,"msg":"已有的助教用户名"}` |
| `/course/ta/delete` | POST | 删除助教 | `static/teacher/class.html` 的 `delete_TA_btn(taid)`（助教表格行内“删除”），传 `{taid}` | `TaController#delete`：仅教师（412），`teacherHasTA` 校验 | ta_assist（`DELETE ... WHERE taid=?`；ta_permission 按 clid 挂靠不受影响） | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 543 |
| `/course/ta/modify` | POST | 修改助教密码 | `static/teacher/class.html` 的 `modify_ta_ok_btn()`（助教行“编辑” → `#modal-container-modify-ta` 改密码），传 `{taid,password}` | `TaController#modify`：仅教师（412），`teacherHasTA` → `UPDATE ta_assist SET password=?`（明文） | ta_assist | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 546 |
| `/course/ta/getPermission` | POST | 查询班级助教权限（11 个权限位） | `static/teacher/class.html` 的 `get_show_TAPmts()`（“课程资源/课程通知/作业/其他”权限卡片），传 `{clid}` | `TaController#getPermission`：教师 `teacherInClass` / 助教 `TAInClass`；无记录先插默认行（仅 `p_BBS_reply`、`p_nt_deliver`=1） | ta_permission | `{"code":0,"msg":"ok","body":{p_ma_upload,…,p_ta_info}}`；仍无记录 → `{"code":309,"msg":"获取助教权限失败"}` |
| `/course/ta/getPermissionByTA` | POST | 助教自查权限（控制按钮显隐） | `static/teacher/class.html` 的 `get_show_tapmt()` 与 `static/teacher/course.html` 的 `get_show_tapmt()`，前端固定传 `"{}"` | `TaController#getPermissionByTA`：仅助教（413），按 `taid` 查询 | ta_permission NATURAL JOIN ta_assist | `{"code":0,"msg":"ok","body":{11 个权限位}}`；无记录 → `body` 为 `{}` → 页面显示 `#ta_banner` 并隐藏无权按钮 |
| `/course/ta/modifyPermission` | POST | 修改班级助教权限 | `static/teacher/class.html` 的 `edit_ta_pmt_ok_btn()`（“编辑权限”按钮 → `#modal-container-edit-ta-pmt` 勾选后“确定”），传 11 个权限位 + `clid` | `TaController#modifyPermission`：仅教师（412），`teacherInClass` → `UPDATE ta_permission` 全部 11 列 | ta_permission | `{"code":0,"msg":"ok","body":""}`；SQL 错 → 545 |
| `/courseInfo` | GET | 游客查看课程详情 | `static/index.html` 课程卡片“查看课程详情”：`href="courseInfo?name=软件需求工程"`、`courseInfo?name=软件测试技术` | `HomePageController#courseInfo`：`select * from course where coname like '%name%'` 取第一条，映射为 15 个字段 | course（学期列为 `semster`，展示键 `semester`） | 模板 `home/courseInfo.html`（`model.course`）；查不到 → HTTP 404 + `errorMessage`「未找到该课程，请返回首页选择已有课程。」 |
| `/teacherInfo` | GET | 游客查看教师详情 | 无直接前端入口：当前 `static/index.html` 的“授课教师”卡片指向学院官网外链，仅地址栏/外部链接 `teacherInfo?name=教师名` 访问 | `HomePageController#teacherInfo`：`select * from teacher where name=?`，无记录回落 `teacher_intro`；`gender='M'`→“男”，其余→“女” | teacher、teacher_intro | 模板 `home/teacherInfo.html`（`model.teacher`，15 个字段，查不到为空串） |
| `/leaveMessage` | POST | 游客留言 | `home/courseInfo.html`、`home/teacherInfo.html`、`static/index.html`、`static/student/Course_detail.html` 的“游客留言”弹窗 → `#sendMessage` 提交 `#leaveMessage` 表单（字段 `email`、`message_text`） | `HomePageController#leaveMessage`：`insert into passby_message(email, message)` | passby_message | `JsPageUtil.html` 输出 `alert('留言成功')` 或 `alert('留言失败')` + `history.go(-1)` |
| `/ManagePassbyMsg` | GET | 管理员查看游客留言列表 | `templates/admin/admin_main.html` 功能卡、`templates/admin/fragments.html` 侧栏、`templates/bbs/manage.html` 顶部导航的“留言管理”（`../ManagePassbyMsg`） | `HomePageController#managePassbyMsg`：校验 session `userType/userName/userID` 且 `userType='admin'`；`select * from passby_message` | passby_message | 通过 → 模板 `home/ManagePassbyMsg.html`（`model.rows`）；未通过 → JS `alert('管理员请先登录')` + 跳 `../admin/admin_login` |
| `/deletePMsg` | GET | 管理员删除单条游客留言 | `templates/home/ManagePassbyMsg.html` 每张留言卡的“删除”链接 `th:href="'deletePMsg?pmid='+${row['pmid']}"`（`onclick` confirm 二次确认） | `HomePageController#deletePMsg`：缺会话 → 跳登录；`userType='admin'` 时 `delete from passby_message where pmid=?` | passby_message | `alert('删除留言成功')` / `alert('删除留言失败')` + `history.go(-1)`；缺会话 → `alert('请先登录')` + 跳 `/admin/admin_login`；非 admin → 空输出 |

### 说明

- 权限码：`410` 无教师/助教登录、`411` 缺 JSON 体、`412` 无教师登录、`413` 无助教登录、
  `1` 缺参数、`2` 助教无此操作权限、`3` 野生助教、`4~12` 归属校验失败、
  `5xx` 数据库错误；由 `CourseSupport#fail` 抛 `RespException`，`CourseResponseAdvice` 转成 HTTP 200 JSON。
- 三个下载/预览端点（`download`、`student_download`、`student_preview`）不经过
  `CourseResponseAdvice`，而是直接返回 `ResponseEntity` 文件流或纯文本。
- `student_preview` 会把文件复制成原文件名（`upload/material/{name}`），
  与原有`copy()` + `header('filename=...')` 的行为一致。

---

## 8. 论坛 BBS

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

---

## 9. 课表 / 量规

覆盖 `com.seta.timetable` 的 `TimetableController`（12 个端点）与 `com.seta.rubric` 的
`RubricController`（8 个）、`StudentRubricController`（1 个），共 21 个端点。
`TimetableImporter`、`JwglxtClient`、`ZfsoftTimetableParser`、`SchoolRegistry`、`RubricService`、
`RubricResponseAdvice` 是被调用的协作类，本身不暴露 URL。

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/timetable/detail` | GET | 课表数据 + 学期设置 + 当前教学周 | `static/timetable.html` 载入时 `static/js/timetable.js` 的 `load()`，参数 `week` | `TimetableController#detail`：`owner(session)` 取 student/teacher/TA，`ensureSchool()` 给首次进入的学生静默写默认学校 `btsfxy`，按 `term_start` 算当前周 | timetable_entry（按 owner 全量）、timetable_setting | JSON `{"code":0,"msg":"ok","body":{role,owner_type,owner_id,setting,current_week,total_weeks,week,entries[],max_section}}` → `render()` 生成 `.course-card`；未登录 → `410`「没有登录的学生或教师」 |
| `/timetable/schools` | GET | 可选学校清单（含教务系统地址） | `static/js/timetable.js` 的 `openSchoolModal()`（同步卡片「更换学校」按钮） | `TimetableController#schools` → `SchoolRegistry#list()`（`btsfxy` 正方 / `manual` 手动） | 无（内存清单） | JSON `body:{schools:[{key,name,system,system_name,base,login,portal,api,teacher_api,sync}],current}` → `.school-card` 列表 |
| `/timetable/school` | POST | 保存所选学校 | `static/js/timetable.js` 的 `saveSchool()`（`#schoolModal`「确定」），JSON `{school_key}` | `TimetableController#school`：`schools.find(key)` 校验，未知返回 `601`；UPSERT `timetable_setting.school_key` | timetable_setting | JSON `body:{school, setting}` → 刷新同步卡片与「从教务系统导入」链接；缺 JSON `411` |
| `/timetable/sync-token` | GET | 发放 30 分钟一次性同步令牌 | `static/js/timetable.js` 的 `loadSyncToken()`（同步卡片显示时 /「重新生成同步脚本」） | `TimetableController#syncToken`：删该 owner 旧令牌后 `INSERT timetable_sync_token`（`expires_at` = 当前 +30 分钟） | timetable_sync_token | JSON `body:{token, expires_in:1800, api}` → 拼进 `buildSyncScript()` 脚本文本；未登录 `410` |
| `/timetable/sync` | POST | 接收教务系统页面回传的课表 JSON 并导入 | 无直接前端入口：由 `/timetable.html` 生成的脚本在**教务系统课表页**运行，隐藏 iframe + form POST 到本端点（字段 `token`/`mode`/`payload`） | `TimetableController#sync`：仅凭令牌鉴权（校验后即删），兼容 JSON 与 form-urlencoded；`ZfsoftTimetableParser#parse(payload, teacher)`；`mode=replace` 先清空 | timetable_sync_token、timetable_entry（`source='jwglxt'`） | JSON `body:{imported,skipped:0,warnings[],student_name,student_no,term,msg}`；无令牌 `601`、令牌无效/过期 `603`、无请求体 `411`；解析不到课程时返回 `{imported:0,warnings,msg}` |
| `/timetable/save` | POST | 新增 / 编辑一条课程 | `static/js/timetable.js` 的 `saveEntry()`（`#entryModal`「保存」，新增与编辑共用，JSON） | `TimetableController#save`：`validate()` 字段校验 → `findConflict()` 时段冲突（`607`）→ 有 `id` 走 `UPDATE`，否则 `INSERT ... source='manual'` | timetable_entry | JSON `body:{id,course_name,teacher_name,class_name,classroom,credits,day_of_week,start_section,end_section,start_week,end_week,week_type,source}`；`600` 课程不存在或无权修改 |
| `/timetable/delete` | POST | 删除一条课程 | `static/js/timetable.js` 的 `deleteEntry()`（编辑弹窗「删除」+ `confirm`），JSON `{id}` | `TimetableController#delete`：`DELETE FROM timetable_entry WHERE id=? AND owner_type=? AND owner_id=?` | timetable_entry | JSON `body:""`；缺 `id` → `601`「缺少参数：id」，影响 0 行 → `600`「课程不存在或无权删除」 |
| `/timetable/setting` | POST | 设置第 1 周起始日与学期总周数 | `static/js/timetable.js` 的 `saveSetting()`（工具栏「学期设置」→ `#settingModal`「保存」），JSON `{term_start,total_weeks}` | `TimetableController#setting`：校验日期 `yyyy-MM-dd`（`601`）与周数 1~30（`601`），UPSERT `timetable_setting` | timetable_setting | JSON `body:{setting,current_week}` → 前端切到当前周并 `load()` |
| `/timetable/import` | POST | 上传文件或粘贴文本导入课表（追加/覆盖） | `static/js/timetable.js` 的 `doImport()`（工具栏「手动导入文件」→ `#importModal`「开始导入」，FormData：`file`/`content`/`mode`） | `TimetableController#importTimetable` → `TimetableImporter#parse`（POI 读 xls/xlsx 首个工作表，或 CSV/TSV 文本）→ 逐条 `INSERT ... source='import'`（`mode=replace` 先清空） | timetable_entry | JSON `body:{imported, skipped（解析失败行数）, errors[]（最多前 20 条）}`；无输入 `601`、解析异常 `602` |
| `/timetable/sync-login` | POST | 用教务系统账号密码由后端代登录并导入 | `static/js/timetable.js` 的 `doLoginImport()`（工具栏「添加课表」→ `#loginImportModal`「登录并导入课表」，JSON `{username,password,mode}`，前端 90 秒超时） | `TimetableController#syncByLogin`：要求所选学校 `sync=true`（否则 `601`）→ `JwglxtClient#fetchTimetable` 走登录页/csrftoken/公钥/加密/首页/课表接口 → `ZfsoftTimetableParser` 解析 → 写库（`mode` 非 `append` 先清空） | timetable_entry（`source='jwglxt'`）、timetable_setting（读 school_key） | JSON `body:{imported,warnings[],student_name,student_no,term,msg}`；密码为空/超长 `601`、登录被拒 `604`、其它异常 `605`（密码不落库、不回显） |
| `/timetable/template` | GET | 下载导入模板 CSV | `static/timetable.html` 导入弹窗内的「导入模板」链接（`href="timetable/template"`） | `TimetableController#template`：按角色（未登录按学生）拼表头 + 2 行样例 | 无 | 附件 `timetable-template.csv`（UTF-8 BOM，列序与 `TimetableImporter` 一致） |
| `/timetable/export` | GET | 导出本人课表 CSV | `static/timetable.html` 工具栏「导出 CSV」链接（`href="timetable/export"`，浏览器直接导航） | `TimetableController#export`：按 session owner 查 `timetable_entry`，星期与周类型转中文 | timetable_entry | 附件 `my-timetable.csv`（UTF-8 BOM）；未登录 → HTTP 401 空响应 |
| `/rubric/teacher/detail` | GET | 量规 + 分项 + 作业信息 + 提交统计 | `static/teacher/rubric.html` 选定作业后 `static/js/rubric-teacher.js` 的 `loadDetail()`，参数 `hid` | `RubricController#detail`：`requireAccess`（登录 → 作业归属 → 助教权限位）→ `homework(hid)` JOIN homework/class/course → `RubricService#findRubric` / `#listItems`，统计 `hw_result` | homework、class、course、rubric、rubric_item、hw_result | JSON `body:{homework,rubric,items[],stats{result_count,graded_count,item_count}}` → 量规编辑表 + `#hwMeta`；缺 `hid` → `1`，作业不存在 `600` |
| `/rubric/teacher/save` | POST | 新建 / 更新一次作业的量规 | `static/teacher/rubric.html`「保存量规」按钮 → `static/js/rubric-teacher.js` 的 `saveRubric()`，JSON `{hid,name,total_score,description,items[{item_id,name,max_score,weight,levels,sort_no}]}` | `RubricController#save`：`requireAccess(design=true)`（助教需 `p_hw_modify`）→ `RubricService#saveRubric`（`@Transactional`） | rubric、rubric_item（被移除的分项 DELETE） | JSON `body:{rid,rubric,items[]}`；名称/总分/分项校验失败 → `601`，`411` 缺 JSON |
| `/rubric/teacher/delete` | POST | 删除量规 | `static/teacher/rubric.html`「删除量规」按钮（`confirm` 后）→ `static/js/rubric-teacher.js` 的 `deleteRubric()`，JSON `{hid}` | `RubricController#delete`：`requireAccess(design=true)` → `RubricService#deleteRubric`（`DELETE FROM rubric WHERE hid=?`） | rubric（rubric_item / hw_score_item 级联） | JSON `body:""`；前端随后 `loadDetail()` 重置为模板草稿 |
| `/rubric/teacher/students` | GET | 学生提交列表 + 评分进度 | `static/teacher/rubric.html`「逐项评分」页签 /「刷新」按钮 → `static/js/rubric-teacher.js` 的 `loadStudents()`，参数 `hid` | `RubricController#students`：`requireAccess` → `RubricService#listStudents`（`hw_result LEFT JOIN student_info`，按 `hw_score_item` 汇总） | homework、class、course、hw_result、student_info、rubric、rubric_item、hw_score_item | JSON `body:{homework,rubric,items[],students[{rid,sid,name,type,checked,score,comment,uploadtime,scored,total_items,complete,computed}]}` → `#studentRows` |
| `/rubric/teacher/scores` | GET | 单条提交的分项得分回显 | 学生行「批改」按钮 → `static/js/rubric-teacher.js` 的 `openGrade(rid)`，参数 `rid` | `RubricController#scores`：`hidOfResult(rid)` → `requireAccess` → `RubricService#resultScores`（读 `hw_score_item` + `hw_result.comment`） | hw_result、hw_score_item、rubric、rubric_item | JSON `body:{rid,comment,rubric,items[]（量规分项定义）,scores[]（已保存的分项得分，键 item_id/score/level_label/comment）}` → `#gradeRows`；提交记录不存在 `600` |
| `/rubric/teacher/score` | POST | 保存分项评分并返回折算总分 | 「保存评分」/「保存并发布该生成绩」→ `static/js/rubric-teacher.js` 的 `saveScore(publish)`，JSON `{rid,comment,items[{item_id,score,level_label,comment}]}` | `RubricController#score`：`hidOfResult` → `requireAccess` → `RubricService#scoreResult`（逐项 upsert `hw_score_item`，可更新 `hw_result.comment`，再按 `summarize` 折算） | hw_score_item（主键 rid+item_id，`ON DUPLICATE KEY UPDATE`）、hw_result、rubric、rubric_item | JSON `body:{rid,hid,scored,total_items,complete,computed,total_score}`；超满分 `603`、分项不存在 `602`、无量规 `600` |
| `/rubric/teacher/publish` | POST | 把折算总分写回成绩表 | 「全部发布成绩」`publishAll()`（`{hid}`）/「保存并发布该生成绩」`saveScore(true)`（`{hid,rids:[rid]}`） | `RubricController#publish`：`requireAccess` → `RubricService#publish`，仅对评分完整（`complete`）的提交 `UPDATE hw_result SET score=?, ifcorrected=1` | hw_result、hw_score_item、rubric、rubric_item | JSON `body:{published:[rid...], skipped:[{rid,reason:"评分未完成（x/y）"}]}` → `alert` 发布/跳过份数并刷新列表；无量规 `600` |
| `/rubric/teacher/analysis` | GET | 分项统计 / 成绩分布 / 小组对比 / 历次趋势 | `static/teacher/rubric.html`「数据分析」页签（`shown.bs.tab`）或「刷新」按钮 → `static/js/rubric-teacher.js` 的 `loadAnalysis()`，参数 `hid` | `RubricController#analysis`：`requireAccess` → `RubricService#analysis`；仅统计 `ifcorrected=1` 的成绩 | rubric、rubric_item、hw_score_item、hw_result、homework、attend、study_group | JSON `body:{has_rubric,homework,rubric,items[{item_id,name,max_score,weight,avg_score,avg_rate,scored_count}],weak[],distribution[{label,count}],groups[{gid,gname,count,avg_score}],trend[{hid,name,date,avg_score,count,avg_rate}],overall{total_students,graded_students,avg_score,total_score}}`；无量规仅返回 `has_rubric:false` |
| `/rubric/student/detail` | GET | 学生查看本人（或小组）评分明细与能力画像 | `static/student/Homework_result.html?hid=` 载入时 `static/js/rubric-student.js` 的 `apiGet()`（入口由 `student/Course_Homework_detail.html` 的「查看评分量规与能力画像」按钮进入） | `StudentRubricController#detail`：校验 `userType='student'` → `RubricService#studentDetail`（含 `attend` 班级校验、小组作业回退取组长提交） | homework、class、course、attend、hw_result、hw_score_item、rubric、rubric_item、study_group | JSON `body:{homework,in_class,rubric,result,shared,items[{item_id,name,max_score,weight,score,level_label,level_desc,comment,rate}],radar{labels,mine,class_avg},scored_items,total_items,trend[{hid,name,date,score,rate}],summary{total_score,earned,published,complete,rate}}`；未登录 `410`、缺 `hid` `1`、作业不存在 `600`、不在教学班 `606` |

### 说明

- 课表端点统一返回 `{"code":0,"msg":"ok","body":...}`；`410` 未登录学生/教师、`411` 缺 JSON 体、
  `600` 记录不存在或无权、`601` 参数校验失败、`602` 导入解析失败、`603` 同步令牌无效/过期、
  `604` 教务系统登录被拒、`605` 登录过程异常、`607` 时间冲突（文案直接展示给用户）。
- 课表身份隔离靠 session 的 `userType` + `userID`（`student` / `teacher` / `TA`），
  表 `timetable_entry`、`timetable_setting`、`timetable_sync_token` 均以 `owner_type + owner_id` 区分；
  `TA` 在页面上按教师展示。`/timetable/sync` 例外：不带 Cookie，只用一次性令牌定位 owner。
- 量规端点沿用原教师模块错误码：`410` 无教师/助教登录、`411` 缺 JSON 体、`2` 助教无此操作权限、
  `3` 野生助教、`600` 记录不存在、`601/602/603` 量规与评分校验失败；由 `RubricResponseAdvice` 转 JSON。
- 量规折算规则：`rate = Σ(clamp(score,0,max)/max × weight) / Σweight`，`computed = round(rate × rubric.total_score)`，
  未评分项按 0 参与折算，因此教师端可实时看到预估总分，只有全部分项评完才允许发布。
- 三套量规模板（`report` / `code` / `defense`）与档位（优秀 95%、良好 80%、合格 65%、不合格 45%）由
  `static/js/rubric-teacher.js` 本地生成，不经过后端接口。

---

## 10. 全局脚本 / 配置 / SQL / 启动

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

---

