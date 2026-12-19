# 部署手册（DEPLOY）

> 适用版本：2026-12-11 起 ｜ 对应代码：Java 17 + Spring Boot + MySQL 8 + Redis 7 + Vue 3
> 读者：负责把本项目部署到云服务器、或准备比赛演示环境的同学
> 相关文档：[README](../README.md) ｜ [MVP_PLAN](./MVP_PLAN.md) ｜ [开发规则](../.trae/rules/规则.md)

---

## 0. 先看懂：这个项目怎么部署

本项目是**有状态全栈应用**，由三部分组成，缺一不可：

| 组成 | 运行方式 | 说明 |
|---|---|---|
| 前端 `frontend/` | 静态文件（`npm run build` 后的 `dist/`） | 由 Nginx 托管 |
| 后端 `backend/` | 单个 jar（Spring Boot 内嵌 Tomcat） | 监听 8080，由 systemd 守护 |
| 数据层 | MySQL 8 + Redis 7 | 数据库存元数据，Redis 存令牌黑名单 |
| 文件 | 本地目录 `database/storage/prod` | 用户上传的 PDF/DOCX，**必须持久化** |

因此：

- **只部署前端不可用**：前端所有请求都发往 `/api`，没有后端就全部失败。
- **推荐形态**：一台云服务器上同时跑 Nginx + jar + MySQL + Redis，Nginx 用 `/api` 反代到后端，前后端同域。
- **同域的好处**：前端 `VITE_API_BASE=/api` 不用改，也避开大部分跨域问题。

---

## 1. 必备清单

### 1.1 硬性必备

| 项 | 规格 / 说明 | 缺失后果 |
|---|---|---|
| 云服务器 | 2 核 4 GB 起，磁盘 ≥ 40 GB | 内存不足时 PDF 解析会 OOM |
| 操作系统 | Linux（Ubuntu 22.04 / CentOS 7+ 均可） | — |
| JDK | 17 | 低版本无法启动 |
| MySQL | 8.0 | Flyway 迁移与语法依赖 8.0 |
| Redis | 7.x | 登录写刷新令牌失败 |
| Nginx | 任意稳定版 | 无法托管前端与反代 |
| 域名 | 可选但强烈建议 | 无域名只能用 `IP:端口` 访问 |
| HTTPS 证书 | 建议（Let's Encrypt 免费） | 部分浏览器能力受限，评委观感差 |

### 1.2 关于域名与备案

- 服务器在**中国大陆**：域名必须完成 **ICP 备案**，否则 80/443 会被拦截。备案周期可能来不及，此时两种替代：
  1. 用 `IP:端口` 直接访问（如 `http://1.2.3.4`），演示完全可用；
  2. 用香港/境外服务器，无需备案，但访问速度略慢。
- 服务器在**境外/香港**：无需备案，可直接绑域名。

### 1.3 关于 Trae 一键部署

Trae 的部署能力面向**静态站点/前端应用**。本项目的情况是：

| 做法 | 是否可行 | 说明 |
|---|---|---|
| 只用 Trae 部署前端 | ❌ 不可行 | 前端依赖 `/api`，Trae 侧没有后端与数据库 |
| Trae 部署前端 + 自建服务器跑后端 | ⚠️ 可行但麻烦 | 需把 `VITE_API_BASE` 改成后端公网地址，并配置跨域白名单（见 §4.4） |
| 自建服务器跑全套（推荐） | ✅ 可行 | 用 Trae 做代码托管与协作，服务器负责运行 |
| 仅需提交代码/演示视频 | ✅ 可行 | 无需真实公网部署 |

> 结论：若比赛要求"提供可访问链接"，最稳的是自建服务器；若只要求代码与文档，本地运行 + 录屏即可。

---

## 2. 服务器初始化

以 Ubuntu 22.04 为例（CentOS 用 `yum` 替代 `apt`）。

```bash
# 1) 基础软件
sudo apt update
sudo apt install -y openjdk-17-jdk mysql-server redis-server nginx unzip

# 2) 确认版本
java -version          # 需 17.x
mysql --version        # 需 8.0.x
redis-server --version # 需 7.x
nginx -v

# 3) Redis 设置密码（生产必须）
sudo sed -i 's/^# requirepass .*/requirepass 你的Redis强密码/' /etc/redis/redis.conf
sudo systemctl enable --now redis-server

# 4) 创建运行目录
sudo mkdir -p /opt/research-os/{backend,frontend,storage,logs}
sudo useradd -r -s /sbin/nologin researchos || true
sudo chown -R researchos:researchos /opt/research-os
```

---

