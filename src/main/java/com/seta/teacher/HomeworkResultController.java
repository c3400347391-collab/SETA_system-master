package com.seta.teacher;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.seta.util.SetaUtil;
import com.seta.util.UploadDir;

import jakarta.servlet.http.HttpSession;

/**
 * 作业批改接口：
 * <ul>
 *   <li>list        → POST /teacher/homework/result/list（批改列表，含小组作业组名）</li>
 *   <li>checkAnswer → POST /teacher/homework/result/checkAnswer（批改打分：离线直接入库；在线逐题写回答案 XML 并汇总）</li>
 *   <li>viewAnswer  → POST /teacher/homework/result/viewAnswer（查看学生答案：题目 XML + 学生答案 XML 合并）</li>
 *   <li>download    → GET  /teacher/homework/result/download（学生文件打包 zip 下载）</li>
 *   <li>downloadCSV → GET  /teacher/homework/result/downloadCSV（成绩模板 CSV，GB2312 编码）</li>
 *   <li>exportCSV   → POST /teacher/homework/result/exportCSV（上传 CSV 导入成绩）</li>
 * </ul>
 *
 * <p>权限：教师按归属校验；助教一律校验 p_hw_review 权限位。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/teacher/check.html?hid=（class.html“批改作业”window.open 进入）、内容基本相同的
 *       check2.html → POST /teacher/homework/result/list → {@link #list()}
 *       → hw_result / student_info（小组作业再查 attend / study_group）
 *       → body.info[{rid,sid,checked,type,uploadtime,score,comment,name[,gname,gid]}] → 提交记录表</li>
 *   <li>同页表格“批改”→ POST /teacher/homework/result/viewAnswer → {@link #viewAnswer()}
 *       → homework + upload/hw_t/{hurl}.XML（在线作业再合并 upload/hw_stu/{rurl}）
 *       → body{score,ifchecked,comment,homework[]} → 批改弹窗逐题表单</li>
 *   <li>同页批改弹窗“提交”→ POST /teacher/homework/result/checkAnswer → {@link #checkAnswer()}
 *       → UPDATE hw_result；在线作业回写 upload/hw_stu 每题 score</li>
 *   <li>同页“下载所有/未批改/单份”→ GET /teacher/homework/result/download → {@link #download()}
 *       → upload/hw_stu 文件打包 → download.zip</li>
 *   <li>同页“下载学生成绩模板”→ GET /teacher/homework/result/downloadCSV → {@link #downloadCSV()}
 *       → attend+homework+student_info → GB2312 的 template.csv</li>
 *   <li>同页“批量导入成绩”→ POST /teacher/homework/result/exportCSV → {@link #exportCSV()}
 *       → upload/csv 暂存后逐行 UPDATE hw_result，最后删除临时文件</li>
 * </ul>
 */
@RestController
public class HomeworkResultController {

    private final JdbcTemplate jdbc;
    private final UploadDir uploadDir;

    public HomeworkResultController(JdbcTemplate jdbc, UploadDir uploadDir) {
        this.jdbc = jdbc;
        this.uploadDir = uploadDir;
    }

    // ================= result/list =================
    // 入参：{"hid": 15} → body {info: [{rid,sid,checked,type,uploadtime,score,comment,name[,gname,gid]}]}
    // 链路：static/teacher/check.html?hid=（get_show_results）、check2.html 同函数
    //       → POST /teacher/homework/result/list，作业归属校验；助教先验 p_hw_review（2）
    //       → 查 hw_result + student_info；type=G 时再查 attend/study_group
    //       → 返回 JSON body.info[{rid,sid,checked,type,uploadtime,score,comment,name[,gname,gid]}]
    @PostMapping(value = "/teacher/homework/result/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> list(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> obj = TeacherAuth.readJson(raw, 411, "hid");
        Integer hid = TeacherAuth.toInt(obj.get("hid"));

        // 权限（注意：TA 分支先 getTidFromTA 再 needPermission("p_hw_review")）
        boolean isTeacher = TeacherAuth.hasLogin(session, "teacher");
        if (isTeacher) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        // 作业类型与小组查询准备：
        // hw_type=="G" 时准备 attend/study_group 查询；POST 参数中无 clid（前端只传 hid），
        // 此时 clid 为 null → 小组查询无结果 → teamleader 为空 → 306
        Integer clid = obj.get("clid") == null ? null : TeacherAuth.toInt(obj.get("clid"));
        boolean groupQueries = false;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT type FROM homework WHERE hid = ?", hid);
            if (!rows.isEmpty() && "G".equalsIgnoreCase(str(rows.get(0).get("type")))) {
                groupQueries = true;
            }
        } catch (DataAccessException e) {
            TeacherAuth.response(529, "数据库查询错误");
        }

