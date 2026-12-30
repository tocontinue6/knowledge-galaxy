# AI Research OS · Knowledge Galaxy

面向科研全流程的 AI 研究与知识管理平台：从 PDF 资料解析、AI 结构化理解、单篇论文知识图谱构建，到引用论文自动获取、多篇论文科研闭环、科研空白分析与可追溯的问答，形成完整的研究闭环。

> 本项目为比赛演示项目，默认支持离线模型模式（`mock`），本地即可完整运行；配置真实模型 Key 后可切换为真实模型。

## 核心流程

```
注册登录 → 创建项目 → 上传核心论文 PDF → 异步解析（页码 / 目录 / 分块 / 向量）
        → AI 摘要与候选知识抽取
        → 单篇论文知识图谱草稿（中心论文 + 四大板块：研究背景 / 研究方法 / 实验结果 / 不足与局限）
        → 整图审核 → 正式知识图谱 → 节点差异化展开、证据溯源与 PDF 定位
        → 引用论文自动获取（学术检索 / 向后追踪 / AI 精筛 / 批量下载）
        → 多篇论文科研闭环（基础信息提取 / 研究关系分析 / 研究主线绑定 / 联合阅读 / 多篇对比报告）
        → 科研空白分析 / 分析报告 / 科研助手问答（RAG 双路召回 + SSE 流式回答 + 引用校验）
```

## 功能总览

| 模块 | 能力 |
|---|---|
| 账户与权限 | 注册、登录、令牌刷新（一次性轮换）、登出失效、邮箱验证码找回密码、Google / GitHub 第三方登录、Zotero 授权登录、个人资料与公开科研主页、账号禁用后令牌立即失效、启动开屏体验与偏好设置、全局快捷键自定义 |
| 项目管理 | 项目创建 / 编辑 / 归档 / 删除、项目级访问守卫与跨用户隔离、核心论文角色切换（不重复解析、不覆盖旧核心结果）、项目文献文件夹树（核心论文目录与关联文献目录自动归位） |
| 资料与解析 | 文件夹树、PDF 上传（多选，单文件 50MB）、内容去重、异步解析（文本、页码、目录、分块、向量）、解析失败原因与重试、PDF 批量下载、通知推送 |
| 文献中心 | 文献总览、PDF 阅读器（目录、物理页码、批注与高亮、划词解释 / 总结 / 翻译 / 存为知识 / 选区提问、引用页签）、AI 结构化摘要、元数据修正、Zotero 文献库同步与导入、阅读进度与收藏 |
| 引用论文与学术检索 | 基于知识节点的多路关联检索（引用文献、相同实体、知识体系、版本变体、技术路线）、Crossref / OpenAlex / Semantic Scholar / Unpaywall 多源编排、向后追踪与 AI 精筛、置信度分级、单篇与批量 PDF 下载、下载后可在线阅读与构建知识图谱 |
| 单篇论文知识图谱 | 一篇论文一张图谱：中心论文节点 + 固定四大一级板块（研究背景 / 研究方法 / 实验结果 / 不足与局限）、渐进式展开、层级视图与关系探索视图切换、六类受控语义关联（支撑 / 使用 / 验证 / 支持 / 改进 / 比较）、按知识类型差异化详情（模型组成结构 / 工作流程双视图、算法、理论、数据处理、实验）、证据溯源与 PDF 页码定位、整图审核与正式图谱、直接编辑自动保存与修改记录、研究主线视图、整页全屏展示、待确认节点确认 |
| 多篇论文科研闭环 | 关联论文基础信息提取、核心与关联论文研究关系分析（六类正向关系，支持确认 / 驳回）、研究关系与主线方法节点绑定、核心与关联论文联合阅读（并排 PDF + 关系与双方证据定位）、跨论文知识节点对比、多篇比较分析报告（复用正式图谱与有效研究关系）、科研空白整合关联文献与有效研究关系 |
| 知识库 | 候选知识抽取、通过控制知识是否可被 AI 检索、知识内容直接编辑、来源论文展示、知识详情与历史记录 |
| 科研空白 | 独立页面（不作为图谱第五板块），基于正式论文图谱四大板块与有效研究关系，区分作者明确提出与 AI 推断，展示证据局限与覆盖提示 |
| 分析报告 | 单篇与多篇分析报告、卡片式分段展示、报告详情页正文内联编辑、报告版本、导出 JSON / CSV / Markdown |
| 科研助手 | 会话与历史对话、SSE 流式回答、引用校验与原文跳转、范围选择（全部文献 / 项目 / 论文）、模型切换面板与 BYOK 自定义模型、术语提示、反馈 |
| 治理与运营 | 站内通知、用户举报与管理员处理、审计日志（在线查询 + 超期归档）、管理后台（用户管理、模型目录、模型可观测性、图投影监控、额度管理、举报处理）、套餐与沙箱支付、支付宝网关（可选）、AI 额度与用量账单 |
| 设置 | 账户设置、安全设置、AI 与 API 密钥（BYOK / 模型档案 / 连通性测试 / 向量重建）、启动体验、快捷键设置、数据设置、我的 AI 额度 |

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 17、Spring Boot 4.1.3、Spring Security、MyBatis-Plus、Flyway、JJWT、PDFBox、springdoc、Neo4j Java Driver（可选图投影） |
| 数据 | MySQL 8（Flyway 增量迁移 V1–V61）、Redis 7（令牌、限流、SSE 事件流）、可选 Qdrant 向量库、可选 Neo4j 图投影 |
| 前端 | Vue 3.5、TypeScript、Vite 7、Element Plus、Pinia、pdfjs-dist |
| 模型 | OpenAI 兼容端点（默认 `mock` 离线模式，可切换百炼 / DeepSeek 等真实模型）、Embedding 向量模型 |
| 外部服务 | GROBID（参考文献全文本解析）、Crossref / OpenAlex / Semantic Scholar / Unpaywall（学术检索与元数据）、Zotero（文献库同步）、Google / GitHub OAuth2 |
| 部署形态 | 模块化单体 + 进程内异步任务 / Agent 线程池；SSE 事件可跨实例共享 |

