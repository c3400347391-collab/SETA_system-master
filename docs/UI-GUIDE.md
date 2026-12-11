# SETA 前端视觉规范（UI Guide）

> 本文件描述本轮改版统一使用的设计语言与组件。所有页面必须遵循同一套规范，
> 以保证「学生端 / 教师端 / 管理端 / 论坛 / 门户」看起来是同一个产品。

## 1. 资源引入（每个页面必备）

页面 `<head>` 中必须包含（路径按目录深度调整）：

```html
<!-- 统一前端资源：本地 Bootstrap + SETA 主题（不依赖外部 CDN） -->
<link href="/css/bootstrap.min.css" rel="stylesheet">
<link href="/css/seta-theme.css" rel="stylesheet">
<script src="/js/jquery.min.js"></script>
<script src="/js/bootstrap.min.js"></script>
<script src="/js/seta-ui.js" defer></script>
```

- 根目录页面用 `css/`、`js/`；`student/`、`teacher/`、`admin/`、`BBS/` 用 `../`；
  `common/login/`、`common/register/`、`common/infoModify/`、`common/messageManagement/`、`common/passwordModify/` 用 `../../`。
- **禁止**再引入任何外部 CDN（bootstrap、jquery、font-awesome、layui、google fonts）。
- **禁止**再使用 `<img src="img/...">`：项目内不存在 `img/` 目录。头像一律用字母/汉字色块 `.seta-avatar`。

## 2. 设计变量

| 用途 | 值 |
| --- | --- |
| 主色 | `#4f46e5`（主渐变 `#6366f1 → #8b5cf6 → #a855f7`） |
| 深色底 | `linear-gradient(140deg,#1e1b4b,#312e81,#4c1d95)` |
| 页面底色 | `#f4f6fc` |
| 正文色 | `#334155`，标题 `#0f172a`，次要文字 `#64748b` |
| 描边 | `#e6eaf3`，圆角 10 / 14 / 20 / 999px |

这些变量已封装在 `css/seta-theme.css` 的 `:root` 中，页面不必重复定义颜色。

## 3. 页面骨架

### 3.1 控制台页（学生 / 教师 / 管理 / 论坛）

```html
<body>
  <nav class="navbar navbar-default navbar-fixed-top" role="navigation">
    <div class="container">
      <div class="navbar-header">
        <button type="button" class="navbar-toggle collapsed" data-toggle="collapse"
                data-target="#seta-navbar" aria-expanded="false">
          <span class="sr-only">展开导航</span>
          <span class="icon-bar"></span><span class="icon-bar"></span><span class="icon-bar"></span>
        </button>
        <a class="navbar-brand" href="...">软件工程教学辅助系统</a>
      </div>
      <div class="collapse navbar-collapse" id="seta-navbar">
        <ul class="nav navbar-nav navbar-right">
          <li class="active"><a href="..."><span class="glyphicon glyphicon-home"></span>首页</a></li>
          <li><a href="..."><span class="glyphicon glyphicon-envelope"></span>私信</a></li>
          <li><a href="..."><span class="glyphicon glyphicon-comment"></span>论坛</a></li>
          <li><a href="..."><span class="glyphicon glyphicon-user"></span>个人中心</a></li>
          <li><a href="..."><span class="glyphicon glyphicon-off"></span>登出</a></li>
        </ul>
      </div>
    </div>
  </nav>

  <main class="seta-main">
    <div class="container">
      <ul class="breadcrumb">…</ul>
      …页面内容…
    </div>
  </main>

  <footer class="footer">…沿用各页原有页脚结构即可…</footer>
</body>
```

要点：
- 导航必须是 **body 的直接子元素**（不要再套 `container > row > col-md-12`）。
- 品牌文字统一为「软件工程教学辅助系统」，链接到本角色首页。
- 当前页所在的 `<li>` 加 `class="active"`。
- 图标只用 Bootstrap 的 glyphicon 类名（`js/seta-ui.js` 会把它替换成内联 SVG）；
  不要引入图标字体。可用的有：home、envelope、comment、user、off、search、plus、
  trash、edit、download、upload、file、folder-open、picture、music、film、th-large、
  play、globe、chevron-right、chevron-left、ok、remove、exclamation-sign、lock、
  calendar、time、star、book、education、cog、stats、list、arrow-right、bell、
  clipboard、send、tag。

