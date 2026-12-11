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

/**
 * 教师管理。
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>admin/fragments 导航“教师管理”、admin_main → GET /admin/admin_teacher
 *       → {@link #teacher} → teacher 全表 → 模板 admin/admin_teacher.html（列表 + 添加教师面板）</li>
 *   <li>admin_teacher.html 行内“详情” → GET /admin/admin_teacher_detail
 *       → {@link #detail} → class/course/teacher → 模板 admin/admin_teacher_detail.html（任课班级 + 档案）</li>
 *   <li>admin_teacher.html“添加教师”表单 → POST /admin/admin_teacher_insert
 *       → {@link #insert} → 写 teacher → alert HTML 跳回 admin_teacher</li>
 *   <li>admin_teacher.html 行内“删除” → GET /admin/admin_teacher_delete
 *       → {@link #delete} → 删 teacher → alert HTML 跳回 admin_teacher</li>
 *   <li>admin_teacher_detail.html 任课班级行“删除” → GET /admin/admin_teacher_class_delete
 *       → {@link #classDelete} → 删 class → alert HTML 跳回 admin_teacher_detail?id1=tid</li>
 *   <li>admin_teacher_detail.html 行内“导入选课名单” → GET /admin/admin_teacher_student_insert
 *       → {@link #studentInsertPage}（tid/clid 存入 session）→ 模板 admin/admin_teacher_student_insert.html
 *       → 该页表单 POST /admin/admin_teacher_student_insert1 → {@link #studentInsert1}
 *       → {@link AdminExcelImportService#importAttendList} 写 attend → alert HTML 跳回 admin_teacher_detail?id1=tid</li>
 * </ul>
 * <p>页面端点先经 {@link AdminPageUtil#logged} 校验管理端 session（未登录 302 /admin/index）；
 * 四个 alert 跳转端点（添加教师/删除教师/删除班级/导入选课名单）未做登录校验。</p>
 */
@Controller
public class AdminTeacherController {

    private final JdbcTemplate jdbc;
    private final AdminExcelImportService excelImport;

    public AdminTeacherController(JdbcTemplate jdbc, AdminExcelImportService excelImport) {
        this.jdbc = jdbc;
        this.excelImport = excelImport;
    }

    /**
     * 教师列表页。
     * SQL：select tid,name,gender,college,department,email,phone,verified_email,verified_phone
     * from teacher。
     * 表格列：编号(自增序号)/教师姓名/性别/学院/系/邮箱/手机/邮箱验证/手机验证/操作
     * （详情、删除链接带 id1=tid）。页面下方为“添加教师”折叠面板表单（username/name）。
     */
    // 链路：管理端左侧导航“教师管理”（admin/fragments 导航片段）、admin_main 概览入口
    //       → GET /admin/admin_teacher
    //       → 本方法查 teacher 全表（含 verified_email/verified_phone 验证标记）
    //       → model.teachers → 模板 admin/admin_teacher.html（列表 + 底部添加教师面板）；未登录 302 /admin/index
    @GetMapping("/admin/admin_teacher")
    public String teacher(HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        model.addAttribute("teachers", jdbc.queryForList(
                "select tid,name,gender,college,department,email,phone,verified_email,verified_phone from teacher"));
        return "admin/admin_teacher";
    }

    /**
     * 教师详情页（GET，id1=tid）。
     * <ul>
     *   <li>任课班级 SQL：select clid,coname,name,cltime,place,student_num from class natural join course
     *       join teacher where class.tid=teacher.tid and teacher.tid=…；</li>
     *   <li>教师信息 SQL：select position,education,direction,past_evaluation,desc_achive,
     *       desc_teach_type,desc_publish,desc_honor,desc_more from teacher where tid=…。</li>
     * </ul>
     */
    // 链路：admin/admin_teacher.html 每行“详情”链接（admin_teacher_detail?id1=tid）
    //       → GET /admin/admin_teacher_detail
    //       → 本方法查两份数据：任课班级（class natural join course join teacher）与教师档案（teacher 扩展字段）
    //       → model.tid/classes/detail → 模板 admin/admin_teacher_detail.html；未登录 302 /admin/index
    @GetMapping("/admin/admin_teacher_detail")
    public String detail(@RequestParam("id1") String tid, HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        List<Map<String, Object>> classes = jdbc.queryForList(
                "select clid,coname,name,cltime,place,student_num from class natural join course join teacher "
                        + "where class.tid=teacher.tid and teacher.tid=?", tid);
        List<Map<String, Object>> details = jdbc.queryForList(
                "select position,education,direction,past_evaluation,desc_achive,desc_teach_type,"
                        + "desc_publish,desc_honor,desc_more from teacher where tid=?", tid);
        model.addAttribute("tid", tid);
        model.addAttribute("classes", classes);
        model.addAttribute("detail", details.isEmpty() ? null : details.get(0));
        return "admin/admin_teacher_detail";
    }

