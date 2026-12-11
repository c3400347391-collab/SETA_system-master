package com.seta.course;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * course 模块统一响应处理器。
 *
 * <p>仅作用于 com.seta.course 包内的控制器：捕获 {@link RespException}
 * 并把其中携带的 {"code","msg","body"} Map 作为 HTTP 200 的 JSON 响应体返回。</p>
 *
 * <p><b>接口链路总览（本类不含端点，是 course 包的异常出口）：</b></p>
 * <ul>
 *   <li>静态页 static/teacher/course.html（课程资料/通知）与 static/teacher/class.html（助教管理）
 *       → 前端 postJSON 调用 /course/material/*、/course/notice/*、/course/ta/*
 *       → 各控制器方法抛出的 {@link RespException}（如 410/412/1/2/... ）
 *       → 本类 {@link #handle(RespException)} → 直接返回异常内的 Map 作为 HTTP 200 JSON，
 *          前端据此弹 alert 或隐藏按钮</li>
 *   <li>不走本类的响应：GET 下载/预览端点（{@link MaterialController#download} 等）
 *       自行构造 ResponseEntity 文件流或纯文本，不抛 RespException</li>
 * </ul>
 */
@RestControllerAdvice(basePackages = "com.seta.course")
public class CourseResponseAdvice {

    // 被 course 包全部 JSON端点间接调用：捕获校验失败抛出的 RespException，原样返回其 code/msg/body
    @ExceptionHandler(RespException.class)
    public Map<String, Object> handle(RespException e) {
        return e.getMap();
    }
}
