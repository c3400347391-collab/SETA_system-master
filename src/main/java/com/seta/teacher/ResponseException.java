package com.seta.teacher;

/**
 * 教师/助教模块的“提前退出”异常。
 *
 * <p>业务校验失败时抛出本异常，由 {@link TeacherResponseAdvice} 统一转成
 * {"code","msg","body"} JSON 输出，中断当前请求处理。</p>
 */
public class ResponseException extends RuntimeException {

    private final int code;
    private final String msg;
    private final Object body;

    public ResponseException(int code, String msg, Object body) {
        super("response(" + code + ", " + msg + ")");
        this.code = code;
        this.msg = msg;
        this.body = body;
    }

    public int getCode() {
        return code;
    }

    public String getMsg() {
        return msg;
    }

    public Object getBody() {
        return body;
    }
}