    /**
     * 添加教师（POST，字段 username/name）。
     * SQL：insert into teacher (tid,username,password,verified_email,verified_phone,name)
     * values (null, '{$username}','{$username}',0,0,'{$name}')（初始密码=用户名，明文）。
     * 成功 alert('添加教师成功') 回 admin_teacher；失败 alert('Error!')。
     */
    // 链路：admin/admin_teacher.html 底部“添加教师”表单（method=post，字段 username/name）
    //       → POST /admin/admin_teacher_insert
    //       → 本方法 insert into teacher（tid 自增，password=username，verified_email/verified_phone=0）
    //       → 返回 alert('添加教师成功'/'Error!') + window.location.href='admin_teacher'（本端点无登录校验）
    @PostMapping(value = "/admin/admin_teacher_insert", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String insert(@RequestParam String username, @RequestParam String name) {
        try {
            jdbc.update("insert into teacher (tid,username,password,verified_email,verified_phone,name) "
                    + "values (null,?,?,0,0,?)", username, username, name);
            return AdminPageUtil.alert("添加教师成功", "admin_teacher");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_teacher");
        }
    }

    /**
     * 删除教师（GET，id1=tid）。
     * SQL：delete from teacher where tid=…（仅删 teacher 主表，class/ta_assist 等
     * 交由外键级联）。
     * 成功 alert('删除成功') 回 admin_teacher。
     */
    // 链路：admin/admin_teacher.html 每行“删除”链接（admin_teacher_delete?id1=tid）
    //       → GET /admin/admin_teacher_delete
    //       → 本方法 delete from teacher where tid=?（class/ta_assist 等依赖库内外键级联）
    //       → 返回 alert('删除成功'/'Error!') 跳 admin_teacher（本端点无登录校验）
    @GetMapping(value = "/admin/admin_teacher_delete", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String delete(@RequestParam("id1") String tid) {
        try {
            jdbc.update("delete from teacher where tid=?", tid);
            return AdminPageUtil.alert("删除成功", "admin_teacher");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_teacher");
        }
    }

    /**
     * 删除教师班级（GET，id1=tid 仅用于回跳、id2=clid）。
     * SQL：delete from class where clid=…（统一走项目数据源）。
     * 成功 alert('删除成功') 回 admin_teacher_detail?id1=tid。
     */
    // 链路：admin/admin_teacher_detail.html 任课班级行“删除”链接
    //       （admin_teacher_class_delete?id1=tid&id2=clid，其中 id1 仅用于回跳）
    //       → GET → 本方法 delete from class where clid=?（该班 attend/作业等由库内外键级联）
    //       → 返回 alert('删除成功'/'Error!') 跳 admin_teacher_detail?id1=tid（本端点无登录校验）
    @GetMapping(value = "/admin/admin_teacher_class_delete", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String classDelete(@RequestParam("id1") String tid, @RequestParam("id2") String clid) {
        String back = "admin_teacher_detail?id1=" + tid;
        try {
            jdbc.update("delete from class where clid=?", clid);
            return AdminPageUtil.alert("删除成功", back);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", back);
        }
    }

    /**
     * 导入选课名单页（GET，id1=tid、id2=clid）。
     * 进入本页时把 id1/id2 写入 session 的 tid/clid；页面为 multipart 上传表单
     * （字段名 file），提交到 admin_teacher_student_insert1。
     */
    // 链路：admin/admin_teacher_detail.html 任课班级行“导入选课名单”链接
    //       （admin_teacher_student_insert?id1=tid&id2=clid）
    //       → GET → 本方法把 tid/clid 写入 session（下一步导入从中取值）并渲染上传表单页
    //       → 模板 admin/admin_teacher_student_insert.html；未登录 302 /admin/index
    @GetMapping("/admin/admin_teacher_student_insert")
    public String studentInsertPage(@RequestParam("id1") String tid, @RequestParam("id2") String clid,
                                    HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        session.setAttribute("tid", tid);
        session.setAttribute("clid", clid);
        return "admin/admin_teacher_student_insert";
    }

    /**
     * 导入选课名单处理（multipart，字段 file）。
     * Excel 解析与 attend 写入逻辑见 {@link AdminExcelImportService#importAttendList}；
     * 无文件/解析出错：alert('Error!') 回 admin_teacher_detail?id1=tid；
     * 成功：alert('添加学生成功') 回同一页。
     */
    // 链路：admin/admin_teacher_student_insert.html 上传表单（method=post，multipart，字段 file）
    //       → POST /admin/admin_teacher_student_insert1，tid/clid 从 session 读取（无 session 值时回跳 id1=null）
    //       → 本方法交 {@link AdminExcelImportService#importAttendList}：A列学号查 student 得 sid，
    //         未选过则 insert attend(sid,clid,gid=null)
    //       → 返回 alert('Error!'/'添加学生成功') 跳 admin_teacher_detail?id1=tid（本端点无登录校验）
    @PostMapping(value = "/admin/admin_teacher_student_insert1", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String studentInsert1(@RequestParam(value = "file", required = false) MultipartFile file,
                                 HttpSession session) {
        String tid = (String) session.getAttribute("tid");
        String clid = (String) session.getAttribute("clid");
        String back = "admin_teacher_detail?id1=" + tid;
        if (file == null || file.isEmpty()) {
            return AdminPageUtil.alert("Error!", back);
        }
        try (InputStream in = file.getInputStream()) {
            excelImport.importAttendList(in, clid);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", back);
        }
        return AdminPageUtil.alert("添加学生成功", back);
    }
}
