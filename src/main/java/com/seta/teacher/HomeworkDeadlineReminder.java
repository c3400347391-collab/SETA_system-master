package com.seta.teacher;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.seta.util.SetaUtil;

/**
 * 作业截止前自动提醒（对应调研问卷第 49、65 题）。
 *
 * <p>问卷依据：第 49 题 100% 需要截止前提醒，第 65 题 67% 认为提前 24 小时合适。</p>
 *
 * <p>行为：</p>
 * <ul>
 *   <li>应用启动后立即扫描一次，之后每小时整点扫描一次；</li>
 *   <li>找出「{@code seta.homework-remind.ahead-hours} 小时内截止」且学生尚未提交的作业；</li>
 *   <li>给对应学生发一条站内信；同一学生同一作业只提醒一次（{@code homework_remind_log}）；</li>
 *   <li>小组作业：组内任意一人提交即视为全组已交，不再提醒组员。</li>
 * </ul>
 *
 * <p>学生端页面还会通过 {@code /student/reminder/list} 拉取 24 小时内截止的
 * 作业并在页面顶部显示提醒条，即使定时任务还没跑到也不会漏看。</p>
 *
 * <p><b>接口链路总览（本类无 HTTP端点，由启动事件与定时任务触发）：</b></p>
 * <ul>
 *   <li>触发 1：Spring Boot 启动完成 {@link ApplicationReadyEvent} → {@link #onApplicationReady()}
 *       → 立即执行一次 {@link #scanAndRemind()}</li>
 *   <li>触发 2：cron {@code 0 0 * * * ?}（每小时整点）→ {@link #scanAndRemind()} → {@link #runOnce()}</li>
 *   <li>读：homework（end_t 在 NOW() 至 NOW()+ahead-hours 之间）、hw_result（排除已交）、
 *       attend（班级学生/小组）、homework_remind_log（去重）</li>
 *   <li>写：message（fromtype=1 教师身份、totype=0 学生、ifread=0，学生端私信与
 *       seta-ui.js 全局提醒条的未读数来源）＋ homework_remind_log（hid+sid+kind='deadline' 唯一键去重）</li>
 * </ul>
 */
@Component
public class HomeworkDeadlineReminder {

    private static final Logger log = LoggerFactory.getLogger(HomeworkDeadlineReminder.class);

    /** 提前多少小时提醒（application.yml: seta.homework-remind.ahead-hours，默认 24） */
    private final int aheadHours;

    /** message.fromtype：系统用 1（教师）身份发送，学生端展示为「教务通知」 */
    private static final int FROM_TYPE = 1;
    private static final int TO_STUDENT = 0;

    private final JdbcTemplate jdbc;

    public HomeworkDeadlineReminder(JdbcTemplate jdbc,
                                    @Value("${seta.homework-remind.ahead-hours:24}") int aheadHours) {
        this.jdbc = jdbc;
        this.aheadHours = aheadHours > 0 ? aheadHours : 24;
    }

    // 启动后立即扫一次：让刚部署/重启的实例立刻补发本轮 24h 内截止作业的提醒（无前端入口）
    /** 应用启动后立即执行一次，保证演示/刚部署时也能看到提醒 */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        scanAndRemind();
    }

    /** 每小时整点执行（秒 分 时 日 月 周） */
    @Scheduled(cron = "0 0 * * * ?")
    public void scanAndRemind() {
        try {
            int sent = runOnce();
            if (sent > 0) {
                log.info("[作业截止提醒] 已发送 {} 条 {} 小时内截止的作业提醒", sent, aheadHours);
            }
        } catch (Exception e) {
            log.warn("[作业截止提醒] 执行失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 执行一次扫描，返回发送条数。
     *
     * <p>公开方法便于手动触发/测试。</p>
     */
    public int runOnce() {
        List<Map<String, Object>> homeworks = jdbc.queryForList(
                "SELECT hid, clid, type, name, DATE_FORMAT(end_t,'%Y-%m-%d %H:%i') AS end_t "
                        + "FROM homework "
                        + "WHERE end_t > NOW() AND end_t <= DATE_ADD(NOW(), INTERVAL ? HOUR)",
                aheadHours);
        int sent = 0;
        for (Map<String, Object> hw : homeworks) {
            int hid = ((Number) hw.get("hid")).intValue();
            int clid = ((Number) hw.get("clid")).intValue();
            String type = String.valueOf(hw.get("type"));
            String name = String.valueOf(hw.get("name"));
            String endT = String.valueOf(hw.get("end_t"));

            Set<Integer> submitted = new HashSet<>(
                    jdbc.queryForList("SELECT DISTINCT sid FROM hw_result WHERE hid = ?", Integer.class, hid));

            // 小组作业：组内任一人提交，视为全组已交
            Set<Integer> submittedGroups = new HashSet<>();
            if ("G".equalsIgnoreCase(type)) {
                List<Integer> gids = jdbc.queryForList(
                        "SELECT DISTINCT a.gid FROM hw_result r "
                                + "JOIN attend a ON a.sid = r.sid AND a.clid = ? "
                                + "WHERE r.hid = ? AND a.gid IS NOT NULL",
                        Integer.class, clid, hid);
                for (Integer gid : gids) {
                    if (gid != null) {
                        submittedGroups.add(gid);
                    }
                }
            }

            List<Map<String, Object>> students = jdbc.queryForList(
                    "SELECT sid, gid FROM attend WHERE clid = ?", clid);

            for (Map<String, Object> stu : students) {
                int sid = ((Number) stu.get("sid")).intValue();
                Object gidObj = stu.get("gid");
                Integer gid = gidObj == null ? null : ((Number) gidObj).intValue();

                if (submitted.contains(sid)) {
                    continue;
                }
                if ("G".equalsIgnoreCase(type) && gid != null && submittedGroups.contains(gid)) {
                    continue;
                }
                // 已提醒过就跳过
                Integer exists = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM homework_remind_log WHERE hid = ? AND sid = ? AND kind = ?",
                        Integer.class, hid, sid, "deadline");
                if (exists != null && exists > 0) {
                    continue;
                }
                String title = ("作业即将截止：" + name);
                if (title.length() > 40) {
                    title = title.substring(0, 40);
                }
                String content = "作业「" + name + "」将于 " + endT + " 截止，你还没有提交，请及时完成。";
                if (content.length() > 200) {
                    content = content.substring(0, 200);
                }
                jdbc.update("INSERT INTO message(refer_mid, fromid, toid, fromtype, totype, mdate, "
                                + "content, title, ifread) VALUES(NULL, NULL, ?, ?, ?, ?, ?, ?, 0)",
                        sid, FROM_TYPE, TO_STUDENT, SetaUtil.now(), content, title);
                jdbc.update("INSERT INTO homework_remind_log(hid, sid, kind, sent_at) VALUES(?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE sent_at = VALUES(sent_at)",
                        hid, sid, "deadline", SetaUtil.now());
                sent++;
            }
        }
        return sent;
    }
}