## 3. 数据库准备

### 3.1 建库与专用账号（不要用 root 跑生产）

```sql
-- 登录：sudo mysql
CREATE DATABASE research_os_prod DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'researchos'@'127.0.0.1' IDENTIFIED BY '你的强密码';
GRANT ALL PRIVILEGES ON research_os_prod.* TO 'researchos'@'127.0.0.1';
FLUSH PRIVILEGES;
```

> 表结构**不需要手工建**：首次启动时 Flyway 会自动执行 `database/migration` 下的 V1–V15。
> 生产用 `prod` profile，**不会**加载 `database/seed` 演示数据与演示账号。

### 3.2 首次管理员账号

`prod` 不写入演示账号，需要手工创建一个管理员（口令需是 BCrypt 哈希）：

1. 在本地 `dev` 环境注册一个账号（如 `admin@your.com`）；
2. 从本地库查出该用户的 `password_hash`：
   ```sql
   SELECT email, password_hash FROM sys_user WHERE email = 'admin@your.com';
   ```
3. 在生产库插入同名用户并把 `role_code` 设为 `ADMIN`：
   ```sql
   INSERT INTO sys_user (email, password_hash, nickname, role_code, status, ...)
   VALUES ('admin@your.com', '<上一步查到的哈希>', '管理员', 'ADMIN', 'ACTIVE', ...);
   ```
   （字段以 `database/migration` 中 `sys_user` 定义为准）

---

## 4. 环境变量

生产环境**不要**使用 `.env.local` 文件，改用 systemd 的 `Environment=` 或独立的 `env` 文件注入。

### 4.1 必填项

| 变量 | 示例 | 说明 |
|---|---|---|
| `APP_ENV` | `prod` | 决定库名后缀、存储根、关闭 Swagger、不加载演示数据 |
| `DB_HOST` / `DB_PORT` | `127.0.0.1` / `3306` | — |
| `DB_NAME` | `research_os_prod` | 与 §3.1 建库名一致 |
| `DB_USERNAME` / `DB_PASSWORD` | `researchos` / `******` | 使用专用账号 |
| `REDIS_HOST` / `REDIS_PORT` | `127.0.0.1` / `6379` | — |
| `REDIS_PASSWORD` | `******` | §2 中设置的密码 |
| `JWT_SECRET` | `openssl rand -base64 48` | ≥ 32 字节，缺失直接启动失败 |
| `APP_SECRET_KEY` | `openssl rand -base64 32` | BYOK 密钥加密主密钥，**上线后不可更换** |
| `CORS_ALLOWED_ORIGINS` | `https://your-domain.com` | 前端来源白名单，逗号分隔 |

### 4.2 模型相关

| 变量 | 推荐值 | 说明 |
|---|---|---|
| `MODEL_PROVIDER` | `deepseek` / `bailian` / `mock` | `mock` 为离线兜底，无需 Key |
| `MODEL_BASE_URL` | `https://api.deepseek.com/v1` 或百炼兼容端点 | 必须与 provider 配套 |
| `MODEL_API_KEY` | 真实 Key | 仅服务端使用，绝不下发前端 |
| `MODEL_CHAT_MODEL` | `deepseek-chat` / `qwen-plus` | 必须是供应商真实模型 ID |
| `MODEL_MAX_TOKENS` | DeepSeek `8192`；百炼 `16384` | 超限会返回参数错误 |
| `MODEL_INPUT_PRICE_MICROS` / `MODEL_OUTPUT_PRICE_MICROS` | 如 `2000` / `8000` | 仅用于费用展示，不影响计费 |

### 4.3 存储与上传

| 变量 | 推荐值 |
|---|---|
| `STORAGE_ROOT` | `/opt/research-os/storage` |
| `UPLOAD_MAX_SIZE_MB` | `50`（需同时配 Nginx `client_max_body_size 60m`） |

### 4.4 两条最容易踩的坑

1. **`APP_SECRET_KEY` 上线后不能换**：用户保存的 BYOK Key 是密文，换密钥后全部解不开，只能让用户重新填 Key。
2. **前后端不同域时必须改 `CORS_ALLOWED_ORIGINS`**：例如 Trae 托管前端（`https://xxx.trae.app`）+ 服务器跑后端，则必须写成 `CORS_ALLOWED_ORIGINS=https://xxx.trae.app`，同时把前端 `frontend/.env.production` 的 `VITE_API_BASE` 改为后端完整地址（如 `https://api.your-domain.com/api`）。

> 注意：`VITE_*` 只从 `frontend/.env.*` 读取，**根目录 `.env.local` 里的 `VITE_*` 对前端无效**。

