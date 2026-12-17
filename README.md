# AI Research OS · Knowledge Galaxy

面向科研全流程的 AI 研究与知识管理平台：从 PDF 资料解析、AI 结构化理解、知识图谱构建，到 RAG 检索问答与科研过程管理，形成可追溯的研究闭环。

> 本项目为比赛演示项目，默认离线模型模式（mock），本地即可完整运行。

## 核心流程

```
注册登录 → 创建项目 → 上传 PDF → 异步解析（页码/目录/分块）
        → AI 结构化摘要 → 抽取候选知识 → 人工审核
        → 知识进入知识图谱（节点/关系/版本快照）
        → 提问 → RAG 双路召回 → SSE 流式回答 → 引用校验与跳转原文
        → 保存为知识 / 生成报告 / 导出
```

## 功能总览

| 模块 | 能力 |
|---|---|
| 账户与权限 | 注册、登录、令牌刷新（一次性轮换）、登出拉黑、邮箱验证码找回密码、个人资料、公开主页；账号禁用后已签发令牌立即失效 |
| 项目管理 | 项目创建/编辑/归档/删除（级联软删）、概览统计、项目级访问守卫与跨用户隔离 |
| 资料与解析 | 文件夹树、PDF 上传（支持一次多选，单文件 50MB）、内容去重、异步解析、失败原因展示与重试、下载、移动 |
| 文献中心 | 项目文献 / 全局文献库、PDF 阅读器（物理页码、目录）、AI 九字段摘要（含证据来源与版本）、多文献比较、元数据人工修正、参考文献抽取与人工纠错、收藏与阅读进度、论文选读、标注 |
| 知识库与图谱 | 候选知识抽取（默认待审核）、通过/驳回留痕、来源证据、纠错历史、图谱节点与关系（人工创建/模型建议/审核）、图谱导入、图谱版本（快照、对比、恢复，恢复前自动备份） |
| 智能检索 | 关键词 + 向量双路召回与重排、无向量自动降级、检索调试面板、项目级隔离 |
| AI 对话与 Agent | 会话与消息、SSE 流式回答、引用五条校验（伪造引用丢弃）、引用跳转原文、工具调用明细、停止生成、断线重连重放、写操作确认后落库；支持会话级模型切换、BYOK 自有 Key 与运行用量展示；对话输入区提供模型切换面板，可一键添加「自定义模型」（OpenAI 兼容 / 完整 URL）后直接切换使用，并可设为账号默认；支持将提供 Embedding 的档案用作检索向量并按档案重建 |
| 科研过程 | 科研想法、数据集、模型算法、实验记录、科研成果的统一管理；科研空白分析/审核/历史/归档；学习路径；分析报告（生成、编辑、版本、导出 JSON/CSV/Markdown） |
| 协作与分享 | 科研小组（发现、成员、申请、论文、讨论、公告、退出）、资源定向分享（知识图谱 VIEW 只读 / EDIT 可编辑，支持有效期与撤销） |
| 治理与运营 | 站内通知、用户举报与管理员下架处理、审计日志（在线查询 + 超期自动归档）、管理员用户管理（禁用/角色/批量/重置密码）、平台配置、AI 额度管理 |
| 套餐与支付 | 套餐列表、沙箱支付、支付宝网关（RSA2 验签与异步通知，未配置时明确报错）、订单查询与取消、支付幂等 |
| 其他 | 全局搜索、公开探索页（公开成果/小组）、任务中心、设置（账户/安全/AI/数据）、基础限流与多环境配置 |

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 17、Spring Boot 4.1.3、Spring Security、MyBatis-Plus、Flyway、JJWT、PDFBox、springdoc |
| 数据 | MySQL 8（Flyway 管理 10 个迁移，53 张表）、Redis 7（令牌、限流、SSE 事件流） |
| 前端 | Vue 3.5、TypeScript、Vite 7、Element Plus、Pinia、pdfjs-dist |
| 模型 | OpenAI 兼容端点（默认 `mock` 离线模式，可切真实模型） |
| 部署形态 | 模块化单体 + 进程内异步任务/Agent 线程池；SSE 事件可跨实例共享 |

## 目录结构

