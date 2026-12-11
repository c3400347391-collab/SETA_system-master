package com.seta.common;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 验证码公共服务 —— 被 register、infoModify、passwordModify 三个模块的
 * send_message / verify_phone / send_mail / verify_mail 共用。
 *
 * <p>发送方式：短信与邮件均不在本地真正下发，而是把验证码输出到日志（log.info），
 * 验证码存 HttpSession 供后续校验。session 键名：phone / phoneCode / mail / mailCode。</p>
 *
 * <p><b>接口链路总览（本类@Service 不直接暴露端点，全部由三个 Controller 转调）：</b></p>
 * <ul>
 *   <li>static/common/register/register.html「发送短信验证码」→ POST /common/register/send_message
 *       → RegisterController#sendMessage → {@code sendSmsCode()} → session(phone/phoneCode) + 日志</li>
 *   <li>register.html「发送验证邮件」→ POST /common/register/send_mail
 *       → RegisterController#sendMail → {@code sendMailCode()} → session(mail/mailCode) + 日志</li>
 *   <li>register.html #phoneCode / #mailCode 输入 → POST /common/register/verify_phone、verify_mail
 *       → RegisterController#verifyPhone / #verifyMail → {@code checkSmsCode()} / {@code checkMailCode()}</li>
 *   <li>static/common/infoModify/*.html 的发送/校验验证码按钮 → 同名 send_message / verify_phone
 *       / send_mail / verify_mail（InfoModifyController）→ 同样转入本类四个方法</li>
 *   <li>static/common/passwordModify/find_pwd.html → POST /common/passwordModify/send_message、
 *       send_mail、verify_phone、verify_mail、verified_phone、verified_mail
 *       → PasswordModifyController 转调本类 → 校验结果再写入 passwordResetVerified</li>
 *   <li>数据表：无（验证码只存 HttpSession，不落库）；短信/邮件不真实下发，验证码经日志输出</li>
 * </ul>
 */
@Service
public class VerifyCodeService {

    private static final Logger log = LoggerFactory.getLogger(VerifyCodeService.class);

    /**
     * 发送短信验证码 —— 本地生成 6 位数字验证码，写入 session 并打印到日志。
     *
     * 对应端点：三个目录下的 send_message（register/infoModify/passwordModify）
     */
    // 被 RegisterController#sendMessage、PasswordModifyController#sendMessage（及 InfoModify 同名端点）转调
    public Map<String, Object> sendSmsCode(HttpSession session, String phone) {
        StringBuilder code = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            code.append(ThreadLocalRandom.current().nextInt(10));
        }
        // 手机号与验证码一并存入 session，供后续比对
        session.setAttribute("phone", phone);
        session.setAttribute("phoneCode", code.toString());
        log.info("[短信验证码-日志发送] 手机号: {}，验证码: {}（通过短信服务发送）",
                phone, code);
        // 返回 JSON code=200，前端只判 data.code
        return SetaUtil.json("code", 200, "message", "发送成功。");
    }

    /**
     * 校验短信验证码 —— 与 session 中保存的验证码比对。
     * 手机号不参与比对：找回密码页 find_pwd.html 中手机号输入框不存在，提交的
     * phone 可能为空，仅比对验证码即可完成校验。
     *
     * 对应端点：三个目录下的 verify_phone
     */
    // 被 RegisterController#verifyPhone、PasswordModifyController#verifyPhone/#verifiedPhone 转调
    // 返回 {"code":200,"message":"验证成功。"} 或 {"code":1,"message":"验证失败。"}
    public Map<String, Object> checkSmsCode(HttpSession session, String code) {
        Object savedCode = session.getAttribute("phoneCode");
        if (savedCode != null && savedCode.equals(code)) {
            return SetaUtil.json("code", 200, "message", "验证成功。");
        }
        return SetaUtil.json("code", 1, "message", "验证失败。");
    }

    /**
     * 发送邮件验证码 —— 验证码即前端生成的 body 字段，存入 session 并打印日志，
     * "发送"视为成功，返回 {"code":200,"message":"发送成功。"}。
     *
     * 对应端点：三个目录下的 send_mail
     */
    // 被 RegisterController#sendMail、PasswordModifyController#sendMail（及 InfoModify 同名端点）转调：
    // 验证码由前端生成后经 body 传入，这里只负责存 session 并打日志
    public Map<String, Object> sendMailCode(HttpSession session, String subject, String body, String mail) {
        // 验证码与收件邮箱一并存入 session，供后续比对
        session.setAttribute("mailCode", body);
        session.setAttribute("mail", mail);
        log.info("[邮件验证码-日志发送] 收件人: {}，主题: {}，验证码: {}（通过邮件服务发送）",
                mail, subject, body);
        return SetaUtil.json("code", 200, "message", "发送成功。");
    }

    /**
     * 校验邮件验证码 —— 比对 session(mailCode) 与前端提交的 code。
     *
     * 对应端点：三个目录下的 verify_mail，以及 passwordModify 的 verified_mail（见 PasswordModifyController 注释）
     */
    // 被 RegisterController#verifyMail、PasswordModifyController#verifyMail/#verifiedMail 转调
    // 返回 {"code":200,"message":"验证成功。"} 或 {"code":1,"message":"验证失败。"}
    public Map<String, Object> checkMailCode(HttpSession session, String code) {
        Object savedCode = session.getAttribute("mailCode");
        if (savedCode != null && savedCode.equals(code)) {
            return SetaUtil.json("code", 200, "message", "验证成功。");
        }
        return SetaUtil.json("code", 1, "message", "验证失败。");
    }
}
