package com.seta.rubric;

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

import com.seta.teacher.TeacherAuth;
import com.seta.util.SetaUtil;

import jakarta.servlet.http.HttpSession;

/**
 * 量规化作业评价（教师/助教端）—— 本项目的增量创新模块。
 *
 * <p>与老系统"只给一个总分"不同，本模块把作业评价拆成
 * <b>量规（评分维度 + 档位说明 + 权重）</b>，逐项打分后自动折算总分，
 * 并在此基础上提供分项统计、薄弱项识别、小组对比与历次趋势。</p>
 *
 * <p>端点（新增，不影响任何既有端点）：</p>
 * <ul>
 *   <li>GET  /rubric/teacher/detail?hid=     量规 + 分项 + 作业信息</li>
 *   <li>POST /rubric/teacher/save            新建/更新量规（教师或 p_hw_modify 助教）</li>
 *   <li>POST /rubric/teacher/delete          删除量规</li>
 *   <li>GET  /rubric/teacher/students?hid=   学生提交列表 + 评分进度</li>
 *   <li>GET  /rubric/teacher/scores?rid=     单条提交的分项得分回显</li>
 *   <li>POST /rubric/teacher/score           保存分项评分并返回折算总分</li>
 *   <li>POST /rubric/teacher/publish         将折算总分写回 hw_result</li>
 *   <li>GET  /rubric/teacher/analysis?hid=   分项统计 / 分布 / 小组 / 趋势</li>
 * </ul>
 *
 * <p>权限顺序与原教师模块一致：登录 → 作业归属 → 助教权限位。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/teacher/rubric.html 进入 → static/js/rubric-teacher.js 的 loadDetail()（选定 课程→教学班→作业）
 *       → GET /rubric/teacher/detail → {@link #detail} → homework/class/course + hw_result 计数
 *       → {homework, rubric, items, stats{result_count, graded_count, item_count}} → 渲染量规编辑表</li>
 *   <li>「保存量规」按钮 → POST /rubric/teacher/save → {@link #save} → RubricService#saveRubric
 *       → 写 rubric + rubric_item → {rid, rubric, items}</li>
 *   <li>「删除量规」按钮 → POST /rubric/teacher/delete → {@link #delete} → RubricService#deleteRubric → body 空串</li>
 *   <li>实评分页签 → GET /rubric/teacher/students → {@link #students} → RubricService#listStudents
 *       → {homework, rubric, items, students[{rid,sid,name,type,checked,score,uploadtime,scored,total_items,complete,computed}]}</li>
 *   <li>学生行「批改」→ GET /rubric/teacher/scores → {@link #scores} → RubricService#resultScores
 *       → {rid, comment, rubric, items（量规项）, scores（已存分项）}</li>
 *   <li>「保存评分」/「保存并发布」→ POST /rubric/teacher/score → {@link #score} → RubricService#scoreResult
 *       → 写 hw_score_item（+ hw_result.comment）→ {rid, hid, scored, total_items, complete, computed, total_score}</li>
 *   <li>「全部发布成绩」/「保存并发布该生成绩」→ POST /rubric/teacher/publish → {@link #publish}
 *       → RubricService#publish → UPDATE hw_result.score / ifcorrected → {published[], skipped[{rid,reason}]}</li>
 *   <li>「数据分析」页签 → GET /rubric/teacher/analysis → {@link #analysis} → RubricService#analysis
 *       → {has_rubric, homework, rubric, items, weak, distribution, groups, trend, overall}</li>
 *   <li>数据表：homework、class、course、hw_result、rubric、rubric_item、hw_score_item、attend、study_group</li>
 * </ul>
 */
@RestController
public class RubricController {

    private final JdbcTemplate jdbc;
    private final RubricService service;

    public RubricController(JdbcTemplate jdbc, RubricService service) {
        this.jdbc = jdbc;
        this.service = service;
    }

    // ==================== detail ====================

