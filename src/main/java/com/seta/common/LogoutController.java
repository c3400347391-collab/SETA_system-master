package com.seta.common;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import jakarta.servlet.http.HttpSession;

/**
 * 退出登录 —— GET /logout/logout（GET /css/logout 为功能相同的兼容入口）
 *
 * <p>逻辑：清除 session 中的 userID/userType/uesrName（沿用原有拼写，勿改），
 * 清除登录态后 302 跳转回站点首页。前端均以 &lt;a href&gt; 链接方式调用，
 * 因此这里必须返回重定向；本地部署统一跳回本站首页 "/"。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>各页面导航栏「登出」链接（如 static/student/Course_list.html、static/teacher/teacher-center.html、
 *       static/timetable.html、templates/bbs/index.html 等的 {@code <a href="../logout/logout">}）
 *       → GET /logout/logout → 本类 {@code logout()} → 清 session(userID/userType/uesrName/userName)
 *       → 302 重定向 "/"（站点首页，由静态 welcome page 返回 static/index.html）</li>
 *   <li>GET /css/logout → {@code logoutFromCssDir()} → 同样清 session → 302 "/"（旧路径兼容入口）</li>
 *   <li>数据表：无（只清 session，不写库）</li>
 * </ul>
 */
@Controller
public class LogoutController {

    /** GET /logout/logout，页面导航链接直接点击进入 */
    // 链路：各页面导航栏「登出」<a href="../logout/logout">（学生/教师/助教页与 BBS 模板均有）
    //       → GET /logout/logout → 本方法清 session 登录键 → 302 跳 "/"（站点首页 static/index.html）
    //       → 不查库、不写库；302 跳本站首页 "/"
    // 权限：无校验（未登录点击也直接回首页）
    @GetMapping("/logout/logout")
    public String logout(HttpSession session) {
        clearSession(session);
        return "redirect:/";
    }

    /** GET /css/logout（与 /logout/logout 行为相同的兼容入口） */
    // 链路：无直接前端入口——保留给仍指向旧路径 /css/logout 的历史链接
    //       → GET /css/logout → 本方法同样清 session 登录键 → 302 跳 "/" 首页
    // 权限：无校验
    @GetMapping("/css/logout")
    public String logoutFromCssDir(HttpSession session) {
        clearSession(session);
        return "redirect:/";
    }

    // 被 logout() / logoutFromCssDir() 调用：逐个移除登录态 session 键，完成退出清理
    private void clearSession(HttpSession session) {
        // 清除登录相关的全部 session 键
        // （uesrName 为原有拼写，这里连同正确的 userName 一并清除，避免残留登录态）
        session.removeAttribute("userID");
        session.removeAttribute("userType");
        session.removeAttribute("uesrName");
        session.removeAttribute("userName");
    }
}
