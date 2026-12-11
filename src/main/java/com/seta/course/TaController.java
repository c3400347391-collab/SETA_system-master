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
 * 助教管理接口 —— 包含以下 7 个端点：
 * <ul>
 *   <li>list             → {@link #list(String, HttpSession)}</li>
 *   <li>addTA            → {@link #addTA(String, HttpSession)}</li>
 *   <li>delete           → {@link #delete(String, HttpSession)}</li>
 *   <li>modify           → {@link #modify(String, HttpSession)}</li>
 *   <li>getPermission    → {@link #getPermission(String, HttpSession)}</li>
 *   <li>getPermissionByTA→ {@link #getPermissionByTA(HttpSession)}</li>
 *   <li>modifyPermission → {@link #modifyPermission(String, HttpSession)}</li>
 * </ul>
 *
 * <p>涉及 ta_assist（助教账号，按 clid 挂在班级下）与 ta_permission（每个 clid 一行的
 * 11 个权限位：p_ma_upload/p_ma_modify/p_ma_delete/p_hw_deliver/p_hw_modify/p_hw_review/
 * p_BBS_reply/p_nt_deliver/p_nt_modify/p_nt_delete/p_ta_info）。密码为明文存储
 * （未做 md5）。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>教师班级页 static/teacher/class.html#get_show_TAs()（助教表格刷新）
 *       → POST /course/ta/list → {@link #list(String, HttpSession)}
 *       → 查 ta_assist（clid）→ JSON body.info → #ta-table-body 渲染</li>
 *   <li>同页 #add_ta_ok_btn()（“添加助教”按钮 → #modal-container-add-ta 弹窗确定）
 *       → POST /course/ta/addTA → {@link #addTA(String, HttpSession)}
 *       → INSERT ta_assist（用户名查重）→ JSON</li>
 *   <li>同页 #delete_TA_btn(taid)（助教行“删除”）
 *       → POST /course/ta/delete → {@link #delete(String, HttpSession)}
 *       → DELETE ta_assist → JSON</li>
 *   <li>同页 #modify_ta_ok_btn()（助教行“编辑” → #modal-container-modify-ta 改密码）
 *       → POST /course/ta/modify → {@link #modify(String, HttpSession)}
 *       → UPDATE ta_assist.password → JSON</li>
 *   <li>同页 #get_show_TAPmts()（助教权限卡片）
 *       → POST /course/ta/getPermission → {@link #getPermission(String, HttpSession)}
 *       → 查 ta_permission（无记录先插默认行）→ JSON body 为 11 个权限位</li>
 *   <li>同页 #edit_ta_pmt_ok_btn()（“编辑权限”弹窗 → #modal-container-edit-ta-pmt 确定）
 *       → POST /course/ta/modifyPermission → {@link #modifyPermission(String, HttpSession)}
 *       → UPDATE ta_permission 11 列 → JSON</li>
 *   <li>class.html#get_show_tapmt() 与 teacher/course.html#get_show_tapmt()（助教登录后自查）
 *       → POST /course/ta/getPermissionByTA → {@link #getPermissionByTA(String, HttpSession)}
 *       → ta_permission NATURAL JOIN ta_assist → JSON（用于隐藏无权按钮、显示 #ta_banner）</li>
 * </ul>
 * <p>权限：除 getPermission/getPermissionByTA 外全部仅教师可用（错误码 412/413），
 * 教师侧统一走 teacherInClass/teacherHasTA 校验（错误码 4/6）。</p>
 */
@RestController
public class TaController {

    /** ta_permission 的 11 个权限位列名（SELECT/UPDATE 的列顺序与此一致） */
    private static final String[] PERM_COLS = {
            "p_ma_upload", "p_ma_modify", "p_ma_delete", "p_hw_deliver", "p_hw_modify",
            "p_hw_review", "p_BBS_reply", "p_nt_deliver", "p_nt_modify", "p_nt_delete", "p_ta_info"
    };

    private final CourseSupport support;

    public TaController(CourseSupport support) {
        this.support = support;
    }

    // ==================== course/ta/list ====================

    /**
     * 班级助教列表（POST JSON {clid}）。仅教师（否则 412「没有登录的教师」）。
     * SQL："SELECT taid, username FROM ta_assist WHERE clid = ?"；
     * 返回 {"code":0,"msg":"ok","body":{"info":[{taid,username},...]}}；出错码 547。
     */
    // 链路：teacher/class.html 的 get_show_TAs()（班级页助教列表加载）
    //       → POST /course/ta/list（JSON {clid}）
    //       → 本方法先 teacherInClass 校验，再查 ta_assist 的 taid/username
    //       → {"code":0,"msg":"ok","body":{"info":[...]}} → #ta-table-body；仅教师
    @PostMapping(value = "/course/ta/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> list(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher")) {
            throw CourseSupport.fail(412, "没有登录的教师");
        }
        int tid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "clid");
        int clid = SetaUtil.getInt(obj, "clid");
        support.teacherInClass(tid, clid);

        List<Map<String, Object>> info = support.q(
                "SELECT taid, username FROM ta_assist WHERE clid = ?", 547, clid);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("info", info);
        return CourseSupport.ok(body);
    }

    // ==================== course/ta/addTA ====================

    /**
     * 添加助教（POST JSON {username, password, clid}）。仅教师。
     * 处理流程：teacherInClass 校验 → 密码明文入库 → 用户名查重
     * （已存在 → 310「已有的助教用户名」）→ INSERT INTO ta_assist(taid, clid, username, password)。
     * 注意不会同步创建 ta_info/ta_permission 行（ta_permission 由 getPermission 懒创建）；出错码 544。
     */
    // 链路：teacher/class.html 的 add_ta_ok_btn()（“添加助教”按钮 → #modal-container-add-ta 弹窗“确定”）
    //       → POST /course/ta/addTA（JSON {username,password,clid}）
    //       → 本方法用户名查重后 INSERT ta_assist（密码明文）
    //       → {"code":0,"msg":"ok"} 或 310「已有的助教用户名」；仅教师，teacherInClass 校验
    @PostMapping(value = "/course/ta/addTA", produces = "application/json;charset=UTF-8")
    public Map<String, Object> addTA(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher")) {
            throw CourseSupport.fail(412, "没有登录的教师");
        }
        int tid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "username", "password", "clid");
        int clid = SetaUtil.getInt(obj, "clid");
        support.teacherInClass(tid, clid);

        // 密码明文入库（未做 md5）
        String password = SetaUtil.getStr(obj, "password");

        // 用户名查重：SELECT taid FROM ta_assist WHERE username = ?（非空行数 != 0 → 310）
        List<Map<String, Object>> rows = support.q(
                "SELECT taid FROM ta_assist WHERE username = ?", 544, SetaUtil.getStr(obj, "username"));
        if (!rows.isEmpty()) {
            throw CourseSupport.fail(310, "已有的助教用户名");
        }
        support.u("INSERT INTO ta_assist(taid, clid, username, password) VALUES(NULL, ?, ?, ?)", 544,
                clid, SetaUtil.getStr(obj, "username"), password);
        return CourseSupport.ok();
    }

    // ==================== course/ta/delete ====================

    /**
     * 删除助教（POST JSON {taid}）。仅教师。
     * 处理流程：teacherHasTA 校验 → DELETE FROM ta_assist WHERE taid = ?（其 ta_permission
     * 因按 clid 挂靠、ta_info 与本表无外键，不受影响）；出错码 543。
     */
    // 链路：teacher/class.html 的 delete_TA_btn(taid)（助教表格行内“删除”）
    //       → POST /course/ta/delete（JSON {taid}）
    //       → 本方法 teacherHasTA 校验后 DELETE FROM ta_assist WHERE taid=?
    //       → {"code":0,"msg":"ok"}；仅教师（412），ta_permission 按 clid 挂靠不受影响
    @PostMapping(value = "/course/ta/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher")) {
            throw CourseSupport.fail(412, "没有登录的教师");
        }
        int tid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "taid");
        int taid = SetaUtil.getInt(obj, "taid");
        support.teacherHasTA(tid, taid);

        support.u("DELETE FROM ta_assist WHERE taid = ?", 543, taid);
        return CourseSupport.ok();
    }

    // ==================== course/ta/modify ====================

    /**
     * 修改助教密码（POST JSON {taid, password}）。仅教师。
     * 处理流程：teacherHasTA 校验 → UPDATE ta_assist SET password = ? WHERE taid = ?（明文）；出错码 546。
     */
    // 链路：teacher/class.html 的 modify_ta_ok_btn()（助教行“编辑” → #modal-container-modify-ta 改密码）
    //       → POST /course/ta/modify（JSON {taid,password}）
    //       → 本方法 teacherHasTA 校验后 UPDATE ta_assist SET password=?（明文）
    //       → {"code":0,"msg":"ok"}；仅教师
    @PostMapping(value = "/course/ta/modify", produces = "application/json;charset=UTF-8")
    public Map<String, Object> modify(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher")) {
            throw CourseSupport.fail(412, "没有登录的教师");
        }
        int tid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "taid", "password");
        int taid = SetaUtil.getInt(obj, "taid");
        support.teacherHasTA(tid, taid);

        support.u("UPDATE ta_assist SET password = ? WHERE taid = ?", 546,
                SetaUtil.getStr(obj, "password"), taid);
        return CourseSupport.ok();
    }

    // ==================== course/ta/getPermission ====================

    /**
     * 查询某班级的助教权限（POST JSON {clid}）。教师或助教均可：
     * 教师走 teacherInClass（错误码 4），助教走 TAInClass（错误码 7）。
     * 查 ta_permission 无记录时先插入默认行
     * "INSERT INTO ta_permission VALUES(?, 0,0,0,0,0,0,1,1,0,0,0)"
     * （即默认仅 p_BBS_reply、p_nt_deliver 开启），再查一次；仍无 → 309「获取助教权限失败」。
     * 返回 {"code":0,"msg":"ok","body":{11 个权限位}}；查询出错码 542。
     */
    // 链路：teacher/class.html 的 get_show_TAPmts()（“课程资源/课程通知/作业/其他”权限卡片）
    //       → POST /course/ta/getPermission（JSON {clid}）
    //       → 本方法按 ta_permission 查 11 个权限位，无记录先插默认行（仅 p_BBS_reply、p_nt_deliver=1）
    //       → {"code":0,"msg":"ok","body":{11 个权限位}}；教师 teacherInClass / 助教 TAInClass
    @PostMapping(value = "/course/ta/getPermission", produces = "application/json;charset=UTF-8")
    public Map<String, Object> getPermission(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "clid");
        int clid = SetaUtil.getInt(obj, "clid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherInClass(uid, clid);
        } else {
            support.TAInClass(uid, clid);
        }

        String sql = "SELECT p_ma_upload, p_ma_modify, p_ma_delete, p_hw_deliver, p_hw_modify, "
                + "p_hw_review, p_BBS_reply, p_nt_deliver, p_nt_modify, p_nt_delete, p_ta_info "
                + "FROM ta_permission WHERE clid = ?";
        List<Map<String, Object>> rows = support.q(sql, 542, clid);
        if (rows.isEmpty()) {
            // 默认权限行：clid + 11 个权限位（0,0,0,0,0,0,1,1,0,0,0）
            support.u("INSERT INTO ta_permission VALUES(?, 0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0)", 542, clid);
            rows = support.q(sql, 542, clid);
            if (rows.isEmpty()) {
                throw CourseSupport.fail(309, "获取助教权限失败");
            }
        }
        return CourseSupport.ok(rows.get(0));
    }

    // ==================== course/ta/getPermissionByTA ====================

    /**
     * 助教自查权限（POST，前端传 "{}"）。仅助教（否则 413「没有登录的助教」）。
     * SQL："SELECT 11 个权限位 FROM ta_permission NATURAL JOIN ta_assist WHERE taid = ?"。
     * 无记录时 body 为空对象 {}（前端按未定义 == 0 处理）；出错码 548。
     */
    // 链路：teacher/class.html#get_show_tapmt() 与 teacher/course.html#get_show_tapmt()（助教登录后按钮显隐）
    //       → POST /course/ta/getPermissionByTA（前端固定传 "{}"）
    //       → 本方法按 taid 查 ta_permission NATURAL JOIN ta_assist 的 11 个权限位
    //       → {"code":0,"msg":"ok","body":{...}}（无记录 body 为 {}）；仅助教（413）
    @PostMapping(value = "/course/ta/getPermissionByTA", produces = "application/json;charset=UTF-8")
    public Map<String, Object> getPermissionByTA(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(413, "没有登录的助教");
        }
        int taid = CourseSupport.uid(session);

        List<Map<String, Object>> rows = support.q(
                "SELECT p_ma_upload, p_ma_modify, p_ma_delete, p_hw_deliver, p_hw_modify, "
                        + "p_hw_review, p_BBS_reply, p_nt_deliver, p_nt_modify, p_nt_delete, p_ta_info "
                        + "FROM ta_permission NATURAL JOIN ta_assist WHERE taid = ?", 548, taid);
        return CourseSupport.ok(rows.isEmpty() ? new LinkedHashMap<>() : rows.get(0));
    }

    // ==================== course/ta/modifyPermission ====================

    /**
     * 修改班级助教权限（POST JSON：11 个权限位 + clid）。仅教师。
     * SQL："UPDATE ta_permission SET p_ma_upload = ?, ... , p_ta_info = ? WHERE clid = ?"（11+1 个占位符）；
     * 出错码 545。
     */
    // 链路：teacher/class.html 的 edit_ta_pmt_ok_btn()（“编辑权限”按钮 → #modal-container-edit-ta-pmt 勾选后确定）
    //       → POST /course/ta/modifyPermission（JSON：11 个权限位 + clid）
    //       → 本方法 teacherInClass 校验后 UPDATE ta_permission 全部 11 列
    //       → {"code":0,"msg":"ok"}；仅教师
    @PostMapping(value = "/course/ta/modifyPermission", produces = "application/json;charset=UTF-8")
    public Map<String, Object> modifyPermission(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher")) {
            throw CourseSupport.fail(412, "没有登录的教师");
        }
        int tid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, PERM_COLS);
        int clid = SetaUtil.getInt(obj, "clid");
        support.teacherInClass(tid, clid);

        support.u("UPDATE ta_permission SET "
                + "p_ma_upload = ?, p_ma_modify = ?, p_ma_delete = ?, p_hw_deliver = ?, p_hw_modify = ?, p_hw_review = ?, "
                + "p_BBS_reply = ?, p_nt_deliver = ?, p_nt_modify = ?, p_nt_delete = ?, p_ta_info = ? WHERE clid = ?", 545,
                SetaUtil.getInt(obj, "p_ma_upload"), SetaUtil.getInt(obj, "p_ma_modify"),
                SetaUtil.getInt(obj, "p_ma_delete"), SetaUtil.getInt(obj, "p_hw_deliver"),
                SetaUtil.getInt(obj, "p_hw_modify"), SetaUtil.getInt(obj, "p_hw_review"),
                SetaUtil.getInt(obj, "p_BBS_reply"), SetaUtil.getInt(obj, "p_nt_deliver"),
                SetaUtil.getInt(obj, "p_nt_modify"), SetaUtil.getInt(obj, "p_nt_delete"),
                SetaUtil.getInt(obj, "p_ta_info"), clid);
        return CourseSupport.ok();
    }
}
