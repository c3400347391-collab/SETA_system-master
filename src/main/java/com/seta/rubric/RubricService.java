package com.seta.rubric;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seta.teacher.TeacherAuth;
import com.seta.util.SetaUtil;

/**
 * 量规（Rubric）评分与能力画像的核心服务。
 *
 * <p>本类只负责数据访问与计算，权限校验统一放在控制器中，
 * 以便和教师模块的 <em>归属校验 → 权限位校验</em> 顺序保持一致。</p>
 *
 * <p>计算规则（与前端展示、文档说明保持一致）：</p>
 * <pre>
 *   分项得分率 rate_i = clamp(score_i, 0, max_i) / max_i
 *   加权得分率     = Σ(rate_i × weight_i) / Σ(weight_i)
 *   折算总分       = round(加权得分率 × total_score)
 * </pre>
 * <p>未评分的分项按 0 参与折算，因此教师端可以实时看到"当前预估总分"，
 * 只有全部分项都评分后才允许发布到 hw_result.score。</p>
 *
 * <p><b>接口链路总览（本类不暴露 URL，被两个控制器调用）：</b></p>
 * <ul>
 *   <li>RubricController#detail / #students / #scores → {@link #findRubric}、{@link #rubricId}、
 *       {@link #listItems}、{@link #listStudents}、{@link #resultScores}（static/teacher/rubric.html）</li>
 *   <li>RubricController#save / #delete → {@link #saveRubric}、{@link #deleteRubric}
 *       → 写 / 删 rubric + rubric_item</li>
 *   <li>RubricController#score / #publish → {@link #scoreResult}、{@link #publish}
 *       → 写 hw_score_item，发布时 UPDATE hw_result.score / ifcorrected = 1</li>
 *   <li>RubricController#analysis → {@link #analysis} → 统计 rubric_item 平均得分率、hw_result 成绩分布、
 *       attend+study_group 小组对比、同 clid 历次作业趋势</li>
 *   <li>StudentRubricController#detail → {@link #studentDetail} → static/student/Homework_result.html
 *       （homework/class/course/attend/hw_result/hw_score_item/rubric/rubric_item/study_group）</li>
 * </ul>
 */
