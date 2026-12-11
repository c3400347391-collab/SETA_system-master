package com.seta.rubric;

import java.util.Map;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.seta.teacher.ResponseException;
import com.seta.util.SetaUtil;

/**
 * 将量规模块抛出的 {@link ResponseException} 转成与原教师模块一致的
 * {"code","msg","body"} JSON（错误输出的统一结构）。
 *
 * <p>原 {@code TeacherResponseAdvice} 只覆盖 com.seta.teacher 包，
 * 因此新增本 Advice，保持错误输出格式统一。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>本类不暴露 URL，只拦截 com.seta.rubric 包内抛出的 {@link ResponseException}，
 *       即 RubricService 与两个 Controller 在鉴权/校验失败时调用的 {@code TeacherAuth.response(...)}</li>
 *   <li>覆盖端点：/rubric/teacher/detail、/save、/delete、/students、/scores、
 *       /score、/publish、/analysis 与 /rubric/student/detail</li>
 *   <li>错误码沿用原教师模块：410 未登录、411 缺 JSON 体、412 非教师、2 助教无权限、
 *       3 野生助教、600 记录不存在、601/602/603 参数或评分校验失败</li>
 *   <li>前端（static/js/rubric-teacher.js 的 handle()、static/js/rubric-student.js 的 failed()）
 *       按 code 分支：410 跳 ../common/login/login.html，606 显示「不在该教学班」，其余显示 msg</li>
 * </ul>
 */
@RestControllerAdvice(basePackages = "com.seta.rubric")
public class RubricResponseAdvice {

    // 被 Spring 异常处理链调用：把 ResponseException 的 code/msg/body 原样转成
    // {"code":..,"msg":..,"body":..}（HTTP 仍为 200），与 TeacherResponseAdvice 的输出保持一致
    @ExceptionHandler(ResponseException.class)
    public Map<String, Object> handle(ResponseException e) {
        return SetaUtil.json("code", e.getCode(), "msg", e.getMsg(),
                "body", e.getBody() == null ? "" : e.getBody());
    }
}
