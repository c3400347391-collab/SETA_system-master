package com.seta.teacher;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

import com.seta.util.SetaUtil;

import jakarta.servlet.http.HttpSession;

/**
 * 教师/助教模块公共权限函数库：权限函数（response/requiredParams/getPermission/
 * needPermission）与会话检查（hasLogin/hasSession/getSession）。
 *
 * <p>权限不通过时直接 response(code, msg) 退出（见 ResponseException），
 * 各方法保持固定的 SQL、码值与判断顺序。</p>
 *
 * <p>错误码对照：</p>
 * <pre>
 * 1  缺少参数                 2  助教没有此操作的权限
 * 3  没有绑定教师的野生助教    4  教师不属于此班级
 * 5  教师不属于此课程          6  教师没有这个助教
 * 7  助教不属于此班级          8  助教不属于此课程
 * 9  课程资料不属于此教师      10 课程资料不属于此助教
 * 11 课程通知不属于此教师      12 课程通知不属于此助教
 * 13 课程作业不属于此教师      14 课程作业不属于此助教
 * 410 没有登录的教师或助教     411 需要JSON数据
 * </pre>
 *
 * <p><b>接口链路总览（本类无 HTTP端点，被教师模块各控制器调用）：</b></p>
 * <ul>
 *   <li>TeacherController#check / #classInfo / #course / #info
 *       → requireTeacherOrTA + teacherHasHomework / teacherInClass / teacherInCourse，
 *       助教分支先 getTidFromTA 再 TAHasHomework / TAInClass / TAInCourse</li>
 *   <li>TeacherHomeworkController#publish / #modify / #delete / #list / #detail
 *       → 班级/作业归属 + needPermission("p_hw_deliver" 或 "p_hw_modify")</li>
 *   <li>HomeworkResultController#list / #checkAnswer / #viewAnswer / #download / #downloadCSV /
 *       #exportCSV → 作业归属 + needPermission("p_hw_review")</li>
 *   <li>HomeworkRemindController#unsubmitted / #remind → requireTeacherOrTA + p_hw_review</li>
 *   <li>出错出口：{@link #response(int, String, Object)} 抛 {@link ResponseException}，
 *       由 TeacherResponseAdvice（basePackages=com.seta.teacher）转成 {"code","msg","body"} JSON</li>
 * </ul>
 */
public final class TeacherAuth {

    private TeacherAuth() {
    }

    // ---------------- 会话检查 ----------------

    /** 判断 session.userType 是否与给定角色一致 */
    public static boolean hasLogin(HttpSession session, String type) {
        Object v = session.getAttribute("userType");
        return v != null && type.equals(v);
    }

    /** 判断 session 键是否存在 */
    public static boolean hasSession(HttpSession session, String key) {
        return session.getAttribute(key) != null;
    }

    /** 取当前登录用户 id（session.userID） */
    public static int getUserId(HttpSession session) {
        Object v = session.getAttribute("userID");
        return v == null ? 0 : ((Number) v).intValue();
    }

    // ---------------- response / 参数检查 ----------------

    /** response(code, msg, body)：输出 JSON 并退出 */
    public static void response(int code, String msg, Object body) {
        throw new ResponseException(code, msg, body);
    }

    public static void response(int code, String msg) {
        response(code, msg, "");
    }

    /** ok()：成功时输出 {"code":0,"msg":"ok","body":""} */
    public static Map<String, Object> ok() {
        return SetaUtil.json("code", 0, "msg", "ok", "body", "");
    }

    /** 两个角色都未登录时 response(410)，各接口入口处统一调用 */
    public static void requireTeacherOrTA(HttpSession session) {
        if (!hasLogin(session, "teacher") && !hasLogin(session, "TA")) {
            response(410, "没有登录的教师或助教");
        }
    }

    /**
     * 读取请求体原始 JSON 串并校验必填参数。
     * 请求体为空 → response(code, "需要JSON数据")；
     * JSON 解析失败时 requiredParams 会因对象为空报"缺少参数"。
     */
    public static Map<String, Object> readJson(String raw, int noDataCode, String... params) {
        if (raw == null || raw.isBlank()) {
            response(noDataCode, "需要JSON数据");
        }
        Map<String, Object> obj;
        try {
            obj = SetaUtil.parseJson(raw);
        } catch (Exception e) {
            response(1, "缺少参数：" + params[0]);
            return null;
        }
        requiredParams(obj, params);
        return obj;
    }

