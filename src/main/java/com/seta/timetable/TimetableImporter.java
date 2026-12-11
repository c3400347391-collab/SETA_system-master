package com.seta.timetable;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * 教务系统课表导入解析器。
 *
 * <p>支持两种常见导出形式：</p>
 * <ul>
 *   <li>CSV / 制表符分隔文本（可粘贴，也可上传 .csv/.txt）；</li>
 *   <li>Excel（.xls / .xlsx，使用 Apache POI 读取第一个工作表）。</li>
 * </ul>
 *
 * <p>列顺序（有表头时按表头识别，无表头时按此顺序）：</p>
 * <pre>
 * 课程名称, 教师, 上课班级, 教室, 学分, 星期, 开始节次, 结束节次, 起始周, 结束周, 周类型
 * </pre>
 * <p>也兼容教务系统常见的合并列写法：用「节次」列写 3-4、「周次」列写 1-16周(单)。</p>
 *
 * <p><b>接口链路总览（本类不暴露 URL，只被 TimetableController 调用）：</b></p>
 * <ul>
 *   <li>static/js/timetable.js 的 doImport() → POST /timetable/import
 *       → TimetableController#importTimetable → 本类 {@link #parse(MultipartFile, String, List)}
 *       → 返回 List&lt;Map&gt;（一条 entry 对应 timetable_entry 的一行：course_name/teacher_name/
 *         class_name/classroom/credits/day_of_week/start_section/end_section/start_week/end_week/week_type）</li>
 *   <li>解析失败行写入调用方传入的 errors（页面弹窗「部分行未能导入」列表，最多展示 20 条）</li>
 *   <li>CSV / Excel 两种来源都不落盘，只在内存中转换，最终由 TimetableController 写 timetable_entry</li>
 * </ul>
 */
@Component
public class TimetableImporter {

    private static final int MAX_SECTION = 12;
    private static final int MAX_WEEK = 30;

    private static final Pattern RANGE = Pattern.compile("(\\d+)\\s*[-~至到]\\s*(\\d+)");
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    // 被 TimetableController#importTimetable 调用：有文件按扩展名走 Excel/CSV，否则按粘贴文本解析，
    // 统一交给 toEntries() 转成可写入 timetable_entry 的行；解析告警追加到 errors
    public List<Map<String, Object>> parse(MultipartFile file, String content, List<String> errors)
            throws Exception {
        List<List<String>> rows;
        if (file != null && !file.isEmpty()) {
            String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
            byte[] bytes = file.getBytes();
            if (name.endsWith(".xlsx") || name.endsWith(".xls")) {
                rows = readExcel(new ByteArrayInputStream(bytes));
            } else {
                rows = readCsv(decode(bytes));
            }
        } else {
            rows = readCsv(content == null ? "" : content);
        }
        return toEntries(rows, errors);
    }

    // ==================== 读取 ====================

    // 被 parse() 调用（.xls/.xlsx）：用 POI 读第一个工作表，DataFormatter 统一转成字符串网格
    private List<List<String>> readExcel(InputStream in) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();
            int lastRow = sheet.getLastRowNum();
            int maxCol = 0;
            for (int r = 0; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row != null && row.getLastCellNum() > maxCol) {
                    maxCol = row.getLastCellNum();
                }
            }
            for (int r = 0; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < maxCol; c++) {
                    Cell cell = row == null ? null : row.getCell(c);
                    cells.add(cell == null ? "" : formatter.formatCellValue(cell).trim());
                }
                rows.add(cells);
            }
        }
        return rows;
    }

    // 被 parse() 调用（.csv/.txt/粘贴文本）：去 BOM、中文逗号转英文逗号，按首行判定分隔符（Tab 或逗号）并支持双引号转义
    private List<List<String>> readCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return rows;
        }
        String clean = text.replace("\uFEFF", "").replace('，', ',');
        char delimiter = chooseDelimiter(clean);
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < clean.length() && clean.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == delimiter) {
                row.add(field.toString().trim());
                field.setLength(0);
            } else if (c == '\n') {
                row.add(field.toString().trim());
                addRow(rows, row);
                row = new ArrayList<>();
                field.setLength(0);
            } else if (c != '\r') {
                field.append(c);
            }
        }
        row.add(field.toString().trim());
        addRow(rows, row);
        return rows;
    }

    private char chooseDelimiter(String text) {
        int end = text.indexOf('\n');
        String first = end < 0 ? text : text.substring(0, end);
        int tabs = count(first, '\t');
        int commas = count(first, ',') + count(first, '，');
        if (tabs > 0 && tabs >= commas) {
            return '\t';
        }
        return ',';
    }

    private int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    private void addRow(List<List<String>> rows, List<String> row) {
        boolean allBlank = true;
        for (String cell : row) {
            if (!cell.isBlank()) {
                allBlank = false;
                break;
            }
        }
        if (!allBlank) {
            rows.add(row);
        }
    }

    // 被 readCsv() 调用：先按 BOM 去头试 UTF-8 严格解码，失败再回落 GBK（教务系统导出常见编码）
    private String decode(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("GBK"));
        }
    }

    // ==================== 解析 ====================

    // 被 parse() 调用：识别表头 → 逐行取课程/星期/节次/周次，一个周次区间生成一条 entry；
