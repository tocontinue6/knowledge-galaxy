# 本地运行手册（RUN.md）

本文档用于在全新本机环境中从零启动 Knowledge Galaxy（后端 + 前端 + 依赖服务），按步骤执行即可独立完成本地运行。

> 仓库根目录：包含 `README.md`、`backend/`、`frontend/`、`database/`、`scripts/` 的目录（例如 `d:\knowledge-galaxy\knowledge-galaxy`）。**后续所有命令默认在仓库根目录执行**，除非特别说明。

---

## 1. 环境准备

### 1.1 必需软件

| 软件 | 版本要求 | 验证命令 |
|---|---|---|
| JDK | 17 | `java -version` |
| Maven | 3.9+ | `mvn -v` |
| Node.js | 20.19+（Vite 7 要求） | `node -v` |
| npm | 随 Node 安装即可 | `npm -v` |
| MySQL | 8.0（需支持 `utf8mb4_0900_ai_ci`） | `mysql --version` |
| Redis | 6 / 7 | `redis-server --version` |

### 1.2 可选软件（不装也能启动，仅对应功能不可用）

| 软件 | 用途 | 说明 |
|---|---|---|
| Docker Desktop | GROBID 容器 | 参考文献全文本提取；不启动不影响主流程 |
| Neo4j | 图谱投影查询 | 可选，默认 MySQL 查询 |
| Qdrant | 外部向量检索 | 可选，默认数据库内向量扫描 |

### 1.3 启动 MySQL 与 Redis

先确认两个依赖服务已在本机运行（默认端口 3306 / 6379）：

```powershell
# Windows PowerShell 检查端口监听
Test-NetConnection 127.0.0.1 -Port 3306
Test-NetConnection 127.0.0.1 -Port 6379
```

也可以用 `netstat -ano | findstr ":3306 :6379"` 查看监听状态。

- MySQL：需准备一个可连接的账号（默认 `root`），并具备创建数据库权限（后端首次启动会自动建库 `research_os_dev`）。
- Redis：默认无密码。如本机 Redis 设置了密码，在 `.env.local` 中填写 `REDIS_PASSWORD`。

---

## 2. 配置环境变量（`.env.local`）

在**仓库根目录**复制模板：

```powershell
# PowerShell
Copy-Item .env.example .env.local
```

```bash
# 或 Git Bash / macOS / Linux
cp .env.example .env.local
```

编辑 `.env.local`，**至少确认以下三项**（其余保持默认即可）：

```properties
APP_ENV=dev
DB_HOST=127.0.0.1
DB_PORT=3306
DB_USERNAME=root
DB_PASSWORD=你的本机MySQL密码

REDIS_HOST=127.0.0.1
REDIS_PORT=6379

# 必填：JWT 签名密钥，长度不少于 32 字节
JWT_SECRET=请替换为至少32字节的随机字符串
# 必填：BYOK 密钥加密主密钥，32 字节 Base64
APP_SECRET_KEY=请替换为openssl-rand-base64-32生成的值

# 模型默认离线 mock 模式，无需 Key 即可完整体验；接入真实模型时再修改
MODEL_PROVIDER=mock
```

生成密钥的推荐方式：

```bash
# Git Bash / macOS / Linux
openssl rand -base64 48   # 填入 JWT_SECRET
openssl rand -base64 32   # 填入 APP_SECRET_KEY
```

```powershell
# 没有 openssl 时可用 PowerShell
[Convert]::ToBase64String((1..48 | ForEach-Object { Get-Random -Maximum 256 }))  # JWT_SECRET
[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))  # APP_SECRET_KEY
```

注意事项：

1. `.env.local` 已被 `.gitignore` 忽略，**不要提交到仓库**，不要把真实密钥写入 README 等文档。
2. 文件必须放在**仓库根目录**（与 `README.md` 同级），不是 `backend/` 目录；应用启动时自动读取 `./.env.local`。
3. 修改配置后需要**重启后端**才会生效。
4. `APP_SECRET_KEY` 一旦保存过 BYOK 密钥（用户自带模型 Key）就不能更换，否则历史密文无法解密。
5. 存储目录默认 `./database/storage/dev`；如修改 `APP_ENV`（`test` / `prod`），需同步修改 `DB_NAME` 与 `STORAGE_ROOT`，避免跨环境数据混用。
6. 如果 MySQL 账号不能自动建库，可手动执行：

```sql
CREATE DATABASE IF NOT EXISTS research_os_dev
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

---

## 3. 初始化数据库（自动完成，无需手工建表）

后端首次启动时由 Flyway 自动执行 `database/migration` 下的 `V1`–`V61` 迁移脚本，并在 `dev` / `test` 环境自动初始化演示账号与示例项目（`SeedDataInitializer`）。

- 不需要手动执行任何 SQL 建表脚本；
- 已执行过的迁移脚本**禁止修改**（会导致 Flyway 校验失败）；新变更需新增更高版本迁移文件；
- 如果想要全新环境，建议使用一个全新的空库名（如 `research_os_dev` 删库重建），不要手工改 `flyway_schema_history`。

---

## 4. 构建并启动后端

### 4.1 构建

```powershell
cd backend
mvn -DskipTests package
cd ..
```

构建成功后产物为 `backend/target/research-os-0.1.0-SNAPSHOT.jar`。

> 修改过后端 Java 代码或 `application*.yml` 后必须重新执行 `mvn -DskipTests package` 再启动。

### 4.2 启动（二选一）

**方式 A：使用脚本（推荐，Windows PowerShell）**

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1
```

