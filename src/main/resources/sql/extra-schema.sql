-- ==================================================================
-- SETA Java 版补充建表脚本（应用启动时自动执行，幂等）
-- 1. passby_message：留言板表。建库脚本 sql-files/user-v2.5.6.sql
--    中缺失该表，此处补建以保证留言板功能可用。
-- 2. admin 种子账号：原脚本未提供管理员初始数据，无法登录后台。
--    此处仅在 admin 表为空时插入默认管理员 admin/admin。
-- ==================================================================

CREATE TABLE IF NOT EXISTS passby_message (
    pmid    int NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email   varchar(100) NOT NULL,
    message varchar(500) NOT NULL
) ENGINE=innodb DEFAULT CHARSET=utf8;

-- passby_message 读写方：
--   写入：HomePageController#leaveMessage（POST /leaveMessage，门户首页 index.html 的「游客留言」弹窗表单）；
--   读取：HomePageController#managePassbyMsg（GET /ManagePassbyMsg，templates/home/ManagePassbyMsg.html 留言列表）；
--   删除：HomePageController#deletePMsg（GET /deletePMsg?pmid=，仅管理员）；
--   字段：pmid 自增主键；email 留言人邮箱（仅用于回复，页面不公开）；message 留言正文（≤500 字）。

-- admin 种子账号读写方：AdminLoginPage#login（GET/POST /admin/index 登录比对 username/password）、
--   AdminMainController 的 admin_info 系列页面（读取/修改账号信息）；
--   仅当 admin 表为空时插入，已有管理员数据不会被覆盖。
INSERT INTO admin (username, password, name, phone, email)
SELECT 'admin', 'admin', '管理员', '', ''
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM admin);

