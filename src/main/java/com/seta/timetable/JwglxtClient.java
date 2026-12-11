package com.seta.timetable;

import java.math.BigInteger;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 正方教务系统（jwglxt）服务端直连客户端。
 *
 * <p>用于「添加课表」一键导入：学生在课表页输入学号密码，后端代替浏览器完成一次登录，
 * 拿到课表 JSON 后立即导入，<b>不保存密码</b>（只在本方法栈内存在，用完即弃，不写日志）。</p>
 *
 * <p>登录流程（与教务系统前端 JS 完全一致）：</p>
 * <ol>
 *   <li>GET {@code xtgl/login_slogin.html} 取会话 Cookie 与 {@code csrftoken}；</li>
 *   <li>GET {@code xtgl/login_getPublicKey.html} 取 RSA 公钥（modulus/exponent）；</li>
 *   <li>用 RSA/PKCS#1 v1.5 加密密码并 Base64；</li>
 *   <li>POST {@code xtgl/login_slogin.html}（csrftoken/language/yhm/mm）；</li>
 *   <li>POST {@code kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151}（xnm=&amp;xqm=）取课表 JSON。</li>
 * </ol>
 *
 * <p>若学校启用了登录验证码（连续输错后触发），本方法会返回明确提示，
 * 学生可改用「同步脚本」方式（脚本在浏览器里带自己的登录态）。</p>
 *
 * <p><b>接口链路总览（本类不暴露 URL，只被 TimetableController 调用）：</b></p>
 * <ul>
 *   <li>static/js/timetable.js 的 doLoginImport()（「添加课表」弹窗提交学号密码）
 *       → POST /timetable/sync-login → TimetableController#syncByLogin
 *       → 本类 {@link #fetchTimetable(String, String, String, boolean, ZfsoftTimetableParser)}
 *       → 依次访问学校教务系统 xtgl/login_slogin.html、xtgl/login_getPublicKey.html、
 *         xtgl/index_initMenu.html、kbcx/xskbcx_cxXskbcxIndex.html（或教师 jskbcx）、
 *         kbcx/xskbcx_cxXsKb.html（或教师 jskbcx_cxJsKb.html）→ 返回 {@link ZfsoftTimetableParser.Result}</li>
 *   <li>结果再由 TimetableController 写入 timetable_entry(source='jwglxt')；
 *       {@link LoginException} 的 message 会被转成 {@code {"code":604,"msg":...}} 直接展示给学生</li>
 * </ul>
 */
@Component
public class JwglxtClient {

    /** 诊断日志：只记录流程状态与响应特征，绝不记录账号密码 */
    private static final Logger log = LoggerFactory.getLogger(JwglxtClient.class);

    private static final Pattern CSRF = Pattern.compile(
            "id=\"csrftoken\"[^>]*value=\"([^\"]+)\"");
    private static final Pattern MODULUS = Pattern.compile("\"modulus\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern EXPONENT = Pattern.compile("\"exponent\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ERROR_DIV = Pattern.compile(
            "(?s)<(?:div|p)[^>]*id=\"(?:showError|tips)\"[^>]*>(.*?)</(?:div|p)>");

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    /** 登录失败时抛出，message 直接面向学生展示 */
    public static class LoginException extends RuntimeException {
        public LoginException(String message) {
            super(message);
        }
    }

    /**
     * 用学生账号登录教务系统并抓取课表。
     *
     * @param baseUrl 教务系统根地址，如 http://222.74.42.218/jwglxt
     * @param username 学号 / 工号
     * @param password 教务系统密码（不会被保存或记录）
     * @param teacher  是否教师课表
     */
    public ZfsoftTimetableParser.Result fetchTimetable(String baseUrl, String username, String password,
                                                       boolean teacher, ZfsoftTimetableParser parser) {
        if (username == null || username.isBlank()) {
            throw new LoginException("请输入教务系统账号");
        }
        if (password == null || password.isEmpty()) {
            throw new LoginException("请输入教务系统密码");
        }
        String root = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .connectTimeout(TIMEOUT)
                // 正方教务系统跑在 Tomcat 7 / Tengine 上，只支持 HTTP/1.1；
                // 强制 1.1 可以避免 HTTP/2 连接复用带来的会话/重定向异常
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        // ---------- 1. 登录页 ----------
        String loginHtml = get(client, root + "/xtgl/login_slogin.html");
        String csrf = firstGroup(CSRF, loginHtml);
        log.info("[jwglxt] step1 登录页: len={}, csrftoken={}, 含验证码输入={}",
                loginHtml == null ? 0 : loginHtml.length(), csrf != null,
                loginHtml != null && loginHtml.contains("id=\"yzm\""));
        if (csrf == null) {
            throw new LoginException("教务系统登录页结构异常，请稍后重试或改用同步脚本");
        }

        // ---------- 2. 公钥 ----------
        String keyJson = get(client, root + "/xtgl/login_getPublicKey.html?time="
                + System.currentTimeMillis());
        String modulus = firstGroup(MODULUS, keyJson);
        String exponent = firstGroup(EXPONENT, keyJson);
        log.info("[jwglxt] step2 公钥: modulus={}, exponent={}", modulus != null, exponent != null);
        if (modulus == null || exponent == null) {
            throw new LoginException("教务系统公钥获取失败，请稍后重试");
        }

        // ---------- 3. 加密密码 ----------
        String encrypted = encryptPassword(modulus, exponent, password);
        log.info("[jwglxt] step3 密码加密: 完成 len={}", encrypted.length());

        // ---------- 4. 提交登录 ----------
        String form = "csrftoken=" + enc(csrf)
                + "&language=zh_CN"
                + "&yhm=" + enc(username)
                + "&mm=" + enc(encrypted);
        String result = post(client, root + "/xtgl/login_slogin.html", form,
                "application/x-www-form-urlencoded", root + "/xtgl/login_slogin.html");
        boolean stillLoginPage = result != null && result.contains("id=\"csrftoken\"");
        String tip = errorText(result);
        log.info("[jwglxt] step4 登录提交: len={}, 仍是登录页={}, 提示={}",
                result == null ? 0 : result.length(), stillLoginPage, tip);

        // ---------- 4b. 先进首页：浏览器登录成功后一定会落到这里，正方在此初始化会话 ----------
        try {
            String home = get(client, root + "/xtgl/index_initMenu.html");
            log.info("[jwglxt] step4b 首页: len={}, 被踢回登录页={}",
                    home == null ? 0 : home.length(),
                    home != null && home.contains("id=\"csrftoken\""));
        } catch (RuntimeException e) {
            log.warn("[jwglxt] step4b 首页访问失败: {}", e.getMessage());
        }

        // ---------- 5. 先像浏览器一样打开课表页面，再调数据接口 ----------
        // 正方教务系统的课表页会先初始化会话里的学年/学期等信息，
        // 直接 POST 数据接口有时会拿到空响应，所以这里先 GET 一次页面。
        String indexPage = teacher
                ? "/kbcx/jskbcx_cxXJskbcxIndex.html?gnmkdm=N2151"
                : "/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151";
        String pageHtml = null;
        try {
            pageHtml = get(client, root + indexPage);
            log.info("[jwglxt] step5 课表页: len={}, 仍是登录页={}",
                    pageHtml == null ? 0 : pageHtml.length(),
                    pageHtml != null && pageHtml.contains("id=\"csrftoken\""));
        } catch (RuntimeException ignored) {
            // 页面打不开不影响后续直接调接口
        }

        // ---------- 5b. 逐年学期：正方接口要求 xnm/xqm，空值常返回空响应 ----------
        String[] term = resolveTerm(client, root, pageHtml);
        String termBody = "xnm=" + enc(term[0]) + "&xqm=" + enc(term[1]);
        log.info("[jwglxt] step5b 学年学期: xnm={}, xqm={}", term[0], term[1]);

        String kbApi = teacher ? "/kbcx/jskbcx_cxJsKb.html?gnmkdm=N2151"
                : "/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151";
        String kbJson = post(client, root + kbApi, termBody,
                "application/x-www-form-urlencoded",
                root + indexPage);
        log.info("[jwglxt] step6 课表接口: len={}, 是JSON={}, 片段={}",
                kbJson == null ? 0 : kbJson.length(), looksLikeTimetableJson(kbJson),
                head(kbJson, 120));

        // 空响应时换 GET 再试一次（部分部署两种方法都支持）
        if (!looksLikeTimetableJson(kbJson)) {
            try {
                String viaGet = get(client, root + kbApi + "&" + termBody + "&_="
                        + System.currentTimeMillis());
                if (looksLikeTimetableJson(viaGet)) {
                    kbJson = viaGet;
                    log.info("[jwglxt] step6b GET 方式成功");
                }
            } catch (RuntimeException ignored) {
                // 忽略，继续走会话重试
            }
        }

        // 部分部署要求先进入首页才建立完整会话，失败时补一次再重试
        if (!looksLikeTimetableJson(kbJson)) {
            try {
                get(client, root + "/xtgl/index_initMenu.html");
            } catch (RuntimeException ignored) {
                // 首页打不开不影响重试课表接口
            }
            kbJson = post(client, root + kbApi, termBody,
                    "application/x-www-form-urlencoded", root + "/xtgl/index_initMenu.html");
            log.info("[jwglxt] step6c 会话重试: 是JSON={}, 片段={}",
                    looksLikeTimetableJson(kbJson), head(kbJson, 120));
        }

        String trimmed = kbJson == null ? "" : kbJson.trim();
        if (looksLikeTimetableJson(trimmed)) {
            ZfsoftTimetableParser.Result parsed = parser.parse(trimmed, teacher);
            if (parsed.entries.isEmpty() && parsed.warnings.isEmpty()) {
                parsed.warnings.add("教务系统返回的课表中没有课程记录");
            }
            return parsed;
        }
        // 取不到课表：把接口的真实状态码带进错误信息，便于定位
        String diag = probeStatus(root, kbApi, termBody, cookies);
        log.warn("[jwglxt] step7 诊断: {}", diag);
        throw new LoginException(loginFailureReason(result, trimmed) + "（诊断：" + diag + "）");
    }

    /**
     * 用「不跟随重定向」的方式再打一次课表接口，拿到真实状态码与跳转地址。
     * <b>复用登录后的 Cookie</b>：若带 Cookie 仍 302 到登录页，说明会话没建立。
     */
    private String probeStatus(String root, String api, String body, CookieManager cookies) {
        try {
            HttpClient probe = HttpClient.newBuilder()
                    .cookieHandler(cookies)
                    .connectTimeout(TIMEOUT)
                    .version(HttpClient.Version.HTTP_1_1)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(root + api))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = probe.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String location = response.headers().firstValue("Location").orElse("-");
            String cookieNames = cookies.getCookieStore().getCookies().stream()
                    .map(c -> c.getName())
                    .distinct()
                    .reduce((a, b) -> a + "," + b)
                    .orElse("无");
            return "HTTP " + response.statusCode() + "，Location=" + location
                    + "，bodyLen=" + (response.body() == null ? 0 : response.body().length())
                    + "，Cookie=" + cookieNames;
        } catch (Exception e) {
            return "探测失败：" + e.getClass().getSimpleName();
        }
    }

    /**
     * 解析学年 / 学期（正方接口参数 xnm / xqm）。
     * 依次尝试：课表页面里的隐藏字段或下拉框 → 学年学期接口 → 兜底留空。
     */
    private String[] resolveTerm(HttpClient client, String root, String pageHtml) {
        String[] fromPage = extractTermFromHtml(pageHtml);
        if (fromPage != null) {
            return fromPage;
        }
        try {
            String json = get(client, root + "/xtgl/index_cxXnxq.html");
            String[] fromApi = extractTermFromJson(json);
            if (fromApi != null) {
                return fromApi;
            }
            log.info("[jwglxt] 学年学期接口原文片段: {}", head(json, 160));
        } catch (RuntimeException ignored) {
            // 接口不可用则留空
        }
        return new String[]{"", ""};
    }

    private String[] extractTermFromHtml(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        String xnm = firstMatch(html,
                "id=\"xnm\"[^>]*value=\"(\\d{4})\"",
                "name=\"xnm\"[^>]*value=\"(\\d{4})\"",
                "value=\"(\\d{4})\"[^>]*id=\"xnm\"");
        String xqm = firstMatch(html,
                "id=\"xqm\"[^>]*value=\"(\\d{1,2})\"",
                "name=\"xqm\"[^>]*value=\"(\\d{1,2})\"",
                "value=\"(\\d{1,2})\"[^>]*id=\"xqm\"");
        if (xnm != null && xqm != null) {
            return new String[]{xnm, xqm};
        }
        // 下拉框：取 selected 的 option
        String selXnm = firstMatch(html,
                "id=\"xnm\"(?s).*?<option[^>]*value=\"(\\d{4})\"[^>]*selected",
                "<option[^>]*value=\"(\\d{4})\"[^>]*selected[^>]*>\\s*\\d{4}-\\d{4}");
        String selXqm = firstMatch(html,
                "id=\"xqm\"(?s).*?<option[^>]*value=\"(\\d{1,2})\"[^>]*selected");
        if (selXnm != null && selXqm != null) {
            return new String[]{selXnm, selXqm};
        }
        return null;
    }

    private String[] extractTermFromJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        // {"currentXnxq":"2025-2026-1", ...} 或 xnxqOptions 数组
        String cur = firstMatch(json, "\"currentXnxq\"\\s*:\\s*\"(\\d{4})-(\\d{4})-(\\d{1,2})\"");
        if (cur != null) {
            String year = firstMatch(json, "\"currentXnxq\"\\s*:\\s*\"(\\d{4})-");
            String termNo = firstMatch(json, "\"currentXnxq\"\\s*:\\s*\"\\d{4}-\\d{4}-(\\d{1,2})\"");
            if (year != null && termNo != null) {
                return new String[]{year, mapTermNo(termNo)};
            }
        }
        String xnm = firstMatch(json, "\"xnm\"\\s*:\\s*\"(\\d{4})\"");
        String xqm = firstMatch(json, "\"xqm\"\\s*:\\s*\"(\\d{1,2})\"");
        if (xnm != null && xqm != null) {
            return new String[]{xnm, xqm};
        }
        return null;
    }

    /** 正方学期序号 1/2/3 → xqm 代码 3/12/16 */
    private static String mapTermNo(String no) {
        return switch (no) {
            case "1" -> "3";
            case "2" -> "12";
            case "3" -> "16";
            default -> no;
        };
    }

    private static String firstMatch(String text, String... patterns) {
        if (text == null) {
            return null;
        }
        for (String p : patterns) {
            Matcher m = Pattern.compile(p).matcher(text);
            if (m.find()) {
                return m.groupCount() >= 1 ? m.group(1) : m.group();
            }
        }
        return null;
    }

    // ==================== 内部工具 ====================

    // 被 fetchTimetable 调用：把登录页/课表接口的真实返回翻译成面向学生的失败原因
    // （验证码、账号密码错误、登录页原样返回、登录成功但无课表数据）
    private String loginFailureReason(String loginPage, String kbResponse) {
        if (loginPage != null && loginPage.contains("验证码")) {
            String err = errorText(loginPage);
            if (err != null && err.contains("验证码")) {
                return "教务系统要求输入登录验证码，请改用「从教务系统导入」+ 同步脚本方式";
            }
        }
        String err = errorText(loginPage);
        if (err != null && !err.isBlank()) {
            return "教务系统登录失败：" + err;
        }
        if (loginPage != null) {
            for (String phrase : new String[]{"用户名或密码不正确", "密码不正确", "用户不存在",
                    "账号不存在", "账户已被锁定", "用户名不能为空"}) {
                if (loginPage.contains(phrase)) {
                    return "教务系统登录失败：" + phrase;
                }
            }
            if (loginPage.contains("id=\"csrftoken\"")) {
                // 登录页被原样返回但没有错误提示：多半是表单校验未通过
                return "教务系统未接受本次登录（登录页原样返回）";
            }
        }
        return "登录成功，但教务系统没有返回课表数据";
    }

    // 被 fetchTimetable / loginFailureReason 调用：从 id="showError" 或 id="tips" 容器抽纯文本错误提示
    private String errorText(String html) {
        if (html == null) {
            return null;
        }
        Matcher m = ERROR_DIV.matcher(html);
        if (m.find()) {
            String text = m.group(1).replaceAll("<[^>]+>", "").trim();
            return text.isEmpty() ? null : text;
        }
        return null;
    }

    // 被 fetchTimetable 第 3 步调用：用正方返回的 modulus/exponent 组 RSA 公钥，PKCS#1 v1.5 加密密码后 Base64
    private String encryptPassword(String modulusB64, String exponentB64, String password) {
        try {
            byte[] mod = Base64.getDecoder().decode(modulusB64.replace("\\/", "/"));
            byte[] exp = Base64.getDecoder().decode(exponentB64.replace("\\/", "/"));
            BigInteger m = new BigInteger(1, mod);
            BigInteger e = new BigInteger(1, exp);
            PublicKey pub = KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(m, e));
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, pub);
            byte[] out = cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception ex) {
            throw new LoginException("密码加密失败，请稍后重试");
        }
    }

    // 被 fetchTimetable / resolveTerm 调用：带浏览器 UA 的 GET（登录页、公钥、首页、课表页、学年学期接口）；
    // 连不上时统一抛 LoginException("无法连接教务系统，请检查网络：...")
    private String get(HttpClient client, String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return response.body();
        } catch (Exception e) {
            throw new LoginException("无法连接教务系统，请检查网络：" + e.getClass().getSimpleName());
        }
    }

    private String post(HttpClient client, String url, String form, String contentType) {
        return post(client, url, form, contentType, url);
    }

    // 被 fetchTimetable 调用（登录提交 / 课表接口 / 会话重试）：带 Referer、X-Requested-With 的 form POST，
    // 4 参重载默认以目标 URL 自身作 Referer
    private String post(HttpClient client, String url, String form, String contentType, String referer) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
                    .header("Content-Type", contentType == null
                            ? "application/x-www-form-urlencoded" : contentType)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Referer", referer == null ? url : referer)
                    .header("Accept", "text/html,application/json,application/xhtml+xml,*/*;q=0.8")
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return response.body();
        } catch (Exception e) {
            throw new LoginException("无法连接教务系统，请检查网络：" + e.getClass().getSimpleName());
        }
    }

    /** 只取响应前若干字符用于诊断，避免日志过大 */
    private static String head(String text, int max) {
        if (text == null) {
            return "";
        }
        String one = text.replaceAll("\\s+", " ").trim();
        return one.length() <= max ? one : one.substring(0, max) + "...";
    }

    // 被 fetchTimetable 调用：判断响应是否为「以 { 开头且含 kbList」的课表 JSON（用于区分登录页 HTML）
    private static boolean looksLikeTimetableJson(String body) {
        if (body == null) {
            return false;
        }
        String t = body.trim();
        return t.startsWith("{") && t.contains("kbList");
    }

    private static String firstGroup(Pattern pattern, String text) {
        if (text == null) {
            return null;
        }
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}