```
knowledge-galaxy/
├── backend/                    后端服务
│   ├── src/main/java/com/researchos/    认证、项目、文件、文献、知识、图谱、检索、对话、科研、协作、支付、治理等模块
│   ├── src/main/resources/
│   │   ├── application*.yml    dev/test/prod 多环境配置
│   │   └── prompts/            模型提示词模板
│   └── target/                 构建产物（jar）
├── frontend/                   前端工程
│   └── src/{api,components,layouts,router,stores,types,utils,views}
├── database/                   数据库脚本与运行数据（与 backend/frontend 同级）
│   ├── migration/              Flyway 结构迁移脚本（V1–V10，启动时自动执行）
│   ├── seed/                   演示数据脚本（仅 dev 加载，必须幂等）
│   ├── storage/{dev,test,prod}/   用户上传文件（按环境与项目分目录）
│   ├── test-fixtures/          自检用 PDF 夹具（共享只读）
│   └── backup/{dev,test,prod}/ 数据库备份产物（按环境隔离）
├── docs/                       设计与验收文档
├── scripts/                    启动、备份与自检脚本
├── .env.example                环境变量模板
└── README.md
```

## 快速开始

### 1. 环境要求

- JDK 17、Maven 3.9+
- Node.js 20+、npm
- MySQL 8.0（本机 3306）、Redis 7（本机 6379）

### 2. 配置环境变量

复制 `.env.example` 为 `.env.local`，至少确认：

```bash
APP_ENV=dev
DB_HOST=127.0.0.1
DB_PORT=3306
DB_USERNAME=root
DB_PASSWORD=你的密码
REDIS_HOST=127.0.0.1
REDIS_PORT=6379
JWT_SECRET=至少32字节的随机字符串
APP_SECRET_KEY=32字节Base64主密钥（openssl rand -base64 32）
# 库名与存储根默认按 APP_ENV 推导，通常无需填写：
# DB_NAME=research_os_dev
# STORAGE_ROOT=./database/storage/dev
```

应用启动时会自动读取仓库根目录的 `.env.local`（`optional:file:./.env.local[.properties]`），因此 IDEA 直接运行主类无需额外配置环境变量。

### 3. 初始化数据库

无需手工建表：首次启动时 Flyway 自动执行 `V1`–`V10` 迁移。数据库按 `APP_ENV` 隔离：`research_os_dev` / `research_os_test` / `research_os_prod`；仅 `dev`/`test` 写入演示种子数据。

### 4. 启动后端

```powershell
# 方式一：脚本启动（自动加载 .env.local、清理 8080 旧进程、轮询健康检查）
cd backend; mvn -DskipTests package; cd ..
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1

# 方式二：从项目根直接运行 jar
java -jar backend/target/research-os-0.1.0-SNAPSHOT.jar

# 方式三：IDEA 直接运行 ResearchOsApplication
# Working directory 需为项目根；若从 backend 目录运行，请手动配置环境变量或使用脚本
```

### 5. 启动前端

```bash
cd frontend
npm install
npm run dev -- --host 127.0.0.1 --port 5173
```

### 6. 访问

| 入口 | 地址 |
|---|---|
| 前端 | http://127.0.0.1:5173 |
| 健康检查 | http://127.0.0.1:8080/actuator/health |
| 接口文档（dev） | http://127.0.0.1:8080/swagger-ui.html |

本地 `dev`/`test` 种子账号（仅这两类环境加载，生产 profile 不写入）：

| 角色 | 账号 | 口令 |
|---|---|---|
| 管理员 | `admin@research.local` | `Admin@123456` |
| 普通用户 | `demo@research.local` | `Demo@123456` |

## 关键配置

| 变量 | 默认值 | 说明 |
|---|---|---|
| `APP_ENV` | `dev` | 环境：`dev` / `test` / `prod`，同时决定默认库名与存储根 |
| `DB_NAME` | `research_os_{APP_ENV}` | 库名覆盖项；默认三套独立库，禁止跨环境指向 |
| `JWT_SECRET` | 无（必填） | 访问令牌密钥，长度 ≥ 32 字节 |
| `APP_SECRET_KEY` | 无（必填） | BYOK 密钥加密主密钥，32 字节 Base64；缺失时启动失败，**上线后不可更换** |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://127.0.0.1:5173` | 允许跨域的前端来源，逗号分隔；部署时改成正式域名 |
| `AGENT_USAGE_THRESHOLD_TOKENS` | `8000` | 文档动作预估超过该 token 数需二次确认 |
| `STORAGE_ROOT` | `./database/storage/{APP_ENV}` | 上传文件存储根（相对启动目录） |
| `UPLOAD_MAX_SIZE_MB` | `50` | 单文件大小上限 |
| `MODEL_PROVIDER` | `mock` | `mock` 离线模式 / `bailian` 等真实模型 |
| `MODEL_BASE_URL` / `MODEL_API_KEY` | 空 | 模型服务地址与密钥（仅服务端使用） |
| `VECTOR_PROVIDER` | `local` | `local` 数据库内向量扫描 / `qdrant` 外部向量库（不可用时自动回退） |
| `QDRANT_URL` / `QDRANT_COLLECTION` | `http://127.0.0.1:6333` / `paper_chunks` | Qdrant 连接配置 |
| `AUDIT_RETENTION_DAYS` | `90` | 审计日志保留天数，超期每日归档到历史表 |
| `MAIL_DEBUG_CODE` | dev `true`，其余 `false` | 是否在找回密码响应中回传验证码（无真实 SMTP 时便于自测） |
| `ALIPAY_APP_ID` 等 | 空 | 支付宝网关配置，未配置时下单返回明确错误 |

