package com.seta.timetable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.seta.util.SetaUtil;

import jakarta.servlet.http.HttpSession;

/**
 * 我的课表（学生 / 教师 / 助教）。
 *
 * <p>每个登录账号拥有自己独立的一份课表：学生看「课程 + 教师 + 教室 + 学分」，
 * 教师看「课程 + 教室 + 上课班级 + 学分」。课表按教学周展示，
 * 支持自定义「第 1 周从哪一天开始」以及总周数。</p>
 *
 * <p>录入方式：</p>
 * <ul>
 *   <li>页面手动添加/编辑/删除；</li>
 *   <li>「从教务系统导入」：粘贴或上传教务系统导出的 CSV / Excel，
 *       后端解析后批量写入（字段顺序见页面模板下载）。</li>
 * </ul>
 *
 * <p>端点（新增，不影响既有模块）：</p>
 * <ul>
 *   <li>GET  /timetable/detail?week=     课表数据 + 学期设置 + 当前周</li>
 *   <li>POST /timetable/save             新增/编辑一条课程</li>
 *   <li>POST /timetable/delete           删除一条课程</li>
 *   <li>POST /timetable/setting          设置第 1 周日期与总周数</li>
 *   <li>POST /timetable/import           教务系统导入（multipart）</li>
 *   <li>GET  /timetable/template         下载导入模板 CSV</li>
 *   <li>GET  /timetable/export           导出我的课表 CSV</li>
 * </ul>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>static/timetable.html（学生 / 教师 / 助教共用，角色取 session userType）
 *       → static/js/timetable.js 的 load() → GET /timetable/detail → {@link #detail}
 *       → 查 timetable_entry + timetable_setting → JSON body
 *       {role, current_week, total_weeks, week, entries[], setting, school, max_section} → 渲染周次下拉与 .course-card</li>
 *   <li>static/js/timetable.js 的 openSchoolModal()（「更换学校」）→ GET /timetable/schools → {@link #schools}
 *       → SchoolRegistry#list() 内置清单 → {schools[], current}</li>
 *   <li>static/js/timetable.js 的 saveSchool()（#schoolModal「确定」）→ POST /timetable/school → {@link #school}
 *       → UPSERT timetable_setting.school_key → {school, setting}</li>
 *   <li>static/js/timetable.js 的 loadSyncToken() → GET /timetable/sync-token → {@link #syncToken}
 *       → 写 timetable_sync_token（30 分钟一次性令牌）→ {token, expires_in, api}</li>
 *   <li>教务系统课表页里运行 buildSyncScript() 生成的脚本（隐藏 iframe + form POST）
 *       → POST /timetable/sync → {@link #sync} → ZfsoftTimetableParser 解析 payload
 *       → 批量写 timetable_entry(source='jwglxt') → {imported, skipped, warnings, student_name, student_no, term, msg}</li>
 *   <li>static/js/timetable.js 的 saveEntry()（课程编辑弹窗「保存」）→ POST /timetable/save → {@link #save}
 *       → findConflict 时段冲突校验后写 timetable_entry(source='manual') → 单条课程行 JSON</li>
 *   <li>static/js/timetable.js 的 deleteEntry()（编辑弹窗「删除」）→ POST /timetable/delete → {@link #delete}
 *       → 删 timetable_entry → body 为空串</li>
 *   <li>static/js/timetable.js 的 saveSetting()（「学期设置」弹窗）→ POST /timetable/setting → {@link #setting}
 *       → UPSERT timetable_setting(term_start/total_weeks) → {setting, current_week}</li>
 *   <li>static/js/timetable.js 的 doImport()（「手动导入文件」弹窗，FormData：file/content/mode）
 *       → POST /timetable/import → {@link #importTimetable} → TimetableImporter 解析
 *       → 写 timetable_entry(source='import') → {imported, skipped, errors[]}</li>
 *   <li>static/js/timetable.js 的 doLoginImport()（「添加课表」弹窗）→ POST /timetable/sync-login → {@link #syncByLogin}
 *       → JwglxtClient#fetchTimetable 代登录 + ZfsoftTimetableParser → 写 timetable_entry(source='jwglxt')
 *       → {imported, warnings, student_name, student_no, term, msg}</li>
 *   <li>static/timetable.html 导入弹窗的「导入模板」链接 → GET /timetable/template → {@link #template}
 *       → 直接下载 timetable-template.csv（不查库，未登录时按学生样例输出）</li>
 *   <li>static/timetable.html 工具栏「导出 CSV」链接 → GET /timetable/export → {@link #export}
 *       → timetable_entry 导出为 my-timetable.csv；未登录返回 HTTP 401 空响应</li>
 * </ul>
 */
@RestController
public class TimetableController {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int MAX_SECTION = 12;
    private static final int MAX_WEEK = 30;

    private final JdbcTemplate jdbc;
    private final TimetableImporter importer;
    private final SchoolRegistry schools;
    private final ZfsoftTimetableParser zfsoftParser;
    private final JwglxtClient jwglxt;

    public TimetableController(JdbcTemplate jdbc, TimetableImporter importer,
                               SchoolRegistry schools, ZfsoftTimetableParser zfsoftParser,
                               JwglxtClient jwglxt) {
        this.jdbc = jdbc;
        this.importer = importer;
        this.schools = schools;
        this.zfsoftParser = zfsoftParser;
        this.jwglxt = jwglxt;
    }

    // ==================== 查询 ====================