// 无法识别的行写入 errors（如「第 3 行：无法识别星期「星期八」」），空行直接跳过
    private List<Map<String, Object>> toEntries(List<List<String>> rows, List<String> errors) {
        List<Map<String, Object>> entries = new ArrayList<>();
        if (rows.isEmpty()) {
            errors.add("文件内容为空");
            return entries;
        }
        int headerIndex = findHeader(rows);
        Map<String, Integer> columns = headerIndex >= 0
                ? parseHeader(rows.get(headerIndex)) : null;
        int start = headerIndex >= 0 ? headerIndex + 1 : 0;

        for (int i = start; i < rows.size(); i++) {
            List<String> cells = rows.get(i);
            int line = i + 1;
            String course = cell(cells, columns, "course", 0);
            if (course.isBlank()) {
                // 允许教务系统导出中的空行/说明行
                continue;
            }
            int day = parseDay(cell(cells, columns, "day", 5));
            if (day < 1) {
                errors.add("第" + line + "行：无法识别星期「" + cell(cells, columns, "day", 5) + "」");
                continue;
            }
            String sections = cell(cells, columns, "sections", 6);
            int startSection = parseInt(cell(cells, columns, "start_section", 6), 0);
            int endSection = parseInt(cell(cells, columns, "end_section", 7), 0);
            if (startSection <= 0 && endSection <= 0) {
                int[] range = parseRange(sections);
                startSection = range[0];
                endSection = range[1];
            }
            if (startSection <= 0) {
                startSection = 1;
            }
            if (endSection <= 0) {
                endSection = startSection + 1;
            }
            if (endSection < startSection) {
                int tmp = startSection;
                startSection = endSection;
                endSection = tmp;
            }
            if (startSection < 1 || endSection > MAX_SECTION) {
                errors.add("第" + line + "行：节次超出1~" + MAX_SECTION + "范围");
                continue;
            }

            String weekType = parseWeekType(cell(cells, columns, "week_type", 10));
            String weeksText = cell(cells, columns, "weeks", 8);
            String startWeekText = cell(cells, columns, "start_week", 8);
            String endWeekText = cell(cells, columns, "end_week", 9);
            int startWeek = parseInt(startWeekText, 0);
            int endWeek = parseInt(endWeekText, 0);
            List<int[]> weekRanges;
            boolean pureRange = startWeekText.matches("\\d+") && endWeekText.matches("\\d+");
            if (pureRange && startWeek > 0 && endWeek > 0) {
                weekRanges = new ArrayList<>();
                weekRanges.add(new int[]{Math.min(startWeek, endWeek), Math.max(startWeek, endWeek)});
            } else if (!startWeekText.isBlank() || !endWeekText.isBlank()) {
                weekRanges = parseWeeks(startWeekText + "," + endWeekText);
            } else {
                weekRanges = parseWeeks(weeksText);
            }
            if (weekRanges.isEmpty()) {
                weekRanges.add(new int[]{1, 16});
            }
            if (weekType.isEmpty()) {
                weekType = parseWeekType(weeksText + " " + startWeekText + " " + endWeekText);
            }

            String teacher = limit(cell(cells, columns, "teacher", 1), 20);
            String className = limit(cell(cells, columns, "class_name", 2), 40);
            String classroom = limit(cell(cells, columns, "classroom", 3), 40);
            double credits = parseDouble(cell(cells, columns, "credits", 4));

            for (int[] range : weekRanges) {
                int sw = Math.max(1, range[0]);
                int ew = Math.min(MAX_WEEK, range[1]);
                if (sw > ew) {
                    continue;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("course_name", limit(course, 60));
                entry.put("teacher_name", teacher);
                entry.put("class_name", className);
                entry.put("classroom", classroom);
                entry.put("credits", credits);
                entry.put("day_of_week", day);
                entry.put("start_section", startSection);
                entry.put("end_section", endSection);
                entry.put("start_week", sw);
                entry.put("end_week", ew);
                entry.put("week_type", weekType.isEmpty() ? "all" : weekType);
                entries.add(entry);
            }
        }
        return entries;
    }

    // 被 toEntries() 调用：在前 5 行里找含「课程」的行作为表头，找不到返回 -1（则按固定列序解析）
    private int findHeader(List<List<String>> rows) {
        int limit = Math.min(5, rows.size());
        for (int i = 0; i < limit; i++) {
            for (String cell : rows.get(i)) {
                if (cell != null && cell.contains("课程")) {
                    return i;
                }
            }
        }
        return -1;
    }

    // 被 toEntries() 调用：表头别名映射到内部键（course/teacher/class_name/classroom/credits/day/
// start_section/end_section/sections/start_week/end_week/weeks/week_type），同名列只取第一次出现
    private Map<String, Integer> parseHeader(List<String> header) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String h = header.get(i) == null ? "" : header.get(i).trim();
            if (h.isEmpty()) {
                continue;
            }
            String key = null;
            if (h.contains("课程")) {
                key = "course";
            } else if (h.contains("教师") || h.contains("老师") || h.contains("任课")) {
                key = "teacher";
            } else if (h.contains("班级") || h.contains("教学班")) {
                key = "class_name";
            } else if (h.contains("教室") || h.contains("地点") || h.contains("场地")) {
                key = "classroom";
            } else if (h.contains("学分")) {
                key = "credits";
            } else if (h.contains("星期") || h.contains("周几")) {
                key = "day";
            } else if (h.contains("开始节") || h.contains("起始节")) {
                key = "start_section";
            } else if (h.contains("结束节") || h.contains("终止节")) {
                key = "end_section";
            } else if (h.contains("节次") || h.contains("节")) {
                key = "sections";
            } else if (h.contains("起始周") || h.contains("开始周")) {
                key = "start_week";
            } else if (h.contains("结束周") || h.contains("终止周")) {
                key = "end_week";
            } else if (h.contains("单双") || h.contains("周类型")) {
                key = "week_type";
            } else if (h.contains("周次") || h.contains("周数") || h.contains("周")) {
                key = "weeks";
            }
            if (key != null && !map.containsKey(key)) {
                map.put(key, i);
            }
        }
        return map;
    }

    private String cell(List<String> cells, Map<String, Integer> columns, String key, int fallback) {
        Integer index = columns == null ? null : columns.get(key);
        int i = index == null ? fallback : index;
        if (i < 0 || i >= cells.size()) {
            return "";
        }
        return cells.get(i) == null ? "" : cells.get(i).trim();
    }

    private int parseDay(String text) {
        String s = text.trim().toLowerCase();
        if (s.isEmpty()) {
            return -1;
        }
        Matcher m = NUMBER.matcher(s);
        if (m.find()) {
            int n = Integer.parseInt(m.group());
            return (n >= 1 && n <= 7) ? n : -1;
        }
        if (s.contains("一") || s.contains("mon")) {
            return 1;
        }
        if (s.contains("二") || s.contains("tue")) {
            return 2;
        }
        if (s.contains("三") || s.contains("wed")) {
            return 3;
        }
        if (s.contains("四") || s.contains("thu")) {
            return 4;
        }
        if (s.contains("五") || s.contains("fri")) {
            return 5;
        }
        if (s.contains("六") || s.contains("sat")) {
            return 6;
        }
        if (s.contains("日") || s.contains("天") || s.contains("sun")) {
            return 7;
        }
        return -1;
    }

    private int[] parseRange(String text) {
        Matcher m = RANGE.matcher(text == null ? "" : text);
        if (m.find()) {
            return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
        }
        Matcher n = NUMBER.matcher(text == null ? "" : text);
        if (n.find()) {
            int v = Integer.parseInt(n.group());
            return new int[]{v, v};
        }
        return new int[]{0, 0};
    }

    // 被 toEntries() 调用：把「1-8周,10-16周」「1,3,5周」等写法拆成若干 [起始周, 结束周] 区间（连续单周会合并）
    private List<int[]> parseWeeks(String text) {
        List<int[]> ranges = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return ranges;
        }
        String s = text.replace("，", ",").replace("、", ",").replace("；", ",").replace(";", ",")
                .replace("（", "(").replace("）", ")");
        List<Integer> singles = new ArrayList<>();
        Matcher m = RANGE.matcher(s);
        String rest = s;
        while (m.find()) {
            int a = Integer.parseInt(m.group(1));
            int b = Integer.parseInt(m.group(2));
            ranges.add(new int[]{Math.min(a, b), Math.max(a, b)});
        }
        rest = RANGE.matcher(s).replaceAll(" ");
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

    private String parseWeekType(String text) {
        if (text == null) {
            return "";
        }
        String s = text.trim();
        if (s.contains("单")) {
            return "odd";
        }
        if (s.contains("双")) {
            return "even";
        }
        if (s.contains("全") || s.equalsIgnoreCase("all")) {
            return "all";
        }
        return "";
    }

    private int parseInt(String text, int def) {
        if (text == null || text.isBlank()) {
            return def;
        }
        Matcher m = NUMBER.matcher(text);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group());
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    private double parseDouble(String text) {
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

    private String limit(String text, int max) {
        String s = text == null ? "" : text.trim();
        return s.length() <= max ? s : s.substring(0, max);
    }
}
