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
 * 登录接口 —— POST /common/login/login
 *
 * <p>处理逻辑：</p>
 * <ul>
 *   <li>请求：POST 原始 JSON 串 {username, password, group}；
 *       group 取值 teacher / student / ta_assist</li>
 *   <li>分别在 teacher / student / ta_assist 表中按 username 查询并
 *       明文比对密码（沿用明文密码，不做哈希迁移，避免老数据登录失效）</li>
 *   <li>成功：session 写入 userID / userName / userType（TA 角色的
 *       userType 值为 "TA"），返回 {"code":200,...}</li>
 *   <li>密码错误：{"code":1,"message":"用户名合法。"}（沿用原文案）</li>
 *   <li>账户不存在：{"code":2,"message":"不存在该账户。"}</li>
 * </ul>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/common/login/login.html（登录按钮 #login 的 $.ajax，url 写相对路径 "login"）
 *       → POST /common/login/login → 本类 {@code login()} → 查 teacher / student / ta_assist
 *       → JSON {"code":200|1|2,"message":..} → 页面按 group 跳 ../../student/Course_list.html
 *       （学生）或 ../../teacher/teacher-center.html（教师/助教）</li>
 *   <li>static/index.html 首页登录卡（lgn_btn() → postJSON("common/login/login")）
 *       → 同一端点 → 成功时学生跳 student/Course_list.html、教师/助教跳 teacher/teacher-center.html</li>
 *   <li>写库：无（只读三张登录表比对密码）；写 session：userID / userName / userType</li>
 * </ul>
 */
@RestController
public class LoginController {

    private final JdbcTemplate jdbc;

    public LoginController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 链路：static/common/login/login.html 的 #login 点击（ajax url "login"）与 static/index.html 的 lgn_btn()
    //       均 POST /common/login/login → 按 group 查 teacher.tid / student.sid / ta_assist.taid 明文比对 password
    //       成功写 session(userID/userName/userType，助教为 "TA") → JSON code=200「登录成功。」/1「用户名合法。」/2「不存在该账户。」
    // 去向与权限：公开接口不校验登录态；前端按身份跳 ../../student/Course_list.html 或 ../../teacher/teacher-center.html
    @PostMapping(value = "/common/login/login", produces = "application/json;charset=UTF-8")
    public Map<String, Object> login(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        // 去掉复制/输入时可能带入的首尾空白，避免“账号密码明明正确却登录失败”
        String username = trim(SetaUtil.getStr(json, "username"));
        String pwd = trim(SetaUtil.getStr(json, "password"));
        String group = SetaUtil.getStr(json, "group");

        // ---------- 教师登录 ----------
        if ("teacher".equals(group)) {
            List<Map<String, Object>> rows =
                    jdbc.queryForList("select tid,password from teacher where username=?", username);
            if (!rows.isEmpty()) {
                int tid = ((Number) rows.get(0).get("tid")).intValue();
                String dbPwd = String.valueOf(rows.get(0).get("password"));
                if (dbPwd.equals(pwd)) {
                    setSession(session, tid, username, "teacher");
                    return SetaUtil.json("code", 200, "message", "登录成功。");
                }
                return SetaUtil.json("code", 1, "message", "用户名合法。");
            }
            return SetaUtil.json("code", 2, "message", "不存在该账户。");
        }

        // ---------- 学生登录 ----------
        if ("student".equals(group)) {
            List<Map<String, Object>> rows =
                    jdbc.queryForList("select sid,password from student where username=?", username);
            if (!rows.isEmpty()) {
                int sid = ((Number) rows.get(0).get("sid")).intValue();
                String dbPwd = String.valueOf(rows.get(0).get("password"));
                if (dbPwd.equals(pwd)) {
                    setSession(session, sid, username, "student");
                    return SetaUtil.json("code", 200, "message", "登录成功。");
                }
                return SetaUtil.json("code", 1, "message", "用户名合法。");
            }
            return SetaUtil.json("code", 2, "message", "不存在该账户。");
        }

        // ---------- 助教登录 ----------
        if ("ta_assist".equals(group)) {
            List<Map<String, Object>> rows =
                    jdbc.queryForList("select taid,password from ta_assist where username=?", username);
            if (!rows.isEmpty()) {
                int taid = ((Number) rows.get(0).get("taid")).intValue();
                String dbPwd = String.valueOf(rows.get(0).get("password"));
                if (dbPwd.equals(pwd)) {
                    setSession(session, taid, username, "TA");
                    return SetaUtil.json("code", 200, "message", "登录成功。");
                }
                return SetaUtil.json("code", 1, "message", "用户名合法。");
            }
            return SetaUtil.json("code", 2, "message", "不存在该账户。");
        }

        // group 不匹配任何身份分支时返回失败码，避免前端等待挂起
        return SetaUtil.json("code", 2, "message", "不存在该账户。");
    }

    /** null 安全的首尾空白清理；被 login() 用于 username / password（去除复制粘贴带入的空白） */
    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** 登录成功后写 session（userID / userName / userType）；被 login() 的三个身份分支调用，
     *  后续页面与 HomeRedirectController 依赖 userType 决定跳转落点 */
    private void setSession(HttpSession session, int id, String username, String userType) {
        session.setAttribute("userID", id);
        session.setAttribute("userName", username);
        session.setAttribute("userType", userType);
    }
}
