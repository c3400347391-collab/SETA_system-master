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
 * 课程管理。
 *
 * <p>本类覆盖的管理端端点（共 10 个）：</p>
 * <ul>
 *   <li>admin_course —— 课程列表 + 添加课程表单（GET 渲染）</li>
 *   <li>admin_course_insert —— 添加课程处理（POST）</li>
 *   <li>admin_course_detail —— 课程详情（班级列表 + 课程信息 + 添加班级表单）</li>
 *   <li>admin_course_modify —— 修改课程页（下拉选列 + 内容）</li>
 *   <li>admin_course_modify1 —— 修改课程处理（update 单列）</li>
 *   <li>admin_course_delete —— 删除课程</li>
 *   <li>admin_course_class_insert —— 添加班级</li>
 *   <li>admin_course_class_delete —— 删除班级</li>
 *   <li>admin_course_student_insert —— 导入选课名单页（上传表单）</li>
 *   <li>admin_course_student_insert1 —— 导入选课名单处理（Excel → attend 表）</li>
 * </ul>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>admin_main.html 快捷入口「课程管理」、fragments.html 导航「课程管理」、各课程页面包屑「课程管理」
 *       → GET /admin/admin_course → {@link #courseList(HttpSession, Model)} → 查 course 表
 *       → model 键 courses → admin_course.html 课程表格 + 添加课程表单</li>
 *   <li>admin_course.html「添加课程」表单（15 个字段）→ POST /admin/admin_course_insert
 *       → {@link #courseInsert} → insert course → alert('添加课程成功') 跳 admin_course</li>
 *   <li>admin_course.html 行内「详情」→ GET /admin/admin_course_detail?id1=coid
 *       → {@link #courseDetail} → class natural join course join teacher、course 表
 *       → admin_course_detail.html（班级表格 + 课程信息 + 添加班级表单）；同时写 session.coid</li>
 *   <li>admin_course.html 行内「修改」→ GET /admin/admin_course_modify?id1=coid
 *       → {@link #courseModify}（写 session.coid）→ admin_course_modify.html（下拉选列 + 内容）</li>
 *   <li>admin_course_modify.html 表单（option/content）→ POST /admin/admin_course_modify1
 *       → {@link #courseModify1} → update course 单列 → alert('修改成功') 跳 admin_course</li>
 *   <li>admin_course.html 行内「删除」→ GET /admin/admin_course_delete?id1=coid
 *       → {@link #courseDelete} → delete course → alert('删除成功') 跳 admin_course</li>
 *   <li>admin_course_detail.html「添加班级」表单（name/cltime/place/student_num）
 *       → POST /admin/admin_course_class_insert → {@link #classInsert}
 *       → select teacher → insert class → alert('添加课程成功') 跳 admin_course_detail?id1=coid</li>
 *   <li>admin_course_detail.html 班级行「删除」→ GET /admin/admin_course_class_delete?id1=coid&amp;id2=clid
 *       → {@link #classDelete} → delete class → alert('删除成功') 回详情页</li>
 *   <li>admin_course_detail.html 班级行「导入选课名单」→ GET /admin/admin_course_student_insert?id1&amp;id2
 *       → {@link #studentInsertPage}（写 session.coid/clid）→ admin_course_student_insert.html 上传表单</li>
 *   <li>admin_course_student_insert.html 上传表单（multipart 字段 file）→ POST /admin/admin_course_student_insert1
 *       → {@link #studentInsert1} → {@link AdminExcelImportService#importAttendList} 写 attend
 *       → alert('添加学生成功') 回 admin_course_detail?id1=coid</li>
 * </ul>
 * <p>数据表：course / class / teacher / attend / student。权限：4 个 GET 页面先经
 * {@link AdminPageUtil#logged(HttpSession)}，未登录 302 /admin/index；POST 处理页与删除类 GET
 * 直接读 session 的 coid/clid，不做登录校验。</p>
 */
@Controller
public class AdminCourseController {

    /**
     * admin_course_modify 页面下拉框允许修改的 15 个列名（与页面 option 一一对应）。
     * 列名直接拼进 SQL 存在注入风险，故改为白名单校验后拼接、值参数化。
     */
    private static final Set<String> COURSE_COLUMNS = Set.of(
            "coname", "textbook", "cocode", "cotype", "semster", "coname_en", "college",
            "credit", "week_learn_time", "weight", "pre_learning", "plan", "background",
            "assessment", "project_info");

    private final JdbcTemplate jdbc;
    private final AdminExcelImportService excelImport;

    public AdminCourseController(JdbcTemplate jdbc, AdminExcelImportService excelImport) {
        this.jdbc = jdbc;
        this.excelImport = excelImport;
    }

    /**
     * 课程列表页 —— GET /admin/admin_course。
     * SQL：select coid,coname,cocode,cotype,semster,college,credit,week_learn_time,weight from course
     * 表格列：编号(自增序号)/课程名称/课程代码/课程类型/学期/开课学院/学分/周学时/权重/操作
     * （详情、修改、删除链接均带 id1=coid）。页面下方为“添加课程”折叠面板表单。
     */
    // 链路：admin_main.html 快捷入口「课程管理」、fragments.html 导航「课程管理」、课程各页面包屑
    //       → GET /admin/admin_course → 本方法；
    //       功能：查 course 表 9 个字段放 model 键 courses，渲染课程表格（列：编号/课程名称/课程代码/课程类型/
    //       学期/开课学院/学分/周学时/权重/操作）与添加课程表单；
    //       权限：未登录 302 回 /admin/index；去向：模板 admin_course.html。
    @GetMapping("/admin/admin_course")
    public String courseList(HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        model.addAttribute("courses", jdbc.queryForList(
                "select coid,coname,cocode,cotype,semster,college,credit,week_learn_time,weight from course"));
        return "admin/admin_course";
    }

    /**
     * 添加课程处理 —— POST /admin/admin_course_insert。
     * SQL：insert into course (coid,coname,textbook,cocode,cotype,semster,coname_en,college,
     * credit,week_learn_time,weight,pre_learning,plan,background,assessment,project_info)
     * values (null,…15 个字段…)。
     * 成功 alert('添加课程成功') 回 admin_course；失败 alert('Error!') 回 admin_course。
     */
    // 链路：admin_course.html 底部「添加课程」表单（coname/textbook/cocode/cotype/semster/coname_en/college/
    //       credit/week_learn_time/weight/pre_learning/plan/background/assessment/project_info 共 15 个字段）
    //       → POST /admin/admin_course_insert → 本方法；
    //       功能：insert course（coid 由数据库自增/空值）；去向：成功 alert('添加课程成功')、异常 alert('Error!')，
    //       两者均 window.location.href='admin_course' 回课程列表；无登录校验。
    @PostMapping(value = "/admin/admin_course_insert", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String courseInsert(@RequestParam String coname, @RequestParam String textbook,
                               @RequestParam String cocode, @RequestParam String cotype,
                               @RequestParam String semster, @RequestParam String coname_en,
                               @RequestParam String college, @RequestParam String credit,
                               @RequestParam String week_learn_time, @RequestParam String weight,
                               @RequestParam String pre_learning, @RequestParam String plan,
                               @RequestParam String background, @RequestParam String assessment,
                               @RequestParam String project_info) {
        try {
            jdbc.update("insert into course (coid,coname,textbook,cocode,cotype,semster,coname_en,college,"
                            + "credit,week_learn_time,weight,pre_learning,plan,background,assessment,project_info) "
                            + "values (null,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    coname, textbook, cocode, cotype, semster, coname_en, college, credit,
                    week_learn_time, weight, pre_learning, plan, background, assessment, project_info);
            return AdminPageUtil.alert("添加课程成功", "admin_course");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_course");
        }
    }

    /**
     * 课程详情页 —— GET /admin/admin_course_detail（id1=coid）。
     * <ul>
     *   <li>先把 coid 写入 session（供添加班级/导入名单页使用）；</li>
     *   <li>班级列表 SQL：select clid,coname,name,cltime,place,student_num from class natural join course
     *       join teacher where class.tid=teacher.tid and coid=…；</li>
     *   <li>课程信息 SQL：select textbook,coname_en,pre_learning,plan,background,assessment,project_info
     *       from course where coid=…。</li>
     * </ul>
     */
    // 链路：admin_course.html 行内「详情」链接、admin_course_detail 自身刷新、各类导入/删除后的回跳
    //       （admin_course_detail?id1=coid）→ GET /admin/admin_course_detail → 本方法；
    //       功能：写 session.coid 供添加班级/导入名单用；查班级列表（class natural join course join teacher）
    //       与课程信息（course 表 7 个长文本字段）分别放 model 键 classes / detail（无记录为 null）；
    //       权限：未登录 302 回 /admin/index；去向：模板 admin_course_detail.html。
    @GetMapping("/admin/admin_course_detail")
    public String courseDetail(@RequestParam("id1") String coid, HttpSession session, Model model) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        session.setAttribute("coid", coid); // 写 session.coid，供添加班级/导入名单页使用
        List<Map<String, Object>> classes = jdbc.queryForList(
                "select clid,coname,name,cltime,place,student_num from class natural join course join teacher "
                        + "where class.tid=teacher.tid and coid=?", coid);
        List<Map<String, Object>> details = jdbc.queryForList(
                "select textbook,coname_en,pre_learning,plan,background,assessment,project_info "
                        + "from course where coid=?", coid);
        model.addAttribute("coid", coid);
        model.addAttribute("classes", classes);
        model.addAttribute("detail", details.isEmpty() ? null : details.get(0));
        return "admin/admin_course_detail";
    }

    /**
     * 修改课程页 —— GET /admin/admin_course_modify（id1=coid）。
     * 将 coid 存入 session，表单（下拉选列 option + 内容 content）提交到 admin_course_modify1。
     */
    // 链路：admin_course.html 行内「修改」、admin_course_detail.html 底部「修改课程」按钮（均带 id1=coid）
    //       → GET /admin/admin_course_modify → 本方法；
    //       功能：把 coid 写入 session（提交处理页据此定位课程），渲染 15 个可选字段的下拉框 + 内容输入框；
    //       权限：未登录 302 回 /admin/index；去向：模板 admin_course_modify.html；本方法不查表。
    @GetMapping("/admin/admin_course_modify")
    public String courseModify(@RequestParam("id1") String coid, HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        session.setAttribute("coid", coid); // 写 session.coid，供添加班级/导入名单页使用
        return "admin/admin_course_modify";
    }

    /**
     * 修改课程处理 —— POST /admin/admin_course_modify1。
     * SQL：update course set <列名>=? where coid=?（coid 取自 session）。
     * option 为列名，经白名单校验后拼接（非法列名直接 alert('Error!')）；
     * 成功 alert('修改成功') 回 admin_course。
     */
    // 链路：admin_course_modify.html 表单（select name=option 15 个列名 + input name=content）
    //       → POST /admin/admin_course_modify1 → 本方法；
    //       功能：按 session.coid 单列 update course（option 走 COURSE_COLUMNS 白名单，值参数化）；
    //       去向：成功 alert('修改成功')、列名非法/异常 alert('Error!')，均跳 admin_course。
    @PostMapping(value = "/admin/admin_course_modify1", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String courseModify1(@RequestParam String option, @RequestParam String content,
                                HttpSession session) {
        String coid = (String) session.getAttribute("coid");
        try {
            if (!COURSE_COLUMNS.contains(option)) {
                return AdminPageUtil.alert("Error!", "admin_course"); // 非法列名直接报错
            }
            jdbc.update("update course set " + option + "=? where coid=?", content, coid);
            return AdminPageUtil.alert("修改成功", "admin_course");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_course");
        }
    }

    /**
     * 删除课程 —— GET /admin/admin_course_delete（id1=coid）。
     * SQL：delete from course where coid=…（仅删 course 主表，班级等关联表未连带删除）。
     * 成功 alert('删除成功') 回 admin_course。
     */
    // 链路：admin_course.html 行内「删除」链接（admin_course_delete?id1=coid）→ GET → 本方法；
    //       功能：delete course where coid=?（仅主表，class/attend 关联行不连带删除）；
    //       去向：成功 alert('删除成功')、异常 alert('Error!')，均 window.location.href='admin_course'；
    //       权限：未做登录校验，仅凭 URL 参数即可删除。
    @GetMapping(value = "/admin/admin_course_delete", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String courseDelete(@RequestParam("id1") String coid) {
        try {
            jdbc.update("delete from course where coid=?", coid);
            return AdminPageUtil.alert("删除成功", "admin_course");
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", "admin_course");
        }
    }

    /**
     * 添加班级 —— POST /admin/admin_course_class_insert（coid 取自 session）。
     * 逻辑：先 select tid from teacher where name=…；
     * 查到则 insert into class values (null,coid,tid,'cltime','place',student_num)；
     * <b>未查到教师也照样提示成功</b>：最后固定 alert('添加课程成功') 回
     * admin_course_detail?id1=coid；SQL 出错时 alert('Error!') 回同一页。
     */
    // 链路：admin_course_detail.html「添加班级」表单（教师姓名 name / 上课时间 cltime / 地点 place / 容量 student_num）
    //       → POST /admin/admin_course_class_insert → 本方法（coid 取自 session）；
    //       功能：select tid from teacher where name=? 命中则 insert class(coid,tid,cltime,place,student_num)；
    //       去向：固定 alert('添加课程成功') 回 admin_course_detail?id1=coid，异常 alert('Error!') 回同一页；
    //       注意：教师姓名查不到时不插入数据但依然提示成功。
    @PostMapping(value = "/admin/admin_course_class_insert", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String classInsert(@RequestParam String name, @RequestParam String cltime,
                              @RequestParam String place, @RequestParam String student_num,
                              HttpSession session) {
        String coid = (String) session.getAttribute("coid");
        String back = "admin_course_detail?id1=" + coid;
        try {
            List<Map<String, Object>> teachers = jdbc.queryForList("select tid from teacher where name=?", name);
            if (!teachers.isEmpty()) {
                int tid = ((Number) teachers.get(0).get("tid")).intValue();
                // 查得 tid：insert into class(coid,tid,cltime,place,student_num)
                jdbc.update("insert into class (coid,tid,cltime,place,student_num) values (?,?,?,?,?)",
                        Integer.parseInt(coid), tid, cltime, place, Integer.parseInt(student_num));
            }
            return AdminPageUtil.alert("添加课程成功", back);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", back);
        }
    }

    /**
     * 删除班级 —— GET /admin/admin_course_class_delete（id1=coid 仅用于回跳、id2=clid）。
     * SQL：delete from class where clid=…（班级删除对 attend/分组的影响交由外键处理）。
     * 成功 alert('删除成功') 回 admin_course_detail?id1=coid。
     */
    // 链路：admin_course_detail.html 班级行「删除」链接（admin_course_class_delete?id1=coid&id2=clid）
    //       → GET /admin/admin_course_class_delete → 本方法；
    //       功能：delete class where clid=?（id1 只用于拼回跳地址；关联 attend/分组交给外键）；
    //       去向：成功 alert('删除成功')、异常 alert('Error!')，均回 admin_course_detail?id1=coid；无登录校验。
    @GetMapping(value = "/admin/admin_course_class_delete", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String classDelete(@RequestParam("id1") String coid, @RequestParam("id2") String clid) {
        String back = "admin_course_detail?id1=" + coid;
        try {
            jdbc.update("delete from class where clid=?", clid);
            return AdminPageUtil.alert("删除成功", back);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", back);
        }
    }

    /**
     * 导入选课名单页 —— GET /admin/admin_course_student_insert（id1=coid、id2=clid）。
     * 把 coid=id1、clid=id2 写入 session；页面为 multipart 上传表单
     * （字段名 file），提交到 admin_course_student_insert1。
     */
    // 链路：admin_course_detail.html 班级行「导入选课名单」链接（?id1=coid&id2=clid）
    //       → GET /admin/admin_course_student_insert → 本方法；
    //       功能：把 coid/clid 写入 session，渲染单文件上传表单（enctype=multipart/form-data, name=file）；
    //       权限：未登录 302 回 /admin/index；去向：模板 admin_course_student_insert.html；本方法不查表。
    @GetMapping("/admin/admin_course_student_insert")
    public String studentInsertPage(@RequestParam("id1") String coid, @RequestParam("id2") String clid,
                                    HttpSession session) {
        if (!AdminPageUtil.logged(session)) {
            return "redirect:/admin/index";
        }
        session.setAttribute("coid", coid);
        session.setAttribute("clid", clid);
        return "admin/admin_course_student_insert";
    }

    /**
     * 导入选课名单处理 —— POST /admin/admin_course_student_insert1（multipart，字段 file）。
     * Excel 解析与 attend 写入逻辑见 {@link AdminExcelImportService#importAttendList}；
     * 无文件/解析出错：alert('Error!') 回 admin_course_detail?id1=coid；
     * 成功：alert('添加学生成功') 回同一页（提示文案与跳转目标保持一致）。
     */
    // 链路：admin_course_student_insert.html 上传表单（multipart 字段 file）→ POST 本端点（coid/clid 取自 session）；
    //       功能：把 Excel 交给 {@link AdminExcelImportService#importAttendList}，按 A 列学号查 student 后
    //       逐行 insert attend(sid,clid,gid=null)，已选课的学生跳过；
    //       去向：成功 alert('添加学生成功')、无文件/解析异常 alert('Error!')，均回 admin_course_detail?id1=coid。
    @PostMapping(value = "/admin/admin_course_student_insert1", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String studentInsert1(@RequestParam(value = "file", required = false) MultipartFile file,
                                 HttpSession session) {
        String coid = (String) session.getAttribute("coid");
        String clid = (String) session.getAttribute("clid");
        String back = "admin_course_detail?id1=" + coid;
        if (file == null || file.isEmpty()) {
            return AdminPageUtil.alert("Error!", back); // 未选择文件时 alert('Error!')
        }
        try (InputStream in = file.getInputStream()) {
            excelImport.importAttendList(in, clid);
        } catch (Exception e) {
            return AdminPageUtil.alert("Error!", back);
        }
        return AdminPageUtil.alert("添加学生成功", back);
    }
}