    // 链路：static/timetable.html 载入 → static/js/timetable.js 的 load() → GET /timetable/detail
    //       → 本方法：按 session 的 userID/userType 取 owner（student/teacher/TA），首次进入的学生由
    //         ensureSchool() 静默写入默认学校（timetable_setting.school_key）
    //       → 查 timetable_entry + timetable_setting，推算当前周，返回 role/entries/setting/school 等 → 渲染周次与 .course-card
    @GetMapping(value = "/timetable/detail", produces = "application/json;charset=UTF-8")
    public Map<String, Object> detail(@RequestParam(value = "week", required = false) Integer week,
                                      HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        Map<String, Object> setting = ensureSchool(owner);
        LocalDate termStart = parseDate(setting.get("term_start"));
        int totalWeeks = intOf(setting.get("total_weeks"), 18);
        int currentWeek = currentWeek(termStart, totalWeeks);
        int selected = week == null ? currentWeek : Math.max(1, Math.min(totalWeeks, week));

        List<Map<String, Object>> entries = jdbc.queryForList(
                "SELECT id, course_name, teacher_name, class_name, classroom, credits, "
                        + "day_of_week, start_section, end_section, start_week, end_week, "
                        + "week_type, source FROM timetable_entry "
                        + "WHERE owner_type = ? AND owner_id = ? ORDER BY day_of_week, start_section, id",
                owner.type, owner.id);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("role", roleOf(owner.type));
        body.put("owner_type", owner.type);
        body.put("owner_id", owner.id);
        body.put("setting", setting);
        body.put("school", schoolOf(setting));
        body.put("current_week", currentWeek);
        body.put("total_weeks", totalWeeks);
        body.put("week", selected);
        body.put("entries", entries);
        body.put("max_section", MAX_SECTION);
        return ok(body);
    }

    // ==================== 学校选择 ====================

    /** 默认学校：学生第一次进入课表页时直接使用（不再弹窗询问） */
    private static final String DEFAULT_SCHOOL = "btsfxy";

    /**
     * 确保学生已有所属学校：首次进入时静默写入默认学校（包头师范学院），
     * 之后可随时在页面右上角「更换学校」里修改。
     */
    private Map<String, Object> ensureSchool(Owner owner) {
        Map<String, Object> setting = setting(owner);
        if (!"student".equals(owner.type)) {
            return setting;
        }
        if (!stringOf(setting.get("school_key")).isEmpty()) {
            return setting;
        }
        if (schools.find(DEFAULT_SCHOOL) == null) {
            return setting;
        }
        int totalWeeks = intOf(setting.get("total_weeks"), 18);
        jdbc.update(
                "INSERT INTO timetable_setting(owner_type, owner_id, total_weeks, school_key, updated_at) "
                        + "VALUES(?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                        + "school_key = VALUES(school_key), updated_at = VALUES(updated_at)",
                owner.type, owner.id, totalWeeks, DEFAULT_SCHOOL, SetaUtil.now());
        return setting(owner);
    }

    /** 可选学校列表（含教务系统地址与是否支持一键同步） */
    // 链路：static/js/timetable.js 的 openSchoolModal()（同步卡片「更换学校」）→ GET /timetable/schools
    //       → 本方法：取 SchoolRegistry#list() 的内置清单（btsfxy 正方教务系统 / manual 手动录入），current 为当前 school_key
    //       → 返回 body：schools[]（key/name/system/system_name/base/login/portal/api/teacher_api/sync）+ current → 渲染 .school-card
    @GetMapping(value = "/timetable/schools", produces = "application/json;charset=UTF-8")
    public Map<String, Object> schools(HttpSession session) {
        Owner owner = owner(session);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schools", schools.list());
        body.put("current", owner == null ? null : stringOf(setting(owner).get("school_key")));
        return ok(body);
    }