脚本会自动完成：加载 `.env.local` → 终止占用 8080 的旧进程 → 后台启动最新 jar → 轮询健康检查，并将日志写入 `logs/backend-dev.log`。

**方式 B：直接运行 jar（需在仓库根目录执行）**

```powershell
java -jar backend/target/research-os-0.1.0-SNAPSHOT.jar
```

> 必须在仓库根目录执行，确保 `./.env.local`、`./database/storage`、`./database/migration` 等相对路径正确。也可以在 IDEA 中直接运行 `com.researchos.ResearchOsApplication`，Working directory 同样设为仓库根目录。

### 4.3 确认后端启动成功

```powershell
curl http://127.0.0.1:8080/actuator/health
```

返回 JSON 中 `"status":"UP"`，且包含 `db`、`redis` 组件均为 `UP` 即表示启动成功。启动日志可在控制台或 `logs/backend-dev.log` 查看。

---

## 5. 安装依赖并启动前端

**打开一个新的终端**，进入 `frontend` 目录：

```powershell
cd frontend
npm install
npm run dev
```

启动成功后终端输出本地地址：`http://localhost:5173/`。

- 前端开发服务器已配置代理：`/api` → `http://localhost:8080`，无需额外配置跨域；
- 默认 `VITE_USE_MOCK=false`，走真实后端接口，不要改成 mock 模式；
- 后端默认允许来源 `http://localhost:5173,http://127.0.0.1:5173`，请使用这两个地址访问前端。

可选检查（不影响运行）：

```bash
npm run typecheck
npm run build
```

---

## 6. 访问与首次验证

打开浏览器访问：<http://localhost:5173/>

首次访问可看到登录页（可进入 `/startup` 启动体验页）。使用本地演示账号登录（仅 `dev` / `test` 环境自动初始化）：

| 角色 | 账号 | 口令 |
|---|---|---|
| 管理员 | `admin@research.local` | `Admin@123456` |
| 普通用户 | `demo@research.local` | `Demo@123456` |

### 启动自检清单

1. 后端健康检查：`http://127.0.0.1:8080/actuator/health` 状态为 `UP`；
2. 前端打开无异常，使用 `demo@research.local` 登录成功；
3. 左侧出现导航：科研工作台、项目、知识图谱、分析报告、科研空白、知识库、科研助手；
4. 新建项目 → 进入项目 → 项目文献 → 上传一篇 PDF，等待解析完成并能打开阅读器；
5. 可选：运行一个端到端自检脚本验证接口链路（需后端已启动）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-auth.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-project.ps1
```

> 其他自检脚本见 `scripts/check-*.ps1`；部分脚本依赖 GROBID 或真实模型 Key，按需执行。

---

## 7. 可选组件启动

### 7.1 GROBID（参考文献自动提取）

仅在需要「提取参考文献 / 引用论文自动获取」时启动。前置条件：已安装并启动 Docker Desktop。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-grobid.ps1
```

- 脚本会启动 `deploy/grobid/docker-compose.yml` 中的 GROBID 容器（端口 `127.0.0.1:8070`，内存限制 4g），并轮询 `http://127.0.0.1:8070/api/isalive` 直到返回 `true`；
- 也可手动执行：`cd deploy/grobid && docker compose up -d`；
- 离线环境可使用 `deploy/grobid/images/` 中的离线镜像加载（目录不在仓库中时需另行获取）；
- 未启动 GROBID 不影响其他功能，仅参考文献提取会失败；
- 停止：`docker stop researchos-grobid` 或 `cd deploy/grobid && docker compose down`。

### 7.2 接入真实模型（可选）

默认 `MODEL_PROVIDER=mock` 为离线演示模式。接入真实模型时修改 `.env.local` 并重启后端：

```properties
MODEL_PROVIDER=bailian          # 或 deepseek 等
MODEL_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
MODEL_API_KEY=你的模型APIKey
MODEL_CHAT_MODEL=qwen-plus
MODEL_EMBEDDING_MODEL=text-embedding-v4
MODEL_EMBEDDING_DIM=1024
```

说明：

- 平台默认模型 Key 仅允许 `PLATFORM_ALLOWED_EMAILS` 中的账号（默认仅 `demo@research.local`）使用；其他账号需在设置中配置自己的 BYOK 模型；
- `MODEL_ENABLE_THINKING` 默认 `false`，开启深度思考可能导致结构化 JSON 输出为空，建议保持关闭；
- 切换真实 Embedding 模型后，需要在「设置 → AI 与 API 密钥」中重建向量，否则旧向量与新向量空间不一致。

### 7.3 学术检索（可选）