### 3.2 认证页（登录 / 注册 / 找回密码）

使用左右分栏的 `.auth-layout`：

```html
<body class="seta-auth">
  <div class="auth-layout">
    <aside class="auth-aside">
      <div class="auth-aside__brand">软件工程教学辅助系统</div>
      <div>
        <h1 class="auth-aside__title">让教与学<br>在一处发生</h1>
        <p class="auth-aside__desc">课程通知 · 教学资料 · 作业提交 · 小组协作 · 在线答疑</p>
        <ul class="auth-aside__points">
          <li><span class="glyphicon glyphicon-ok"></span>课程通知实时触达</li>
          …
        </ul>
      </div>
      <div class="auth-aside__foot">浙江大学 ·《软件需求工程》G01 组</div>
    </aside>
    <main class="auth-main">
      <div class="auth-card">
        <h1 class="auth-card__title">登录</h1>
        <p class="auth-card__desc">使用学号 / 工号登录教学辅助系统</p>
        <form>…</form>
        <div class="auth-card__links">…</div>
      </div>
    </main>
  </div>
</body>
```

## 4. 组件速查

### 4.1 版块标题

```html
<div class="seta-section">
  <div>
    <span class="seta-section__eyebrow">Courses</span>
    <h2 class="seta-section__title">我的课程</h2>
    <p class="seta-section__desc">可选的一行说明</p>
  </div>
</div>
```

简单标题也可以用旧的 `<blockquote><h3>标题</h3></blockquote>`（已做样式兼容），或 `.page-header > h3`。

### 4.2 卡片

```html
<div class="seta-card">
  <div class="seta-card__head"><h3 class="seta-card__title">标题</h3></div>
  <div class="seta-card__body">内容</div>
  <div class="seta-card__foot"><button class="btn btn-primary">保存</button></div>
</div>
```

工具栏卡片（列表页顶部）：

```html
<div class="seta-card">
  <div class="seta-card__body seta-flex seta-flex--between">
    <div class="seta-flex">
      <span class="seta-chip seta-chip--primary">共 12 条</span>
      <span class="seta-chip">按时间排序</span>
    </div>
    <div class="seta-flex">
      <button class="btn btn-default">导出</button>
      <button class="btn btn-primary"><span class="glyphicon glyphicon-plus"></span>新增</button>
    </div>
  </div>
</div>
```

### 4.3 课程卡片（学生 / 教师首页）

```html
<article class="course-card">
  <span class="course-card__badge">计算机学院 · 专业必修</span>
  <h3 class="course-card__title">软件需求工程</h3>
  <p class="course-card__desc">课程简介，最多 2–3 行。</p>
  <div class="course-card__foot">
    <span class="course-card__meta"><span class="glyphicon glyphicon-user"></span>邢卫</span>
    <button class="course-card__action" onclick="jump(...)">进入课程<span class="glyphicon glyphicon-arrow-right"></span></button>
  </div>
</article>
```

网格容器：`<div class="seta-grid">…</div>`（自动 300px 一行多列）。

### 4.4 教师 / 人物卡片

```html
<article class="profile-card">
  <span class="seta-avatar">邢</span>
  <h2>邢卫</h2>
  <div class="profile-card__role">副教授 · 计算机学院</div>
  <p>简介文字…</p>
  <a class="btn btn-default btn-sm" href="…">查看详情</a>
</article>
```

`.seta-avatar` 另有 `--cyan / --amber / --green / --rose` 修饰，`--lg / --sm` 尺寸修饰。

### 4.5 表格

```html
<div class="seta-table-card">
  <table class="table table-hover">
    <thead><tr><th>课程</th><th>操作</th></tr></thead>
    <tbody><tr><td>…</td><td><span class="seta-act">编辑</span></td></tr></tbody>
  </table>
</div>
```

- 操作按钮用 `.seta-act`、`.seta-act--danger`、`.seta-act--muted`。
- 空数据行：`<tr><td colspan="6" class="seta-empty-cell">暂无数据</td></tr>`。

### 4.6 提示 / 空状态

```html
<div class="alert alert-info">说明文字</div>

<div class="seta-empty">
  <div class="seta-empty__icon"><span class="glyphicon glyphicon-inbox"></span></div>
  <div class="seta-empty__title">暂无课程通知</div>
  <p class="seta-mb-0">教师发布通知后会显示在这里。</p>
</div>
```

