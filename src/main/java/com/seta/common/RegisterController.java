package com.seta.common;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 注册模块 —— 提供用户名校验、短信/邮箱验证码发送与校验、提交注册端点
 * （验证码相关实现收敛在本类与 VerifyCodeService）。
 *
 * <p>前端页面：static/common/register/register.html（相对路径调用本类端点）。
 * 所有请求均为 POST，body 为 contentType "application/text" 的 JSON 串，
 * 返回 JSON 键名与 code 值与前端约定保持一致。</p>
 *
 * <p><b>自主注册开关</b>：调研问卷第 34 题 83% 认为「管理员统一导入，关闭自主注册」，
 * 因此新增配置项 {@code seta.register.enabled}（默认 false）。
 * 关闭时 register 直接拒绝，页面也不再展示注册入口。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/common/register/register.html #username 输入 → POST /common/register/verify_username
 *       → 本类 {@code verifyUsername()} → 查 student → 写 session("sid") → JSON code 200/1</li>
 *   <li>register.html「发送短信验证码」#sendMessage → POST /common/register/send_message
 *       → 本类 {@code sendMessage()} → VerifyCodeService 写 session(phone/phoneCode) 并打日志 → JSON code 200</li>
 *   <li>register.html #phoneCode 输入 → POST /common/register/verify_phone → {@code verifyPhone()}
 *       → 比对 session(phoneCode) → JSON code 200/1</li>
 *   <li>register.html「发送验证邮件」#sendMail → POST /common/register/send_mail → {@code sendMail()}
 *       → VerifyCodeService 写 session(mail/mailCode) → JSON code 200</li>
 *   <li>register.html #mailCode 输入 → POST /common/register/verify_mail → {@code verifyMail()}
 *       → 比对 session(mailCode) → JSON code 200/1</li>
 *   <li>register.html「提交注册」#submitInfo → POST /common/register/register → {@code register()}
 *       → 写 student_info(INSERT) + 更新 student(password/verified_email/verified_phone)
 *       → JSON code 200（页面 alert 后跳 ../login/login.html）/ code 403（自主注册关闭）/ code 1</li>
 *   <li>GET /common/register/status → {@code status()} → 读配置 seta.register.enabled → JSON body.enabled</li>
 * </ul>
 */
@RestController
public class RegisterController {

    private final JdbcTemplate jdbc;
    private final VerifyCodeService verifyCodeService;

    /** 是否允许学生自主注册，默认关闭（管理员统一导入账号） */
    @Value("${seta.register.enabled:false}")
    private boolean registerEnabled;

    public RegisterController(JdbcTemplate jdbc, VerifyCodeService verifyCodeService) {
        this.jdbc = jdbc;
        this.verifyCodeService = verifyCodeService;
    }