> 事件流默认写入 Redis Stream（`app.agent.event-store=redis`），Redis 不可用时自动降级为进程内内存实现。
>
> Agent 默认“模型计划 + 规则兜底”：`app.agent.planner.enabled=false` 可完全回到规则计划；`app.agent.execution.max-tools` 与 `max-tool-millis` 控制单次运行的工具预算；证据上下文按 `app.agent.evidence.*` 分配。
> 新增 SSE 事件 `plan_ready`（工具计划）、`evidence_ready`（四类证据、冲突与截断）、`answer_claims`（结论依据）；旧前端会忽略这些事件，不影响原有展示。

## 用户使用说明

### 1. 首次进入

1. 浏览器打开前端地址（本地默认 `http://127.0.0.1:5173`）。
2. 没有账号先「注册」；本地 `dev` 环境也可直接用种子账号登录（见「快速开始 → 访问」）。
3. 登录后进入工作台，左侧主导航包含：项目、文献库、知识空间、知识图谱、科研助手、科研过程资产、科研小组、任务中心、通知、设置。

### 2. 一个项目从 0 到问答（主流程）

| 步骤 | 操作 | 说明 |
|---|---|---|
| 1 | 「项目」→ 新建项目 | 项目是数据隔离边界，文献、知识、会话都归属项目 |
| 2 | 进入项目 →「资料」→ 上传文献 | 支持 PDF / DOCX，单文件 ≤ 50 MB，上传后自动解析 |
| 3 | 等待解析完成 | 解析包含文本抽取、分块与向量生成；失败可在列表里重试 |
| 4 | 打开阅读器 | PDF 按页阅读，DOCX 按段落 + 标题路径阅读 |
| 5 | 选中文字 → 提问 | 选区提问会自动带上页码/段落，回答必须引用所选文献 |
| 6 | 进入「科研助手」对话 | 回答带可点击引用，右侧有引用 / 工具轨迹 / 术语三个页签 |

### 3. 选择与切换模型

| 目标 | 操作 |
|---|---|
| 用平台默认模型 | 输入区左下角模型按钮 → 选「平台默认模型」 |
| 用自己申请的 API Key（BYOK） | 同一面板 →「＋ 添加模型」→ 填 API 格式、请求地址、密钥、模型 ID、展示名称 |
| 设为账号默认 | 面板里点模型右侧 ★，之后新会话自动使用；再点平台默认行的 ★ 可恢复 |
| 批量管理 / 连通性测试 / 调用演示 | 面板 →「管理模型」，进入「设置 → AI 与 API 密钥」 |

说明：BYOK 会话**不扣平台积分**，只记录 token 用量；密钥加密存储，界面只显示末四位。若某档案还勾选了「用作检索向量」，切换后需在设置页点「重建向量」，否则检索质量不保证（仅支持提供 Embedding 接口的服务商）。

### 4. 文档动作

| 动作 | 入口 |
|---|---|
| 总结全文 | 阅读器工具栏「AI 总结」，后台任务执行，完成后通知 |
| 全文翻译 | 阅读器「翻译」，生成双语对照，支持断点续译 |
| 收集链接 | 阅读器「收集链接」，从 DOI、参考文献与正文 URL 提取去重 |
| 选区提问 | 选中文字后浮层提问 |

### 5. 知识与图谱审查

AI 产出的知识节点与关系先进入**候选态**，需在「知识空间」人工审核通过后才会参与检索；不同论文结论冲突时并列展示，不自动判定对错。

### 6. 常见使用问题

| 现象 | 处理 |
|---|---|
| 解析一直不完成 | 到「任务中心」看失败原因，可重试或重新上传 |
| 回答提示「资料不足」 | 该项目还没有已解析文献或没有相关内容，先上传文献或换个问法 |
| 切模型后回答和之前不一致 | 属预期：不同模型能力不同，历史上下文会重新发送 |
| 想离线演示（断网/无 Key） | 平台切 `MODEL_PROVIDER=mock` 即可全流程演示 |

## 部署

生产部署（云服务器 / 比赛演示环境）的完整步骤见 **[docs/DEPLOY.md](./docs/DEPLOY.md)**，含必备清单、域名与备案、数据库与账号、环境变量、systemd、Nginx（含 SSE 必须关缓冲）、HTTPS、备份与常见问题。

