package com.seta.student;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学生端「小组管理」接口集合。
 *
 * <p>接口与静态页对照（student/ 目录）：</p>
 * <ul>
 *   <li>Group_list        → GET  /student/Group_list</li>
 *   <li>Group_showMyGroup → GET  /student/Group_showMyGroup</li>
 *   <li>Group_create      → POST /student/Group_create</li>
 *   <li>Group_join        → POST /student/Group_join</li>
 *   <li>Group_dropout     → POST /student/Group_dropout</li>
 * </ul>
 *
 * <p>小组关系模型：study_group(gid, clid, gname, teamleader_id) 记录
 * 小组与组长；attend(sid, clid, gid) 中 gid 标记组员归属 —— 建组/加入即更新 attend.gid，
 * 退出清空本人 attend.gid，组长退出则清空全组 attend.gid 并 delete 该 study_group 行。</p>
 *
 * <p>group / group_member / class_group 结构按固定属性顺序用
 * LinkedHashMap 构造（未赋值属性不出现在 JSON 中）。</p>
 *
 * <p><b>接口链路总览：</b>全部入口都是 static/student/Course_main.html 的「课程小组」折叠区
 * （页面从课程卡片 ?tid=&coid=&clid= 进入，clid 决定是哪个教学班）：</p>
 * <ul>
 *   <li>show_mygroup() 首次加载 → GET /student/Group_showMyGroup
 *       → {@link #showMyGroup(int, HttpSession)} → attend / study_group / attend+student_info+student
 *       → 「小组 JSON&&&组员数组」→ createMyGroupBlock() 渲染组员表</li>
 *   <li>「创建小组」弹窗（#modal-container-689251）确认 → POST /student/Group_create
 *       → {@link #groupCreate(int, String, HttpSession)} → insert study_group + update attend.gid</li>
 *   <li>已有小组卡片上的「加入小组」按钮 → POST /student/Group_join
 *       → {@link #groupJoin(int, int, HttpSession)} → update attend.gid</li>
 *   <li>本组卡片「退出小组」按钮 → POST /student/Group_dropout
 *       → {@link #groupDropout(int, int, HttpSession)} → update attend.gid / delete study_group</li>
 *   <li>show_mygroup() 末尾必调 show_grouplist() → GET /student/Group_list
 *       → {@link #groupList(int, HttpSession)} → study_group + student_info/student + attend
 *       → 小组数组 JSON → singleGroupListString() 渲染可加入小组卡片</li>
 * </ul>
 * <p>写操作成功后前端统一 alert 并重新调用 show_mygroup() 刷新；失败仅 alert 失败提示。</p>
 */
@RestController
public class GroupController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public GroupController(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new RuntimeException("JSON 序列化失败", e);
        }
    }

    private Integer sid(HttpSession session) {
        Object o = session.getAttribute("userID");
        return o == null ? null : ((Number) o).intValue();
    }

    // ==================================================================
    // Group_list —— 某教学班全部小组列表（含组长姓名/学号、组员人数）
    // 请求：GET clid；输出：group 数组 JSON
    // ==================================================================
    // 链路：static/student/Course_main.html 的 show_grouplist()（被 show_mygroup() 末尾调用）GET clid
    //       功能：列出本教学班全部小组，附组长姓名/学号与组员人数，供学生挑选加入
    //       去向：study_group（各组）+ student_info natural join student（组长）+ attend（人数）
    //       权限：session.userID 非空；返回 JSON 数组，无小组时 fail_no_group
    @GetMapping(value = "/student/Group_list", produces = "text/plain;charset=UTF-8")
    public String groupList(@RequestParam("clid") int clid, HttpSession session) {
        if (sid(session) == null) {
            return "fail_no_user";
        }
        // select * from study_group where clid = $clid
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from study_group where clid = ?", clid);
        if (rows.isEmpty()) {
            return "fail_no_group";
        }

        List<Map<String, Object>> arr = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            int teamleaderId = ((Number) row.get("teamleader_id")).intValue();
            // select * from student_info natural join student where sid = $teamleader_id
            List<Map<String, Object>> leaders = jdbc.queryForList(
                    "select * from student_info natural join student where sid = ?", teamleaderId);
            if (leaders.isEmpty()) {
                return "fail_no_student";
            }
            // group 类属性顺序：gid, clid, gname, teamleader_id, leader_username, leader_name, count
            // （natural join 行的索引[1]=name、[7]=username）
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("gid", row.get("gid"));
            group.put("clid", row.get("clid"));
            group.put("gname", row.get("gname"));
            group.put("teamleader_id", teamleaderId);
            group.put("leader_username", leaders.get(0).get("username"));
            group.put("leader_name", leaders.get(0).get("name"));
            // 组员人数 = attend 中 gid 匹配的行数
            List<Map<String, Object>> members = jdbc.queryForList(
                    "select * from attend where gid = ?", row.get("gid"));
            group.put("count", members.size());
            arr.add(group);
        }
        return json(arr);
    }

    // ==================================================================
    // Group_showMyGroup —— 我的小组信息 + 全体组员明细
    // 请求：GET clid；输出：group JSON + "&&&" + group_member 数组 JSON
    // ==================================================================
    // 链路：static/student/Course_main.html 的 show_mygroup()（页面加载及每次建组/加入/退出后重调）GET clid
    //       功能：查「我在本班的小组」及全部组员明细，组长标记 type=leader
    //       去向：attend（我的 gid）→ study_group（组名/组长）→ attend+student_info+student（组员）
    //       权限：session.userID 非空；未选课 fail_select_error、未加入小组 fail_no_group（页面改为显示「创建小组」卡片）
    @GetMapping(value = "/student/Group_showMyGroup", produces = "text/plain;charset=UTF-8")
    public String showMyGroup(@RequestParam("clid") int clid, HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }

        // select * from attend where sid = $sid and clid = $clid
        List<Map<String, Object>> attends = jdbc.queryForList(
                "select * from attend where sid = ? and clid = ?", sid, clid);
        if (attends.isEmpty()) {
            return "fail_select_error";
        }
        Object gid = attends.get(0).get("gid"); // attend 第 3 列（索引[2]）
        if (gid == null) {
            return "fail_no_group";
        }

        // select * from study_group where gid = $gid
        List<Map<String, Object>> groups = jdbc.queryForList(
                "select * from study_group where gid = ?", gid);
        if (groups.isEmpty()) {
            return "fail_no_group";
        }
        Map<String, Object> rowGroup = groups.get(0);
        // group 类仅赋值 gid/clid/gname（teamleader_id 等未赋值，不出现在 JSON 中）
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("gid", rowGroup.get("gid"));
        group.put("clid", rowGroup.get("clid"));
        group.put("gname", rowGroup.get("gname"));
        int teamleaderId = ((Number) rowGroup.get("teamleader_id")).intValue();

        // select * from attend where gid = $gid —— 遍历组员
        List<Map<String, Object>> members = jdbc.queryForList(
                "select * from attend where gid = ?", gid);
        List<Map<String, Object>> arr = new ArrayList<>();
        for (Map<String, Object> m : members) {
            int memberSid = ((Number) m.get("sid")).intValue();
            // student_info natural join student（行内索引[1]name/[2]gender/[3]phone/
            // [4]email/[5]college/[6]major/[7]username）
            List<Map<String, Object>> students = jdbc.queryForList(
                    "select * from student_info natural join student where sid = ?", memberSid);
            if (students.isEmpty()) {
                return "fail_no_student";
            }
            Map<String, Object> s = students.get(0);
            // group_member 类属性顺序：sid, username, type, name, gender, phone, email, college, major
            Map<String, Object> gm = new LinkedHashMap<>();
            gm.put("sid", memberSid);
            gm.put("username", s.get("username"));
            gm.put("type", memberSid == teamleaderId ? "leader" : "member");
            gm.put("name", s.get("name"));
            gm.put("gender", s.get("gender"));
            gm.put("phone", s.get("phone"));
            gm.put("email", s.get("email"));
            gm.put("college", s.get("college"));
            gm.put("major", s.get("major"));
            arr.add(gm);
        }
        return json(group) + "&&&" + json(arr);
    }

    // ==================================================================
    // Group_create —— 建组：当前学生成为组长，attend.gid 指向新组
    // 请求：POST clid, gname
    // 业务规则：gname 非空 → 本人须已选课且未加入任何组(fail_sid_repeat) →
    //          本人在该班未建过组(fail_group_repeat) → insert study_group →
    //          回查 gid → update attend set gid
    // ==================================================================
    // 链路：static/student/Course_main.html「创建小组」弹窗（#groupNameInput）→ create_group() POST clid+gname
    //       功能：当前学生建组并成为组长，把本人 attend.gid 指向新组
    //       去向：attend 查选课/入组状态 → study_group 防重复 → insert → 回查 gid → update attend.gid
    //       权限：session.userID；失败 fail_no_gname/fail_sid_repeat/fail_group_repeat → alert「创建小组失败！」
    @PostMapping(value = "/student/Group_create", produces = "text/plain;charset=UTF-8")
    public String groupCreate(@RequestParam("clid") int clid, @RequestParam("gname") String gname,
                              HttpSession session) {
        Integer teamleaderId = sid(session);
        if (teamleaderId == null) {
            return "fail_no_user";
        }
        if (gname == null || gname.isEmpty()) {
            return "fail_no_gname";
        }

        // select gid from attend where clid = $clid and sid = $teamleader_id
        List<Map<String, Object>> attends = jdbc.queryForList(
                "select gid from attend where clid = ? and sid = ?", clid, teamleaderId);
        if (attends.isEmpty()) {
            return "fail_select_error";
        }
        if (attends.get(0).get("gid") != null) {
            return "fail_sid_repeat";
        }

        // select gid from study_group where clid = $clid and teamleader_id = $teamleader_id
        String groupSql = "select gid from study_group where clid = ? and teamleader_id = ?";
        List<Map<String, Object>> groups = jdbc.queryForList(groupSql, clid, teamleaderId);
        if (!groups.isEmpty()) {
            return "fail_group_repeat";
        }

        // insert into study_group(clid, gname, teamleader_id) values($clid, '$gname', $teamleader_id)
        jdbc.update("insert into study_group(clid, gname, teamleader_id) values(?, ?, ?)",
                clid, gname, teamleaderId);

        // 回查新组 gid（重新执行上面同一条 select）
        groups = jdbc.queryForList(groupSql, clid, teamleaderId);
        Object gid = groups.get(0).get("gid");

        // update attend set gid = $gid where sid = $teamleader_id and clid = $clid
        jdbc.update("update attend set gid = ? where sid = ? and clid = ?", gid, teamleaderId, clid);
        return "success";
    }

    // ==================================================================
    // Group_join —— 加入小组：attend.gid 指向所选组
    // 请求：POST gid, clid
    // 业务规则：系统须存在小组(fail_no_group，全表查询) → 本人须已选课
    //          (fail_select_error) → 未加入任何组(fail_group_repeat) →
    //          update attend set gid（不校验 gid 是否属于本班）
    // ==================================================================
    // 链路：static/student/Course_main.html 可加入小组卡片上的「加入小组」按钮 → join_group(gid) POST gid+clid
    //       功能：把本人 attend.gid 指向所选小组（未校验该 gid 是否属于本班）
    //       去向：select study_group（系统须已有小组）→ select attend（须已选课且未入组）→ update attend.gid
    //       权限：session.userID 非空；失败码 fail_no_group/fail_select_error/fail_group_repeat → 页面 alert「加入小组失败！」
    @PostMapping(value = "/student/Group_join", produces = "text/plain;charset=UTF-8")
    public String groupJoin(@RequestParam("gid") int gid, @RequestParam("clid") int clid,
                            HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }

        // select gid from study_group（无 where 的全表查询）
        List<Map<String, Object>> anyGroup = jdbc.queryForList("select gid from study_group");
        if (anyGroup.isEmpty()) {
            return "fail_no_group";
        }

        // select * from attend where clid = $clid and sid = $sid
        List<Map<String, Object>> attends = jdbc.queryForList(
                "select * from attend where clid = ? and sid = ?", clid, sid);
        if (attends.isEmpty()) {
            return "fail_select_error";
        }
        if (attends.get(0).get("gid") != null) { // attend 第 3 列（索引[2]）
            return "fail_group_repeat";
        }

        // update attend set gid = $gid where clid = $clid and sid = $sid
        jdbc.update("update attend set gid = ? where clid = ? and sid = ?", gid, clid, sid);
        return "success";
    }

    // ==================================================================
    // Group_dropout —— 退出小组
    // 请求：POST gid, clid
    // 业务规则：组须存在(fail_no_group) → 按 study_group.teamleader_id 判断组长/组员 →
    //   组员：仅 update 自己 attend.gid = null；
    //   组长：清空全组所有成员 attend.gid，并 delete 该 study_group 行（解散）。
    // ==================================================================
    // 链路：static/student/Course_main.html 本组卡片「退出小组」按钮 → drop_group() POST gid+clid
    //       功能：组员退出（清本人 attend.gid）；组长退出即解散小组（清全组 gid 并删除该组记录）
    //       去向：select study_group（判断组长）→ select attend（取全组成员）→ update attend.gid（/ delete study_group）
    //       权限：session.userID 非空；失败 alert「退出小组失败！」，成功 alert 后 show_mygroup() 刷新
    @PostMapping(value = "/student/Group_dropout", produces = "text/plain;charset=UTF-8")
    public String groupDropout(@RequestParam("gid") int gid, @RequestParam("clid") int clid,
                               HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }

        // select * from study_group where gid = $gid
        List<Map<String, Object>> groups = jdbc.queryForList(
                "select * from study_group where gid = ?", gid);
        if (groups.isEmpty()) {
            return "fail_no_group";
        }
        int teamleaderId = ((Number) groups.get(0).get("teamleader_id")).intValue();
        String type = (teamleaderId == sid) ? "leader" : "member";

        // select * from attend where gid = $gid —— 取全组成员 sid 列表
        List<Map<String, Object>> attends = jdbc.queryForList(
                "select * from attend where gid = ?", gid);
        if (attends.isEmpty()) {
            return "fail_no_attend";
        }
        List<Object> memberSids = new ArrayList<>();
        for (Map<String, Object> a : attends) {
            memberSids.add(a.get("sid")); // attend 第 1 列（索引[0]）
        }

        if ("member".equals(type)) {
            // update attend set gid = null where clid = $clid and sid = $sid
            jdbc.update("update attend set gid = null where clid = ? and sid = ?", clid, sid);
        } else {
            // 组长退出 = 解散：逐个清空组员 gid，再删除小组
            for (Object memberSid : memberSids) {
                jdbc.update("update attend set gid = null where clid = ? and sid = ?", clid, memberSid);
            }
            // delete from study_group where gid = $gid
            jdbc.update("delete from study_group where gid = ?", gid);
        }
        return "success";
    }
}
