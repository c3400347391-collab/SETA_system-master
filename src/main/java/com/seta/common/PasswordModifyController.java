package com.seta.common;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 找回密码模块 —— 提供身份查询、验证码发送/校验、重置密码端点
 * （验证码与邮件相关逻辑落在 VerifyCodeService）。
 *
 * <p>前端页面：static/common/passwordModify/find_pwd.html。
 * 注意：find_pwd.html 的 phone_submit/mail_submit 调用的 URL 是
 * "verified_phone" / "verified_mail"（无扩展名）；为使"发送验证码→校验→重置密码"
 * 链路完整可用，按前端期望（{phone,code}/{mail,code}，判 data.code==200）
 * 提供这两个端点，校验逻辑与 verify_phone / verify_mail 等效。</p>
 *
 * <p><b>接口链路总览（前端均为 static/common/passwordModify/find_pwd.html，两个 tab：
 * 「手机身份验证」#phonePanel 与「邮箱身份验证」#mailPanel）：</b></p>
 * <ul>
 *   <li>#username_1 输入 / #group_1 切换 → POST /common/passwordModify/find_phone
 *       → 本类 {@code findPhone()} → 查 teacher/student+student_info/ta_info → 记 session → JSON {"code":200,"phone":..}</li>
 *   <li>#username_2 输入 / #group_2 切换 → POST /common/passwordModify/find_mail
 *       → {@code findMail()} → 同上（学生需 verified_phone+verified_email 均为 1）→ JSON {"code":200,"mail":..}</li>
 *   <li>#sendMessage（手机 tab）→ POST /common/passwordModify/send_message → {@code sendMessage()}
 *       → 校验 session 中待找回账号的手机号 → VerifyCodeService 打日志存 session → JSON code 200</li>
 *   <li>#sendMail（邮箱 tab）→ POST /common/passwordModify/send_mail → {@code sendMail()}
 *       → 校验待找回账号邮箱 → VerifyCodeService 存 session(mailCode) → JSON code 200</li>
 *   <li>#submit_1 → POST /common/passwordModify/verified_phone → {@code verifiedPhone()} → 比对 session(phoneCode)
 *       → 置 session(passwordResetVerified=true) → 前端在 #phonePanel 内注入新密码表单</li>
 *   <li>#submit_2 → POST /common/passwordModify/verified_mail → {@code verifiedMail()} → 同上（邮箱）</li>
 *   <li>#reset_1 / #reset_2 → POST /common/passwordModify/reset_pwd → {@code resetPwd()}
 *       → UPDATE 对应登录表 password（明文存储）→ JSON code 200/1 → alert 后跳 ../login/login.html</li>
 *   <li>POST /common/passwordModify/verify_phone、verify_mail：保留的验证码校验端点，
 *       当前 find_pwd.html 未直接调用（页面走 verified_phone / verified_mail）</li>
 * </ul>
 */
@RestController
public class PasswordModifyController {

    private static final String RESET_USERNAME = "passwordResetUsername";
    private static final String RESET_GROUP = "passwordResetGroup";
    private static final String RESET_CONTACT = "passwordResetContact";
    private static final String RESET_METHOD = "passwordResetMethod";
    private static final String RESET_VERIFIED = "passwordResetVerified";

    private final JdbcTemplate jdbc;
    private final VerifyCodeService verifyCodeService;

    public PasswordModifyController(JdbcTemplate jdbc, VerifyCodeService verifyCodeService) {
        this.jdbc = jdbc;
        this.verifyCodeService = verifyCodeService;
    }