以下是必须知道的要点：

| 要点 | 说明 |
|---|---|
| 部署形态 | 前端静态文件 + 后端 jar + MySQL + Redis + 本地存储，**只部署前端不可用** |
| 跨域白名单 | 通过 `CORS_ALLOWED_ORIGINS` 配置（默认仅本机 5173）；换域名必须改，否则接口全被拦 |
| 必填密钥 | `JWT_SECRET`（≥32 字节）、`APP_SECRET_KEY`（32 字节 Base64）缺失会直接启动失败 |
| `APP_SECRET_KEY` | 上线后**不可更换**，否则已保存的 BYOK Key 全部无法解密 |
| SSE | Nginx 必须 `proxy_buffering off` 并放宽 `proxy_read_timeout`，否则回答会一次性出现 |
| 上传 | Nginx 需配 `client_max_body_size 60m` 与后端 50 MB 上限配套 |
| Trae 一键部署 | 仅适合静态前端；后端与数据库需自建服务器，详见部署手册 §1.3 |

## 数据与备份

- 环境隔离：`dev`/`test`/`prod` 各自独立数据库、`database/storage/{env}` 与 `database/backup/{env}`；测试夹具、演示种子与演示账号只允许出现在 `dev`/`test`。
- 上传文件与测试夹具位于 `database/`，与 MySQL 元数据分离；文件表只保存 `storage_key` 与校验和。
- 数据库备份（自动按 `APP_ENV` 落到 `database/backup/{env}`）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-db.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-db.ps1 -Compress -KeepDays 30
```

- 恢复（仅允许同环境恢复）：`mysql -h 127.0.0.1 -P 3306 -u root -p research_os_dev < database/backup/dev/research_os_dev-<时间>.sql`

## 测试与自检

后端单元测试：

```powershell
cd backend
mvn test
```

覆盖令牌吊销时间边界、图谱版本恢复（含被删除节点重建）、Agent 事件存储、审计归档分批逻辑。

前端检查：

```bash
cd frontend
npm run typecheck
npm run build
```

端到端自检脚本（需先启动后端，默认 `demo` 账号）：

| 脚本 | 覆盖内容 |
|---|---|
| `check-auth.ps1` | 认证闭环、令牌轮换、登出失效 |
| `check-project.ps1` | 项目 CRUD、级联删除、越权隔离 |
| `check-file.ps1` | 上传/去重/解析/失败重试/删除 |
| `check-literature.ps1` | 文献解析、阅读器、越权 |
| `check-library.ps1` | 全局文献库与关联修复 |
| `check-analysis.ps1` | 摘要字段与版本递增、比较与排除 |
| `check-knowledge.ps1` | 知识抽取、审核、来源、筛选 |
| `check-retrieval.ps1` | 双路召回、项目隔离、降级 |
| `check-assistant.ps1` | SSE 流式、引用校验、工具调用、停止/重连/确认 |
| `check-agent.ps1` | 科研 Agent 全链路：模型档案/BYOK 与额度分流（含调用演示）、术语表、PDF/DOCX 选区、总结缓存、全文翻译、链接收集、越权与参数校验 |
| `check-final.ps1` | 设置、审计、限流、三角色端到端 |
| `check-bailian.ps1` | 真实模型（百炼）连通性与降级自检，需配置模型 Key |
| `check-full-regression.ps1` | 新增功能与非常规操作全流程回归（找回密码、举报、图谱版本、分享权限、支付幂等、禁用吊销、注入/越权/非法参数） |

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-full-regression.ps1
```

## 已知限制与演进方向

| 项 | 现状 | 演进方向 |
|---|---|---|
| 模型 | 默认 `mock` 离线回答 | 配置真实模型 Key 即可切换，无需改代码 |
| 向量检索 | 默认应用层扫描（有扫描上限保护） | 配置 `VECTOR_PROVIDER=qdrant` 切换外部向量库 |
| 文件存储 | 本地目录 + 存储抽象接口 | 可扩展 S3/MinIO 实现；大规模时增加配额、孤儿清理与目录分片 |
| 数据导出 | 即时导出 JSON/CSV/Markdown | 大数据量可改异步导出任务 |
| 限流 | 固定窗口 | 滑动窗口或网关限流 |
| 审计 | 在线表 + 超期归档表 | 可进一步接冷存储 |

## 文档索引

- [需求说明](./需求.md)
- [产品需求文档 V2.0](./AI_Research_OS_PRD_V2.0.md)
- [MVP 实施计划](./docs/MVP_PLAN.md)
- [MVP 验收报告](./docs/MVP_ACCEPTANCE_REPORT.md)
- [部署手册](./docs/DEPLOY.md)
- [开发规则](./.trae/rules/规则.md)
