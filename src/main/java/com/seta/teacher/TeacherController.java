package com.seta.teacher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.seta.util.SetaUtil;

import jakarta.servlet.http.HttpSession;

/**
 * 教师模块基础接口：
 * <ul>
 *   <li>teacher/check    → POST /teacher/check（作业归属查询，批改页头部信息）</li>
 *   <li>teacher/class    → POST /teacher/class（班级信息）</li>
 *   <li>teacher/course   → POST /teacher/course（课程信息 + 班级列表 + 资料根目录）</li>
 *   <li>teacher/info     → POST /teacher/info（个人中心：身份、姓名、课程列表）</li>
 *   <li>teacher/error    → 纯错误码说明文档（&lt;pre&gt; 静态文本，无任何逻辑，不设端点）</li>
 * </ul>
 * 会话+DB 公共依赖与权限函数库相应融入 {@link TeacherAuth}
 * 的会话检查与归属/权限校验方法中。
 *
 * <p>所有接口流程：先 410 登录检查 → 411/参数检查 →
 * 教师/助教归属校验 → 业务查询 → response(0,"ok",body)。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/teacher/teacher-center.html（$.ajax postJSON "info"）、static/js/rubric-teacher.js
 *       → POST /teacher/info → {@link #info()} → teacher / ta_info / course+class / ta_assist
 *       → JSON body{type,name,courses[]} → 问候区姓名+身份、“我的课程”卡片</li>
 *   <li>static/teacher/course.html?coid=（getRequest 取 coid 后 postJSON "course"）、rubric-teacher.js
 *       → POST /teacher/course → {@link #course()} → course / class / material
 *       → JSON body{course_info,classes[],root_mid} → 课程信息卡、班级卡、资源树根目录</li>
 *   <li>static/teacher/class.html?clid=（get_class_info）、static/teacher/homework.html（get_class_info）
 *       → POST /teacher/class → {@link #classInfo()} → class / course
 *       → JSON body{coid,cltime,place,student_num,coname} → 面包屑课程链接与作业卡“完成人数/应交人数”</li>
 *   <li>static/teacher/check.html?hid=（get_bkg_info）、镜像页 check2.html（同函数）
 *       → POST /teacher/check → {@link #check()} → homework / class / course
 *       → JSON body{coid,clid,coname} → 批改页面包屑的课程/班级链接</li>
 * </ul>
 */
@RestController
public class TeacherController {

    private final JdbcTemplate jdbc;

