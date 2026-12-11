package com.seta.student;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seta.util.SetaUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学生端「课程/班级/公告/资料/教师信息」接口集合。
 *
 * <p>接口与静态页对照（student/ 目录）：</p>
 * <ul>
 *   <li>Course_list            → GET  /student/Course_list</li>
 *   <li>Course_detail          → POST /student/Course_detail（application/text JSON 串）</li>
 *   <li>Class_detail           → GET  /student/Class_detail</li>
 *   <li>Course_Notice_list     → GET  /student/Course_Notice_list</li>
 *   <li>Course_Material_list   → GET  /student/Course_Material_list</li>
 *   <li>Course_TeacherInfo_detail → POST /student/Course_TeacherInfo_detail（application/text JSON 串）</li>
 * </ul>
 *
 * <p>公共数据结构（course/course_class/announcement/material/path 等）以 LinkedHashMap
 * 构造等价的 JSON，逻辑融入各端点，不单独成类。
 * 失败时返回 "fail_xxx" 纯文本（HTTP 仍为 200），
 * 因此本类全部端点返回 String，与前端 dataType:'text' / eval 的用法完全兼容。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>学生课程列表 static/student/Course_list.html（页面加载即 $.ajax）
 *       → GET /student/Course_list → {@link #courseList(HttpSession)}
 *       → student_info + (class natural join course inner join teacher) inner join attend
 *       → 纯文本「学生姓名&&&课程数组 JSON」→ createCourseBlock() 渲染 .course-card</li>
 *   <li>课程详情 static/student/Course_detail.html（地址栏 ?coid=，POST JSON 串）
 *       → POST /student/Course_detail → {@link #courseDetail(String)}
 *       → course 表整行 → JSON 对象 → 页面向 #coname/#cocode 等逐项赋值</li>
 *   <li>课程主页顶部信息 static/student/Course_main.html 的 show_info()（地址栏 ?clid=）
 *       → GET /student/Class_detail → {@link #classDetail(int, HttpSession)}
 *       → course natural join class → JSON 对象 → addInfo() 拼进 #info_div</li>
 *   <li>课程主页「课程通知」区块 Course_main.html 的 show_notice()
 *       → GET /student/Course_Notice_list → {@link #noticeList(int, int, HttpSession)}
 *       → anouncement 表 → JSON 数组 → singleNoticeString() 生成通知卡片</li>
 *   <li>课程主页「资源列表」区块 Course_main.html 的 get_show_material_folder()（目录逐级下钻）
 *       → GET /student/Course_Material_list → {@link #materialList(int, int, String, HttpSession)}
 *       → material 表（father 链回溯面包屑）→ 「面包屑数组&&&子项数组」文本</li>
 *   <li>课程主页「查看教师信息」按钮（jump_teacherInfo() 打开新窗口 ?tid=，POST JSON 串）
 *       → POST /student/Course_TeacherInfo_detail → {@link #teacherInfoDetail(String)}
 *       → teacher 表整行（desc_achive 别名为 desc_achieve）→ JSON 对象
 *       → static/student/Course_TeacherInfo_detail.html 逐项填充</li>
 * </ul>
 */
@RestController
public class StudentController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public StudentController(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** 将对象序列化为 JSON 串 */
    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new RuntimeException("JSON 序列化失败", e);
        }
    }

    /** 从 session 取 userID（登录时由 LoginController 写入 Integer），未登录返回 null */
    private Integer sid(HttpSession session) {
        Object o = session.getAttribute("userID");
        return o == null ? null : ((Number) o).intValue();
    }

    // ==================================================================
    // Course_list —— 学生主页课程列表
    // 输出：学生姓名 + "&&&" + 课程班级数组 JSON（前端 split("&&&") 分别渲染）
    // 未登录时 sid 为 null，直接返回 fail_select_error（页面 alert「没有登陆的学生!」）
    // ==================================================================
    // 链路：static/student/Course_list.html 的 $(document).ready() 里 $.ajax url:'Course_list'（dataType:'text'）
    //       功能：读当前登录学生姓名 + 其已选教学班的课程信息，供首页问候语与课程卡片
    //       去向：student_info（姓名）、class/course/teacher/attend（课程+班级+教师），返回「姓名&&&JSON 数组」
    //       权限：仅校验 session.userID，无学生角色位校验；未登录返回 fail_select_error（页面 alert「没有登陆的学生!」）
    @GetMapping(value = "/student/Course_list", produces = "text/plain;charset=UTF-8")
    public String courseList(HttpSession session) {
        Integer sid = sid(session);
        // sid 为 null 时无法按学生查询姓名，返回 fail_select_error
        if (sid == null) {
            return "fail_select_error";
        }

        // select name from student_info where sid = $sid
        List<Map<String, Object>> stu = jdbc.queryForList(
                "select name from student_info where sid = ?", sid);
        if (stu.isEmpty()) {
            return "fail_no_student";
        }
        String name = String.valueOf(stu.get(0).get("name"));

        // 原 SQL：select * from (class natural join course inner join teacher on class.tid = teacher.tid)
        //         inner join attend on class.clid = attend.clid where attend.sid = $sid
        // 仅输出 course_class 的 22 个属性（不含 username/password 等），
        // 故此处按属性做等价投影；FROM/JOIN/WHERE 与上述 SQL 完全一致。
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select coid, class.clid, class.tid, cltime, place, student_num, "
                        // college 在 course 与 teacher 两表均存在，须限定表名（select * 时须按列位置取值）
                        + "coname, textbook, cocode, cotype, semster, coname_en, course.college, credit, "
                        + "week_learn_time, weight, pre_learning, plan, background, assessment, project_info, "
                        + "teacher.name as tname "
                        + "from (class natural join course inner join teacher on class.tid = teacher.tid) "
                        + "inner join attend on class.clid = attend.clid where attend.sid = ?", sid);

        // 先拼姓名、"&&&"，再判断课程为空 → 返回 fail_no_course（此时输出为 "姓名&&&fail_no_course"）
        if (rows.isEmpty()) {
            return name + "&&&" + "fail_no_course";
        }
        return name + "&&&" + json(rows);
    }

    // ==================================================================
    // Course_detail —— 课程详情（无登录校验）
    // 请求：POST JSON 串 {coid}（contentType application/text，故用 @RequestBody String）
    // 输出：course 表整行 JSON（16 列，键名与原 course 类属性一致）
    // ==================================================================
    // 链路：static/student/Course_detail.html（地址栏 ?coid=xxx）加载后 $.ajax POST JSON 串 {coid}，contentType application/text
    //       功能：按 coid 取课程完整信息，填充课程详情页的课程代码/学分/教材/考核等栏目
    //       去向：course 表（select *），返回单行 JSON 对象；查不到返回 fail_error_result
    //       权限：无登录校验（匿名可直接读取课程信息）
    @PostMapping(value = "/student/Course_detail", produces = "text/plain;charset=UTF-8")
    public String courseDetail(@RequestBody String raw) {
        Map<String, Object> param = SetaUtil.parseJson(raw);
        int coid = SetaUtil.getInt(param, "coid");

        // select * from course where coid = '$coid'
        List<Map<String, Object>> rows =
                jdbc.queryForList("select * from course where coid = ?", coid);
        // 必须恰好 1 行，否则返回 fail_error_result
        if (rows.size() != 1) {
            return "fail_error_result";
        }
        return json(rows.get(0));
    }

    // ==================================================================
    // Class_detail —— 课程主页顶部的「教学班+课程」合并信息
    // 请求：GET clid
    // 输出：course natural join class 整行 JSON（21 列，与原 course_class 类属性一一对应）
    // ==================================================================
    // 链路：static/student/Course_main.html（课程卡片跳转 ?tid=&coid=&clid=）的 show_info()
    //       功能：取该教学班的课程+班级合并信息（课程名/时间/地点/教学计划等），渲染主页顶部 #course 卡片
    //       去向：course natural join class（按 clid），返回单行 JSON 对象；随后 addInfo() 写 #info_div
    //       权限：session.userID 非空即可，未登录返回 fail_no_user（页面 alert「没有登陆的学生!」）
    @GetMapping(value = "/student/Class_detail", produces = "text/plain;charset=UTF-8")
    public String classDetail(@RequestParam("clid") int clid, HttpSession session) {
        if (sid(session) == null) {
            return "fail_no_user";
        }
        // select * from course natural join class where class.clid = $clid
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from course natural join class where class.clid = ?", clid);
        if (rows.size() != 1) {
            return "fail_error_result";
        }
        return json(rows.get(0));
    }

    // ==================================================================
    // Course_Notice_list —— 课程公告列表
    // 请求：GET tid, coid；输出：anouncement 整表行数组（按 adate 倒序）
    // ==================================================================
    // 链路：static/student/Course_main.html「课程通知」折叠区 → show_notice() 带 coid/tid GET
    //       功能：列出该教师在该课程下发布的公告，重要通知(type='e')置顶、其余按 adate 倒序（问卷第 38 题）
    //       去向：anouncement 表（按 tid+coid 过滤），返回 JSON 数组 → singleNoticeString() 渲染通知卡片
    //       权限：session.userID 非空；未登录返回 fail_no_user，页面静默不渲染
    @GetMapping(value = "/student/Course_Notice_list", produces = "text/plain;charset=UTF-8")
    public String noticeList(@RequestParam("tid") int tid, @RequestParam("coid") int coid,
                             HttpSession session) {
        if (sid(session) == null) {
            return "fail_no_user";
        }
        // select * from anouncement where tid = $tid and coid = $coid order by adate desc
        // 重要通知（type='e'）置顶，其余按时间倒序 —— 对应问卷第 38 题
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from anouncement where tid = ? and coid = ? "
                        + "order by case when type = 'e' then 0 else 1 end, adate desc", tid, coid);
        if (rows.isEmpty()) {
            return "fail_no_notice";
        }
        return json(rows);
    }

    // ==================================================================
    // Course_Material_list —— 课程资料目录浏览
    // 请求：GET tid, coid, dir（dir="root" 表示根目录，否则为当前目录 mid）
    // 输出：面包屑路径数组 JSON + "&&&" + 当前目录子项数组 JSON（可为 "fail_no_material"）
    // ==================================================================
    // 链路：static/student/Course_main.html「资源列表」折叠区 → get_show_material_folder()（根目录 dir=root），
    //       点目录行 select_material(mid) 或面包屑时以 dir=mid 重进；功能：按 material.father 回溯生成面包屑
    //       去向：material 表（父目录 + 当前目录子项）→「面包屑数组 JSON&&&子项数组 JSON」
    //       权限：session.userID 非空；fail_no_user（未登录）/fail_no_material（无子项，页面清空列表）
    @GetMapping(value = "/student/Course_Material_list", produces = "text/plain;charset=UTF-8")
    public String materialList(@RequestParam("tid") int tid, @RequestParam("coid") int coid,
                               @RequestParam("dir") String currDir, HttpSession session) {
        if (sid(session) == null) {
            return "fail_no_user";
        }

        List<Map<String, Object>> pathArr = new ArrayList<>();
        Object dir;

        if ("root".equals(currDir)) {
            // 根目录：select * from material where tid = $tid and coid = $coid and isnull(father)
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select * from material where tid = ? and coid = ? and isnull(father)", tid, coid);
            if (rows.isEmpty()) {
                return "fail_no_material";
            }
            Map<String, Object> row = rows.get(0);
            Map<String, Object> path = new LinkedHashMap<>();
            path.put("mid", row.get("mid"));
            path.put("name", row.get("name"));
            pathArr.add(path);
            dir = row.get("mid");
        } else {
            // 指定目录：沿 father 链向上回溯生成面包屑
            dir = Integer.parseInt(currDir);
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select * from material where mid = ?", dir);
            if (rows.isEmpty()) {
                return "fail_no_material";
            }
            Map<String, Object> row = rows.get(0);
            Map<String, Object> path = new LinkedHashMap<>();
            path.put("mid", row.get("mid"));
            path.put("name", row.get("name"));
            pathArr.add(path);
            // while ($row_select[1] != null) —— father 列非 NULL 则继续向上
            Object father = row.get("father");
            while (father != null) {
                List<Map<String, Object>> up = jdbc.queryForList(
                        "select * from material where mid = ?", father);
                if (up.isEmpty()) {
                    return "fail_no_material";
                }
                row = up.get(0);
                path = new LinkedHashMap<>();
                path.put("mid", row.get("mid"));
                path.put("name", row.get("name"));
                pathArr.add(path);
                father = row.get("father");
            }
        }

        // 先拼路径数组、"&&&"，再查子项；子项为空 → 返回 fail_no_material
        String pathJson = json(pathArr);

        // select * from material where father = $dir
        List<Map<String, Object>> materials = jdbc.queryForList(
                "select * from material where father = ?", dir);
        if (materials.isEmpty()) {
            return pathJson + "&&&" + "fail_no_material";
        }
        return pathJson + "&&&" + json(materials);
    }

    // ==================================================================
    // Course_TeacherInfo_detail —— 教师个人信息页（无登录校验）
    // 请求：POST JSON 串 {tid}
    // 输出：teacher 表该行 JSON。注意：JSON 键为 desc_achieve（与前端字段名一致），
    //       而数据库列名为 desc_achive（建表笔误），故查询时用别名对齐。
    // ==================================================================
    // 链路：「查看教师信息」按钮 jump_teacherInfo() 新窗口打开 Course_TeacherInfo_detail.html?tid= → 该页 $.ajax POST {tid}
    //       功能：展示教师基本信息、科研方向、教学评价、科研成果/著作/荣誉
    //       去向：teacher 表（desc_achive 建表笔误，查询时别名 desc_achieve）→ 单行 JSON 对象
    //       权限：无登录校验（匿名可查教师公开信息）
    @PostMapping(value = "/student/Course_TeacherInfo_detail", produces = "text/plain;charset=UTF-8")
    public String teacherInfoDetail(@RequestBody String raw) {
        Map<String, Object> param = SetaUtil.parseJson(raw);
        int tid = SetaUtil.getInt(param, "tid");

        // select * from teacher where tid = $tid（按 teacher_info 类 16 个属性做等价投影）
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select tid, name, gender, phone, email, college, department, position, education, "
                        + "direction, past_evaluation, desc_achive as `desc_achieve`, desc_teach_type, "
                        + "desc_publish, desc_honor, desc_more from teacher where tid = ?", tid);
        if (rows.size() != 1) {
            return "fail_no_teacher";
        }
        return json(rows.get(0));
    }
}
