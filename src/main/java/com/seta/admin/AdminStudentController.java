package com.seta.admin;

import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 学生管理。
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>admin/fragments 导航“学生管理”、admin_main → GET /admin/admin_student
 *       → {@link #student} → 不查库 → 模板 admin/admin_student.html（查询/批量导入/单个导入三面板）</li>
 *   <li>admin_student.html 顶部查询表单 → GET /admin/admin_student_query
 *       → {@link #query} → student + student_info → 模板 admin/admin_student_query.html</li>
 *   <li>admin_student_query.html 行内“已选课程” → GET /admin/admin_student_detail
 *       → {@link #detail} → attend/class/course/teacher → 模板 admin/admin_student_detail.html</li>
 *   <li>admin_student.html“批量导入学生”表单 → POST /admin/admin_student_insert1
 *       → {@link #insert1} → {@link AdminExcelImportService#importStudents} 写 student + student_info
 *       → alert HTML 跳回 admin_student</li>
 *   <li>admin_student.html“单个导入学生”表单 → POST /admin/admin_student_insert2
 *       → {@link #insert2} → 写 student + student_info → alert HTML 跳回 admin_student</li>
 *   <li>admin_student_query.html 行内“删除” → GET /admin/admin_student_delete
 *       → {@link #delete} → 删 student → alert HTML 跳回 admin_student</li>
 *   <li>admin_student_detail.html 行内“删除” → GET /admin/admin_student_class_delete
 *       → {@link #classDelete} → 删 attend → alert HTML 跳回 admin_student_detail?id1=sid</li>
 * </ul>
 * <p>页面端点先经 {@link AdminPageUtil#logged} 校验管理端 session（未登录 302 /admin/index）；
 * 四个 alert 跳转端点未做登录校验。</p>
 */
@Controller
public class AdminStudentController {

    /**
     * 查询条件列白名单：下拉框只有“学号 username / 姓名 name”两项。
     * option 经白名单校验后才拼入 SQL，关键字使用参数化绑定。
     */
    private static final Set<String> QUERY_COLUMNS = Set.of("username", "name");

    private final JdbcTemplate jdbc;
    private final AdminExcelImportService excelImport;

    public AdminStudentController(JdbcTemplate jdbc, AdminExcelImportService excelImport) {
        this.jdbc = jdbc;
        this.excelImport = excelImport;
    }

    /**
     * 学生管理页（无数据查询，三个折叠面板）：
     * 查询学生（GET 表单 → admin_student_query，option/keyword）、
     * 批量导入学生（multipart → admin_student_insert1，字段 file）、
     * 单个导入学生（POST → admin_student_insert2，字段 username/name）。
     */
    // 链路：管理端左侧导航“学生管理”（admin/fragments 导航片段）、admin_main 概览入口
    //       → GET /admin/admin_student
    //       → 本方法不查库，只做登录校验后渲染
    //       → 模板 admin/admin_student.html（查询学生/批量导入/单个导入三面板）；未登录 302 /admin/index
    @GetMapping("/admin/admin_student")
    public String student(HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        return "admin/admin_student";
    }

    /**
     * 查询学生（GET，option/keyword）。
     * SQL：select sid,name,gender,college,major,email,phone,verified_email,verified_phone
     * from student natural join student_info where {$option} like '%{$keyword}%'
     * （option 白名单、keyword 参数化）。
     * 表格列：编号/学生姓名/性别/学院/专业/邮箱/手机/邮箱验证/手机验证/操作
     * （已选课程、删除链接带 id1=sid）。无结果时不输出表格。
     */
    // 链路：admin/admin_student.html 顶部“查询学生”表单（method=get，字段 option/keyword）
    //       或 admin_student_query.html 工具条“继续筛选”表单（隐藏 option）
    //       → GET /admin/admin_student_query
    //       → 按 option 白名单（username/name）模糊查 student natural join student_info
    //       → model.students → 模板 admin/admin_student_query.html 表格；无结果显示空状态
    @GetMapping("/admin/admin_student_query")
    public String query(@RequestParam String option, @RequestParam String keyword,
                        HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        List<Map<String, Object>> students;
        if (QUERY_COLUMNS.contains(option)) {
            students = jdbc.queryForList(
                    "select sid,name,gender,college,major,email,phone,verified_email,verified_phone "
                            + "from student natural join student_info where " + option + " like ?",
                    "%" + keyword + "%");
        } else {
            // option 非法时不查库，页面无表格
            students = List.of();
        }
        model.addAttribute("students", students);
        return "admin/admin_student_query";
    }

    /**
     * 学生已选课程明细（GET，id1=sid）。
     * SQL：select sid,clid,coname,name,cltime,place,student_num from attend natural join class
     * natural join course join teacher where class.tid= teacher.tid and sid=…。
     * 表格列：编号/课程名称/教师姓名/上课时间/上课地点/教室容量/操作
     * （删除链接 admin_student_class_delete?id1=sid&id2=clid）。
     */
    // 链路：admin/admin_student_query.html 每行“已选课程”链接（admin_student_detail?id1=sid）
    //       → GET /admin/admin_student_detail
    //       → 查 attend natural join class natural join course join teacher（选课+课程+教师+时间地点）
    //       → model.sid/courses → 模板 admin/admin_student_detail.html；未登录 302 /admin/index
    @GetMapping("/admin/admin_student_detail")
    public String detail(@RequestParam("id1") String sid, HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        model.addAttribute("sid", sid);
        model.addAttribute("courses", jdbc.queryForList(
                "select sid,clid,coname,name,cltime,place,student_num from attend natural join class "
                        + "natural join course join teacher where class.tid= teacher.tid and sid=?", sid));
        return "admin/admin_student_detail";
    }

    /**
     * 批量导入学生（multipart，字段 file）。
     * Excel 解析与 student/student_info 写入逻辑见 {@link AdminExcelImportService#importStudents}；
     * 无文件/解析出错：alert('Error!') 回 admin_student；
     * 成功：alert('添加学生成功') 回 admin_student。
     */
    // 链路：admin/admin_student.html“批量导入学生”表单（method=post，multipart，字段 file）
    //       → POST /admin/admin_student_insert1
    //       → 本方法交 {@link AdminExcelImportService#importStudents}：逐行读 A列学号/B列姓名，
    //         学号已存在则跳过，否则写 student（初始密码=学号）+ student_info（性别'X'、学院/专业'未填写'）
    //       → 返回 alert('Error!'/'添加学生成功') 跳 admin_student（本端点无登录校验）
    @PostMapping(value = "/admin/admin_student_insert1", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String insert1(@RequestParam(value = "file", required = false) MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return AdminPageUtil.alert("Error!", "admin_student");
        }
        try (InputStream in = file.getInputStream()) {
            excelImport.importStudents(in);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_student");
        }
        return AdminPageUtil.alert("添加学生成功", "admin_student");
    }

    /**
     * 单个导入学生（POST，字段 username/name）。
     * 逻辑：select * from student where username=… 已存在时<b>也提示</b>
     * alert('添加学生成功') 回 admin_student；否则插入 student（初始密码=学号，
     * verified_email/verified_phone=0），再查回 sid 插入 student_info
     * (sid,姓名,'X','未填写','未填写')，成功 alert('添加学生成功')。
     */
    // 链路：admin/admin_student.html“单个导入学生”表单（method=post，字段 username/name）
    //       → POST /admin/admin_student_insert2
    //       → 先查 student 判重（已存在也返回成功），否则 insert student（密码=学号）+ student_info
    //       → 返回 alert('添加学生成功'/'Error!') 跳 admin_student（本端点无登录校验）
    @PostMapping(value = "/admin/admin_student_insert2", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String insert2(@RequestParam String username, @RequestParam String name) {
        try {
            List<Map<String, Object>> exist =
                    jdbc.queryForList("select * from student where username=?", username);
            if (!exist.isEmpty()) {
                return AdminPageUtil.alert("添加学生成功", "admin_student"); // 已存在也提示成功
            }
            jdbc.update("insert into student (sid,username,password,verified_email,verified_phone) "
                    + "values (null,?,?,0,0)", username, username);
            List<Map<String, Object>> sids =
                    jdbc.queryForList("select sid from student where username=?", username);
            for (Map<String, Object> stu : sids) {
                jdbc.update("insert into student_info (sid,name,gender,college,major) "
                        + "values (?,?, 'X','未填写','未填写')", stu.get("sid"), name);
            }
            return AdminPageUtil.alert("添加学生成功", "admin_student");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_student");
        }
    }

    /**
     * 删除学生（GET，id1=sid）。
     * SQL：delete from student where sid=…（仅删 student 主表，student_info/attend 等
     * 交由外键级联）。
     * 成功 alert('删除成功') 回 admin_student。
     */
    // 链路：admin/admin_student_query.html 每行“删除”链接（admin_student_delete?id1=sid）
    //       → GET /admin/admin_student_delete
    //       → 本方法 delete from student where sid=?（student_info/attend 由库内外键级联）
    //       → 返回 alert('删除成功'/'Error!') 跳 admin_student（本端点无登录校验）
    @GetMapping(value = "/admin/admin_student_delete", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String delete(@RequestParam("id1") String sid) {
        try {
            jdbc.update("delete from student where sid=?", sid);
            return AdminPageUtil.alert("删除成功", "admin_student");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_student");
        }
    }

    /**
     * 删除学生选课记录（GET，id1=sid、id2=clid）。
     * SQL：delete from attend where sid=… and clid=…（仅删 attend 一行）。
     * 成功 alert('删除成功') 回 admin_student_detail?id1=sid。
     */
    // 链路：admin/admin_student_detail.html 每行“删除”链接
    //       （admin_student_class_delete?id1=sid&id2=clid）
    //       → GET → 本方法 delete from attend where sid=? and clid=?（仅退选，不动 class/course）
    //       → 返回 alert('删除成功'/'Error!') 跳 admin_student_detail?id1=sid（本端点无登录校验）
    @GetMapping(value = "/admin/admin_student_class_delete", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String classDelete(@RequestParam("id1") String sid, @RequestParam("id2") String clid) {
        String back = "admin_student_detail?id1=" + sid;
        try {
            jdbc.update("delete from attend where sid=? and clid=?", sid, clid);
            return AdminPageUtil.alert("删除成功", back);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", back);
        }
    }
}
