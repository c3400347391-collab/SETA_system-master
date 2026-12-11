package com.seta.bbs;

import com.seta.util.JsPageUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * BBS 表单处理 / 删除 / 返回个人中心控制器。
 *
 * <p>本类负责的页面入口：</p>
 * <ul>
 *   <li>BBS/post —— 发帖（表单 POST）：学生写 group_post、教师写 homework_post</li>
 *   <li>BBS/reply —— 回帖（表单 POST）：写楼层表 + 原帖 hotness+1</li>
 *   <li>BBS/delete —— 删除帖子/回复（GET）：软删除帖子 / 物理删除楼层，权限见
 *       deletePost / deleteReply</li>
 *   <li>BBS/returnCenter —— 按 identity 跳回个人中心</li>
 * </ul>
 * <p>所有处理页均输出 alert + history.go(-1) 的 JS 片段。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>发帖：templates/bbs/index.html 发帖弹窗 #send_post（“发表”按钮 #send_btn 触发 submit）
 *       → POST /BBS/post（id、identity、select_group|select_course、title、content）
 *       → {@link #post(Integer, String, String, String, String, String, HttpSession)}
 *       → 学生 insert group_post、教师 insert homework_post
 *       → alert('发表成功') 后 JS 跳 index 回 /BBS/index；失败 alert + history.go(-1)</li>
 *   <li>回帖：templates/bbs/detail.html 回复弹窗 #submit_button（“回复此楼” .btn-quote 额外带 ref_fid）
 *       → POST /BBS/reply（reply_text、post_id、post_type、ref_fid）
 *       → {@link #reply(String, Integer, String, Integer, HttpSession)}
 *       → insert group_post_floor/homework_post_floor + update 原帖 hotness=hotness+1
 *       → alert('回复成功~') 后 history.go(-1) 留在帖子详情</li>
 *   <li>删除：templates/bbs/index.html、detail.html、myposts.html、myreply.html 的“删除”链接
 *       → GET /BBS/delete?delType=post|reply&amp;entry=group|homework&amp;id=&amp;back=
 *       → {@link #delete(String, String, Integer, String, HttpSession)}
 *       → 帖子软删除 group_post/homework_post.frozon=1，回复物理 delete 楼层表
 *       → alert('删除帖子成功'/'删除回复成功') 后跳 back 目标页（默认 index，附加 _r 时间戳破缓存）</li>
 *   <li>返回个人中心：templates/bbs/index.html、detail.html、myposts.html、myreply.html 导航“返回个人中心”
 *       → GET /BBS/returnCenter → {@link #returnCenter(HttpSession)}
 *       → 302 到 /student/Course_list.html（学生）或 /teacher/teacher-center.html（教师/助教）；
 *       未登录 302 到 /common/login/login.html</li>
 * </ul>
 * <p>权限校验均以 HttpSession 的 BBS 键 id/name/identity 为准（delete 管理员除外，回退读主站键）。</p>
 */
@Controller
public class BbsActionController {

    private final JdbcTemplate jdbc;

    public BbsActionController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================================================================
    // BBS/post —— 发帖
    // ==================================================================

    /**
     * 发帖。处理逻辑：
     * <ul>
     *   <li>未登录（session 无 id/name/identity）：alert('请先登录') 跳 ../common/login.html</li>
     *   <li>学生：gid = select gid from study_group where gname='选择小组'；
     *       name = select name from student_info where sid=发帖人id；
     *       insert into group_post(gid,sid,name,title,post_date,frozon,content)
     *       values(?,?,?, ?,now(),0,?)</li>
     *   <li>教师：name = select name from teacher where tid=?；
     *       coid = select coid from course where coname='选择课程'；
     *       insert into homework_post(coid,tid,name,title,post_date,frozon,content)
     *       values(?,?,?, ?,now(),0,?)</li>
     *   <li>成功 alert('发表成功')、失败 alert('发表失败')，均 history.go(-1)</li>
     * </ul>
     * 注：id/identity 以表单隐藏域 POST 值为准（覆盖 session 值），此处取 POST 参数。
     */
    // 链路：templates/bbs/index.html 发帖弹窗表单 #send_post（弹窗底部“发表”按钮 #send_btn 触发 submit）
    //       → POST /BBS/post（隐藏域 id/identity + select_group|select_course + title + content）
    //       → 本方法：学生 insert group_post(gid,sid,name,title,post_date,frozon,content)
    //                 教师 insert homework_post(coid,tid,name,title,post_date,frozon,content)
    //       → alert('发表成功') 后 JS 跳 index；失败 alert + history.go(-1) 回论坛首页
    @PostMapping("/BBS/post")
    public Object post(@RequestParam(required = false) Integer id,
                       @RequestParam(required = false) String identity,
                       @RequestParam(required = false) String title,
                       @RequestParam(required = false) String content,
                       // 前端表单字段名为 select_group / select_course（BBS/index 发帖弹窗），
                       // 必须显式绑定该名，否则取不到所选小组/课程
                       @RequestParam(value = "select_group", required = false) String selectGroup,
                       @RequestParam(value = "select_course", required = false) String selectCourse,
                       HttpSession session) {
        if (session.getAttribute("id") == null || session.getAttribute("name") == null
                || session.getAttribute("identity") == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
        }
        try {
            if ("student".equals(identity)) {
                int gid = 0;    // 默认 0；查不到小组时走下面的发表失败提示
                List<Map<String, Object>> gs = jdbc.queryForList(
                        "select gid from study_group where gname=?", selectGroup);
                if (!gs.isEmpty()) {
                    gid = ((Number) gs.get(0).get("gid")).intValue();
                } else {
                    // 学生尚未创建/加入小组时，若插入 gid=0 的帖子：
                    // 接口返回“发表成功”，但该帖不属于任何小组，论坛首页永远查不到。
                    // 此处直接给出明确提示，避免“发表成功却找不到”。
                    return JsPageUtil.html(JsPageUtil.alertGoBack("发表失败：请先在小组管理中创建或加入小组"));
                }
                String name = ""; // 查不到姓名时插入空串
                List<Map<String, Object>> ns = jdbc.queryForList(
                        "select name from student_info where sid=?", id);
                if (!ns.isEmpty()) {
                    name = String.valueOf(ns.get(0).get("name"));
                }
                jdbc.update("insert into group_post(gid, sid, name, title, post_date, frozon, content)"
                        + " values(?,?,?,?,now(),0,?)", gid, id, name, title, content);
                // 发表后直接重新加载论坛首页，避免浏览器后退到缓存页导致"看不到刚发的帖子"
                return JsPageUtil.html(JsPageUtil.alertTo("发表成功", "index"));
            } else if ("teacher".equals(identity)) {
                String name = "";
                List<Map<String, Object>> ns = jdbc.queryForList(
                        "select name from teacher where tid=?", id);
                if (!ns.isEmpty()) {
                    name = String.valueOf(ns.get(0).get("name"));
                }
                int coid = 0; // 默认 0；查不到课程时走下面的发表失败提示
                List<Map<String, Object>> cs = jdbc.queryForList(
                        "select coid from course where coname=?", selectCourse);
                if (!cs.isEmpty()) {
                    coid = ((Number) cs.get(0).get("coid")).intValue();
                } else {
                    // 课程名匹配不到时若插入 coid=0，帖子不会出现在任何“作业问答”板块，
                    // 同样表现为“发表成功却找不到”，这里改为明确失败提示。
                    return JsPageUtil.html(JsPageUtil.alertGoBack("发表失败：请先选择课程"));
                }
                jdbc.update("insert into homework_post(coid, tid, name, title, post_date, frozon, content)"
                        + " values(?,?,?,?,now(),0,?)", coid, id, name, title, content);
                // 发表后直接重新加载论坛首页，避免浏览器后退到缓存页导致"看不到刚发的帖子"
                return JsPageUtil.html(JsPageUtil.alertTo("发表成功", "index"));
            }
        } catch (Exception e) {
            // 数据库写入异常的分支
            return JsPageUtil.html(JsPageUtil.alertGoBack("发表失败"));
        }
        // 身份不匹配任何分支时无输出
        return JsPageUtil.html("");
    }

    // ==================================================================
    // BBS/reply —— 回帖
    // ==================================================================

    /**
     * 回帖。处理逻辑：
     * <ul>
     *   <li>未登录（session 无 id/name/identity）：alert('请先登录') 跳 ../common/login.html</li>
     *   <li>身份→楼层字段：student→sid/'S'，teacher→tid/'T'（其他身份直接回复失败）</li>
     *   <li>post_type：group→group_post_floor/group_post，homework→homework_post_floor/homework_post</li>
     *   <li>insert into 楼层表(post_id,utype,name,idtype,id,post_date,content,ref_fid)
     *       values(?,?,?,?,now(),?,NULL)；成功后 update 原帖 set hotness=hotness+1</li>
     *   <li>插入成功且更新成功：alert('回复成功~')；更新失败：alert('系统有一点小问题，但是回复成功了')；
     *       插入失败：alert('回复失败！')，均 history.go(-1)</li>
     * </ul>
     */
    // 链路：templates/bbs/detail.html 回复弹窗 #submit_button（“回复帖子”/楼层“回复此楼” .btn-quote 打开）
    //       → POST /BBS/reply（reply_text、post_id、post_type，楼中楼额外带 ref_fid）
    //       → 本方法：insert 楼层表（utype S/T，sid/tid 二选一）+ update 原帖 hotness+1
    //       → alert('回复成功~') 后 history.go(-1) 回帖子详情页
    @PostMapping("/BBS/reply")
    // 前端表单字段名为 reply_text / post_id / post_type（BBS/detail 回帖表单），
    // 必须显式绑定该名，否则取不到回帖内容与目标帖
    public Object reply(@RequestParam(value = "reply_text", required = false) String replyText,
                        @RequestParam(value = "post_id", required = false) Integer postId,
                        @RequestParam(value = "post_type", required = false) String postType,
                        @RequestParam(value = "ref_fid", required = false) Integer refFid,
                        HttpSession session) {
        Object idObj = session.getAttribute("id");
        Object nameObj = session.getAttribute("name");
        Object identityObj = session.getAttribute("identity");
        if (idObj == null || nameObj == null || identityObj == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
        }
        int id = ((Number) idObj).intValue();
        String name = String.valueOf(nameObj);
        String identity = String.valueOf(identityObj);

        String idType; // 楼层表中的外键列：sid / tid
        String uType;  // utype：S=学生 T=教师
        if ("student".equals(identity)) {
            idType = "sid";
            uType = "S";
        } else if ("teacher".equals(identity)) {
            idType = "tid";
            uType = "T";
        } else {
            // 其他身份：没有对应的楼层外键列 → 回复失败
            return JsPageUtil.html(JsPageUtil.alertGoBack("回复失败！"));
        }

        String table;        // 楼层表
        String tableUpdate;  // 原帖表（回帖成功后 hotness+1）
        if ("group".equals(postType)) {
            table = "group_post_floor";
            tableUpdate = "group_post";
        } else if ("homework".equals(postType)) {
            table = "homework_post_floor";
            tableUpdate = "homework_post";
        } else {
            // post_type 不匹配时找不到楼层表 → 回复失败
            return JsPageUtil.html(JsPageUtil.alertGoBack("回复失败！"));
        }

        try {
            // INSERT：insert into 表(post_id,utype,name,idtype,id,post_date,content,ref_fid)
            //         values(pid,"u_type","name",id,now(),"reply_text",NULL)
            // 增量：ref_fid 用于「楼中楼」回复（问卷第 70 题 83% 需要多层回复），
            // 指向被回复的楼层；不传则为普通回帖（NULL）。
            Integer ref = null;
            if (refFid != null && refFid > 0) {
                // 校验被引用的楼层确实属于本帖，避免跨帖引用
                Integer count = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM " + table + " WHERE floor_id = ? AND post_id = ?",
                        Integer.class, refFid, postId);
                if (count != null && count > 0) {
                    ref = refFid;
                    // 注意：不修改 ref_count。楼层排序用它（order by ref_count），
                    // 改动会导致已有帖子的楼层顺序变化，这里只建立引用关系。
                }
            }
            jdbc.update("insert into " + table + "(post_id, utype, name, " + idType
                            + ", post_date, content, ref_fid) values(?,?,?,?,now(),?,?)",
                    postId, uType, name, id, replyText, ref);
            try {
                jdbc.update("update " + tableUpdate + " set hotness=hotness+1 where post_id=?", postId);
                return JsPageUtil.html(JsPageUtil.alertGoBack("回复成功~"));
            } catch (Exception e) {
                // 更新热度失败的分支
                return JsPageUtil.html(JsPageUtil.alertGoBack("系统有一点小问题，但是回复成功了"));
            }
        } catch (Exception e) {
            return JsPageUtil.html(JsPageUtil.alertGoBack("回复失败！"));
        }
    }

    // ==================================================================
    // BBS/delete —— 删除帖子/回复
    // ==================================================================

    /**
     * 删除入口。处理逻辑：
     * <ul>
     *   <li>GET 参数：delType=post/reply，entry=group/homework，id=帖子/楼层ID</li>
     *   <li>会话键用 BBS 的 id/identity（缺省时直接返回登录提示，
     *       此处不再继续执行删除）</li>
     *   <li>delType=post → delete_post(...)，成功 alert('删除帖子成功')/失败 alert('删除帖子失败')；
     *       delType=reply → delete_reply(...)，成功 alert('删除回复成功')/失败 alert('删除回复失败')；
     *       均 history.go(-1)。delType/entry 不匹配时无输出</li>
     * </ul>
     */
    // 链路：templates/bbs/index.html 帖子行“删除”、detail.html 正文下方“删除帖子”、
    //       myposts.html 卡片“删除”、myreply.html 卡片“删除”、manage.html 行内“删除”
    //       → GET /BBS/delete?delType=post|reply&entry=group|homework&id=&back=
    //       → 本方法：按身份判断权限后软删除帖子（frozon=1）或物理删除楼层
    //       → alert('删除帖子成功/失败'、'删除回复成功/失败') 后跳 back 页（默认 index，附 _r 时间戳）
    @GetMapping("/BBS/delete")
    public Object delete(@RequestParam(required = false) String delType,
                         @RequestParam(required = false) String entry,
                         @RequestParam(required = false) Integer id,
                         // 删除后需要回到的列表页；带缓存参数强制重新请求，
                         // 避免浏览器用 history.go(-1) 直接显示缓存页面导致帖子看起来没删掉
                         @RequestParam(required = false) String back,
                         HttpSession session) {
        Object idObj = session.getAttribute("id");
        Object identityObj = session.getAttribute("identity");
        // 管理员通过后台进入论坛时只有主站会话键（userID/userType），此处回退读取，
        // 否则管理员在「论坛管理」点删除会被误判为未登录
        if (idObj == null) {
            idObj = session.getAttribute("userID");
        }
        if (identityObj == null) {
            identityObj = session.getAttribute("userType");
        }
        if (idObj == null || identityObj == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
        }
        int uid = ((Number) idObj).intValue();
        String utype = String.valueOf(identityObj);

        if ("post".equals(delType)) {
            boolean ok = false;
            if ("group".equals(entry) || "homework".equals(entry)) {
                ok = deletePost(entry, id, uid, utype);
            }
            return JsPageUtil.html(JsPageUtil.alertTo(ok ? "删除帖子成功" : "删除帖子失败", backUrl(back)));
        } else if ("reply".equals(delType)) {
            boolean ok = false;
            if ("group".equals(entry) || "homework".equals(entry)) {
                ok = deleteReply(entry, id, uid, utype);
            }
            return JsPageUtil.html(JsPageUtil.alertTo(ok ? "删除回复成功" : "删除回复失败", backUrl(back)));
        }
        // delType 不匹配时无输出
        return JsPageUtil.html("");
    }

    /**
     * 被 delete() 的 post / reply 两个分支调用：删除后的返回地址。
     * 默认回论坛首页 index；其他页面（index、myposts、myreply、/BBS/manage）
     * 由前端删除链接的 back 参数传入；统一附加 _r 时间戳参数，
     * 使浏览器重新向服务器请求列表页（避免回退到缓存页仍显示已删帖子）。
     */
    private static String backUrl(String back) {
        String target = (back == null || back.isBlank()) ? "index" : back;
        return target + (target.contains("?") ? "&" : "?") + "_r=" + System.currentTimeMillis();
    }

    /**
     * 删除帖子 —— 按 postType/postId/uid/utype 判定权限后软删除（frozon=1）。
     * 权限规则：
     * <ul>
     *   <li>学生 + group：select sid from group_post where post_id=?，且等于当前用户才执行
     *       update group_post set frozon=1（软删除）</li>
     *   <li>教师 + homework：该帖属于自己所授课程（class.tid 匹配）即可软删除，
     *       不再限制必须是本人发表</li>
     *   <li>教师 + group：该小组帖所属学生在自己所授课程的班级中即可软删除</li>
     *   <li>管理员：仅要求 select * from admin where aid=? 这条 SQL 可执行
     *       （<b>不检查是否有结果行</b>），随后按类型 update ... set frozon=1；类型不匹配返回 0</li>
     *   <li>其他一律返回 0</li>
     * </ul>
     */
    private boolean deletePost(String postType, Integer postId, int uid, String utype) {
        try {
            if ("group".equals(postType) && "student".equals(utype)) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "select sid from group_post where post_id=?", postId);
                if (!rows.isEmpty() && ((Number) rows.get(0).get("sid")).longValue() == uid) {
                    jdbc.update("update group_post set frozon=1 where post_id=?", postId);
                    return true;
                }
            } else if ("homework".equals(postType) && "teacher".equals(utype)) {
                // 教师：自己的作业帖，或自己所授课程下的任意作业帖均可删除
                Integer cnt = jdbc.queryForObject(
                        "select count(*) from homework_post h join class c on c.coid = h.coid "
                                + "where h.post_id = ? and c.tid = ?", Integer.class, postId, uid);
                if (cnt != null && cnt > 0) {
                    jdbc.update("update homework_post set frozon=1 where post_id=?", postId);
                    return true;
                }
            } else if ("group".equals(postType) && "teacher".equals(utype)) {
                // 教师：小组帖属于自己所授课程（该组学生所在班级由本人任课）即可删除
                Integer cnt = jdbc.queryForObject(
                        "select count(*) from group_post gp "
                                + "join attend a on a.gid = gp.gid and a.sid = gp.sid "
                                + "join class c on c.clid = a.clid "
                                + "where gp.post_id = ? and c.tid = ?", Integer.class, postId, uid);
                if (cnt != null && cnt > 0) {
                    jdbc.update("update group_post set frozon=1 where post_id=?", postId);
                    return true;
                }
            } else if ("admin".equals(utype)) {
                // 只要该查询不报错即继续（0 行也算成功），不校验结果
                jdbc.queryForList("select * from admin where aid=?", uid);
                if ("group".equals(postType)) {
                    jdbc.update("update group_post set frozon=1 where post_id=?", postId);
                    return true;
                } else if ("homework".equals(postType)) {
                    jdbc.update("update homework_post set frozon=1 where post_id=?", postId);
                    return true;
                }
            }
        } catch (Exception e) {
            return false; // SQL 执行异常时返回失败
        }
        return false;
    }

    /**
     * 删除回复 —— 按 entry 选定楼层表，物理删除楼层。
     * 权限规则：
     * <ul>
     *   <li>表名按 entry 确定：group→group_post_floor，homework→homework_post_floor，其他返回 0</li>
     *   <li>学生：select sid from 楼层表 where floor_id=? 等于当前用户才执行
     *       delete from 楼层表 where floor_id=?（回复是<b>物理删除</b>）</li>
     *   <li>教师：同上按 tid 判断</li>
     *   <li>管理员：仅要求 select * from admin where aid=? 可执行（不检查结果行）即物理删除</li>
     * </ul>
     */
    private boolean deleteReply(String floorType, Integer floorId, int uid, String utype) {
        String table;
        if ("group".equals(floorType)) {
            table = "group_post_floor";
        } else if ("homework".equals(floorType)) {
            table = "homework_post_floor";
        } else {
            return false;
        }
        try {
            if ("student".equals(utype)) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "select sid from " + table + " where floor_id=?", floorId);
                if (!rows.isEmpty() && ((Number) rows.get(0).get("sid")).longValue() == uid) {
                    jdbc.update("delete from " + table + " where floor_id=?", floorId);
                    return true;
                }
            } else if ("teacher".equals(utype)) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "select tid from " + table + " where floor_id=?", floorId);
                if (!rows.isEmpty() && ((Number) rows.get(0).get("tid")).longValue() == uid) {
                    jdbc.update("delete from " + table + " where floor_id=?", floorId);
                    return true;
                }
            } else if ("admin".equals(utype)) {
                // 只要该查询不报错即删除，不校验结果
                jdbc.queryForList("select * from admin where aid=?", uid);
                jdbc.update("delete from " + table + " where floor_id=?", floorId);
                return true;
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    // ==================================================================
    // BBS/returnCenter —— 返回个人中心
    // ==================================================================

    /**
     * 按 identity 跳回个人中心。处理逻辑：
     * <ul>
     *   <li>session 有 id/identity/name：student → ../student/Course_list.html；
     *       teacher → ../teacher/teacher-center.html；其他身份（如 TA）无输出</li>
     *   <li>未登录：302 redirect 到 ../common/login/login.html</li>
     * </ul>
     */
    // 链路：templates/bbs/index.html、detail.html、myposts.html、myreply.html 导航“返回个人中心”
    //       → GET /BBS/returnCenter
    //       → 本方法：读 BBS 会话 id/identity/name，按身份选目标页
    //       → 302 到 /student/Course_list.html（学生）、/teacher/teacher-center.html（教师/助教）；
    //         未登录 302 到 /common/login/login.html；其他身份返回空脚本
    @GetMapping("/BBS/returnCenter")
    public Object returnCenter(HttpSession session) {
        Object id = session.getAttribute("id");
        Object identity = session.getAttribute("identity");
        Object name = session.getAttribute("name");
        if (id != null && identity != null && name != null) {
            if ("student".equals(identity)) {
                return "redirect:/student/Course_list.html";
            } else if ("teacher".equals(identity)) {
                return "redirect:/teacher/teacher-center.html";
            } else if ("TA".equals(identity)) {
                // 助教也使用教师中心页面，
                // 这里补上回跳，避免演示时点“返回个人中心”卡在空白页。
                return "redirect:/teacher/teacher-center.html";
            }
            return JsPageUtil.html(""); // 其他身份不输出任何内容
        }
        return "redirect:/common/login/login.html";
    }
}