## 目录结构

```
knowledge-galaxy/
├── backend/                    后端服务
│   ├── src/main/java/com/researchos/    认证、项目、文件、文献、知识、图谱（papergraph）、引用（reference）、多篇闭环（researchrelation）、检索、对话、科研、治理等模块
│   ├── src/main/resources/
│   │   ├── application*.yml    dev / test / prod 多环境配置
│   │   └── prompts/            模型提示词模板（单篇图谱 8 类 prompt、引用筛选、基础提取、研究关系等）
│   └── target/                 构建产物（jar）
├── frontend/                   前端工程
│   └── src/{api,components,layouts,router,stores,types,utils,views}
├── database/                   数据库脚本与运行数据（与 backend/frontend 同级）
│   ├── migration/              Flyway 结构迁移脚本（V1–V61，启动时自动执行）
│   ├── seed/                   演示数据脚本（仅 dev / test 加载，幂等）
│   ├── storage/{dev,test,prod}/   用户上传文件（按环境与项目分目录）
│   ├── test-fixtures/          自检用 PDF 夹具（共享只读）
│   └── backup/{dev,test,prod}/ 数据库备份产物（按环境隔离）
├── docs/                       设计与验收文档
├── scripts/                    启动、备份、自检脚本
├── .env.example                环境变量模板
└── README.md
```

## 快速开始

> 完整的本地从零启动步骤、可选组件与常见问题排查见 **[RUN.md](./RUN.md)**，以下为精简版。

### 1. 环境要求

- JDK 17、Maven 3.9+
- Node.js 20+、npm
- MySQL 8.0（本机 3306）、Redis 7（本机 6379）
- 可选：GROBID（默认 8070，仅参考文献自动提取需要）、Neo4j（可选图投影）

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

应用启动时会自动读取仓库根目录的 `.env.local`（`optional:file:./.env.local[.properties]`），因此 IDEA 直接运行主类无需额外配置环境变量。模型默认 `MODEL_PROVIDER=mock`，配置 `MODEL_API_KEY` 与对应 `MODEL_BASE_URL` / `MODEL_CHAT_MODEL` 后可切换真实模型。

### 3. 初始化数据库