        List<Map<String, Object>> info = new ArrayList<>();
        try {
            String stuName = null;   // 查询无行时保留上次值
            Integer gid = null;
            String gname = null;
            Integer teamleader = null;

            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT rid, sid, ifcorrected, type, "
                            + "DATE_FORMAT(uploadtime,'%Y-%m-%d %H:%i:%s') AS uploadtime, score, comment "
                            + "FROM hw_result WHERE hid = ?", hid);
            for (Map<String, Object> row : rows) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("rid", row.get("rid"));
                Integer sid = TeacherAuth.toInt(row.get("sid"));
                o.put("sid", sid);
                o.put("checked", row.get("ifcorrected"));
                String type = str(row.get("type"));
                o.put("type", type);
                o.put("uploadtime", row.get("uploadtime"));
                o.put("score", row.get("score"));
                o.put("comment", row.get("comment"));

                // 学生姓名（查无此生保留上次姓名）
                List<Map<String, Object>> srows = jdbc.queryForList(
                        "SELECT name FROM student_info WHERE sid = ?", sid);
                if (!srows.isEmpty()) {
                    stuName = str(srows.get(0).get("name"));
                }
                o.put("name", stuName);

                if ("G".equalsIgnoreCase(type)) {
                    // 小组作业：查 attend 的 gid 与 study_group 的组名/组长
                    if (!groupQueries) {
                        TeacherAuth.response(305, "不存在的课程小组");
                    }
                    List<Map<String, Object>> grows = jdbc.queryForList(
                            "SELECT gid FROM attend WHERE sid = ? AND clid = ?", sid, clid);
                    if (!grows.isEmpty()) {
                        gid = TeacherAuth.toInt(grows.get(0).get("gid"));
                    }
                    List<Map<String, Object>> drows = jdbc.queryForList(
                            "SELECT gname, teamleader_id FROM study_group WHERE gid = ?", gid);
                    if (!drows.isEmpty()) {
                        gname = str(drows.get(0).get("gname"));
                        teamleader = TeacherAuth.toInt(drows.get(0).get("teamleader_id"));
                    }
                    if (!teamleaderEquals(teamleader, sid)) {
                        TeacherAuth.response(306, "获取课程小组失败");
                    }
                    o.put("gname", gname);
                    o.put("gid", gid);
                }
                info.add(o);
            }
        } catch (DataAccessException e) {
            TeacherAuth.response(530, "数据库查询错误");
        }

        Map<String, Object> roughData = new LinkedHashMap<>();
        roughData.put("info", info);
        return SetaUtil.json("code", 0, "msg", "ok", "body", roughData);
    }

    /** 比较 teamleader(null 或 int) 与 sid，不相等时报 306 */
    private static boolean teamleaderEquals(Integer teamleader, int sid) {
        return teamleader != null && teamleader == sid;
    }

    // ================= result/checkAnswer =================
    // 入参：{rid, scores:[{qid, score}], comment}
    // 链路：static/teacher/check.html 批改弹窗“提交”（review_btn，check2.html 同）
    //       → POST /teacher/homework/result/checkAnswer，缺 JSON 时码 512（其他接口为 411）
    //       → 离线作业（type<>O）：校验单题总分≤100 后 UPDATE hw_result 的 score/comment/ifcorrected
    //       → 在线作业：把每题得分写回 upload/hw_stu/{rurl} 的 <score>，再以总分 UPDATE hw_result
    @PostMapping(value = "/teacher/homework/result/checkAnswer", produces = "application/json;charset=UTF-8")
    public Map<String, Object> checkAnswer(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        // 缺数据时为 response(512, "需要JSON数据")（与其他接口的 411 不同）
        Map<String, Object> obj = TeacherAuth.readJson(raw, 512, "rid", "scores", "comment");
        Integer rid = TeacherAuth.toInt(obj.get("rid"));

        // 查 hw_result(hid,type,url) 与 homework(url)
        Integer hid;
        String hwType;
        String rurl;
        String hurl;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT hid, type, url FROM hw_result WHERE rid = ?", rid);
            if (rows.isEmpty()) {
                hid = null;
                hwType = null;
                rurl = null;
            } else {
                hid = TeacherAuth.toInt(rows.get(0).get("hid"));
                hwType = str(rows.get(0).get("type"));
                rurl = str(rows.get(0).get("url"));
            }
            List<Map<String, Object>> hrows = jdbc.queryForList(
                    "SELECT url FROM homework WHERE hid = ?", hid);
            hurl = hrows.isEmpty() ? null : str(hrows.get(0).get("url"));
        } catch (DataAccessException e) {
            TeacherAuth.response(525, "数据库查询错误");
            return null;
        }

        // 权限
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> scores = (List<Map<String, Object>>) obj.get("scores");
        String comment = str(obj.get("comment"));

        // 离线/小组作业：只允许一个总分且 ≤100（码 303）
        if (!"O".equalsIgnoreCase(hwType)) {
            if (scores.size() != 1 || TeacherAuth.toInt(scores.get(0).get("score")) > 100) {
                TeacherAuth.response(303, "离线作业的分数不能大于100分");
            }
            try {
                jdbc.update("UPDATE hw_result SET ifcorrected = 1, score = ?, comment = ? WHERE rid = ?",
                        TeacherAuth.toInt(scores.get(0).get("score")), comment, rid);
            } catch (DataAccessException e) {
                TeacherAuth.response(526, "数据库操作错误");
            }
            return TeacherAuth.ok();
        }

        // 在线作业：总分 = 各题分之和
        int totalScore = 0;
        for (Map<String, Object> s : scores) {
            totalScore += TeacherAuth.toInt(s.get("score"));
        }

        // 读教师题目 XML（upload/hw_t/{hurl}.XML）：qid/score/type/answer
        List<Map<String, Object>> questionList = new ArrayList<>();
        try {
            Document doc = HwXmlUtil.load(uploadDir.resolve("hw_t").resolve(hurl + ".XML"));
            for (Element question : HwXmlUtil.children(doc.getDocumentElement(), "question")) {
                Map<String, Object> o = new LinkedHashMap<>();
                String type = question.getAttribute("type");
                o.put("qid", question.getAttribute("qid"));
                o.put("score", question.getAttribute("score"));
                o.put("type", type);
                if ("0".equals(type) || "1".equals(type)) {
                    o.put("answer", HwXmlUtil.childText(question, "answer"));
                }
                questionList.add(o);
            }
        } catch (Exception e) {
            TeacherAuth.response(602, "XML读取错误");
        }

        // 读学生答案 XML（upload/hw_stu/{rurl}），把教师给的分数写回每题 <score> 并保存
        try {
            Document answerDoc = HwXmlUtil.load(uploadDir.resolve("hw_stu").resolve(rurl));
            for (Element answer : HwXmlUtil.children(answerDoc.getDocumentElement(), "answer")) {
                String qid = answer.getAttribute("qid");
                // 有 <score> 子元素取 (int)，否则 0
                int score = 0;
                List<Element> scoreEls = HwXmlUtil.children(answer, "score");
                if (!scoreEls.isEmpty()) {
                    score = TeacherAuth.toInt(scoreEls.get(0).getTextContent());
                }
                // 请求 scores 中匹配 qid 的分数覆盖（松散比较，数字/字符串等价值相同）
                for (Map<String, Object> s : scores) {
                    if (TeacherAuth.toStr(s.get("qid")).equals(qid)) {
                        score = TeacherAuth.toInt(s.get("score"));
                        break;
                    }
                }
                // 批改分数高于题目设定分 → 304（body 为 {qid}）
                for (Map<String, Object> q : questionList) {
                    if (TeacherAuth.toStr(q.get("qid")).equals(qid)) {
                        if (TeacherAuth.toInt(q.get("score")) < score) {
                            Map<String, Object> body = new LinkedHashMap<>();
                            body.put("qid", qid);
                            TeacherAuth.response(304, "批改分数高于设定的题目分数", body);
                        }
                    }
                }
                // $answer->score = $score：覆盖或新建 <score> 子元素
                if (scoreEls.isEmpty()) {
                    Element el = answerDoc.createElement("score");
                    el.setTextContent(String.valueOf(score));
                    answer.appendChild(el);
                } else {
                    scoreEls.get(0).setTextContent(String.valueOf(score));
                }
            }
            saveStudentXml(answerDoc, uploadDir.resolve("hw_stu").resolve(rurl));
        } catch (ResponseException e) {
            throw e;
        } catch (Exception e) {
            TeacherAuth.response(603, "XML读取错误");
        }

        // 更新批改结果
        try {
            jdbc.update("UPDATE hw_result SET ifcorrected = 1, score = ?, comment = ? WHERE rid = ?",
                    totalScore, comment, rid);
        } catch (DataAccessException e) {
            TeacherAuth.response(527, "数据库操作错误");
        }
        return TeacherAuth.ok();
    }

    // ================= result/viewAnswer =================
    // 入参：{"rid": 1} → body {score, ifchecked, comment, homework:[{qid,score,type,name,describe[,choiceA-D][,answer][,content,re_score]}]}
    // 链路：static/teacher/check.html 表格“批改”（review 打开 #modal-container-review）
    //       → POST /teacher/homework/result/viewAnswer，作业归属 + 助教 p_hw_review
    //       → 读 hw_result + homework.url → upload/hw_t/{hurl}.XML；在线作业再合并 hw_stu 的 content/re_score
    //       → 返回 body{score,ifchecked,comment,homework[]} → 逐题打分表单（离线作业只回 1 题）
    @PostMapping(value = "/teacher/homework/result/viewAnswer", produces = "application/json;charset=UTF-8")
    public Map<String, Object> viewAnswer(@RequestBody String raw, HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        Map<String, Object> req = TeacherAuth.readJson(raw, 411, "rid");
        Integer rid = TeacherAuth.toInt(req.get("rid"));

        // 查 hw_result 与 homework url
        Integer hid;
        Integer totalScore;
        Object ifchecked;
        String comment;
        String rtype;
        String hurl;
        String rurl;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT hid, url, score, ifcorrected, comment, type FROM hw_result WHERE rid = ?", rid);
            if (rows.isEmpty()) {
                hid = null;
                rurl = null;
                totalScore = null;
                ifchecked = null;
                comment = null;
                rtype = null;
            } else {
                Map<String, Object> row = rows.get(0);
                hid = TeacherAuth.toInt(row.get("hid"));
                rurl = str(row.get("url"));
                totalScore = TeacherAuth.toInt(row.get("score"));
                ifchecked = row.get("ifcorrected");
                comment = str(row.get("comment"));
                rtype = str(row.get("type"));
            }
            List<Map<String, Object>> hrows = jdbc.queryForList(
                    "SELECT url FROM homework WHERE hid = ?", hid);
            hurl = hrows.isEmpty() ? null : str(hrows.get(0).get("url"));
        } catch (DataAccessException e) {
            TeacherAuth.response(528, "数据库查询错误");
            return null;
        }

        // 权限
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        Map<String, Object> detailData = new LinkedHashMap<>();
        detailData.put("score", totalScore);
        detailData.put("ifchecked", ifchecked);
        detailData.put("comment", comment);

        // 教师题目 XML
        List<Map<String, Object>> homework = new ArrayList<>();
        try {
            Document doc = HwXmlUtil.load(uploadDir.resolve("hw_t").resolve(hurl + ".XML"));
            for (Element question : HwXmlUtil.children(doc.getDocumentElement(), "question")) {
                Map<String, Object> o = new LinkedHashMap<>();
                String type = question.getAttribute("type");
                o.put("qid", question.getAttribute("qid"));
                o.put("score", question.getAttribute("score"));
                o.put("type", type);
                o.put("name", HwXmlUtil.childText(question, "name"));
                o.put("describe", HwXmlUtil.childText(question, "describe"));
                if ("0".equals(type)) {
                    for (Element choice : HwXmlUtil.children(question, "choice")) {
                        o.put("choice" + choice.getAttribute("cid"), choice.getTextContent());
                    }
                }
                if ("0".equals(type) || "1".equals(type)) {
                    o.put("answer", HwXmlUtil.childText(question, "answer"));
                }
                homework.add(o);
            }
        } catch (Exception e) {
            TeacherAuth.response(604, "XML读取错误");
        }
        detailData.put("homework", homework);

        // 非 Online 作业到题目信息即可（rtype != "O"，区分大小写）
        if (!"O".equals(rtype)) {
            return SetaUtil.json("code", 0, "msg", "ok", "body", detailData);
        }

        // 在线作业：合并学生答案 XML 的 content 与已批分数 re_score
        try {
            Document answerDoc = HwXmlUtil.load(uploadDir.resolve("hw_stu").resolve(rurl));
            for (Element answer : HwXmlUtil.children(answerDoc.getDocumentElement(), "answer")) {
                String qid = answer.getAttribute("qid");
                // 有 <score> 子元素取 (int)，否则 -1
                int score = -1;
                List<Element> scoreEls = HwXmlUtil.children(answer, "score");
                if (!scoreEls.isEmpty()) {
                    score = TeacherAuth.toInt(scoreEls.get(0).getTextContent());
                }
                String content = HwXmlUtil.childText(answer, "content");
                for (Map<String, Object> q : homework) {
                    if (TeacherAuth.toStr(q.get("qid")).equals(qid)) {
                        q.put("content", content);
                        q.put("re_score", score);
                        break;
                    }
                }
            }
        } catch (Exception e) {
            TeacherAuth.response(605, "XML读取错误");
        }

        return SetaUtil.json("code", 0, "msg", "ok", "body", detailData);
    }

    // ================= result/download（GET） =================
    // ?hid=&type=A|U|S|O&rids[]=1 → zip（filename=download.zip）
    // 链路：static/teacher/check.html“下载所有/未批改/单份”按钮（window.open，check2.html 同）
    //       → GET /teacher/homework/result/download?hid=&type=A|U|S(&O)&rids[]=，缺参码 1、在线作业码 302
    //       → 按 A 全部 / U 未批改 / 其余（S、O）逐 rid 取 hw_result.url，读 upload/hw_stu 下文件打包 zip
    //       → 返回附件 download.zip（文件缺失跳过；无匹配也返回空 zip）
    @GetMapping(value = "/teacher/homework/result/download")
    public ResponseEntity<byte[]> download(
            @RequestParam(value = "hid", required = false) Integer hidParam,
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "rids[]", required = false) List<Integer> rids,
            HttpSession session) {
        // 缺参：response(1, "缺少参数：hid"/"type"/"rids")
        if (hidParam == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        if (type == null) {
            TeacherAuth.response(1, "缺少参数：type");
        }
        if (rids == null) {
            TeacherAuth.response(1, "缺少参数：rids");
        }
        int hid = hidParam;
        int uid = TeacherAuth.getUserId(session);

        // 权限
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        // 作业类型（码 524）；在线作业不提供下载（码 302）
        String hwType;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT type FROM homework WHERE hid = ?", hid);
            hwType = rows.isEmpty() ? null : str(rows.get(0).get("type"));
        } catch (DataAccessException e) {
            TeacherAuth.response(524, "数据库查询错误");
            return null;
        }
        if ("O".equalsIgnoreCase(hwType)) {
            TeacherAuth.response(302, "在线作业不提供下载");
        }

        // A 全部 / U 未批改 / S、O 指定 rid
        List<String> datalist = new ArrayList<>();
        List<String> filenames = new ArrayList<>();
        Path stuDir = uploadDir.resolve("hw_stu");
        if ("A".equalsIgnoreCase(type)) {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT url FROM hw_result WHERE hid = ?", hid)) {
                String url = str(row.get("url"));
                datalist.add(url);
                filenames.add(url);
            }
        } else if ("U".equalsIgnoreCase(type)) {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT url FROM hw_result WHERE hid = ? AND ifcorrected = 0", hid)) {
                String url = str(row.get("url"));
                datalist.add(url);
                filenames.add(url);
            }
        } else {
            // S or O：逐 rid 查询，url 非空才加入
            for (Integer rid : rids) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT url FROM hw_result WHERE hid = ? AND rid = ?", hid, rid);
                String url = rows.isEmpty() ? "" : str(rows.get(0).get("url"));
                if (!url.isEmpty()) {
                    datalist.add(url);
                    filenames.add(url);
                }
            }
        }

        // 打包 zip（文件不存在则跳过；空 zip 也照常输出）
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            int count = 0;
            for (String val : datalist) {
                Path file = stuDir.resolve(val);
                if (Files.exists(file)) {
                    zos.putNextEntry(new ZipEntry(filenames.get(count)));
                    zos.write(Files.readAllBytes(file));
                    zos.closeEntry();
                }
                count++;
            }
        } catch (IOException e) {
            throw new RuntimeException("Unable to create file", e);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set("Content-Disposition", "attachment; filename=download.zip");
        return new ResponseEntity<>(bos.toByteArray(), headers, HttpStatus.OK);
    }

    // ================= result/downloadCSV（GET） =================
    // ?hid= → 成绩模板 CSV（GB2312 编码，filename=template.csv）
    // 链路：static/teacher/check.html“下载学生成绩模板”（download_template → window.open）
    //       → GET /teacher/homework/result/downloadCSV?hid=，缺参码 1；作业归属 + 助教 p_hw_review
    //       → attend NATURAL JOIN homework 取学号，再逐人查 student_info.name 填姓名
    //       → 返回 GB2312 编码附件 template.csv（表头：学号,姓名,成绩,评语）
    @GetMapping(value = "/teacher/homework/result/downloadCSV")
    public ResponseEntity<byte[]> downloadCSV(
            @RequestParam(value = "hid", required = false) String hidParam,
            HttpSession session) {
        if (hidParam == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        Integer hid = TeacherAuth.toInt(hidParam);
        int uid = TeacherAuth.getUserId(session);

        // 权限
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        // SELECT DISTINCT sid FROM attend NATURAL JOIN homework WHERE hid = ?
        List<Integer> sids = jdbc.queryForList(
                "SELECT DISTINCT sid FROM attend NATURAL JOIN homework WHERE hid = ?", Integer.class, hid);

        // CSV 内容：学号,姓名,成绩,评语（GB2312 编码，无 BOM）
        StringBuilder csv = new StringBuilder();
        csv.append(String.join(",", "学号", "姓名", "成绩", "评语")).append("\r\n");
        String name = null; // 查无此生保留上次值
        for (Integer sid : sids) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT name FROM student_info WHERE sid = ?", sid);
            if (!rows.isEmpty()) {
                name = str(rows.get(0).get("name"));
            }
            csv.append(String.join(",", str(sid), str(name), "", "")).append("\r\n");
        }

        byte[] body = csv.toString().getBytes(Charset.forName("GB2312"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set("Content-Disposition", "attachment; filename=template.csv");
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    // ================= result/exportCSV（POST multipart） =================
    // 表单：hid + file[]（CSV：学号,姓名,成绩,评语，GB2312 编码）
    // 链路：static/teacher/check.html“批量导入成绩”弹窗上传（upload_csv，FormData: hid + file[]）
    //       → POST /teacher/homework/result/exportCSV（multipart），作业归属 + 助教 p_hw_review
    //       → 文件暂存 upload/csv/{32 位随机名}，按 GBK 解析（跳过表头），逐行 UPDATE hw_result（type<>'O'）
    //       → 处理完删除临时文件，返回 ok → 前端重载 result/list
    @PostMapping(value = "/teacher/homework/result/exportCSV", produces = "application/json;charset=UTF-8")
    public Map<String, Object> exportCSV(
            @RequestParam(value = "hid", required = false) String hidParam,
            @RequestParam(value = "file[]", required = false) MultipartFile file,
            HttpSession session) {
        TeacherAuth.requireTeacherOrTA(session);
        int uid = TeacherAuth.getUserId(session);

        if (hidParam == null) {
            TeacherAuth.response(1, "缺少参数：hid");
        }
        Integer hid = TeacherAuth.toInt(hidParam);

        // 权限
        if (TeacherAuth.hasLogin(session, "teacher")) {
            TeacherAuth.teacherHasHomework(jdbc, uid, hid);
        } else {
            TeacherAuth.getTidFromTA(jdbc, uid);
            TeacherAuth.needPermission(jdbc, session, "p_hw_review");
            TeacherAuth.TAHasHomework(jdbc, uid, hid);
        }

        // 保存上传文件到 upload/csv/{32位随机名}（随机名、无扩展名；失败码 307）
        if (file == null || file.isEmpty()) {
            TeacherAuth.response(307, "上传CSV文件失败");
        }
        String finalFilename = SetaUtil.randomKey(32);
        Path csvPath = uploadDir.resolve("csv").resolve(finalFilename);
        try {
            Files.copy(file.getInputStream(), csvPath);
        } catch (IOException e) {
            TeacherAuth.response(307, "上传CSV文件失败");
        }

        // UPDATE hw_result SET score=?, comment=?, ifcorrected=1 WHERE hid=? AND sid=? AND type<>'O'
        String sql = "UPDATE hw_result SET score = ?, comment = ?, ifcorrected = 1 "
                + "WHERE hid = ? AND sid = ? AND type <> ?";
        try {
            byte[] bytes = Files.readAllBytes(csvPath);
            // 按 GBK（GB2312 超集）解码读取，普通数据结果一致
            try (BufferedReader reader = new BufferedReader(
                    new java.io.InputStreamReader(new java.io.ByteArrayInputStream(bytes), Charset.forName("GBK")))) {
                String line = reader.readLine();
                boolean first = true;
                while (line != null) {
                    List<String> data = parseCsvLine(line);
                    if (first) {
                        first = false;      // 先跳过表头行
                        line = reader.readLine();
                        continue;
                    }
                    // 空行：解析结果为 [null] 时终止读取
                    if (data.isEmpty() || (data.size() == 1 && data.get(0) == null)) {
                        break;
                    }
                    String sid = data.size() > 0 ? data.get(0) : "";
                    String score = data.size() > 2 ? data.get(2) : "";
                    String comment = data.size() > 3 ? data.get(3) : "";
                    // 分数为空（空串等价 null）→ continue
                    if (score == null || score.isEmpty()) {
                        line = reader.readLine();
                        continue;
                    }
                    jdbc.update(sql, TeacherAuth.toInt(score), comment, hid, TeacherAuth.toInt(sid), "O");
                    line = reader.readLine();
                }
            }
        } catch (IOException e) {
            TeacherAuth.response(307, "上传CSV文件失败");
        } finally {
            try {
                Files.deleteIfExists(csvPath);
            } catch (IOException ignored) {
                // 临时文件删除失败不处理
            }
        }
        return TeacherAuth.ok();
    }

    /** 单行 CSV 解析（支持双引号包裹与 "" 转义） */
    private static List<String> parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        if (line == null) {
            return result;
        }
        if (line.endsWith("\r")) {
            line = line.substring(0, line.length() - 1);
        }
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        boolean fieldStarted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cur.append(c);
                }
            } else if (c == '"' && cur.length() == 0 && !fieldStarted) {
                inQuotes = true;
                fieldStarted = true;
            } else if (c == ',') {
                result.add(cur.toString());
                cur.setLength(0);
                fieldStarted = false;
            } else {
                cur.append(c);
                fieldStarted = true;
            }
        }
        result.add(cur.toString());
        // 空行返回 [null]
        if (result.size() == 1 && result.get(0).isEmpty() && !fieldStarted) {
            result.set(0, null);
        }
        return result;
    }

    /** 学生答案 XML 写回 */
    private void saveStudentXml(Document doc, Path file) throws Exception {
        javax.xml.transform.Transformer transformer =
                javax.xml.transform.TransformerFactory.newInstance().newTransformer();
        transformer.transform(new javax.xml.transform.dom.DOMSource(doc),
                new javax.xml.transform.stream.StreamResult(file.toFile()));
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
