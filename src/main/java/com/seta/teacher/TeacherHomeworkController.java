package com.seta.teacher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.seta.util.SetaUtil;
import com.seta.util.UploadDir;

import jakarta.servlet.http.HttpSession;

/**
 * 作业布置/管理接口：
 * <ul>
 *   <li>publish → POST /teacher/homework/publish（布置作业 + 生成题目 XML）</li>
 *   <li>modify  → POST /teacher/homework/modify（修改作业 + 重新生成题目 XML）</li>
 *   <li>delete  → POST /teacher/homework/delete（删除作业）</li>
 *   <li>list    → POST /teacher/homework/list（班级作业列表 + timetype）</li>
 *   <li>detail  → POST /teacher/homework/detail（作业详情：DB 信息 + 题目 XML）</li>
 * </ul>
 *
 * <p>权限：教师直接按归属校验；助教按需校验 ta_permission 位
 * （publish→p_hw_deliver，modify/delete→p_hw_modify）。</p>
 *
 * <p>题目 XML：生成 32 位随机 url，题目写成
 * upload/hw_t/{url}.XML，结构见 {@link HwXmlUtil}（与学生端/批改端解析严格一致）。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/teacher/class.html?clid=（作业卡片、删除按钮）
 *       → POST /teacher/homework/list / delete → {@link #list()} / {@link #delete()}
 *       → homework 表；list 返回 body.info[{hid,type,name,end_t,hard_ddl,begin_t,score_face,
 *       score_weight,finish_number,timetype}] → 作业卡片（timetype 决定状态色）</li>
 *   <li>static/teacher/homework.html?clid=&type=publish|edit&hid=（“提交作业/更新作业”）
 *       → POST /teacher/homework/publish / modify → {@link #publish()} / {@link #modify()}
 *       → 写 homework + upload/hw_t/{url}.XML → 返回 {"code":0,"msg":"ok","body":""}，
 *       JS 弹“成功发布/成功修改！”后跳 class.html?clid=</li>
 *   <li>static/teacher/homework.html（编辑回填）、static/teacher/check.html 与 check2.html
 *       （get_homework_info）→ POST /teacher/homework/detail → {@link #detail()}
 *       → homework + 题目 XML → body{type,name,...,homework[]}</li>
 *   <li>static/js/rubric-teacher.js 的“选择作业”下拉 → POST /teacher/homework/list 取本班作业</li>
 * </ul>
 */
@RestController
public class TeacherHomeworkController {

    private final JdbcTemplate jdbc;
    private final UploadDir uploadDir;

    public TeacherHomeworkController(JdbcTemplate jdbc, UploadDir uploadDir) {
        this.jdbc = jdbc;
        this.uploadDir = uploadDir;
    }

    // ================= homework/publish =================
    // 入参：{clid, type, name, end_t, hard_ddl, begin_t, score_face, score_weight, homework:[...]}
    // 链路：static/teacher/homework.html?clid=&type=publish（“提交作业”按钮 submit_problem）
    //       → POST /teacher/homework/publish，教师校验班级归属（4）/助教先验 p_hw_deliver（2）再验班级（7）
    //       → 离线作业先校验并写 upload/hw_t/{url}.XML，再 INSERT homework（punish_weight=0、hid 自增）
    //       → 返回 ok；前端 alert("成功发布！") 后 location 到 class.html?clid=
    @PostMapping(value = "/teacher/homework/publish", produces = "application/json;charset=UTF-8")
    public Map<String, Object> publish(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> obj = TeacherAuth.readJson(raw, 411,
                "clid", "type", "name", "end_t", "hard_ddl", "begin_t",
                "score_face", "score_weight", "homework");
        // finish_number=0、hid=0（仅内部使用），url 为 32 位随机串，score_weight 转 double
        String url = SetaUtil.randomKey(32);
        obj.put("url", url);

        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherInClass(jdbc, uid, TeacherAuth.toInt(obj.get("clid")));
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_deliver");
            TeacherAuth.TAInClass(jdbc, uid, TeacherAuth.toInt(obj.get("clid")));
        }

        saveHomeworkXml(obj, "F", "G", 300);