### 4.7 表单

- 每个字段：`<div class="form-group"><label>…</label><input class="form-control">…</div>`
- 单选用胶囊：

```html
<div class="seta-choice-group">
  <label class="seta-choice"><input type="radio" name="x" checked><span class="seta-choice__dot"></span>学生</label>
  <label class="seta-choice"><input type="radio" name="x"><span class="seta-choice__dot"></span>教师</label>
</div>
```

- 搜索框：

```html
<div class="seta-search">
  <input type="text" placeholder="搜索姓名 / 学号">
  <button class="btn btn-primary">搜索</button>
</div>
```

- 单列表单卡片：`.seta-form-card`（最大 640px，居中）。

### 4.8 数据概览

```html
<div class="row">
  <div class="col-md-3 col-sm-6">
    <div class="stat-card">
      <span class="stat-card__icon"><span class="glyphicon glyphicon-book"></span></span>
      <div><div class="stat-card__value">6</div><div class="stat-card__label">门课程</div></div>
    </div>
  </div>
</div>
```

### 4.9 页头 / 问候

控制台首页用 `.jumbotron`（已改造成深色渐变卡片）：

```html
<div class="jumbotron">
  <h1><span id="name"></span><span id="type"></span><span id="greet"></span></h1>
  <p>一周概览与待办</p>
</div>
```

**不要**保留旧的 `font-size:80px` 内联样式，字号由 `.jumbotron h1` 控制。

## 5. 硬性规则（改版时务必遵守）

1. **不动逻辑**：服务端脚本、变量、循环、SQL 一律保持原样；只改 HTML/CSS 与 `class`。
2. **不动 JS 钩子**：所有 `id`、`name`、`onclick`、`data-*`、AJAX 的 URL 必须保留；
   由 JS 拼接的模板字符串要同步改成新组件结构（类名可换，`onclick` 参数顺序不能变）。
3. **不新增外部依赖**，不引入网络字体和图片。
4. **中文文案**：界面文案保持简体中文，语气统一（「暂无数据」「发布课程通知」等）。
5. **响应式**：320px 以上不出现横向滚动；表格外层套 `.table-responsive` 或 `.seta-table-card`。
6. **语义与可访问性**：按钮用 `<button>`，导航用 `<nav>`，表单控件配 `<label>`；装饰性图标加 `aria-hidden="true"` 由脚本处理。
7. **删除失效元素**：`<img src="img/...">`、`<script src="...bootstrap-theme.min.css">`、
   `v3/layoutit.css`、`v3/scripts.min.js` 等 404 资源全部移除。
8. 旧页面的 `<style>` 里如果只是给某个元素加背景色/边框，删掉它，改用主题类。

## 6. 验证

改完后页面应满足：
- 打开控制台无 404、无 `ReferenceError`；
- 1440px 与 390px 宽度下都没有横向滚动；
- 顶部导航高度 68px，内容不被遮挡（`body` 已有 68px 上内边距）；
- 所有图标都能渲染成线性 SVG（`document.querySelectorAll('svg.seta-icon')` 有值）。
## 7. 本项目（Java / Spring Boot 版）约定

- 页面位置：
  - `src/main/resources/static/`：纯静态页（门户首页、登录注册、学生端、教师端、课表等），浏览器直接访问。
  - `src/main/resources/templates/`：Thymeleaf 模板（管理端、论坛、课程/教师详情），由 Spring 渲染。
- 资源一律用**绝对路径**：`/css/xxx.css`、`/js/xxx.js`、`/img/xxx.png`。
- 形如 `xxx`、`admin/index` 的链接是 **Spring 控制器映射的 URL**，不是文件，**不要改写成 .html**。
- 模板里的 `th:text` / `th:each` / `th:href` / `th:if` / `th:replace` 是后端绑定，**必须原样保留**；
  只改它们外层的 HTML 结构与 class。
- 管理端导航与页脚由 `templates/admin/fragments.html` 的 `navbar` / `footer` 片段统一提供，
  改这一处即可覆盖 15 个管理页。
- 图片：`/img/logo.png` 与 `/img/ic_person_*.png` 存在，但人物卡统一使用 `.seta-avatar` 汉字色块，视觉更统一。
- 改完页面后由主 Agent 统一 `mvn package` + 重启，**执行者不要自己起服务或打包**。