    /** 保存所选学校（第一次进入课表页时引导选择） */
    // 链路：static/js/timetable.js 的 saveSchool()（#schoolModal 的「确定」按钮）→ POST /timetable/school
    //       → 本方法：schools.find(key) 校验学校存在（未知返回 601），UPSERT timetable_setting.school_key
    //       → 返回 body：school（学校对象）+ setting（term_start/total_weeks/school_key）→ 页面刷新同步卡片与「从教务系统导入」链接
    @PostMapping(value = "/timetable/school", produces = "application/json;charset=UTF-8")
    public Map<String, Object> school(@RequestBody(required = false) String raw, HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        Map<String, Object> obj = parseJson(raw);
        if (obj == null) {
            return fail(411, "需要JSON数据");
        }
        String key = trim(obj.get("school_key"));
        Map<String, Object> found = schools.find(key);
        if (found == null) {
            return fail(601, "未知的学校：" + key);
        }
        int totalWeeks = intOf(setting(owner).get("total_weeks"), 18);
        jdbc.update(
                "INSERT INTO timetable_setting(owner_type, owner_id, total_weeks, school_key, updated_at) "
                        + "VALUES(?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                        + "school_key = VALUES(school_key), updated_at = VALUES(updated_at)",
                owner.type, owner.id, totalWeeks, key, SetaUtil.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("school", found);
        body.put("setting", setting(owner));
        return ok(body);
    }

    // ==================== 教务系统一键同步 ====================

    /**
     * 发放一次性同步令牌。
     *
     * <p>学生从教务系统页面执行脚本时，浏览器处于教务系统的源（http://222.74.42.218），
     * 无法携带本系统的 Cookie；因此用「令牌 → 账号」映射来识别身份。</p>
     */
    // 链路：static/js/timetable.js 的 loadSyncToken()（同步卡片显示时 / 点「重新生成同步脚本」）→ GET /timetable/sync-token
    //       → 本方法：先删该 owner 旧令牌再写 timetable_sync_token（30 分钟后过期），供教务系统页面脚本免 Cookie 识别身份
    //       → 返回 body：token + expires_in=1800 + api（本校课表接口，供 buildSyncScript() 拼脚本文本）
    @GetMapping(value = "/timetable/sync-token", produces = "application/json;charset=UTF-8")
    public Map<String, Object> syncToken(HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        String token = SetaUtil.randomKey(24);
        jdbc.update("DELETE FROM timetable_sync_token WHERE owner_type = ? AND owner_id = ?",
                owner.type, owner.id);
        jdbc.update("INSERT INTO timetable_sync_token(token, owner_type, owner_id, expires_at) VALUES(?, ?, ?, ?)",
                token, owner.type, owner.id,
                new java.sql.Timestamp(System.currentTimeMillis() + 30 * 60 * 1000L));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", token);
        body.put("expires_in", 1800);
        body.put("api", schools.find(stringOf(setting(owner).get("school_key"))) == null
                ? null : schools.find(stringOf(setting(owner).get("school_key"))).get("api"));
        return ok(body);
    }

    /**
     * 接收教务系统页面回传的课表 JSON 并导入。
     *
     * <p><b>为什么用表单提交而不是 fetch：</b>脚本运行在教务系统的公网页面
     * （http://222.74.42.218），而本系统跑在 localhost；Chrome 的私有网络访问（PNA）
     * 策略会拦截「公网页面 → 127.0.0.1」的 fetch，浏览器直接报
     * {@code Failed to fetch}。表单提交属于页面导航，不受该策略限制，
     * 因此脚本改为「隐藏 iframe + form POST」，这也是本端点同时接受
     * JSON 与 form-urlencoded 两种请求体的原因。</p>
     *
     * <p>该端点允许任意来源调用，只用一次性令牌鉴权（30 分钟过期、用后即删）。</p>
     */
    // 该端点允许任意来源（教务系统域）POST 与预检 OPTIONS 调用，鉴权只依赖下方的一次性令牌
    @CrossOrigin(origins = "*", methods = {org.springframework.web.bind.annotation.RequestMethod.POST,
            org.springframework.web.bind.annotation.RequestMethod.OPTIONS})
    // 链路：教务系统课表页里由 buildSyncScript() 生成的脚本（隐藏 iframe + form POST，公网 → localhost 不能用 fetch）
    //       → POST /timetable/sync → 本方法：只用一次性令牌鉴权（timetable_sync_token，用后即删），兼容 JSON 与 form-urlencoded
    //       → ZfsoftTimetableParser#parse 解析 payload（正方 kbList），mode=replace 先清空，再批量写 timetable_entry(source='jwglxt')
    //       → body：imported/skipped/warnings/student_name/student_no/term/msg（写入 iframe，不跳转页面）
    @PostMapping(value = "/timetable/sync", produces = "application/json;charset=UTF-8")
    public Map<String, Object> sync(@RequestBody(required = false) String raw,
                                    jakarta.servlet.http.HttpServletRequest request) {
        // 1) 先按 JSON 解析（前端 fetch / 手动粘贴 JSON）
        Map<String, Object> obj = parseJson(raw);
        // 2) 不是 JSON 时按 form-urlencoded 解析（同步脚本用隐藏 form 提交）
        if (obj == null && raw != null && raw.contains("=")) {
            obj = new LinkedHashMap<>();
            for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = urlDecode(pair.substring(0, eq));
                String value = urlDecode(pair.substring(eq + 1));
                obj.put(key, value);
            }
        }
        // 3) 再兜底：从 servlet 参数里取（部分容器会先解析 form）
        if (obj == null) {
            String tokenParam = request.getParameter("token");
            if (tokenParam != null) {
                obj = new LinkedHashMap<>();
                obj.put("token", tokenParam);
                obj.put("mode", request.getParameter("mode"));
                obj.put("payload", request.getParameter("payload"));
            }
        }
        if (obj == null) {
            return fail(411, "需要JSON数据");
        }
        String token = trim(obj.get("token"));
        if (token.isEmpty()) {
            return fail(601, "缺少同步令牌，请回到课表页面点击「重新生成同步脚本」");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT owner_type, owner_id, expires_at FROM timetable_sync_token WHERE token = ?", token);
        if (rows.isEmpty()) {
            return fail(603, "同步令牌无效或已被使用，请回到课表页面重新生成");
        }
        Map<String, Object> row = rows.get(0);
        if (expired(row.get("expires_at"))) {
            jdbc.update("DELETE FROM timetable_sync_token WHERE token = ?", token);
            return fail(603, "同步令牌已过期（30 分钟），请回到课表页面重新生成");
        }
        String ownerType = String.valueOf(row.get("owner_type"));
        int ownerId = intOf(row.get("owner_id"), 0);
        jdbc.update("DELETE FROM timetable_sync_token WHERE token = ?", token);

        Object payloadObj = obj.get("payload");
        String payload = payloadObj == null ? null
                : (payloadObj instanceof String s ? s : payloadObj.toString());
        boolean teacher = "teacher".equals(ownerType);
        ZfsoftTimetableParser.Result parsed = zfsoftParser.parse(payload, teacher);

        Map<String, Object> body = new LinkedHashMap<>();
        if (parsed.entries.isEmpty()) {
            body.put("imported", 0);
            body.put("skipped", 0);
            body.put("warnings", parsed.warnings);
            body.put("msg", "没有解析到课程，请确认教务系统页面已登录并显示课表");
            return ok(body);
        }

        String mode = trim(obj.get("mode"));
        if ("replace".equalsIgnoreCase(mode)) {
            jdbc.update("DELETE FROM timetable_entry WHERE owner_type = ? AND owner_id = ?",
                    ownerType, ownerId);
        }
        int imported = 0;
        for (Map<String, Object> entry : parsed.entries) {
            jdbc.update(
                    "INSERT INTO timetable_entry(owner_type, owner_id, course_name, teacher_name, class_name, "
                            + "classroom, credits, day_of_week, start_section, end_section, start_week, end_week, "
                            + "week_type, source, created_at, updated_at) "
                            + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    ownerType, ownerId, entry.get("course_name"), entry.get("teacher_name"),
                    entry.get("class_name"), entry.get("classroom"), entry.get("credits"),
                    entry.get("day_of_week"), entry.get("start_section"), entry.get("end_section"),
                    entry.get("start_week"), entry.get("end_week"), entry.get("week_type"),
                    "jwglxt", SetaUtil.now(), SetaUtil.now());
            imported++;
        }
        body.put("imported", imported);
        body.put("skipped", 0);
        body.put("warnings", parsed.warnings);
        body.put("student_name", parsed.studentName);
        body.put("student_no", parsed.studentNo);
        body.put("term", parsed.termName);
        body.put("msg", "已同步 " + imported + " 条课程");
        return ok(body);
    }

    // ==================== 手动录入 ====================

    // 链路：static/js/timetable.js 的 saveEntry()（课程编辑弹窗「保存」，新增与编辑共用）→ POST /timetable/save
    //       → 本方法：字段校验（validate）→ findConflict 时段冲突（冲突返回 607）→ 有 id 走 UPDATE、否则 INSERT timetable_entry(source='manual')
    //       → 返回 body：该课程最新一行（id/course_name/teacher_name/class_name/classroom/credits/节次/周次/week_type/source）
    //       → 前端随后 load() 重拉整周课表
    @PostMapping(value = "/timetable/save", produces = "application/json;charset=UTF-8")
    public Map<String, Object> save(@RequestBody(required = false) String raw, HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        Map<String, Object> obj = parseJson(raw);
        if (obj == null) {
            return fail(411, "需要JSON数据");
        }
        String courseName = trim(obj.get("course_name"));
        if (courseName.isEmpty()) {
            return fail(601, "课程名称不能为空");
        }
        if (courseName.length() > 60) {
            return fail(601, "课程名称不能超过60个字符");
        }
        int day = intOf(obj.get("day_of_week"), 0);
        int startSection = intOf(obj.get("start_section"), 0);
        int endSection = intOf(obj.get("end_section"), 0);
        int startWeek = intOf(obj.get("start_week"), 0);
        int endWeek = intOf(obj.get("end_week"), 0);
        String weekType = trim(obj.get("week_type"));
        if (weekType.isEmpty()) {
            weekType = "all";
        }
        String error = validate(courseName, day, startSection, endSection, startWeek, endWeek, weekType,
                trim(obj.get("teacher_name")), trim(obj.get("class_name")), trim(obj.get("classroom")),
                obj.get("credits"));
        if (error != null) {
            return fail(601, error);
        }
        double credits = dbl(obj.get("credits"));

        Integer id = obj.get("id") == null ? null : intOf(obj.get("id"), 0);
        // 时间冲突检查：同一时段已有课程则拒绝写入（编辑时排除自己）
        String conflict = findConflict(owner, day, startSection, endSection,
                startWeek, endWeek, weekType, id);
        if (conflict != null) {
            return fail(607, conflict);
        }

        if (id != null && id > 0) {
            int updated = jdbc.update(
                    "UPDATE timetable_entry SET course_name = ?, teacher_name = ?, class_name = ?, "
                            + "classroom = ?, credits = ?, day_of_week = ?, start_section = ?, end_section = ?, "
                            + "start_week = ?, end_week = ?, week_type = ?, updated_at = ? "
                            + "WHERE id = ? AND owner_type = ? AND owner_id = ?",
                    courseName, trim(obj.get("teacher_name")), trim(obj.get("class_name")),
                    trim(obj.get("classroom")), credits, day, startSection, endSection,
                    startWeek, endWeek, weekType, SetaUtil.now(), id, owner.type, owner.id);
            if (updated == 0) {
                return fail(600, "课程不存在或无权修改");
            }
        } else {
            jdbc.update(
                    "INSERT INTO timetable_entry(owner_type, owner_id, course_name, teacher_name, class_name, "
                            + "classroom, credits, day_of_week, start_section, end_section, start_week, end_week, "
                            + "week_type, source, created_at, updated_at) "
                            + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    owner.type, owner.id, courseName, trim(obj.get("teacher_name")), trim(obj.get("class_name")),
                    trim(obj.get("classroom")), credits, day, startSection, endSection,
                    startWeek, endWeek, weekType, "manual", SetaUtil.now(), SetaUtil.now());
            id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Integer.class);
        }
        Map<String, Object> saved = jdbc.queryForMap(
                "SELECT id, course_name, teacher_name, class_name, classroom, credits, day_of_week, "
                        + "start_section, end_section, start_week, end_week, week_type, source "
                        + "FROM timetable_entry WHERE id = ?", id);
        return ok(saved);
    }

