package com.seta.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全项目公共工具类。
 *
 * <p><b>接口链路总览（本类不是 Controller，没有 HTTP端点；它是各端点共用的底层工具）：</b></p>
 * <ul>
 *   <li>{@link #parseJson(String)} / {@link #getStr} / {@link #getInt} ← 所有以
 *       contentType "application/text" 提交原始 JSON 的端点：/common/login/login、
 *       /common/register/*、/common/infoModify/*、/common/messageManagement/*、
 *       /common/passwordModify/*、/course/*（MaterialController/NoticeController/TaController）、
 *       /student/Group_files、/teacher/* —— 前端 jQuery {@code $.toJSON} 原样发送，不能走 @RequestBody</li>
 *   <li>{@link #json(Object...)} ← 把 {"code":..,"message"/"msg":..,"body":..} 结构拼成有序 JSON：
 *       LoginController、RegisterController、InfoModifyController、MessageManagementController、
 *       PasswordModifyController、VerifyCodeService、TeacherAuth、CourseSupport、RubricResponseAdvice、
 *       TeacherResponseAdvice、HomeworkRemindController#studentReminders 等</li>
 *   <li>{@link #md5(String)} ← 仅 RegisterController#register 写 student.password（md5 存储）</li>
 *   <li>{@link #randomKey(int)} ← TeacherHomeworkController 布置作业生成 hw_t/&lt;url&gt;.XML 文件名（32 位）、
 *       MaterialController#upload 生成 material.url（32 位）、GroupFileController 生成 group_file.url（32 位）、
 *       HomeworkResultController 生成导出 CSV 文件名（32 位）、TimetableController 生成同步令牌（24 位）</li>
 *   <li>{@link #toTimestamp(Object)} ← HomeworkController 交作业时比较 homework.hard_ddl 硬截止时间（两处）</li>
 *   <li>{@link #now()} ← MessageManagementController（message.mdate）、NoticeController（anouncement.adate）、
 *       MaterialController（material.uploadtime）、GroupFileController（group_file.uploadtime）、
 *       RubricService（rubric.created_at / hw_score_item.updated_at）、HomeworkRemindController（message.mdate）</li>
 *   <li>{@link #sessionInt(Object)} ← 各登录后端点读取 session userID（学生 sid / 教师 tid / 助教 taid），
 *       未登录时返回 0 由调用方判空</li>
 * </ul>
 */
public final class SetaUtil {

    /** JSON 解析器：请求体为原始 JSON 串，先取原始串再解析 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 随机数源：用于生成作业 url 等随机串（随机字符串生成） */
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final char[] ALPHANUM =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    private SetaUtil() {
    }

    /**
     * 计算 MD5 并返回 32 位小写十六进制串。
     * （原系统注册/部分改密逻辑使用 md5 存储密码）
     */
    public static String md5(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : bytes) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    sb.append('0');
                }
                sb.append(hex);
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("MD5 计算失败", e);
        }
    }

    /**
     * 生成指定长度的随机字母数字串（大小写字母+数字）。
     * 用于布置作业时生成的 homework.url 随机串（32 位）。
     */
    public static String randomKey(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHANUM[RANDOM.nextInt(ALPHANUM.length)]);
        }
        return sb.toString();
    }

    /** 当前时间（数据库 datetime 字段用，精确到秒） */
    public static Timestamp now() {
        return new Timestamp(System.currentTimeMillis());
    }

    /**
     * 安全读取 session 中的整型值：未登录 / 类型不符时返回 0，避免 NPE。
     */
    public static int sessionInt(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    /**
     * 把 JDBC 查询结果里的时间值统一转换为 {@link Timestamp}。
     *
     * <p>MySQL Connector/J 8.x 默认把 DATETIME 映射为 {@link java.time.LocalDateTime}，
     * 而老代码里存在 {@code (Timestamp) row.get("hard_ddl")} 这样的强转，
     * 在 Java 21 + 新版驱动下会抛 ClassCastException 导致接口 500。
     * 这里兼容 Timestamp / LocalDateTime / LocalDate / Date / 字符串几种形态。</p>
     *
     * @return 无法识别时返回 null（调用方需判空）
     */
    public static Timestamp toTimestamp(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp ts) {
            return ts;
        }
        if (value instanceof java.time.LocalDateTime ldt) {
            return Timestamp.valueOf(ldt);
        }
        if (value instanceof java.time.LocalDate ld) {
            return Timestamp.valueOf(ld.atStartOfDay());
        }
        if (value instanceof java.util.Date date) {
            return new Timestamp(date.getTime());
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
            return null;
        }
        try {
            return Timestamp.valueOf(text.replace('T', ' '));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * 解析请求原始 JSON 串为 Map。
     * 前端 $.ajax 以 contentType "application/text" 发送 JSON 串，
     * 必须手动按字符串读取再解析，不能依赖 @RequestBody 自动转换。
     */
    public static Map<String, Object> parseJson(String raw) {
        try {
            if (raw == null || raw.isBlank()) {
                return new LinkedHashMap<>();
            }
            return MAPPER.readValue(raw, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            throw new RuntimeException("请求 JSON 解析失败: " + raw, e);
        }
    }

    /**
     * 构造 JSON 结构（保持键的先后顺序）。
     * 例如 login 输出：{"code":200, "message":"登录成功。"}
     */
    public static Map<String, Object> json(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return map;
    }

    /** 从 Map 中取整型参数（统一转 int） */
    public static int getInt(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        return Integer.parseInt(String.valueOf(v).trim());
    }

    /** 从 Map 中取字符串参数 */
    public static String getStr(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
