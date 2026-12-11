# SETA 功能回归测试

三份 Node 脚本，直接打真实 HTTP 接口（无需浏览器、无需额外依赖，Node 18+）。

## 前置

1. 启动应用（默认 `http://127.0.0.1:8080`）：
   ```bash
   mvn -o -DskipTests package
   java -jar target/seta-java-1.0.0.jar
   ```
2. 确认 MySQL 里 `software_eng` 有测试数据（`sql-files` 初始化脚本），演示账号：
   - 学生 `2414500055 / 2414500055`（学号即密码；`2414500056` 同样可用）
   - 教师 `jiaoshi / 123456`（另有 `jiaoshi2 / 123456`）
   - 助教 `zhujiao / 123456`
   - 管理员 `admin / admin`

   > 若你的数据库还是旧种子数据（学生 `xuesheng / 123456`），把脚本里的学生账号改回去即可；
   > 当前项目使用学号登录，登录页也提示「使用学号 / 工号登录」。

## 运行

```bash
node docs/qa/auth-and-pages.test.js         # 70 项：登录/门户/学生/教师/管理/论坛基础接口
node docs/qa/student-teacher-flow.test.js   # 37 项：资料、私信、小组、作业提交、批改、资料库、量规、课表
node docs/qa/admin-bbs-timetable.test.js    # 24 项：管理端 CRUD、密码修改、论坛发帖/回复/删除、课表、作业全流程
```

可传入自定义地址：`node docs/qa/auth-and-pages.test.js http://127.0.0.1:8080`

退出码 0 表示全部通过；失败项会打印 `[FAIL] 名称 :: 原因`。

## 说明

- 脚本会创建少量临时数据（课程、教师、班级、通知、作业、帖子等）并尽量自行删除；
  若中途失败可能残留，测试后可用名称前缀 `自动化测试` / `测试` 清理。
- 管理端「修改课程 / 添加班级」依赖 session 中的 `coid`，脚本会先访问对应详情页预热，这是原系统的既有设计。
- 学生作业提交用例覆盖两种结果：已过期作业返回 `fail_overtime`、未过期作业提交成功。
- 论坛删除是软删除（`frozon=1`），与原有行为一致，帖子不会物理消失。
## 修复点专项与死链检查

```bash
node docs/qa/verify-fixes.test.js   # 14 项：作业提交(在线/离线)、作业修改、登录跳转与链接
node docs/qa/link-check.test.js     # 抓取 45 个页面的全部本地链接并逐个请求，报告死链
```

`link-check` 会把表单 action 的 405（路由存在但只接受 POST）视为正常。
修复清单见 [../FIXES.md](../FIXES.md)。
## 更多脚本

```bash
node docs/qa/anon-api.test.js       # 未登录遍历全部接口（150 个），要求 5xx = 0
node docs/qa/link-check.test.js     # 只读爬取，检查死链（会跳过所有删除/保存类链接）
node docs/qa/verify-fixes.test.js   # 修复点专项回归
node docs/qa/home-reminder.test.js  # 返回主页 / 24 小时作业提醒专项（11 项）
```

> **安全提醒**：`link-check.test.js` 只会请求只读链接，且把 404/410 之外的状态
> （400/401/403/405）视为“路由存在”。**不要**把 `delete`、`logout` 这类带副作用的
> 链接加回爬取范围，否则会在登录态下真的执行删除。
>
> 测试会创建少量临时数据（课程/教师/班级/作业/帖子），跑完请用名称前缀
> `自动化测试` / `测试` 清理；也可以直接用 `docs/qa/backup/software_eng.sql` 还原数据库。