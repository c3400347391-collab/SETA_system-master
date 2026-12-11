package com.seta.teacher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.seta.util.SetaUtil;

import jakarta.servlet.http.HttpSession;

/**
 * 作业催交与截止提醒（增量功能，对应调研问卷第 49、66 题）。
 *
 * <p>问卷依据：</p>
 * <ul>
 *   <li>第 49 题「是否需要作业截止前消息提醒学生」— 100% 需要；</li>
 *   <li>第 66 题「是否自动生成未提交名单并支持一键催交」— 83% 要自动生成并批量发送；</li>
 *   <li>第 64 题提醒方式：站内信 33%、邮件 50%、登录弹窗 33%（这里实现站内信 + 登录弹窗）。</li>
 * </ul>
 *
 * <p>端点：</p>
 * <ul>
 *   <li>GET  /teacher/homework/result/unsubmitted?hid=  → 未交名单（应交 vs 已交的差集）</li>
 *   <li>POST /teacher/homework/result/remind           → 一键催交（批量发站内信）</li>
 *   <li>GET  /student/reminder/list                     → 学生端：待办提醒（登录弹窗用）</li>
 * </ul>
 *
 * <p>权限：教师按作业归属校验；助教需 p_hw_review 权限位。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>{@link #unsubmitted(Integer, HttpSession)} ← GET /teacher/homework/result/unsubmitted?hid=
 *       ← 前端入口：无直接前端入口（static/ 下没有页面或 JS 调用，仅 docs/qa/student-teacher-flow.test.js 验收脚本调用）
 *       → homework + attend（应交）+ hw_result（已交）+ study_group → JSON {homework,total,submitted,unsubmitted_count,unsubmitted}</li>
 *   <li>{@link #remind(String, HttpSession)} ← POST /teacher/homework/result/remind（JSON {hid,sids,content}）
 *       ← 前端入口：无直接前端入口（同上，仅 QA 脚本/手工调用）
 *       → 读 homework/attend/hw_result 定位未交学生 → INSERT message 站内信 → JSON {sent,msg}</li>
 *   <li>{@link #studentReminders(HttpSession)} ← GET /student/reminder/list
 *       ← 前端入口：static/js/seta-ui.js 的 initDeadlineReminder()（学生端每个页面都引 seta-ui.js，
 *         页头 24 小时截止提醒条据此渲染）
 *       → message（未读数）+ homework/attend/hw_result/course/class（3 天内未交、其中 24h 内单列）
 *       → JSON {unread,due_24h,due_soon}</li>
 * </ul>
 * <p>注意：本类位于 com.seta.teacher 包，但 /student/reminder/list 是学生端端点，
 * 其鉴权按 session.userType == "student" 单独判断，与教师端 requireAccess 无关。</p>
 */
@RestController
public class HomeworkRemindController {

    /** message.fromtype / totype：0=学生 1=教师 2=助教 */
    private static final int TYPE_STUDENT = 0;
    private static final int TYPE_TEACHER = 1;
    private static final int TYPE_TA = 2;

    private final JdbcTemplate jdbc;

    public HomeworkRemindController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================================================================
    // 未交名单
    // ==================================================================