    /** requiredParams()：任一参数缺失 → response(1, "缺少参数：xxx") */
    public static void requiredParams(Map<String, Object> obj, String... params) {
        for (String param : params) {
            if (!obj.containsKey(param) || obj.get(param) == null) {
                response(1, "缺少参数：" + param);
            }
        }
    }

    // ---------------- 归属/权限校验 ----------------

    /** SELECT hid FROM homework NATURAL JOIN class WHERE tid = ? AND hid = ? → 无行: 13 */
    public static void teacherHasHomework(JdbcTemplate jdbc, Integer tid, Integer hid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT hid FROM homework NATURAL JOIN class WHERE tid = ? AND hid = ?",
                Integer.class, tid, hid);
        if (rows.isEmpty()) {
            response(13, "课程作业不属于此教师");
        }
    }

    /** SELECT hid FROM homework NATURAL JOIN class NATURAL JOIN ta_assist WHERE taid = ? AND hid = ? → 无行: 14 */
    public static void TAHasHomework(JdbcTemplate jdbc, Integer taid, Integer hid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT hid FROM homework NATURAL JOIN class NATURAL JOIN ta_assist WHERE taid = ? AND hid = ?",
                Integer.class, taid, hid);
        if (rows.isEmpty()) {
            response(14, "课程作业不属于此助教");
        }
    }

    /** SELECT anid FROM anouncement WHERE tid = ? AND anid = ? → 无行: 11 */
    public static void teacherHasAnnouncement(JdbcTemplate jdbc, Integer tid, Integer anid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT anid FROM anouncement WHERE tid = ? AND anid = ?",
                Integer.class, tid, anid);
        if (rows.isEmpty()) {
            response(11, "课程通知不属于此教师");
        }
    }

    /** SELECT anid FROM anouncement NATURAL JOIN course NATURAL JOIN class NATURAL JOIN ta_assist WHERE tid = ? AND anid = ? → 无行: 12 */
    public static void TAHasAnnouncement(JdbcTemplate jdbc, Integer tid, Integer anid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT anid FROM anouncement NATURAL JOIN course NATURAL JOIN class NATURAL JOIN ta_assist WHERE tid = ? AND anid = ?",
                Integer.class, tid, anid);
        if (rows.isEmpty()) {
            response(12, "课程通知不属于此助教");
        }
    }

    /** SELECT mid FROM ta_assist NATURAL JOIN class NATURAL JOIN course NATURAL JOIN material WHERE taid = ? AND mid = ? → 无行: 10 */
    public static void TAHasMaterial(JdbcTemplate jdbc, Integer taid, Integer mid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT mid FROM ta_assist NATURAL JOIN class NATURAL JOIN course NATURAL JOIN material WHERE taid = ? AND mid = ?",
                Integer.class, taid, mid);
        if (rows.isEmpty()) {
            response(10, "课程资料不属于此助教");
        }
    }

    /** SELECT mid FROM material NATURAL JOIN course NATURAL JOIN class WHERE tid = ? AND mid = ? → 无行: 9 */
    public static void teacherHasMaterial(JdbcTemplate jdbc, Integer tid, Integer mid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT mid FROM material NATURAL JOIN course NATURAL JOIN class WHERE tid = ? AND mid = ?",
                Integer.class, tid, mid);
        if (rows.isEmpty()) {
            response(9, "课程资料不属于此教师");
        }
    }

    /** SELECT taid FROM ta_assist NATURAL JOIN class WHERE taid = ? AND coid = ? → 无行: 8 */
    public static void TAInCourse(JdbcTemplate jdbc, Integer taid, Integer coid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT taid FROM ta_assist NATURAL JOIN class WHERE taid = ? AND coid = ?",
                Integer.class, taid, coid);
        if (rows.isEmpty()) {
            response(8, "助教不属于此课程");
        }
    }

    /** SELECT taid FROM ta_assist WHERE taid = ? AND clid = ? → 无行: 7（取值为 false 时报 7，语义等同无行） */
    public static void TAInClass(JdbcTemplate jdbc, Integer taid, Integer clid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT taid FROM ta_assist WHERE taid = ? AND clid = ?",
                Integer.class, taid, clid);
        if (rows.isEmpty()) {
            response(7, "助教不属于此班级");
        }
    }

    /** SELECT tid FROM ta_assist NATURAL JOIN class WHERE tid = ? AND taid = ? → 无行: 6 */
    public static void teacherHasTA(JdbcTemplate jdbc, Integer tid, Integer taid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT tid FROM ta_assist NATURAL JOIN class WHERE tid = ? AND taid = ?",
                Integer.class, tid, taid);
        if (rows.isEmpty()) {
            response(6, "教师没有这个助教");
        }
    }

    /** SELECT coid FROM class WHERE tid = ? AND coid = ? → 无行: 5 */
    public static void teacherInCourse(JdbcTemplate jdbc, Integer tid, Integer coid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT coid FROM class WHERE tid = ? AND coid = ?",
                Integer.class, tid, coid);
        if (rows.isEmpty()) {
            response(5, "教师不属于此课程");
        }
    }

    /** SELECT clid FROM class WHERE tid = ? AND clid = ? → 无行: 4 */
    public static void teacherInClass(JdbcTemplate jdbc, Integer tid, Integer clid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT clid FROM class WHERE tid = ? AND clid = ?",
                Integer.class, tid, clid);
        if (rows.isEmpty()) {
            response(4, "教师不属于此班级");
        }
    }

    /**
     * SELECT tid FROM class JOIN ta_assist WHERE taid = ?（该 JOIN 无 ON 条件，
     * 取第一行 tid）→ 无行: 3 "没有绑定教师的野生助教"。
     */
    public static int getTidFromTA(JdbcTemplate jdbc, Integer taid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT tid FROM class JOIN ta_assist WHERE taid = ?",
                Integer.class, taid);
        if (rows.isEmpty()) {
            response(3, "没有绑定教师的野生助教");
        }
        Integer tid = rows.get(0);
        return tid == null ? 0 : tid;
    }

    /**
     * SELECT {param} FROM ta_assist NATURAL JOIN ta_permission WHERE taid = ?
     * 权限位为 bit(1)（JDBC 返回 Boolean），统一换算成 0/1；无行时返回 null，
     * 后续 null == 0 判定无权限，此处同样返回 0。
     * param 仅由内部固定传入列名（p_hw_deliver 等），不做外部拼接。
     */
    public static int getPermission(JdbcTemplate jdbc, int taid, String param) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + param + " FROM ta_assist NATURAL JOIN ta_permission WHERE taid = ?", taid);
        if (rows.isEmpty()) {
            return 0;
        }
        return bitToInt(rows.get(0).get(param));
    }

    /** needPermission(param)：当前登录助教权限位为 0 → response(2) */
    public static void needPermission(JdbcTemplate jdbc, HttpSession session, String param) {
        int taid = getUserId(session);
        if (getPermission(jdbc, taid, param) == 0) {
            response(2, "助教没有此操作的权限");
        }
    }

    /** bit(1)/数值统一转 0/1 */
    public static int bitToInt(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Boolean b) {
            return b ? 1 : 0;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v instanceof byte[] bytes) {
            return bytes.length > 0 && bytes[0] != 0 ? 1 : 0;
        }
        return 0;
    }

    // ---------------- 通用取值辅助（弱类型转换） ----------------

    /** 转字符串：null → ""，数字 → 去掉多余 .0 */
    public static String toStr(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Number n && !(v instanceof Double || v instanceof Float)) {
            return String.valueOf(n.longValue());
        }
        return String.valueOf(v);
    }

    /** 转整数：解析前导数字，失败/空为 0 */
    public static int toInt(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        String s = String.valueOf(v).trim();
        try {
            return (int) Double.parseDouble(s.isEmpty() ? "0" : s);
        } catch (NumberFormatException e) {
            try {
                return (int) Double.parseDouble(s.replaceAll("^([+-]?\\d+).*$", "$1"));
            } catch (Exception e2) {
                return 0;
            }
        }
    }
}