无需手工建表：首次启动时 Flyway 自动执行 `V1`–`V61` 迁移。数据库按 `APP_ENV` 隔离：`research_os_dev` / `research_os_test` / `research_os_prod`；仅 `dev` / `test` 写入演示种子数据。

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
npm run dev
# 默认监听 http://localhost:5173，也可指定 --host 127.0.0.1 --port 5173
```

### 6. 访问

| 入口 | 地址 |
|---|---|
| 前端 | http://localhost:5173 |
| 健康检查 | http://127.0.0.1:8080/actuator/health |
| 接口文档（dev） | http://127.0.0.1:8080/swagger-ui.html |

本地 `dev` / `test` 种子账号（仅这两类环境加载，生产 profile 不写入）：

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
| `STORAGE_ROOT` | `./database/storage/{APP_ENV}` | 上传文件存储根（相对启动目录） |
| `UPLOAD_MAX_SIZE_MB` | `50` | 单文件大小上限 |
| `AGENT_USAGE_THRESHOLD_TOKENS` | `8000` | 文档动作预估超过该 token 数需二次确认 |
| `MODEL_PROVIDER` | `mock` | `mock` 离线模式 / `bailian` / `deepseek` 等真实模型 |
| `MODEL_BASE_URL` / `MODEL_API_KEY` | 空 | 模型服务地址与密钥（仅服务端使用） |
| `MODEL_CHAT_MODEL` / `MODEL_EMBEDDING_MODEL` / `MODEL_EMBEDDING_DIM` | `deepseek-v4.1-flash` / `text-embedding-v4` / `1024` | 对话与向量模型配置；向量维度写入即锁定，变更需重建向量 |
| `MODEL_MAX_TOKENS` / `MODEL_ENABLE_THINKING` | `16384` / `false` | 单次输出上限；深度思考默认关闭，避免结构化 JSON 输出为空 |
| `PLATFORM_ALLOWED_EMAILS` | `demo@research.local` | 允许使用平台默认 API Key 的账号白名单，其他账号需配置 BYOK |
| `PLATFORM_IP_DAILY_LIMIT_MICROS` | `1000000` | 平台 API Key 单 IP 每日消费上限（微元） |
| `VECTOR_PROVIDER` | `local` | `local` 数据库内向量扫描 / `qdrant` 外部向量库（不可用时自动回退） |
| `QDRANT_URL` / `QDRANT_COLLECTION` | `http://127.0.0.1:6333` / `paper_chunks` | Qdrant 连接配置 |
| `GROBID_BASE_URL` | `http://127.0.0.1:8070` | GROBID 服务地址（参考文献全文本提取） |
| `ACADEMIC_CONTACT_EMAIL` / `OPENALEX_API_KEY` / `SEMANTIC_SCHOLAR_API_KEY` | 空 | 学术检索数据源联系方式与密钥；OpenAlex 建议配置以缓解限流 |
| `ACADEMIC_HTTP_PROXY` | 空 | 学术检索与下载的可选 HTTP 代理 |
| `KNOWLEDGE_GRAPH_PROVIDER` | `auto` | 图谱查询引擎：`mysql` / `neo4j_shadow` / `auto` / `neo4j`，默认按项目投影状态路由 |
| `AUDIT_RETENTION_DAYS` | `90` | 审计日志保留天数，超期每日归档到历史表 |
| `MAIL_DEBUG_CODE` | dev `true`，其余 `false` | 是否在找回密码响应中回传验证码（无真实 SMTP 时便于自测） |
| `GOOGLE_CLIENT_ID` / `GITHUB_CLIENT_ID` / `ZOTERO_CLIENT_KEY` 等 | 空 | 第三方登录与 Zotero 集成，未配置不阻塞启动，仅对应入口提示不可用 |
| `ALIPAY_APP_ID` 等 | 空 | 支付宝网关配置，未配置时下单返回明确错误（仅模拟支付可用） |

> 事件流默认写入 Redis Stream，Redis 不可用时自动降级为进程内内存实现。
>
> Agent 默认“模型计划 + 规则兜底”与任务分类器：`app.agent.planner.enabled=false` 可回到规则计划；`app.agent.execution.max-tools` 与 `max-tool-millis` 控制单次运行的工具预算；证据上下文按 `app.agent.evidence.*` 分配。

## 用户使用说明

### 1. 首次进入

1. 浏览器打开前端地址（本地默认 `http://localhost:5173`）。
2. 没有账号先「注册」；本地 `dev` 环境也可直接用种子账号登录。登录页支持 Zotero / Google / GitHub 第三方登录（需配置对应凭证）。
3. 登录后进入科研工作台，左侧主导航包含：科研工作台、项目、知识图谱、分析报告、科研空白、知识库、科研助手。顶栏以面包屑展示当前层级，通知与设置位于右上角。

### 2. 一个项目从 0 到科研闭环（主流程）