    /** 前端据此决定是否显示「注册」入口 */
    // 链路：无直接前端入口（当前 register.html 未调用；保留给前端判断是否展示「注册」入口）
    //       → GET /common/register/status → 本方法读配置 seta.register.enabled
    //       → 不查库 → JSON {"code":0,"message":"ok","body":{"enabled":bool,"message":..}}
    // 权限：公开接口
    @GetMapping(value = "/common/register/status", produces = "application/json;charset=UTF-8")
    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", registerEnabled);
        body.put("message", registerEnabled
                ? "开放自主注册"
                : "账号由管理员统一导入，如需账号请联系任课教师或教务管理员");
        return SetaUtil.json("code", 0, "message", "ok", "body", body);
    }

    /**
     * POST /common/register/verify_username
     * 输入 {username}；查 student 表验证用户名是否存在。
     * 存在：写 session("sid")（register 要用），
     * 返回 {"code":200,"message":"用户名合法。"}；
     * 不存在返回 {"code":1,"message":"不存在该用户名。"}。
     */
    // 链路：static/common/register/register.html #username 的 input propertychange → verifyUsername()
    //       → POST /common/register/verify_username → 本方法查 student 表
    //       → 命中写 session("sid")（后续 register 取用）→ JSON code 200；否则 code 1
    // 权限：公开接口；注册关闭时本端点仍可访问（只在 register 处拦截）
    @PostMapping(value = "/common/register/verify_username", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyUsername(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String username = SetaUtil.getStr(json, "username");

        List<Map<String, Object>> rows =
                jdbc.queryForList("SELECT sid,password FROM student WHERE username=?", username);
        if (!rows.isEmpty()) {
            // 写入本次校验通过的 sid，供 register 组装 student_info 使用
            session.setAttribute("sid", ((Number) rows.get(0).get("sid")).intValue());
            return SetaUtil.json("code", 200, "message", "用户名合法。");
        }
        return SetaUtil.json("code", 1, "message", "不存在该用户名。");
    }

    /**
     * POST /common/register/send_message
     * 输入 {phone}；委托 VerifyCodeService.sendSmsCode（日志输码 + session 保存）。
     */
    // 链路：static/common/register/register.html「发送短信验证码」#sendMessage → sendMessage()
    //       → POST /common/register/send_message → 本方法委托 VerifyCodeService.sendSmsCode
    //       → 写 session(phone/phoneCode) 并把验证码打到日志，不查库 → JSON {"code":200,"message":"发送成功。"}
    // 权限：公开接口；页面再按 success 启动 120 秒倒计时
    @PostMapping(value = "/common/register/send_message", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sendMessage(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        return verifyCodeService.sendSmsCode(session, SetaUtil.getStr(json, "phone"));
    }

    /**
     * POST /common/register/verify_phone
     * 输入 {phone, phoneCode}；委托 VerifyCodeService.checkSmsCode 比对 session(phoneCode)。
     * 成功 {"code":200,"message":"验证成功。"}，失败 {"code":1,"message":"验证失败。"}。
     */
    // 链路：static/common/register/register.html #phoneCode 输入超过 4 位触发 verifyPhone()
    //       → POST /common/register/verify_phone → 本方法委托 VerifyCodeService.checkSmsCode
    //       → 与 session(phoneCode) 比对（不查库）→ JSON code 200 显示「验证成功」/ code 1「验证失败」
    // 权限：公开接口
    @PostMapping(value = "/common/register/verify_phone", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyPhone(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        return verifyCodeService.checkSmsCode(session, SetaUtil.getStr(json, "phoneCode"));
    }

    /**
     * POST /common/register/send_mail
     * 输入 {subject, body, mail}（body 即前端生成的邮箱验证码），委托 VerifyCodeService.sendMailCode。
     */
    // 链路：static/common/register/register.html「发送验证邮件」#sendMail（前端本地生成 6 位 mailCode）
    //       → POST /common/register/send_mail {subject,body,mail} → 本方法委托 VerifyCodeService.sendMailCode
    //       → 写 session(mail/mailCode) 并打日志，不查库 → JSON {"code":200,"message":"发送成功。"}
    // 权限：公开接口
    @PostMapping(value = "/common/register/send_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sendMail(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        return verifyCodeService.sendMailCode(session,
                SetaUtil.getStr(json, "subject"), SetaUtil.getStr(json, "body"), SetaUtil.getStr(json, "mail"));
    }

    /**
     * POST /common/register/verify_mail
     * 输入 {mailCode}；与 session(mailCode) 比对校验（见 VerifyCodeService）。
     */
    // 链路：static/common/register/register.html #mailCode 输入满 6 位触发 verifyMail()
    //       → POST /common/register/verify_mail {mailCode} → 本方法委托 VerifyCodeService.checkMailCode
    //       → 与 session(mailCode) 比对 → JSON code 200 / code 1 → 页面写 #mailResult
    // 权限：公开接口
    @PostMapping(value = "/common/register/verify_mail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> verifyMail(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        return verifyCodeService.checkMailCode(session, SetaUtil.getStr(json, "mailCode"));
    }

    /**
     * POST /common/register/register
     * 输入 {username,name,gender,college,major,password,phone,mail}。
     * 处理逻辑：
     * 1) sid 取自 verify_username 写入的 session("sid")；
     * 2) gender："male"→'m'，否则 'f'（小写，与 infoModify 的大写不同）；
     * 3) 密码 md5 后存 student 表；
     * 4) INSERT INTO student_info VALUES(?,?,?,?,?,?,?)（列序 sid,name,gender,phone,email,college,major）；
     * 5) UPDATE student SET password=?, verified_email=1, verified_phone=1 WHERE sid=?
     *    （建库脚本该列名为 verified_email，此处按建库脚本列名书写）。
     * 成功 {"code":200,"message":"注册成功。"}；失败 {"code":1,"message":"注册失败"}（"失败"后无句号）。
     */
    // 链路：static/common/register/register.html「提交注册」#submitInfo → submitInfo()
    //       → POST /common/register/register {username,name,gender,college,major,password,phone,mail}
    //       → 本方法写 student_info(INSERT) + UPDATE student(password=md5,verified_email=1,verified_phone=1)
    //       → JSON code 200（页面 alert 后跳 ../login/login.html）/ 403（自主注册已关闭）/ 1（注册失败）
    // 权限：公开接口，但受 seta.register.enabled 开关拦截；sid 取自 verify_username 写入的 session
    @PostMapping(value = "/common/register/register", produces = "application/json;charset=UTF-8")
    public Map<String, Object> register(@RequestBody String raw, HttpSession session) {
        // 问卷第 34 题：83% 要求关闭自主注册，账号由管理员统一导入
        if (!registerEnabled) {
            return SetaUtil.json("code", 403,
                    "message", "系统已关闭自主注册，账号由管理员统一导入，请联系任课教师或教务管理员");
        }
        Map<String, Object> json = SetaUtil.parseJson(raw);

        Object sidObj = session.getAttribute("sid");
        int sid = sidObj instanceof Number n ? n.intValue() : 0;
        String name = SetaUtil.getStr(json, "name");
        // 性别取值：前端传 male/female，入库存 'm'/'f'
        String gender = "male".equals(SetaUtil.getStr(json, "gender")) ? "m" : "f";
        String college = SetaUtil.getStr(json, "college");
        String major = SetaUtil.getStr(json, "major");
        // 密码规则：长度大于 6 位，且必须同时包含字母和数字
        String rawPassword = SetaUtil.getStr(json, "password");
        if (!isValidPassword(rawPassword)) {
            return SetaUtil.json("code", 1, "message", "密码需大于6位，且必须同时包含字母和数字");
        }
        // 注册用 MD5 存密码（与既有账号数据保持一致）
        String password = SetaUtil.md5(rawPassword);
        String phone = SetaUtil.getStr(json, "phone");
        String mail = SetaUtil.getStr(json, "mail");

        try {
            // 先写 student_info 资料，再更新 student 的密码与手机/邮箱验证标记，两步分开执行
            jdbc.update("INSERT INTO student_info VALUES (?,?,?,?,?,?,?)",
                    sid, name, gender, phone, mail, college, major);
            jdbc.update("UPDATE student SET password=?, verified_email=1, verified_phone=1 WHERE sid=?",
                    password, sid);
            return SetaUtil.json("code", 200, "message", "注册成功。");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "message", "注册失败");
        }
    }

    /** 密码规则：长度大于 6 位，且同时包含字母和数字；被 register() 在写库前调用，
     *  与 register.html 前端正则 /^(?=.*[A-Za-z])(?=.*\d).{7,}$/ 保持一致 */
    private static boolean isValidPassword(String pwd) {
        if (pwd == null || pwd.length() <= 6) {
            return false;
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (char c : pwd.toCharArray()) {
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            }
        }
        return hasLetter && hasDigit;
    }
}
