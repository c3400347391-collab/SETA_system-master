package com.seta.admin;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * 管理员登录 / 登出。
 *
 * <p>本类覆盖的管理端入口：</p>
 * <ul>
 *   <li>admin/index —— 管理端登录页（GET 渲染）</li>
 *   <li>admin/admin_login —— 登录处理（POST）</li>
 *   <li>admin/admin_logout —— 登出（GET）</li>
 * </ul>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>门户首页 static/index.html 的「管理员登录」链接（admin/index）、各管理页登录态失效后
 *       {@link AdminPageUtil#logged(HttpSession)} 判假产生的 redirect:/admin/index、登出后的重定向
 *       → GET /admin/index（同时兼容 /admin/index）→ 本类 {@link #index()}
 *       → 渲染 templates/admin/index.html（登录表单，无登录校验，不查表）</li>
 *   <li>templates/admin/index.html 的 &lt;form method="post" action="admin_login"&gt;（字段 username/password）
 *       → POST /admin/admin_login → 本类 {@link #login(String, String, HttpSession)}
 *       → 查 admin 表（aid/username/password 明文比对）→ 成功写 session 后 302 /admin/admin_main；
 *       失败或异常输出 alert 片段并 window.location.href='index'</li>
 *   <li>管理端导航片段 templates/admin/fragments.html 的「登出」链接（admin_logout）
 *       → GET /admin/admin_logout → 本类 {@link #logout(HttpSession)}
 *       → 清 session 的 username/userName → 302 /admin/index（登录页）</li>
 * </ul>
 * <p>数据表：admin。权限：本类三个端点自身都不校验登录态，
 * 其它管理页的登录校验统一由 {@link AdminPageUtil#logged(HttpSession)} 完成。</p>
 */
@Controller
public class AdminLoginPage {

    private final JdbcTemplate jdbc;

    public AdminLoginPage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 管理端登录页 —— GET /admin/index。
     * 页面为纯静态登录表单（不校验登录态），表单 method=post action=admin_login，
     * 字段 username / password，标题“管理员，请登录！”。
     */
    // 链路：门户首页 static/index.html 的「管理员登录」链接（admin/index）、
    //       各管理页 AdminPageUtil.logged() 判假后的 redirect:/admin/index、登出 logout() 的重定向；
    //       功能：只渲染登录表单模板 templates/admin/index.html（表单 post 到 admin_login，字段 username/password）；
    //       权限：无需登录态；去向：HTML 模板，不访问数据表、不产生跳转。
    @GetMapping("/admin/index")
    public String index() {
        return "admin/index";
    }

    /**
     * 登录处理 —— POST /admin/admin_login。
     *
     * <p>处理逻辑：</p>
     * <ul>
     *   <li>SQL：select aid from admin where username=? and password=?
     *       —— admin 表<b>明文</b>密码比对（不做哈希迁移，避免老数据无法登录）</li>
     *   <li>查询出错：输出 alert('Error!') 并回 index</li>
     *   <li>查到记录：session 写入 userType="admin"、username、userName、userID=aid，
     *       然后 302 跳转到 admin_main</li>
     *   <li>未查到：输出 alert('Wrong username or password! Re-login, please!') 回 index</li>
     * </ul>
     * 成功时为 302 跳转、失败时为 HTML 片段，故用 ResponseEntity 区分两种响应。
     */
    // 链路：templates/admin/index.html 的 <form method="post" action="admin_login">（字段 username/password）
    //       → POST /admin/admin_login → 本方法；
    //       功能：admin 表按 username+password 明文比对，命中则写 session（userType=admin/username/userName/userID=aid）；
    //       去向：成功 302 /admin/admin_main；失败 alert('Wrong username or password! Re-login, please!')、
    //       异常 alert('Error!')，两者均 window.location.href='index' 回登录页。无权限校验（登录入口本身）。
    @PostMapping("/admin/admin_login")
    public ResponseEntity<String> login(@RequestParam String username, @RequestParam String password,
                                        HttpSession session) {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select aid from admin where username=? and password=?", username, password);
            if (!rows.isEmpty()) {
                // 登录成功：写入 session userType=admin、username/userName=用户名、userID=aid（admin 表 aid 列）
                session.setAttribute("userType", "admin");
                session.setAttribute("username", username);
                session.setAttribute("userName", username);
                session.setAttribute("userID", rows.get(0).get("aid"));
                // 登录成功：302 跳转 admin_main
                return ResponseEntity.status(302).location(URI.create("/admin/admin_main")).build();
            }
            return AdminPageUtil.html(
                    AdminPageUtil.alert("Wrong username or password! Re-login, please!", "index"));
        } catch (Exception e) {
            // 查询异常时 alert('Error!') 回 index
            return AdminPageUtil.html(AdminPageUtil.alert("Error!", "index"));
        }
    }

    /**
     * 登出 —— GET /admin/admin_logout。
     * 逻辑：清空 session 的 username、userName（仅清空这两个键，userID/userType 不清理），
     * 然后重定向 index 登录页。
     */
    // 链路：管理端导航片段 templates/admin/fragments.html 的「登出」链接（admin_logout），
    //       所有引用该片段的管理页（admin_main/admin_course/admin_info 等）都会出现；
    //       功能：仅移除 session 的 username、userName（userID/userType 保留）；
    //       去向：302 重定向 /admin/index 登录页，不写任何数据表。
    @GetMapping("/admin/admin_logout")
    public String logout(HttpSession session) {
        session.removeAttribute("username");
        session.removeAttribute("userName");
        return "redirect:/admin/index";
    }
}
