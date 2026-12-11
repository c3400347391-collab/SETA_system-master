package com.seta.timetable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 正方教务系统（jwglxt）课表 JSON 解析器。
 *
 * <p>正方教务系统的课表查询接口为：</p>
 * <pre>
 *   POST /jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151   （学生）
 *   POST /jwglxt/kbcx/jskbcx_cxJsKb.html?gnmkdm=N2151   （教师）
 *   Content-Type: application/x-www-form-urlencoded
 *   Body: xnm=&amp;xqm=            // 留空表示当前学期
 * </pre>
 * <p>返回 JSON 形如：</p>
 * <pre>
 * {
 *   "xsxx": {"XH":"...","XM":"...","XNMC":"2025-2026","XQMMC":"1"},
 *   "kbList": [
 *     {"kcmc":"软件需求工程","xm":"邢卫","cdmc":"东1-101","xf":"4.0",
 *      "xqj":"1","jcs":"1-2","zcd":"1-16周","jxbmc":"软件工程2101班"},
 *     ...
 *   ]
 * }
 * </pre>
 *
 * <p>本解析器对这些字段做了容错：字段名大小写、缺失、`kbList` 为字符串、
 * 节次写成「1-2节」、周次写成「1-8周,10-16周」「1-16周(单)」「1-16(双周)」等。</p>
 *
 * <p><b>接口链路总览（本类不暴露 URL，只负责把正方 JSON 转成 timetable_entry 行）：</b></p>
 * <ul>
 *   <li>教务系统课表页里的同步脚本 → POST /timetable/sync → TimetableController#sync
 *       → 本类 {@link #parse(String, boolean)}（payload 为 kbList 原文）→ 写入 timetable_entry(source='jwglxt')</li>
 *   <li>static/js/timetable.js 的 doLoginImport() → POST /timetable/sync-login
 *       → TimetableController#syncByLogin → JwglxtClient#fetchTimetable 内部调用本类
 *       → 同样写入 timetable_entry(source='jwglxt')</li>
 *   <li>返回 {@link Result}：entries（每行含 course_name/teacher_name/class_name/classroom/credits/
 *       day_of_week/start_section/end_section/start_week/end_week/week_type）+ warnings + studentName/studentNo/termName</li>
 * </ul>
 */
@Component
public class ZfsoftTimetableParser {

    private static final int MAX_SECTION = 12;
    private static final int MAX_WEEK = 30;

    private static final Pattern RANGE = Pattern.compile("(\\d+)\\s*[-~—至到]\\s*(\\d+)");
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private final ObjectMapper mapper = new ObjectMapper();

    /** 解析结果：entries + 学生信息 + 学期 */
    public static class Result {
        public final List<Map<String, Object>> entries = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
        public String studentName = "";
        public String studentNo = "";
        public String termName = "";
        public int rawCount = 0;
    }

    /**
     * @param payload 正方接口原始返回（JSON 文本，或已解析的 JSON 字符串）
     * @param teacher true=教师课表（班级取 jxbmc），false=学生课表（教师取 xm）
     */
    public Result parse(String payload, boolean teacher) {
        Result result = new Result();
        if (payload == null || payload.isBlank()) {
            result.warnings.add("教务系统返回内容为空");
            return result;
        }
        String text = payload.trim();
        // 部分版本会把 JSON 再包一层字符串，或前面带 BOM
        text = text.replace("\uFEFF", "");
        JsonNode root;
        try {
            root = mapper.readTree(text);
        } catch (Exception first) {
            // 尝试：整个响应是带引号的 JSON 字符串
            try {
                JsonNode wrapper = mapper.readTree("\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
                root = mapper.readTree(wrapper.asText());
            } catch (Exception second) {
                result.warnings.add("返回内容不是有效的 JSON，请确认已在教务系统登录且页面为课表查询页");
                return result;
            }
        }
        if (root.isTextual()) {
            try {
                root = mapper.readTree(root.asText());
            } catch (Exception e) {
                result.warnings.add("返回内容不是有效的 JSON");
                return result;
            }
        }

        JsonNode xsxx = field(root, "xsxx");
        if (xsxx != null && xsxx.isObject()) {
            result.studentName = text(field(xsxx, "XM"));
            result.studentNo = text(field(xsxx, "XH"));
            String xnmc = text(field(xsxx, "XNMC"));
            String xqmmc = text(field(xsxx, "XQMMC"));
            result.termName = (xnmc + " " + xqmmc).trim();
        }

        JsonNode kbList = field(root, "kbList");
        if (kbList == null) {
            result.warnings.add("返回内容中没有 kbList 字段，可能未登录或学期无课表");
            return result;
        }
        if (kbList.isTextual()) {
            try {
                kbList = mapper.readTree(kbList.asText());
            } catch (Exception e) {
                result.warnings.add("kbList 内容解析失败");
                return result;
            }
        }
        if (!kbList.isArray()) {
            result.warnings.add("kbList 不是数组");
            return result;
        }

        for (JsonNode node : kbList) {
            result.rawCount++;
            String course = firstText(node, "kcmc", "KCNAME", "kcname");
            if (course.isBlank()) {
                continue;
            }
            String dayText = firstText(node, "xqj", "XQJ", "xingqi");
            int day = parseDay(dayText);
            if (day < 1) {
                result.warnings.add("课程「" + course + "」的星期无法识别：" + dayText);
                continue;
            }
            String jcs = firstText(node, "jcs", "JCS", "jieci");
            int[] sections = parseRange(jcs);
            int startSection = sections[0];
            int endSection = sections[1];
            if (startSection <= 0) {
                result.warnings.add("课程「" + course + "」的节次无法识别：" + jcs);
                continue;
            }
            startSection = Math.max(1, Math.min(MAX_SECTION, startSection));
            endSection = Math.max(startSection, Math.min(MAX_SECTION, endSection));

            String zcd = firstText(node, "zcd", "ZCD", "zhouci");
            List<int[]> weekRanges = parseWeeks(zcd);
            String weekType = parseWeekType(zcd);
            if (weekRanges.isEmpty()) {
                weekRanges.add(new int[]{1, 16});
            }

            String classroom = firstText(node, "cdmc", "CDMC", "jsmc", "jiaoshi");
            String teacherName = firstText(node, "xm", "XM", "jsxm");
            String className = firstText(node, "jxbmc", "JXBMC", "bj", "banji");
            double credits = parseDouble(firstText(node, "xf", "XF", "xfcj"));

            for (int[] range : weekRanges) {
                int sw = Math.max(1, range[0]);
                int ew = Math.min(MAX_WEEK, range[1]);
                if (sw > ew) {
                    continue;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("course_name", limit(course, 60));
                entry.put("teacher_name", limit(teacher ? "" : teacherName, 20));
                entry.put("class_name", limit(teacher ? className : "", 40));
                entry.put("classroom", limit(classroom, 40));
                entry.put("credits", credits);
                entry.put("day_of_week", day);
                entry.put("start_section", startSection);
                entry.put("end_section", endSection);
                entry.put("start_week", sw);
                entry.put("end_week", ew);
                entry.put("week_type", weekType);
                result.entries.add(entry);
            }
        }
        return result;
    }

    // ==================== 字段容错 ====================

    // 被 field()/firstText() 调用：按字段名取节点，先精确匹配再忽略大小写遍历（正方各版本字段名大小写不一致）
    private static JsonNode field(JsonNode node, String name) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode direct = node.get(name);
        if (direct != null) {
            return direct;
        }
        var it = node.fields();
        while (it.hasNext()) {
            var e = it.next();
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    // 被 parse() 调用：按候选名顺序取第一个非空文本（如课程取 kcmc/KCNAME/kcname，教师取 xm/XM/jsxm）
    private static String firstText(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode v = field(node, name);
            String s = text(v);
            if (!s.isBlank()) {
                return s.trim();
            }
        }
        return "";
    }

    private static String text(JsonNode v) {
        if (v == null || v.isNull()) {
            return "";
        }
        return v.isValueNode() ? v.asText("") : v.toString();
    }

    // 被 parse() 调用：把 xqj 的「1」「周一」「星期一」等写法转成 1~7，识别不了返回 -1（该课程只记 warning 不导入）
    private static int parseDay(String text) {
        if (text == null) {
            return -1;
        }
        String s = text.trim();
        if (s.isEmpty()) {
            return -1;
        }
        Matcher m = NUMBER.matcher(s);
        if (m.find()) {
            int n = Integer.parseInt(m.group());
            return (n >= 1 && n <= 7) ? n : -1;
        }
        String[] cn = {"一", "二", "三", "四", "五", "六", "日"};
        for (int i = 0; i < cn.length; i++) {
            if (s.contains(cn[i])) {
                return i + 1;
            }
        }
        return -1;
    }

    // 被 parse() 调用：解析 jcs（如「1-2节」「3」）为 [开始节, 结束节]，识别不了返回 [0,0]
    private static int[] parseRange(String text) {
        if (text == null) {
            return new int[]{0, 0};
        }
        String s = text.replace("节", "").trim();
        Matcher m = RANGE.matcher(s);
        if (m.find()) {
            return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
        }
        Matcher n = NUMBER.matcher(s);
        if (n.find()) {
            int v = Integer.parseInt(n.group());
            return new int[]{v, v};
        }
        return new int[]{0, 0};
    }

    /** 解析「1-16周」「1-8周,10-16周」「1-16周(单)」「第1-16周」等 */
    private static List<int[]> parseWeeks(String text) {
        List<int[]> ranges = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return ranges;
        }
        String s = text.replace("，", ",").replace("、", ",").replace("；", ",").replace(";", ",")
                .replace("（", "(").replace("）", ")").replace("第", "").replace("周", "");
        Matcher m = RANGE.matcher(s);
        while (m.find()) {
            int a = Integer.parseInt(m.group(1));
            int b = Integer.parseInt(m.group(2));
            ranges.add(new int[]{Math.min(a, b), Math.max(a, b)});
        }
        String rest = RANGE.matcher(s).replaceAll(" ");
        List<Integer> singles = new ArrayList<>();
        Matcher n = NUMBER.matcher(rest);
        while (n.find()) {
            singles.add(Integer.parseInt(n.group()));
        }
        singles.sort(Integer::compareTo);
        int i = 0;
        while (i < singles.size()) {
            int start = singles.get(i);
            int end = start;
            while (i + 1 < singles.size() && singles.get(i + 1) == end + 1) {
                i++;
                end = singles.get(i);
            }
            ranges.add(new int[]{start, end});
            i++;
        }
        return ranges;
    }

    // 被 parse() 调用：zcd 里出现「单」「双」时定周类型 odd/even，否则 all
    private static String parseWeekType(String text) {
        if (text == null) {
            return "all";
        }
        String s = text.replace("（", "(").replace("）", ")");
        if (s.contains("单")) {
            return "odd";
        }
        if (s.contains("双")) {
            return "even";
        }
        return "all";
    }

    private static double parseDouble(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        Matcher m = Pattern.compile("\\d+(\\.\\d+)?").matcher(text);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    private static String limit(String text, int max) {
        String s = text == null ? "" : text.trim();
        return s.length() <= max ? s : s.substring(0, max);
    }
}