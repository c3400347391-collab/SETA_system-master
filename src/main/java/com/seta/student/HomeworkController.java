package com.seta.student;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seta.util.SetaUtil;
import com.seta.util.UploadDir;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 学生端「作业」接口集合。
 *
 * <p>接口与静态页对照（student/ 目录）：</p>
 * <ul>
 *   <li>Course_Homework_list         → GET  /student/Course_Homework_list</li>
 *   <li>Course_Homework_detail       → GET  /student/Course_Homework_detail</li>
 *   <li>Course_Homework_uploadOnline → POST /student/Course_Homework_uploadOnline</li>
 *   <li>Course_Homework_uploadOffline→ POST /student/Course_Homework_uploadOffline（multipart）</li>
 * </ul>
 *
 * <p>student_homework / student_homework_result / homework_question /
 * homework_choice 结构，均按固定属性顺序用 LinkedHashMap 构造（含未赋值属性的 null 键），
 * 保证前端 eval 后取键行为一致。文件存储路径 ../upload/hw_stu/、../upload/hw_t/
 * 对应 {@link UploadDir#resolve("hw_stu")} / {@link UploadDir#resolve("hw_t")}。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>课程主页「课程作业」区块 static/student/Course_main.html 的 show_homework()（带 clid）
 *       → GET /student/Course_Homework_list → {@link #homeworkList(int, HttpSession)}
 *       → homework + hw_result → JSON 数组 → singleHomeworkString() 渲染作业卡片（含「剩 X 天」角标）</li>
 *   <li>作业卡片「进入作业」→ Course_Homework_detail.html?clid=&hid=&type=（type 0=F/1=O/2=G）
 *       → 页面加载 GET /student/Course_Homework_detail → {@link #homeworkDetail(int, HttpSession)}
 *       → homework + hw_result + study_group/attend + upload/hw_t 下的作业题目 XML（在线作业再读 hw_stu 答案）
 *       → 「作业 JSON&&&题目 JSON」→ createQuestionBlock() 渲染题目与提交按钮状态</li>
 *   <li>type=1（在线作业）点「提交作业」→ uploadAnswer() 收集答案 → POST /student/Course_Homework_uploadOnline
 *       → {@link #uploadOnline(int, HttpServletRequest, HttpSession)}
 *       → 写 upload/hw_stu/{sid}_{hid}.XML + insert/update hw_result(type='O')</li>
 *   <li>type=0/2（离线/小组作业）点「提交作业」→ FormData(#uploadForm)+hid+type_int
 *       → POST /student/Course_Homework_uploadOffline → {@link #uploadOffline(int, String, MultipartFile, HttpSession)}
 *       → 存 upload/hw_stu/{sid}_{hid}_{文件名} + insert/update hw_result(type='F'/'G')</li>
 * </ul>
 * <p>成功统一回 "success"（页面 alert「提交成功！」并 reload），失败回 fail_no_user/fail_no_homework/
 * fail_overtime/fail_isCorrected/fail_not_groupleader/fail_cannot_save/fail_no_file 等纯文本。</p>
 */
@RestController
public class HomeworkController {

    /** 在线作业提交时 jQuery 序列化的参数键形如 answer[0][qid] / answer[0][answer] */
    private static final Pattern ANSWER_KEY = Pattern.compile("answer\\[(\\d+)\\]\\[(.*)\\]");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final UploadDir uploadDir;

    public HomeworkController(JdbcTemplate jdbc, ObjectMapper mapper, UploadDir uploadDir) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.uploadDir = uploadDir;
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

    /** 被 homeworkDetail() 调用：解析 XML 文件；文件不存在或解析失败返回 null */
    private Document loadXml(Path file) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
        } catch (Exception e) {
            return null;
        }
    }

    /** 取父节点下指定标签第一个子元素的文本（即该元素的全部文本内容） */
    private String childText(Element parent, String tag) {
        NodeList nl = parent.getElementsByTagName(tag);
        return nl.getLength() == 0 ? null : nl.item(0).getTextContent();
    }

    // ==================================================================
    // Course_Homework_list —— 某教学班的作业列表（含本人提交记录摘要）
    // 请求：GET clid；输出：student_homework 数组 JSON（result 无记录时为 null）
    // ==================================================================
    // 链路：static/student/Course_main.html 的 show_homework()（页面加载时调）GET clid
    //       功能：列出本教学班全部作业，并附本人 hw_result 摘要（未交则 result=null）
    //       去向：homework（按 begin_t 倒序）+ hw_result（按 hid+sid 取一条）→ JSON 数组
    //       权限：session.userID 非空；无作业 fail_no_homework、未登录 fail_no_user（页面保留「暂无课程作业」空态）
    @GetMapping(value = "/student/Course_Homework_list", produces = "text/plain;charset=UTF-8")
    public String homeworkList(@RequestParam("clid") int clid, HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }
        // select * from homework where clid = $clid order by begin_t desc
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from homework where clid = ? order by begin_t desc", clid);
        if (rows.isEmpty()) {
            return "fail_no_homework";
        }

        List<Map<String, Object>> arr = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            // student_homework 类属性顺序：hid, clid, type, name, end_t, hard_ddl, begin_t,
            // punish_weight, score_face, score_weight, finish_number, url, result, ismember
            // （clid/finish_number/url 未赋值 → JSON 中为 null）
            Map<String, Object> hw = new LinkedHashMap<>();
            hw.put("hid", row.get("hid"));
            hw.put("clid", null);
            hw.put("type", row.get("type"));
            hw.put("name", row.get("name"));
            hw.put("end_t", row.get("end_t"));
            hw.put("hard_ddl", row.get("hard_ddl"));
            hw.put("begin_t", row.get("begin_t"));
            hw.put("punish_weight", row.get("punish_weight"));
            hw.put("score_face", row.get("score_face"));
            hw.put("score_weight", row.get("score_weight"));
            hw.put("finish_number", null);
            hw.put("url", null);
            hw.put("ismember", 0);

            // select * from hw_result where hid = $hw->hid and sid = $sid（仅取第一行）
            List<Map<String, Object>> results = jdbc.queryForList(
                    "select * from hw_result where hid = ? and sid = ?", row.get("hid"), sid);
            if (results.isEmpty()) {
                hw.put("result", null);
            } else {
                Map<String, Object> r = results.get(0);
                // student_homework_result：列表页仅赋值 rid/hid/sid/type/ifcorrected/score，
                // uploadtime/comment/url 为 null
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("rid", r.get("rid"));
                result.put("hid", r.get("hid"));
                result.put("sid", r.get("sid"));
                result.put("type", r.get("type"));
                result.put("uploadtime", null);
                result.put("ifcorrected", r.get("ifcorrected"));
                result.put("score", r.get("score"));
                result.put("comment", null);
                result.put("url", null);
                hw.put("result", result);
            }
            arr.add(hw);
        }
        return json(arr);
    }

    // ==================================================================
    // Course_Homework_detail —— 单个作业详情 + 题目内容（在线作业含已答内容回显）
    // 请求：GET hid；输出：student_homework JSON + "&&&" + 题目 JSON（F/G 为单对象，O 为数组）
    // ==================================================================
    // 链路：Course_Homework_detail.html（由 Course_main.html 的 jump_hw() 打开 ?clid=&hid=&type=）加载即 GET hid
    //       功能：取作业元信息与题目；在线作业已提交时读答案 XML 回显作答/得分，小组作业判是否组长
    //       去向：homework、hw_result、study_group inner join attend、upload/hw_t 题目 XML、upload/hw_stu 答案
    //       权限：session.userID 非空；fail_no_file（题目缺失）/fail_no_homework（作业不存在）
    @GetMapping(value = "/student/Course_Homework_detail", produces = "text/plain;charset=UTF-8")
    public String homeworkDetail(@RequestParam("hid") int hid, HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }
        // select * from homework where hid = $hid
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from homework where hid = ?", hid);
        // 查不到作业时以前端已适配的 fail_no_homework 兜底（仅 hid 非法时才可能出现）。
        if (rows.isEmpty()) {
            return "fail_no_homework";
        }
        Map<String, Object> row = rows.get(0);
        String hwType = String.valueOf(row.get("type"));
        String hwUrl = String.valueOf(row.get("url")); // 题目 XML 文件名（32 位随机串）

        // select * from hw_result where hid = $hid and sid = $sid（仅取第一行）
        List<Map<String, Object>> results = jdbc.queryForList(
                "select * from hw_result where hid = ? and sid = ?", hid, sid);
        Map<String, Object> resultMap = null;
        String answerUrl = null;
        if (!results.isEmpty()) {
            Map<String, Object> r = results.get(0);
            // student_homework_result：详情页赋值 rid/hid/sid/type/uploadtime/ifcorrected/score/comment，
            // url 未赋值（答案地址另行存入局部变量 answerUrl）→ JSON 中为 null
            resultMap = new LinkedHashMap<>();
            resultMap.put("rid", r.get("rid"));
            resultMap.put("hid", r.get("hid"));
            resultMap.put("sid", r.get("sid"));
            resultMap.put("type", r.get("type"));
            resultMap.put("uploadtime", r.get("uploadtime"));
            resultMap.put("ifcorrected", r.get("ifcorrected"));
            resultMap.put("score", r.get("score"));
            resultMap.put("comment", r.get("comment"));
            resultMap.put("url", null);
            answerUrl = (String) r.get("url");
        }

        boolean ismember = false;
        if ("G".equals(hwType)) {
            // 小组作业：查询"本人作为组长的组"，必须恰好 1 行（即本人是组长）才允许提交；
            // 否则 ismember = 1（前端据此显示"只有小组组长能够提交"）
            List<Map<String, Object>> leaderRows = jdbc.queryForList(
                    "select * from study_group inner join attend on study_group.teamleader_id = attend.sid "
                            + "and study_group.clid = attend.clid where sid = ?", sid);
            if (leaderRows.size() != 1) {
                ismember = true;
            }
        }

        // 加载题目 XML：../upload/hw_t/{homework.url}.XML，失败 → 返回 fail_no_file
        Document doc = loadXml(uploadDir.resolve("hw_t").resolve(hwUrl + ".XML"));
        if (doc == null) {
            return "fail_no_file";
        }

        // student_homework（详情页赋值 type/name/end_t/hard_ddl/begin_t/punish_weight/
        // score_face/score_weight/url/result/ismember；hid/clid/finish_number 为 null）
        Map<String, Object> hw = new LinkedHashMap<>();
        hw.put("hid", null);
        hw.put("clid", null);
        hw.put("type", hwType);
        hw.put("name", row.get("name"));
        hw.put("end_t", row.get("end_t"));
        hw.put("hard_ddl", row.get("hard_ddl"));
        hw.put("begin_t", row.get("begin_t"));
        hw.put("punish_weight", row.get("punish_weight"));
        hw.put("score_face", row.get("score_face"));
        hw.put("score_weight", row.get("score_weight"));
        hw.put("finish_number", null);
        hw.put("url", hwUrl);
        hw.put("result", resultMap);
        hw.put("ismember", ismember ? 1 : 0);

        String head = json(hw);

        if ("F".equals(hwType) || "G".equals(hwType)) {
            // ------- 离线/小组作业：单个题目（question 元素第 0 项）-------
            Element q = (Element) doc.getElementsByTagName("question").item(0);
            // homework_question 属性顺序：qid, score, name, describe, type, answer, ans_score
            Map<String, Object> question = new LinkedHashMap<>();
            question.put("qid", q.getAttribute("qid"));
            question.put("score", q.getAttribute("score"));
            question.put("name", childText(q, "name"));
            question.put("describe", childText(q, "describe"));
            question.put("type", hwType);
            question.put("answer", null);
            question.put("ans_score", null);
            return head + "&&&" + json(question);
        }

        // ------- 在线作业(O)：题目数组，若已提交则从答案 XML 回显 answer / ans_score -------
        Document answerDoc = null;
        int count = 0;
        boolean corrected = resultMap != null && Boolean.TRUE.equals(resultMap.get("ifcorrected"));
        if (resultMap != null && answerUrl != null) {
            // 已提交：加载学生答案 ../upload/hw_stu/{answer_url}
            answerDoc = loadXml(uploadDir.resolve("hw_stu").resolve(answerUrl));
            if (answerDoc == null) {
                return "fail_no_file";
            }
        }

        NodeList questionList = doc.getElementsByTagName("question");
        NodeList answerList = answerDoc == null ? null : answerDoc.getElementsByTagName("answer");
        List<Map<String, Object>> questionArr = new ArrayList<>();
        for (int i = 0; i < questionList.getLength(); i++) {
            Element q = (Element) questionList.item(i);
            String qType = q.getAttribute("type");
            Map<String, Object> question = new LinkedHashMap<>();
            question.put("qid", q.getAttribute("qid"));
            question.put("score", q.getAttribute("score"));
            question.put("name", childText(q, "name"));
            question.put("describe", childText(q, "describe"));
            question.put("type", qType);

            if (answerDoc != null) {
                Element ans = (Element) answerList.item(count);
                question.put("answer", childText(ans, "content"));
                // 仅当已批改（ifcorrected）时才输出各题得分
                question.put("ans_score", corrected ? childText(ans, "score") : null);
                count++;
            } else {
                question.put("answer", null);
                question.put("ans_score", null);
            }

            if ("0".equals(qType)) {
                // 选择题：homework_choice 在题目属性后追加 choice_A~choice_D
                question.put("choice_A", choiceText(q, 0));
                question.put("choice_B", choiceText(q, 1));
                question.put("choice_C", choiceText(q, 2));
                question.put("choice_D", choiceText(q, 3));
            }
            questionArr.add(question);
        }
        return head + "&&&" + json(questionArr);
    }

    /** 被 homeworkDetail() 调用：取选择题第 index 个 choice 节点文本 */
    private String choiceText(Element question, int index) {
        NodeList choices = question.getElementsByTagName("choice");
        return index < choices.getLength() ? choices.item(index).getTextContent() : null;
    }

    // ==================================================================
    // Course_Homework_uploadOnline —— 在线作业(O)提交：答案拼成 XML 存 upload/hw_stu/
    // 请求：POST 表单 hid + answer[i][qid] + answer[i][answer]（jQuery 嵌套参数序列化）
    // 首次提交：文件名 {sid}_{hid}.XML，insert hw_result(..., type='O', ...)；
    // 重复提交（未批改）：覆盖原文件，update uploadtime。
    // ==================================================================
    // 链路：Course_Homework_detail.html 的 #submitButton（type_int==1）→ uploadAnswer() 组装 answer[i][qid]/[answer] POST
    //       功能：把作答拼成 XML 存盘并登记/刷新 hw_result；超过 hard_ddl 拒绝提交
    //       去向：homework（校验存在性/截止）、hw_result（insert type='O' 或 update uploadtime）、upload/hw_stu/{sid}_{hid}.XML
    //       权限：session.userID；fail_overtime/fail_no_homework/fail_no_user → 页面 alert「提交失败！」
    @PostMapping(value = "/student/Course_Homework_uploadOnline", produces = "text/plain;charset=UTF-8")
    public String uploadOnline(@RequestParam("hid") int hid, HttpServletRequest request,
                               HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }

        // 还原表单参数 answer[下标][键]（→ 有序数组）
        Map<Integer, Map<String, String>> tmp = new TreeMap<>();
        for (Map.Entry<String, String[]> e : request.getParameterMap().entrySet()) {
            Matcher m = ANSWER_KEY.matcher(e.getKey());
            if (m.matches()) {
                tmp.computeIfAbsent(Integer.parseInt(m.group(1)), k -> new LinkedHashMap<>())
                        .put(m.group(2), e.getValue()[0]);
            }
        }
        List<Map<String, String>> answerArr = new ArrayList<>(tmp.values());

        // select * from homework where hid = $hid
        List<Map<String, Object>> rows = jdbc.queryForList("select * from homework where hid = ?", hid);
        if (rows.isEmpty()) {
            return "fail_no_homework";
        }
        Object hardDdl = rows.get(0).get("hard_ddl");

        // 作业过期判断：当前时间 >= hard_ddl → 拒绝
        java.sql.Timestamp hardDdlTs = SetaUtil.toTimestamp(hardDdl);
        if (hardDdlTs != null && SetaUtil.now().after(hardDdlTs)) {
            return "fail_overtime";
        }

        // 查提交记录：首次 → flag=false、文件名 {sid}_{hid}.XML；已有 → flag=true
        boolean flag;
        String answerUrl;
        List<Map<String, Object>> selects = jdbc.queryForList(
                "select * from hw_result where hid = ? and sid = ?", hid, sid);
        if (selects.isEmpty()) {
            flag = false;
            answerUrl = sid + "_" + hid + ".XML";
        } else {
            flag = true;
            Map<String, Object> rowSelect = selects.get(0);
            // 注意：索引[4] 实为 uploadtime(datetime) 而非 ifcorrected(索引5)，
            // datetime 与 1 比较恒为 false，即"已批改禁止重复提交"的服务端拦截
            // 并不生效；此处保持该行为（条件恒假）。
            if (rowSelect.get("uploadtime") instanceof Number n && n.intValue() == 1) {
                return "fail_isCorrected";
            }
            answerUrl = (String) rowSelect.get("url");
        }

        // 生成答案 XML：<homework hid=""><answer qid=".."><content>..</content></answer>...</homework>
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            Element homework = doc.createElement("homework");
            // 仅创建 hid 属性而未赋值（文本节点未挂上），序列化为 hid=""
            homework.setAttribute("hid", "");
            for (Map<String, String> a : answerArr) {
                Element answer = doc.createElement("answer");
                answer.setAttribute("qid", a.get("qid"));
                Element content = doc.createElement("content");
                content.setTextContent(a.get("answer") == null ? "" : a.get("answer"));
                answer.appendChild(content);
                homework.appendChild(answer);
            }
            doc.appendChild(homework);

            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.ENCODING, "utf-8");
            t.setOutputProperty(OutputKeys.INDENT, "yes"); // 开启缩进输出
            t.transform(new DOMSource(doc),
                    new StreamResult(uploadDir.resolve("hw_stu").resolve(answerUrl).toFile()));
        } catch (Exception e) {
            throw new RuntimeException("答案 XML 写入失败", e);
        }

        if (!flag) {
            // insert into hw_result(hid, sid, type, uploadtime, url) values($hid, $sid, 'O', now(), '$answer_url')
            jdbc.update("insert into hw_result(hid, sid, type, uploadtime, url) values(?, ?, 'O', now(), ?)",
                    hid, sid, answerUrl);
        } else {
            jdbc.update("update hw_result set uploadtime = now() where hid=? and sid=?", hid, sid);
        }
        return "success";
    }

    // ==================================================================
    // Course_Homework_uploadOffline —— 离线/小组作业(F/G)文件提交，存 upload/hw_stu/
    // 请求：POST multipart：hid + type_int(0=个人F, 2=小组G) + file
    // 首次提交文件名 {sid}_{hid}_{原始文件名}；小组作业(type_int=2)要求提交者是组长。
    // ==================================================================
    // 链路：Course_Homework_detail.html 的 #submitButton（type_int 0/2）→ FormData(#uploadForm)+hid+type_int POST multipart
    //       功能：上传离线/小组作业文件并登记或刷新 hw_result；小组作业仅该班组长可提交
    //       去向：homework（hard_ddl）、study_group+attend（组长校验）、upload/hw_stu/{sid}_{hid}_{文件名}、hw_result
    //       权限：session.userID；fail_not_groupleader/fail_overtime/fail_cannot_save → alert「提交失败！」
    @PostMapping(value = "/student/Course_Homework_uploadOffline", produces = "text/plain;charset=UTF-8")
    public String uploadOffline(@RequestParam("hid") int hid,
                                @RequestParam("type_int") String typeInt,
                                @RequestParam("file") MultipartFile file,
                                HttpSession session) {
        Integer sid = sid(session);
        if (sid == null) {
            return "fail_no_user";
        }

        // select * from homework where hid = $hid
        List<Map<String, Object>> rows = jdbc.queryForList("select * from homework where hid = ?", hid);
        if (rows.isEmpty()) {
            return "fail_no_homework";
        }
        Object hardDdl = rows.get(0).get("hard_ddl");

        // 作业过期判断：当前时间 >= hard_ddl → 拒绝
        java.sql.Timestamp hardDdlTs = SetaUtil.toTimestamp(hardDdl);
        if (hardDdlTs != null && SetaUtil.now().after(hardDdlTs)) {
            return "fail_overtime";
        }

        if ("2".equals(typeInt)) {
            // 小组作业：本人必须是该班某小组组长（查询结果恰好 1 行）才允许提交
            List<Map<String, Object>> leaderRows = jdbc.queryForList(
                    "select * from study_group inner join attend on study_group.teamleader_id = attend.sid "
                            + "and study_group.clid = attend.clid where sid = ?", sid);
            if (leaderRows.size() != 1) {
                return "fail_not_groupleader";
            }
        }

        // 查提交记录：首次 → 文件名 {sid}_{hid}_{原始文件名}；已有 → 沿用库中原 url
        boolean flag;
        String answerUrl;
        List<Map<String, Object>> selects = jdbc.queryForList(
                "select * from hw_result where hid = ? and sid = ?", hid, sid);
        if (selects.isEmpty()) {
            flag = false;
            answerUrl = sid + "_" + hid + "_" + file.getOriginalFilename();
        } else {
            flag = true;
            Map<String, Object> rowSelect = selects.get(0);
            // 同 uploadOnline：索引[4]取错列，拦截恒不生效
            if (rowSelect.get("uploadtime") instanceof Number n && n.intValue() == 1) {
                return "fail_isCorrected";
            }
            answerUrl = (String) rowSelect.get("url");
        }

        // 保存上传文件到 ../upload/hw_stu/{answer_url}
        try {
            Path target = uploadDir.resolve("hw_stu").resolve(answerUrl);
            Files.copy(file.getInputStream(), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            return "fail_cannot_save";
        }

        if (!flag) {
            if ("0".equals(typeInt)) {
                // insert ... values($hid, $sid, 'F', now(), '$answer_url')
                jdbc.update("insert into hw_result(hid, sid, type, uploadtime, url) values(?, ?, 'F', now(), ?)",
                        hid, sid, answerUrl);
            } else {
                // insert ... values($hid, $sid, 'G', now(), '$answer_url')
                jdbc.update("insert into hw_result(hid, sid, type, uploadtime, url) values(?, ?, 'G', now(), ?)",
                        hid, sid, answerUrl);
            }
        } else {
            jdbc.update("update hw_result set uploadtime = now() where hid=? and sid=?", hid, sid);
        }
        return "success";
    }
}