    /**
     * POST /common/passwordModify/find_mail
     * 输入 {username, group}（group ∈ teacher/student/ta_assist）。
     * 逻辑：按 group 查对应登录表得到 id（teacher.tid / student.sid / ta_assist.taid）；
     * 查不到返回 {"code":1,"message":"不存在该用户名。"}；
     * teacher：取 teacher.email → {"code":200,"message":"合法用户名","mail":..}（mail 输出为字符串）；
     * student：先查 student.verified_phone & verified_email（bit(1)，Java 返回 Boolean，
     *   按 0/1 布尔语义判断），两者都为真才取 student_info.email，否则
     *   {"code":1,"message":"未认证用户"}；
     * ta_assist：取 ta_info.email（按 taid）。
     */
    // 链路：find_pwd.html「邮箱身份验证」tab 的 #username_2 输入、#group_2 切换 → verify_mail()
    //       → POST /common/passwordModify/find_mail {username,group}
    //       → 查 teacher.email / student.verified_* + student_info.email / ta_info.email，记 session 待验证账号
    //       → JSON {"code":200,"message":"合法用户名","mail":..} 或 code 1（不存在/未认证/未绑定邮箱）
    // 权限：公开接口
    @PostMapping(value = "/common/passwordModify/find_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> findMail(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String username = SetaUtil.getStr(json, "username");
        String group = SetaUtil.getStr(json, "group");

        Integer id = findIdByUsername(username, group);
        if (id == null) {
            return SetaUtil.json("code", 1, "message", "不存在该用户名。");
        }
        switch (group) {
            case "teacher": {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT email FROM teacher WHERE tid=?", id);
                return prepareReset(session, username, group,
                        rows.isEmpty() ? "" : SetaUtil.getStr(rows.get(0), "email"), "mail");
            }
            case "student": {
                List<Map<String, Object>> vRows = jdbc.queryForList(
                        "SELECT verified_phone, verified_email FROM student WHERE sid=?", id);
                if (vRows.isEmpty() || !asBool(vRows.get(0).get("verified_phone"))
                        || !asBool(vRows.get(0).get("verified_email"))) {
                    return SetaUtil.json("code", 1, "message", "未认证用户");
                }
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT email FROM student_info WHERE sid=?", id);
                return prepareReset(session, username, group,
                        rows.isEmpty() ? "" : SetaUtil.getStr(rows.get(0), "email"), "mail");
            }
            case "ta_assist": {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT email FROM ta_info WHERE taid=?", id);
                return prepareReset(session, username, group,
                        rows.isEmpty() ? "" : SetaUtil.getStr(rows.get(0), "email"), "mail");
            }
            default:
                return SetaUtil.json("code", 1, "message", "未认证用户");
        }
    }

    /**
     * POST /common/passwordModify/find_phone
     * 逻辑与 find_mail 完全对称（返回键为 "phone"：teacher 取 teacher.phone、
     * student 校验通过后取 student_info.phone、ta_assist 取 ta_info.phone）。
     */
    // 链路：find_pwd.html「手机身份验证」tab 的 #username_1 输入、#group_1 切换 → verify_phone()
    //       → POST /common/passwordModify/find_phone {username,group}
    //       → 查 teacher.phone / student.verified_* + student_info.phone / ta_info.phone，记 session 待验证账号
    //       → JSON {"code":200,"message":"合法用户名","phone":..} 或 code 1（不存在/未认证/未绑定手机号）
    // 权限：公开接口
    @PostMapping(value = "/common/passwordModify/find_phone", produces = "application/json;charset=UTF-8")
    public Map<String, Object> findPhone(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String username = SetaUtil.getStr(json, "username");
        String group = SetaUtil.getStr(json, "group");

        Integer id = findIdByUsername(username, group);
        if (id == null) {
            return SetaUtil.json("code", 1, "message", "不存在该用户名。");
        }
        switch (group) {
            case "teacher": {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT phone FROM teacher WHERE tid=?", id);
                return prepareReset(session, username, group,
                        rows.isEmpty() ? "" : SetaUtil.getStr(rows.get(0), "phone"), "phone");
            }
            case "student": {
                List<Map<String, Object>> vRows = jdbc.queryForList(
                        "SELECT verified_phone, verified_email FROM student WHERE sid=?", id);
                if (vRows.isEmpty() || !asBool(vRows.get(0).get("verified_phone"))
                        || !asBool(vRows.get(0).get("verified_email"))) {
                    return SetaUtil.json("code", 1, "message", "未认证用户");
                }
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT phone FROM student_info WHERE sid=?", id);
                return prepareReset(session, username, group,
                        rows.isEmpty() ? "" : SetaUtil.getStr(rows.get(0), "phone"), "phone");
            }
            case "ta_assist": {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT phone FROM ta_info WHERE taid=?", id);
                return prepareReset(session, username, group,
                        rows.isEmpty() ? "" : SetaUtil.getStr(rows.get(0), "phone"), "phone");
            }
            default:
                return SetaUtil.json("code", 1, "message", "未认证用户");
        }
    }

