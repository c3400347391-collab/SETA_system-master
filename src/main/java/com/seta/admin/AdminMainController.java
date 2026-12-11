package com.seta.admin;

import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.Map;

/**
 * 管理端首页与个人信息管理。
 *
 * <p>本类覆盖的管理端入口：</p>
 * <ul>
 *   <li>admin/admin_main —— 管理端首页</li>
 *   <li>admin/admin_info —— 查看个人信息（全部管理员列表）</li>
 *   <li>admin/admin_info_modify —— 修改个人信息页</li>
 *   <li>admin/admin_info_modify1 —— 修改个人信息处理</li>
 *   <li>admin/admin_info_password —— 修改密码页</li>
 *   <li>admin/admin_info_password1 —— 修改密码处理</li>
 * </ul>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>AdminLoginPage#login 成功后的 302、导航片段 fragments.html 的品牌链接、
 *       各管理页面包屑「管理后台」→ GET /admin/admin_main → {@link #main(HttpSession)}
 *       → 渲染 templates/admin/admin_main.html（欢迎页 + 模块概览 + 快捷入口，不查表）</li>
 *   <li>admin_main.html 快捷入口卡片「个人信息管理」、fragments.html 下拉「查看个人信息」
 *       → GET /admin/admin_info → {@link #info(HttpSession, Model)} → 查 admin 表
 *       → model 键 admins → admin_info.html 账号表格</li>
 *   <li>admin_info.html 工具条「修改个人信息」按钮、表格每行操作列「修改个人信息」、fragments.html 下拉项
 *       → GET /admin/admin_info_modify → {@link #infoModify(HttpSession)} → admin_info_modify.html</li>
 *   <li>admin_info_modify.html 表单（name/phone/email）→ POST /admin/admin_info_modify1
 *       → {@link #infoModify1(String, String, String, HttpSession)} → update admin 表
 *       → alert('修改成功') 跳 admin_info</li>
 *   <li>admin_info.html 工具条「修改密码」按钮、表格每行操作列、fragments.html 下拉「修改密码」
 *       → GET /admin/admin_info_password → {@link #infoPassword(HttpSession)} → admin_info_password.html</li>
 *   <li>admin_info_password.html 表单（old_password/new_password1/new_password2）→ POST /admin/admin_info_password1
 *       → {@link #infoPassword1(String, String, String, HttpSession)} → select/update admin 表 → alert 片段</li>
 * </ul>
 * <p>数据表：admin（aid/username/name/phone/email/password，明文密码）。权限：4 个 GET 页均先调
 * {@link AdminPageUtil#logged(HttpSession)}，session 无 username 时 302 回 /admin/index；
 * 2 个 POST 处理页直接读 session 的 username，不做登录校验。</p>
 */
@Controller
public class AdminMainController {

    private final JdbcTemplate jdbc;

