package com.seta.course;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 课程通知接口 —— 包含以下 5 个端点：
 * <ul>
 *   <li>list   → {@link #list(String, HttpSession)}</li>
 *   <li>detail → {@link #detail(String, HttpSession)}</li>
 *   <li>delete → {@link #delete(String, HttpSession)}</li>
 *   <li>modify → {@link #modify(String, HttpSession)}</li>
 *   <li>publish→ {@link #publish(String, HttpSession)}</li>
 * </ul>
 *
 * <p>对应 anouncement 表（anid, tid, coid, adate, title, content, type, read_count）。
 * adate 规则：publish 与 modify 时均写为当前时间（Y-m-d H:i:s）；
 * read_count 的自增不在本模块（本模块无任何对 read_count 的写操作），保持只写 0。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>教师课程页 static/teacher/course.html#get_show_notice()（通知面板初始化）
 *       → POST /course/notice/list → {@link #list(String, HttpSession)}
 *       → 查 anouncement（重要 type='e' 置顶 + adate DESC）→ JSON body.info → addAnnouncement() 渲染</li>
 *   <li>同页 #delete_notice_btn()（通知弹窗 #delete_btn）
 *       → POST /course/notice/delete → {@link #delete(String, HttpSession)}
 *       → DELETE anouncement → JSON</li>
 *   <li>同页 #publish_notice()（“发布通知”按钮 #publish_notice_btn 打开 #modal-container-modify-notice）
 *       → POST /course/notice/publish → {@link #publish(String, HttpSession)}
 *       → INSERT anouncement → JSON</li>
 *   <li>同页 #modify_notice_btn()（#modify_btn，弹窗先由 modify_notice(anid) 填入标题/内容/重要标记）
 *       → POST /course/notice/modify → {@link #modify(String, HttpSession)}
 *       → UPDATE anouncement（adate 刷新为当前时间）→ JSON</li>
 *   <li>POST /course/notice/detail → {@link #detail(String, HttpSession)}
 *       → 查 anouncement 单条；无页面调用（course.html 直接用 list 返回的 content），保留备用</li>
 * </ul>
 * <p>权限：教师按 teacherHasAnnouncement/teacherInCourse 校验（错误码 11/5），
 * 助教额外需要 p_nt_deliver / p_nt_modify / p_nt_delete 权限位；list 不检查权限位。</p>
 */
@RestController
public class NoticeController {

    private final CourseSupport support;

    public NoticeController(CourseSupport support) {
        this.support = support;
    }

    // ==================== course/notice/list ====================

    /**
     * 课程通知列表（POST JSON {coid}）。教师/助教均可（助教无权限位要求）。
     * SQL："SELECT anid, adate, title, content, type FROM anouncement WHERE tid = ? AND coid = ?"
     * （助教场景 tid 取自 getTidFromTA）。返回 {"code":0,"msg":"ok","body":{"info":[...]}}；出错码 538。
     */
    // 链路：teacher/course.html 的 get_show_notice()（课程通知面板加载）
    //       → POST /course/notice/list（JSON {coid}）
    //       → 本方法查 anouncement WHERE tid/coid，只取 anid/adate/title/content/type
    //       → {"code":0,"msg":"ok","body":{"info":[...]}} → 通知列表；教师/助教均可，无权限位要求
    @PostMapping(value = "/course/notice/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> list(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "coid");
        int coid = SetaUtil.getInt(obj, "coid");

        int tid;
        if (CourseSupport.hasLogin(session, "teacher")) {
            tid = uid;
            support.teacherInCourse(tid, coid);
        } else {
            int taid = uid;
            tid = support.getTidFromTA(taid);
            support.TAInCourse(taid, coid);
        }

        // 重要通知（type='e'）排前面，其次按时间倒序 —— 对应问卷第 38 题「公告置顶带提醒」
        List<Map<String, Object>> info = support.q(
                "SELECT anid, adate, title, content, type FROM anouncement "
                        + "WHERE tid = ? AND coid = ? "
                        + "ORDER BY CASE WHEN type = 'e' THEN 0 ELSE 1 END, adate DESC, anid DESC",
                538, tid, coid);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("info", info);
        return CourseSupport.ok(body);
    }

    // ==================== course/notice/detail ====================

    /**
     * 通知详情（POST JSON {anid}）。返回 {"code":0,"msg":"ok","body":{anid,adate,title,content}}。
     * 权限分支：教师查本人通知；助教走 TAHasAnnouncement——
     * 注意此处传入的第一个实参是 taid（而该函数 SQL 匹配的是 tid 列）。
     */
    // 链路：无直接前端入口（teacher/course.html 只用 list 返回的 content，未调用 detail），
    //       可供外部/调试按 anid 单条读取 → POST /course/notice/detail（JSON {anid}）
    //       → 本方法查 anouncement 的 anid/adate/title/content，查不到时四个键均为 null
    //       → {"code":0,"msg":"ok","body":{...}}；教师 teacherHasAnnouncement，助教走 TAHasAnnouncement
    @PostMapping(value = "/course/notice/detail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> detail(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "anid");
        int anid = SetaUtil.getInt(obj, "anid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherHasAnnouncement(uid, anid);
        } else {
            int taid = uid;
            support.getTidFromTA(taid);
            // 助教场景传 taid 给 TAHasAnnouncement
            support.TAHasAnnouncement(taid, anid);
        }

        List<Map<String, Object>> rows = support.q(
                "SELECT anid, adate, title, content FROM anouncement WHERE anid = ?", 539, anid);
        Map<String, Object> detail = new LinkedHashMap<>();
        if (rows.isEmpty()) {
            // 未命中行时各键保持 null
            detail.put("anid", null);
            detail.put("adate", null);
            detail.put("title", null);
            detail.put("content", null);
        } else {
            Map<String, Object> row = rows.get(0);
            detail.put("anid", row.get("anid"));
            detail.put("adate", row.get("adate"));
            detail.put("title", row.get("title"));
            detail.put("content", row.get("content"));
        }
        return CourseSupport.ok(detail);
    }

    // ==================== course/notice/delete ====================

    /**
     * 删除通知（POST JSON {anid}）。
     * 权限：教师删本人通知；助教需 p_nt_delete 权限位且通知属于其所在课程。
     * SQL："DELETE FROM anouncement WHERE anid = ?"；出错码 540。
     */
    // 链路：teacher/course.html 的 delete_notice_btn()（通知弹窗 #modal-container-modify-notice 的 #delete_btn）
    //       → POST /course/notice/delete（JSON {anid}）
    //       → 本方法 DELETE FROM anouncement WHERE anid=?
    //       → {"code":0,"msg":"ok"}；教师 teacherHasAnnouncement，助教需 p_nt_delete
    @PostMapping(value = "/course/notice/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "anid");
        int anid = SetaUtil.getInt(obj, "anid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherHasAnnouncement(uid, anid);
        } else {
            int taid = uid;
            int tid = support.getTidFromTA(taid);
            support.needPermission(taid, "p_nt_delete");
            support.TAHasAnnouncement(tid, anid);   // 传 tid，与 SQL 的 tid 匹配
        }
        support.u("DELETE FROM anouncement WHERE anid = ?", 540, anid);
        return CourseSupport.ok();
    }

    // ==================== course/notice/modify ====================

    /**
     * 修改通知（POST JSON {title, content, anid, type}）。
     * 权限：教师改本人通知；助教需 p_nt_modify 权限位。
     * SQL："UPDATE anouncement SET adate = ?, title = ?, content = ?, type = ? WHERE anid = ?"
     * （adate 每次修改都会刷新为当前时间）；出错码 537。
     */
    // 链路：teacher/course.html 的 modify_notice_btn()（#modify_btn；弹窗由 modify_notice(anid) 预填标题/内容/重要勾选）
    //       → POST /course/notice/modify（JSON {title,content,anid,type}）
    //       → 本方法 UPDATE anouncement 的 adate(当前时间)/title/content/type
    //       → {"code":0,"msg":"ok"}；教师 teacherHasAnnouncement，助教需 p_nt_modify
    @PostMapping(value = "/course/notice/modify", produces = "application/json;charset=UTF-8")
    public Map<String, Object> modify(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "title", "content", "anid", "type");
        int anid = SetaUtil.getInt(obj, "anid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherHasAnnouncement(uid, anid);
        } else {
            int taid = uid;
            int tid = support.getTidFromTA(taid);
            support.needPermission(taid, "p_nt_modify");
            support.TAHasAnnouncement(tid, anid);
        }
        support.u("UPDATE anouncement SET adate = ?, title = ?, content = ?, type = ? WHERE anid = ?", 537,
                SetaUtil.now(), SetaUtil.getStr(obj, "title"), SetaUtil.getStr(obj, "content"),
                SetaUtil.getStr(obj, "type"), anid);
        return CourseSupport.ok();
    }

    // ==================== course/notice/publish ====================

    /**
     * 发布通知（POST JSON {title, content, type, coid}）。type 取值 e（重要）/ n（普通），取自前端原值。
     * 权限：教师需任课该课程；助教需 p_nt_delete 权限位——注意前端按钮显示依据的是
     * p_nt_deliver，两处不一致；此外助教还需属于该课程。
     * SQL："INSERT INTO anouncement(anid, tid, coid, adate, title, content, type, read_count)
     * VALUES(NULL, ?, ?, ?, ?, ?, ?, 0)"；出错码 541。
     */
    // 链路：teacher/course.html 的 publish_notice()（“发布通知”按钮 #publish_notice_btn 打开同一弹窗）
    //       → POST /course/notice/publish（JSON {title,content,type,coid}，type=e 重要 / n 普通）
    //       → 本方法 INSERT anouncement（read_count 固定写 0）
    //       → {"code":0,"msg":"ok"}；教师 teacherInCourse，助教需 p_nt_deliver 且 TAInCourse
    @PostMapping(value = "/course/notice/publish", produces = "application/json;charset=UTF-8")
    public Map<String, Object> publish(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "title", "content", "type", "coid");
        int coid = SetaUtil.getInt(obj, "coid");

        int tid;
        if (CourseSupport.hasLogin(session, "teacher")) {
            tid = uid;
            support.teacherInCourse(tid, coid);
        } else {
            int taid = uid;
            tid = support.getTidFromTA(taid);
            support.needPermission(taid, "p_nt_deliver");
            support.TAInCourse(taid, coid);
        }
        support.u("INSERT INTO anouncement(anid, tid, coid, adate, title, content, type, read_count) "
                + "VALUES(NULL, ?, ?, ?, ?, ?, ?, 0)", 541,
                tid, coid, SetaUtil.now(), SetaUtil.getStr(obj, "title"),
                SetaUtil.getStr(obj, "content"), SetaUtil.getStr(obj, "type"));
        return CourseSupport.ok();
    }
}