| 步骤 | 操作 | 说明 |
|---|---|---|
| 1 | 「项目」→ 新建项目 | 项目是数据隔离边界，文献、知识、图谱、会话都归属项目；点击项目行直接进入项目 |
| 2 | 进入项目 →「项目文献」→ 上传核心论文 PDF | 上传后自动解析（文本、页码、目录、分块、向量），解析完成发送站内通知 |
| 3 | 打开阅读器 | 按页阅读 PDF，支持目录跳转、批注高亮、划词解释 / 总结 / 翻译 / 选区提问、存入知识库 |
| 4 | 选择核心论文 → 生成知识图谱 | 单篇论文图谱：AI 通读全文后生成整张图谱草稿，包含中心论文与四个一级板块 |
| 5 | 查看并审核图谱草稿 | 可修改、删减待确认节点，点击「审核通过」确立为正式图谱，之后可继续直接编辑并自动保存 |
| 6 | 浏览正式图谱 | 层级视图按板块渐进展开；关系探索视图查看选中节点的一度重要关联；点击证据定位 PDF 页码 |
| 7 | 获取引用论文 | 在引用论文弹窗中「开始检索」：提取直接参考文献 + 围绕正式图谱知识节点执行多路关联检索与筛选，勾选后批量下载 |
| 8 | 多篇科研闭环 | 关联论文完成基础信息提取与研究关系分析后，可查看研究主线关联、进行联合阅读、生成多篇对比报告 |
| 9 | 科研空白与分析报告 | 在「科研空白」基于正式图谱与有效研究关系生成科研空白分析；在「分析报告」查看或编辑单篇 / 多篇报告 |
| 10 | 科研助手提问 | 在对话中选择范围（全部文献 / 项目 / 论文），回答带可点击引用，可跳转原文与查看术语 |

### 3. 单篇论文知识图谱

- 图谱以论文为中心节点，固定连接研究背景（蓝）、研究方法（绿）、实验结果（橙）、不足与局限（紫）四个一级板块，默认渐进展开，不一次展示全部知识。
- 模型类知识支持「组成结构视图」与「工作流程视图」切换，两视图共享同一批节点与证据。
- 知识关联仅保留层级归属与六类受控语义关联（支撑、使用、验证、支持、改进、比较），无证据不创建。
- 不足与局限明确区分「作者明确指出」与「AI 分析」，AI 分析标注依据与证据程度（有证据支持 / 待进一步验证）。
- 画布右侧竖向工具条提供层级 / 关系探索切换、展开 / 折叠、定位中心、缩放适配、整页全屏展示等功能；提供「研究主线」视图查看核心方法与关联论文关系。

### 4. 选择与切换模型

| 目标 | 操作 |
|---|---|
| 用平台默认模型 | 输入区模型按钮 → 选「平台默认模型」（仅白名单账号可使用平台 Key） |
| 用自己申请的 API Key（BYOK） | 同一面板 →「＋ 添加模型」→ 填 API 格式、请求地址、密钥、模型 ID、展示名称 |
| 设为账号默认 | 面板里点模型右侧 ★，之后新会话自动使用 |
| 批量管理 / 连通性测试 / 调用演示 | 「设置 → AI 与 API 密钥」 |

说明：BYOK 会话不扣平台积分，只记录 token 用量；密钥加密存储，界面只显示末四位。若档案勾选了「用作检索向量」，切换后需在设置页点「重建向量」。

### 5. 文献阅读与文档动作

| 动作 | 入口 |
|---|---|
| AI 总结 | 阅读器工具栏内触发，结构化摘要带证据与版本 |
| 全文翻译 | 阅读器翻译功能，支持划词翻译，原文与译文对照 |
| 选区提问 / 解释 / 存为知识 | 选中文字后浮层操作，自动带上页码与段落上下文 |
| 引用页签 | 阅读引用论文时左侧自动展示引用上下文与摘要 |
| Zotero 同步 | 设置中完成 Zotero 授权后导入文献与批注 |

### 6. 常见使用问题

| 现象 | 处理 |
|---|---|
| 解析一直不完成 | 查看文献解析状态与失败原因，可重试或重新上传 |
| 回答提示「资料不足」 | 该项目还没有已解析文献或没有相关内容，先上传文献或换个问法 |
| 引用论文检索无结果 / 定位失败 | 检查网络与 `ACADEMIC_CONTACT_EMAIL` / `OPENALEX_API_KEY` 配置；OpenAlex 429 限流会自动重试退避 |
| 切模型后回答和之前不一致 | 属预期：不同模型能力不同，历史上下文会重新发送 |
| 想离线演示（断网 / 无 Key） | 平台切 `MODEL_PROVIDER=mock` 即可全流程演示 |
| 参考文献提取失败 | 确认 GROBID 服务已启动（可运行 `scripts/run-grobid.ps1`） |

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

