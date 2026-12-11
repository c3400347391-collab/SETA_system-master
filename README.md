# SETA 教学辅助系统（Java 版）

软件需求工程课程项目：Spring Boot 3.3.5 + MySQL 8 + Thymeleaf / 原生 jQuery 页面，
保留原有 `` 接口路径、接口参数与页面交互。

## 在线演示部署

[![Deploy to Render](https://render.com/images/deploy-to-render-button.svg)](https://render.com/deploy?repo=https://github.com/c3400347391-collab/SETA_system-master)

仓库已包含 `Dockerfile`、`render.yaml` 和演示数据，可在 Render 免费计划一键部署
（Spring Boot + 内置 MariaDB）。详细步骤见 [docs/DEPLOY_RENDER.md](docs/DEPLOY_RENDER.md)。

## 快速启动

```bash
# 1. 确认 MySQL 已启动，software_eng 库存在（账号 sem / sem2016）
# 2. 打包并运行
cd seta-java
mvn -o -DskipTests package
java -jar target/seta-java-1.0.0.jar --server.port=8081
```

打开 <http://127.0.0.1:8081/>。

> 默认端口是 8080；如果 8080 被占用（例如被本机调试服务占用），
> 用上面的 `--server.port=8081` 即可。数据库连接在
> `src/main/resources/application.yml`。

## 演示账号

| 角色 | 用户名 | 密码 |
| --- | --- | --- |
| 学生 | `2414500055` | `2414500055` |
| 学生 | `2414500056` | `2414500056` |
| 教师 | `jiaoshi` | `123456` |
| 教师 | `jiaoshi2` | `123456` |
| 助教 | `zhujiao` | `123456` |
| 管理员 | `admin` | `admin` |

学生登录页：`/common/login/login.html`；管理员：`/admin/index`。

## 文档

- **项目与代码导读**：[docs/PROJECT_GUIDE.md](docs/PROJECT_GUIDE.md)
- **接口全景图（从哪来 → 到哪去）**：[docs/INTERFACE_MAP.md](docs/INTERFACE_MAP.md)
- **注释规范**：[docs/COMMENTING_GUIDE.md](docs/COMMENTING_GUIDE.md)
- **演示指引（推荐先看）**：[docs/DEMO.md](docs/DEMO.md)
- Java 开发规范：[PORTING_GUIDE.md](PORTING_GUIDE.md)
- 修复清单：[docs/FIXES.md](docs/FIXES.md)
- 功能说明：`docs/RUBRIC_FEATURE.md`、`docs/TIMETABLE_FEATURE.md`、`docs/UI-GUIDE.md`
- 回归测试：[docs/qa/README.md](docs/qa/README.md)

## 时间保鲜

启动时会自动执行 `src/main/resources/sql/demo-data.sql`，把论坛、私信、作业、
公告、资料里“很久以前”的日期刷新到最近两周内，并把已截止的种子作业重排到未来。
因此**每次启动后演示页面的时间都是最近的**，无需手工改数据。

## 新增交互（本轮）

- **每个页面左下角「返回主页」按钮**：统一指向 `/home`，由服务端按登录身份
  跳回学生课程页 / 教师中心 / 管理后台 / 门户首页；首页本身不显示。
- **作业截止前 24 小时提醒**：
  - 应用启动时和之后每小时扫描一次，给未提交学生发站内信（同一作业只提醒一次）；
  - 学生端所有页面顶部会显示黄色提醒条，列出 24 小时内截止的作业，点击直接进入作业；
  - 小组作业中任意一人提交即视为全组已交，不再提醒组员。