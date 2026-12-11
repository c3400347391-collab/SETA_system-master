package com.seta.course;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * course 模块公共支撑组件 —— 汇聚 course 包各控制器共用的
 * 响应构造、入参校验、登录/归属/权限校验与 SQL 包装。
 *
 * <p>方法一览：</p>
 * <ul>
 *   <li>resp()                   → {@link #resp(int, String, Object)} / {@link #ok()} / {@link #fail(int, String)}</li>
 *   <li>requiredParams()         → {@link #requiredParams(Map, String...)}</li>
 *   <li>hasLogin()/getSession()  → {@link #hasLogin(HttpSession, String)} / {@link #uid(HttpSession)}</li>
 *   <li>getTidFromTA()           → {@link #getTidFromTA(int)}（错误码 3/503）</li>
 *   <li>teacherInClass()         → {@link #teacherInClass(int, int)}（错误码 4/504）</li>
 *   <li>teacherInCourse()        → {@link #teacherInCourse(int, int)}（错误码 5/505）</li>
 *   <li>teacherHasTA()           → {@link #teacherHasTA(int, int)}（错误码 6/506）</li>
 *   <li>TAInClass()              → {@link #TAInClass(int, int)}（错误码 7/507）</li>
 *   <li>TAInCourse()             → {@link #TAInCourse(int, int)}（错误码 8/508）</li>
 *   <li>teacherHasMaterial()     → {@link #teacherHasMaterial(int, int)}（错误码 9/509）</li>
 *   <li>TAHasMaterial()          → {@link #TAHasMaterial(int, int)}（错误码 10/510）</li>
 *   <li>teacherHasAnnouncement() → {@link #teacherHasAnnouncement(int, int)}（错误码 11/511）</li>
 *   <li>TAHasAnnouncement()      → {@link #TAHasAnnouncement(int, int)}（错误码 12/512）</li>
 *   <li>getPermission()/needPermission() → {@link #needPermission(int, String)}（错误码 2/501）</li>
 * </ul>
 *
 * <p>所有校验失败时抛出 {@link RespException}，由统一处理器转为 JSON 响应；
 * SQL 语句改为参数化防注入，错误码沿用既有约定。</p>
 *
 * <p><b>接口链路总览（本类不含端点，是被 course 包各控制器共用的校验/取数层）：</b></p>
 * <ul>
 *   <li>教师课程页 static/teacher/course.html → 课程资料 8 个端点（{@link MaterialController}）
 *       → 本类 {@code hasLogin/uid/jsonBody/requiredParams} 负责登录与入参，
 *       {@code teacherHasMaterial/TAHasMaterial/teacherInCourse/TAInCourse/needPermission/getTidFromTA}
 *       负责归属与权限位（错误码 5/8/9/10/2/3，SQL 错 501/503/505/508/509/510）</li>
 *   <li>同页课程通知 5 个端点（{@link NoticeController}）
 *       → {@code teacherHasAnnouncement/TAHasAnnouncement/teacherInCourse/TAInCourse/needPermission}
 *       （错误码 11/12/5/8/2，SQL 错 511/512）</li>
 *   <li>教师班级页 static/teacher/class.html 助教管理 7 个端点（{@link TaController}）
 *       → {@code teacherInClass/teacherHasTA/TAInClass/getTidFromTA}（错误码 4/6/7/3）</li>
 *   <li>所有校验失败统一抛出 {@link RespException}，由 {@link CourseResponseAdvice} 转为
 *       HTTP 200 的 {"code","msg","body"}；涉及数据表：class、course、teacher、ta_assist、
 *       ta_permission、material、anouncement</li>
 * </ul>
 */
@Component
public class CourseSupport {

    private final JdbcTemplate jdbc;

    public CourseSupport(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================== 响应构造 ====================

    /**
     * 构造 {"code","msg","body"} 结构的 JSON Map。
     * 注意键名是 "msg"（不是登录模块的 "message"），键序 code → msg → body。
     */
    public static Map<String, Object> resp(int code, String msg, Object body) {
        return SetaUtil.json("code", code, "msg", msg, "body", body);
    }

    /** 无参成功响应：{"code":0,"msg":"ok","body":""} */
    public static Map<String, Object> ok() {
        return resp(0, "ok", "");
    }

    /** 带 body 的成功响应：{"code":0,"msg":"ok","body":data} */
    public static Map<String, Object> ok(Object body) {
        return resp(0, "ok", body);
    }

    /** 构造失败响应异常（body 恒为空串） */
    public static RespException fail(int code, String msg) {
        return new RespException(resp(code, msg, ""));
    }

    /**
     * 必填参数校验：
     * 任一参数缺失（JSON 未携带或值为 null）即 1「缺少参数：xxx」。
     */
    public static void requiredParams(Map<String, Object> obj, String... params) {
        for (String p : params) {
            if (obj == null || obj.get(p) == null) {
                throw fail(1, "缺少参数：" + p);
            }
        }
    }

    /**
     * 登录角色校验：session 的 userType 与给定角色比对。
     * 角色取值：teacher / TA / student。
     */
    public static boolean hasLogin(HttpSession session, String type) {
        return type.equals(session.getAttribute("userType"));
    }

    /** 取当前登录用户 id（教师 tid / 助教 taid / 学生 sid） */
    public static int uid(HttpSession session) {
        return com.seta.util.SetaUtil.sessionInt(session.getAttribute("userID"));
    }

    /**
     * 取 JSON 请求体：为空即 411「需要JSON数据」，否则解析为 Map
     * （前端以 contentType "application/text" POST JSON 串）。
     */
    public static Map<String, Object> jsonBody(String raw) {
        if (raw == null || raw.isBlank()) {
            throw fail(411, "需要JSON数据");
        }
        return SetaUtil.parseJson(raw);
    }

    // ==================== SQL 包装：查询/更新错误码按既有约定 ====================

    /** 查询包装：出错时按给定错误码抛出（msg 恒为 "数据库查询错误"） */
    public List<Map<String, Object>> q(String sql, int errCode, Object... args) {
        try {
            return jdbc.queryForList(sql, args);
        } catch (Exception e) {
            throw fail(errCode, "数据库查询错误");
        }
    }

    /** 更新包装：出错时按给定错误码抛出（msg 恒为 "数据库操作错误"） */
    public int u(String sql, int errCode, Object... args) {
        try {
            return jdbc.update(sql, args);
        } catch (Exception e) {
            throw fail(errCode, "数据库操作错误");
        }
    }

    // ==================== 归属/权限校验 ====================

    /**
     * 查询助教所在班级的任课教师 tid。
     * SQL："SELECT tid FROM class JOIN ta_assist WHERE taid = ?"（取第一行）。
     * 查不到 → 3「没有绑定教师的野生助教」；出错 → 503「数据库查询错误」。
     */
    public int getTidFromTA(int taid) {
        List<Map<String, Object>> rows =
                q("SELECT c.tid FROM class c JOIN ta_assist t ON c.clid=t.clid WHERE t.taid = ?", 503, taid);
        if (rows.isEmpty()) {
            throw fail(3, "没有绑定教师的野生助教");
        }
        return ((Number) rows.get(0).get("tid")).intValue();
    }

    /**
     * 教师是否任教该班级。
     * SQL："SELECT clid FROM class WHERE tid = ? AND clid = ?"。
     * 不属于 → 4「教师不属于此班级」；出错 → 504（数据库查询错误）。
     */
    public void teacherInClass(int tid, int clid) {
        List<Map<String, Object>> rows =
                q("SELECT clid FROM class WHERE tid = ? AND clid = ?", 504, tid, clid);
        if (rows.isEmpty()) {
            throw fail(4, "教师不属于此班级");
        }
    }

    /**
     * 教师是否任课该课程。
     * SQL："SELECT coid FROM class WHERE tid = ? AND coid = ?"。
     * 不属于 → 5「教师不属于此课程」；出错 → 505（数据库查询错误）。
     */
    public void teacherInCourse(int tid, int coid) {
        List<Map<String, Object>> rows =
                q("SELECT coid FROM class WHERE tid = ? AND coid = ?", 505, tid, coid);
        if (rows.isEmpty()) {
            throw fail(5, "教师不属于此课程");
        }
    }

    /**
     * 该助教是否为该教师的助教。
     * SQL："SELECT tid FROM ta_assist NATURAL JOIN class WHERE tid = ? AND taid = ?"。
     * 不是 → 6「教师没有这个助教」；出错 → 506（数据库查询错误）。
     */
    public void teacherHasTA(int tid, int taid) {
        List<Map<String, Object>> rows =
                q("SELECT tid FROM ta_assist NATURAL JOIN class WHERE tid = ? AND taid = ?", 506, tid, taid);
        if (rows.isEmpty()) {
            throw fail(6, "教师没有这个助教");
        }
    }

    /**
     * 助教是否属于该班级。
     * SQL："SELECT taid FROM ta_assist WHERE taid = ? AND clid = ?"。
     * 不属于 → 7「助教不属于此班级」；出错 → 507（数据库查询错误）。
     */
    public void TAInClass(int taid, int clid) {
        List<Map<String, Object>> rows =
                q("SELECT taid FROM ta_assist WHERE taid = ? AND clid = ?", 507, taid, clid);
        if (rows.isEmpty()) {
            throw fail(7, "助教不属于此班级");
        }
    }

    /**
     * 助教是否属于该课程。
     * SQL："SELECT taid FROM ta_assist NATURAL JOIN class WHERE taid = ? AND coid = ?"。
     * 不属于 → 8「助教不属于此课程」；出错 → 508（数据库查询错误）。
     */
    public void TAInCourse(int taid, int coid) {
        List<Map<String, Object>> rows =
                q("SELECT taid FROM ta_assist NATURAL JOIN class WHERE taid = ? AND coid = ?", 508, taid, coid);
        if (rows.isEmpty()) {
            throw fail(8, "助教不属于此课程");
        }
    }

    /**
     * 该课程资料是否属于该教师。
     * SQL："SELECT mid FROM material NATURAL JOIN course NATURAL JOIN class WHERE tid = ? AND mid = ?"。
     * 不属于 → 9「课程资料不属于此教师」；出错 → 509（数据库查询错误）。
     */
    public void teacherHasMaterial(int tid, int mid) {
        List<Map<String, Object>> rows =
                q("SELECT mid FROM material NATURAL JOIN course NATURAL JOIN class WHERE tid = ? AND mid = ?", 509, tid, mid);
        if (rows.isEmpty()) {
            throw fail(9, "课程资料不属于此教师");
        }
    }

    /**
     * 该课程资料是否属于该助教所在的课程。
     * SQL："SELECT mid FROM ta_assist NATURAL JOIN class NATURAL JOIN course NATURAL JOIN material WHERE taid = ? AND mid = ?"。
     * 不属于 → 10「课程资料不属于此助教」；出错 → 510（数据库查询错误）。
     */
    public void TAHasMaterial(int taid, int mid) {
        List<Map<String, Object>> rows =
                q("SELECT mid FROM ta_assist NATURAL JOIN class NATURAL JOIN course NATURAL JOIN material WHERE taid = ? AND mid = ?", 510, taid, mid);
        if (rows.isEmpty()) {
            throw fail(10, "课程资料不属于此助教");
        }
    }

    /**
     * 该通知是否为该教师所发。
     * SQL："SELECT anid FROM anouncement WHERE tid = ? AND anid = ?"。
     * 不属于 → 11「课程通知不属于此教师」；出错 → 511（数据库查询错误）。
     */
    public void teacherHasAnnouncement(int tid, int anid) {
        List<Map<String, Object>> rows =
                q("SELECT anid FROM anouncement WHERE tid = ? AND anid = ?", 511, tid, anid);
        if (rows.isEmpty()) {
            throw fail(11, "课程通知不属于此教师");
        }
    }

    /**
     * 该通知是否属于该助教所在课程。
     * SQL："SELECT anid FROM anouncement NATURAL JOIN course NATURAL JOIN class NATURAL JOIN ta_assist WHERE tid = ? AND anid = ?"
     * （注意该函数形参名即 tid，第一个实参应传任课教师 tid）。
     * 不属于 → 12「课程通知不属于此助教」；出错 → 512（数据库查询错误）。
     */
    public void TAHasAnnouncement(int tid, int anid) {
        List<Map<String, Object>> rows =
                q("SELECT anid FROM anouncement NATURAL JOIN course NATURAL JOIN class NATURAL JOIN ta_assist WHERE tid = ? AND anid = ?", 512, tid, anid);
        if (rows.isEmpty()) {
            throw fail(12, "课程通知不属于此助教");
        }
    }

    /**
     * 助教权限位校验。
     * SQL："SELECT &lt;权限列&gt; FROM ta_assist NATURAL JOIN ta_permission WHERE taid = ?"。
     * 权限位为 0 或无记录（无记录按 0 处理）→ 2「助教没有此操作的权限」；
     * 出错 → 501「数据库查询错误」。
     *
     * @param perm 权限位列名，仅允许本模块传入的 11 个固定常量之一（无注入风险）
     */
    public void needPermission(int taid, String perm) {
        List<Map<String, Object>> rows =
                q("SELECT " + perm + " FROM ta_assist NATURAL JOIN ta_permission WHERE taid = ?", 501, taid);
        if (rows.isEmpty()) {
            throw fail(2, "助教没有此操作的权限");
        }
        if (bitToInt(rows.get(0).get(perm)) == 0) {
            throw fail(2, "助教没有此操作的权限");
        }
    }

    /** bit(1) 列值转 0/1（兼容 JDBC 返回 Boolean / Number / byte[] / 字符串 "\0""\1" 等形态） */
    public static int bitToInt(Object v) {
        if (v instanceof Boolean b) {
            return b ? 1 : 0;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v instanceof byte[] bytes) {
            return (bytes.length > 0 && bytes[0] != 0) ? 1 : 0;
        }
        if (v instanceof String s) {
            return (!s.isEmpty() && s.charAt(0) != 0) ? 1 : 0;
        }
        return v == null ? 0 : 1;
    }
}
