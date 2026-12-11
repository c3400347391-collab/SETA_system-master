package com.seta.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 全局配置。
 *
 * <p>系统首页为静态页 static/index.html；
 * 这里把 /index 转发到 /index.html，
 * 保证旧链接/旧跳转仍然有效（例如 BBS returnCenter 等处的跳转习惯）。</p>
 *
 * <p><b>接口链路总览（本类不用 @GetMapping/@PostMapping，用 ViewControllerRegistry 注册路由）：</b></p>
 * <ul>
 *   <li>GET {@code /index} —— 门户首页地址，302 到 {@code /index.html}（静态首页）。
 *       来处：#1 模板 {@code templates/admin/index.html} 右下角「返回门户首页」链接 {@code ../index}；
 *       #2 浏览器地址栏/收藏夹里指向站点根的旧地址；#3 其他模块沿用旧路径 returnCenter 到站点根时。</li>
 *   <li>本类不查询任何表、不返回 JSON、不做权限校验，仅做一次路径映射。</li>
 * </ul>
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    // 链路：templates/admin/index.html 的「返回门户首页」../index、浏览器旧地址/收藏的 /index
    //       → GET /index（Spring MVC ViewController，非注解端点）
    //       → 302 重定向 /index.html → static/index.html 门户首页（登录弹窗 / 游客留言）
    //       权限：无校验；本方法不查表、不返回 JSON
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // /index → 静态首页
        registry.addRedirectViewController("/index", "/index.html");
    }
}