    /**
     * POST /common/passwordModify/reset_pwd
     * 输入 {username, group, newPassword}。先校验 session 中的验证标记与账号/身份是否一致（防越权），
     * 再按 group UPDATE 对应登录表 password=?（新密码原样存储、不做 md5）。
     * 成功 {"code":200,"message":"修改成功。"}；失败 {"code":1,"message":"修改失败。"}；
     * 未完成身份验证返回 {"code":1,"message":"请先完成身份验证。"}。
     */
    // 链路：find_pwd.html 手机 tab 验证通过后注入的「确定」#reset_1 → phone_reset()；
    //       邮箱 tab 的 #reset_2 → mail_reset() → POST /common/passwordModify/reset_pwd {username,group,newPassword}
    //       → 先查 session(passwordResetVerified/Username/Group) 防越权，再 UPDATE teacher/student/ta_assist.password（明文）
    //       → JSON code 200「修改成功。」/ code 1「修改失败。」「请先完成身份验证。」；前端 alert 后跳 ../login/login.html
    // 权限：公开接口，但必须由本会话先通过 verified_phone/verified_mail 校验（session 标记）
    @PostMapping(value = "/common/passwordModify/reset_pwd", produces = "application/json;charset=UTF-8")
    public Map<String, Object> resetPwd(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String username = SetaUtil.getStr(json, "username");
        String group = SetaUtil.getStr(json, "group");
        String newPassword = SetaUtil.getStr(json, "newPassword");

        if (!Boolean.TRUE.equals(session.getAttribute(RESET_VERIFIED))
                || !username.equals(String.valueOf(session.getAttribute(RESET_USERNAME)))
                || !group.equals(String.valueOf(session.getAttribute(RESET_GROUP)))) {
            return SetaUtil.json("code", 1, "message", "请先完成身份验证。");
        }
        if (newPassword == null || newPassword.isBlank()) {
            return SetaUtil.json("code", 1, "message", "新密码不能为空。");
        }

        String table;
        String idColumn;
        if ("teacher".equals(group)) {
            table = "teacher";
            idColumn = "tid";
        } else if ("student".equals(group)) {
            table = "student";
            idColumn = "sid";
        } else if ("ta_assist".equals(group)) {
            table = "ta_assist";
            idColumn = "taid";
        } else {
            return SetaUtil.json("code", 1, "message", "修改失败。");
        }

        Integer id = findIdByUsername(username, group);
        if (id == null) {
            clearReset(session);
            return SetaUtil.json("code", 1, "message", "修改失败。");
        }
        try {
            int updated = jdbc.update("UPDATE " + table + " SET password=? WHERE " + idColumn + "=?",
                    newPassword, id);
            clearReset(session);
            return updated == 1
                    ? SetaUtil.json("code", 200, "message", "修改成功。")
                    : SetaUtil.json("code", 1, "message", "修改失败。");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "message", "修改失败。");
        }
    }

    /**
     * POST /common/passwordModify/send_message
     * 输入 {phone}；先确认 session 待找回账号，再委托 VerifyCodeService.sendSmsCode（日志输码 + session 保存）。
     */
    // 链路：find_pwd.html 手机 tab「发送验证码」#sendMessage → 匿名函数内 $.ajax("send_message")
    //       → POST /common/passwordModify/send_message {phone}
    //       → 先用 session(passwordResetMethod/Contact) 确认已通过 find_phone 选定账号，再委托 VerifyCodeService.sendSmsCode
    //       → JSON code 200「发送成功。」/ code 1「请先确认需要找回密码的账号。」（页面只按 HTTP 成功启动倒计时）
    // 权限：公开接口，受 session 待验证账号约束
    @PostMapping(value = "/common/passwordModify/send_message", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sendMessage(@RequestBody String raw, HttpSession session) {
        String phone = SetaUtil.getStr(SetaUtil.parseJson(raw), "phone");
        if (!pendingMatches(session, "phone", phone)) {
            return SetaUtil.json("code", 1, "message", "请先确认需要找回密码的账号。");
        }
        return verifyCodeService.sendSmsCode(session, phone);
    }

    /**
     * POST /common/passwordModify/verify_phone
     * 输入 {phoneCode}；委托 VerifyCodeService.checkSmsCode 比对 session(phoneCode)。
     */
    // 链路：保留的验证码校验端点；find_pwd.html 当前未直接调用
    //       （页面的「确定」#submit_1 走 verified_phone）→ POST /common/passwordModify/verify_phone {phoneCode}
    //       → 委托 VerifyCodeService.checkSmsCode 比对 session(phoneCode) → JSON code 200「验证成功。」/ code 1「验证失败。」
    // 权限：公开接口
    @PostMapping(value = "/common/passwordModify/verify_phone", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyPhone(@RequestBody String raw, HttpSession session) {
        return verifyCodeService.checkSmsCode(session, SetaUtil.getStr(SetaUtil.parseJson(raw), "phoneCode"));
    }

    /**
     * POST /common/passwordModify/send_mail
     * 输入 {subject, body, mail}；先校验 session 待找回邮箱，再委托 VerifyCodeService.sendMailCode（日志发送 + session 保存）。
     */
    // 链路：find_pwd.html 邮箱 tab「发送验证码」#sendMail → $.ajax("send_mail")
    //       → POST /common/passwordModify/send_mail {subject,body,mail} → 先按 session 待找回邮箱校验，再委托 VerifyCodeService.sendMailCode
    //       → 写 session(mail/mailCode) 并打日志 → JSON code 200「发送成功。」/ code 1「请先确认需要找回密码的账号。」
    // 权限：公开接口，受 session 待验证账号约束
    @PostMapping(value = "/common/passwordModify/send_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sendMail(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String mail = SetaUtil.getStr(json, "mail");
        if (!pendingMatches(session, "mail", mail)) {
            return SetaUtil.json("code", 1, "message", "请先确认需要找回密码的账号。");
        }
        String code = String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        return verifyCodeService.sendMailCode(session,
                SetaUtil.getStr(json, "subject"), code, mail);
    }

    /**
     * POST /common/passwordModify/verify_mail
     * 输入 {mailCode}；委托 VerifyCodeService.checkMailCode 比对 session(mailCode)。
     */
    // 链路：保留的验证码校验端点；find_pwd.html 当前未直接调用（走 verified_mail）
    //       → POST /common/passwordModify/verify_mail {mailCode} → 委托 VerifyCodeService.checkMailCode
    //       → 与 session(mailCode) 比对 → JSON code 200「验证成功。」/ code 1「验证失败。」
    // 权限：公开接口
    @PostMapping(value = "/common/passwordModify/verify_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyMail(@RequestBody String raw, HttpSession session) {
        return verifyCodeService.checkMailCode(session, SetaUtil.getStr(SetaUtil.parseJson(raw), "mailCode"));
    }

    /**
     * find_pwd.html phone_submit 调用的 "verified_phone"端点：
     * 输入 {phone, code}，校验通过返回 {"code":200,...} 后前端才显示重置密码表单。
     * 校验逻辑与 verify_phone 等效。
     */
    // 链路：find_pwd.html 手机 tab「确定」#submit_1 → phone_submit() → POST /common/passwordModify/verified_phone {phone,code}
    //       → 本方法用 code 调 VerifyCodeService.checkSmsCode（比对 session(phoneCode)）→ markVerified 置 session 已验证
    //       → JSON code 200 时前端清空 #phonePanel 并注入「输入新密码/重复密码 + 确定」表单（#reset_1）
    //       → code≠200 时页面 alert「您输入的验证码有误！」
    // 权限：公开接口
    @PostMapping(value = "/common/passwordModify/verified_phone", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifiedPhone(@RequestBody String raw, HttpSession session) {
        Map<String, Object> result = verifyCodeService.checkSmsCode(
                session, SetaUtil.getStr(SetaUtil.parseJson(raw), "code"));
        return markVerified(session, "phone", result);
    }

    /**
     * find_pwd.html mail_submit 调用的 "verified_mail"端点：
     * 输入 {mail, code}，校验逻辑与 verify_mail 等效。
     */
    // 链路：find_pwd.html 邮箱 tab「确定」#submit_2 → mail_submit() → POST /common/passwordModify/verified_mail {mail,code}
    //       → 本方法用 code 调 VerifyCodeService.checkMailCode（比对 session(mailCode)）→ markVerified 置 session 已验证
    //       → JSON code 200 时前端清空 #mailPanel 并注入「输入新密码/重复密码 + 确定」表单（#reset_2）
    //       → code≠200 时页面 alert「您输入的验证码有误！」
    // 权限：公开接口
    @PostMapping(value = "/common/passwordModify/verified_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifiedMail(@RequestBody String raw, HttpSession session) {
        Map<String, Object> result = verifyCodeService.checkMailCode(
                session, SetaUtil.getStr(SetaUtil.parseJson(raw), "code"));
        return markVerified(session, "mail", result);
    }

    /** 记录本次找回密码的账号与绑定联系方式，验证通过前不允许重置。
     *  被 findMail() / findPhone() 在查到联系方式后调用，写 session(passwordResetUsername/Group/Contact/Method/Verified) */
    private Map<String, Object> prepareReset(HttpSession session, String username, String group,
                                             String contact, String method) {
        if (contact == null || contact.isBlank()) {
            return SetaUtil.json("code", 1, "message",
                    "mail".equals(method) ? "未绑定邮箱。" : "未绑定手机号。");
        }
        session.setAttribute(RESET_USERNAME, username);
        session.setAttribute(RESET_GROUP, group);
        session.setAttribute(RESET_CONTACT, contact);
        session.setAttribute(RESET_METHOD, method);
        session.setAttribute(RESET_VERIFIED, Boolean.FALSE);
        return SetaUtil.json("code", 200, "message", "合法用户名", method, contact);
    }

    // 被 sendMessage()/sendMail() 调用：确认本次要发送验证码的手机号/邮箱与 session 待找回账号一致
    private boolean pendingMatches(HttpSession session, String method, String contact) {
        return method.equals(String.valueOf(session.getAttribute(RESET_METHOD)))
                && contact != null
                && contact.equals(String.valueOf(session.getAttribute(RESET_CONTACT)));
    }

    // 被 verifiedPhone()/verifiedMail() 调用：验证码校验通过且方式匹配时，
    // 把 session(passwordResetVerified) 置 true，reset_pwd 据此放行改密
    private Map<String, Object> markVerified(HttpSession session, String method,
                                             Map<String, Object> result) {
        if (Integer.valueOf(200).equals(result.get("code"))
                && method.equals(String.valueOf(session.getAttribute(RESET_METHOD)))) {
            session.setAttribute(RESET_VERIFIED, Boolean.TRUE);
        }
        return result;
    }

    // 被 resetPwd() 在改密成功/失败后调用：清掉 passwordReset* 与 phoneCode/mailCode，
    // 保证一次会话只能重置一次，防止重放
    private void clearReset(HttpSession session) {
        session.removeAttribute(RESET_USERNAME);
        session.removeAttribute(RESET_GROUP);
        session.removeAttribute(RESET_CONTACT);
        session.removeAttribute(RESET_METHOD);
        session.removeAttribute(RESET_VERIFIED);
        session.removeAttribute("phoneCode");
        session.removeAttribute("mailCode");
    }

    /** 按 group 查登录表主键（teacher.tid / student.sid / ta_assist.taid）；查不到返回 null。
     *  被 findMail()/findPhone()/resetPwd() 调用，group 取 teacher→tid / student→sid / ta_assist→taid */
    private Integer findIdByUsername(String username, String group) {
        String sql;
        if ("teacher".equals(group)) {
            sql = "SELECT tid,password FROM teacher WHERE username=?";
        } else if ("student".equals(group)) {
            sql = "SELECT sid,password FROM student WHERE username=?";
        } else if ("ta_assist".equals(group)) {
            sql = "SELECT taid,password FROM ta_assist WHERE username=?";
        } else {
            return null;
        }
        List<Map<String, Object>> rows = jdbc.queryForList(sql, username);
        return rows.isEmpty() ? null : ((Number) rows.get(0).values().iterator().next()).intValue();
    }

    /** bit(1) 列经 queryForList 返回 Boolean；兼容 0/1 数字与 "0"/"1" 字符串（按 0/1 布尔语义判断）。
     *  被 findMail()/findPhone() 在判断 student.verified_phone / verified_email 时调用 */
    private static boolean asBool(Object v) {
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof Number n) {
            return n.intValue() != 0;
        }
        return v != null && !"0".equals(String.valueOf(v));
    }
}