    /**
     * 列出未提交某次作业的学生。
     *
     * <p>应交 = attend 表里该教学班的学生；已交 = hw_result 里有记录的；
     * 差集即未交。小组作业（type=G）按「组长提交视为全组已交」处理，
     * 组员不重复计入未交名单。</p>
     */
    // 链路：无直接前端入口（static/ 下无页面调用，仅 QA 脚本 GET ?hid=）；教师端未交名单接口
    //       功能：算「应交 attend - 已交 hw_result」差集，附小组归属与是否组长（G 类按组长提交视为全组已交）
    //       去向：homework、attend、hw_result、student_info、study_group → JSON body{homework,total,submitted,...}
    //       权限：requireAccess() → 任课教师；助教须 p_hw_review 权限位 + 作业归属校验
    @GetMapping(value = "/teacher/homework/result/unsubmitted", produces = "application/json;charset=UTF-8")
    public Map<String, Object> unsubmitted(@RequestParam(value = "hid", required = false) Integer hid,
                                           HttpSession session) {
        if (hid == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        requireAccess(session, hid);

        List<Map<String, Object>> hwRows = jdbc.queryForList(
                "SELECT hid, clid, type, name, "
                        + "DATE_FORMAT(end_t,'%Y-%m-%d %H:%i:%s') AS end_t, "
                        + "DATE_FORMAT(hard_ddl,'%Y-%m-%d %H:%i:%s') AS hard_ddl, "
                        + "DATE_FORMAT(begin_t,'%Y-%m-%d %H:%i:%s') AS begin_t "
                        + "FROM homework WHERE hid = ?", hid);
        if (hwRows.isEmpty()) {
            TeacherAuth.response(600, "作业不存在");
        }
        Map<String, Object> homework = hwRows.get(0);
        int clid = ((Number) homework.get("clid")).intValue();
        String hwType = String.valueOf(homework.get("type"));

        // 应交学生（教学班全体）
        List<Map<String, Object>> all = jdbc.queryForList(
                "SELECT a.sid, si.name, a.gid, sg.gname, sg.teamleader_id "
                        + "FROM attend a "
                        + "LEFT JOIN student_info si ON si.sid = a.sid "
                        + "LEFT JOIN study_group sg ON sg.gid = a.gid AND sg.clid = a.clid "
                        + "WHERE a.clid = ? ORDER BY a.sid", clid);
        // 已交
        List<Integer> submitted = jdbc.queryForList(
                "SELECT DISTINCT sid FROM hw_result WHERE hid = ?", Integer.class, hid);

        List<Map<String, Object>> unsubmitted = new ArrayList<>();
        int submittedCount = 0;
        for (Map<String, Object> row : all) {
            int sid = ((Number) row.get("sid")).intValue();
            boolean isSubmitted = submitted.contains(sid);
            if (isSubmitted) {
                submittedCount++;
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sid", sid);
            item.put("name", row.get("name") == null ? "" : row.get("name"));
            item.put("gid", row.get("gid"));
            item.put("gname", row.get("gname") == null ? "" : row.get("gname"));
            item.put("is_leader", row.get("teamleader_id") != null
                    && ((Number) row.get("teamleader_id")).intValue() == sid);
            unsubmitted.add(item);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("homework", homework);
        body.put("total", all.size());
        body.put("submitted", submittedCount);
        body.put("unsubmitted_count", unsubmitted.size());
        body.put("unsubmitted", unsubmitted);
        return ok(body);
    }

    // ==================================================================
    // 一键催交
    // ==================================================================

    /**
     * 给未交学生批量发站内信。
     *
     * <p>入参 {@code {"hid":15,"sids":[10001,10002],"content":"可选自定义内容"}}；
     * 不传 sids 时自动对该作业全部未交学生发送。</p>
     */
    // 链路：教师端「一键催交」（static/ 下暂无页面调用，仅 QA 脚本/手工 POST JSON {hid,sids,content}）
    //       功能：给未交学生批量发站内信；不传 sids 时自动覆盖该班全部未交学生
    //       去向：homework（作业名/截止时间）+ attend/hw_result（算默认目标）→ INSERT message（fromtype 教师/助教，totype 学生）
    //       权限：TeacherAuth.requireTeacherOrTA + requireAccess(作业归属/助教 p_hw_review)；返回 {sent,msg}
    @PostMapping(value = "/teacher/homework/result/remind", produces = "application/json;charset=UTF-8")
    public Map<String, Object> remind(@RequestBody(required = false) String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        int hid = TeacherAuth.toInt(obj.get("hid"));
        requireAccess(session, hid);

        List<Map<String, Object>> hwRows = jdbc.queryForList(
                "SELECT clid, type, name, DATE_FORMAT(end_t,'%Y-%m-%d %H:%i') AS end_t "
                        + "FROM homework WHERE hid = ?", hid);
        if (hwRows.isEmpty()) {
            TeacherAuth.response(600, "作业不存在");
        }
        Map<String, Object> homework = hwRows.get(0);
        int clid = ((Number) homework.get("clid")).intValue();
        String hwName = String.valueOf(homework.get("name"));
        String endT = String.valueOf(homework.get("end_t"));

        // 目标学生：请求指定 > 全部未交
        List<Integer> targets = new ArrayList<>();
        Object sids = obj.get("sids");
        if (sids instanceof List<?> list && !list.isEmpty()) {
            for (Object o : list) {
                targets.add(TeacherAuth.toInt(o));
            }
        } else {
            List<Integer> submitted = jdbc.queryForList(
                    "SELECT DISTINCT sid FROM hw_result WHERE hid = ?", Integer.class, hid);
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT sid FROM attend WHERE clid = ?", clid)) {
                int sid = ((Number) row.get("sid")).intValue();
                if (!submitted.contains(sid)) {
                    targets.add(sid);
                }
            }
        }
        if (targets.isEmpty()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sent", 0);
            body.put("msg", "没有需要催交的学生（可能都已提交）");
            return ok(body);
        }

        String custom = obj.get("content") == null ? "" : String.valueOf(obj.get("content")).trim();
        String content = custom.isEmpty()
                ? ("作业「" + hwName + "」截止时间为 " + endT + "，你还没有提交，请尽快完成。")
                : custom;
        if (content.length() > 200) {
            content = content.substring(0, 200);
        }
        String title = ("作业催交：" + hwName);
        if (title.length() > 40) {
            title = title.substring(0, 40);
        }
        int fromType = TeacherAuth.hasLogin(session, "teacher") ? TYPE_TEACHER : TYPE_TA;

        int sent = 0;
        for (Integer sid : targets) {
            if (sid == null || sid <= 0) {
                continue;
            }
            jdbc.update("INSERT INTO message(refer_mid, fromid, toid, fromtype, totype, mdate, content, title, ifread) "
                            + "VALUES(NULL, ?, ?, ?, ?, ?, ?, ?, 0)",
                    uid, sid, fromType, TYPE_STUDENT, SetaUtil.now(), content, title);
            sent++;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sent", sent);
        body.put("msg", "已向 " + sent + " 名学生发送催交通知");
        return ok(body);
    }

    // ==================================================================
    // 学生端：待办提醒（登录弹窗）
    // ==================================================================

    /**
     * 学生登录后拉取「即将截止」和「未读站内信」数量，用于首页弹窗提醒。
     */
    // 链路：static/js/seta-ui.js 的 initDeadlineReminder() 在学生端各页面自动 fetch('/student/reminder/list')
    //       功能：登录提醒——未读站内信数 + 3 天内截止的未交作业（其中 24h 内单列为 due_24h 供页头提醒条）
    //       去向：message（未读数）、homework+attend+hw_result+course/class（待截止作业，小组作业按组判已交）
    //       权限：session.userType 必须为 "student"；否则 code=410「没有登录的学生」，前端不显示提醒条
    @GetMapping(value = "/student/reminder/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> studentReminders(HttpSession session) {
        if (session.getAttribute("userID") == null
                || !"student".equals(String.valueOf(session.getAttribute("userType")))) {
            return fail(410, "没有登录的学生");
        }
        int sid = com.seta.util.SetaUtil.sessionInt(session.getAttribute("userID"));
        if (sid <= 0) {
            return fail(410, "没有登录的学生");
        };

        // 未读站内信
        Integer unread = jdbc.queryForObject(
                "SELECT COUNT(*) FROM message WHERE totype = ? AND toid = ? AND ifread = 0",
                Integer.class, TYPE_STUDENT, sid);

        // 即将截止（3 天内）且本人未交的作业
        List<Map<String, Object>> dueRows = jdbc.queryForList(
                "SELECT h.hid, h.clid, h.type, h.name, "
                        + "DATE_FORMAT(h.end_t,'%Y-%m-%d %H:%i') AS end_t, "
                        + "TIMESTAMPDIFF(MINUTE, NOW(), h.end_t) AS minutes_left, c.coname "
                        + "FROM homework h "
                        + "JOIN attend a ON a.clid = h.clid AND a.sid = ? "
                        + "LEFT JOIN course c ON c.coid = (SELECT coid FROM class WHERE clid = h.clid) "
                        + "WHERE h.end_t > NOW() AND h.end_t <= DATE_ADD(NOW(), INTERVAL 3 DAY) "
                        + "AND NOT EXISTS (SELECT 1 FROM hw_result r WHERE r.hid = h.hid AND r.sid = ?) "
                        + "ORDER BY h.end_t", sid, sid);

        // 小组作业：组内任意一人提交即视为全组已交，不再提醒组员
        List<Map<String, Object>> due = new ArrayList<>();
        for (Map<String, Object> row : dueRows) {
            if ("G".equalsIgnoreCase(String.valueOf(row.get("type")))) {
                int hid = ((Number) row.get("hid")).intValue();
                int clid = ((Number) row.get("clid")).intValue();
                List<Integer> gids = jdbc.queryForList(
                        "SELECT gid FROM attend WHERE clid = ? AND sid = ? AND gid IS NOT NULL",
                        Integer.class, clid, sid);
                if (!gids.isEmpty()) {
                    Integer groupDone = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM hw_result r "
                                    + "JOIN attend a ON a.sid = r.sid AND a.clid = ? "
                                    + "WHERE r.hid = ? AND a.gid = ?",
                            Integer.class, clid, hid, gids.get(0));
                    if (groupDone != null && groupDone > 0) {
                        continue;
                    }
                }
            }
            due.add(row);
        }

        // 其中 24 小时内截止的单独分组：页头提醒条只展示这一组，
        // 真正做到“截止日期一天前”提醒，而不是笼统的 3 天内。
        List<Map<String, Object>> due24 = new ArrayList<>();
        for (Map<String, Object> row : due) {
            Object minutes = row.get("minutes_left");
            if (minutes instanceof Number n && n.longValue() <= 24 * 60) {
                due24.add(row);
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("unread", unread == null ? 0 : unread);
        body.put("due_24h", due24);
        body.put("due_soon", due);
        return ok(body);
    }

    // ==================================================================
    // 内部
    // ==================================================================

    /** 登录 → 作业归属 → 助教权限位 */
    private void requireAccess(HttpSession session, int hid) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }
    }

    private static Map<String, Object> ok(Object body) {
        return SetaUtil.json("code", 0, "msg", "ok", "body", body);
    }

    private static Map<String, Object> fail(int code, String msg) {
        return SetaUtil.json("code", code, "msg", msg, "body", "");
    }
}