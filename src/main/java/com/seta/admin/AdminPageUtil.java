package com.seta.admin;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * admin 模块页面输出工具。
 *
 * <p>本模块的表单处理端点（admin_*1、admin_*_delete 等）不渲染完整页面，而是直接输出：</p>
 * <pre>&lt;script language='javascript'&gt;alert('提示文案');window.location.href='跳转目标';&lt;/script&gt;</pre>
 * <p>浏览器弹出提示后由 JS 完成跳转。Java 端用完全相同的 HTML 片段响应，
 * 保证提示文案与跳转目标保持一致。</p>
 *
 * <p><b>接口链路总览（本类无 @GetMapping/@PostMapping，是被各管理端端点共用的工具类）：</b></p>
 * <ul>
 *   <li>{@link #alert(String, String)}：被 {@link AdminLoginPage#login}（失败/异常回 index）、
 *       {@link AdminMainController#infoModify1}（回 admin_info / admin_info_modify）、
 *       {@link AdminMainController#infoPassword1}（回 admin_info / admin_info_password）、
 *       {@link AdminCourseController#courseInsert}/{@link AdminCourseController#courseModify1}/
 *       {@link AdminCourseController#courseDelete}（回 admin_course）、
 *       {@link AdminCourseController#classInsert}/{@link AdminCourseController#classDelete}/
 *       {@link AdminCourseController#studentInsert1}（回 admin_course_detail?id1=coid）
 *       以及 AdminStudentController、AdminTeacherController 的导入/新增/删除端点调用
 *       → 输出 &lt;script&gt;alert(...);window.location.href=...&lt;/script&gt; 片段，由浏览器完成提示与跳转</li>
 *   <li>{@link #html(String)}：把上述片段或登录失败提示包装成 200 + text/html;charset=UTF-8 响应，
 *       供返回 ResponseEntity 的 {@link AdminLoginPage#login} 使用</li>
 *   <li>{@link #logged(HttpSession)}：所有管理端页面（/admin/admin_main、/admin/admin_course、
 *       /admin/admin_course_detail、/admin/admin_course_modify、/admin/admin_course_student_insert、
 *       /admin/admin_info、/admin/admin_info_modify、/admin/admin_info_password 及学生/教师管理页）
 *       开头的登录校验；session 无 username 时页面 302 回 /admin/index</li>
 * </ul>
 * <p>本类不直接访问数据表：数据读写在各 Controller 的 JdbcTemplate 调用中完成。</p>
 */
public final class AdminPageUtil {

    /** 响应编码统一为 UTF-8，以 text/html;charset=UTF-8 输出 */
    public static final MediaType TEXT_HTML_UTF8 = MediaType.parseMediaType("text/html;charset=UTF-8");

    private AdminPageUtil() {
    }

    /**
     * 构造“alert + 跳转”HTML 片段。
     *
     * @param message  alert 弹出的提示文案（如 "Error!"）
     * @param redirect window.location.href 的跳转目标（相对路径，如 admin_course）
     */
    public static String alert(String message, String redirect) {
        return "<meta charset=\"utf-8\">\n"
                + "<script language='javascript'>alert('" + message + "');window.location.href='" + redirect + "';</script>";
    }

    /** 以 text/html;charset=UTF-8 输出 HTML 片段（用于 @Controller 无 @ResponseBody 的方法） */
    public static ResponseEntity<String> html(String body) {
        return ResponseEntity.ok().contentType(TEXT_HTML_UTF8).body(body);
    }

    /**
     * 是否已登录管理端。
     * 各管理端页面开头都做同样校验：session 无 username 即视为未登录。
     */
    public static boolean logged(HttpSession session) {
        return session.getAttribute("username") != null;
    }
}