- 环境隔离：`dev` / `test` / `prod` 各自独立数据库、`database/storage/{env}` 与 `database/backup/{env}`；测试夹具、演示种子与演示账号只允许出现在 `dev` / `test`。
- 上传文件与测试夹具位于 `database/`，与 MySQL 元数据分离；文件表只保存 `storage_key` 与校验和。
- 旧多图谱表与历史数据保留用于兼容追溯，单篇论文图谱、引用论文与多篇环节均使用独立新表，不做物理清空。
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

覆盖令牌吊销时间边界、图谱版本恢复（含被删除节点重建）、Agent 事件存储与答案解析、证据融合、审计归档分批逻辑、单篇图谱审核与旧逻辑隔离等。

前端检查：

```bash
cd frontend
npm run typecheck
npm run build
```

端到端自检脚本（需先启动后端，默认 `demo` 账号）：

| 脚本 | 覆盖内容 |
|---|---|
| `check-auth.ps1` / `check-auth-oauth.ps1` | 认证闭环、令牌轮换、登出失效、第三方 OAuth 登录 |
| `check-project.ps1` | 项目 CRUD、级联删除、越权隔离 |
| `check-file.ps1` / `check-literature.ps1` / `check-library.ps1` | 上传 / 去重 / 解析 / 失败重试、文献阅读器、全局文献库 |
| `check-analysis.ps1` / `check-annotations.ps1` | 摘要字段与版本、批注 |
| `check-knowledge.ps1` / `check-knowledge-graph-draft.ps1` / `check-knowledge-graph-publish.ps1` | 知识抽取、审核、单篇图谱草稿生成与审核发布 |
| `check-p8-joint-acceptance.ps1` | 多篇论文科研闭环（基础提取、研究关系、联合阅读）验收 |
| `check-unified-assistant.ps1` / `check-assistant.ps1` / `check-agent.ps1` | 科研助手 SSE、引用校验、模型档案与 BYOK、文档动作、术语表 |
| `check-zotero*.ps1` | Zotero 授权、导入、文献库与批注同步 |
| `check-grobid.ps1` | GROBID 服务连通性与参考文献提取 |
| `check-memory.ps1` / `check-ops.ps1` / `check-final.ps1` | 记忆、运维治理、设置 / 审计 / 限流 / 三角色端到端 |
| `check-bailian.ps1` | 真实模型连通性与降级自检，需配置模型 Key |
| `check-full-regression.ps1` | 全流程回归（找回密码、举报、图谱版本、支付幂等、禁用吊销、注入 / 越权 / 非法参数） |

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-full-regression.ps1
```

## 已知限制与演进方向

| 项 | 现状 | 演进方向 |
|---|---|---|
| 模型 | 默认 `mock` 离线回答 | 配置真实模型 Key 即可切换，无需改代码 |
| 向量检索 | 默认应用层扫描（有扫描上限保护） | 配置 `VECTOR_PROVIDER=qdrant` 切换外部向量库 |
| 图查询 | 默认 MySQL，可选 Neo4j 投影与自动路由 | 完善 Neo4j 查询覆盖与投影一致性 |
| 科研空白 | 基于单篇 / 项目正式图谱与有效研究关系，范围有限 | 结合更多外部证据验证领域层面结论 |
| 文件存储 | 本地目录 + 存储抽象接口 | 可扩展 S3 / MinIO 实现；大规模时增加配额、孤儿清理与目录分片 |
| 审计 | 在线表 + 超期归档表 | 可进一步接冷存储 |

## 文档索引

- [需求说明](./需求.md)
- [产品需求文档 V2.0](./AI_Research_OS_PRD_V2.0.md)
- [单篇研究论文知识图谱设计规范 V1.0](../../单篇研究论文知识图谱设计规范_V1.0.md)
- [单篇论文图谱重构执行规划 V2.0](../../Knowledge_Galaxy_单篇论文图谱重构执行规划_V2.0.md)
- [跨论文知识关联与联合阅读功能执行步骤](../../跨论文知识关联与联合阅读功能_执行步骤_V1.0.md)
- [引用论文自动获取开发指令](../../引用论文自动获取_开发指令.md)
- [部署手册](./docs/DEPLOY.md)
- [开发规则](./.trae/rules/规则.md)