---

## 5. 部署后端

### 5.1 构建

在本地或服务器上（需 JDK 17 + Maven）：

```bash
cd backend
mvn clean package -DskipTests
# 产物：backend/target/research-os-0.1.0-SNAPSHOT.jar
```

把 jar 上传到 `/opt/research-os/backend/`。

### 5.2 systemd 服务

`/etc/systemd/system/research-os.service`：

```ini
[Unit]
Description=Knowledge Galaxy Research OS
After=network.target mysql.service redis-server.service

[Service]
Type=simple
User=researchos
WorkingDirectory=/opt/research-os
# 【关键】工作目录必须是仓库根/运行根，否则读不到相对路径的存储与迁移
Environment=APP_ENV=prod
Environment=DB_HOST=127.0.0.1
Environment=DB_PORT=3306
Environment=DB_NAME=research_os_prod
Environment=DB_USERNAME=researchos
Environment=DB_PASSWORD=替换为真实密码
Environment=REDIS_HOST=127.0.0.1
Environment=REDIS_PORT=6379
Environment=REDIS_PASSWORD=替换为真实密码
Environment=JWT_SECRET=替换为随机串
Environment=APP_SECRET_KEY=替换为主密钥
Environment=CORS_ALLOWED_ORIGINS=https://your-domain.com
Environment=STORAGE_ROOT=/opt/research-os/storage
Environment=MODEL_PROVIDER=deepseek
Environment=MODEL_BASE_URL=https://api.deepseek.com/v1
Environment=MODEL_API_KEY=替换为真实Key
Environment=MODEL_CHAT_MODEL=deepseek-chat
Environment=MODEL_MAX_TOKENS=8192
ExecStart=/usr/bin/java -Xms512m -Xmx1536m -jar /opt/research-os/backend/research-os-0.1.0-SNAPSHOT.jar
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
```

启用：

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now research-os
sudo systemctl status research-os
curl http://127.0.0.1:8080/actuator/health   # 期望 {"status":"UP"}
```

---

## 6. 部署前端

```bash
cd frontend
npm ci
npm run build
# 产物在 frontend/dist/
```

上传 `dist/` 到 `/opt/research-os/frontend/dist/`。

Nginx 配置 `/etc/nginx/conf.d/research-os.conf`：

```nginx
server {
    listen 80;
    server_name your-domain.com;          # 无域名就写服务器 IP 或 _
    client_max_body_size 60m;             # 与后端 50MB 上限配套

    root /opt/research-os/frontend/dist;
    index index.html;

    # Vue history 路由：找不到文件回落到 index.html
    location / {
        try_files $uri $uri/ /index.html;
    }

    # 后端接口
    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # ★ SSE 流式回答必须关闭缓冲，否则回答会「转圈很久后整段出现」
        proxy_buffering off;
        proxy_cache off;
        proxy_set_header Connection '';

        # ★ 长任务与流式需要更长超时
        proxy_read_timeout 300s;
        proxy_send_timeout 300s;
    }

    # 静态资源缓存
    location /assets/ {
        expires 30d;
        add_header Cache-Control "public, max-age=2592000";
    }
}
```

```bash
sudo nginx -t && sudo systemctl reload nginx
```

---

## 7. HTTPS（建议）

```bash
sudo apt install -y certbot python3-certbot-nginx
sudo certbot --nginx -d your-domain.com
```

Certbot 会自动改写 Nginx 配置并配置 90 天自动续期。续期检查：

```bash
sudo certbot renew --dry-run
```

---

## 8. 数据迁移与备份

### 8.1 从本地 dev 迁移到生产（可选）

通常**不建议**把 dev 数据带到生产（含测试账号与演示数据）。若确需迁移：

```powershell
# 本地导出（自动按 APP_ENV 分目录）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-db.ps1
```

```bash
# 服务器导入
mysql -h 127.0.0.1 -u researchos -p research_os_prod < research_os_dev-xxxx.sql
```

**必须同时注意**：

- 如果迁移了 `biz_model_profile`，必须让生产环境使用**同一个** `APP_SECRET_KEY`，否则这些档案的 Key 无法解密；更安全的做法是迁移前清空该表，让用户重新添加。
- 上传文件要单独拷贝：`database/storage/dev` → 生产 `STORAGE_ROOT`，否则文献打不开（本项目本地 dev 约 29 MB）。

### 8.2 生产定时备份

```bash
# /etc/cron.d/research-os-backup
0 3 * * * researchos cd /opt/research-os && \
  mysqldump -h127.0.0.1 -uresearchos -p'密码' research_os_prod | gzip > /opt/research-os/backup/db-$(date +\%F).sql.gz