    public AdminMainController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 管理端首页 —— GET /admin/admin_main（登录校验 + 静态欢迎页） */
    // 链路：AdminLoginPage#login 成功 302、fragments.html 品牌链接「软件工程教学辅助系统」、
    //       各页面包屑「管理后台」→ GET /admin/admin_main → 本方法；
    //       功能：仅校验登录态后渲染模板 admin_main.html（课程/教师/学生/内容概览 + 6 个快捷入口）；
    //       权限：未登录（session 无 username）302 回 /admin/index；本方法不查任何表。
    @GetMapping("/admin/admin_main")
    public String main(HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index"; // 未登录：回登录页 index
        }
        return "admin/admin_main";
    }

    /**
     * 查看个人信息 —— GET /admin/admin_info。
     * SQL：select aid,username,name,phone,email from admin（列出<b>全部</b>管理员，不只当前用户）。
     * 表格列：编号/用户名/姓名/电话/邮箱/操作（操作列链接到修改密码、修改个人信息）。
     */
    // 链路：admin_main.html 快捷入口卡片「个人信息管理」（admin_info）、
    //       fragments.html 个人信息管理下拉「查看个人信息」→ GET /admin/admin_info → 本方法；
    //       功能：查 admin 全表（aid/username/name/phone/email，列出全部管理员）放 model 键 admins；
    //       去向：渲染 admin_info.html 的账号表格；权限：未登录 302 回 /admin/index。
    @GetMapping("/admin/admin_info")
    public String info(HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        model.addAttribute("admins",
                jdbc.queryForList("select aid,username,name,phone,email from admin"));
        return "admin/admin_info";
    }

    /** 修改个人信息页 —— GET /admin/admin_info_modify（表单字段 name/phone/email，提交到 admin_info_modify1） */
    // 链路：admin_info.html 工具条「修改个人信息」按钮、账号表格每行操作列、fragments.html 下拉项
    //       → GET /admin/admin_info_modify → 本方法；
    //       功能：只渲染表单页 admin_info_modify.html（name/phone/email 三个输入框）；
    //       去向：表单 post 到 admin_info_modify1；权限：未登录 302 回 /admin/index；本方法不查表。
    @GetMapping("/admin/admin_info_modify")
    public String infoModify(HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        return "admin/admin_info_modify";
    }

    /**
     * 修改个人信息处理 —— POST /admin/admin_info_modify1。
     * SQL：update admin set name=?,phone=?,email=? where username=?（username 取自 session）。
     * 成功 alert('修改成功') 回 admin_info；失败 alert('Error!') 回 admin_info_modify。
     */
    // 链路：admin_info_modify.html 的 <form method="post" action="admin_info_modify1">（name/phone/email）
    //       → POST /admin/admin_info_modify1 → 本方法；
    //       功能：按 session 里的 username 更新 admin 表姓名/电话/邮箱；
    //       去向：成功 alert('修改成功') 跳 admin_info，异常 alert('Error!') 回 admin_info_modify；
    //       权限：未做登录校验，username 为 null 时 update 匹配不到记录仍返回成功提示。
    @PostMapping(value = "/admin/admin_info_modify1", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String infoModify1(@RequestParam String name, @RequestParam String phone,
                              @RequestParam String email, HttpSession session) {
        String username = (String) session.getAttribute("username");
        try {
            jdbc.update("update admin set name=?,phone=?,email=? where username=?",
                    name, phone, email, username);
            return AdminPageUtil.alert("修改成功", "admin_info");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_info_modify");
        }
    }

    /**
     * 修改密码页 —— GET /admin/admin_info_password。
     * 表单字段：old_password / new_password1 / new_password2。
     * <p><b>说明：</b>本表单 action 指向真正的改密处理页 admin_info_password1（不使用
     * admin_info_modify1，否则会把姓名/电话/邮箱清空且改密永远无法完成），
     * 字段名保持不变，以保证“修改密码”功能可用。</p>
     */
    // 链路：admin_info.html 工具条「修改密码」按钮、账号表格每行操作列、fragments.html 下拉「修改密码」
    //       → GET /admin/admin_info_password → 本方法；
    //       功能：只渲染改密表单 admin_info_password.html（old_password/new_password1/new_password2）；
    //       去向：表单 post 到 admin_info_password1；权限：未登录 302 回 /admin/index；本方法不查表。
    @GetMapping("/admin/admin_info_password")
    public String infoPassword(HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        return "admin/admin_info_password";
    }

    /**
     * 修改密码处理 —— POST /admin/admin_info_password1（明文密码）。
     * <ul>
     *   <li>select password from admin where username=…，无记录：alert('Error!') 回 admin_info_password</li>
     *   <li>旧密码不符：alert('旧密码错误') 回 admin_info_password</li>
     *   <li>两次新密码不一致：alert('新密码不一致') 回 admin_info_password</li>
     *   <li>update admin set password=…：成功 alert('修改成功') 回 admin_info；失败 alert('Error!')</li>
     * </ul>
     */
    // 链路：admin_info_password.html 的 <form method="post" action="admin_info_password1">
    //       （旧密码 + 两次新密码）→ POST /admin/admin_info_password1 → 本方法；
    //       功能：select admin.password 校验旧密码、比对两次新密码，通过后 update admin set password；
    //       去向：成功 alert('修改成功') 跳 admin_info；账号缺失/旧密码错/新密码不一致/异常均 alert 后回 admin_info_password。
    @PostMapping(value = "/admin/admin_info_password1", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String infoPassword1(@RequestParam String old_password, @RequestParam String new_password1,
                                @RequestParam String new_password2, HttpSession session) {
        String username = (String) session.getAttribute("username");
        try {
            List<Map<String, Object>> rows =
                    jdbc.queryForList("select password from admin where username=?", username);
            if (rows.isEmpty()) {
                return AdminPageUtil.alert("Error!", "admin_info_password");
            }
            String dbPwd = String.valueOf(rows.get(0).get("password"));
            if (!dbPwd.equals(old_password)) {
                return AdminPageUtil.alert("旧密码错误", "admin_info_password");
            }
            if (!new_password1.equals(new_password2)) {
                return AdminPageUtil.alert("新密码不一致", "admin_info_password");
            }
            jdbc.update("update admin set password=? where username=?", new_password1, username);
            return AdminPageUtil.alert("修改成功", "admin_info");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_info_password");
        }
    }
}
