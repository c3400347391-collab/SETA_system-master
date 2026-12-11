# SETA 项目注释规范（本轮统一执行）

> 目标：让每个接口都能回答三个问题——
> **① 它从哪个页面/JS 来？② 后端哪个类/方法处理？③ 数据从哪些表来、返回或跳到哪里去？**

本轮只加注释，**不得修改任何可执行代码、字符串、URL、SQL、HTML 结构**。
如果发现代码本身有问题，只在返回结果里记一笔，不要改。

---

## 一、Java 注释格式

### 1. 每个 Controller / Service 类头

保留原有 Javadoc，在类头中补一段「接口链路总览」，列出本类负责的端点、主要调用页面、涉及的数据表：

```java
/**
 * ...原有说明...
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>学生课程页 static/student/Course_list.html → GET /student/Course_list
 *       → 本类 {@link #courseList()} → course/class/attend → JSON 数组</li>
 *   <li>...</li>
 * </ul>
 */
```

### 2. 每个 @GetMapping / @PostMapping 方法上方

统一加 2~4 行 `//` 注释（不要动已有 Javadoc；如没有 Javadoc，可补一段简短 Javadoc + 链路注释）：

```java
    // 链路：static/student/Course_list.html（课程卡片）
    //       → GET /student/Course_list
    //       → 本方法 → 查询 course/class/attend
    //       → 返回 JSON 数组（coid/clid/tid/coname...）→ 页面渲染 .course-card
    @GetMapping("/student/Course_list")
```

必须写清楚：
- **来处**：具体页面/JS 文件 + 函数/按钮/表单（如 `Course_list.html` 的 `$.ajax`、`teacher/homework.html` 的“发布”按钮、地址栏直接访问）。
- **功能**：一句话说明业务动作。
- **去向**：查询/写入哪些表；返回 JSON 的用途，或 302/JS 跳转到哪个页面。
- **权限**（如有）：学生/教师/助教/管理员校验。

### 3. 内部方法

在方法上方加一行说明「被谁调用 + 做什么」，例如：
```java
// 被 courseList()/Course_main 页调用：按 coid 查课程+班级，拼成页面卡片数据
```
不要给 getter/setter、显而易见的循环加噪音注释。

---

## 二、HTML 页面注释格式

在每个 HTML 文件最顶部（`<!DOCTYPE html>` 之前或之后）加一段注释：

```html
<!--
  ==========================================================================
  页面：/student/Course_list.html（学生端“我的课程”）
  功能：展示当前学生已选课程卡片，点击进入课程主页；顶部导航到课表/私信/论坛/个人中心。
  接口：GET /student/Course_list        课程列表
        GET /student/reminder/list      24 小时内截止作业（seta-ui.js 全局提醒条）
  跳转：课程卡片 → Course_main.html?tid=&coid=&clid=
        导航 → ../timetable.html / ../common/messageManagement/message_manage.html / ../BBS/login
  后端：StudentController#courseList、HomeworkRemindController#studentReminders
  ==========================================================================
-->
```

- Thymeleaf 模板同样加在文件顶部；不要动 `th:*` 属性。
- 只描述本页真实存在的接口和跳转，不要抄模板。
- 页面里的关键区块（如“作业列表”“发帖弹窗”）可在对应 `<div>` 前加一行 `<!-- 区块：... -->`，但不要过度。

---

## 三、JS 文件注释格式

在文件顶部加：

```js
/**
 * 文件：static/js/timetable.js
 * 用途：课表页的周次切换、课程增删改、教务系统导入。
 * 调用接口：
 *   GET  /timetable/detail?week=      读取某周课表
 *   POST /timetable/save              新增/修改课程
 *   POST /timetable/delete            删除课程
 *   POST /timetable/import            导入教务文件
 * 页面入口：static/timetable.html
 * 跳转：未登录 → /common/login/login.html
 */
```

---

## 四、SQL / 配置

- `sql/extra-schema.sql`：每张表补充「谁写入 / 谁读取 / 关键字段含义」，已有注释的不要删。
- `sql/demo-data.sql`：每段说明「为什么改、改哪些行、对演示有什么影响」。
- `application.yml`：每个配置项补一行中文说明（已有保留）。

---

## 五、接口地图

每个模块同时产出一份 Markdown 片段，放到：
`docs/interface-map/<编号>-<模块>.md`

统一表头：

```markdown
## 模块名

| 接口 | 方法 | 功能 | 前端入口（从哪来） | 后端处理（到哪去） | 数据表 | 返回/跳转 |
| --- | --- | --- | --- | --- | --- | --- |
| `/student/Course_list` | GET | 学生课程列表 | `static/student/Course_list.html` 的 `$.ajax` | `StudentController#courseList` | course/class/attend | JSON 数组 → 课程卡片 |
```

要求：
- 覆盖本模块**所有** `@GetMapping/@PostMapping`（包括只被跳转/表单使用的端点）。
- URL 用反引号，方法写 GET/POST。
- “前端入口”写具体文件和触发位置；没有前端调用的（如 302 中间页、定时任务）写“无直接前端入口：由 X 跳转/调用”。
- “返回/跳转”写 JSON 键、HTML 模板名、302 目标或 JS alert 目标。

---

## 六、禁止事项

1. 不改任何代码逻辑、SQL、URL、HTML 结构、CSS 选择器。
2. 不重构、不格式化整文件、不删除原有注释。
3. 不注释第三方库（jquery/bootstrap/excanvas/pieChart/mermaid）。
4. 文件必须保持 UTF-8（无 BOM）。
5. 注释里不要写“TODO”“待补充”等占位词，必须写实际情况。