0 4 * * * researchos tar -czf /opt/research-os/backup/storage-$(date +\%F).tar.gz /opt/research-os/storage
```

建议再加一条清理策略（只保留最近 14 天）。

### 8.3 Neo4j 投影与个人记忆运维

- Neo4j 5.26 Community 部署在 `deploy/neo4j`（Compose + 约束/索引脚本），仅绑定 `127.0.0.1`；详细启动与检查见 `deploy/neo4j/docker-compose.yml` 与 [运行手册](./运行手册.md)。
- 日常运维、监控指标、回退顺序、备份恢复与演练统一见 [运行手册](./运行手册.md)：`scripts/check-ops.ps1`（巡检）、`scripts/backup-neo4j.ps1` / `scripts/restore-neo4j.ps1`（Neo4j 备份恢复）、`scripts/drill-p8-recovery.ps1`（备份与故障演练）。
- Neo4j 只是派生查询层，备份目录 `deploy/neo4j/backups` 与 `database/backup/{env}` 均不入库；丢失后优先按运行手册 §5.4 从 MySQL 全量重建。
- 个人记忆（`biz_user_memory / biz_memory_candidate / biz_memory_feedback`，V29）只按 `user_id` 隔离，只影响表达与工作习惯，不进入知识图谱、证据包与引用；生产备份随 MySQL 一并覆盖。

---

## 9. 上线自检清单

```
□ /actuator/health 返回 UP（prod 下 details 不对外暴露）
□ 前端首页可打开，登录成功，刷新页面不 404（try_files 生效）
□ 上传一篇 PDF → 解析完成 → 阅读器可打开（STORAGE_ROOT 可写）
□ 对话提问能流式输出（proxy_buffering off 生效）
□ 跨域：浏览器控制台无 CORS 报错（CORS_ALLOWED_ORIGINS 已含正式域名）
□ Swagger 已关闭：/swagger-ui.html 返回 404
□ 生产库无演示账号（如 demo@research.local 不存在）
□ 备份脚本执行成功且文件有内容
□ 重启服务器后服务自动拉起（systemctl enable 生效）
```

---

## 10. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动即退出，日志 `JWT_SECRET 未配置或长度不足 32 字节` | 环境变量缺失，或工作目录不对读不到配置 | 用 `Environment=` 注入；`WorkingDirectory` 设为运行根 |
| 启动报 `JWT_SECRET ...` 但变量明明配了 | 用了 `java -jar` 但当前目录不是仓库根，且未注入环境变量 | 改用 systemd 注入，或在仓库根启动 |
| 手动启动后进程过一会儿消失 | 后台/静默方式拉起的子进程随终端会话被回收 | 用 systemd 或独立前台终端运行 |
| 前端接口 404 | Nginx 未配 `/api/` 反代，或前端 `VITE_API_BASE` 指错 | 检查 Nginx `location /api/` 与 `frontend/.env.production` |
| 浏览器报 CORS 错误 | `CORS_ALLOWED_ORIGINS` 未包含正式域名 | 加入该域名并重启后端（逗号分隔多个） |
| 对话回答一次性出现、长时间转圈 | Nginx 未关闭 `proxy_buffering` | 按 §6 配置 `proxy_buffering off` |
| 上传大文件返回 413 | Nginx 默认 1MB 限制 | `client_max_body_size 60m` |
| 上传成功但重启后文件丢失 | 存储目录不在持久卷 / 被容器重建 | `STORAGE_ROOT` 指向持久目录并做备份 |
| 模型调用失败 50001 | Key 无效、模型 ID 不存在、或额度不足 | 核对 `MODEL_*`；现场可临时切 `MODEL_PROVIDER=mock` 兜底 |
| 所有 BYOK 档案报「密钥解密失败」 | `APP_SECRET_KEY` 被更换 | 恢复原密钥；无法恢复则让用户重新填写 Key |

---

## 11. 比赛演示建议

| 场景 | 建议 |
|---|---|
| 现场网络不稳定 | 提前把 `MODEL_PROVIDER` 切到 `mock`，全流程可离线演示；网络正常时再切真实模型 |
| 评委临时要看某功能 | 预置一个包含 2–3 篇文献的演示项目，避免现场上传等待 |
| 演示数据一致性 | 演示前用备份脚本存一份，演示后可快速还原 |
| 公网不可用 | 用本地 `localhost` + 录屏作为兜底材料 |
| 答辩讲解重点 | 引用可追溯、BYOK 计费分流、项目隔离、SSE 流式、四类文档动作 |
