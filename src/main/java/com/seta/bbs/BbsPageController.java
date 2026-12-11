package com.seta.bbs;

import com.seta.util.JsPageUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BBS 论坛页面渲染控制器（Thymeleaf）。
 *
 * <p>本类负责的页面入口（URL 统一使用无扩展名形式）：</p>
 * <ul>
 *   <li>BBS/index —— 论坛首页：学生按"所在小组/所选课程"展示小组讨论帖与作业问答帖；
 *       教师按"所授课程"展示小组答疑帖与作业问答帖；均过滤 frozon=0 并按 post_date 倒序</li>
 *   <li>BBS/detail —— 帖子详情：GET type=group/homework 区分两种帖，
 *       楼层表 group_post_floor / homework_post_floor，每页 5 条按 ref_count 升序分页</li>
 *   <li>BBS/myposts —— 我的发表：学生查自己的 group_post（按日期分组展示），
 *       教师查自己的 homework_post（按课程分组展示）</li>
 *   <li>BBS/myreply —— 我的回复：我在 group_post_floor / homework_post_floor 中的楼层
 *       联表原帖（原帖内容 + 我的回复）</li>
 *   <li>BBS/manage —— 论坛管理（管理员）：列出全部 frozon=0 的帖子并附删除链接</li>
 * </ul>
 * <p>BBS 会话键：id/name/identity（与主站 userID/userName/userType 共存于同一 HttpSession）。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>论坛首页 templates/bbs/index.html（由 login 登录成功跳转、post/delete 处理完回跳、
 *       各页面包屑“课程论坛”）→ GET /BBS/index → 本类 {@link #index(Map, HttpSession)}
 *       → 查 study_group/attend/course/class + group_post/homework_post(frozon=0)
 *       → model: id、name、identity、groups、courses、groupSections、hwSections → 模板 bbs/index</li>
 *   <li>帖子详情 templates/bbs/detail.html（首页帖子标题/“查看细节”、myposts.html 与 myreply.html 的“查看详情”）
 *       → GET /BBS/detail?type=group|homework&amp;post_id=&amp;coid=&amp;gid=&amp;page=
 *       → {@link #detail(String, String, String, Map, HttpSession)} + {@link #queryFloors(String, int, int, int)}
 *       → 查 group_post/homework_post、study_group、course、teacher、group_post_floor/homework_post_floor
 *       → model: title/content/postUname/postDate/hotness/gname/coname/canDelete/floors → 模板 bbs/detail</li>
 *   <li>我的发表 templates/bbs/myposts.html（index.html 顶部“帖子管理 → 我的发表”）
 *       → GET /BBS/myposts → {@link #myposts(Map, HttpSession)}
 *       → 学生查 group_post(sid=?)、教师查 homework_post(tid=?) 均 frozon=0
 *       → model: identity、posts（showHeader/header 分组标记）→ 模板 bbs/myposts</li>
 *   <li>我的回复 templates/bbs/myreply.html（index.html 顶部“帖子管理 → 我的回复”）
 *       → GET /BBS/myreply → {@link #myreply(Map, HttpSession)}
 *       → 学生按 sid、教师按 tid 查 group_post_floor/homework_post_floor 并联原帖
 *       → model: groupRows、hwRows → 模板 bbs/myreply</li>
 *   <li>论坛管理 templates/bbs/manage.html（templates/admin/admin_main.html 功能卡、admin/fragments.html 侧栏、
 *       templates/home/ManagePassbyMsg.html 导航）→ GET /BBS/manage → {@link #manage(Map, HttpSession)}
 *       → 校验主站会话 userType/userName/userID 且 userType='admin'
 *       → 查 group_post、homework_post(frozon=0) → model: rowsGroup、rowsHomework → 模板 bbs/manage</li>
 * </ul>
 * <p>未登录时所有页面方法都返回 {@link JsPageUtil} 的 alert + window.location 脚本，不渲染模板。</p>
 */
@Controller
public class BbsPageController {


    private final JdbcTemplate jdbc;

    public BbsPageController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================================================================
    // BBS/index —— 论坛首页
    // ==================================================================

    /**
     * 论坛首页。处理逻辑：
     * <ul>
     *   <li>未登录（session 无 id）：alert('请先登录') 跳 ../common/login.html</li>
     *   <li>学生：groups = select gid,gname from study_group where gid in
     *       (select distinct gid from attend where sid=?)；
     *       courses = select coid,coname from course where coid in
     *       (select distinct coid from class where clid in (select clid from attend where sid=?))；
     *       小组帖 SQL：select post_id,gname,group_post.gid as gid,title,post_date,hotness,content
     *       from group_post,study_group where sid=? and group_post.gid=study_group.gid and frozon=0
     *       order by post_date DESC；
     *       作业帖 SQL：select post_id,class.coid as coid,title,post_date,hotness,content
     *       from attend,class,homework_post where sid=? and class.clid=attend.clid
     *       and class.coid=homework_post.coid and frozon=0 order by post_date DESC</li>
     *   <li>教师：courses = select coid,coname from course where coid in
     *       (select distinct coid from class where tid=?)；
     *       小组帖 SQL：select post_id,group_post.gid as gid,class.coid as coid,title,post_date,hotness,content
     *       from attend,class,group_post where tid=? and attend.gid=group_post.gid
     *       and attend.sid=group_post.sid and attend.clid=class.clid and frozon=0 order by post_date DESC；
     *       作业帖 SQL：select post_id,coid,title,post_date,hotness,content from homework_post
     *       where tid=? and frozon=0 and coid in (select distinct coid from class where tid=?)
     *       order by post_date DESC</li>
     * </ul>
     * 页面上“按小组/课程过滤帖子”是模板里的 foreach+if 展示逻辑，
     * 此处在控制器中预组装为板块列表（groups/courses 的插入顺序与查询顺序一致）。
     */
    // 链路：templates/bbs/index.html 导航“论坛首页”/面包屑、BbsLoginController 登录成功后的 index、
    //       post 与 delete 处理完的 index 回跳 → GET /BBS/index
    //       → 本方法：学生查 study_group+attend、course+class，教师查 course+class
    //       → 查 group_post、homework_post 中 frozon=0 的帖子，按小组/课程分板块（groupSections/hwSections）
    @GetMapping("/BBS/index")
    public Object index(Map<String, Object> model, HttpSession session) {
        Integer id = bbsId(session);
        if (id == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
        }
        String identity = str(session.getAttribute("identity"));

        Map<String, Object> groups = new LinkedHashMap<>();   // gname -> gid
        Map<String, Object> courses = new LinkedHashMap<>();  // coname -> coid
        List<Map<String, Object>> rowsGposts = new ArrayList<>();
        List<Map<String, Object>> rowsHposts = new ArrayList<>();

        if ("student".equals(identity)) {
            for (Map<String, Object> r : jdbc.queryForList(
                    "select gid, gname from study_group where gid in (select distinct gid from attend where sid=?)", id)) {
                groups.put(String.valueOf(r.get("gname")), intVal(r.get("gid")));
            }
            for (Map<String, Object> r : jdbc.queryForList(
                    "select coid, coname from course where coid in (select distinct coid from class where clid in (select clid from attend where sid=?))", id)) {
                courses.put(String.valueOf(r.get("coname")), intVal(r.get("coid")));
            }
            rowsGposts = jdbc.queryForList(
                    "select post_id,gname,group_post.gid as gid,sid,title,post_date,hotness,content"
                            + " from group_post, study_group"
                            + " where sid=? and group_post.gid=study_group.gid and frozon=0"
                            + " order by post_date DESC", id);
            rowsHposts = jdbc.queryForList(
                    "select post_id,class.coid as coid,title,post_date,hotness,content"
                            + " from attend,class,homework_post"
                            + " where sid=? and class.clid=attend.clid and class.coid=homework_post.coid and frozon=0"
                            + " order by post_date DESC", id);
        } else if ("teacher".equals(identity)) {
            for (Map<String, Object> r : jdbc.queryForList(
                    "select coid,coname from course where coid in (select distinct coid from class where tid=?)", id)) {
                courses.put(String.valueOf(r.get("coname")), intVal(r.get("coid")));
            }
            rowsGposts = jdbc.queryForList(
                    "select post_id,group_post.gid as gid,class.coid as coid,title,post_date,hotness,content"
                            + " from attend,class,group_post"
                            + " where tid=? and attend.gid=group_post.gid and attend.sid=group_post.sid"
                            + " and attend.clid=class.clid and frozon=0"
                            + " order by post_date DESC", id);
            rowsHposts = jdbc.queryForList(
                    "select post_id,coid,tid,title,post_date,hotness,content"
                            + " from homework_post"
                            + " where tid=? and frozon=0 and coid in (select distinct coid from class where tid=?)"
                            + " order by post_date DESC", id, id);
        }

        // ---------- 组装“小组讨论/小组答疑”板块（遍历 groups/courses 并按 gid 过滤帖子） ----------
        List<Map<String, Object>> groupSections = new ArrayList<>();
        if ("student".equals(identity)) {
            // 学生：每个所在小组一个板块，标题"小组讨论/组名"，链接 detail?type=group&post_id=..&gid=..
            for (Map.Entry<String, Object> e : groups.entrySet()) {
                List<Map<String, Object>> posts = new ArrayList<>();
                for (Map<String, Object> p : rowsGposts) {
                    if (intVal(p.get("gid")) == (Integer) e.getValue()) {
                        Map<String, Object> item = new LinkedHashMap<>(p);
                        item.put("href", "detail?type=group&post_id=" + p.get("post_id") + "&gid=" + p.get("gid"));
                        // 学生可删除自己发表的小组帖
                        item.put("canDelete", intVal(p.get("sid")) == id);
                        posts.add(item);
                    }
                }
                groupSections.add(section("小组讨论/" + e.getKey(), posts));
            }
        } else if ("teacher".equals(identity)) {
            // 教师：每门所授课程一个板块，标题"小组答疑/课程名"，
            // 链接 detail?type=group&post_id=..&coid=..&gid=..（教师链接多带 coid）
            for (Map.Entry<String, Object> e : courses.entrySet()) {
                List<Map<String, Object>> posts = new ArrayList<>();
                for (Map<String, Object> p : rowsGposts) {
                    if (intVal(p.get("coid")) == (Integer) e.getValue()) {
                        Map<String, Object> item = new LinkedHashMap<>(p);
                        item.put("href", "detail?type=group&post_id=" + p.get("post_id")
                                + "&coid=" + p.get("coid") + "&gid=" + p.get("gid"));
                        // 教师可删除本课程下学生发表的小组帖
                        item.put("canDelete", true);
                        posts.add(item);
                    }
                }
                groupSections.add(section("小组答疑/" + e.getKey(), posts));
            }
        }

        // ---------- 组装“作业问答”板块（学生与教师均按 courses 循环，标题“作业问答/课程名”） ----------
        List<Map<String, Object>> hwSections = new ArrayList<>();
        if ("student".equals(identity) || "teacher".equals(identity)) {
            for (Map.Entry<String, Object> e : courses.entrySet()) {
                List<Map<String, Object>> posts = new ArrayList<>();
                for (Map<String, Object> p : rowsHposts) {
                    if (intVal(p.get("coid")) == (Integer) e.getValue()) {
                        Map<String, Object> item = new LinkedHashMap<>(p);
                        item.put("href", "detail?type=homework&post_id=" + p.get("post_id") + "&coid=" + p.get("coid"));
                        // 教师可删除自己发表的作业帖
                        item.put("canDelete", intVal(p.get("tid")) == id);
                        posts.add(item);
                    }
                }
                hwSections.add(section("作业问答/" + e.getKey(), posts));
            }
        }

        model.put("id", id);
        model.put("name", str(session.getAttribute("name")));
        model.put("identity", identity);
        model.put("groups", groups);           // 发帖弹窗"选择小组"下拉（学生）
        model.put("courses", courses);         // 发帖弹窗"选择课程"下拉（教师）
        model.put("groupSections", groupSections);
        model.put("hwSections", hwSections);
        return "bbs/index";
    }

    // ==================================================================
    // BBS/detail —— 帖子详情（group_post / homework_post 两种帖）
    // ==================================================================

    /**
     * 帖子详情。处理逻辑：
     * <ul>
     *   <li>type=group：select * from group_post where frozon=0 and post_id=?（作业帖查询<b>无</b> frozon 过滤），
     *       再查 study_group.gname；type=homework：select * from homework_post where post_id=?，
     *       再查 course.coname 与 teacher.name（教师名查了但页面未显示，查询保留）</li>
     *   <li>楼层分页：number_per_page=5；select count(*) from 楼层表 where post_id=?；
     *       page 取 GET 参数默认 1；start=(page-1)*5；
     *       select * from 楼层表 where post_id=? order by ref_count limit start,5（按 ref_count 升序）</li>
     *   <li>楼层 utype：T→“教师”，S→“学生”，其他为空</li>
     * </ul>
     */
    // 链路：templates/bbs/index.html 的帖子标题/“查看细节”、myposts.html 与 myreply.html 的“查看详情”
    //       → GET /BBS/detail?type=group|homework&post_id=&coid=&gid=&page=
    //       → 本方法：查 group_post / homework_post 正文 + study_group.gname / course.coname
    //       → 查楼层表（每页 5 条，order by ref_count）→ 模板 bbs/detail
    @GetMapping("/BBS/detail")
    // 前端使用 GET 参数 post_id（detail?type=group&post_id=X），
    // 必须显式绑定该名，否则取不到目标帖
    public Object detail(@RequestParam(required = false) String type,
                         @RequestParam(value = "post_id", required = false) String postId,
                         @RequestParam(required = false) String page,
                         Map<String, Object> model,
                         HttpSession session) {
        if (bbsId(session) == null) {
            // 未登录跳转目标是同目录 login.html（无 ../ 前缀）
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "login.html"));
        }
        // post_id 未传时查不到任何数据，页面各字段为空；
        // 这里以 0 代之（自增主键从 1 开始，查询结果同样为空），展示行为一致
        int pid = parseInt(postId, 0);
        int pageNo = parseInt(page, 1);
        int numberPerPage = 5;

        // 注意：model 必须来自方法参数（Spring 会注入并在渲染时可见）；
        // 若在方法内 new LinkedHashMap，put 的值根本传不到 Thymeleaf，
        // 会导致详情页标题/内容/楼层全部为空。
        model.put("type", type);
        model.put("postId", pid);
        model.put("title", "");
        model.put("content", "");
        model.put("postUname", "");
        model.put("postDate", "");
        model.put("hotness", "");
        model.put("gname", "");
        model.put("coname", "");
        model.put("canDelete", false);
        List<Map<String, Object>> floors = new ArrayList<>();

        if ("group".equals(type)) {
            List<Map<String, Object>> posts = jdbc.queryForList(
                    "select * from group_post where frozon=0 and post_id=?", pid);
            if (!posts.isEmpty()) {
                Map<String, Object> row = posts.get(0);
                model.put("title", str(row.get("title")));
                model.put("content", str(row.get("content")));
                model.put("postUname", str(row.get("name")));
                model.put("postDate", fmt(row.get("post_date")));
                model.put("hotness", row.get("hotness"));
                // 学生本人发表的帖子、任课教师（本课程帖子）均可删除
                model.put("canDelete", "teacher".equals(str(session.getAttribute("identity")))
                        || ("student".equals(str(session.getAttribute("identity")))
                        && intVal(row.get("sid")) == bbsId(session)));
                int gid = intVal(row.get("gid"));
                // 获得小组的名字
                List<Map<String, Object>> gs = jdbc.queryForList(
                        "select gname from study_group where gid=?", gid);
                if (!gs.isEmpty()) {
                    model.put("gname", str(gs.get(0).get("gname")));
                }
                floors = queryFloors("group_post_floor", pid, pageNo, numberPerPage);
            }
        } else if ("homework".equals(type)) {
            List<Map<String, Object>> posts = jdbc.queryForList(
                    "select * from homework_post where post_id=?", pid);
            if (!posts.isEmpty()) {
                Map<String, Object> row = posts.get(0);
                model.put("title", str(row.get("title")));
                model.put("content", str(row.get("content")));
                model.put("postUname", str(row.get("name")));
                model.put("postDate", fmt(row.get("post_date")));
                model.put("hotness", row.get("hotness"));
                // 教师可删除本课程下的作业帖（后端校验课程归属）
                model.put("canDelete", "teacher".equals(str(session.getAttribute("identity"))));
                int coid = intVal(row.get("coid"));
                int tid = intVal(row.get("tid"));
                // 获取课程名称
                List<Map<String, Object>> cs = jdbc.queryForList(
                        "select coname from course where coid=?", coid);
                if (!cs.isEmpty()) {
                    model.put("coname", str(cs.get(0).get("coname")));
                }
                // 教师姓名查了但页面未使用，查询保留
                jdbc.queryForList("select name from teacher where tid=?", tid);
                floors = queryFloors("homework_post_floor", pid, pageNo, numberPerPage);
            }
        }
        model.put("floors", floors);
        return "bbs/detail";
    }

    /**
     * 被 detail() 的 group / homework 两个分支调用：查某帖的楼层分页（两种帖共用同一段分页逻辑）。
     * select count(*) 得总数 → limit (page-1)*5,5 → select * from 表 where post_id=?
     * order by ref_count limit ?,?，并把 utype T/S 转成"教师/学生"（其他为空）；
     * 另外按 ref_fid 查被引用楼层的作者与内容摘要，拼成模板的「回复 @某人」quoteLine。
     */
    private List<Map<String, Object>> queryFloors(String table, int pid, int page, int numberPerPage) {
        // 先 count(*) 计算总页数（total_pages/total_number 仅计算未展示），保留以对齐行为
        jdbc.queryForList("select count(*) from " + table + " where post_id=?", pid);
        int start = (page - 1) * numberPerPage;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from " + table + " where post_id=? order by ref_count limit ?,?", pid, start, numberPerPage);

        // 楼中楼：把被引用楼层（ref_fid）的作者与摘要查出来，供模板显示「回复 @某人」
        java.util.Map<Integer, String[]> quoted = new java.util.HashMap<>();
        List<Integer> refIds = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Object ref = r.get("ref_fid");
            if (ref != null) {
                refIds.add(((Number) ref).intValue());
            }
        }
        if (!refIds.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(refIds.size(), "?"));
            for (Map<String, Object> q : jdbc.queryForList(
                    "select floor_id, name, content from " + table + " where floor_id in (" + placeholders + ")",
                    refIds.toArray())) {
                quoted.put(((Number) q.get("floor_id")).intValue(),
                        new String[]{str(q.get("name")), str(q.get("content"))});
            }
        }

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            String utype = str(r.get("utype"));
            if ("T".equals(utype)) {
                item.put("utype", "教师");
            } else if ("S".equals(utype)) {
                item.put("utype", "学生");
            } else {
                item.put("utype", ""); // 未匹配时输出为空
            }
            item.put("name", str(r.get("name")));
            item.put("postDate", fmt(r.get("post_date")));
            item.put("content", str(r.get("content")));
            // 楼层 id 与引用信息（新增，用于楼中楼）
            Object fid = r.get("floor_id");
            item.put("floorId", fid == null ? "" : String.valueOf(fid));
            Object ref = r.get("ref_fid");
            String quoteLine = "";
            if (ref != null) {
                String[] q = quoted.get(((Number) ref).intValue());
                if (q != null) {
                    String brief = q[1] == null ? "" : q[1];
                    if (brief.length() > 40) {
                        brief = brief.substring(0, 40) + "…";
                    }
                    String who = (q[0] == null || q[0].isBlank()) ? "该楼层" : q[0];
                    quoteLine = "回复 @" + who + "：" + brief;
                }
            }
            item.put("quoteLine", quoteLine);
            list.add(item);
        }
        return list;
    }

    // ==================================================================
    // BBS/myposts —— 我的发表
    // ==================================================================

    /**
     * 我的发表。处理逻辑：
     * <ul>
     *   <li>学生：course_names/group_names 来自
     *       select gname, gid, coname from study_group natural join class natural join course；
     *       帖子 SQL：select * from group_post where sid=? and frozon=0 order by post_date DESC；
     *       按发布日期（前 10 位）变化插入日期标题，并展示所属课程/队伍</li>
     *   <li>教师：course_names 来自 select coid, coname from class natural join course where tid=?；
     *       帖子 SQL：select * from homework_post where tid=? and frozon=0 order by coid ASC, post_date DESC；
     *       按 coid 变化插入课程名标题</li>
     * </ul>
     * “日期/课程标题是否显示”取决于发布日期/课程是否变化，
     * 此处在控制器预计算为 showHeader/header 字段。
     */
    // 链路：templates/bbs/index.html 顶部“帖子管理 → 我的发表”（myposts.html 自身也高亮该菜单）
    //       → GET /BBS/myposts
    //       → 本方法：学生查 group_post(sid=?) 按发布日分组；教师查 homework_post(tid=?) 按课程分组
    //       → model: identity、posts（含 showHeader/header/postDateStr/courseName/groupName）→ 模板 bbs/myposts
    @GetMapping("/BBS/myposts")
    public Object myposts(Map<String, Object> model, HttpSession session) {
        Integer id = bbsId(session);
        if (id == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
        }
        String identity = str(session.getAttribute("identity"));
        List<Map<String, Object>> posts = new ArrayList<>();

        if ("student".equals(identity)) {
            Map<Integer, Object> courseNames = new LinkedHashMap<>(); // gid -> coname
            Map<Integer, Object> groupNames = new LinkedHashMap<>();  // gid -> gname
            for (Map<String, Object> r : jdbc.queryForList(
                    "select gname, gid, coname from study_group natural join class natural join course")) {
                courseNames.put(intVal(r.get("gid")), str(r.get("coname")));
                groupNames.put(intVal(r.get("gid")), str(r.get("gname")));
            }
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select * from group_post where sid=? and frozon=0 order by post_date DESC", id);
            String postDate = "null"; // 初始值，保证首条必出日期标题
            for (Map<String, Object> row : rows) {
                Map<String, Object> item = new LinkedHashMap<>(row);
                String tempDate = fmtDate10(row.get("post_date")); // 取 post_date 前 10 位（yyyy-MM-dd）
                boolean putDate = !postDate.equals(tempDate);
                postDate = tempDate;
                item.put("showHeader", putDate);
                item.put("header", tempDate);
                item.put("postDateStr", fmt(row.get("post_date")));
                Object gid = intVal(row.get("gid"));
                item.put("courseName", courseNames.get(gid) == null ? "" : courseNames.get(gid));
                item.put("groupName", groupNames.get(gid) == null ? "" : groupNames.get(gid));
                posts.add(item);
            }
        } else if ("teacher".equals(identity)) {
            Map<Integer, Object> courseNames = new LinkedHashMap<>(); // coid -> coname
            for (Map<String, Object> r : jdbc.queryForList(
                    "select coid, coname from class natural join course where tid=?", id)) {
                courseNames.put(intVal(r.get("coid")), str(r.get("coname")));
            }
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select * from homework_post where tid=? and frozon=0 order by coid ASC, post_date DESC", id);
            int postCourse = -1; // 初始值，保证首条必出课程标题
            for (Map<String, Object> row : rows) {
                Map<String, Object> item = new LinkedHashMap<>(row);
                int coid = intVal(row.get("coid"));
                boolean putCourse = postCourse != coid;
                postCourse = coid;
                item.put("showHeader", putCourse);
                Object name = courseNames.get(coid);
                item.put("header", name == null ? "" : name);
                item.put("postDateStr", fmt(row.get("post_date")));
                item.put("courseName", name == null ? "" : name);
                posts.add(item);
            }
        }

        model.put("identity", identity);
        model.put("posts", toDates(posts));
        return "bbs/myposts";
    }

    // ==================================================================
    // BBS/myreply —— 我的回复
    // ==================================================================

    /**
     * 我的回复。处理逻辑：
     * <ul>
     *   <li>idtype：学生为 sid，其他（教师）为 tid</li>
     *   <li>SQL_1（group_post_floor 联 group_post）与 SQL_2（homework_post_floor 联 homework_post）
     *       均以"我的楼层"子查询为主表，过滤原帖 frozon=0，按楼层时间倒序</li>
     *   <li>身份既非学生也非教师时 idtype 为空，两个板块均不渲染</li>
     * </ul>
     */
    // 链路：templates/bbs/index.html 顶部“帖子管理 → 我的回复”（myreply.html 自身也高亮该菜单）
    //       → GET /BBS/myreply
    //       → 本方法：学生按 sid、教师按 tid 查 group_post_floor、homework_post_floor 并联原帖
    //       → model: groupRows、hwRows（原帖内容 + 我的楼层内容/时间）→ 模板 bbs/myreply
    @GetMapping("/BBS/myreply")
    public Object myreply(Map<String, Object> model, HttpSession session) {
        Integer id = bbsId(session);
        if (id == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "../common/login.html"));
        }
        String identity = str(session.getAttribute("identity"));
        String idtype;
        if ("student".equals(identity)) {
            idtype = "sid";
        } else if (identity != null && !identity.isEmpty()) { // 非学生身份（教师）用 'tid'
            idtype = "tid";
        } else {
            idtype = null;
        }

        List<Map<String, Object>> groupRows = new ArrayList<>();
        List<Map<String, Object>> hwRows = new ArrayList<>();
        if (idtype != null) {
            // group_post_floor -> group_post
            groupRows = jdbc.queryForList(
                    "select"
                            + " P.post_id as post_id, P.gid as post_gid, P.name as post_sname,"
                            + " P.title as post_title, P.post_date as post_date, P.hotness as post_hotness,"
                            + " P.content as post_content, F.floor_id as floor_id,"
                            + " F.post_date as floor_date, F.content as floor_content"
                            + " from group_post as P,(select * from group_post_floor where " + idtype + "=?)as F"
                            + " where F.post_id=P.post_id and P.frozon=0 order by F.post_date DESC", id);
            // homework_post_floor -> homework_post
            hwRows = jdbc.queryForList(
                    "select"
                            + " P.post_id as post_id, P.coid as post_coid, P.name as post_tname,"
                            + " P.title as post_title, P.post_date as post_date, P.hotness as post_hotness,"
                            + " P.content as post_content, F.floor_id as floor_id,"
                            + " F.post_date as floor_date, F.content as floor_content"
                            + " from homework_post as P,(select * from homework_post_floor where " + idtype + "=?)as F"
                            + " where F.post_id=P.post_id and P.frozon=0 order by F.post_date DESC", id);
        }

        model.put("groupRows", toDates(groupRows));
        model.put("hwRows", toDates(hwRows));
        return "bbs/myreply";
    }

    // ==================================================================
    // BBS/manage —— 论坛管理（管理员）
    // ==================================================================

    /**
     * 论坛管理。处理逻辑：
     * <ul>
     *   <li>会话判断用的是<b>主站/管理员键</b> userType/userName/userID（非 BBS 键），
     *       缺任一或 userType≠'admin' 均 alert('管理员请先登录') 跳 ../admin/admin_login</li>
     *   <li>SQL：select * from group_post WHERE frozon=0 与 select * from homework_post WHERE frozon=0，
     *       每行附删除链接 delete?delType=post&amp;entry=group/homework&amp;id=帖子ID</li>
     * </ul>
     */
    // 链路：templates/admin/admin_main.html 功能卡、templates/admin/fragments.html 侧栏、
    //       templates/home/ManagePassbyMsg.html 与 templates/bbs/manage.html 顶部导航“论坛管理”
    //       → GET /BBS/manage
    //       → 本方法：校验主站会话 userType='admin'（失败 alert('管理员请先登录') 跳 ../admin/admin_login）
    //       → 查 group_post、homework_post 的 frozon=0 全部帖子 → 模板 bbs/manage（每行带 delete 删除链接）
    @GetMapping("/BBS/manage")
    public Object manage(Map<String, Object> model, HttpSession session) {
        Object userType = session.getAttribute("userType");
        Object userName = session.getAttribute("userName");
        Object userID = session.getAttribute("userID");
        if (userType == null || userName == null || userID == null || !"admin".equals(userType)) {
            return JsPageUtil.html(JsPageUtil.alertTo("管理员请先登录", "../admin/admin_login"));
        }
        model.put("rowsGroup", toDates(jdbc.queryForList("select * from group_post WHERE frozon=0")));
        model.put("rowsHomework", toDates(jdbc.queryForList("select * from homework_post WHERE frozon=0")));
        return "bbs/manage";
    }

    // ------------------------------------------------------------------
    // 内部小工具
    // ------------------------------------------------------------------

    /** 读取 BBS 会话键 id（与主站 userID/userType 共存，键名不同） */
    private Integer bbsId(HttpSession session) {
        Object id = session.getAttribute("id");
        return id instanceof Number n ? n.intValue() : null;
    }

    /** 构造板块结构：标题 + 帖子列表 */
    private Map<String, Object> section(String title, List<Map<String, Object>> posts) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        // 模板里用 #dates.format 格式化 post_date，需先把 LocalDateTime 转成 Timestamp
        m.put("posts", toDates(posts));
        return m;
    }

    /** Object → int（JdbcTemplate 数值列统一按 Number 取值） */
    private static int intVal(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    /** Object → String（null 转空串） */
    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /**
     * 把查询结果里的 java.time.LocalDateTime 统一转成 java.sql.Timestamp。
     *
     * <p>MySQL 驱动（8.x）默认把 DATETIME 映射为 LocalDateTime，而 Thymeleaf 的
     * <code>#dates.format()</code> 只接受 java.util.Date。不转换的话模板一渲染就抛
     * <code>Method format(LocalDateTime,String) cannot be found</code>，整页 500。</p>
     */
    private static List<Map<String, Object>> toDates(List<Map<String, Object>> rows) {
        if (rows == null) {
            return null;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            for (Map.Entry<String, Object> e : row.entrySet()) {
                Object v = e.getValue();
                if (v instanceof java.time.LocalDateTime ldt) {
                    e.setValue(java.sql.Timestamp.valueOf(ldt));
                } else if (v instanceof java.time.LocalDate ld) {
                    e.setValue(java.sql.Date.valueOf(ld));
                }
            }
        }
        return rows;
    }

    /** Timestamp → "yyyy-MM-dd HH:mm:ss" */
    private static String fmt(Object ts) {
        if (ts instanceof Timestamp t) {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(t);
        }
        return str(ts);
    }

    /** Timestamp → "yyyy-MM-dd"（取 post_date 前 10 位） */
    private static String fmtDate10(Object ts) {
        if (ts instanceof Timestamp t) {
            return new SimpleDateFormat("yyyy-MM-dd").format(t);
        }
        String s = str(ts);
        return s.length() > 10 ? s.substring(0, 10) : s;
    }

    /** 字符串转整数，失败给默认值 */
    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }
}