        // INSERT INTO homework(...) VALUES(?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, NULL)（punish_weight=0，hid 自增）
        try {
            jdbc.update("INSERT INTO homework(clid, type, name, end_t, hard_ddl, begin_t, punish_weight, "
                            + "score_face, score_weight, finish_number, url, hid) VALUES(?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, NULL)",
                    TeacherAuth.toInt(obj.get("clid")),
                    TeacherAuth.toStr(obj.get("type")),
                    TeacherAuth.toStr(obj.get("name")),
                    TeacherAuth.toStr(obj.get("end_t")),
                    TeacherAuth.toStr(obj.get("hard_ddl")),
                    TeacherAuth.toStr(obj.get("begin_t")),
                    TeacherAuth.toInt(obj.get("score_face")),
                    toDouble(obj.get("score_weight")),
                    0,
                    url);
        } catch (DataAccessException e) {
            TeacherAuth.response(521, "数据库操作错误");
        }
        return TeacherAuth.ok();
    }

    // ================= homework/modify =================
    // 入参：{hid, type, name, end_t, hard_ddl, begin_t, score_face, score_weight, homework:[...]}
    // 链路：static/teacher/homework.html?clid=&type=edit&hid=（“更新作业”按钮 submit_problem）
    //       → POST /teacher/homework/modify，教师校验作业归属（13）/助教 p_hw_modify（2）+ 归属（14）
    //       → 生成新 url 重写 upload/hw_t/{url}.XML（只校验离线 F，码 301），UPDATE homework 并换 url
    //       → 返回 ok；前端 alert("成功修改！") 后 location 到 class.html?clid=
    @PostMapping(value = "/teacher/homework/modify", produces = "application/json;charset=UTF-8")
    public Map<String, Object> modify(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> obj = TeacherAuth.readJson(raw, 411,
                "type", "name", "end_t", "hard_ddl", "begin_t",
                "score_face", "score_weight", "homework", "hid");
        Integer hid = TeacherAuth.toInt(obj.get("hid"));
        // url 为 32 位随机串——重新生成新题目 XML 文件名
        String url = SetaUtil.randomKey(32);
        obj.put("url", url);

        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_modify");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        // 注意：modify 只校验 "F"（无 G 分支），码 301
        saveHomeworkXml(obj, "F", null, 301);

        // punish_weight / finish_number 在表结构中为 NOT NULL，显式传 null 在
        // MySQL 严格模式下会直接报错（修改作业永远失败）。这里不再覆盖这两列，保留原值。
        try {
            jdbc.update("UPDATE homework SET type = ?, name = ?, end_t = ?, hard_ddl = ?, begin_t = ?, "
                            + "score_face = ?, score_weight = ?, url = ? WHERE hid = ?",
                    TeacherAuth.toStr(obj.get("type")),
                    TeacherAuth.toStr(obj.get("name")),
                    TeacherAuth.toStr(obj.get("end_t")),
                    TeacherAuth.toStr(obj.get("hard_ddl")),
                    TeacherAuth.toStr(obj.get("begin_t")),
                    TeacherAuth.toInt(obj.get("score_face")),
                    toDouble(obj.get("score_weight")),
                    url,
                    hid);
        } catch (DataAccessException e) {
            TeacherAuth.response(523, "数据库操作错误");
        }
        return TeacherAuth.ok();
    }

    // ================= homework/delete =================
    // 入参：{"hid": 15}
    // 链路：static/teacher/class.html?clid= 作业卡片“删除作业”（delete_homework 的 confirm 确认框）
    //       → POST /teacher/homework/delete，教师归属校验（13）/助教 p_hw_modify（2）+ 归属（14）
    //       → DELETE FROM homework WHERE hid（不级联删 hw_result、upload/hw_t XML 与学生提交文件）
    //       → 返回 ok → 前端重新拉 list 刷新作业列表
    @PostMapping(value = "/teacher/homework/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        Integer hid = TeacherAuth.toInt(obj.get("hid"));

        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_modify");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        try {
            jdbc.update("DELETE FROM homework WHERE hid = ?", hid);
        } catch (DataAccessException e) {
            TeacherAuth.response(520, "数据库操作错误");
        }
        return TeacherAuth.ok();
    }

    // ================= homework/list =================
    // 入参：{"clid": 1} → body {info: [{hid,type,name,end_t,hard_ddl,begin_t,score_face,score_weight,finish_number,timetype}]}
    // 链路：static/teacher/class.html?clid=（get_show_homework）、static/js/rubric-teacher.js（选作业下拉）
    //       → POST /teacher/homework/list，班级归属校验（教师 4 / 助教 7）
    //       → 查 homework 全部作业并按当前时间算 timetype（0 未开始/1 进行中/2 补交期/3 已截止）
    //       → 返回 JSON body.info[{hid,type,name,end_t,hard_ddl,begin_t,...,timetype}] → 作业卡片
    @PostMapping(value = "/teacher/homework/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> list(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "clid");
        Integer clid = TeacherAuth.toInt(obj.get("clid"));

        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherInClass(jdbc, uid, clid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.TAInClass(jdbc, uid, clid);
        }

        // 当前时间格式化为 yyyy-MM-dd HH:mm:ss 字符串，与 datetime 字符串按字典序比较；
        // datetime 列经 DATE_FORMAT 输出同格式字符串，JSON 值格式一致
        String nowtime = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(SetaUtil.now());

        List<Map<String, Object>> info = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT hid, type, name, "
                            + "DATE_FORMAT(end_t,'%Y-%m-%d %H:%i:%s') AS end_t, "
                            + "DATE_FORMAT(hard_ddl,'%Y-%m-%d %H:%i:%s') AS hard_ddl, "
                            + "DATE_FORMAT(begin_t,'%Y-%m-%d %H:%i:%s') AS begin_t, "
                            + "score_face, score_weight, finish_number FROM homework WHERE clid = ?", clid);
            for (Map<String, Object> row : rows) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("hid", row.get("hid"));
                o.put("type", row.get("type"));
                o.put("name", row.get("name"));
                String begin = str(row.get("begin_t"));
                String end = str(row.get("end_t"));
                String hard = str(row.get("hard_ddl"));
                o.put("end_t", end);
                o.put("hard_ddl", hard);
                o.put("begin_t", begin);
                o.put("score_face", row.get("score_face"));
                o.put("score_weight", row.get("score_weight"));
                o.put("finish_number", row.get("finish_number"));
                // timetype：now<begin→0 未开始；now<end→1 进行中；now<hard_ddl→2 补交期；否则 3
                int timetype;
                if (nowtime.compareTo(begin) < 0) {
                    timetype = 0;
                } else if (nowtime.compareTo(end) < 0) {
                    timetype = 1;
                } else if (nowtime.compareTo(hard) < 0) {
                    timetype = 2;
                } else {
                    timetype = 3;
                }
                o.put("timetype", timetype);
                info.add(o);
            }
        } catch (DataAccessException e) {
            TeacherAuth.response(522, "数据库查询错误");
        }

        Map<String, Object> roughData = new LinkedHashMap<>();
        roughData.put("info", info);
        return SetaUtil.json("code", 0, "msg", "ok", "body", roughData);
    }

    // ================= homework/detail =================
    // 入参：{"hid": 15} → body {type,name,end_t,hard_ddl,begin_t,score_face,score_weight,finish_number,homework[...]}
    // 链路：static/teacher/homework.html?type=edit（get_show_homework 回填）、static/teacher/check.html
    //       与 check2.html（get_homework_info 判断在线/离线按钮）→ POST /teacher/homework/detail
    //       → 作业归属校验后查 homework，再解析 upload/hw_t/{url}.XML 的 question 节点
    //       → 返回 body{type,name,end_t,hard_ddl,begin_t,score_face,score_weight,finish_number,homework[]}
    @PostMapping(value = "/teacher/homework/detail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> detail(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        Integer hid = TeacherAuth.toInt(obj.get("hid"));

        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        String hurl;
        Map<String, Object> detailData = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT type, name, "
                            + "DATE_FORMAT(end_t,'%Y-%m-%d %H:%i:%s') AS end_t, "
                            + "DATE_FORMAT(hard_ddl,'%Y-%m-%d %H:%i:%s') AS hard_ddl, "
                            + "DATE_FORMAT(begin_t,'%Y-%m-%d %H:%i:%s') AS begin_t, "
                            + "score_face, score_weight, finish_number, url FROM homework WHERE hid = ?", hid);
            if (rows.isEmpty()) {
                hurl = null;
            } else {
                Map<String, Object> row = rows.get(0);
                detailData.put("type", row.get("type"));
                detailData.put("name", row.get("name"));
                detailData.put("end_t", row.get("end_t"));
                detailData.put("hard_ddl", row.get("hard_ddl"));
                detailData.put("begin_t", row.get("begin_t"));
                detailData.put("score_face", row.get("score_face"));
                detailData.put("score_weight", row.get("score_weight"));
                detailData.put("finish_number", row.get("finish_number"));
                hurl = str(row.get("url"));
            }
        } catch (DataAccessException e) {
            TeacherAuth.response(519, "数据库查询错误");
            return null;
        }

        // 解析题目 XML（upload/hw_t/{url}.XML）
        try {
            org.w3c.dom.Document doc = HwXmlUtil.load(uploadDir.resolve("hw_t").resolve(hurl + ".XML"));
            List<Map<String, Object>> homework = new ArrayList<>();
            for (org.w3c.dom.Element question : HwXmlUtil.children(doc.getDocumentElement(), "question")) {
                Map<String, Object> o = new LinkedHashMap<>();
                String type = question.getAttribute("type");
                o.put("qid", question.getAttribute("qid"));
                o.put("score", question.getAttribute("score"));
                o.put("type", type);
                o.put("name", HwXmlUtil.childText(question, "name"));
                o.put("describe", HwXmlUtil.childText(question, "describe"));
                if ("0".equals(type)) {
                    for (org.w3c.dom.Element choice : HwXmlUtil.children(question, "choice")) {
                        o.put("choice" + choice.getAttribute("cid"), choice.getTextContent());
                    }
                }
                if ("0".equals(type) || "1".equals(type)) {
                    o.put("answer", HwXmlUtil.childText(question, "answer"));
                }
                homework.add(o);
            }
            detailData.put("homework", homework);
        } catch (Exception e) {
            TeacherAuth.response(601, "XML读取错误");
        }

        return SetaUtil.json("code", 0, "msg", "ok", "body", detailData);
    }

    // ---------------- 公共辅助 ----------------

    // 被 publish()/modify() 调用：离线作业（F，publish 还含 G）先校验单题且题型为 4，
    // 再落地 upload/hw_t/{url}.XML；校验失败码 errCode（300 发布 / 301 修改），写文件失败码 601。
    /**
     * 生成题目 XML（publish/modify 共用）。
     * 离线/小组作业校验：type 为 F（modify 仅 F；publish 为 F 或 G）时
     * homework 必须恰好 1 题且题型为 4，否则 response(code, "离线作业数据格式错误")。
     */
    @SuppressWarnings("unchecked")
    private void saveHomeworkXml(Map<String, Object> obj, String checkTypeA, String checkTypeB, int errCode) {
        String type = TeacherAuth.toStr(obj.get("type"));
        List<Object> questions = (List<Object>) obj.get("homework");
        boolean matched = checkTypeB != null
                ? (type.equalsIgnoreCase(checkTypeA) || type.equalsIgnoreCase(checkTypeB))
                : type.equalsIgnoreCase(checkTypeA);
        if (matched) {
            boolean bad = questions.size() != 1
                    || !"4".equals(TeacherAuth.toStr(((Map<String, Object>) questions.get(0)).get("type")));
            if (bad) {
                TeacherAuth.response(errCode, "离线作业数据格式错误");
            }
        }
        try {
            HwXmlUtil.saveHomeworkXml(uploadDir.resolve("hw_t"), TeacherAuth.toStr(obj.get("url")), questions);
        } catch (Exception e) {
            TeacherAuth.response(601, "XML读取错误");
        }
    }

    private static double toDouble(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