-- ------------------------------------------------------------------
-- 3. group_post / homework_post 的 name（发帖人姓名）列。
--    发帖/读帖端点（见下方读写方）直接读写这两张表的 name 列，但
--    建库脚本 sql-files/user-v2.5.6.sql 的 CREATE TABLE 中没有该列。
--    MySQL 不支持 ADD COLUMN IF NOT EXISTS，故用 INFORMATION_SCHEMA
--    判断 + 动态 SQL 方式幂等补列，使实际表结构完整。
-- ------------------------------------------------------------------
SET @has_name := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'group_post' AND COLUMN_NAME = 'name');
SET @ddl := IF(@has_name = 0, 'ALTER TABLE group_post ADD COLUMN name varchar(20) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_name := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'homework_post' AND COLUMN_NAME = 'name');
SET @ddl := IF(@has_name = 0, 'ALTER TABLE homework_post ADD COLUMN name varchar(20) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- group_post / homework_post 的 name 列读写方：
--   写入：BbsActionController#post（POST /BBS/post 发帖，取 session 中的发帖人姓名）；
--   读取：BbsPageController 的 GET /BBS/index（帖子列表作者）、/BBS/detail（帖子详情）、
--         /BBS/myposts、/BBS/myreply、/BBS/manage；
--   字段：name 发帖人姓名 varchar(20)，可空（老数据为 NULL 时页面按空串显示）。

-- ------------------------------------------------------------------
-- 4. group_post_floor / homework_post_floor 的 name（回帖人姓名）列。
--    回帖端点（BBS/reply 插入 name、BBS/detail 读取 name 显示楼层作者）
--    直接读写这两张表的 name 列，但建库脚本 sql-files/user-v2.5.6.sql 的
--    CREATE TABLE 中没有该列（与 group_post/homework_post 情形相同）。
--    此处同样用 INFORMATION_SCHEMA 判断 + 动态 SQL 幂等补列，使 BBS 回帖功能可用。
-- ------------------------------------------------------------------
SET @has_name := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'group_post_floor' AND COLUMN_NAME = 'name');
SET @ddl := IF(@has_name = 0, 'ALTER TABLE group_post_floor ADD COLUMN name varchar(20) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_name := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'homework_post_floor' AND COLUMN_NAME = 'name');
SET @ddl := IF(@has_name = 0, 'ALTER TABLE homework_post_floor ADD COLUMN name varchar(20) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ==================================================================
-- 5. 量规化作业评价（增量创新模块）
--    一次作业一套量规（rubric），量规下若干评分项（rubric_item），
--    每条学生提交按项打分（hw_score_item），按权重折算回 hw_result.score。
--    全部 IF NOT EXISTS / 幂等，不影响已有表与已有端点。
-- ==================================================================

CREATE TABLE IF NOT EXISTS rubric (
    rid          int NOT NULL AUTO_INCREMENT,
    hid          int NOT NULL,
    name         varchar(80) NOT NULL DEFAULT '',
    total_score  int NOT NULL DEFAULT 100,
    description  varchar(255) NOT NULL DEFAULT '',
    created_by   int NULL,
    created_at   datetime NOT NULL,
    updated_at   datetime NULL,
    PRIMARY KEY (rid),
    UNIQUE KEY uk_rubric_hid (hid),
    CONSTRAINT fk_rubric_homework FOREIGN KEY (hid) REFERENCES homework(hid)
        ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=innodb DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS rubric_item (
    item_id      int NOT NULL AUTO_INCREMENT,
    rid          int NOT NULL,
    name         varchar(80) NOT NULL,
    max_score    decimal(6,2) NOT NULL DEFAULT 10.00,
    weight       decimal(6,2) NOT NULL DEFAULT 1.00,
    levels_json  varchar(2000) NOT NULL DEFAULT '',
    sort_no      int NOT NULL DEFAULT 0,
    PRIMARY KEY (item_id),
    KEY idx_rubric_item_rid (rid),
    CONSTRAINT fk_rubric_item_rubric FOREIGN KEY (rid) REFERENCES rubric(rid)
        ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=innodb DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS hw_score_item (
    rid          int NOT NULL,
    item_id      int NOT NULL,
    score        decimal(6,2) NULL,
    level_label  varchar(20) NOT NULL DEFAULT '',
    comment      varchar(200) NOT NULL DEFAULT '',
    updated_at   datetime NULL,
    PRIMARY KEY (rid, item_id),
    KEY idx_hw_score_item_item (item_id),
    CONSTRAINT fk_hw_score_item_result FOREIGN KEY (rid) REFERENCES hw_result(rid)
        ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT fk_hw_score_item_item FOREIGN KEY (item_id) REFERENCES rubric_item(item_id)
        ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=innodb DEFAULT CHARSET=utf8;

-- 量规三张表的读写方（前端 static/teacher/rubric.html + rubric-teacher.js、
--   static/student/Homework_result.html + rubric-student.js）：
--   rubric       写入 RubricController#save/delete/publish（POST /rubric/teacher/save、delete、publish）；
--                读取 detail、analysis、StudentRubricController#detail（GET /rubric/student/detail）
--   rubric_item  随 rubric 一起写入；rid 关联 rubric，name 评分项名、max_score 满分、weight 权重、
--                levels_json 等级描述 JSON、sort_no 展示顺序
--   hw_score_item 写入 RubricController#score（POST /rubric/teacher/score），主键 (rid,item_id)，
--                并用 score/weight 折算回 hw_result.score；读取 scores / analysis 做分项统计与图表
--   rid 在 hw_score_item 中指向 hw_result.rid（学生某次提交），不是 rubric.rid —— 命名复用，注意区分。

-- ==================================================================
-- 6. 我的课表（学生 / 教师 / 助教）
--    每个账号一份课表；owner_type = student / teacher / TA。
--    timetable_setting 存「第1周起始日期 + 总周数」，
--    timetable_entry 存课程、星期、节次、周次范围。
-- ==================================================================

CREATE TABLE IF NOT EXISTS timetable_setting (
    owner_type   varchar(10) NOT NULL,
    owner_id     int NOT NULL,
    term_start   date NULL,
    total_weeks  int NOT NULL DEFAULT 18,
    updated_at   datetime NULL,
    PRIMARY KEY (owner_type, owner_id)
) ENGINE=innodb DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS timetable_entry (
    id            int NOT NULL AUTO_INCREMENT,
    owner_type    varchar(10) NOT NULL,
    owner_id      int NOT NULL,
    course_name   varchar(60) NOT NULL,
    teacher_name  varchar(20) NOT NULL DEFAULT '',
    class_name    varchar(40) NOT NULL DEFAULT '',
    classroom     varchar(40) NOT NULL DEFAULT '',
    credits       decimal(4,1) NOT NULL DEFAULT 0.0,
    day_of_week   tinyint NOT NULL DEFAULT 1,
    start_section tinyint NOT NULL DEFAULT 1,
    end_section   tinyint NOT NULL DEFAULT 2,
    start_week    tinyint NOT NULL DEFAULT 1,
    end_week      tinyint NOT NULL DEFAULT 16,
    week_type     varchar(6) NOT NULL DEFAULT 'all',
    source        varchar(10) NOT NULL DEFAULT 'manual',
    created_at    datetime NULL,
    updated_at    datetime NULL,
    PRIMARY KEY (id),
    KEY idx_timetable_owner (owner_type, owner_id)
) ENGINE=innodb DEFAULT CHARSET=utf8;

-- 课表两张表读写方（页面 static/timetable.html + static/js/timetable.js）：
--   timetable_setting 写入：TimetableController#setting（POST /timetable/setting 设第 1 周起始日期与总周数）、
--     #school（POST /timetable/school 记住学生首次选择的学校 school_key）；
--     读取：#detail（GET /timetable/detail 周次视图）、#syncLogin（POST /timetable/sync-login）
--   timetable_entry 写入：#save（POST /timetable/save 手工新增/修改课程）、#import（POST /timetable/import
--     导入教务课表文件）、#sync（POST /timetable/sync 教务系统同步）；删除：#delete（POST /timetable/delete）；
--     读取：#detail 与 #export（GET /timetable/export 导出）
--   字段：owner_type/owner_id 区分 student(sid)/teacher(tid)/TA(taid)；day_of_week 1~7；
--     start_section/end_section 起止节次（1~12）；start_week/end_week 周次范围（1~30）；week_type all/odd/even；
--     source manual(手工新增 save)/import(导入文件 import)/jwglxt(教务系统同步 sync、sync-login)

-- ------------------------------------------------------------------
-- 7. 课表：学校选择 + 教务系统同步令牌
--    timetable_setting 增加 school_key（记住学生第一次选择的学校）；
--    timetable_sync_token 存一次性同步令牌（教务系统页面跨源回调时鉴权）。
--    MySQL 不支持 ADD COLUMN IF NOT EXISTS，用 INFORMATION_SCHEMA 幂等补列。
-- ------------------------------------------------------------------
SET @has_school := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'timetable_setting' AND COLUMN_NAME = 'school_key');
SET @ddl := IF(@has_school = 0,
    'ALTER TABLE timetable_setting ADD COLUMN school_key varchar(40) NULL', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS timetable_sync_token (
    token        varchar(32) NOT NULL,
    owner_type   varchar(10) NOT NULL,
    owner_id     int NOT NULL,
    expires_at   datetime NOT NULL,
    PRIMARY KEY (token),
    KEY idx_sync_token_owner (owner_type, owner_id)
) ENGINE=innodb DEFAULT CHARSET=utf8;

-- timetable_sync_token 读写方：写入 TimetableController#syncToken（GET /timetable/sync-token，
--   每次生成前先删除该 owner 旧令牌，expires_at 控制有效期、令牌 24 位随机串）；
--   校验 #sync（POST /timetable/sync）与 #syncLogin（POST /timetable/sync-login）回调时按 token 取 owner，
--   过期或不存在返回错误；不存密码、不存课表内容。
-- ------------------------------------------------------------------
-- 8. 作业截止提醒记录（增量功能）
--    同一学生同一作业只提醒一次，避免重复打扰。
--    写入：HomeworkDeadlineReminder#scanAndRemind（每小时整点定时任务 + 启动后立即执行一次，无 HTTP端点）；
--    读取：同一方法用主键 (hid,sid,kind) 查重，已提醒过则跳过；
--    字段：hid 作业 id、sid 学生 id、kind 提醒类型（当前固定 'deadline'）、sent_at 发送时间。
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS homework_remind_log (
    hid      int NOT NULL,
    sid      int NOT NULL,
    kind     varchar(16) NOT NULL DEFAULT 'deadline',
    sent_at  datetime NOT NULL,
    PRIMARY KEY (hid, sid, kind)
) ENGINE=innodb DEFAULT CHARSET=utf8;

-- ------------------------------------------------------------------
-- 9. 小组文件共享区（增量功能，对应问卷第 71 题「独立小组文件共享区」）
--    与作业提交、课程资料分开存放，仅本组组员与任课教师可见。
--    写入：GroupFileController#upload（POST /student/group/file/upload），文件落在 upload/group/；
--    读取：#list（GET /student/group/file/list，页面 static/student/Group_files.html）、
--         #download（GET /student/group/file/download）；删除：#delete（POST /student/group/file/delete）；
--    字段：gid 小组、clid 班级、uploader_sid 上传学生、name 原始文件名、url 服务器文件名（32 位随机串）、
--         size 字节数、uploadtime 上传时间。
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS group_file (
    file_id      int NOT NULL AUTO_INCREMENT,
    gid          int NOT NULL,
    clid         int NOT NULL,
    uploader_sid int NOT NULL,
    name         varchar(120) NOT NULL,
    url          varchar(200) NOT NULL,
    size         int NOT NULL DEFAULT 0,
    uploadtime   datetime NOT NULL,
    PRIMARY KEY (file_id),
    KEY idx_group_file_gid (gid, uploadtime)
) ENGINE=innodb DEFAULT CHARSET=utf8;

-- ------------------------------------------------------------------
-- 10. 首页「教师介绍」展示资料（增量功能）
--     首页教师介绍的"查看详情"只展示教师资料，不等于登录账号，
--     因此单独建表，避免把展示用教师混入 teacher 账号表。
--     teacherInfo 先查 teacher，查不到时回落到本表。
--     写入：无管理端端点，靠初始化 SQL / 手工维护（演示数据）；
--     读取：HomePageController#teacherInfo（GET /teacherInfo?name=，模板 templates/home/teacherInfo.html）；
--     字段：tid 展示用教师编号（不是 teacher 登录账号）、name 姓名（唯一键，按姓名匹配链接）、
--          gender M/F、college/department/position/education/direction 基本信息、
--          past_evaluation 往期评价、desc_* 各项介绍长文本。
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS teacher_intro (
    tid             int NOT NULL,
    name            varchar(20) NOT NULL,
    gender          char(1) NOT NULL DEFAULT 'M',
    phone           varchar(20) NULL,
    email           varchar(50) NULL,
    college         varchar(30) NOT NULL DEFAULT '',
    department      varchar(30) NOT NULL DEFAULT '',
    position        varchar(20) NOT NULL DEFAULT '',
    education       varchar(20) NOT NULL DEFAULT '',
    direction       varchar(30) NOT NULL DEFAULT '',
    past_evaluation varchar(100) NOT NULL DEFAULT '',
    desc_achive     varchar(200) NOT NULL DEFAULT '',
    desc_teach_type varchar(100) NOT NULL DEFAULT '',
    desc_publish    varchar(100) NOT NULL DEFAULT '',
    desc_honor      varchar(100) NOT NULL DEFAULT '',
    desc_more       varchar(100) NOT NULL DEFAULT '',
    PRIMARY KEY (tid),
    UNIQUE KEY uk_teacher_intro_name (name)
) ENGINE=innodb DEFAULT CHARSET=utf8;