如使用引用论文检索 / 下载，建议在 `.env.local` 中配置：

```properties
ACADEMIC_CONTACT_EMAIL=你的邮箱
UNPAYWALL_EMAIL=你的邮箱
OPENALEX_API_KEY=可选
SEMANTIC_SCHOLAR_API_KEY=可选
ACADEMIC_HTTP_PROXY=可选，如 http://127.0.0.1:7890
```

### 7.4 第三方登录 / Zotero / 支付宝 / Neo4j / Qdrant（可选）

均可在 `.env.example` 中找到对应配置项；未配置时不阻塞启动，仅相应入口提示不可用。Neo4j 投影默认关闭/自动回退 MySQL，Qdrant 不可用时自动回退本地向量扫描。

---

## 8. 停止与重启

- **前端**：在运行 `npm run dev` 的终端按 `Ctrl + C` 停止。
- **后端**：
  - 重新执行 `scripts/run-backend.ps1` 会自动停止占用 8080 的旧进程并启动新 jar；
  - 或手动查找并结束进程：

```powershell
netstat -ano | findstr :8080
taskkill /PID <PID> /F
```

- **MySQL / Redis**：按本机安装方式停止；停止后后端健康检查会变为 `DOWN`。

---

## 9. 常见问题排查

| 现象 | 原因与处理 |
|---|---|
| 启动报 `JWT_SECRET 未配置或长度不足 32 字节` | `.env.local` 缺少 `JWT_SECRET` 或不足 32 字节，按要求重新生成并重启 |
| 启动报 `缺少 APP_SECRET_KEY` | `.env.local` 缺少 `APP_SECRET_KEY`，用 `openssl rand -base64 32` 生成并重启 |
| 启动报数据库连接失败 / `Access denied` | MySQL 未启动、`DB_PASSWORD` 错误或账号无权限；核对 `.env.local` 的 `DB_HOST/DB_PORT/DB_USERNAME/DB_PASSWORD` |
| 启动报 `Unknown database` | 使用具备建库权限的账号（默认配置会自动建库 `research_os_dev`），或手动执行第 2 节的建库 SQL |
| 启动报 Redis 连接失败 | Redis 未启动或端口不是 6379；检查 `REDIS_HOST/REDIS_PORT/REDIS_PASSWORD` |
| 8080 / 5173 端口被占用 | 使用 `scripts/run-backend.ps1` 自动清理 8080；5173 被占用时结束占用进程，或使用 `npm run dev -- --port 5174` 并同步调整后端 `CORS_ALLOWED_ORIGINS` |
| 提示 `未找到后端 jar` | 未执行构建或不在仓库根目录；先执行 `cd backend; mvn -DskipTests package; cd ..` |
| 后端启动后接口全 404 / 前端接口报错 | 确认后端已启动且端口为 8080，前端通过 `/api` 代理访问；不要修改 `VITE_API_BASE` |
| 后端启动后很快退出 | 查看 `logs/backend-dev.log` 或控制台最后日志；常见为 `.env.local` 不在仓库根目录、依赖服务未启动、Flyway 校验失败 |
| Flyway 校验失败 / 迁移冲突 | 不要修改已执行过的迁移脚本；本地开发可改用全新空数据库重新启动，或恢复 `database/migration` 原始脚本 |
| 端口 3306 可连但库表缺失 | 确认使用 `APP_ENV=dev` 启动且未被其他旧进程抢先使用；查看日志中 Flyway 执行记录 |
| 模型调用报 HTTP 400 `Arrearage` | 模型账号欠费或被停用；切换可用模型配置或改回 `MODEL_PROVIDER=mock` |
| 模型返回内容为空 | 检查是否开启深度思考（`MODEL_ENABLE_THINKING` 应为 `false`）或输出 token 上限过小 |
| 参考文献提取失败 | GROBID 未启动；执行 `scripts/run-grobid.ps1` 并确认 `http://127.0.0.1:8070/api/isalive` 返回 `true` |
| OpenAlex 检索返回 429 限流 | 配置 `OPENALEX_API_KEY`、`ACADEMIC_CONTACT_EMAIL` 或代理；后端会自动重试退避 |
| `npm install` 或 Vite 启动报 Node 版本不满足 | 升级到 Node.js 20.19+（或 22.12+）后重新安装 |
| 页面能打开但请求跨域失败 | 访问地址需为 `http://localhost:5173` 或 `http://127.0.0.1:5173`；修改过域名/端口时同步更新 `CORS_ALLOWED_ORIGINS` |

---

## 10. 一键检查命令汇总（PowerShell）

```powershell
# 进入仓库根目录
cd <仓库根目录>

# 检查依赖端口
Test-NetConnection 127.0.0.1 -Port 3306
Test-NetConnection 127.0.0.1 -Port 6379

# 构建后端
cd backend; mvn -DskipTests package; cd ..

# 启动后端（等待健康检查 UP）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1

# 新终端启动前端
cd frontend; npm install; npm run dev
```

启动完成后访问 `http://localhost:5173/`，使用 `demo@research.local / Demo@123456` 登录即可开始使用。
