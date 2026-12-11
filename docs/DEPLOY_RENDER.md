# 免费部署到 Render（一个月演示）

本项目是 Spring Boot + MySQL，**GitHub Pages 不能运行**（Pages 只能放静态页面）。
下面这套方案把「Java 应用 + 内置 MariaDB + 演示数据」打成一个 Docker 镜像，
部署到 Render 的 **Free** Web Service，得到一个稳定的 `https://xxx.onrender.com` 地址。

> 免费计划：Render Free Web Service（512MB 内存、自动休眠、每月 750 小时）。
> 适合课程演示/一个月展示，不适合正式生产。

---

## 一、一键部署

仓库已经包含：

- `Dockerfile`：多阶段构建 Spring Boot jar + 运行镜像（内置 MariaDB）；
- `deploy/entrypoint.sh`：首次启动初始化数据库、导入 `deploy/seed.sql`，再启动应用；
- `deploy/seed.sql`：建表 + 演示数据；
- `render.yaml`：Render Blueprint 配置（free 计划）。

点击：

[![Deploy to Render](https://render.com/images/deploy-to-render-button.svg)](https://render.com/deploy?repo=https://github.com/c3400347391-collab/SETA_system-master)

步骤：

1. 用 GitHub 账号登录 Render（免费，不需要信用卡）；
2. 选择仓库 `c3400347391-collab/SETA_system-master`；
3. Blueprint 名称默认 `seta-system`，Plan 选 **Free**；
4. 点击 **Apply / Deploy**；
5. 等待构建（首次约 5~10 分钟），完成后得到：
   `https://seta-system.onrender.com`（名称可在 Render 改）。

---

## 二、部署后验证

打开首页，用演示账号登录：

| 角色 | 账号 | 密码 |
| --- | --- | --- |
| 学生 | `2414500055` | `2414500055` |
| 教师 | `jiaoshi` | `123456` |
| 助教 | `zhujiao` | `123456` |
| 管理员 | `admin` | `admin` |

建议部署后立刻在管理后台修改 `admin` 密码，避免公开演示站被随意修改数据。

---

## 三、免费计划的限制

- **会自动休眠**：15 分钟无访问会休眠，下次打开需要 30~60 秒冷启动；
- **容器数据不持久**：重新部署/重启后，数据库恢复到 `deploy/seed.sql` 的演示数据；
  演示产生的新数据会丢失，这是免费方案的限制；
- **512MB 内存**：镜像已限制 JVM `-Xmx256m`、MariaDB buffer 64MB；
- **构建时间**：首次 Maven 下载依赖较慢，后续有缓存会快一些。

如果需要一个月的稳定在线，这套方案足够；如果要长期保存数据，需要换成带持久磁盘的付费实例或云服务器。

---

## 四、绑定自己的 .com / .cn 域名

Render 支持给 Web Service 绑定自定义域名：

1. 在 Render 服务页 → **Settings → Custom Domains** 添加域名；
2. 按提示到域名服务商添加 `CNAME`（或 `A`/`ALIAS`）记录；
3. Render 自动签发 HTTPS 证书。

注意：

- 域名需要你自己注册（阿里云/腾讯云/Cloudflare 等），我无法替你购买；
- `.cn` 域名需要实名认证；如果服务器在中国大陆还需要 ICP 备案，
  Render 的服务器在境外，通常不需要 ICP，但域名实名认证仍然需要；
- 没有自己的域名时，直接用 Render 提供的 `*.onrender.com` 即可（它本身是 `.com` 域名）。

---

## 五、手动部署（不用 Blueprint）

1. Render Dashboard → **New → Web Service**；
2. 连接 GitHub 仓库 `SETA_system-master`；
3. Runtime 选 **Docker**，Plan 选 **Free**；
4. Dockerfile Path：`./Dockerfile`；
5. Create Web Service。

不需要配置数据库环境变量：容器内会启动 MariaDB 并导入 `deploy/seed.sql`。

---

## 六、更新代码后重新部署

```powershell
cd "C:\Users\asus\OneDrive\Desktop\SETA_system-master\SETA_system-master\SETA_system-master\seta-java"
git add .
git commit -m "update"
git push
```

Render 默认开启 Auto Deploy，推送到 `main` 后会自动重新构建。
重新构建会重置数据库到种子数据。

---

## 七、本地验证 Docker（可选）

如果本机安装了 Docker：

```bash
docker build -t seta-system .
docker run --rm -p 8081:8080 -e PORT=8080 seta-system
```

打开 `http://127.0.0.1:8081/`。