package com.seta.course;

import java.util.Map;

/**
 * course 模块内部响应异常。
 *
 * <p>各接口校验失败时抛出本异常，异常中携带 {"code","msg","body"} 结构的 Map
 * （键序 code → msg → body），由 {@link CourseResponseAdvice} 统一转为 HTTP 200 JSON 响应体。</p>
 *
 * <p><b>接口链路总览（本类不含端点）：</b>由 {@link CourseSupport#fail(int, String)} 在
 * 登录校验（410/411/412/413）、参数校验（1）、归属校验（3~12）、权限位校验（2）、
 * SQL 异常包装（501~548）处创建，最终经 {@link CourseResponseAdvice} 返回给
 * static/teacher/course.html 与 static/teacher/class.html 的 postJSON 回调。</p>
 */
public class RespException extends RuntimeException {

    /** 响应 JSON Map（键序 code → msg → body） */
    private final Map<String, Object> map;

    public RespException(Map<String, Object> map) {
        super(String.valueOf(map.get("msg")));
        this.map = map;
    }

    public Map<String, Object> getMap() {
        return map;
    }
}
