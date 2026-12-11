package com.seta.home;

import com.seta.util.JsPageUtil;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 根目录游客页面控制器。
 *
 * <p>本控制器负责以下游客/留言页面（URL 统一使用无扩展名形式）：</p>
 * <ul>
 *   <li>courseInfo —— 游客浏览课程详情（?name=课程名），按课程名模糊查询 course 表</li>
 *   <li>teacherInfo —— 游客浏览教师详情（?name=教师名），按教师名精确查询 teacher 表</li>
 *   <li>leaveMessage —— 游客留言（POST email/message_text），写入 passby_message</li>
 *   <li>ManagePassbyMsg —— 管理员查看游客留言列表（页面只有列表+删除链接，
 *       <b>不含</b>通过留言重置密码的逻辑）</li>
 *   <li>deletePMsg —— 管理员删除留言（页面内直接执行
 *       delete from passby_message where pmid=?，<b>并非</b>调用
 *       delete_message_by_pmid —— 该函数实现是 select 查询而非真删且从未被任何页面调用，
 *       见 {@link #deleteMessageByPmid} 注释说明）</li>
 * </ul>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>游客首页 static/index.html 课程卡片“查看课程详情”（href="courseInfo?name=软件需求工程" 等）
 *       → GET /courseInfo → {@link #courseInfo} → 查 course（coname like '%name%' 取第一条）
 *       → 模板 templates/home/courseInfo.html（model.course）；查不到时 404 + errorMessage</li>
 *   <li>GET /teacherInfo → {@link #teacherInfo} → 查 teacher（name 精确匹配，无记录回落 teacher_intro）
 *       → 模板 templates/home/teacherInfo.html（model.teacher）；当前 static/index.html 的教师卡片
 *       指向学院外部链接，本页仅支持地址栏/外部链接直接访问</li>
 *   <li>courseInfo.html / teacherInfo.html / static/index.html / static/student/Course_detail.html 的
 *       “游客留言”弹窗表单（#leaveMessage，字段 email、message_text）
 *       → POST /leaveMessage → {@link #leaveMessage} → INSERT passby_message
 *       → 返回 JS：alert('留言成功'/'留言失败') + history.go(-1)，无需登录</li>
 *   <li>管理员后台 admin/admin_main.html 功能卡、admin/fragments.html 侧栏、bbs/manage.html 顶部导航的“留言管理”
 *       → GET /ManagePassbyMsg → {@link #managePassbyMsg}（session userType='admin' 校验）
 *       → 查 passby_message 全量 → 模板 templates/home/ManagePassbyMsg.html（model.rows）</li>
 *   <li>ManagePassbyMsg.html 每张留言卡的“删除”链接（th:href="'deletePMsg?pmid='+…"）
 *       → GET /deletePMsg?pmid= → {@link #deletePMsg} → DELETE passby_message
 *       → JS alert('删除留言成功'/'删除留言失败') + history.go(-1)</li>
 * </ul>
 * <p>说明：本类方法多返回 {@code Object}（String 视图名或 JsPageUtil 生成的 HTML 脚本），
 * 校验失败时用 JS alert/跳转而非 JSON。</p>
 */
@Controller
public class HomePageController {

    private final JdbcTemplate jdbc;

    public HomePageController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================================================================
    // courseInfo —— 游客课程详情
    // ==================================================================

    /**
     * 课程详情页：
     * <ul>
     *   <li>get_course_info_by_name：select * from course where coname like '%name%'
     *       （模糊查询），取第一条；查不到时 new courseInfo(16 个空串)——页面各字段显示为空</li>
     *   <li>注意学期字段：DB 列名为 semster（原建库脚本的拼写），展示键为 semester</li>
     *   <li>name 未传时按 like "%%" 匹配全部课程取第一条（此处以空串等效）</li>
     * </ul>
     */
    // 链路：static/index.html 课程卡片“查看课程详情”（courseInfo?name=软件需求工程 / 软件测试技术）
    //       → GET /courseInfo?name=（缺省 name 时 like '%%' 命中第一条课程）
    //       → 本方法查 course 表 15 个字段 → 模板 home/courseInfo.html（model.course）
    //       → 查不到：HTTP 404 + errorMessage「未找到该课程…」；游客无需登录
    @GetMapping("/courseInfo")
    public String courseInfo(@RequestParam(required = false) String name, Map<String, Object> model,
                             HttpServletResponse response) {
        String key = name == null ? "" : name; // 未传参数时用空串，等价于 like "%%"
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from course where coname like ?", "%" + key + "%");
        Map<String, Object> course = emptyCourse();
        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            course.put("coname", str(row.get("coname")));
            course.put("coname_en", str(row.get("coname_en")));
            course.put("cocode", str(row.get("cocode")));
            course.put("cotype", str(row.get("cotype")));
            course.put("semester", str(row.get("semster"))); // DB 列名即为 semster（原库拼写）
            course.put("textbook", str(row.get("textbook")));
            course.put("college", str(row.get("college")));
            course.put("credit", str(row.get("credit")));
            course.put("week_learn_time", str(row.get("week_learn_time")));
            course.put("weight", str(row.get("weight")));
            course.put("pre_learning", str(row.get("pre_learning")));
            course.put("plan", str(row.get("plan")));
            course.put("background", str(row.get("background")));
            course.put("assessment", str(row.get("assessment")));
            course.put("project_info", str(row.get("project_info")));
        }
        model.put("course", course);
        if (rows.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.put("errorMessage", "未找到该课程，请返回首页选择已有课程。");
        }
        return "home/courseInfo";
    }

    /** Object → String（null 转空串） */
    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 空课程对象（16 个字段全空串，用于查不到课程时的渲染） */
    private Map<String, Object> emptyCourse() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : new String[]{"coname", "coname_en", "cocode", "cotype", "semester",
                "textbook", "college", "credit", "week_learn_time", "weight", "pre_learning",
                "plan", "background", "assessment", "project_info"}) {
            m.put(k, "");
        }
        return m;
    }

    // ==================================================================
    // teacherInfo —— 游客教师详情
    // ==================================================================

    /**
     * 教师详情页：
     * <ul>
     *   <li>get_teacher_info_by(name,"name")：select * from teacher where name='?'（精确匹配），
     *       取第一条；查不到时 new teacherInfo(16 个空串)</li>
     *   <li>性别转换：M→"男"，其他→"女"</li>
     * </ul>
     */
    // 链路：无页面内链接（首页教师卡片已改为学院外链，teacherInfo?name= 入口不再展示），
    //       仅地址栏/外部链接访问 → GET /teacherInfo?name=（name 精确匹配）
    //       → 本方法先查 teacher，无记录回落 teacher_intro → 模板 home/teacherInfo.html
    //       → 游客无需登录，gender 为 M 显示“男”其余“女”；查不到时各字段为空串
    @GetMapping("/teacherInfo")
    public String teacherInfo(@RequestParam(required = false) String name, Map<String, Object> model) {
        String key = name == null ? "" : name; // 未传参数时 where name=""，查不到走空对象
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select * from teacher where name=?", key);
        if (rows.isEmpty()) {
            // 首页「教师介绍」的展示资料单独存放在 teacher_intro（不是登录账号），此处回落查询
            rows = jdbc.queryForList("select * from teacher_intro where name=?", key);
        }
        Map<String, Object> teacher = emptyTeacher();
        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            teacher.put("name", str(row.get("name")));
            // gender == 'M' → "男"，否则 "女"
            teacher.put("gender", "M".equals(row.get("gender")) ? "男" : "女");
            teacher.put("phone", str(row.get("phone")));
            teacher.put("email", str(row.get("email")));
            teacher.put("college", str(row.get("college")));
            teacher.put("department", str(row.get("department")));
            teacher.put("position", str(row.get("position")));
            teacher.put("education", str(row.get("education")));
            teacher.put("direction", str(row.get("direction")));
            teacher.put("past_evaluation", str(row.get("past_evaluation")));
            teacher.put("desc_achive", str(row.get("desc_achive")));
            teacher.put("desc_teach_type", str(row.get("desc_teach_type")));
            teacher.put("desc_publish", str(row.get("desc_publish")));
            teacher.put("desc_honor", str(row.get("desc_honor")));
            teacher.put("desc_more", str(row.get("desc_more")));
        }
        model.put("teacher", teacher);
        return "home/teacherInfo";
    }

    /** 空教师对象（15 个字段全空串，用于查不到教师时的渲染） */
    private Map<String, Object> emptyTeacher() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : new String[]{"name", "gender", "phone", "email", "college", "department",
                "position", "education", "direction", "past_evaluation", "desc_achive",
                "desc_teach_type", "desc_publish", "desc_honor", "desc_more"}) {
            m.put(k, "");
        }
        return m;
    }

    // ==================================================================
    // leaveMessage —— 游客留言
    // ==================================================================

    /**
     * 游客留言（courseInfo/teacherInfo 页弹窗表单的提交目标）。
     * 处理流程：POST email/message_text → 写入
     * passby_message(email, message) values(?,?)；
     * 成功 alert('留言成功')、失败 alert('留言失败')，均 history.go(-1)。无需登录。
     */
    // 链路：home/courseInfo.html、home/teacherInfo.html、static/index.html、static/student/Course_detail.html
    //       的“游客留言”弹窗 → #sendMessage 提交 #leaveMessage 表单
    //       → POST /leaveMessage（字段 email、message_text，后者必须显式绑定）
    //       → 本方法 INSERT passby_message(email, message)
    //       → JsPageUtil 输出 alert('留言成功'/'留言失败') + history.go(-1)；无需登录
    @PostMapping("/leaveMessage")
    public Object leaveMessage(@RequestParam(required = false) String email,
                               // 原前端表单字段名为 message_text（index / Course_detail.html 等），
                               // 必须显式绑定该名，否则留言内容取不到（表单字段名 message_text）
                               @RequestParam(value = "message_text", required = false) String messageText) {
        try {
            jdbc.update("insert into passby_message(email, message) values(?,?)", email, messageText);
            return JsPageUtil.html(JsPageUtil.alertGoBack("留言成功"));
        } catch (Exception e) {
            return JsPageUtil.html(JsPageUtil.alertGoBack("留言失败"));
        }
    }

    // ==================================================================
    // ManagePassbyMsg —— 管理员查看游客留言
    // ==================================================================

    /**
     * 留言管理页：
     * <ul>
     *   <li>会话判断用主站/管理员键 userType/userName/userID，缺任一或 userType≠'admin'
     *       均 alert('管理员请先登录') 跳 ../admin/admin_login</li>
     *   <li>select * from passby_message 全量列出，每行附删除链接
     *       deletePMsg?pmid=留言ID。页面无重置密码逻辑</li>
     * </ul>
     */
    // 链路：admin/admin_main.html 功能卡、admin/fragments.html 侧栏、bbs/manage.html 顶部导航的“留言管理”
    //       → GET /ManagePassbyMsg
    //       → 本方法校验 session userType/userName/userID 且 userType='admin'
    //       → 通过：查 passby_message 全量 → 模板 home/ManagePassbyMsg.html（model.rows）；
    //         不通过：JS alert('管理员请先登录') 跳 ../admin/admin_login
    @GetMapping("/ManagePassbyMsg")
    public Object managePassbyMsg(HttpSession session, Map<String, Object> model) {
        Object userType = session.getAttribute("userType");
        Object userName = session.getAttribute("userName");
        Object userID = session.getAttribute("userID");
        if (userType == null || userName == null || userID == null || !"admin".equals(userType)) {
            return JsPageUtil.html(JsPageUtil.alertTo("管理员请先登录", "../admin/admin_login"));
        }
        model.put("rows", jdbc.queryForList("select * from passby_message"));
        return "home/ManagePassbyMsg";
    }

    // ==================================================================
    // deletePMsg —— 管理员删除留言
    // ==================================================================

    /**
     * 删除留言：
     * <ul>
     *   <li>会话判断用主站/管理员键，缺任一：alert('请先登录') 跳 /admin/admin_login
     *       （此处为绝对路径）</li>
     *   <li>identity='admin' 时执行 <b>delete from passby_message where pmid=?</b>（真删除），
     *       成功 alert('删除留言成功')、失败 alert('删除留言失败')，均 history.go(-1)</li>
     *   <li>非 admin 身份无任何输出</li>
     * </ul>
     * <p>说明：私有方法 delete_message_by_pmid 的实现是
     * select 查询而非删除（见下方 {@link #deleteMessageByPmid}），且 deletePMsg
     * 实际并未调用它——本端点按页面真实行为实现为真删除。</p>
     */
    // 链路：home/ManagePassbyMsg.html 每张留言卡的“删除”链接
    //       th:href="'deletePMsg?pmid='+${row['pmid']}"（onclick confirm 二次确认）
    //       → GET /deletePMsg?pmid= → 本方法 DELETE passby_message WHERE pmid=?
    //       → JS alert('删除留言成功'/'删除留言失败') + history.go(-1)；缺会话时跳 /admin/admin_login
    @GetMapping("/deletePMsg")
    public Object deletePMsg(@RequestParam(required = false) Integer pmid, HttpSession session) {
        Object userType = session.getAttribute("userType");
        Object userName = session.getAttribute("userName");
        Object userID = session.getAttribute("userID");
        if (userType == null || userName == null || userID == null) {
            return JsPageUtil.html(JsPageUtil.alertTo("请先登录", "/admin/admin_login"));
        }
        if ("admin".equals(userType)) {
            try {
                jdbc.update("delete from passby_message where pmid=?", pmid);
                return JsPageUtil.html(JsPageUtil.alertGoBack("删除留言成功"));
            } catch (Exception e) {
                return JsPageUtil.html(JsPageUtil.alertGoBack("删除留言失败"));
            }
        }
        return JsPageUtil.html(""); // 非 admin 身份无输出
    }

    /**
     * delete_message_by_pmid —— 保留其<b>查询</b>行为。
     *
     * <p>实现：select * from passby_message where pmid=?，把查到的（至多一条）
     * 留言装进数组返回——<b>名为 delete 实为查询，并不删除任何数据</b>。
     * 该函数未被任何页面调用（删除留言走的是 deletePMsg 内联的 DELETE 语句），
     * 此处保留以完整对齐既有函数清单，同样不做删除。</p>
     */
    // 私有方法：仅按 pmid 查询 passby_message，不做删除；当前无任何端点/页面调用
    @SuppressWarnings("unused")
    private List<Map<String, Object>> deleteMessageByPmid(int pmid) {
        return jdbc.queryForList("select * from passby_message where pmid=?", pmid);
    }
}
