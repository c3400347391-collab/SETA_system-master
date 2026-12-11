package com.seta;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SETA 教学辅助系统 Java 版启动类。
 *
 * <p>本项目的结构与约定如下：</p>
 * <ul>
 *   <li>所有 URL 使用无扩展名路径（如 /common/login/login），
 *       前端 html/jQuery 页面无需任何修改即可正常调用；</li>
 *   <li>数据库使用 software_eng 库表结构；</li>
 *   <li>模块划分为：
 *       common（登录/注册/信息与密码管理/站内信）、student、teacher、
 *       admin、course（课件/公告/助教）、BBS、根页面（留言板等）。</li>
 * </ul>
 *
 * <p><b>接口链路总览（本类不声明任何 @GetMapping/@PostMapping，不是端点，而是全部端点的装配入口）：</b></p>
 * <ul>
 *   <li>浏览器访问 {@code http://localhost:8080/}（application.yml 的 server.port）→ Spring Boot 内嵌 Tomcat
 *       → 静态资源 {@code static/index.html}（门户首页）</li>
 *   <li>{@code main()} → SpringApplication.run → 扫描 com.seta 包下全部 @Controller，
 *       把以下路径（/common/login/login、/student/*、/teacher/*、/admin/*、/BBS/*、
 *       /home、/leaveMessage 等）注册为 HTTP端点；{@link com.seta.config.WebConfig}
 *       同时把 /index 重定向到 /index.html</li>
 *   <li>{@code @EnableScheduling} 使 {@link com.seta.teacher.HomeworkDeadlineReminder} 的
 *       {@code @Scheduled(cron="0 0 * * * ?")} 生效：每小时扫描 homework 即将截止且 hw_result 未交的记录，
 *       写 message 站内信 + homework_remind_log 去重（无 HTTP端点，无前端入口）</li>
 *   <li>启动建表/补数据：application.yml 的 spring.sql.init.schema-locations 依次执行
 *       sql/extra-schema.sql（补 passby_message、rubric 系列、timetable 系列、group_file、teacher_intro 等表）
 *       与 sql/demo-data.sql（演示数据时间保鲜）</li>
 *   <li>运行时公共依赖：{@link com.seta.util.UploadDir} 读取 seta.upload-dir（默认 ./upload）解析 hw_stu/hw_t/material 等目录；
 *       {@link com.seta.util.SetaUtil} 负责 JSON 解析、md5、时间转换；{@link com.seta.util.JsPageUtil}
 *       负责各处理页的 alert/JS 跳转片段输出</li>
 * </ul>
 */
@SpringBootApplication
@EnableScheduling
public class SetaApplication {

    public static void main(String[] args) {
        SpringApplication.run(SetaApplication.class, args);
    }
}