@Component
public class RubricService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public RubricService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    // ==================================================================
    // 查询
    // ==================================================================

    /** 查询某次作业的量规；不存在返回 null */
    public Map<String, Object> findRubric(int hid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT rid, hid, name, total_score, description, "
                        + "DATE_FORMAT(updated_at,'%Y-%m-%d %H:%i:%s') AS updated_at "
                        + "FROM rubric WHERE hid = ?", hid);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // 被 RubricController#scores 与 saveRubric()/scoreResult() 内部调用：只取 rid，用于判断该作业是否已有量规
    public Integer rubricId(int hid) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT rid FROM rubric WHERE hid = ?", Integer.class, hid);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 量规分项（按 sort_no、item_id 排序），levels 已解析为 JSON 数组 */
    public List<Map<String, Object>> listItems(int rid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT item_id, name, max_score, weight, levels_json, sort_no "
                        + "FROM rubric_item WHERE rid = ? ORDER BY sort_no, item_id", rid);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            items.add(itemMap(row));
        }
        return items;
    }

    /** 某次作业的全部学生提交记录（含姓名、已评项数、预估总分） */
    public List<Map<String, Object>> listStudents(int hid, List<Map<String, Object>> items,
                                                  Map<String, Object> rubric) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT r.rid, r.sid, r.type, r.ifcorrected, r.score, r.comment, "
                        + "DATE_FORMAT(r.uploadtime,'%Y-%m-%d %H:%i:%s') AS uploadtime, "
                        + "si.name "
                        + "FROM hw_result r LEFT JOIN student_info si ON si.sid = r.sid "
                        + "WHERE r.hid = ? ORDER BY r.sid", hid);
        Map<Integer, Map<Integer, Map<String, Object>>> scored = scoresByHid(hid);
        List<Map<String, Object>> students = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            int rid = intOf(row.get("rid"));
            Map<Integer, Map<String, Object>> itemScores =
                    scored.getOrDefault(rid, new LinkedHashMap<>());
            Summary summary = summarize(items, rubric, itemScores);
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("rid", rid);
            o.put("sid", intOf(row.get("sid")));
            o.put("name", row.get("name") == null ? "" : row.get("name"));
            o.put("type", row.get("type"));
            o.put("checked", TeacherAuth.bitToInt(row.get("ifcorrected")));
            o.put("score", row.get("score"));
            o.put("comment", row.get("comment"));
            o.put("uploadtime", row.get("uploadtime"));
            o.put("scored", summary.scored);
            o.put("total_items", summary.totalItems);
            o.put("complete", summary.complete);
            o.put("computed", summary.computed);
            students.add(o);
        }
        return students;
    }

    /** 一条提交记录的分项得分（带量规项信息），供批改面板回显 */
    public Map<String, Object> resultScores(int rid) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rid", rid);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT hsi.item_id, hsi.score, hsi.level_label, hsi.comment "
                        + "FROM hw_score_item hsi WHERE hsi.rid = ?", rid);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("item_id", intOf(row.get("item_id")));
            o.put("score", row.get("score"));
            o.put("level_label", row.get("level_label"));
            o.put("comment", row.get("comment"));
            list.add(o);
        }
        out.put("items", list);
        List<Map<String, Object>> cres = jdbc.queryForList(
                "SELECT comment FROM hw_result WHERE rid = ?", rid);
        out.put("comment", cres.isEmpty() ? "" : cres.get(0).get("comment"));
        return out;
    }

    // ==================================================================
    // 保存量规
    // ==================================================================

    /**
     * 新建或更新一次作业的量规（一次作业最多一套量规）。
     *
     * @return 量规 rid
     */
    @Transactional
    public int saveRubric(int hid, Map<String, Object> obj, int uid) {
        String name = str(obj.get("name"));
        if (name == null || name.isBlank()) {
            TeacherAuth.response(601, "量规名称不能为空");
        }
        if (name.length() > 80) {
            TeacherAuth.response(601, "量规名称不能超过80个字符");
        }
        int totalScore = intOf(obj.get("total_score"));
        if (totalScore < 1 || totalScore > 1000) {
            TeacherAuth.response(601, "量规总分必须在1~1000之间");
        }
        String description = str(obj.get("description"));
        if (description != null && description.length() > 255) {
            TeacherAuth.response(601, "量规说明不能超过255个字符");
        }

        Object itemsObj = obj.get("items");
        if (!(itemsObj instanceof List<?>)) {
            TeacherAuth.response(601, "量规至少需要一个评分项");
        }
        List<?> rawItems = (List<?>) itemsObj;
        if (rawItems.isEmpty()) {
            TeacherAuth.response(601, "量规至少需要一个评分项");
        }
        if (rawItems.size() > 20) {
            TeacherAuth.response(601, "评分项最多20个");
        }

        Integer rid = rubricId(hid);
        Timestamp now = SetaUtil.now();
        if (rid == null) {
            jdbc.update("INSERT INTO rubric(hid, name, total_score, description, created_by, created_at, updated_at) "
                            + "VALUES(?, ?, ?, ?, ?, ?, ?)",
                    hid, name.trim(), totalScore, description == null ? "" : description, uid, now, now);
            rid = rubricId(hid);
        } else {
            jdbc.update("UPDATE rubric SET name = ?, total_score = ?, description = ?, updated_at = ? WHERE rid = ?",
                    name.trim(), totalScore, description == null ? "" : description, now, rid);
        }

        List<Integer> kept = new ArrayList<>();
        int sort = 0;
        for (Object o : rawItems) {
            if (!(o instanceof Map<?, ?>)) {
                TeacherAuth.response(601, "评分项格式不正确");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> item = (Map<String, Object>) o;
            String itemName = str(item.get("name"));
            if (itemName == null || itemName.isBlank()) {
                TeacherAuth.response(601, "第" + (sort + 1) + "个评分项名称不能为空");
            }
            if (itemName.length() > 80) {
                TeacherAuth.response(601, "评分项名称不能超过80个字符");
            }
            double max = dbl(item.get("max_score"));
            if (max <= 0 || max > 1000) {
                TeacherAuth.response(601, "评分项「" + itemName + "」满分必须大于0");
            }
            double weight = dbl(item.get("weight"));
            if (weight < 0 || weight > 1000) {
                TeacherAuth.response(601, "评分项「" + itemName + "」权重不正确");
            }
            if (weight == 0) {
                weight = 1;
            }
            String levelsJson = levelsJson(item.get("levels"));

            Integer itemId = item.get("item_id") == null ? null : intOf(item.get("item_id"));
            if (itemId != null) {
                Integer exists = null;
                List<Integer> rows = jdbc.queryForList(
                        "SELECT item_id FROM rubric_item WHERE item_id = ? AND rid = ?",
                        Integer.class, itemId, rid);
                if (!rows.isEmpty()) {
                    exists = rows.get(0);
                }
                if (exists == null) {
                    itemId = null;
                }
            }
            if (itemId == null) {
                jdbc.update("INSERT INTO rubric_item(rid, name, max_score, weight, levels_json, sort_no) "
                                + "VALUES(?, ?, ?, ?, ?, ?)",
                        rid, itemName.trim(), BigDecimal.valueOf(max), BigDecimal.valueOf(weight), levelsJson, sort);
                itemId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Integer.class);
            } else {
                jdbc.update("UPDATE rubric_item SET name = ?, max_score = ?, weight = ?, levels_json = ?, sort_no = ? "
                                + "WHERE item_id = ? AND rid = ?",
                        itemName.trim(), BigDecimal.valueOf(max), BigDecimal.valueOf(weight), levelsJson, sort,
                        itemId, rid);
            }
            if (itemId != null) {
                kept.add(itemId);
            }
            sort++;
        }

        // 删除被编辑掉的评分项（hw_score_item 通过外键级联清理）
        List<Integer> old = jdbc.queryForList(
                "SELECT item_id FROM rubric_item WHERE rid = ?", Integer.class, rid);
        for (Integer itemId : old) {
            if (!kept.contains(itemId)) {
                jdbc.update("DELETE FROM rubric_item WHERE item_id = ? AND rid = ?", itemId, rid);
            }
        }
        return rid;
    }

    // 被 RubricController#delete 调用：删 rubric（rubric_item / hw_score_item 由外键级联）
    @Transactional
    public void deleteRubric(int hid) {
        jdbc.update("DELETE FROM rubric WHERE hid = ?", hid);
    }

    // ==================================================================
    // 评分
    // ==================================================================

    /**
     * 保存一条提交记录的分项评分（只更新本次提交上送的评分项，未上送的保持不变）。
     */
    @Transactional
    public Map<String, Object> scoreResult(int rid, Map<String, Object> obj) {
        Integer hid = null;
        List<Map<String, Object>> hrows = jdbc.queryForList(
                "SELECT hid FROM hw_result WHERE rid = ?", rid);
        if (hrows.isEmpty()) {
            TeacherAuth.response(600, "提交记录不存在");
        }
        hid = intOf(hrows.get(0).get("hid"));
        Integer ridOfRubric = rubricId(hid);
        if (ridOfRubric == null) {
            TeacherAuth.response(600, "该作业尚未设置评分量规");
        }
        List<Map<String, Object>> items = listItems(ridOfRubric);
        Map<Integer, Map<String, Object>> itemById = new LinkedHashMap<>();
        for (Map<String, Object> item : items) {
            itemById.put(intOf(item.get("item_id")), item);
        }

        Object itemsObj = obj.get("items");
        if (itemsObj instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> raw)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> scoreItem = (Map<String, Object>) raw;
                Integer itemId = scoreItem.get("item_id") == null ? null : intOf(scoreItem.get("item_id"));
                Map<String, Object> item = itemById.get(itemId);
                if (item == null) {
                    TeacherAuth.response(602, "评分项不存在：" + itemId);
                }
                Object scoreObj = scoreItem.get("score");
                if (scoreObj == null || String.valueOf(scoreObj).isBlank()) {
                    continue;
                }
                double score = dbl(scoreObj);
                double max = dbl(item.get("max_score"));
                if (score < 0 || score > max) {
                    TeacherAuth.response(603, "「" + item.get("name") + "」得分必须在0~" + trimNum(max) + "之间");
                }
                String levelLabel = str(scoreItem.get("level_label"));
                String comment = str(scoreItem.get("comment"));
                if (comment != null && comment.length() > 200) {
                    comment = comment.substring(0, 200);
                }
                jdbc.update("INSERT INTO hw_score_item(rid, item_id, score, level_label, comment, updated_at) "
                                + "VALUES(?, ?, ?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE score = VALUES(score), "
                                + "level_label = VALUES(level_label), comment = VALUES(comment), "
                                + "updated_at = VALUES(updated_at)",
                        rid, itemId, BigDecimal.valueOf(score),
                        levelLabel == null ? "" : levelLabel,
                        comment == null ? "" : comment, SetaUtil.now());
            }
        }

        if (obj.containsKey("comment")) {
            String comment = str(obj.get("comment"));
            if (comment != null && comment.length() > 200) {
                comment = comment.substring(0, 200);
            }
            jdbc.update("UPDATE hw_result SET comment = ? WHERE rid = ?",
                    comment == null ? "" : comment, rid);
        }

        Map<Integer, Map<String, Object>> current = scoresOfResult(rid);
        Summary summary = summarize(items, findRubric(hid), current);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rid", rid);
        out.put("hid", hid);
        out.put("scored", summary.scored);
        out.put("total_items", summary.totalItems);
        out.put("complete", summary.complete);
        out.put("computed", summary.computed);
        out.put("total_score", summary.totalScore);
        return out;
    }

    /**
     * 将已完成评分的分项成绩折算后写回 hw_result（总分 + 已批改标记）。
     *
     * @return {published:[rid...], skipped:[{rid, reason}...]}
     */
    @Transactional
    public Map<String, Object> publish(int hid, List<Integer> rids, List<Map<String, Object>> items,
                                       Map<String, Object> rubric) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT rid FROM hw_result WHERE hid = ? ORDER BY rid", hid);
        Map<Integer, Map<Integer, Map<String, Object>>> itemScores = new LinkedHashMap<>();
        List<Map<String, Object>> allScores = jdbc.queryForList(
                "SELECT rid, item_id, score FROM hw_score_item WHERE rid IN "
                        + "(SELECT rid FROM hw_result WHERE hid = ?)", hid);
        for (Map<String, Object> row : allScores) {
            int rid = intOf(row.get("rid"));
            itemScores.computeIfAbsent(rid, k -> new LinkedHashMap<>())
                    .put(intOf(row.get("item_id")), row);
        }

        List<Integer> published = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            int rid = intOf(row.get("rid"));
            if (rids != null && !rids.isEmpty() && !rids.contains(rid)) {
                continue;
            }
            Summary summary = summarize(items, rubric,
                    itemScores.getOrDefault(rid, new LinkedHashMap<>()));
            if (!summary.complete) {
                Map<String, Object> skip = new LinkedHashMap<>();
                skip.put("rid", rid);
                skip.put("reason", "评分未完成（" + summary.scored + "/" + summary.totalItems + "）");
                skipped.add(skip);
                continue;
            }
            jdbc.update("UPDATE hw_result SET score = ?, ifcorrected = 1 WHERE rid = ? AND hid = ?",
                    summary.computed, rid, hid);
            published.add(rid);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("published", published);
        out.put("skipped", skipped);
        return out;
    }

    // ==================================================================
    // 统计分析
    // ==================================================================

    // 被 RubricController#analysis 调用：无量规返回空 Map（控制器转成 has_rubric=false）；
    // 有量规时返回 items（各维度平均得分率）、weak（最低三项）、distribution（五档人数）、
    // groups（按 attend.gid + study_group.gname 聚合）、trend（同 clid 历次平均得分率）、overall
    public Map<String, Object> analysis(int hid) {
        Map<String, Object> rubric = findRubric(hid);
        Map<String, Object> out = new LinkedHashMap<>();
        if (rubric == null) {
            return out;
        }
        int rid = intOf(rubric.get("rid"));
        List<Map<String, Object>> items = listItems(rid);
        Map<Integer, Map<Integer, Map<String, Object>>> scores = scoresByHid(hid);

        List<Map<String, Object>> resultRows = jdbc.queryForList(
                "SELECT rid, sid, ifcorrected, score FROM hw_result WHERE hid = ?", hid);
        List<Map<String, Object>> itemStats = new ArrayList<>();
        for (Map<String, Object> item : items) {
            int itemId = intOf(item.get("item_id"));
            double max = dbl(item.get("max_score"));
            double sum = 0;
            int cnt = 0;
            for (Map<Integer, Map<String, Object>> perRid : scores.values()) {
                Map<String, Object> sc = perRid.get(itemId);
                if (sc != null && sc.get("score") != null) {
                    sum += dbl(sc.get("score"));
                    cnt++;
                }
            }
            double avgScore = cnt == 0 ? 0 : sum / cnt;
            double avgRate = cnt == 0 || max == 0 ? 0 : avgScore / max * 100;
            Map<String, Object> stat = new LinkedHashMap<>();
            stat.put("item_id", itemId);
            stat.put("name", item.get("name"));
            stat.put("max_score", item.get("max_score"));
            stat.put("weight", item.get("weight"));
            stat.put("avg_score", round2(avgScore));
            stat.put("avg_rate", round2(avgRate));
            stat.put("scored_count", cnt);
            itemStats.add(stat);
        }

        // 薄弱项：平均得分率最低的三个评分项
        List<Map<String, Object>> weak = new ArrayList<>(itemStats);
        weak.sort((a, b) -> Double.compare(dbl(a.get("avg_rate")), dbl(b.get("avg_rate"))));
        List<Map<String, Object>> weakTop = new ArrayList<>();
        for (int i = 0; i < Math.min(3, weak.size()); i++) {
            weakTop.add(weak.get(i));
        }

        // 成绩分布（只统计已发布成绩）
        int[] buckets = new int[5];
        String[] labels = {"0-59", "60-69", "70-79", "80-89", "90-100"};
        int graded = 0;
        double scoreSum = 0;
        for (Map<String, Object> row : resultRows) {
            if (TeacherAuth.bitToInt(row.get("ifcorrected")) != 1) {
                continue;
            }
            int score = intOf(row.get("score"));
            graded++;
            scoreSum += score;
            int idx;
            if (score < 60) {
                idx = 0;
            } else if (score < 70) {
                idx = 1;
            } else if (score < 80) {
                idx = 2;
            } else if (score < 90) {
                idx = 3;
            } else {
                idx = 4;
            }
            buckets[idx]++;
        }
        List<Map<String, Object>> distribution = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("label", labels[i]);
            b.put("count", buckets[i]);
            distribution.add(b);
        }

        // 小组对比
        List<Map<String, Object>> groupRows = jdbc.queryForList(
                "SELECT r.rid, a.gid, sg.gname FROM hw_result r "
                        + "LEFT JOIN attend a ON a.sid = r.sid AND a.clid = "
                        + "(SELECT clid FROM homework WHERE hid = ?) "
                        + "LEFT JOIN study_group sg ON sg.gid = a.gid WHERE r.hid = ?", hid, hid);
        Map<String, Object> groupAgg = new LinkedHashMap<>();
        for (Map<String, Object> row : groupRows) {
            int r = intOf(row.get("rid"));
            Map<Integer, Map<String, Object>> per = scores.getOrDefault(r, new LinkedHashMap<>());
            Summary summary = summarize(items, rubric, per);
            if (!summary.complete) {
                continue;
            }
            Object gidObj = row.get("gid");
            String key = gidObj == null ? "0" : String.valueOf(gidObj);
            @SuppressWarnings("unchecked")
            Map<String, Object> agg = (Map<String, Object>) groupAgg.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("gid", gidObj);
                m.put("gname", row.get("gname") == null ? "未分组" : row.get("gname"));
                m.put("sum", 0.0);
                m.put("count", 0);
                return m;
            });
            agg.put("sum", dbl(agg.get("sum")) + summary.computed);
            agg.put("count", intOf(agg.get("count")) + 1);
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        for (Object v : groupAgg.values()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> agg = (Map<String, Object>) v;
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("gid", agg.get("gid"));
            g.put("gname", agg.get("gname"));
            g.put("count", agg.get("count"));
            int cnt = intOf(agg.get("count"));
            g.put("avg_score", cnt == 0 ? 0 : round2(dbl(agg.get("sum")) / cnt));
            groups.add(g);
        }

        // 历次作业趋势（同一教学班内已发布成绩的作业）
        Integer clid = null;
        List<Map<String, Object>> hrows = jdbc.queryForList(
                "SELECT clid FROM homework WHERE hid = ?", hid);
        if (!hrows.isEmpty()) {
            clid = intOf(hrows.get(0).get("clid"));
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        if (clid != null) {
            List<Map<String, Object>> trows = jdbc.queryForList(
                    "SELECT h.hid, h.name, ru.total_score, AVG(r.score) AS avg_score, COUNT(*) AS cnt, "
                            + "DATE_FORMAT(h.end_t,'%Y-%m-%d') AS d "
                            + "FROM homework h JOIN rubric ru ON ru.hid = h.hid "
                            + "JOIN hw_result r ON r.hid = h.hid AND r.ifcorrected = 1 "
                            + "WHERE h.clid = ? GROUP BY h.hid, h.name, ru.total_score, h.end_t "
                            + "ORDER BY h.end_t, h.hid", clid);
            for (Map<String, Object> row : trows) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("hid", row.get("hid"));
                t.put("name", row.get("name"));
                t.put("date", row.get("d"));
                t.put("avg_score", round2(dbl(row.get("avg_score"))));
                t.put("count", row.get("cnt"));
                double total = dbl(row.get("total_score"));
                t.put("avg_rate", total == 0 ? 0 : round2(dbl(row.get("avg_score")) / total * 100));
                trend.add(t);
            }
        }

        Map<String, Object> overall = new LinkedHashMap<>();
        overall.put("total_students", resultRows.size());
        overall.put("graded_students", graded);
        overall.put("avg_score", graded == 0 ? 0 : round2(scoreSum / graded));
        overall.put("total_score", rubric.get("total_score"));

        out.put("rubric", rubric);
        out.put("items", itemStats);
        out.put("weak", weakTop);
        out.put("distribution", distribution);
        out.put("groups", groups);
        out.put("trend", trend);
        out.put("overall", overall);
        return out;
    }

    // ==================================================================
    // 学生端
    // ==================================================================

    // 被 StudentRubricController#detail 调用：作业不存在返回 null；否则组装
    // homework/in_class/rubric/result/shared/items/radar/scored_items/total_items/trend/summary
    // 小组作业（homework.type='G'）找不到本人提交时，回退取 study_group.teamleader_id 的提交并置 shared=true
    public Map<String, Object> studentDetail(int hid, int sid) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> hrows = jdbc.queryForList(
                "SELECT h.hid, h.clid, h.type, h.name, h.score_face, h.score_weight, "
                        + "c.coid, co.coname FROM homework h "
                        + "JOIN class c ON c.clid = h.clid JOIN course co ON co.coid = c.coid "
                        + "WHERE h.hid = ?", hid);
        if (hrows.isEmpty()) {
            return null;
        }
        Map<String, Object> homework = hrows.get(0);
        int clid = intOf(homework.get("clid"));
        out.put("homework", homework);

        List<Map<String, Object>> attend = jdbc.queryForList(
                "SELECT clid FROM attend WHERE sid = ? AND clid = ?", sid, clid);
        out.put("in_class", !attend.isEmpty());

        Map<String, Object> rubric = findRubric(hid);
        out.put("rubric", rubric);
        if (rubric == null) {
            return out;
        }
        int rid = intOf(rubric.get("rid"));
        List<Map<String, Object>> items = listItems(rid);

        // 本人提交记录；小组作业允许查看组长提交的那一份
        Map<String, Object> result = null;
        boolean shared = false;
        List<Map<String, Object>> rrows = jdbc.queryForList(
                "SELECT r.rid, r.sid, r.type, r.score, r.comment, r.ifcorrected, "
                        + "DATE_FORMAT(r.uploadtime,'%Y-%m-%d %H:%i:%s') AS uploadtime "
                        + "FROM hw_result r WHERE r.hid = ? AND r.sid = ?", hid, sid);
        if (!rrows.isEmpty()) {
            result = rrows.get(0);
        } else if ("G".equalsIgnoreCase(str(homework.get("type")))) {
            List<Map<String, Object>> grows = jdbc.queryForList(
                    "SELECT r.rid, r.sid, r.type, r.score, r.comment, r.ifcorrected, "
                            + "DATE_FORMAT(r.uploadtime,'%Y-%m-%d %H:%i:%s') AS uploadtime "
                            + "FROM hw_result r WHERE r.hid = ? AND r.sid = ("
                            + "SELECT sg.teamleader_id FROM attend a JOIN study_group sg ON sg.gid = a.gid "
                            + "WHERE a.sid = ? AND a.clid = ?) ", hid, sid, clid);
            if (!grows.isEmpty()) {
                result = grows.get(0);
                shared = true;
            }
        }
        out.put("result", result);
        out.put("shared", shared);
        int effectiveSid = result == null ? sid : intOf(result.get("sid"));

        Map<Integer, Map<String, Object>> scores = result == null
                ? new LinkedHashMap<>()
                : scoresOfResult(intOf(result.get("rid")));

        // 班级各评分项平均得分率（用于雷达图对比）
        List<Map<String, Object>> avgRows = jdbc.queryForList(
                "SELECT hsi.item_id, AVG(hsi.score / ri.max_score) AS avg_rate "
                        + "FROM hw_score_item hsi "
                        + "JOIN rubric_item ri ON ri.item_id = hsi.item_id "
                        + "JOIN hw_result r ON r.rid = hsi.rid "
                        + "WHERE r.hid = ? GROUP BY hsi.item_id", hid);
        Map<Integer, Double> classAvg = new LinkedHashMap<>();
        for (Map<String, Object> row : avgRows) {
            classAvg.put(intOf(row.get("item_id")), dbl(row.get("avg_rate")) * 100);
        }

        List<Map<String, Object>> itemViews = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Double> myValues = new ArrayList<>();
        List<Double> classValues = new ArrayList<>();
        double earned = 0;
        int scoredCount = 0;
        for (Map<String, Object> item : items) {
            int itemId = intOf(item.get("item_id"));
            double max = dbl(item.get("max_score"));
            Map<String, Object> sc = scores.get(itemId);
            boolean has = sc != null && sc.get("score") != null;
            double score = has ? dbl(sc.get("score")) : 0;
            String levelLabel = has ? str(sc.get("level_label")) : null;
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("item_id", itemId);
            view.put("name", item.get("name"));
            view.put("max_score", item.get("max_score"));
            view.put("weight", item.get("weight"));
            view.put("score", has ? round2(score) : null);
            view.put("level_label", levelLabel);
            view.put("level_desc", levelDesc(item.get("levels"), levelLabel));
            view.put("comment", has ? sc.get("comment") : "");
            view.put("rate", has && max > 0 ? round2(score / max * 100) : null);
            itemViews.add(view);
            labels.add(str(item.get("name")));
            myValues.add(has && max > 0 ? round2(score / max * 100) : 0.0);
            classValues.add(round2(classAvg.getOrDefault(itemId, 0.0)));
            if (has) {
                scoredCount++;
                earned += score;
            }
        }
        out.put("items", itemViews);
        out.put("radar", Map.of("labels", labels, "mine", myValues, "class_avg", classValues));
        out.put("scored_items", scoredCount);
        out.put("total_items", items.size());

        List<Map<String, Object>> trend = new ArrayList<>();
        List<Map<String, Object>> trows = jdbc.queryForList(
                "SELECT h.hid, h.name, ru.total_score, r.score, DATE_FORMAT(h.end_t,'%Y-%m-%d') AS d "
                        + "FROM hw_result r JOIN homework h ON h.hid = r.hid "
                        + "JOIN rubric ru ON ru.hid = h.hid "
                        + "WHERE h.clid = ? AND r.sid = ? AND r.ifcorrected = 1 "
                        + "ORDER BY h.end_t, h.hid", clid, effectiveSid);
        for (Map<String, Object> row : trows) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("hid", row.get("hid"));
            t.put("name", row.get("name"));
            t.put("date", row.get("d"));
            t.put("score", row.get("score"));
            double total = dbl(row.get("total_score"));
            t.put("rate", total == 0 ? 0 : round2(dbl(row.get("score")) / total * 100));
            trend.add(t);
        }
        out.put("trend", trend);
        boolean published = result != null && TeacherAuth.bitToInt(result.get("ifcorrected")) == 1;
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_score", rubric.get("total_score"));
        summary.put("earned", published ? result.get("score") : round2(earned));
        summary.put("published", published);
        summary.put("complete", items.size() > 0 && scoredCount == items.size());
        summary.put("rate", published && dbl(rubric.get("total_score")) > 0
                ? round2(dbl(result.get("score")) / dbl(rubric.get("total_score")) * 100)
                : (items.isEmpty() ? 0 : round2(earned / dbl(rubric.get("total_score")) * 100)));
        out.put("summary", summary);
        return out;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    // 被 listStudents()/analysis() 调用：一次查出该作业下所有 hw_score_item，按 rid → item_id 建索引
    private Map<Integer, Map<Integer, Map<String, Object>>> scoresByHid(int hid) {
        Map<Integer, Map<Integer, Map<String, Object>>> map = new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT hsi.rid, hsi.item_id, hsi.score, hsi.level_label, hsi.comment "
                        + "FROM hw_score_item hsi "
                        + "JOIN rubric_item ri ON ri.item_id = hsi.item_id "
                        + "JOIN rubric ru ON ru.rid = ri.rid WHERE ru.hid = ?", hid);
        for (Map<String, Object> row : rows) {
            map.computeIfAbsent(intOf(row.get("rid")), k -> new LinkedHashMap<>())
                    .put(intOf(row.get("item_id")), row);
        }
        return map;
    }

    // 被 scoreResult()/studentDetail() 调用：读单条提交的 hw_score_item，按 item_id 建索引
    private Map<Integer, Map<String, Object>> scoresOfResult(int rid) {
        Map<Integer, Map<String, Object>> map = new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT item_id, score, level_label, comment FROM hw_score_item WHERE rid = ?", rid);
        for (Map<String, Object> row : rows) {
            map.put(intOf(row.get("item_id")), row);
        }
        return map;
    }

    // 被 listStudents()/scoreResult()/publish()/analysis()/studentDetail() 调用：核心折算
    // rate = Σ(clamp(score,0,max)/max × weight) / Σweight，computed = round(rate × rubric.total_score)；
    // 同时返回已评项数、总项数与是否完整（complete 决定能否发布到 hw_result）
    private Summary summarize(List<Map<String, Object>> items, Map<String, Object> rubric,
                              Map<Integer, Map<String, Object>> scores) {
        double sumWeight = 0;
        double rateSum = 0;
        int scored = 0;
        for (Map<String, Object> item : items) {
            int itemId = intOf(item.get("item_id"));
            double max = dbl(item.get("max_score"));
            double weight = dbl(item.get("weight"));
            if (weight <= 0) {
                weight = 1;
            }
            sumWeight += weight;
            Map<String, Object> sc = scores.get(itemId);
            if (sc != null && sc.get("score") != null) {
                scored++;
                double score = Math.max(0, Math.min(max, dbl(sc.get("score"))));
                rateSum += (max == 0 ? 0 : score / max) * weight;
            }
        }
        int totalScore = rubric == null ? 100 : intOf(rubric.get("total_score"));
        double rate = sumWeight == 0 ? 0 : rateSum / sumWeight;
        int computed = (int) Math.round(rate * totalScore);
        return new Summary(scored, items.size(), scored == items.size(),
                computed, totalScore, rate * totalScore);
    }

    // 被 listItems() 调用：把 rubric_item 行转成前端结构，levels_json 解析成 levels 数组
    private Map<String, Object> itemMap(Map<String, Object> row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("item_id", intOf(row.get("item_id")));
        m.put("name", row.get("name"));
        m.put("max_score", row.get("max_score") == null ? 0 : row.get("max_score"));
        m.put("weight", row.get("weight") == null ? 1 : row.get("weight"));
        m.put("levels", parseLevels((String) row.get("levels_json")));
        m.put("sort_no", intOf(row.get("sort_no")));
        return m;
    }

    // 被 saveRubric() 调用：把前端传来的 levels（数组或 JSON 字符串）规范化后存入 rubric_item.levels_json，
    // 格式非法时抛 601「评分档位格式不正确」
    private String levelsJson(Object levels) {
        if (levels == null) {
            return "[]";
        }
        try {
            if (levels instanceof String s) {
                List<Map<String, Object>> parsed = mapper.readValue(
                        s, new TypeReference<List<Map<String, Object>>>() {
                        });
                return mapper.writeValueAsString(parsed);
            }
            return mapper.writeValueAsString(levels);
        } catch (Exception e) {
            TeacherAuth.response(601, "评分档位格式不正确");
            return "[]";
        }
    }

    private List<Map<String, Object>> parseLevels(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return mapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    // 被 studentDetail() 调用：按档位名（level_label）反查档位说明，供学生端显示扣分依据
    private String levelDesc(Object levels, String label) {
        if (label == null || label.isBlank() || !(levels instanceof List<?> list)) {
            return "";
        }
        for (Object o : list) {
            if (o instanceof Map<?, ?> m && label.equals(String.valueOf(m.get("label")))) {
                Object desc = m.get("desc");
                return desc == null ? "" : String.valueOf(desc);
            }
        }
        return "";
    }

    private static String trimNum(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static int intOf(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return (int) Double.parseDouble(String.valueOf(v).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static double dbl(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static final class Summary {
        final int scored;
        final int totalItems;
        final boolean complete;
        final int computed;
        final int totalScore;
        final double earned;

        Summary(int scored, int totalItems, boolean complete, int computed, int totalScore, double earned) {
            this.scored = scored;
            this.totalItems = totalItems;
            this.complete = complete;
            this.computed = computed;
            this.totalScore = totalScore;
            this.earned = earned;
        }
    }
}
