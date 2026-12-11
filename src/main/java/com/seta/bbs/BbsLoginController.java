package com.seta.bbs;

import com.seta.util.JsPageUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * BBS 论坛登录（三个分支：主站会话直通 / 独立表单登录 / 未登录提示）。
 *
 * <p>登录逻辑（三个分支，按顺序判断）：</p>
 * <ol>
 *   <li>主站已登录（session 有 userType/userName/userID）：
 *       identity=userType，id=userID，按身份查姓名
 *       （teacher→teacher 表按 tid；student→student_info 表按 sid；
 *       TA→ta_info 表按 taid；其他身份不查姓名表，姓名为空），
 *       写入 BBS 会话键 id/name/identity（与主站会话键共存于同一 HttpSession），
 *       输出 JS 跳转 index。</li>
 *   <li>POST username/password/identity（BBS 独立登录）：
 *       只支持 teacher/student 两种身份，SQL
 *       select * from 表 where username='..' and password='..' —— <b>明文</b>比对，
 *       id 取结果第一列（tid/sid）；随后按 id 查姓名，写 session 后 JS 跳转 index。
 *       注意：查询“成功但 0 行”时不算错误，
 *       id 为空继续执行，跳转 index 后因 session id 未设置被弹“请先登录”踢回登录页。
 *       身份非 teacher/student 时不查表，直接 alert('密码或者账号不正确！') 回 login.html。</li>
 *   <li>否则：alert('请先登录') 跳 ../common/login.html。</li>
 * </ol>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>主站各页顶部导航“论坛”（static/student/Course_list.html、static/student/Course_main.html、
 *       static/teacher/teacher-center.html、static/teacher/course.html、static/teacher/homework.html、
 *       static/teacher/class.html、static/common/messageManagement/message_manage.html、
 *       templates/admin/fragments.html 等）→ GET /BBS/login
 *       → 本类 {@link #login(String, String, String, HttpSession)} 分支 1：读主站会话
 *       userType/userName/userID → 按身份查 teacher.tid / student_info.sid / ta_info.taid 取姓名
 *       → 写 BBS 会话键 id/name/identity → JS window.location.href='index' → /BBS/index
 *       （BbsPageController#index 渲染 templates/bbs/index.html）</li>
 *   <li>BBS 独立登录表单（username/password/identity，无页面渲染、需外部表单 POST）
 *       → POST /BBS/login → 同一 login() 分支 2：明文比对 teacher / student 表
 *       → 写 id/name/identity 并回填主站 userID/userName/userType
 *       → JS 跳 index；账号密码不匹配 alert('用户名或密码不正确！') 回 ../common/login.html</li>
 *   <li>无主站会话且无表单参数（如 /BBS/login 直接访问、static/BBS/login.html 自动跳转过来）
 *       → JS alert('请先登录') + 跳 ../common/login.html（主站登录页 static/common/login/login.html）</li>
 * </ul>
 * <p>本类不渲染任何模板：全部出口都是用 {@link JsPageUtil} 拼出的 alert / window.location 脚本片段。</p>
 */
@Controller
public class BbsLoginController {

    private final JdbcTemplate jdbc;

    public BbsLoginController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 同一入口既响应首次访问（无 POST）也响应表单提交，这里 GET/POST 统一入口 */
    // 链路：static/student/Course_list.html、static/teacher/teacher-center.html 等各页导航“论坛”
    //       与 static/BBS/login.html 的自动跳转 → GET /BBS/login（表单分支为 POST /BBS/login）
    //       → 本方法：主站会话直通 / teacher、student 明文表单登录 / 未登录提示 三个分支
    //       → 写 HttpSession 的 id、name、identity，JS 跳 index 进 /BBS/index
    @RequestMapping(value = "/BBS/login")
    public Object login(@RequestParam(required = false) String username,
                        @RequestParam(required = false) String password,
                        @RequestParam(required = false) String identity,
                        HttpSession session) {
        // ---------- 分支 1：主站已登录，直接注册 BBS 会话 ----------
        Object userType = session.getAttribute("userType");
        Object userName = session.getAttribute("userName");
        Object userID = session.getAttribute("userID");
        if (userType != null && userName != null && userID != null) {
            String ident = String.valueOf(userType);
            int id = ((Number) userID).intValue();
            String name = null;
            // 按身份查姓名：teacher→teacher 表 tid；student→student_info 表 sid；TA→ta_info 表 taid
            if ("teacher".equals(ident)) {
                name = queryName("select name from teacher where tid=?", id);
            } else if ("student".equals(ident)) {
                name = queryName("select name from student_info where sid=?", id);
            } else if ("TA".equals(ident)) {
                name = queryName("select name from ta_info where taid=?", id);
            }
            // 其他身份（如 admin）：不查姓名表，姓名为空
            session.setAttribute("id", id);
            session.setAttribute("name", name);
            session.setAttribute("identity", ident);
            return JsPageUtil.html(JsPageUtil.redirectTo("index"));
        }

        // ---------- 分支 2：BBS 独立表单登录（仅 teacher/student） ----------
        if (username != null && password != null && identity != null) {
            if ("teacher".equals(identity)) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "select * from teacher where username=? and password=?", username, password);
                // 若 0 行时仍跳转，最终表现为“请先登录”的循环，用户看不到失败原因；
                // 这里直接提示账号或密码错误，避免无提示返回登录页
                if (rows.isEmpty()) {
                    return JsPageUtil.html(JsPageUtil.alertTo("用户名或密码不正确！", "../common/login.html"));
                }
                Integer id = ((Number) rows.get(0).get("tid")).intValue();
                String name = queryName("select name from teacher where tid=?", id);
                session.setAttribute("id", id);
                session.setAttribute("name", name);
                session.setAttribute("identity", identity);
                // 论坛单独登录后同时写入主站会话键，保证课程通知/课程资料等接口可用
                if (id != null) {
                    session.setAttribute("userID", id);
                    session.setAttribute("userName", username);
                    session.setAttribute("userType", "teacher");
                }
                return JsPageUtil.html(JsPageUtil.redirectTo("index"));
            }
            if ("student".equals(identity)) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "select * from student where username=? and password=?", username, password);
                if (rows.isEmpty()) {
                    return JsPageUtil.html(JsPageUtil.alertTo("用户名或密码不正确！", "../common/login.html"));
                }
                Integer id = ((Number) rows.get(0).get("sid")).intValue();
                String name = queryName("select name from student_info where sid=?", id);
                session.setAttribute("id", id);
                session.setAttribute("name", name);
                session.setAttribute("identity", identity);
                // 论坛单独登录后同时写入主站会话键，保证课程通知/课程资料等接口可用
                if (id != null) {
                    session.setAttribute("userID", id);
                    session.setAttribute("userName", username);
                    session.setAttribute("userType", "student");
                }
                return JsPageUtil.html(JsPageUtil.redirectTo("index"));
            }
            // 其他身份：没有可查的表，不执行登录 → alert 后回 login.html
            // （alert 后还会继续输出跳 index 的脚本，最终落到登录页，此处归并为一步）
            return JsPageUtil.html(JsPageUtil.alertTo("密码或者账号不正确！", "login.html"));
        }

        // ---------- 分支 3：未登录 ----------
        return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
    }

    /**
     * 被 login() 的三条身份分支调用：按主键查姓名
     * （teacher 表 by tid、student_info 表 by sid、ta_info 表 by taid）；
     * 查不到时返回 null。
     */
    private String queryName(String sql, int id) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? null : String.valueOf(rows.get(0).get("name"));
    }
}
