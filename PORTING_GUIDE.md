# SETA Java 版开发规范（所有模块实现必须遵守）

## 总原则
1. **接口与行为保持一致**：以现有接口、页面和数据库结构为准，功能不减、逻辑不改、SQL 不改（仅参数化防注入）。
2. **前端零改动**：`src/main/resources/static/` 下的 html/jQuery 页面原样保留，Java端点必须与其 Ajax 调用完全兼容（URL、HTTP 方法、参数名、JSON 键名、返回码）。
3. **URL 统一使用无扩展名形式**：如 `@PostMapping("/student/Course_list")`。前端引用的相对路径解析后必须能命中。
4. 提示文案、code 码（200/1/2 等）保持不变，即使文案奇怪（如登录密码错误返回 "用户名合法。"）。

## 技术栈与代码约定
- Java 17 + Spring Boot 3.3.5，包根 `com.seta`，模块包：`com.seta.common / student / teacher / admin / course / bbs / home`。
- 数据库：JdbcTemplate（构造注入），**禁止** JPA/MyBatis。库名 software_eng，表结构与现有库一致。
- 列表查询返回 `jdbc.queryForList(sql, args...)` → `List<Map<String,Object>>`，直接作为 JSON 返回（键=列名，与前端读取的 JSON 键一致）。bit(1) 字段返回 Boolean 可接受。
- 时间统一用 `java.sql.Timestamp`（Jackson 已配置输出 `yyyy-MM-dd HH:mm:ss`）。当前时间用 `SetaUtil.now()`。
- 读取原始请求体的接口（前端以 contentType "application/text" POST JSON 串）：签名用 `@RequestBody String raw`，再用 `SetaUtil.parseJson(raw)` 解析。**不要**用 `@RequestBody Map`（content-type 不匹配会 415）。
- 表单提交接口用 `@RequestParam`；文件上传用 `MultipartFile`。
- 返回 JSON 的类用 `@RestController`（或 @Controller + @ResponseBody），返回 `Map<String,Object>`（用 `SetaUtil.json("code",200,"message","...")` 构造，键序保持一致）。
- 渲染 HTML 页面（admin/BBS 全部页面）→ Thymeleaf 模板 `templates/<模块>/<页面名>.html`，@Controller 返回模板名，URL 仍用无扩展名路径。模板尽量复刻现有页面结构（Bootstrap 3 + 原 css/js 路径 `/css/...`、`/js/...`）。
- 登录态：HttpSession，键如下：主站 `userID/userName/userType`（userType ∈ student/teacher/TA）；admin 另用 `username/userName/userID/userType`；BBS 用 `id/name/identity`（同一 HttpSession 可共存）。
- 密码：明文比对或 `SetaUtil.md5()`（32 位小写），按现有各模块的实际写法处理。
- 文件存储：注入 `com.seta.util.UploadDir`，`resolve("hw_stu"/"hw_t"/"material")` 得 Path，子目录与 `../upload/xxx` 对应。保存文件名规则保持一致。
- 下载接口：`ResponseEntity<byte[]>` 或 Resource + `Content-Disposition`；中文文件名用 `URLEncoder.encode(name,"UTF-8").replace("+","%20")` 的 RFC5987 写法（filename* ）+ ASCII 兜底 filename。
- 工具类：`com.seta.util.SetaUtil`（md5/randomKey/now/parseJson/json/getInt/getStr）、`com.seta.util.UploadDir`。已有类：`common.LoginController`（/common/login/login）、`common.LogoutController`（/logout/logout、/css/logout，302 到 /）、`config.WebConfig`（/index → /index.html）。
- 已有静态资源：static/ 下 index.html、common/**、student/**、teacher/**、css/、js/。

## 数据库要点（以现有建库脚本为准）
- 表：teacher, student, course, class, study_group, admin, ta_assist, group_post, homework_post, group_post_floor, homework_post_floor, material_statics, anouncement, message, student_info, attend, homework, hw_result, ta_permission, ta_info, teacher_info, material, course_rule, passby_message(补建)。
- student_info/teacher_info/ta_info 通过 sid/tid/taid 关联；attend(sid,clid,gid)。
- homework.type：O=在线 F=离线 G=小组；hw_result.type 同；homework.url=32位随机串（题目XML文件名，存于 upload/hw_t/），学生在线答案存 upload/hw_stu/。
- material.type：'ROOT' 根 / 'FOLDER' 文件夹 / 其他为文件（扩展名）；father=父目录mid（根为0）。
- ta_permission 11 个权限位：p_ma_upload/p_ma_modify/p_ma_delete/p_hw_deliver/p_hw_modify/p_hw_review/p_BBS_reply/p_nt_deliver/p_nt_modify/p_nt_delete/p_ta_info（按 clid 一行）。
- message.fromtype/totype：0=学生 1=教师 2=助教。
- 权限校验辅助 SQL 风格：教师是否任课 `teacher NATURAL JOIN class`；助教权限经 ta_assist(clid)+ta_permission。

## 验证要求（每个模块完成后）
- 确认每个接口都有对应实现（URL→端点一一对应，不得遗漏）。
- 确认对应前端 html 中每个 Ajax 调用的 URL/参数/响应键都有着落。
- 代码必须能通过 `mvn compile`（不要引用不存在的类/方法）。