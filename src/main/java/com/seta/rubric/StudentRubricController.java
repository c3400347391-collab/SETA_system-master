package com.seta.rubric;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.seta.util.SetaUtil;

import jakarta.servlet.http.HttpSession;

/**
 * 量规化作业评价（学生端）。
 *
 * <p>学生查看已发布的作业评价时，除总分/评语外，还能看到：</p>
 * <ul>
 *   <li>每个评分维度的得分、档位与扣分说明；</li>
 *   <li>个人 vs 班级平均的雷达图数据；</li>
 *   <li>同一教学班历次作业的得分率趋势。</li>
 * </ul>
 *
 * <p>端点：GET /rubric/student/detail?hid=</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/student/Course_Homework_detail.html 的「查看评分量规与能力画像」按钮
 *       → static/student/Homework_result.html?hid=（页面入口，见 static/js/rubric-student.js 的 apiGet()）
 *       → GET /rubric/student/detail → {@link #detail} → RubricService#studentDetail</li>
 *   <li>数据表：homework、class、course、attend（判断是否本班）、hw_result（本人或组长提交）、
 *       hw_score_item（分项得分）、rubric、rubric_item、study_group（小组作业找组长）</li>
 *   <li>返回 body：{homework, in_class, rubric, result, shared, items[], radar{labels,mine,class_avg},
 *       scored_items, total_items, trend[], summary{total_score,earned,published,complete,rate}}
 *       → 页面渲染总分卡、分项表、能力雷达图与历次得分率趋势</li>
 *   <li>错误码：410 未登录学生、1 缺 hid、600 作业不存在、606 不在该教学班</li>
 * </ul>
 */
@RestController
public class StudentRubricController {

    private static final int CODE_NO_LOGIN = 410;
    private static final int CODE_NO_HOMEWORK = 600;
    private static final int CODE_NOT_IN_CLASS = 606;

    private final JdbcTemplate jdbc;
    private final RubricService service;

    public StudentRubricController(JdbcTemplate jdbc, RubricService service) {
        this.jdbc = jdbc;
        this.service = service;
    }

    // 链路：static/student/Homework_result.html?hid= 载入 → static/js/rubric-student.js 的 apiGet('/rubric/student/detail')
    //       → 本方法：校验 session userID/userType=student（410）与 hid（1）→ RubricService#studentDetail
    //       → 不在该教学班（attend 无记录）返回 606 → 否则返回 homework/result/items/radar/trend/summary
    //       → 页面渲染总分卡、分项得分表（含档位说明）、能力雷达图与历次得分率趋势
    @GetMapping(value = "/rubric/student/detail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> detail(@RequestParam(value = "hid", required = false) Integer hid,
                                      HttpSession session) {
        if (session.getAttribute("userID") == null
                || !"student".equals(String.valueOf(session.getAttribute("userType")))) {
            return fail(CODE_NO_LOGIN, "没有登录的学生");
        }
        if (hid == null) {
            return fail(1, "缺少参数：hid");
        }
        int sid = com.seta.util.SetaUtil.sessionInt(session.getAttribute("userID"));
        if (sid <= 0) {
            return fail(410, "没有登录的学生");
        };
        Map<String, Object> body = service.studentDetail(hid, sid);
        if (body == null) {
            return fail(CODE_NO_HOMEWORK, "作业不存在");
        }
        Object inClass = body.get("in_class");
        if (!Boolean.TRUE.equals(inClass)) {
            return fail(CODE_NOT_IN_CLASS, "您不在该教学班中，无法查看");
        }
        return SetaUtil.json("code", 0, "msg", "ok", "body", body);
    }

    private static Map<String, Object> fail(int code, String msg) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", code);
        out.put("msg", msg);
        out.put("body", "");
        return out;
    }
}