    // 链路：static/js/timetable.js 的 deleteEntry()（编辑弹窗「删除」+ confirm）→ POST /timetable/delete
    //       → 本方法：按 id + owner_type + owner_id 删除 timetable_entry，影响 0 行返回 600（不存在或无权删除）
    //       → 返回 body 为空串 → 前端 toast('已删除') 并 load() 刷新
    @PostMapping(value = "/timetable/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody(required = false) String raw, HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        Map<String, Object> obj = parseJson(raw);
        if (obj == null || obj.get("id") == null) {
            return fail(601, "缺少参数：id");
        }
        int id = intOf(obj.get("id"), 0);
        int updated = jdbc.update(
                "DELETE FROM timetable_entry WHERE id = ? AND owner_type = ? AND owner_id = ?",
                id, owner.type, owner.id);
        if (updated == 0) {
            return fail(600, "课程不存在或无权删除");
        }
        return ok("");
    }

    // ==================== 学期设置 ====================

    // 链路：static/js/timetable.js 的 saveSetting()（工具栏「学期设置」→ #settingModal「保存」）→ POST /timetable/setting
    //       → 本方法：校验 term_start（yyyy-MM-dd）与 total_weeks（1~30），UPSERT timetable_setting 的 term_start/total_weeks
    //       → 返回 body：setting + current_week（按新起始日重算）→ 前端把周次切到当前周并 load()
    @PostMapping(value = "/timetable/setting", produces = "application/json;charset=UTF-8")
    public Map<String, Object> setting(@RequestBody(required = false) String raw, HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        Map<String, Object> obj = parseJson(raw);
        if (obj == null) {
            return fail(411, "需要JSON数据");
        }
        String termStart = trim(obj.get("term_start"));
        LocalDate start = null;
        if (!termStart.isEmpty()) {
            try {
                start = LocalDate.parse(termStart, DATE);
            } catch (Exception e) {
                return fail(601, "第1周日期格式应为 yyyy-MM-dd");
            }
        }
        int totalWeeks = intOf(obj.get("total_weeks"), 18);
        if (totalWeeks < 1 || totalWeeks > MAX_WEEK) {
            return fail(601, "总周数必须在1~" + MAX_WEEK + "之间");
        }
        jdbc.update(
                "INSERT INTO timetable_setting(owner_type, owner_id, term_start, total_weeks, updated_at) "
                        + "VALUES(?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                        + "term_start = VALUES(term_start), total_weeks = VALUES(total_weeks), "
                        + "updated_at = VALUES(updated_at)",
                owner.type, owner.id, start == null ? null : java.sql.Date.valueOf(start), totalWeeks,
                SetaUtil.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("setting", setting(owner));
        body.put("current_week", currentWeek(start, totalWeeks));
        return ok(body);
    }

    // ==================== 教务系统导入 ====================

    // 链路：static/js/timetable.js 的 doImport()（工具栏「手动导入文件」→ #importModal「开始导入」，FormData：file/content/mode）
    //       → POST /timetable/import → 本方法：TimetableImporter#parse 解析 CSV/Excel/粘贴文本
    //       → mode=replace 时先清空该 owner 课表，再逐条 INSERT timetable_entry(source='import')（不做时段冲突校验）
    //       → 返回 body：imported/skipped（解析失败行数）/errors[]（最多前 20 条）→ 弹窗展示并 load()
    @PostMapping(value = "/timetable/import", produces = "application/json;charset=UTF-8")
    public Map<String, Object> importTimetable(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "content", required = false) String content,
            @RequestParam(value = "mode", required = false, defaultValue = "append") String mode,
            HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        if ((file == null || file.isEmpty()) && (content == null || content.isBlank())) {
            return fail(601, "请上传教务系统导出的文件，或粘贴课表文本");
        }
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> rows;
        try {
            rows = importer.parse(file, content, errors);
        } catch (Exception e) {
            return fail(602, "导入文件解析失败：" + e.getMessage());
        }
        if (rows.isEmpty()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("imported", 0);
            body.put("skipped", 0);
            body.put("errors", errors);
            return ok(body);
        }
        if ("replace".equalsIgnoreCase(mode)) {
            jdbc.update("DELETE FROM timetable_entry WHERE owner_type = ? AND owner_id = ?",
                    owner.type, owner.id);
        }
        int imported = 0;
        for (Map<String, Object> row : rows) {
            jdbc.update(
                    "INSERT INTO timetable_entry(owner_type, owner_id, course_name, teacher_name, class_name, "
                            + "classroom, credits, day_of_week, start_section, end_section, start_week, end_week, "
                            + "week_type, source, created_at, updated_at) "
                            + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    owner.type, owner.id, row.get("course_name"), row.get("teacher_name"), row.get("class_name"),
                    row.get("classroom"), row.get("credits"), row.get("day_of_week"), row.get("start_section"),
                    row.get("end_section"), row.get("start_week"), row.get("end_week"), row.get("week_type"),
                    "import", SetaUtil.now(), SetaUtil.now());
            imported++;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("imported", imported);
        body.put("skipped", errors.size());
        body.put("errors", errors.size() > 20 ? errors.subList(0, 20) : errors);
        return ok(body);
    }

    /**
     * 一键导入：用学生在教务系统的账号密码，由后端登录并直接写入课表。
     *
     * <p><b>密码只在本次请求内存中用于向学校系统登录，不落库、不写日志、不回显。</b>
     * 若学校启用了验证码，会返回提示让用户改用「同步脚本」。</p>
     */
    // 链路：static/js/timetable.js 的 doLoginImport()（工具栏「添加课表」→ #loginImportModal「登录并导入课表」）
    //       → POST /timetable/sync-login → 本方法：要求所选学校支持一键同步（SchoolRegistry 的 sync=true，否则 601）
    //       → JwglxtClient#fetchTimetable 代学生登录正方教务系统取 kbList → ZfsoftTimetableParser 解析
    //       → 写 timetable_entry(source='jwglxt')（mode 非 append 时先清空）；登录失败 604、异常 605，密码不落库不回显
    @PostMapping(value = "/timetable/sync-login", produces = "application/json;charset=UTF-8")
    public Map<String, Object> syncByLogin(@RequestBody(required = false) String raw, HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return fail(410, "没有登录的学生或教师");
        }
        Map<String, Object> obj = parseJson(raw);
        if (obj == null) {
            return fail(411, "需要JSON数据");
        }
        String username = trim(obj.get("username"));
        String password = obj.get("password") == null ? "" : String.valueOf(obj.get("password"));
        if (username.isEmpty()) {
            return fail(601, "请输入教务系统账号");
        }
        if (password.isEmpty()) {
            return fail(601, "请输入教务系统密码");
        }
        if (password.length() > 64) {
            return fail(601, "密码长度异常");
        }

        Map<String, Object> school = schools.find(stringOf(setting(owner).get("school_key")));
        if (school == null || !Boolean.TRUE.equals(school.get("sync"))) {
            return fail(601, "当前学校不支持一键导入，请使用「手动导入文件」或「同步脚本」");
        }
        String base = stringOf(school.get("base"));
        if (base.isEmpty()) {
            return fail(601, "学校教务系统地址未配置");
        }

        boolean teacher = "teacher".equals(owner.type);
        ZfsoftTimetableParser.Result parsed;
        try {
            parsed = jwglxt.fetchTimetable(base, username, password, teacher, zfsoftParser);
        } catch (JwglxtClient.LoginException e) {
            // 只返回可展示的提示，绝不回显密码
            return fail(604, e.getMessage());
        } catch (Exception e) {
            return fail(605, "登录教务系统时发生异常：" + e.getClass().getSimpleName());
        }

        if (parsed.entries.isEmpty()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("imported", 0);
            body.put("warnings", parsed.warnings);
            body.put("msg", "登录成功，但没有解析到课程（可能本学期无课表）");
            return ok(body);
        }

        String mode = trim(obj.get("mode"));
        if (!"append".equalsIgnoreCase(mode)) {
            jdbc.update("DELETE FROM timetable_entry WHERE owner_type = ? AND owner_id = ?",
                    owner.type, owner.id);
        }
        int imported = 0;
        for (Map<String, Object> entry : parsed.entries) {
            jdbc.update(
                    "INSERT INTO timetable_entry(owner_type, owner_id, course_name, teacher_name, class_name, "
                            + "classroom, credits, day_of_week, start_section, end_section, start_week, end_week, "
                            + "week_type, source, created_at, updated_at) "
                            + "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    owner.type, owner.id, entry.get("course_name"), entry.get("teacher_name"),
                    entry.get("class_name"), entry.get("classroom"), entry.get("credits"),
                    entry.get("day_of_week"), entry.get("start_section"), entry.get("end_section"),
                    entry.get("start_week"), entry.get("end_week"), entry.get("week_type"),
                    "jwglxt", SetaUtil.now(), SetaUtil.now());
            imported++;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("imported", imported);
        body.put("warnings", parsed.warnings);
        body.put("student_name", parsed.studentName);
        body.put("student_no", parsed.studentNo);
        body.put("term", parsed.termName);
        body.put("msg", "已导入 " + imported + " 条课程");
        return ok(body);
    }

    // ==================== 模板 / 导出 ====================

    // 链路：static/timetable.html 导入弹窗里的「导入模板」链接（href="timetable/template"）→ GET /timetable/template
    //       → 本方法：按角色（未登录按学生）生成表头 + 两行样例，列顺序与 TimetableImporter 一致，带 UTF-8 BOM
    //       → 直接下载 timetable-template.csv，不查库、不写库、不校验登录
    @GetMapping("/timetable/template")
    public ResponseEntity<byte[]> template(HttpSession session) {
        Owner owner = owner(session);
        String role = owner == null ? "student" : roleOf(owner.type);
        String header = "课程名称,教师,上课班级,教室,学分,星期,开始节次,结束节次,起始周,结束周,周类型";
        String sample1;
        String sample2;
        if ("student".equals(role)) {
            sample1 = "软件需求工程,王文忠,,教学楼A101,4.0,周一,1,2,1,16,全周";
            sample2 = "计算机网络,陈超,,教学楼A205,2.0,周三,3,4,1,16,单周";
        } else {
            sample1 = "软件需求工程,,软件工程2101班,教学楼A101,4.0,周一,1,2,1,16,全周";
            sample2 = "计算机网络,,计算机2102班,教学楼A205,2.0,周三,3,4,1,16,单周";
        }
        String csv = "\uFEFF" + header + "\r\n" + sample1 + "\r\n" + sample2 + "\r\n";
        return csvResponse(csv, "timetable-template.csv");
    }

    // 链路：static/timetable.html 工具栏「导出 CSV」链接（&lt;a href="timetable/export"&gt;，浏览器直接导航）→ GET /timetable/export
    //       → 本方法：按 session owner 查 timetable_entry，星期与周类型转中文后拼 CSV（UTF-8 BOM）
    //       → 下载 my-timetable.csv；未登录直接返回 HTTP 401 空响应（页面无提示）
    @GetMapping("/timetable/export")
    public ResponseEntity<byte[]> export(HttpSession session) {
        Owner owner = owner(session);
        if (owner == null) {
            return ResponseEntity.status(401).build();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT course_name, teacher_name, class_name, classroom, credits, day_of_week, "
                        + "start_section, end_section, start_week, end_week, week_type "
                        + "FROM timetable_entry WHERE owner_type = ? AND owner_id = ? "
                        + "ORDER BY day_of_week, start_section", owner.type, owner.id);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("课程名称,教师,上课班级,教室,学分,星期,开始节次,结束节次,起始周,结束周,周类型\r\n");
        for (Map<String, Object> row : rows) {
            sb.append(csv(row.get("course_name"))).append(',')
                    .append(csv(row.get("teacher_name"))).append(',')
                    .append(csv(row.get("class_name"))).append(',')
                    .append(csv(row.get("classroom"))).append(',')
                    .append(row.get("credits")).append(',')
                    .append(dayName(intOf(row.get("day_of_week"), 1))).append(',')
                    .append(row.get("start_section")).append(',')
                    .append(row.get("end_section")).append(',')
                    .append(row.get("start_week")).append(',')
                    .append(row.get("end_week")).append(',')
                    .append(weekTypeName(String.valueOf(row.get("week_type")))).append("\r\n");
        }
        return csvResponse(sb.toString(), "my-timetable.csv");
    }

    // ==================== 内部工具 ====================

    // 被 detail()/school()/syncToken()/syncByLogin()/ensureSchool() 调用：
    // 读 timetable_setting（term_start 格式化为 yyyy-MM-dd、total_weeks、school_key），无记录时给 18 周默认值
    private Map<String, Object> setting(Owner owner) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT DATE_FORMAT(term_start,'%Y-%m-%d') AS term_start, total_weeks, school_key "
                        + "FROM timetable_setting WHERE owner_type = ? AND owner_id = ?",
                owner.type, owner.id);
        Map<String, Object> setting = new LinkedHashMap<>();
        if (rows.isEmpty()) {
            setting.put("term_start", null);
            setting.put("total_weeks", 18);
            setting.put("school_key", null);
        } else {
            setting.put("term_start", rows.get(0).get("term_start"));
            setting.put("total_weeks", rows.get(0).get("total_weeks"));
            setting.put("school_key", rows.get(0).get("school_key"));
        }
        return setting;
    }

    /** 当前已选学校的完整信息（未选择时为 null） */
    private Map<String, Object> schoolOf(Map<String, Object> setting) {
        String key = stringOf(setting.get("school_key"));
        return key.isEmpty() ? null : schools.find(key);
    }

    private static String stringOf(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** form-urlencoded 解码（%XX 与 +） */
    private static String urlDecode(String value) {
        try {
            return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }

    /**
     * 判断令牌是否过期。
     * 不同驱动/配置下 DATETIME 可能映射为 Timestamp、LocalDateTime 或 Date，
     * 这里统一处理，避免 ClassCastException。
     */
    private static boolean expired(Object value) {
        if (value == null) {
            return false;
        }
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        if (value instanceof java.time.LocalDateTime ldt) {
            return ldt.isBefore(now);
        }
        if (value instanceof java.sql.Timestamp ts) {
            return ts.toLocalDateTime().isBefore(now);
        }
        if (value instanceof java.util.Date d) {
            return d.getTime() < System.currentTimeMillis();
        }
        if (value instanceof CharSequence s) {
            try {
                return java.time.LocalDateTime.parse(String.valueOf(s).replace(' ', 'T'))
                        .isBefore(now);
            } catch (Exception ignored) {
                return false;
            }
        }
        return false;
    }

    // 被 detail()/setting() 调用：按 term_start 到今天的天数整除 7 算教学周，未设置起始日则固定第 1 周
    private int currentWeek(LocalDate termStart, int totalWeeks) {
        if (termStart == null) {
            return 1;
        }
        long days = ChronoUnit.DAYS.between(termStart, LocalDate.now());
        if (days < 0) {
            return 1;
        }
        int week = (int) (days / 7) + 1;
        return Math.max(1, Math.min(totalWeeks, week));
    }

    private static LocalDate parseDate(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(String.valueOf(value).substring(0, 10), DATE);
        } catch (Exception e) {
            return null;
        }
    }

    // 被 save() 调用：校验星期 1~7、节次 1~12、周次 1~30、周类型 all/odd/even、名称长度与学分 0~20，通过返回 null
    private static String validate(String courseName, int day, int startSection, int endSection,
                                   int startWeek, int endWeek, String weekType, String teacher,
                                   String className, String classroom, Object credits) {
        if (day < 1 || day > 7) {
            return "星期必须在1~7之间";
        }
        if (startSection < 1 || endSection > MAX_SECTION || startSection > endSection) {
            return "节次必须在1~" + MAX_SECTION + "之间，且开始节次不能大于结束节次";
        }
        if (startWeek < 1 || endWeek > MAX_WEEK || startWeek > endWeek) {
            return "周次必须在1~" + MAX_WEEK + "之间，且起始周不能大于结束周";
        }
        if (!"all".equals(weekType) && !"odd".equals(weekType) && !"even".equals(weekType)) {
            return "周类型只能是全周、单周或双周";
        }
        if (teacher.length() > 20 || className.length() > 40 || classroom.length() > 40) {
            return "教师、班级或教室名称过长";
        }
        double c = dbl(credits);
        if (c < 0 || c > 20) {
            return "学分必须在0~20之间";
        }
        return null;
    }

    private static String roleOf(String ownerType) {
        return "student".equals(ownerType) ? "student" : "teacher";
    }

    /**
     * 检查同一时段是否已有课程。
     *
     * <p>冲突条件（三者同时满足）：</p>
     * <ol>
     *   <li>同一天；</li>
     *   <li>节次区间有交集；</li>
     *   <li>周次区间有交集，且不是「单周 vs 双周」这种互斥组合。</li>
     * </ol>
     *
     * @return 冲突描述（直接面向用户），无冲突返回 null
     */
    private String findConflict(Owner owner, int day, int startSection, int endSection,
                                int startWeek, int endWeek, String weekType, Integer excludeId) {
        String sql = "SELECT id, course_name, start_section, end_section, start_week, end_week, week_type "
                + "FROM timetable_entry WHERE owner_type = ? AND owner_id = ? AND day_of_week = ? "
                + "AND start_section <= ? AND end_section >= ?";
        List<Map<String, Object>> rows;
        if (excludeId != null && excludeId > 0) {
            sql += " AND id <> ?";
            rows = jdbc.queryForList(sql, owner.type, owner.id, day, endSection, startSection, excludeId);
        } else {
            rows = jdbc.queryForList(sql, owner.type, owner.id, day, endSection, startSection);
        }
        for (Map<String, Object> row : rows) {
            int otherStart = intOf(row.get("start_week"), 1);
            int otherEnd = intOf(row.get("end_week"), 1);
            int overlapStart = Math.max(startWeek, otherStart);
            int overlapEnd = Math.min(endWeek, otherEnd);
            if (overlapStart > overlapEnd) {
                continue;
            }
            String otherType = stringOf(row.get("week_type"));
            if (weekTypesExclusive(weekType, otherType)) {
                continue;
            }
            String otherName = stringOf(row.get("course_name"));
            int os = intOf(row.get("start_section"), 1);
            int oe = intOf(row.get("end_section"), 1);
            String sectionText = os == oe ? ("第" + os + "节") : ("第" + os + "-" + oe + "节");
            String weekText = weekTypeName(otherType).equals("全周")
                    ? (otherStart + "-" + otherEnd + "周")
                    : (otherStart + "-" + otherEnd + "周 " + weekTypeName(otherType));
            return "时间冲突：" + dayName(day) + (startSection == endSection
                    ? ("第" + startSection + "节")
                    : ("第" + startSection + "-" + endSection + "节"))
                    + " 与「" + otherName + "」（" + dayName(day) + " " + sectionText
                    + "，" + weekText + "）重叠，请调整节次或周次";
        }
        return null;
    }

    /** 单周与双周永远不会同时上课，不构成冲突 */
    private static boolean weekTypesExclusive(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return ("odd".equals(a) && "even".equals(b)) || ("even".equals(a) && "odd".equals(b));
    }

    private static String dayName(int day) {
        return new String[]{"", "周一", "周二", "周三", "周四", "周五", "周六", "周日"}[day];
    }

    private static String weekTypeName(String type) {
        if ("odd".equals(type)) {
            return "单周";
        }
        if ("even".equals(type)) {
            return "双周";
        }
        return "全周";
    }

    // 被 template()/export() 调用：按 UTF-8 编码 CSV 字节，设置 application/octet-stream + attachment 下载头
    private static ResponseEntity<byte[]> csvResponse(String csv, String filename) {
        byte[] data = csv.getBytes(Charset.forName("UTF-8"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set("Content-Disposition", "attachment; filename=" + filename);
        return new ResponseEntity<>(data, headers, org.springframework.http.HttpStatus.OK);
    }

    private static String csv(Object v) {
        String s = v == null ? "" : String.valueOf(v);
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static Map<String, Object> parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return SetaUtil.parseJson(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private static String trim(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static int intOf(Object v, int def) {
        if (v == null) {
            return def;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return (int) Double.parseDouble(String.valueOf(v).trim());
        } catch (Exception e) {
            return def;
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

    private static Map<String, Object> ok(Object body) {
        return SetaUtil.json("code", 0, "msg", "ok", "body", body);
    }

    private static Map<String, Object> fail(int code, String msg) {
        return SetaUtil.json("code", code, "msg", msg, "body", "");
    }

    private static Owner owner(HttpSession session) {
        Object id = session.getAttribute("userID");
        Object type = session.getAttribute("userType");
        if (id == null || type == null) {
            return null;
        }
        String t = String.valueOf(type);
        if (!"student".equals(t) && !"teacher".equals(t) && !"TA".equals(t)) {
            return null;
        }
        return new Owner(t, ((Number) id).intValue());
    }

    private static final class Owner {
        final String type;
        final int id;

        Owner(String type, int id) {
            this.type = type;
            this.id = id;
        }
    }
}
