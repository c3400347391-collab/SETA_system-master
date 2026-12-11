package com.seta.util;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * BBS 模块与根目录页面共用的“alert / JS 跳转”输出工具。
 *
 * <p>表单处理页（BBS/post、BBS/reply、BBS/delete、
 * 根目录 leaveMessage、deletePMsg 等）不渲染完整页面，而是直接输出：</p>
 * <pre>&lt;script language='javascript' type='text/javascript'&gt;
 * alert('提示文案');history.go(-1);&lt;/script&gt;</pre>
 * <p>或</p>
 * <pre>&lt;script language='javascript' type='text/javascript'&gt;
 * alert('请先登录');window.location.href='../common/login.html';&lt;/script&gt;</pre>
 * <p>浏览器弹出提示后由 JS 完成回退/跳转。输出完全相同的 HTML 片段，
 * 保证提示文案与跳转行为逐字一致。</p>
 *
 * <p><b>接口链路总览（本类无 HTTP端点，被下列“只弹窗/跳转、不渲染页面”的端点调用）：</b></p>
 * <ul>
 *   <li>{@link #alertTo(String, String)} ← BBS/post、BBS/reply、BBS/delete（成功/失败后
 *       {@code window.location.href='index'}）、BBS/login（失败回 ../common/login.html）、
 *       BBS/index 等待登录页（"请先登录" → ../common/login.html，管理员 → ../admin/admin_login）、
 *       根目录 deletePMsg（"管理员请先登录"）</li>
 *   <li>{@link #alertGoBack(String)} ← BBS/reply（"回复成功~" / "回复失败！" 后 history.go(-1)）、
 *       根目录 leaveMessage（"留言成功" / "留言失败"）、deletePMsg（"删除留言成功/失败"）</li>
 *   <li>{@link #redirectTo(String)} ← BBS/login 登录成功（不弹窗直接 {@code window.location.href='index'} 进论坛首页）</li>
 *   <li>{@link #html(String)} ← 把上述字符串以 {@code text/html;charset=UTF-8} 包成 ResponseEntity，
 *       供无 @ResponseBody 的 @Controller 方法返回（否则 Spring 会当作视图名解析）</li>
 *   <li>涉及数据表：无（本类不访问数据库，只拼 HTML 片段）；跳转落点全部是静态页/页面控制器。</li>
 * </ul>
 */
public final class JsPageUtil {

    /** 页面输出编码为 UTF-8，统一以 text/html;charset=UTF-8 响应 */
    public static final MediaType TEXT_HTML_UTF8 = MediaType.parseMediaType("text/html;charset=UTF-8");

    private JsPageUtil() {
    }

    /**
     * 构造脚本片段。
     * 被 {@link #alertGoBack(String)} / {@link #alertTo(String, String)} 转调，本身不直接对外。
     *
     * @param message alert 弹出的提示文案（如 "发表成功"）
     * @param js      alert 之后的 JS 动作（如 "history.go(-1);" 或 "window.location.href='index';"）
     */
    public static String script(String message, String js) {
        return "<meta charset=\"utf-8\">\n"
                + "<script language='javascript' type='text/javascript'>alert('" + message + "');" + js + "</script>";
    }

    /** alert 提示后 history.go(-1) 回上一页 —— 即 alert('xxx');history.go(-1);
     *  被 BbsActionController#reply（回复成功/失败）、HomePageController#leaveMessage（留言成功/失败）、
     *  HomePageController#deletePMsg（删除留言成功/失败）使用。 */
    public static String alertGoBack(String message) {
        return script(message, "history.go(-1);");
    }

    /** alert 提示后跳转到指定 URL —— 即 alert('xxx');window.location.href='yyy';
     *  被 BBS/post、BBS/delete（跳回 index）、BBS/login 失败（回 ../common/login.html）、
     *  BBS 各页面的“请先登录”与 deletePMsg 的“管理员请先登录”使用。 */
    public static String alertTo(String message, String url) {
        return script(message, "window.location.href='" + url + "';");
    }

    /** 不弹窗、仅 JS 跳转 —— 即 window.location.href='yyy'（如 BBS/login 登录成功后）
     *  被 BbsLoginController#login 在登录成功/已登录时调用，跳 BBS/index（论坛首页 pages 控制器）。 */
    public static String redirectTo(String url) {
        return "<meta charset=\"utf-8\">\n"
                + "<script language='javascript' type='text/javascript'>window.location.href='" + url + "';</script>";
    }

    /** 以 text/html;charset=UTF-8 输出 HTML 片段（用于 @Controller 无 @ResponseBody 的方法）
     *  被 BbsPageController、BbsActionController、BbsLoginController、HomePageController 的
     *  alert/跳转类端点调用，确保 Spring 不去解析视图名。 */
    public static ResponseEntity<String> html(String body) {
        return ResponseEntity.ok().contentType(TEXT_HTML_UTF8).body(body);
    }
}
