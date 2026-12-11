package com.seta.teacher;

import java.util.Map;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.seta.util.SetaUtil;

/**
 * 将 {@link ResponseException} 转成统一 JSON 响应。
 *
 * <p>输出结构：{"code":整数, "msg":"文本", "body":混合}，默认 body 为空串，
 * 中文不转义。</p>
 */
@RestControllerAdvice(basePackages = "com.seta.teacher")
public class TeacherResponseAdvice {

    @ExceptionHandler(ResponseException.class)
    public Map<String, Object> handle(ResponseException e) {
        return SetaUtil.json("code", e.getCode(), "msg", e.getMsg(),
                "body", e.getBody() == null ? "" : e.getBody());
    }
}
