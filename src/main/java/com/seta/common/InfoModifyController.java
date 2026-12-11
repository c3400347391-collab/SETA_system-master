package com.seta.common;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 资料修改模块 —— 学生/教师/助教个人资料的查询与保存接口（common/infoModify 路径族）。
 * 验证码的生成、发送与校验由 VerifyCodeService 承担。
 *
 * <p>前端页面：static/common/infoModify/student_info_modify.html、
 * teacher_info_modify.html、ta_info_modify.html（相对路径调用本类端点）。
 * 注意：三个页面还会调用 verify_username，本类在同路径提供该端点
 * （查 student 表校验用户名，仅回显“合法/不存在”，不参与保存）。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>学生个人中心 static/common/infoModify/student_info_modify.html（$(document).ready）
 *       → POST /common/infoModify/get_student_info → {@link #getStudentInfo(HttpSession)}
 *       → student / student_info → JSON{code,username,name,college,major,phone,mail} 回填表单</li>
 *   <li>同页“确认修改”按钮 #submitInfo → submitInfo() → POST /common/infoModify/student_info_modify
 *       → {@link #studentInfoModify(String, HttpSession)} → UPDATE student_info
 *       → JSON{code,message} → 成功 alert 后跳 ../../student/Course_list.html</li>
 *   <li>教师个人中心 teacher_info_modify.html → get_teacher_info / teacher_info_modify
 *       → {@link #getTeacherInfo} / {@link #teacherInfoModify} → teacher 表 16 列
 *       → 成功后跳 ../../teacher/teacher-center.html</li>
 *   <li>助教个人中心 ta_info_modify.html → get_ta_info / ta_info_modify
 *       → {@link #getTaInfo} / {@link #taInfoModify} → ta_assist.username + ta_info
 *       → 成功后跳 ../../teacher/teacher-center.html（助教与教师共用该主页）</li>
 *   <li>三页的 #username 输入框 → verify_username → {@link #verifyUsername} → student 表
 *       → 仅回显“合法/不存在”，不参与保存</li>
 *   <li>三页换绑手机/邮箱：send_message / verify_phone / send_mail / verify_mail
 *       → {@link #sendMessage} / {@link #verifyPhone} / {@link #sendMail} / {@link #verifyMail}
 *       → VerifyCodeService（验证码存 session，发送动作打日志，不落库）→ JSON{code,message}</li>
 * </ul>
 *
 * <p><b>涉及数据表：</b>student（账号）、student_info（学生资料）、teacher（教师账号+资料）、
 * ta_assist（助教账号）、ta_info（助教资料）。资料按 sid / tid / taid 与 session("userID") 对应，
 * 角色由 session("userType") 收口（student / teacher / TA）。</p>
 */
@RestController
public class InfoModifyController {

    private final JdbcTemplate jdbc;
    private final VerifyCodeService verifyCodeService;

    public InfoModifyController(JdbcTemplate jdbc, VerifyCodeService verifyCodeService) {
        this.jdbc = jdbc;
        this.verifyCodeService = verifyCodeService;
    }

    /** null 归一化为空串，保证 JSON 输出为 "" 而非 null */
    private static String s(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /**
     * 身份校验。主站 session 的 userID 在教师/助教两张表里是各自独立的主键，
     * 而两者都可能从 1 开始；若只按 userID 查询，助教 taid=1 会读到教师 tid=1 的资料，
     * 甚至把自己的保存操作写到教师表上。这里按 userType 收口，避免串号。
     */
    private static boolean hasRole(HttpSession session, String role) {
        return role.equals(String.valueOf(session.getAttribute("userType")));
    }

    /**
     * 学生资料查询（POST /common/infoModify/get_student_info）。
     * 无有效输入（前端 POST 空对象）。学生身份取 session("userID")（登录学生本人）。
     * 流程：先查 student.username（查不到返回 {"code":1,"message":"用户ID错误。"} 并直接结束），再查
     * student_info 的 name,gender,college,major,phone,email。
     * 返回 {"code":200,"username":..,"name":..,"college":..,"major":..,"phone":..,"mail":..}
     * ——gender 虽转换为 male/female 但不输出该键。
     * 查无 student_info 行返回 {"code":1,"message":"不存在该用户名。"}。
     */
    // 链路：static/common/infoModify/student_info_modify.html 的 $(document).ready（打开个人中心即拉取）
    //       → POST /common/infoModify/get_student_info（空 JSON 体）
    //       → 本方法读 session(userID) → 查 student.username 与 student_info(name,gender,college,major,phone,email)
    //       → 返回 {code:200,username,name,college,major,phone,mail} 回填右侧表单；权限：仅 userType=student
    @PostMapping(value = "/common/infoModify/get_student_info", produces = "application/json;charset=UTF-8")
    public Map<String, Object> getStudentInfo(HttpSession session) {
        if (!hasRole(session, "student")) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        int sid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (sid <= 0) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        };

        List<Map<String, Object>> userRows =
                jdbc.queryForList("SELECT username FROM student WHERE sid=?", sid);
        if (userRows.isEmpty()) {
            return SetaUtil.json("code", 1, "message", "用户ID错误。");
        }
        String username = s(userRows.get(0).get("username"));

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT name,gender,college,major,phone, email FROM student_info WHERE sid=?", sid);
        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            // gender 以 'M'/'F' 存储，此处转为 male/female（转换后不输出）
            String gender = "M".equals(s(row.get("gender"))) ? "male" : "female";
            return SetaUtil.json("code", 200,
                    "username", username,
                    "name", s(row.get("name")),
                    "college", s(row.get("college")),
                    "major", s(row.get("major")),
                    "phone", s(row.get("phone")),
                    "mail", s(row.get("email")));
        }
        return SetaUtil.json("code", 1, "message", "不存在该用户名。");
    }

    /**
     * 教师资料查询（POST /common/infoModify/get_teacher_info）。
     * tid 取 session("userID")。
     * 查 teacher 表 16 列，返回键序：
     * code,username,name,college,department,phone,mail,position,education,direction,
     * evalution,achive,teach_type,publish,honor,more（"evalution" 为既有拼写，前端读
     * data.evaluation 取不到值）。无行返回 {"code":1,"message":"不存在该用户名。"}。
     */
    // 链路：static/common/infoModify/teacher_info_modify.html 的 $(document).ready（打开个人中心即拉取）
    //       → POST /common/infoModify/get_teacher_info
    //       → 本方法读 session(userID) → 查 teacher 表 16 列（含 position/education/direction 等 5 段 desc_* 长文本）
    //       → 返回 {code:200,username,name,gender,college,department,phone,mail,position,education,direction,evalution,achive,teach_type,publish,honor,more}；权限：仅 userType=teacher
    @PostMapping(value = "/common/infoModify/get_teacher_info", produces = "application/json;charset=UTF-8")
    public Map<String, Object> getTeacherInfo(HttpSession session) {
        if (!hasRole(session, "teacher")) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        int tid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (tid <= 0) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        };

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT username,name,gender,college,department,phone,email,position,education,"
                        + "direction,past_evaluation,desc_achive,desc_teach_type,desc_publish,desc_honor,desc_more "
                        + "FROM teacher WHERE tid=?", tid);
        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            return SetaUtil.json("code", 200,
                    "username", s(row.get("username")),
                    "name", s(row.get("name")),
                    "gender", "M".equals(s(row.get("gender"))) ? "male" : "female",
                    "college", s(row.get("college")),
                    "department", s(row.get("department")),
                    "phone", s(row.get("phone")),
                    "mail", s(row.get("email")),
                    "position", s(row.get("position")),
                    "education", s(row.get("education")),
                    "direction", s(row.get("direction")),
                    "evalution", s(row.get("past_evaluation")),
                    "achive", s(row.get("desc_achive")),
                    "teach_type", s(row.get("desc_teach_type")),
                    "publish", s(row.get("desc_publish")),
                    "honor", s(row.get("desc_honor")),
                    "more", s(row.get("desc_more")));
        }
        return SetaUtil.json("code", 1, "message", "不存在该用户名。");
    }

    /**
     * 助教资料查询（POST /common/infoModify/get_ta_info）。
     * 第一步查 ta_assist.username（taid 取 session("userID")，即登录助教本人）。
     * 第二步查 ta_info（WHERE taid=?）。
     * 返回键序同 get_student_info：code,username,name,college,major,phone,mail。
     */
    // 链路：static/common/infoModify/ta_info_modify.html 的 $(document).ready（teacher-center.html 把助教的“个人中心”指到本页）
    //       → POST /common/infoModify/get_ta_info
    //       → 本方法读 session(userID) → 查 ta_assist.username 与 ta_info(name,gender,college,major,phone,email)
    //       → 返回 {code:200,username,name,college,major,phone,mail}；权限：仅 userType=TA
    @PostMapping(value = "/common/infoModify/get_ta_info", produces = "application/json;charset=UTF-8")
    public Map<String, Object> getTaInfo(HttpSession session) {
        if (!hasRole(session, "TA")) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        int taid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (taid <= 0) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        };

        List<Map<String, Object>> userRows =
                jdbc.queryForList("SELECT username FROM ta_assist WHERE taid=?", taid);
        if (userRows.isEmpty()) {
            return SetaUtil.json("code", 1, "message", "用户ID错误。");
        }
        String username = s(userRows.get(0).get("username"));

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT name,gender,college,major,phone, email FROM ta_info WHERE taid=?", taid);
        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            String gender = "M".equals(s(row.get("gender"))) ? "male" : "female"; // 转换后未输出
            return SetaUtil.json("code", 200,
                    "username", username,
                    "name", s(row.get("name")),
                    "college", s(row.get("college")),
                    "major", s(row.get("major")),
                    "phone", s(row.get("phone")),
                    "mail", s(row.get("email")));
        }
        return SetaUtil.json("code", 1, "message", "不存在该用户名。");
    }

    /**
     * 学生资料保存（POST /common/infoModify/student_info_modify）。
     * 输入 {username,name,gender,college,major,phone,mail}（username 前端传了但不参与 SQL）。
     * sid 取 session("userID")；gender："male"→'M' 否则 'F'；
     * UPDATE student_info SET name=?,gender=?,college=?,major=?,phone=?,email=? WHERE sid=?
     * 成功 {"code":200,"message":"修改成功。"}；失败 {"code":1,"message":"修改失败"}（无句号）。
     */
    // 链路：student_info_modify.html 底部“确认修改”按钮 #submitInfo → submitInfo()（前端先校验姓名/学院/专业/手机验证码/邮箱验证码）
    //       → POST /common/infoModify/student_info_modify（JSON: name,gender,college,major,phone,mail，username 传了但不用）
    //       → 本方法 UPDATE student_info SET ... WHERE sid=session(userID)
    //       → {code:200,message:"修改成功。"} → 页面 alert 后跳 ../../student/Course_list.html；失败 code=1；权限：student
    @PostMapping(value = "/common/infoModify/student_info_modify", produces = "application/json;charset=UTF-8")
    public Map<String, Object> studentInfoModify(@RequestBody String raw, HttpSession session) {
        if (!hasRole(session, "student")) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        Map<String, Object> json = SetaUtil.parseJson(raw);
        int sid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (sid <= 0) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        };
        String gender = "male".equals(SetaUtil.getStr(json, "gender")) ? "M" : "F";
        try {
            jdbc.update("UPDATE student_info set name=?,gender=?,college=?,major=?,phone=?,email=? WHERE sid=?",
                    SetaUtil.getStr(json, "name"), gender, SetaUtil.getStr(json, "college"),
                    SetaUtil.getStr(json, "major"), SetaUtil.getStr(json, "phone"),
                    SetaUtil.getStr(json, "mail"), sid);
            return SetaUtil.json("code", 200, "message", "修改成功。");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "message", "修改失败");
        }
    }

    /**
     * 教师资料保存（POST /common/infoModify/teacher_info_modify）。
     * 输入 {name,gender,college,department,phone,mail,position,education,direction,
     * evalution,achive,teach_type,publish,honor,more}，tid 取 session("userID")；
     * UPDATE teacher 的 15 个资料字段 WHERE tid=?，
     * 成功 {"code":200,"message":"修改成功。"}；无匹配行或异常返回 {"code":1,"message":"修改失败。"}。
     */
    // 链路：teacher_info_modify.html 底部“确认修改”按钮 #submitInfo → submitInfo()（手机/邮箱校验在前端已被注释掉，只做姓名/学院/研究方向等空值校验）
    //       → POST /common/infoModify/teacher_info_modify（JSON 带 name,gender,college,department,phone,mail,position,education,direction,evalution,achive,teach_type,publish,honor,more）
    //       → 本方法 UPDATE teacher 15 个字段 WHERE tid=session(userID)（手机/邮箱换绑校验在本页前端已注释，后端仍全量写库）
    //       → {code:200,message:"修改成功。"} → alert 后跳 ../../teacher/teacher-center.html；权限：teacher
    @PostMapping(value = "/common/infoModify/teacher_info_modify", produces = "application/json;charset=UTF-8")
    public Map<String, Object> teacherInfoModify(@RequestBody String raw, HttpSession session) {
        if (!hasRole(session, "teacher")) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        int tid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (tid <= 0) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String gender = "male".equals(SetaUtil.getStr(json, "gender")) ? "M" : "F";
        try {
            int updated = jdbc.update(
                    "UPDATE teacher SET name=?,gender=?,college=?,department=?,phone=?,email=?,"
                            + "position=?,education=?,direction=?,past_evaluation=?,desc_achive=?,"
                            + "desc_teach_type=?,desc_publish=?,desc_honor=?,desc_more=? WHERE tid=?",
                    SetaUtil.getStr(json, "name"), gender, SetaUtil.getStr(json, "college"),
                    SetaUtil.getStr(json, "department"), SetaUtil.getStr(json, "phone"),
                    SetaUtil.getStr(json, "mail"), SetaUtil.getStr(json, "position"),
                    SetaUtil.getStr(json, "education"), SetaUtil.getStr(json, "direction"),
                    SetaUtil.getStr(json, "evalution"), SetaUtil.getStr(json, "achive"),
                    SetaUtil.getStr(json, "teach_type"), SetaUtil.getStr(json, "publish"),
                    SetaUtil.getStr(json, "honor"), SetaUtil.getStr(json, "more"), tid);
            return updated == 1
                    ? SetaUtil.json("code", 200, "message", "修改成功。")
                    : SetaUtil.json("code", 1, "message", "修改失败。");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "message", "修改失败。");
        }
    }

    /**
     * 助教资料保存（POST /common/infoModify/ta_info_modify）。
     * 输入 {username,name,gender,college,major,password,phone,mail}
     * （username/password 虽传入但 SQL 未使用，忽略）。
     * taid 取 session("userID")；gender male→'M' 否则 'F'；
     * UPDATE ta_info SET name=?,gender=?,college=?,major=?,phone=?,email=? WHERE taid=?
     * 成功 {"code":200,"message":"修改成功。"}；失败 {"code":1,"message":"修改失败"}（无句号）。
     */
    // 链路：ta_info_modify.html 底部“确认修改”按钮 #submitInfo → submitInfo()
    //       → POST /common/infoModify/ta_info_modify（JSON 带 username,name,gender,college,major,phone,mail；username 不参与 SQL）
    //       → 本方法 UPDATE ta_info SET ... WHERE taid=session(userID)
    //       → {code:200,message:"修改成功。"} → alert 后跳 ../../teacher/teacher-center.html；权限：TA
    @PostMapping(value = "/common/infoModify/ta_info_modify", produces = "application/json;charset=UTF-8")
    public Map<String, Object> taInfoModify(@RequestBody String raw, HttpSession session) {
        if (!hasRole(session, "TA")) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        }
        Map<String, Object> json = SetaUtil.parseJson(raw);
        int taid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (taid <= 0) {
            return SetaUtil.json("code", 1, "message", "未登录。");
        };
        String gender = "male".equals(SetaUtil.getStr(json, "gender")) ? "M" : "F";
        try {
            jdbc.update("UPDATE ta_info set name=?,gender=?,college=?,major=?,phone=?,email=? WHERE taid=?",
                    SetaUtil.getStr(json, "name"), gender, SetaUtil.getStr(json, "college"),
                    SetaUtil.getStr(json, "major"), SetaUtil.getStr(json, "phone"),
                    SetaUtil.getStr(json, "mail"), taid);
            return SetaUtil.json("code", 200, "message", "修改成功。");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "message", "修改失败");
        }
    }

    /**
     * 用户名合法性校验（POST /common/infoModify/verify_username）。
     * 三个资料页均以相对路径调用本端点；查 student 表，成功写 session("sid")，仅回显校验结果。
     */
    // 链路：三页 infoModify 页面的 #username 输入框 input/propertychange → verifyUsername()（仅做提示，不阻塞保存）
    //       → POST /common/infoModify/verify_username（JSON: {username}）
    //       → 本方法查 student(username,password)，命中则写 session("sid")
    //       → {code:200,message:"用户名合法。"} / {code:1,message:"不存在该用户名。"}；注意：无角色校验，教师/助教页也会走本端点
    @PostMapping(value = "/common/infoModify/verify_username", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyUsername(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        List<Map<String, Object>> rows =
                jdbc.queryForList("SELECT sid,password FROM student WHERE username=?",
                        SetaUtil.getStr(json, "username"));
        if (!rows.isEmpty()) {
            session.setAttribute("sid", ((Number) rows.get(0).get("sid")).intValue());
            return SetaUtil.json("code", 200, "message", "用户名合法。");
        }
        return SetaUtil.json("code", 1, "message", "不存在该用户名。");
    }

    /** 发送短信验证码（POST /common/infoModify/send_message）：生成 6 位码写 session 并输出日志 */
    // 链路：三页 infoModify 页面换绑手机时点“发送短信验证码” #sendMessage → sendMessage()
    //       → POST /common/infoModify/send_message（JSON: {phone}）
    //       → VerifyCodeService.sendSmsCode：本地生成 6 位码写 session(phone/phoneCode) 并 log.info 输出（不调用网易云信）
    //       → {code:200,message:"发送成功。"} → 页面启动 120 秒倒计时；无角色校验
    @PostMapping(value = "/common/infoModify/send_message", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sendMessage(@RequestBody String raw, HttpSession session) {
        return verifyCodeService.sendSmsCode(session, SetaUtil.getStr(SetaUtil.parseJson(raw), "phone"));
    }

    /** 校验短信验证码（POST /common/infoModify/verify_phone）：比对 session 中的 phoneCode */
    // 链路：三页 infoModify 页面的 #phoneCode 输入满 4 位 → verifyPhone()（JSON 里还带 phone，但服务端只取 phoneCode）
    //       → POST /common/infoModify/verify_phone
    //       → VerifyCodeService.checkSmsCode 比对 session(phoneCode)
    //       → {code:200,message:"验证成功。"} / {code:1,message:"验证失败。"} → 页面置 phone_en，决定 submitInfo() 能否提交新手机号
    @PostMapping(value = "/common/infoModify/verify_phone", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyPhone(@RequestBody String raw, HttpSession session) {
        return verifyCodeService.checkSmsCode(session, SetaUtil.getStr(SetaUtil.parseJson(raw), "phoneCode"));
    }

    /** 发送邮箱验证码（POST /common/infoModify/send_mail）：body 写 session(mailCode)、mail 写 session(mail) */
    // 链路：三页 infoModify 页面换绑邮箱时点“发送验证邮件” #sendMail → sendMail()（前端自己随机出 6 位码放进 body）
    //       → POST /common/infoModify/send_mail（JSON: {subject,body,mail}）
    //       → VerifyCodeService.sendMailCode：body 写 session(mailCode)、mail 写 session(mail)，log.info 输出（不连 163 SMTP）
    //       → {code:200,message:"发送成功。"} → 页面启动倒计时；无角色校验
    @PostMapping(value = "/common/infoModify/send_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sendMail(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        return verifyCodeService.sendMailCode(session,
                SetaUtil.getStr(json, "subject"), SetaUtil.getStr(json, "body"), SetaUtil.getStr(json, "mail"));
    }

    /** 校验邮箱验证码（POST /common/infoModify/verify_mail）：比对 session 中的 mailCode */
    // 链路：三页 infoModify 页面的 #mailCode 输入满 6 位 → verifyMail()
    //       → POST /common/infoModify/verify_mail（JSON: {mailCode}）
    //       → VerifyCodeService.checkMailCode 比对 session(mailCode)
    //       → {code:200,message:"验证成功。"} / {code:1,message:"验证失败。"} → 页面置 mail_en，决定 submitInfo() 能否提交新邮箱
    @PostMapping(value = "/common/infoModify/verify_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyMail(@RequestBody String raw, HttpSession session) {
        return verifyCodeService.checkMailCode(session, SetaUtil.getStr(SetaUtil.parseJson(raw), "mailCode"));
    }
}
