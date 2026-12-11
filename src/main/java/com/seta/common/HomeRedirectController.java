package com.seta.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 统一「返回主页」入口。
 *
 * <p>各页面左下角的「返回主页」按钮都指向 {@code /home}，
 * 由服务端按当前登录身份决定回到哪个主页，避免每个页面各自拼路径：</p>
 * <ul>
 *   <li>管理员 → /admin/admin_main</li>
 *   <li>教师 / 助教 → /teacher/teacher-center.html</li>
 *   <li>学生 → /student/Course_list.html</li>
 *   <li>未登录 / 游客 → /index.html</li>
 * </ul>
 *
 * <p>论坛单独登录时主站 session 也会写入 userType；若只有 BBS 的
 * identity，则按 identity 兜底，保证从论坛返回也有合理落点。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>各页面左下角“返回主页”按钮（由 static/js/seta-ui.js 统一注入，a.href='/home'）
 *       → GET /home → {@link #home(HttpServletRequest)} → 不发 SQL
 *       → 302：admin → /admin/admin_main；teacher|TA → /teacher/teacher-center.html；
 *       student → /student/Course_list.html；其余 → /index.html</li>
 *   <li>兼容无扩展名写法 GET /home（同一方法，浏览器/旧链接直接访问）</li>
 *   <li>无 JSON、无模板渲染；数据来源仅 session 的 userType / username / identity</li>
 * </ul>
 */
@Controller
public class HomeRedirectController {

    // 链路：任意页面 seta-ui.js 注入的“返回主页”按钮（href='/home'），或地址栏直接访问 /home
    //       → GET /home，读取 session(userType/username/identity)，不查库
    //       → 返回 redirect: 302 到 admin_main / teacher-center.html / Course_list.html / index.html
    //       → 权限：不做拦截，只按身份分流；未登录与游客一律回 /index.html
    @GetMapping("/home")
    public String home(HttpServletRequest request) {
        // 用 getSession(false) 避免游客点一次「返回主页」就新建会话，
        // 也避免 Tomcat 在 Location 里追加 ;jsessionid=...
        HttpSession session = request.getSession(false);

        Object userType = session == null ? null : session.getAttribute("userType");

        // 管理员：登出后 username 会被清空，但原逻辑保留 userType，
        // 这里要求 username 仍在，避免登出后又被送回后台。
        if ("admin".equals(userType) && session.getAttribute("username") != null) {
            return "redirect:/admin/admin_main";
        }
        if ("teacher".equals(userType) || "TA".equals(userType)) {
            return "redirect:/teacher/teacher-center.html";
        }
        if ("student".equals(userType)) {
            return "redirect:/student/Course_list.html";
        }

        // 仅 BBS 登录（或旧会话只有 identity）时的兜底
        Object identity = session == null ? null : session.getAttribute("identity");
        if ("teacher".equals(identity)) {
            return "redirect:/teacher/teacher-center.html";
        }
        if ("student".equals(identity)) {
            return "redirect:/student/Course_list.html";
        }
        return "redirect:/index.html";
    }
}