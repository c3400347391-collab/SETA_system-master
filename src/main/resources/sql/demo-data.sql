-- ==================================================================
-- SETA 演示数据「时间保鲜」脚本（应用启动时自动执行，可重复执行）
--
-- 目的：课程演示时，论坛帖子、私信、作业、公告、资料等页面上的日期
--       应当是最近的时间，而不是 2016 年等很久以前的时间；同时保证
--       演示用的作业仍在截止日期之前、课表仍处于学期中。
--
-- 策略：只把「明显过期」的演示数据挪到最近两周内，绝不覆盖现场新
--       建的数据。因此可以每次启动都跑，重复执行结果稳定。
-- ==================================================================

-- 1) 种子作业：已经截止的，重新排到「5 天前开始、7~11 天后截止」。
--    仅处理原种子作业（名字形如“第N次…作业”），老师现场新建的作业不动。
--    改的是 homework.begin_t / end_t / hard_ddl 三列；只命中 end_t 已过期 1 天以上的行。
--    影响页面：teacher/teacher-center.html 与 teacher/homework.html 的作业列表、
--    student/Course_main.html 的作业卡、student/Course_Homework_detail.html（HomeworkController
--    会按 end_t / hard_ddl 判逾期，所以必须保证演示时未过期）。
UPDATE homework
SET begin_t = DATE_SUB(NOW(), INTERVAL 5 DAY),
    end_t = DATE_ADD(NOW(), INTERVAL (7 + (hid % 5)) DAY),
    hard_ddl = DATE_ADD(DATE_ADD(NOW(), INTERVAL (7 + (hid % 5)) DAY), INTERVAL 2 DAY)
WHERE name LIKE '第%次%作业'
  AND end_t < DATE_SUB(NOW(), INTERVAL 1 DAY);

-- 1.1) 保证演示时至少有一条「24 小时内截止、且学生 10001 未提交」的作业，
--      这样页头截止提醒条和站内信提醒都能直接演示。
--      只有在当前没有任何此类作业时才调整，重复启动不会反复改期。
--      影响页面：任意学生端页面由 seta-ui.js 注入的 24h 提醒条（数据来自 /student/reminder/list
--      的 body.due_24h），以及 message 表未读站内信（HomePageController/MessageManagementController 列表）。
--      命中行：clid=1 中 hid 最小且学生 10001 未提交的作业。
SET @due24_open := (
    SELECT COUNT(*) FROM homework h
    WHERE h.clid = 1
      AND h.end_t > NOW()
      AND h.end_t <= DATE_ADD(NOW(), INTERVAL 24 HOUR)
      AND NOT EXISTS (SELECT 1 FROM hw_result r WHERE r.hid = h.hid AND r.sid = 10001)
);
SET @demo_hid := (
    SELECT h.hid FROM homework h
    WHERE h.clid = 1
      AND NOT EXISTS (SELECT 1 FROM hw_result r WHERE r.hid = h.hid AND r.sid = 10001)
    ORDER BY h.hid
    LIMIT 1
);
UPDATE homework
SET begin_t = DATE_SUB(NOW(), INTERVAL 3 DAY),
    end_t = DATE_ADD(NOW(), INTERVAL 20 HOUR),
    hard_ddl = DATE_ADD(NOW(), INTERVAL 2 DAY)
WHERE hid = @demo_hid AND @due24_open = 0;

-- 2) 论坛：小组帖 / 作业问答帖，把 30 天前的旧帖挪到最近 2~7 天。
--    改 group_post.post_date / group_post_floor.post_date / homework_post.post_date /
--    homework_post_floor.post_date；只命中 30 天前的旧行。
--    影响页面：templates/bbs/index.html（板块列表）、templates/bbs/detail.html（楼层时间）、
--    templates/bbs/myposts.html、templates/bbs/myreply.html。
UPDATE group_post
SET post_date = DATE_SUB(NOW(), INTERVAL (post_id % 6 + 2) DAY)
WHERE post_date < DATE_SUB(NOW(), INTERVAL 30 DAY);

UPDATE group_post_floor
SET post_date = DATE_SUB(NOW(), INTERVAL 1 DAY)
WHERE post_date < DATE_SUB(NOW(), INTERVAL 30 DAY);

UPDATE homework_post
SET post_date = DATE_SUB(NOW(), INTERVAL (post_id % 6 + 2) DAY)
WHERE post_date < DATE_SUB(NOW(), INTERVAL 30 DAY);

UPDATE homework_post_floor
SET post_date = DATE_SUB(NOW(), INTERVAL 1 DAY)
WHERE post_date < DATE_SUB(NOW(), INTERVAL 30 DAY);

-- 3) 私信：把 30 天前的私信挪到最近 1~4 天。
--    改 message.mdate；只命中 30 天前的旧行。
--    影响页面：static/common/messageManagement/message_manage.html（收件箱/发件箱时间列）、
--    check_message.html（会话详情）。
UPDATE message
SET mdate = DATE_SUB(NOW(), INTERVAL (mid % 4 + 1) DAY)
WHERE mdate < DATE_SUB(NOW(), INTERVAL 30 DAY);

-- 4) 作业提交记录、课程公告、教学资料：同样只在过期时刷新。
--    改 hw_result.uploadtime、anouncement.adate、material.uploadtime、group_file.uploadtime 四列。
--    影响页面：student/Homework_result.html（提交时间）、student/Course_main.html（公告/资料时间）、
--    student/Group_files.html（小组文件上传时间）。
UPDATE hw_result
SET uploadtime = DATE_SUB(NOW(), INTERVAL 2 DAY)
WHERE uploadtime < DATE_SUB(NOW(), INTERVAL 30 DAY);

UPDATE anouncement
SET adate = DATE_SUB(NOW(), INTERVAL 1 DAY)
WHERE adate < DATE_SUB(NOW(), INTERVAL 30 DAY);

UPDATE material
SET uploadtime = DATE_SUB(NOW(), INTERVAL 3 DAY)
WHERE uploadtime < DATE_SUB(NOW(), INTERVAL 30 DAY);

UPDATE group_file
SET uploadtime = DATE_SUB(NOW(), INTERVAL 2 DAY)
WHERE uploadtime < DATE_SUB(NOW(), INTERVAL 30 DAY);

-- 5) 课表：学期已经走完（或首周日期为空/过旧）时，重新锚定到
--    「本周周一往前推 2 周」，即当前处于第 3 周，种子课表 1~16 周
--    的课程都能立刻看到。
--    改 timetable_setting.term_start / total_weeks / updated_at；只命中 term_start 为空、
--    早于 120 天前、或已走到倒数第 2 周之后的行。
--    影响页面：static/timetable.html（周次下拉、当前周判定，由 /timetable/detail 计算）。
UPDATE timetable_setting
SET term_start = DATE_SUB(CURDATE(), INTERVAL (WEEKDAY(CURDATE()) + 14) DAY),
    total_weeks = 16,
    updated_at = NOW()
WHERE term_start IS NULL
   OR term_start < DATE_SUB(CURDATE(), INTERVAL 120 DAY)
   OR DATEDIFF(CURDATE(), term_start) >= (total_weeks - 2) * 7;

-- 6) 课表条目自身的更新时间（仅用于列表排序/展示，可不管；这里保持新鲜）
--    改 timetable_entry.updated_at；只命中 30 天前的旧行，不影响课程内容与周次。
UPDATE timetable_entry
SET updated_at = NOW()
WHERE updated_at < DATE_SUB(NOW(), INTERVAL 30 DAY);