    // 链路：static/teacher/rubric.html 选定作业 → static/js/rubric-teacher.js 的 loadDetail() → GET /rubric/teacher/detail
    //       → 本方法：requireAccess(登录 → 作业归属 → 助教批改/修改权限) → 查 homework JOIN class JOIN course
    //       → 读 rubric / rubric_item，并统计 hw_result 的提交数与已批改数
    //       → 返回 {homework, rubric, items, stats{result_count, graded_count, item_count}} → 填充量规编辑表与作业信息行
    @GetMapping(value = "/rubric/teacher/detail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> detail(@RequestParam(value = "hid", required = false) Integer hid,
                                      HttpSession session) {
        if (hid == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        requireAccess(session, hid, false);
        Map<String, Object> homework = homework(hid);
        if (homework == null) {
            TeacherAuth.response(600, "作业不存在");
        }

        Map<String, Object> rubric = service.findRubric(hid);
        List<Map<String, Object>> items = new ArrayList<>();
        if (rubric != null) {
            items = service.listItems(intOf(rubric.get("rid")));
        }

        List<Map<String, Object>> resultRows = jdbc.queryForList(
                "SELECT rid, ifcorrected FROM hw_result WHERE hid = ?", hid);
        int graded = 0;
        for (Map<String, Object> row : resultRows) {
            if (TeacherAuth.bitToInt(row.get("ifcorrected")) == 1) {
                graded++;
            }
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("result_count", resultRows.size());
        stats.put("graded_count", graded);
        stats.put("item_count", items.size());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("homework", homework);
        body.put("rubric", rubric);
        body.put("items", items);
        body.put("stats", stats);
        return ok(body);
    }

    // ==================== save / delete ====================

    // 链路：static/teacher/rubric.html「保存量规」按钮 → static/js/rubric-teacher.js 的 saveRubric() → POST /rubric/teacher/save
    //       → 本方法：requireAccess(design=true，助教需 p_hw_modify) → RubricService#saveRubric 写 rubric + rubric_item
    //       → 返回 {rid, rubric, items}（items 为落库后的分项，含 item_id）→ 前端重绘评分项并刷新学生表
    @PostMapping(value = "/rubric/teacher/save", produces = "application/json;charset=UTF-8")
    public Map<String, Object> save(@RequestBody(required = false) String raw, HttpSession session) {
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid", "name", "total_score", "items");
        int hid = TeacherAuth.toInt(obj.get("hid"));
        int uid = requireAccess(session, hid, true);
        int rid = service.saveRubric(hid, obj, uid);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rid", rid);
        body.put("rubric", service.findRubric(hid));
        body.put("items", service.listItems(rid));
        return ok(body);
    }

    // 链路：static/teacher/rubric.html「删除量规」按钮（confirm 后）→ static/js/rubric-teacher.js 的 deleteRubric()
    //       → POST /rubric/teacher/delete → 本方法：requireAccess(design=true) → RubricService#deleteRubric 删 rubric
    //       → 返回 body 空串；rubric_item / hw_score_item 由外键级联清理，前端随后 loadDetail() 重置为草稿
    @PostMapping(value = "/rubric/teacher/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody(required = false) String raw, HttpSession session) {
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        int hid = TeacherAuth.toInt(obj.get("hid"));
        requireAccess(session, hid, true);
        service.deleteRubric(hid);
        return ok("");
    }

    // ==================== grading ====================

    // 链路：static/teacher/rubric.html「逐项评分」页签（或「刷新」）→ static/js/rubric-teacher.js 的 loadStudents()
    //       → GET /rubric/teacher/students → 本方法：requireAccess → 读 homework + rubric + hw_result LEFT JOIN student_info
    //       → 逐条提交汇总已评项数与折算分（RubricService#listStudents）→ {homework, rubric, items, students[]}
    //       → 渲染 #studentRows：学号/姓名/类型/提交时间/进度/折算总分/状态/批改按钮
    @GetMapping(value = "/rubric/teacher/students", produces = "application/json;charset=UTF-8")
    public Map<String, Object> students(@RequestParam(value = "hid", required = false) Integer hid,
                                        HttpSession session) {
        if (hid == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        requireAccess(session, hid, false);
        Map<String, Object> homework = homework(hid);
        if (homework == null) {
            TeacherAuth.response(600, "作业不存在");
        }
        Map<String, Object> rubric = service.findRubric(hid);
        List<Map<String, Object>> items = rubric == null
                ? new ArrayList<>() : service.listItems(intOf(rubric.get("rid")));
        List<Map<String, Object>> students = rubric == null
                ? new ArrayList<>() : service.listStudents(hid, items, rubric);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("homework", homework);
        body.put("rubric", rubric);
        body.put("items", items);
        body.put("students", students);
        return ok(body);
    }

    // 链路：static/js/rubric-teacher.js 的 openGrade(rid)（学生行「批改」）→ GET /rubric/teacher/scores
    //       → 本方法：由 rid 反查 hid → requireAccess → RubricService#resultScores 读 hw_score_item + hw_result.comment
    //       → 返回 {rid, comment, rubric, items（量规分项定义）, scores（该提交已保存的分项分）} → 渲染 #gradeRows 批改面板
    @GetMapping(value = "/rubric/teacher/scores", produces = "application/json;charset=UTF-8")
    public Map<String, Object> scores(@RequestParam(value = "rid", required = false) Integer rid,
                                      HttpSession session) {
        if (rid == null) {
            TeacherAuth.response(1, "缺少参数：rid");
        }
        int hid = hidOfResult(rid);
        if (hid <= 0) {
            TeacherAuth.response(600, "提交记录不存在");
        }
        requireAccess(session, hid, false);
        Map<String, Object> result = service.resultScores(rid);
        Object scoreItems = result.get("items");
        Integer rubricId = service.rubricId(hid);
        result.put("rubric", service.findRubric(hid));
        result.put("items", rubricId == null ? new ArrayList<>() : service.listItems(rubricId));
        result.put("scores", scoreItems);
        return ok(result);
    }

    // 链路：static/teacher/rubric.html「保存评分」/「保存并发布该生成绩」→ static/js/rubric-teacher.js 的 saveScore(publish)
    //       → POST /rubric/teacher/score → 本方法：由 rid 反查 hid → requireAccess → RubricService#scoreResult
    //       → 逐项 upsert hw_score_item（超满分/负分返回 603），可顺带更新 hw_result.comment
    //       → 返回 {rid, hid, scored, total_items, complete, computed, total_score} → 前端提示已评项数与折算总分
    @PostMapping(value = "/rubric/teacher/score", produces = "application/json;charset=UTF-8")
    public Map<String, Object> score(@RequestBody(required = false) String raw, HttpSession session) {
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "rid");
        int rid = TeacherAuth.toInt(obj.get("rid"));
        int hid = hidOfResult(rid);
        if (hid <= 0) {
            TeacherAuth.response(600, "提交记录不存在");
        }
        requireAccess(session, hid, false);
        return ok(service.scoreResult(rid, obj));
    }

    // 链路：「全部发布成绩」（publishAll）或「保存并发布该生成绩」（saveScore(true)，带 rids:[rid]）
    //       → POST /rubric/teacher/publish → 本方法：requireAccess → 取量规与分项 → RubricService#publish
    //       → 对评分完整（complete）的提交 UPDATE hw_result SET score=折算分, ifcorrected=1
    //       → 返回 {published[], skipped[{rid, reason}]} → 前端 alert 发布/跳过份数并刷新学生表
    @PostMapping(value = "/rubric/teacher/publish", produces = "application/json;charset=UTF-8")
    public Map<String, Object> publish(@RequestBody(required = false) String raw, HttpSession session) {
        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        int hid = TeacherAuth.toInt(obj.get("hid"));
        requireAccess(session, hid, false);
        Map<String, Object> rubric = service.findRubric(hid);
        if (rubric == null) {
            TeacherAuth.response(600, "该作业尚未设置评分量规");
        }
        List<Map<String, Object>> items = service.listItems(intOf(rubric.get("rid")));
        List<Integer> rids = new ArrayList<>();
        Object ridsObj = obj.get("rids");
        if (ridsObj instanceof List<?> list) {
            for (Object o : list) {
                rids.add(TeacherAuth.toInt(o));
            }
        }
        return ok(service.publish(hid, rids, items, rubric));
    }

    // ==================== analysis ====================

    // 链路：static/teacher/rubric.html「数据分析」页签（shown.bs.tab）或「刷新」→ static/js/rubric-teacher.js 的 loadAnalysis()
    //       → GET /rubric/teacher/analysis → 本方法：requireAccess → RubricService#analysis
    //       → 统计 rubric_item 平均得分率、成绩分布、小组对比、同教学班历次趋势（均取已发布成绩）
    //       → 返回 {has_rubric, homework, rubric, items, weak, distribution, groups, trend, overall}；无量规时只返回 has_rubric=false
    @GetMapping(value = "/rubric/teacher/analysis", produces = "application/json;charset=UTF-8")
    public Map<String, Object> analysis(@RequestParam(value = "hid", required = false) Integer hid,
                                        HttpSession session) {
        if (hid == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        requireAccess(session, hid, false);
        Map<String, Object> body = service.analysis(hid);
        if (body.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("has_rubric", false);
            return ok(empty);
        }
        body.put("has_rubric", true);
        body.put("homework", homework(hid));
        return ok(body);
    }

    // ==================== 内部工具 ====================

    /** 登录 → 作业归属 → 助教权限位；返回当前用户 id */
    private int requireAccess(HttpSession session, int hid, boolean design) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            if (design) {
                TeacherAuth.needPermission(jdbc, session, "p_hw_modify");
            } else if (TeacherAuth.getPermission(jdbc, uid, "p_hw_review") == 0
                    && TeacherAuth.getPermission(jdbc, uid, "p_hw_modify") == 0) {
                // 查看/评分：拥有批改或修改任一权限即可，避免因权限位组合导致页面打不开
                TeacherAuth.response(2, "助教没有此操作的权限");
            }
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }
        return uid;
    }

    // 被 detail()/students()/analysis() 调用：查 homework JOIN class JOIN course，取
    // hid/clid/type/name/score_face/score_weight/coid/coname；作业不存在返回 null（上层转 600「作业不存在」）
    private Map<String, Object> homework(int hid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT h.hid, h.clid, h.type, h.name, h.score_face, h.score_weight, "
                        + "c.coid, co.coname FROM homework h "
                        + "JOIN class c ON c.clid = h.clid JOIN course co ON co.coid = c.coid "
                        + "WHERE h.hid = ?", hid);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // 被 scores()/score() 调用：由 hw_result.rid 反查 hid，查不到返回 -1（上层转 600「提交记录不存在」）
    private int hidOfResult(int rid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT hid FROM hw_result WHERE rid = ?", rid);
        return rows.isEmpty() ? -1 : TeacherAuth.toInt(rows.get(0).get("hid"));
    }

    private static Map<String, Object> ok(Object body) {
        return SetaUtil.json("code", 0, "msg", "ok", "body", body);
    }

    private static int intOf(Object v) {
        return v == null ? 0 : ((Number) v).intValue();
    }
}