    public TeacherController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ================= teacher/check =================
    // {"hid": 15} → body {coid, clid, coname}；码 550
    // 链路：static/teacher/check.html?hid=（get_bkg_info，check2.html 同函数）
    //       → POST /teacher/check，先 410 登录检查再按 hid 校验作业归属（教师 13 / 助教 14）
    //       → 查 class NATURAL JOIN homework 取 clid/coid，再查 course.coname
    //       → 返回 JSON body{coid,clid,coname}，渲染批改页面包屑的课程与班级链接
    @PostMapping(value = "/teacher/check", produces = "application/json;charset=UTF-8")
    public Map<String, Object> check(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        Integer hid = TeacherAuth.toInt(obj.get("hid"));

        Integer coid;
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT coid, clid FROM class NATURAL JOIN homework WHERE hid = ?", hid);
            Map<String, Object> row = rows.isEmpty() ? null : rows.get(0);
            coid = row == null ? null : TeacherAuth.toInt(row.get("coid"));
            Integer clid = row == null ? null : TeacherAuth.toInt(row.get("clid"));

            List<Map<String, Object>> crows = jdbc.queryForList(
                    "SELECT coname FROM course WHERE coid = ?", coid);
            String coname = crows.isEmpty() ? null : SetaUtil.getStr(crows.get(0), "coname");

            // 字段顺序固定：coid, clid, coname（JSON 键序与查询列序一致）
            Map<String, Object> roughData = new LinkedHashMap<>();
            roughData.put("coid", coid);
            roughData.put("clid", clid);
            roughData.put("coname", coname);
            return SetaUtil.json("code", 0, "msg", "ok", "body", roughData);
        } catch (DataAccessException e) {
            TeacherAuth.response(550, "数据库查询错误");
            return null;
        }
    }

    // ================= teacher/class =================
    // {"clid": 1} → body {coid, cltime, place, student_num, coname}；码 518
    // 链路：static/teacher/class.html?clid=（get_class_info）、static/teacher/homework.html（get_class_info）
    //       → POST /teacher/class，410 登录检查后按 clid 校验归属（教师 4 / 助教 7）
    //       → 查 class（cltime/place/student_num/coid）再查 course.coname
    //       → 返回 JSON body{coid,cltime,place,student_num,coname} → 面包屑课程链接、作业卡应交人数
    @PostMapping(value = "/teacher/class", produces = "application/json;charset=UTF-8")
    public Map<String, Object> classInfo(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "clid");
        Integer clid = TeacherAuth.toInt(obj.get("clid"));

        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherInClass(jdbc, uid, clid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.TAInClass(jdbc, uid, clid);
        }

        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT coid, cltime, place, student_num FROM class WHERE clid = ?", clid);
            Map<String, Object> row = rows.isEmpty() ? null : rows.get(0);
            Integer coid = row == null ? null : TeacherAuth.toInt(row.get("coid"));

            List<Map<String, Object>> crows = jdbc.queryForList(
                    "SELECT coname FROM course WHERE coid = ?", coid);
            String coname = crows.isEmpty() ? null : SetaUtil.getStr(crows.get(0), "coname");

            Map<String, Object> roughData = new LinkedHashMap<>();
            roughData.put("coid", coid);
            roughData.put("cltime", row == null ? null : row.get("cltime"));
            roughData.put("place", row == null ? null : row.get("place"));
            roughData.put("student_num", row == null ? null : row.get("student_num"));
            roughData.put("coname", coname);
            return SetaUtil.json("code", 0, "msg", "ok", "body", roughData);
        } catch (DataAccessException e) {
            TeacherAuth.response(518, "数据库查询错误");
            return null;
        }
    }

    // ================= teacher/course =================
    // {"coid": 1} → body {course_info{...}, classes[...], root_mid}；码 200(根目录失败)
    // 链路：static/teacher/course.html?coid=（$.ajax "course"）、static/js/rubric-teacher.js（apiPost）
    //       → POST /teacher/course，410 登录检查后校验课程归属（教师 5 / 助教 8）
    //       → 查 course NATURAL JOIN class 拼 course_info、查 class 列表；material 缺 ROOT 时插入根目录
    //       → 返回 JSON body{course_info,classes[],root_mid} → 课程信息卡/班级卡/资源列表根目录
    @PostMapping(value = "/teacher/course", produces = "application/json;charset=UTF-8")
    public Map<String, Object> course(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "coid");
        Integer coid = TeacherAuth.toInt(obj.get("coid"));

        boolean isTeacher = TeacherAuth.hasLogin(session, "teacher");
        int tid;
        if (isTeacher) {
            tid = uid;
            TeacherAuth.teacherInCourse(jdbc, tid, coid);
        } else {
            tid = TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.TAInCourse(jdbc, uid, coid);
        }

        // course_info：字段顺序固定（coid 只绑定局部变量，不进 body）
        Map<String, Object> courseInfo = new LinkedHashMap<>();
        List<Map<String, Object>> crows = jdbc.queryForList(
                "SELECT coid, coname, textbook, cocode, cotype, semster, coname_en, "
                        + "college, credit, week_learn_time, weight, pre_learning, plan, "
                        + "background, assessment, project_info "
                        + "FROM course NATURAL JOIN class WHERE tid = ? AND coid = ?", tid, coid);
        if (!crows.isEmpty()) {
            Map<String, Object> row = crows.get(0);
            for (String key : new String[] {"coname", "textbook", "cocode", "cotype", "semster",
                    "coname_en", "college", "credit", "week_learn_time", "weight",
                    "pre_learning", "plan", "background", "assessment", "project_info"}) {
                courseInfo.put(key, row.get(key));
            }
        }

        // classInfo：教师/助教分别查询
        List<Map<String, Object>> classes = new ArrayList<>();
        if (isTeacher) {
            classes = jdbc.queryForList(
                    "SELECT clid, cltime, place, student_num FROM class WHERE tid = ? AND coid = ?", tid, coid);
        } else {
            classes = jdbc.queryForList(
                    "SELECT clid, cltime, place, student_num FROM class NATURAL JOIN ta_assist WHERE taid = ? AND coid = ?",
                    uid, coid);
        }

        // material 根目录：不存在则创建（先用 getMid 查，缺则 INSERT）
        int rootMid = getMid(tid, coid);
        if (rootMid == -1) {
            String uploadtime = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(SetaUtil.now());
            jdbc.update("INSERT INTO material(mid, father, type, name, size, uploadtime, url, tid, coid, download) "
                    + "VALUES(NULL, NULL, ?, ?, 0, ?, NULL, ?, ?, 0)", "ROOT", "根目录", uploadtime, tid, coid);
            rootMid = getMid(tid, coid);
            if (rootMid == -1) {
                TeacherAuth.response(200, "无法获取课程资料的根目录");
            }
        }

        Map<String, Object> roughData = new LinkedHashMap<>();
        roughData.put("course_info", courseInfo);
        roughData.put("classes", classes);
        roughData.put("root_mid", rootMid);
        return SetaUtil.json("code", 0, "msg", "ok", "body", roughData);
    }

    /** 根目录 mid 查询：SELECT mid FROM material WHERE tid = ? AND coid = ? AND type = 'ROOT' */
    private int getMid(int tid, Integer coid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT mid FROM material WHERE tid = ? AND coid = ? AND type = ?", tid, coid, "ROOT");
        if (rows.isEmpty()) {
            return -1;
        }
        return TeacherAuth.toInt(rows.get(0).get("mid"));
    }

    // ================= teacher/info =================
    // {} → body {type: "teacher"|"TA", name, courses[{coid,coname,college,cotype,plan}]}；码 515/516/517
    // 链路：static/teacher/teacher-center.html（$.ajax postJSON "info"）、static/js/rubric-teacher.js
    //       → POST /teacher/info，410 登录检查；按 session.userType 走教师或助教分支
    //       → 查 teacher.name 或 ta_info.name，再查 course+class（助教连 ta_assist）
    //       → 返回 body{type:"teacher"|"TA",name,courses[]} → 问候区、我的课程卡片、资料页分支
    @PostMapping(value = "/teacher/info", produces = "application/json;charset=UTF-8")
    public Map<String, Object> info(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        boolean isTeacher = TeacherAuth.hasLogin(session, "teacher");
        String name;
        if (isTeacher) {
            try {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT name FROM teacher WHERE tid = ?", uid);
                name = rows.isEmpty() ? null : str(rows.get(0).get("name"));
            } catch (DataAccessException e) {
                TeacherAuth.response(515, "数据库查询错误");
                return null;
            }
        } else {
            try {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT name FROM ta_info WHERE taid = ?", uid);
                name = rows.isEmpty() ? null : str(rows.get(0).get("name"));
            } catch (DataAccessException e) {
                TeacherAuth.response(516, "数据库查询错误");
                return null;
            }
        }

        List<Map<String, Object>> courses;
        try {
            if (isTeacher) {
                courses = jdbc.queryForList(
                        "SELECT DISTINCT coid, coname, college, cotype, plan FROM course NATURAL JOIN class WHERE tid = ?",
                        uid);
            } else {
                courses = jdbc.queryForList(
                        "SELECT DISTINCT coid, coname, college, cotype, plan FROM course NATURAL JOIN class NATURAL JOIN ta_assist WHERE taid = ?",
                        uid);
            }
        } catch (DataAccessException e) {
            TeacherAuth.response(517, "数据库查询错误");
            return null;
        }

        Map<String, Object> detailData = new LinkedHashMap<>();
        detailData.put("type", isTeacher ? "teacher" : "TA");
        detailData.put("name", name);
        detailData.put("courses", courses);
        return SetaUtil.json("code", 0, "msg", "ok", "body", detailData);
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
