# AI Research OS —— MVP 版本实施计划

> 文档版本：v1.0（规划稿，未执行）
> 需求基线：[AI_Research_OS_PRD_V2.0.md](../AI_Research_OS_PRD_V2.0.md)（重点：1.3 / 1.4 / 6 / 7 / 8 / 9 / 10 / 13 章）
> 上下文文档：[需求.md](../需求.md)（Knowledge Galaxy 需求基线，作为背景与演进方向）
> 工程规范：`fullstack-scaffold`（契约先行 + 纵向切片）、`executing-plans`（按片执行、每片验收）
> 当前仓库状态：**空工程**（仅有 PRD、需求文档、一份 HTML 分析报告），无任何代码，属全新搭建。

---

## 0. 阅读指引与决策记录

### 0.1 本文定位

本文只做三件事：

1. 把 PRD 的**功能范围**翻译成可执行的**工程结构、契约与数据模型**；
2. 把实施拆成**可独立验收的纵向切片**（每片同时交付后端接口与前端页面）；
3. 提前暴露**会导致返工的硬骨头**（数据库关系、异步一致性、项目隔离、版本选型、SSE）。

本文**不含代码**。执行阶段由 `executing-plans` 按第 6 章的切片逐条推进，每片结束停下等确认。

### 0.2 已确认决策

| # | 决策项 | 结论 | 依据 |
|---|---|---|---|
| D1 | 范围基线 | 以 PRD V2.0 的完整框架为准（含 1.4 的 MVP 范围与 13 章验收） | 用户确认："主要按 PRD 的完整内容框架做" |
| D2 | 基础设施 | **轻量真实**：本地文件系统当对象存储、Redis 做缓存与轻量队列、MySQL 存分块与向量、真实 LLM/Embedding，不引入 MinIO / RabbitMQ / Qdrant | 用户选择 |
| D3 | 交付形态 | 计划落盘到 `docs/`，后续按切片执行 | 用户选择 |
| D4 | 后端版本 | **Spring Boot 4.1.x 定档** + Java 17，MyBatis-Plus 用 `mybatis-plus-spring-boot4-starter` 3.5.18.x | 已确认（依据见 2.1） |
| D5 | 前端 | Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + Axios + PDF.js | PRD 5.1 |
| D6 | 架构形态 | 模块化单体（一个 Boot 应用 + 内置异步 Worker） | PRD 6.1"避免过早微服务化" |
| D7 | 模型供应商 | **全部经阿里云百炼**：LLM `deepseek-v4.1-flash`，Embedding `text-embedding-v4`；一个 API Key、一个 base_url | 已确认；详见 2.6 |
| D8 | 向量维度 | **1024 维**，写入即锁定；变更需全量重建向量 | 已确认 |
| D9 | 密钥状态 | 当前暂无，切片 6 起先以 `MODEL_PROVIDER=mock` 交付；拿到 Key 后只改环境变量 | 已确认 |
| D10 | 文件夹管理 | **正式纳入主线**，随切片 3 交付：单表 `biz_file_folder` + `files.folder_id`，UI 支持多级树；删除语义为**仅允许删空文件夹** | 已确认（PRD 3.3 要求，7.2 缺表，本计划补） |

### 0.3 与「需求.md」的关系及差异登记

PRD 是「需求.md」迭代后的具体化版本，二者不是替代关系。执行时必须知道**哪些能力被 PRD 收窄**，避免误以为漏做：

| 能力 | 需求.md | PRD V2.0 MVP | 本计划处置 |
|---|---|---|---|
| 知识组织形态 | **知识图谱**（节点/关系/版本/导入导出） | 扁平「知识条目 + 来源证据」 | MVP 做 knowledge_item；图谱列为 V1.5，表结构预留演进点（见 9.1） |
| 角色 | 本科生/研究生/导师/管理员 4 类 | 普通科研用户 + 系统管理员 2 类 | MVP 用 `USER` / `ADMIN`，`sys_user.role_code` 可扩展，不做导师-学生关系 |
| 师生交流 / 科研小组 | 核心能力（入组申请、公告、共享文献） | 完全不做 | 表仅保留 `project_member` 预留，功能 V2.0+ |
| 资源定向分享 | 核心能力（查看/编辑权限、有效期） | 不做 | V1.5+ |
| 数据集 / 模型 / 实验记录 / 成果 | 核心能力 | 不做 | V2.0（PRD 14 章已规划） |
| 文献多版本 | 支持同一档案多版本 | 一篇文献一个 `file_id` | MVP 单文件，V1.5 加 `paper_version` 子表 |
| 引用格式（GB/T 7714 等） | 支持导出 | 未提 | MVP 不做 |
| AI 额度 / 套餐 / 充值 | 有 | 未提 | MVP 不做 |
| 分析报告管理/导出 | 有 | 未提（仅 `/papers/{id}/analysis`） | V1.5 |
| 站内通知 | 有 | 模块列了 notification，验收未要求 | V1.5，MVP 用任务状态页替代 |

> **结论**：MVP 交付的是 PRD 13 章定义的闭环，不是「需求.md」的全量。评审时以 PRD 为准，避免范围蔓延。

### 0.4 与 `fullstack-scaffold` 默认约定的偏离（必须显式记录）

| 项 | skill 默认 | 本项目采用 | 理由 |
|---|---|---|---|
| 响应体 `code` | 字符串枚举，`OK` 表示成功 | **数字码，`200` 表示成功** | PRD 6.5 已给出 40000/40100 等完整错误码表，属于产品契约，按 PRD 执行 |
| 分页字段 | `{ items, page, pageSize, total }` | **`{ records, total, pageNum, pageSize }`** | PRD 6.5 明确定义 |
| 状态枚举存储 | `VARCHAR(32)` | 同 skill（PRD 中 `projects.status`/`users.status` 写的 TINYINT 改为 VARCHAR） | PRD 自身不一致（`files.process_status` 已是 VARCHAR），统一为 VARCHAR 便于与 API 同源 |
| 软删除 | `deleted BIGINT` 存本行 id | 同 skill | 避免"删一条后无法再建同名/同关联" |
| 物理外键 | 不建 | 不建，应用层保证 | 便于分库与测试数据构造 |

---

## 1. 需求理解摘要

### 1.1 必须打通的业务闭环（PRD 16 章）

```
注册登录 → 创建项目 → 上传 PDF → 异步解析（页码/章节/分块）
        → AI 结构化摘要 → 提取候选知识 → 用户审核 → 知识入检索范围
        → 用户提问 → Agent 理解意图 → RAG 检索项目证据
        → 流式生成回答 → 引用校验 → 展示证据可跳原文 → 保存为知识
```

这条链上**任何一环断掉，MVP 就不成立**。因此切片顺序必须按链路走，不能按"先写完全部 CRUD，再做 AI"。

### 1.2 角色与权限边界（MVP）

| 角色 | 能力 | 数据边界 |
|---|---|---|
| `USER` 普通科研用户 | 自己的项目/文件/文献/知识/会话/任务全生命周期 | 仅 `project.user_id = 自己` 或 `project_member` 授权项目 |
| `ADMIN` 系统管理员 | 用户管理、模型配置、任务监控、审计日志 | 可跨项目只读诊断，**不用于业务演示** |

硬约束（PRD 2.4）：

- 项目是唯一业务容器，**所有**查询必须带项目归属校验；
- 服务端为最终判定，前端隐藏按钮不算权限；
- 文件下载、文献读取、知识检索、Agent Tool 调用一律走同一套 `ProjectAccessGuard`。

### 1.3 页面矩阵与优先级

| 一级模块 | 路由 | 优先级 | MVP 交付要点 |
|---|---|---|---|
| Dashboard | `/dashboard` | P0 | 计数卡、最近项目/文献/对话、待处理任务 |
| Projects | `/projects`、`/projects/:id/*` | P0 | 列表 + 工作台 6 个二级页；项目资料含**文件夹树** |
| Literature | `/literature`、`/literature/:paperId/read` | P1 | 全局文献、PDF 阅读器、比较 |
| Knowledge | `/knowledge`、`/knowledge/:id` | P1 | 全部/待审核/来源 |
| Assistant | `/assistant`、`/assistant/:conversationId` | P0 | 会话列表 + 对话区 + 引用面板 |
| Tasks | `/tasks`、`/tasks/:id` | P0 | 状态、进度、日志、重试、取消 |
| Settings | `/settings/*` | P1 | 账户、安全、AI、数据 |

### 1.4 MVP 明确不做

自动投稿、设备控制、无人值守实验、完整数据分析平台、机构级协作、学术搜索引擎、长期自治 Agent、知识图谱、科研小组、资源分享、额度计费。

---

## 2. 技术基线与工程结构

### 2.1 版本矩阵（已核实，2026-12）

| 组件 | 选型 | 说明 |
|---|---|---|
| JDK | **17**（本机已装 17.0.20.1） | Boot 4 的最低基线 |
| Spring Boot | **4.1.x（定档）** | 当前主线（4.1.0 2026-06 / 4.1.1 2026-08）。Boot 3.5.16 是 3.x 最后一个 OSS 版本，OSS 支持已于 2026-06-30 终止 |
| MyBatis-Plus | **3.5.18.x + `mybatis-plus-spring-boot4-starter`** | Boot 4 必须用 boot4 starter；用 Boot 3 的 starter 会报 `factoryBeanObjectType` 启动失败 |
| 连接池 | **HikariCP（Boot 默认）** | **不引入 Druid**：Boot 4 下需另换 `druid-spring-boot-4-starter`，MVP 无收益 |
| MySQL | 8.0+ | 字符集 `utf8mb4_0900_ai_ci`，时区 UTC |
| Flyway | 随 Boot 管理 | 迁移脚本 `V{n}__{desc}.sql`，空库可重放 |
| Redis | 7.x | 令牌黑名单、任务队列（Stream/List）、限流、SSE 增量缓冲 |
| PDF 解析 | Apache PDFBox 3.x | 纯 Java，不依赖外部服务 |
| 模型接入 | 自建 `ModelClient` / `EmbeddingClient`（OpenAI 兼容 HTTP） | 不绑 Spring AI，避免版本耦合；供应商经 env 切换；详见 2.6 |
| 前端 | Vue 3 + Vite + TS + Element Plus 2.14.x + Pinia + Vue Router 4 | Node 24 已具备 |
| PDF 阅读 | pdfjs-dist | 需处理 worker 与 Vite 静态资源 |
| 构建 | Maven（后端）/ npm（前端） | 前后端分目录 |

> **⚠ 高风险返工点（切片 0 第一件事就要验证）**
> Boot 4.1 带来的连锁变化：Jackson 3（注解包从 `com.fasterxml.jackson` 迁到 `tools.jackson`）、Spring Security 7、starter 更名。
> 网上绝大多数示例仍是 Boot 3 + `com.fasterxml`，遇到问题先确认示例版本。
> **对策**：切片 0 的第一项任务是"最小可启动验证"——Boot 4.1 + MP boot4 starter + Flyway + Redis + 一条真实查询跑通。
> **回退触发条件（明确写死，避免临场纠结）**：出现无法在 1 个切片内解决的 starter/序列化冲突时，把 `pom.xml` 的 `parent.version` 改为 Boot 4.0.x 最新补丁即可，业务代码预期零改动；**不回到 3.5**（OSS 已停止维护），也不降 JDK。

### 2.2 后端目录（模块化单体）

```
backend/
├── pom.xml
├── src/main/java/com/researchos/
│   ├── ResearchOsApplication.java
│   ├── common/
│   │   ├── result/        Result、PageResult、ResultCode
│   │   ├── exception/     BusinessException、GlobalExceptionHandler
│   │   ├── security/      JwtProvider、JwtAuthFilter、ProjectAccessGuard、CurrentUser
│   │   ├── config/        MybatisPlusConfig、RedisConfig、WebConfig、OpenApiConfig、AsyncConfig
│   │   ├── aspect/        WebLog
│   │   └── util/          TraceIdHolder、JsonUtils、PdfUtils
│   ├── auth/              controller / application / infrastructure / dto
│   ├── user/
│   ├── project/
│   ├── file/              + storage/（StorageService、LocalFileStorage）
│   ├── literature/
│   ├── pdf/               + parser/（PdfBoxExtractor、ChunkSplitter、MetadataExtractor）
│   ├── knowledge/
│   ├── conversation/
│   ├── agent/             orchestrator/、tool/、memory/
│   ├── retrieval/         keyword/、vector/、rerank/
│   ├── citation/
│   ├── task/              + worker/
│   ├── model/             ModelClient、PromptTemplate、MockModelClient
│   └── notification/      （MVP 仅占位，不实现页面）
├── src/main/resources/
│   ├── application.yml / application-dev.yml / application-test.yml / application-prod.yml
│   ├── prompts/           literature-summary.md、knowledge-extract.md、qa-system.md、compare.md
│   └── i18n/              messages_zh_CN.properties、messages_en.properties
├── database/              （仓库根，与 backend 同级；构建期复制到 classpath:db/）
│   ├── migration/         V1__schema.sql ...
│   └── seed/              演示数据脚本（仅 dev 加载）
└── src/test/java/com/researchos/
```

分层规则（PRD 6.2）：`Controller`（只做参数校验与响应包装）→ `Application Service`（用例与事务边界）→ `Domain Service`（业务规则）→ `Mapper`。**Controller 不得出现业务判断**。

### 2.3 前端目录

```
frontend/
├── vite.config.ts          dev 代理 /api → localhost:8080
├── src/
│   ├── api/                auth/project/file/literature/knowledge/assistant/task/agent
│   ├── types/              与后端 DTO 一一对应，禁止 any
│   ├── request/            http.ts（唯一请求入口）、sse.ts（流式解析）、error.ts
│   ├── stores/             user/project/conversation/task
│   ├── router/             index.ts、guards.ts、routes.ts
│   ├── layouts/            AuthLayout、MainLayout、ProjectLayout
│   ├── views/              dashboard/projects/literature/knowledge/assistant/tasks/settings/auth
│   ├── components/         common/layout/ai/literature/knowledge/pdf
│   ├── composables/        usePagination、useUpload、useSseRun、useProjectContext
│   ├── styles/             tokens.css（颜色/字号/圆角/阴影/间距全走变量）
│   ├── mocks/              与真实契约同构的 Mock 层
│   └── utils/
```

### 2.4 环境与配置

| 环境 | 数据库 | 存储 | 模型 | 演示数据 |
|---|---|---|---|---|
| dev | 本机 MySQL | `./database/storage` | `mock`（当前默认），拿到 Key 后切 `bailian` | 加载 seed |
| test | 独立 schema | 临时目录 | `mock` 强制 | 加载 seed，用例自清理 |
| prod | 环境变量 | 对象存储（预留 S3 实现） | 真实 key | **不加载** |

- 所有密钥走环境变量：`DB_PASSWORD`、`REDIS_PASSWORD`、`JWT_SECRET`、`MODEL_API_KEY`、`MODEL_BASE_URL`、`STORAGE_ROOT`。
- 三份 profile 只在**连接串、存储实现、模型实现、日志级别**上不同，业务代码零分支。
- `MODEL_PROVIDER=mock` 时注入 `MockModelClient`（返回结构化假数据 + 模拟流式），保证无网也能演示与跑 E2E。

### 2.5 「轻量真实」的具体落法

| 能力 | MVP 实现 | 抽象接口 | 后续替换 |
|---|---|---|---|
| 对象存储 | `LocalFileStorage` 写本地目录，返回受控下载 URL | `StorageService` | MinIO / S3 |
| 异步队列 | Redis Stream（单消费组 + pending 重试），DB 中 `biz_task` 为准 | `TaskDispatcher` | RabbitMQ |
| 向量检索 | `paper_chunk.embedding` 存 float32 BLOB + 应用层余弦相似度，按项目懒加载缓存 | `VectorStore` | Qdrant |
| 关键词检索 | MySQL `FULLTEXT ngram` 或 `LIKE` 兜底 | `KeywordStore` | ES |
| LLM | 阿里云百炼 `deepseek-v4.1-flash`，OpenAI 兼容 HTTP，超时/重试/降级 | `ModelClient` | 任意 OpenAI 兼容供应商 |
| Embedding | 阿里云百炼 `text-embedding-v4`（1024 维），失败则仅走关键词检索 | `EmbeddingClient` | 本地 bge-m3 |
| OCR | **MVP 不接**。无文本层 PDF 直接失败并给出明确原因 | — | Tesseract / 云 OCR |

> 向量方案边界：演示量级（≤200 篇文献、≤5 万 chunk）可接受；超过后在 `VectorStore` 实现层切 Qdrant，业务代码不动。

### 2.6 模型接入配置（已定档）

默认所有模型调用统一走**阿里云百炼的 OpenAI 兼容端点**，一个 Key 同时服务 LLM 与 Embedding；也可通过 `MODEL_PROVIDER` / `MODEL_BASE_URL` 切换到其他 OpenAI 兼容供应商（如 DeepSeek），此时仅对话走真实模型，Embedding 仍使用离线实现（该供应商不提供向量接口，且百炼 Embedding 维度已锁定，不能混用）。

| 用途 | 模型 | 关键参数 | 备注 |
|---|---|---|---|
| 主 LLM（摘要/知识提取/问答/比较） | `deepseek-v4.1-flash` | `temperature=0.2`，`stream=true` | 百炼"阿里云直供"DeepSeek 系列 |
| Embedding | `text-embedding-v4` | `dimensions=1024`，单批 ≤ 25 条 | 维度写入即锁定，改维度必须重跑全部 chunk |
| 降级实现 | `MODEL_PROVIDER=mock` | 返回结构化假数据 + 模拟流式 | 无 Key、断网、现场演示兜底 |

环境变量（`.env` 不入库，`.env.example` 入库）：

```bash
MODEL_PROVIDER=bailian          # bailian | mock
MODEL_BASE_URL=https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/compatible-mode/v1
MODEL_API_KEY=sk-xxx
MODEL_CHAT_MODEL=deepseek-v4.1-flash
MODEL_EMBEDDING_MODEL=text-embedding-v4
MODEL_EMBEDDING_DIM=1024
MODEL_TIMEOUT_MS=60000
```

- base_url 两种都可用：业务空间专属域名（**推荐**，如上）或旧域名 `https://dashscope.aliyuncs.com/compatible-mode/v1`。**Key 必须与 base_url 同地域、同计费方案**，否则报 401。
- 代码只依赖 `ModelClient` / `EmbeddingClient` 两个接口，业务模块**禁止出现厂商名与模型名常量**；换供应商 = 改 env。
- `mock` 实现必须返回与真实实现**同一 DTO**，否则切片 6 的 E2E 在真实 Key 下会失败。
- 若模型返回 `reasoning_content` 字段，只取 `content` 向前端输出，**不透出思维链**（PRD 6.7 / 8.8）。
- Embedding 返回前校验维度与 `MODEL_EMBEDDING_DIM` 一致，不一致直接失败，避免脏向量入库。
- 凭据自检：`scripts/check-bailian.ps1` 读取 `.env.local`，自动探测北京/新加坡与专属域名，验证 chat 可用性与 embedding 实际维度，**不回显 Key**；退出码 0/1/2 分别表示通过/失败/缺凭据。
- 平台默认模型按本节配置；2026-12-10 起允许用户新增自有模型档案（BYOK，OpenAI 兼容端点，支持完整 URL），按会话级选择。契约见 [`docs/AGENT_PLAN.md`](./AGENT_PLAN.md) §4.1；自有密钥加密存储、接口只回掩码，BYOK 会话不扣平台积分。
- 档案可设为账号默认模型（新会话自动使用）；提供 OpenAI 兼容 `/embeddings` 的档案可标记为向量来源（每账号仅一条），切换后需按档案重建本人项目向量。

---

## 3. 契约定稿（Gate 0）

### 3.1 统一响应与分页

```json
{ "code": 200, "message": "success", "data": {}, "traceId": "3f6a2c9d8e1b4a70" }
```

```json
{
  "code": 200,
  "message": "success",
  "data": { "records": [], "total": 100, "pageNum": 1, "pageSize": 20 },
  "traceId": "3f6a2c9d8e1b4a70"
}
```

- 前缀 `/api/v1`；`traceId` 由 Filter 生成并写入 MDC 与响应头 `X-Trace-Id`。
- 分页 `pageNum` 从 1 开始，`pageSize` 上限 100（超过按 100 处理并返回实际值）。
- 前端只判断 `code !== 200` 走错误分支，**不解析 message 文本做逻辑**。

### 3.2 错误码表（PRD 6.5 + 必要补充）

| HTTP | code | 常量 | 触发场景 |
|---|---|---|---|
| 200 | 200 | `OK` | 成功 |
| 400 | 40000 | `PARAM_INVALID` | 请求参数格式错误 |
| 400 | 40001 | `PARAM_VALIDATION_FAILED` | Bean Validation 失败 |
| 401 | 40100 | `AUTH_REQUIRED` | 未携带/无效令牌 |
| 401 | 40101 | `AUTH_INVALID_CREDENTIALS` | 邮箱或密码错误 |
| 401 | 40102 | `AUTH_TOKEN_EXPIRED` | 访问令牌过期 |
| 403 | 40300 | `FORBIDDEN` | 无项目/资源访问权限 |
| 403 | 40301 | `ACCOUNT_DISABLED` | 账号被禁用 |
| 404 | 40400 | `NOT_FOUND` | 资源不存在 |
| 409 | 40900 | `STATE_CONFLICT` | 重复提交、状态不允许流转 |
| 409 | 40901 | `VERSION_CONFLICT` | 乐观锁冲突 |
| 422 | 42200 | `BUSINESS_RULE_VIOLATION` | 业务规则校验失败（可展示） |
| 429 | 42900 | `RATE_LIMITED` | 请求过频 |
| 500 | 50000 | `INTERNAL_ERROR` | 系统异常（对外泛化） |
| 500 | 50001 | `MODEL_CALL_FAILED` | 模型调用失败 |
| 500 | 50002 | `FILE_PROCESS_FAILED` | 文件处理失败 |
| 500 | 50003 | `AGENT_RUN_FAILED` | Agent 执行失败 |

### 3.3 认证与令牌

| 项 | 约定 |
|---|---|
| 登录 | `POST /auth/login` → `{ accessToken, refreshToken, expiresIn, user }` |
| 访问令牌 | JWT HS256，30 分钟，`sub=userId`，`role` 放 claim |
| 刷新令牌 | 随机串，Redis `refresh:{token} → userId`，TTL 7 天，**一次性轮换** |
| 登出 | access 进 Redis 黑名单（TTL = 剩余有效期，不得超发）；refresh 删除 |
| 前端存放 | `sessionStorage`（标签页级），刷新页面由 refresh 接口续期 |
| 401 处理 | 请求层统一派发一次 `session-expired` 事件 → 清状态 → 跳登录 → 带 `redirect` |

### 3.4 SSE 事件契约

- 创建：`POST /conversations/{id}/messages` → 立即返回 `{ userMessageId, runId }`（**不等生成完**）。
- 订阅：`GET /agent/runs/{runId}/events`（`text/event-stream`）。
- 事件 `event:` 类型与 `data:` 载荷：

| event | data | 说明 |
|---|---|---|
| `run_started` | `{runId, agentType}` | 开始 |
| `agent_status` | `{stage, label}` | 阶段（只暴露阶段名，不暴露思维链） |
| `tool_started` | `{toolCallId, toolName}` | 工具开始 |
| `tool_completed` | `{toolCallId, toolName, success, durationMs}` | 工具结束 |
| `content_delta` | `{delta}` | 增量正文 |
| `citation` | `{citationId, paperId, paperTitle, pageNumber, evidenceText, score}` | 引用 |
| `run_completed` | `{messageId, usage}` | 完成 |
| `run_failed` | `{code, message, retryable}` | 失败 |

- **断线恢复**：执行不绑定浏览器连接；正文每累计 200 字或每 1 秒落库一次 `biz_message.content`；重连先 `GET /agent/runs/{runId}` 拿状态与已生成内容，再决定是否续订。
- 前端不用 `EventSource`（无法带 `Authorization`），统一用 `fetch` + `ReadableStream` 手写 SSE 解析。

### 3.5 文件上传契约

| 项 | 约定 |
|---|---|
| 接口 | `POST /projects/{projectId}/files`，`multipart/form-data` |
| 限制 | 单文件 ≤ 50MB，类型白名单 `application/pdf`（MVP 仅 PDF） |
| 校验 | 前端看扩展名+MIME；后端读魔数 `%PDF-`，不信任 Content-Type |
| 响应 | `{ fileId, fileName, fileSize, processStatus, taskId }` |
| 下载 | `GET /files/{id}/download` 每次校验归属；prod 可换签名 URL |
| 重试 | `POST /files/{id}/retry`，仅 `FAILED` 状态可用，受 `max_retry` 限制 |

### 3.6 数据边界（L1–L4）

| 层 | 内容 | 可见范围 | 写入者 |
|---|---|---|---|
| L1 原始层 | file、paper、paper_page、paper_chunk、paper_summary | 项目归属人 + ADMIN | 系统（解析/模型） |
| L2 确定性层 | dashboard 计数、任务进度、阅读状态 | 项目归属人 | 系统 |
| L3 生成层 | AI 消息、候选知识（`PENDING`）、Agent Run 记录 | 归属人可见；**候选知识不进检索** | Agent |
| L4 发布层 | `APPROVED` 知识、已确认摘要 | 归属人（未来可分享） | 用户审核后 |

- 检索范围硬规则：`biz_knowledge_item.review_status = 'APPROVED'` 且 `project_id = 当前项目`。
- 跨项目检索 MVP **不做**（PRD 2.4 要求用户显式发起，属 V1.5）。

---

## 4. 数据模型（重点章节）

### 4.1 表清单

PRD 7.2 的 16 张表 + 2 张必要补充 + 1 张可选：

| # | 表 | 说明 | 来源 |
|---|---|---|---|
| 1 | `sys_user` | 用户 | PRD |
| 2 | `biz_project` | 科研项目 | PRD |
| 3 | `biz_project_member` | 项目成员 | PRD（预留，MVP 不写入） |
| 4 | `biz_file` | 项目文件 | PRD |
| 5 | `biz_paper` | 文献元数据 | PRD |
| 6 | `biz_project_paper` | 项目-文献关联 | PRD |
| 7 | `biz_paper_page` | 文献页文本 | PRD |
| 8 | `biz_paper_chunk` | 文献分块（含向量） | PRD + `embedding` |
| 9 | `biz_paper_summary` | 结构化摘要 | PRD |
| 10 | `biz_knowledge_item` | 知识条目 | PRD + 审核留痕 |
| 11 | `biz_knowledge_source` | 知识来源证据 | PRD |
| 12 | `biz_conversation` | AI 会话 | PRD |
| 13 | `biz_message` | 会话消息 | PRD + `parent_message_id` |
| 14 | `biz_citation` | 回答引用 | PRD |
| 15 | `biz_agent_run` | Agent 执行 | PRD |
| 16 | `biz_task` | 异步任务 | PRD + `dedup_key` |
| 17 | `biz_agent_tool_call` | **工具调用明细（补充）** | PRD 8.5 要求逐次记录 |
| 18 | `sys_operation_log` | **审计日志（补充）** | PRD 11.2 |
| 19 | `biz_file_folder` | 文件夹目录 | PRD 3.3 要求但 7.2 未给表，本计划补充（切片 3） |

**字段级增补（相对 PRD）**

| 表 | 增补字段 | 理由 |
|---|---|---|
| `biz_file` | `checksum CHAR(64)`、`folder_id BIGINT NOT NULL DEFAULT 0` | 去重提示；文件夹归属（0=项目根） |
| `biz_file_folder` | 独立表：`project_id`、`parent_id BIGINT NOT NULL DEFAULT 0`、`name VARCHAR(128)`、`sort_order INT` | 自引用树；根用 0 而非 NULL（见陷阱 7） |
| `biz_paper` | `page_count INT` | 阅读器总页数，避免每次 count |
| `biz_paper_chunk` | `embedding BLOB NULL`、`embedding_model VARCHAR(64)` | 轻量向量检索 |
| `biz_knowledge_item` | `reviewed_by BIGINT`、`reviewed_at DATETIME(3)`、`review_note VARCHAR(500)` | 审核可追溯 |
| `biz_message` | `parent_message_id BIGINT NULL` | 重新生成链路 |
| `biz_task` | `dedup_key VARCHAR(128) NULL` | 幂等：同业务对象不重复入队 |
| 全表 | `created_at/updated_at/created_by/updated_by/version/deleted` | 统一公共字段（日志表除外） |

### 4.2 关系总览

```mermaid
erDiagram
    sys_user ||--o{ biz_project : "拥有"
    sys_user ||--o{ biz_conversation : "发起"
    sys_user ||--o{ biz_task : "提交"
    biz_project ||--o{ biz_project_member : "含成员"
    biz_project ||--o{ biz_file : "含文件"
    biz_project ||--o{ biz_file_folder : "含目录"
    biz_file_folder ||--o{ biz_file_folder : "父子"
    biz_file_folder ||--o{ biz_file : "归属"
    biz_project ||--o{ biz_knowledge_item : "含知识"
    biz_project ||--o{ biz_conversation : "项目会话"
    biz_project ||--o{ biz_task : "项目任务"
    biz_project ||--o{ biz_project_paper : "关联"
    biz_paper ||--o{ biz_project_paper : "被关联"
    biz_file ||--o| biz_paper : "解析为"
    biz_paper ||--o{ biz_paper_page : "含页"
    biz_paper ||--o{ biz_paper_chunk : "含分块"
    biz_paper ||--o{ biz_paper_summary : "含摘要"
    biz_knowledge_item ||--o{ biz_knowledge_source : "含证据"
    biz_paper ||--o{ biz_knowledge_source : "作为来源"
    biz_paper_chunk ||--o{ biz_knowledge_source : "指向分块"
    biz_conversation ||--o{ biz_message : "含消息"
    biz_message ||--o{ biz_citation : "含引用"
    biz_paper ||--o{ biz_citation : "被引用"
    biz_paper_chunk ||--o{ biz_citation : "引用分块"
    biz_agent_run ||--o{ biz_agent_tool_call : "含工具调用"
    biz_conversation ||--o{ biz_agent_run : "触发"
    biz_agent_run ||--o{ biz_message : "产出"
```

### 4.3 关系明细表

| # | 关系 | 基数 | 关联列 | 约束/策略 |
|---|---|---|---|---|
| R1 | user → project | 1:N | `biz_project.user_id` | 归属校验入口；`(user_id, status, deleted)` 索引 |
| R2 | project ↔ user | N:M | `biz_project_member(project_id, user_id)` | 预留；`uk(project_id, user_id, deleted)` |
| R3 | project → file | 1:N | `biz_file.project_id` | 随项目软删除 |
| R3a | project → folder | 1:N | `biz_file_folder.project_id` | 目录不跨项目 |
| R3b | folder → folder | 1:N（自引用） | `biz_file_folder.parent_id`（0=根） | 禁止移动到自身或子孙，防环 |
| R3c | folder → file | 1:N | `biz_file.folder_id`（0=根） | 文件只属一个目录；目录删除需先清空 |
| R4 | project ↔ paper | **N:M** | `biz_project_paper(project_id, paper_id)` | **`uk(project_id, paper_id, deleted)`**；解除关联只删此表 |
| R5 | file → paper | 1:1 | `biz_paper.file_id` | 一个文件解析出一篇文献；`idx(file_id)` |
| R6 | paper → page | 1:N | `biz_paper_page.paper_id` | `uk(paper_id, page_number, deleted)` 保证重解析幂等 |
| R7 | paper → chunk | 1:N | `biz_paper_chunk.paper_id` | `uk(paper_id, chunk_index, deleted)`；`page_number` 用于引用定位 |
| R8 | paper → summary | 1:N | `biz_paper_summary.paper_id` | 按 `summary_type + version` 保留历史，最新一条生效 |
| R9 | project → knowledge | 1:N | `biz_knowledge_item.project_id` | 知识**必属单一项目**，不跨项目共享 |
| R10 | knowledge → source | 1:N | `biz_knowledge_source.knowledge_id` | 证据行只追加 |
| R11 | source → paper/chunk | N:1 | `paper_id`、`chunk_id` | `chunk_id` 可空（用户手写知识时只标 paper） |
| R12 | user/project → conversation | 1:N | `biz_conversation.user_id`、`project_id`（**可空**） | 可空表示跨文献/通用助手 |
| R13 | conversation → message | 1:N | `biz_message.conversation_id` | `idx(conversation_id, created_at)` |
| R14 | message → citation | 1:N | `biz_citation.message_id` | 仅 ASSISTANT 消息有引用 |
| R15 | citation → paper/chunk | N:1 | `paper_id`、`chunk_id`、`page_number` | 三列冗余，用于校验与展示 |
| R16 | agent_run → tool_call | 1:N | `biz_agent_tool_call.agent_run_id` | 只追加 |
| R17 | agent_run → message | 1:N | `biz_message.agent_run_id` | 一次 run 产出一条 assistant 消息 |
| R18 | task → 业务对象 | 多态 | `biz_task.task_type + business_id` | `PARSE`→file、`SUMMARY`→paper、`KNOWLEDGE`→paper、`COMPARE`→paper 集合 |

### 4.4 七个高危关系陷阱（最容易写错的地方）

**陷阱 1｜`biz_paper` 没有 `project_id`，跨项目泄漏风险最高**

- 现象：直接 `select * from biz_paper_chunk where paper_id = ?` 做检索，会把别的项目关联的文献内容返回。
- 根因：paper 是多项目共享实体，`paper_page` / `paper_chunk` / `paper_summary` 都**没有**隔离列。
- 方案：所有检索/读取 SQL 必须存在项目过滤路径：
  ```sql
  FROM biz_paper_chunk c
  JOIN biz_project_paper pp ON pp.paper_id = c.paper_id
                           AND pp.project_id = #{projectId}
                           AND pp.deleted = 0
  WHERE c.paper_id = #{paperId} AND c.deleted = 0
  ```
- 强制手段：`RetrievalMapper` 只暴露带 `projectId` 参数的方法，不提供裸 `selectByPaperId`。切片 9 加一条"用 B 项目 ID 查 A 项目 chunk 必须返回空"的集成测试。

**陷阱 2｜论文被多项目引用时的删除语义**

- 解除关联：只删 `biz_project_paper`（软删），**不删** paper。
- 删文件：`biz_file` 软删 + 对象存储异步清理；若 `paper.file_id` 指向它，paper 必须保留（元数据仍有效），但 PDF 不可读 → 详情接口返回 `fileAvailable=false`。
- 删项目：级联软删 file/paper 关联/knowledge/conversation/task，paper 本体保留。
- 孤立 paper 清理：独立定时任务，条件为"无有效 project_paper 且创建超过 N 天"，物理删除并清理向量。MVP 只记录不自动删。

**陷阱 3｜`conversation.project_id` 可空，导致引用可见性判断失准**

- 引用链是 `citation → message → conversation`，而 conversation 可能不属于任何项目。
- 方案：citation 的可见性只按 `conversation.user_id = currentUser` 判定；若 `conversation.project_id` 非空，**额外**校验项目权限，防止"会话里的项目被移除权限后仍可读旧引用"。

**陷阱 4｜同一文件被重复解析产生重复页与重复分块**

- 根因：任务重试、消息重复投递、用户手动重试三者叠加。
- 方案三层：
  1. `biz_task.dedup_key` 唯一（如 `PARSE:file:{fileId}`），入队前 `INSERT ... ON DUPLICATE KEY UPDATE` 或 Redis `SETNX`；
  2. Worker 处理前检查 `paper.parse_status = 'COMPLETED'` 直接返回；
  3. 落库用"先软删旧 pages/chunks，再批量插入新数据"，同事务内完成，配合唯一索引 `(paper_id, page_number, deleted)`。

**陷阱 5｜`task` 与 `agent_run` 混淆成一个实体**

- PRD 15.5 明确两者不同：`task` 是业务工作（"解析这个 PDF"），`agent_run` 是智能体执行过程。
- 错误做法：解析任务也写 `agent_run`，或 Agent 执行复用 `task` 表。
- 方案：`task` 有 `status/progress/retry_count`，供任务中心展示；`agent_run` 有 `agent_type/stage/tool 调用`，供对话右侧面板展示。二者通过 `business_id`/`conversation_id` 弱关联，不设外键。

**陷阱 6｜"重新生成"被实现成覆盖原消息**

- 现象：覆盖后引用历史丢失，无法对比，违反"保留历史记录"。
- 方案：新消息 `parent_message_id = 旧 assistant message id`，旧消息 `status = 'SUPERSEDED'`；`citation` 挂新消息；前端默认展示最新，可切换查看历史。

**陷阱 7｜文件夹自引用树的三个必踩坑（根节点、同名、移环）**

- **根节点用 `NULL` 会让唯一索引失效**：MySQL 唯一索引中 `NULL` 互不相等，`uk(project_id, parent_id, name)` 在 `parent_id IS NULL` 时无法阻止同项目根目录重名。
  → 强制 `parent_id BIGINT NOT NULL DEFAULT 0`，根用 `0`；唯一索引 `uk_biz_file_folder(project_id, parent_id, name, deleted)` 才能生效。
- **移动形成环**：把 A 移到自己的子目录 B 下，树会断裂且无法遍历。
  → 移动前校验目标不是自身、且不在自身子孙集合内（应用层按 `ancestors` 递归查或限制最大深度）。
- **删目录留下悬空文件**：直接软删目录，`files.folder_id` 指向已删目录，文件在树里"消失"。
  → 只允许删除**空目录**（无有效子目录且无 `deleted=0` 的文件），否则返回 `42200` 并提示"先移动或删除其中内容"。
- 补充：删除项目时，目录与文件在同一事务内一并软删；移动文件只更新 `folder_id`，不改变 `project_id`，**禁止跨项目移动**。

### 4.5 索引与唯一约束（必须落到 DDL）

| 表 | 唯一约束 | 普通索引 |
|---|---|---|
| `sys_user` | `uk_sys_user_email(email, deleted)` | — |
| `biz_project` | — | `idx_biz_project_user_status(user_id, status, deleted)` |
| `biz_project_member` | `uk_biz_project_member(project_id, user_id, deleted)` | `idx(project_id, role)` |
| `biz_file` | — | `idx_biz_file_project_status(project_id, process_status, deleted)`、`idx_biz_file_folder(folder_id)`、`idx(checksum)` |
| `biz_file_folder` | **`uk_biz_file_folder(project_id, parent_id, name, deleted)`** | `idx_biz_file_folder_parent(project_id, parent_id, sort_order)` |
| `biz_paper` | — | `idx_biz_paper_file(file_id)`、`idx(title(191))`、`idx(doi)` |
| `biz_project_paper` | **`uk_biz_project_paper(project_id, paper_id, deleted)`** | `idx(project_id, reading_status, created_at)` |
| `biz_paper_page` | `uk_biz_paper_page(paper_id, page_number, deleted)` | — |
| `biz_paper_chunk` | `uk_biz_paper_chunk(paper_id, chunk_index, deleted)` | `idx(paper_id, page_number)`；`FULLTEXT(chunk_text) WITH PARSER ngram` |
| `biz_paper_summary` | `uk_biz_paper_summary(paper_id, summary_type, version, deleted)` | `idx(paper_id, created_at)` |
| `biz_knowledge_item` | — | `idx_biz_knowledge_item(project_id, review_status, knowledge_type, deleted)` |
| `biz_knowledge_source` | — | `idx(knowledge_id, paper_id)`、`idx(chunk_id)` |
| `biz_conversation` | — | `idx_biz_conversation(user_id, project_id, updated_at)` |
| `biz_message` | — | `idx_biz_message(conversation_id, created_at)`、`idx(agent_run_id)` |
| `biz_citation` | — | `idx_biz_citation(message_id, paper_id)`、`idx(chunk_id)` |
| `biz_agent_run` | — | `idx_biz_agent_run(project_id, status, created_at)`、`idx(conversation_id)` |
| `biz_task` | `uk_biz_task_dedup(dedup_key, deleted)` | `idx_biz_task(user_id, status, created_at)`、`idx(project_id, task_type)` |
| `sys_operation_log` | — | `idx(target_type, target_id, created_at)`、`idx(actor_id, created_at)`、`idx(trace_id)` |

### 4.6 软删除、时间与迁移纪律

- 软删除：全库 `deleted BIGINT NOT NULL DEFAULT 0`，删除时写本行 `id`；所有唯一索引都带 `deleted`。
- 时间：`DATETIME(3)`，存 UTC；JDBC `serverTimezone=UTC`；API 返回 ISO-8601 带偏移。
- 公共字段由 `MetaObjectHandler` 自动填充，`createBy` 取不到用户时兜底 `system`。
- Flyway 只前向修复，不写 down；已执行脚本永不修改。
- seed 只在 dev/test 生效，账号密码统一 BCrypt 哈希，数据全部虚构。

### 4.7 建表顺序（依赖拓扑，V1 脚本内按此顺序）

```
sys_user → sys_operation_log
biz_project → biz_project_member → biz_file_folder → biz_file
biz_paper → biz_project_paper → biz_paper_page → biz_paper_chunk → biz_paper_summary
biz_knowledge_item → biz_knowledge_source
biz_conversation → biz_message → biz_citation
biz_agent_run → biz_agent_tool_call → biz_task
```

---

## 5. 编码难点与解法

| # | 难点 | 表现 | 解法 |
|---|---|---|---|
| 1 | **Boot 4 生态断档** | 网上示例是 Boot 3；Jackson 3 包名变 `tools.jackson`；Security 7 配置链变化 | 切片 0 先做"最小启动验证"；`JsonUtils` 统一封装序列化，业务代码不直接 import Jackson；版本冲突则降到 Boot 4.0.x |
| 2 | **项目隔离穿透到 SQL** | 任一 Mapper 漏 `project_id` 即泄漏 | 领域层 `ProjectAccessGuard.assertAccess(userId, projectId)` 前置；检索类 Mapper 方法签名强制带 `projectId`；集成测试覆盖越权 |
| 3 | **异步链路一致性** | 上传成功但任务丢失；任务重复消费 | "先落库再投递" + `dedup_key` + Worker 幂等 + Outbox 兜底扫描（`status=PENDING` 且超时未消费则重投） |
| 4 | **解析流水线顺序与失败点** | 页码错位、chunk 跨章节、元数据为空 | 固定六步：文本提取 → 页映射 → 元数据 → 章节识别 → 结构感知切分（400–800 token，重叠 50–100）→ 落库；每步可单独失败并记录 `step` 到 `error_message` |
| 5 | **页码语义二义性** | 引用跳转定位到错页 | 契约硬定义：`pageNumber` = **PDF 物理页序号（1 起）**；期刊页码另存 `printed_page_label`（可选）；PDF.js `scrollIntoView(pageNumber)` 直接用该值 |
| 6 | **SSE 断线恢复** | 断网后回答丢失或重复 | 内容增量落库 + Redis 缓冲最近 N 条事件；重连先查 run 状态；客户端按 `messageId + offset` 去重 |
| 7 | **SSE 鉴权** | `EventSource` 不能带 header | 前端 `fetch` + `ReadableStream` 解析；后端不把 token 放 URL（防日志泄漏） |
| 8 | **引用必须可验证** | 模型编造页码/原文 | CitationService 五条校验：paper 权限 → chunk 存在 → pageNumber 在范围 → `evidence_text` 是 `chunk_text` 子串 → 与结论相关度阈值；不通过则丢弃该引用，不展示 |
| 9 | **JSON 字段映射** | `keywords/authors/tags/content/input_data` 读写为空 | `@TableName(autoResultMap = true)` + `JacksonTypeHandler`；Boot 4 下注意 Jackson 3 的 TypeHandler 包路径 |
| 10 | **PDF.js + Vite** | worker 404、跨域、大文件卡顿 | worker 走 `?url` 引入或复制到 `public/`；按需渲染当前页 ±1；文档 ≤50MB |
| 11 | **模型输出不可控** | 非法 JSON、幻觉字段、超时 | Prompt 固定 JSON Schema + `temperature=0.2` + 解析失败重试一次 + 仍失败则降级为"纯文本摘要 + 标记解析失败"；所有模型调用有超时与熔断计数 |
| 12 | **删除的级联边界** | 删文件后文献打不开、删项目后存储泄漏 | 删除策略表（见 4.4 陷阱 2）；对象存储清理走异步任务并记录失败重试 |
| 13 | **前端状态跨页恢复** | 刷新后丢失当前项目/会话 | `ProjectStore` 持久化 `lastProjectId`；路由 meta 声明 `requiresProject`；进入 `/projects/:id/*` 先校验再渲染 |
| 14 | **视图膨胀** | PDF 阅读器/对话页动辄 1500 行 | 单文件 >600 行必须拆子组件或抽 composable（`usePdfViewer`、`useSseRun`、`useCitationJump`） |

---

## 6. 纵向切片计划

> 每个切片同时交付后端与前端，**跑通再开下一个**。每片收尾按 Gate 汇报：做了什么 / 证据 / 待确认。
> 切片 0–2 对应急需的"能登录能建项目"，3–5 打通"能上传能读"，6–9 打通"能分析能问答"，10 收口。

### 切片 0：基线与骨架（Gate 0）

**后端**
- Maven 工程 + Boot 4.1.x + Java 17 + 四份 profile
- `Result<T>`、`PageResult<T>`、`ResultCode` 枚举、`GlobalExceptionHandler`、`TraceIdFilter`、`@WebLog`
- MyBatis-Plus boot4 starter + 分页插件（`DbType.MYSQL`）+ `MetaObjectHandler`
- Redis 序列化配置（`GenericJackson2JsonRedisSerializer`）
- Flyway `V1__schema.sql`：19 张表按 4.7 顺序建好并可在空库重放
- `db/seed/seed_dev.sql`：1 个 admin、1 个演示用户、1 个项目
- SpringDoc OpenAPI + Bearer 安全方案
- `StorageService` / `LocalFileStorage`、`TaskDispatcher` / `RedisStreamTaskDispatcher` 空实现

**前端**
- Vite + Vue3 + TS + Element Plus + Pinia + Router 骨架
- `request/http.ts` 唯一入口（注入 token、拆 `ApiError{code,status,traceId}`、统一 401）
- `styles/tokens.css` 设计变量；`MainLayout` / `AuthLayout` / `ProjectLayout`
- Mock 层：与真实契约同构，`VITE_USE_MOCK=true` 生效
- 空页面占位 + 加载/空/错三态组件

**Gate 0**
- `mvn -q clean package` 通过；`npm run build` 通过（tsc 无错）
- 两端启动成功；`GET /actuator/health` = UP
- Flyway 在空库重放成功，19 张表齐全
- 前端打开 `/dashboard` 无 console error
- **Boot 4.1.x + MP boot4 starter 真实查询验证通过**（失败则按 2.1 的回退触发条件定版 4.0.x）
- `ModelClient` / `EmbeddingClient` 两个接口可注入，`MODEL_PROVIDER=mock` 启动成功
- 拿到 Key 后补跑 `scripts/check-bailian.ps1`，输出可用 Base URL + chat 可达 + embedding 实际 1024 维（不阻塞本片其余验收）

### 切片 1：认证闭环

**后端**：`POST /auth/register`、`/auth/login`、`/auth/refresh`、`/auth/logout`、`GET /users/me`；BCrypt；JWT 签发/解析；Redis 黑名单与 refresh 轮换；`JwtAuthFilter`；`AuthenticationEntryPoint` 返回 JSON 401。
**前端**：登录页、注册页、`UserStore`、路由守卫、401 自动回登录、按角色落地页。
**Gate**
- 未登录访问 `/api/v1/projects` → JSON `40100`，不是 HTML
- 登录 → 带 token 访问成功 → 登出后同一 token 立即失效
- refresh 过期 → 401 → 前端清状态跳登录（只跳一次）
- 前端刷新页面仍保持登录（refresh 续期）

### 切片 2：项目管理与 Dashboard

**后端**：项目 CRUD（`POST/GET/PUT/DELETE /projects`）、`GET /projects/{id}/overview`、归档（status 流转）、删除二次确认后的级联软删；Dashboard 聚合接口。
**前端**：项目列表（搜索/筛选/分页）、创建/编辑/删除弹窗、`ProjectLayout` + 6 个二级导航占位、项目概览页、Dashboard 计数与最近列表。
**Gate**
- 分页正确（总数、边界页）；空数据与错误态可复现
- 删除必须二次确认；删除后关联列表不再出现，`deleted=id` 可查
- 越权访问他人项目 → `40300`
- 乐观锁冲突返回 `40901` 且前端提示刷新

### 切片 3：文件上传与任务中心

**后端**：`POST /projects/{id}/files`（魔数校验、大小限制、checksum、`folderId` 可选）、`GET /projects/{id}/files`（按 `folderId` 过滤）、`GET /files/{id}`、下载、删除、`POST /files/{id}/retry`；**文件夹**：`GET /projects/{id}/folders`（一次返回全量扁平列表，前端组树）、`POST/PUT/DELETE /folders/{id}`、`POST /files/{id}/move`；`biz_task` 生命周期；Redis Stream 投递与消费；任务列表/详情/重试/取消接口。
**前端**：上传弹窗（进度条、多选、类型校验、目标目录）、文件列表（状态徽章、失败原因、重试）、**左侧文件夹树**（新建/重命名/删除/拖拽移动，删除空校验提示）、任务中心（全部/运行中/完成/失败）、任务详情抽屉（进度、日志）。
**Gate**
- 上传 50MB 内 PDF 成功落库 + 文件落盘；超限/非 PDF 被拒且提示明确
- 状态按 `UPLOADING → UPLOADED → PROCESSING → COMPLETED/FAILED` 流转可见
- 重复点击上传不产生重复 file 记录（幂等/防抖）
- 失败任务可重试，重试次数达上限后按钮禁用
- 未授权用户下载他人文件 → `40300`
- 目录：同项目同父下重名返回 `40900`（根目录同样生效）；删除非空目录返回 `42200`
- 目录：把 A 移到自身子目录被拒；跨项目移动被拒
- 目录：切到某目录只显示该目录文件；根目录显示 `folder_id=0` 的文件
- 删除项目后目录树与文件均不可见（同一事务软删）

### 切片 4：PDF 解析流水线与阅读器

**后端**：`PdfBoxExtractor`（文本 + 物理页码）、`MetadataExtractor`（标题/作者/年份/DOI 启发式 + 人工修正入口）、`ChunkSplitter`（章节感知 + 重叠）、落库（pages/chunks/summary 占位）、`paper.parse_status` 与 `file.process_status` 同步；`GET /papers/{id}`、`GET /papers/{id}/pages/{page}`。
**前端**：`PDFViewer`（左侧目录 / 中间 PDF / 右侧 AI 面板三栏）、`PDFToolbar`（翻页/缩放/跳页/搜索）、`PDFOutline`、选中文本浮动工具条（解释/总结/翻译/保存为知识 —— 暂只做 UI 与占位调用）。
**Gate**
- 有文本层 PDF 解析成功，`page_count` 与实际页数一致
- 引用页码跳转定位准确（人工抽检 3 篇）
- 重复解析不产生重复 page/chunk（唯一索引生效）
- 无文本层 PDF → `FAILED`，原因明确写"需要 OCR（MVP 不支持）"
- 阅读器三栏在 1440px / 1920px 下不塌陷

### 切片 5：文献中心

**后端**：项目文献列表/关联/解除关联、文献详情/编辑、`GET /papers/{id}/summary`、阅读状态与标签、收藏；全局文献列表（跨项目聚合，按权限过滤）。
**前端**：`PaperTable`/`PaperCard`、文献详情页、元数据编辑表单、项目关联选择器、阅读状态与标签、`/literature` 全局列表、`/literature/:paperId/read` 复用阅读器。
**Gate**
- 同一文献可关联到两个项目，解除一个不影响另一个
- 同一项目重复关联返回 `40900`
- 元数据人工修正后重新进入摘要生成可覆盖（版本递增）
- 全局文献页只能看到自己有权限的文献

### 切片 6：模型适配与文献智能分析

**后端**：`ModelClient`（OpenAI 兼容，超时/重试/熔断/`mock` 实现）、`EmbeddingClient`、Prompt 模板外置（`resources/prompts`）、`POST /papers/{id}/analysis`（异步任务）、`GET /papers/{id}/analysis`、`POST /papers/compare`（≥2 篇）、结构化 JSON Schema 校验与降级、`paper_summary` 版本管理。
**前端**：文献详情"AI 分析"按钮与进度、`PaperSummaryPanel`（九个结构化字段 + 证据角标）、多文献比较页（维度表格 + 证据列）、"无法确认"标记的视觉区分。
**Gate**
- 关闭网络/密钥时 `MODEL_PROVIDER=mock` 仍可完整走通（演示不受网络影响）
- 摘要九字段齐全，每个字段尽量带 `source_refs`（页码 + 片段）
- 模型返回非法 JSON 时：重试一次 → 失败则标记 `PARTIAL` 并展示可读错误
- 比较接口选 1 篇返回 `42200`；含未解析文献时明确排除并在响应中列出
- 分析任务在任务中心可见、可重试

### 切片 7：知识库与审核

**后端**：`KnowledgeAgent` 提取候选知识（任务驱动，`review_status=PENDING`）、知识 CRUD、`approve/reject`、`GET /knowledge/{id}/sources`、按项目/类型/状态筛选、审核留痕。
**前端**：项目知识库页（搜索 + 类型/状态筛选）、知识详情（内容 + 来源列表 + 原文定位）、审核面板（确认/驳回/编辑）、`/knowledge` 全局页、待审核 tab。
**Gate**
- AI 提取的知识默认 `PENDING`，且**不出现在检索结果中**
- 确认后 `APPROVED`，立即进入检索范围（同一问题前后对比可见）
- 驳回需填原因，记录 `reviewed_by/reviewed_at`
- 来源证据可跳转到阅读器对应页码并高亮
- 手工创建知识允许无 `chunk_id`（只挂 paper）

### 切片 8：RAG 检索

**后端**：`Embedding` 批量生成任务（分块后触发）、`VectorStore`（DB 内 BLOB + 余弦）、`KeywordStore`（FULLTEXT ngram + LIKE 兜底）、双路召回 → 合并去重 → 简单重排（`0.6*向量 + 0.4*关键词` + 章节权重）→ 上下文构建（token 预算裁剪）、`GET /projects/{id}/retrieval/preview`（调试用）。
**前端**：检索调试面板（仅 dev 可见）、知识库页"检索测试"入口。
**Gate**
- 用 A 项目 ID 检索不到 B 项目 chunk（关键安全测试）
- 已 `PENDING` 的知识不参与召回，`APPROVED` 的参与
- 单次检索返回 ≤ N 条，每条带 `paperId/chunkId/pageNumber/score`
- 无 Embedding 时自动降级为纯关键词，不报 500
- 检索 P95 在演示数据量下可接受（记录基线值）

### 切片 9：AI 对话、Agent 与引用

**后端**：会话 CRUD、消息发送（立即返回 `runId`）、`Orchestrator`（意图识别：问答/文献分析/比较/知识提取）、`ToolRegistry` 10 个工具、`AgentRun` 生命周期与 `agent_tool_call` 落库、SSE 推送、`CitationService` 校验、`regenerate`、`save-knowledge`、`GET /agent/runs/{id}`。
**前端**：`/assistant` 三栏（会话列表 / 对话区 / 引用与 Agent 面板）、流式渲染、停止生成、重新生成、复制、保存为知识、引用点击跳 PDF、Agent 阶段与工具名称展示、断线重连恢复。
**Gate**
- 提问 → 流式返回 → 引用展示 → 点引用跳到 PDF 对应页
- 引用必须通过五条校验；编造引用被丢弃且不展示
- 无证据时回答明确说明"项目资料不足"，不编造
- 停止生成后 run 状态为 `CANCELLED`，已生成内容保留
- 刷新/断网重连后能恢复当前 run 的内容与状态
- 工具调用明细可在右侧面板看到（只有名称与耗时，无思维链）
- 跨项目越权提问 → `40300`；`WAITING_USER_CONFIRMATION` 场景写操作需确认

### 切片 10：设置、收口与验收

**后端**：`/settings/*` 相关接口（资料、改密、模型参数只读展示、数据导出占位）、任务清理、审计日志查询（ADMIN）、限流、i18n 错误文案、Swagger 生产关闭、健康检查。
**前端**：设置四页、Dashboard 真实数据、全局错误边界、加载骨架、空态插画、响应式收口、E2E（登录→建项目→上传→阅读→分析→审核→问答→引用）。
**Gate**
- PRD 13 章验收项逐条通过（见第 8 章）
- 三角色核心路径 E2E 通过，0 console error
- `npm run build` + 后端打包产物可启动
- 演示账号与演示数据脱敏；prod profile 不加载 seed、不暴露 Swagger
- 审计日志能按用户/资源/时间查询

---

## 7. 风险登记与降级预案

| 风险 | 影响 | 概率 | 预案 |
|---|---|---|---|
| Boot 4.1 与 MP boot4 starter / 三方库不兼容 | 全部返工 | 中 | 已定档 4.1.x；切片 0 首项验证；触发回退条件时只改 `parent.version` 到 4.0.x（业务代码零改动），不回 3.5 |
| Jackson 3 迁移导致 JSON 字段/序列化异常 | 数据错乱 | 中高 | 统一 `JsonUtils` 封装；禁止业务代码直接依赖 Jackson 注解 |
| LLM 服务不稳定、额度不足或 Key 缺失 | AI 链路不可用 | 高 | `MODEL_PROVIDER=mock` 降级（当前默认）；调用失败重试 1 次 + 熔断；UI 明确提示 |
| Embedding 维度被误改导致向量失效 | RAG 结果全错 | 中 | 维度锁定 1024；入库前校验维度；`embedding_model` 落库便于识别与重建 |
| 向量暴力检索性能不足 | 问答变慢 | 中 | 限制演示数据量；按项目懒加载 + 本地缓存；超阈值切 Qdrant（接口已隔离） |
| PDF 无文本层比例高 | 解析成功率不达标 | 中 | 明确失败原因并支持人工上传可复制版；OCR 列入 V1.5 |
| 2 人并行产生契约漂移 | 联调返工 | 高 | 契约冻结在 `docs/`；每片合并前核对 OpenAPI；前端 Mock 与真实同构 |
| 范围蔓延（把知识图谱/小组提前做） | 主线延期 | 高 | 以 PRD 13 章为唯一验收口径，新增需求必须显式登记并改本计划 |
| 演示环境网络受限 | 现场演示失败 | 中 | 预置 mock 模式 + 预置解析好的演示项目 + 离线视频兜底 |

---

## 8. MVP 验收标准映射（PRD 13 章）

| PRD 验收项 | 覆盖切片 | 验证方式 |
|---|---|---|
| 注册、登录、退出 | 1 | E2E + 接口测试 |
| 创建/编辑/归档/删除项目 | 2 | E2E |
| 未授权不能访问项目资料 | 2/3/4/5 | 越权集成测试（必过） |
| 上传 PDF 并保存元数据 | 3 | 接口测试 |
| 查看处理状态与失败原因 | 3 | 手工 + E2E |
| 失败任务可重试 | 3 | 接口测试 |
| PDF 正常显示、页码与文本对应 | 4 | 人工抽检 3 篇 |
| 生成结构化摘要、提取方法/结果/局限 | 6 | 样例文献对照 |
| 分析结果关联证据、无法确认明确标记 | 6 | 评审 |
| AI 生成候选知识、默认待审核 | 7 | 接口测试 |
| 用户可确认/驳回、知识可追溯来源 | 7 | E2E |
| 已确认知识可检索 | 8 | 前后对比检索 |
| 创建会话、发送问题、检索项目资料 | 9 | E2E |
| 流式回答、展示有效引用、引用定位原文 | 9 | E2E |
| 无证据时明确说明资料不足 | 9 | 构造空项目提问 |
| Agent 识别任务类型、只调授权工具 | 9 | `agent_tool_call` 记录核对 |
| 记录执行状态与工具调用、失败记录原因 | 9 | 任务/运行详情 |
| 重要写操作需确认、不得绕过项目权限 | 9 | 越权用例 |

质量指标（PRD 13.7）在切片 10 用固定样本集统计并记录基线：PDF 解析成功率、元数据准确率、引用有效率、权限隔离通过率、任务可追踪率、重试成功率。

---

## 9. 后续版本预留（不在 MVP 执行）

### 9.1 知识图谱演进点

在 `biz_knowledge_item` 之上增量扩展，不推翻：

- `biz_knowledge_relation(id, project_id, source_knowledge_id, target_knowledge_id, relation_type, weight, status, created_by)`；
- `biz_knowledge_item` 增加 `node_type`、`graph_visible`；
- 版本与审核沿用现有 `review_status` 机制；
- 图谱可视化在 `/knowledge/graph` 新增页面，复用现有知识数据。

### 9.2 其他后续

多版本文献（`biz_paper_version`）、科研小组（`biz_group` + 成员/公告/讨论）、资源定向分享（`biz_share` + 有效期）、报告导出（PDF/DOCX/MD）、通知中心、AI 额度、OCR。

---

## 10. 执行前置清单（开工前确认）

**已确认（2026-12）**

- [x] D4 版本定档：**Spring Boot 4.1.x** + Java 17 + `mybatis-plus-spring-boot4-starter`
- [x] 模型供应商：**阿里云百炼** —— LLM `deepseek-v4.1-flash`，Embedding `text-embedding-v4`（1024 维），一个 Key 一个 base_url
- [x] 密钥现状：暂无，切片 0–5 不受影响，切片 6 起先交付 `MODEL_PROVIDER=mock`
- [x] 文件夹管理：**纳入主线**，随切片 3 交付；`biz_file_folder` + `files.folder_id`，多级树，仅允许删空目录

**仍待确认**

- [ ] 百炼 API Key 与业务空间 ID —— **已决定延后到切片 0 一并验证**；届时填入 `.env.local` 后运行 `scripts/check-bailian.ps1`，仅改配置不改代码
- [ ] 演示数据来源：准备 3–5 篇可公开使用的 PDF（含中英文各一篇、含一篇无文本层用于失败演示）
- [ ] 部署与演示环境：本机演示 / 服务器演示 / 是否需公网访问
- [ ] 2 人分工方式：按切片串行（一人后端一人前端）或按模块并行（需先冻结契约）

---

## 附录 A：切片 0 执行记录

### A.1 实际版本（2026-12 实测解析）

| 组件 | 计划 | 实际 | 说明 |
|---|---|---|---|
| Spring Boot | 4.1.x | **4.1.3** | 4.1 线最新补丁 |
| MyBatis-Plus | 3.5.18.x | **3.5.19** | 使用 `mybatis-plus-spring-boot4-starter` |
| springdoc | 未指定 | **3.2.1** | 唯一支持 Boot 4 的 3.x 线 |
| JDK | 17 | 17.0.20.1 | — |
| Vite | — | 7.3.8 | 前端构建实际版本 |

### A.2 实施中发现的事实（会影响后续切片）

1. **`spring-boot-starter-aop` 在 Boot 4 GA 已移除**（Maven Central 仅到 `4.0.0-M2`）。改为直接依赖 `spring-aspects` + `aspectjweaver`，`@WebLog` 切面正常工作。
2. **MyBatis-Plus 逻辑删除开关不可用**：`deleted = 本行 id` 无法用常量表达，已关闭全局逻辑删除，所有查询显式带 `deleted = 0`。后续新增 Mapper 必须遵守此约定，否则会读到已删数据。
3. **PowerShell 5.1 按 GBK 读取无 BOM 脚本**，含中文的 `.ps1` 必须保存为 UTF-8 with BOM，否则中文破坏引号导致解析失败。
4. **后台进程约束**：用 `Start-Process` 启动的服务会随父 shell 退出被回收，需要常驻的服务必须用后台任务方式启动。
5. 前端 Element Plus 整包引入导致主 chunk 约 1MB（gzip 348KB）。不影响 Gate 0，列入切片 10 的分包优化项。
6. **Boot 4 把自动配置拆成独立模块**：只加 `flyway-core` 不会触发迁移且不报错，必须用 `spring-boot-starter-flyway`（对应模块 `spring-boot-flyway`）。同理引入其他能力时要确认是否有独立 starter。
7. **Spring Data Redis 4 的 `GenericJackson2JsonRedisSerializer` 仍编译于 Jackson 2**，Boot 4 运行期会抛 `NoClassDefFoundError: com/fasterxml/jackson/databind/jsontype/TypeResolverBuilder`。已移除自定义 `RedisConfig`，改用自动配置的 `StringRedisTemplate`；将来需要对象缓存时用 Jackson 3 版 `GenericJacksonJsonRedisSerializer`（构造需注入 `tools.jackson.databind.ObjectMapper`）。

### A.3 Gate 0 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 后端 `mvn package` 通过 | 已完成 | `BUILD SUCCESS`，产物 52MB jar |
| 前端类型检查 + 构建通过 | 已完成 | `vue-tsc --noEmit` 0 error；`built in 16.85s` |
| 前端 `/dashboard` 渲染无错误 | 已完成 | 标题、7 项主导航、Mock 统计（项目 3/文献 18/知识 42）、无控制台报错 |
| Flyway 空库重放 19 张表 | 已完成 | `biz_tables=19`，`flyway_schema_history` V1 success=1 |
| 两端启动 + `/actuator/health` UP | 已完成 | `health=UP`；Tomcat 11.0.27 / 8080 |
| MyBatis-Plus 真实查询 | 已完成 | `/api/v1/system/ping` 返回 `code=200, tableCount=20, taskCount=0, traceId` |
| 演示数据初始化 | 已完成 | `sys_user` 2 条（ADMIN/USER），`biz_project` 1 条 ACTIVE |

---

## 附录 B：切片 1（认证闭环）执行记录

### B.1 实施要点

- 后端：`/api/v1/auth/{register,login,refresh,logout}` + `/api/v1/users/me`；BCrypt 散列；JWT HS256（30 分钟）；刷新令牌存 Redis 并一次性轮换（7 天）；登出把访问令牌 `jti` 写入 Redis 黑名单，TTL 等于剩余有效期。
- 安全配置：Spring Security 7 无状态链，`RestAuthEntryPoint` / `RestAccessDeniedHandler` 返回统一 JSON（过滤器链异常不走 `@RestControllerAdvice`）。
- 前端：登录/注册页、`session` store、路由守卫、顶栏用户菜单；真实后端联调已通过（关闭 Mock）。

### B.2 新发现的事实

1. **`@MapperScan("com.researchos.**.mapper")` 只匹配 `*.mapper` 子包**：Mapper 放在模块根包（如 `com.researchos.user.SysUserMapper`）不会被注册，启动报 `No qualifying bean`。约定：所有 Mapper 必须位于 `<module>.mapper`。
2. **jjwt 0.13 使用 `jjwt-gson`**，避免把 Jackson 2 带进 Boot 4 的 Jackson 3 环境。
3. **`JWT_SECRET` 必须 ≥32 字节**，在 `AuthProperties` 的 `@PostConstruct` 启动期校验，避免弱密钥上线。
4. **打包时旧 jar 被运行中的进程占用**：`mvn package` 会卡在 repackage。重启流程必须先停服务再打包。
5. 前端 `dashboard/summary` 路径缺 `/v1` 已修正，Mock 路由同步；该接口本身属切片 2，真实模式下仪表盘当前显示错误态属预期。

### B.3 Gate 1 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 未登录访问受保护资源返回 JSON 401 | 已完成 | `status=401, code=40100`（非 HTML） |
| 登录 → 带 token 访问成功 | 已完成 | 登录 200，`/users/me` 200，`role=USER` |
| 登出后同一 token 立即失效 | 已完成 | 登出后 `/users/me` → 401 / 40100 |
| 刷新令牌轮换且旧令牌失效 | 已完成 | 刷新返回新令牌，旧令牌复用 → 401 |
| 参数校验与错误码 | 已完成 | 非法注册 → 400 / 40001；错误密码 → 401 / 40101 |
| 前端真实登录并跳转 | 已完成 | 浏览器实测：登录后进入 `/dashboard`，顶栏显示「演示用户 普通用户」，无 console 报错 |
| 刷新页面保持登录 | 待人工确认 | 令牌存 sessionStorage，`restore()` 逻辑就绪 |

---

## 附录 C：切片 2（项目与仪表盘）执行记录

### C.1 实施要点

- 后端：`/api/v1/projects` 五件套（分页列表 / 详情 / 创建 / 更新 / 删除）+ `/projects/{id}/overview` + `/api/v1/dashboard/summary`。
- 项目守卫 `ProjectAccessGuard` 统一判权：ADMIN 可跨项目只读，普通用户仅限本人项目，越权 `40300`。
- 删除为**事务内级联软删除**：知识来源 → 知识 → 文件 → 文件夹 → 文献关联 → 会话 → 任务，最后写 `deleted = 项目 id`；文献本体不删（可被其他项目共享）。
- 更新带 `@Version` 乐观锁，冲突返回 `40901`。
- 仪表盘计数全部经项目归属过滤，避免跨用户泄漏。

### C.2 新发现的事实

1. **MyBatis-Plus 的 `@Version` 不会在 insert 时赋值**：数据库 `DEFAULT 0` 生效但内存实体仍为 null，导致创建响应 `version=null`、后续更新被 `@NotNull` 拦成 400。修复方式：插入后回读再返回。
2. MyBatis `StdOutImpl` 日志把 `TEXT` 列显示为 `<<BLOB>>`，是日志渲染问题，接口实际返回正常字符串；排查时不要据此误判字段类型。
3. Spring Security 在没有 `UserDetailsService` 时会在启动日志打印随机密码并注册内存用户（`inMemoryUserDetailsManager`）。不影响自定义 JWT 链，但日志有误导性，列为后续清理项（排除对应自动配置）。

### C.3 Gate 2 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 分页正确 | 已完成 | `pageSize=1` 时 `records=1, total=1` |
| 创建 / 详情 / 更新 / 归档 | 已完成 | 创建 `version=0` → 更新 `version=1` → `status=ARCHIVED` |
| 乐观锁冲突 | 已完成 | 过期版本 → `409` + `40901` |
| 越权拒绝 | 已完成 | 他人项目读取/删除均 `403` + `40300` |
| 列表按用户隔离 | 已完成 | 他人列表命中 0 条 |
| 删除与级联 | 已完成 | 删除后详情 `404/40400`、列表不再出现；库内 `deleted` 等于行 id |
| 仪表盘真实数据 | 已完成 | 浏览器实测计数与库内一致，无 console error |
| 前端项目闭环 | 已完成 | 浏览器实测：新建 → 编辑改名 → 删除（含二次确认）全部通过 |

---

## 附录 D：切片 3（文件 / 文件夹 / 任务）执行记录

### D.1 实施要点

- 上传链路：归属校验 → 目录校验 → 大小与魔数校验（读 `%PDF-`，不信任扩展名）→ SHA-256 → **同项目同内容去重** → 落库 → 落盘 → 建解析任务。
- 文件状态机：`UPLOADING → UPLOADED → PROCESSING → COMPLETED / FAILED`；任务状态机：`PENDING → RUNNING → COMPLETED / FAILED / CANCELLED`。
- 文件夹：单表自引用，`parentId=0` 为根；同父重名 `40900`；删除仅限空目录 `42200`；移动校验环（回溯祖先）。
- 任务执行：PDFBox 探测页数，损坏 PDF 真实失败并可重试（`maxRetry=3`）。

### D.2 与计划的偏离（已确认合理）

1. **任务传输层改为数据库轮询，移除 Redis Stream**。`biz_task` 本就是唯一事实源，Worker 每 1.5s 用 `UPDATE ... WHERE status='PENDING'` 条件领取，天然防重复执行，少一个中间件故障点。`TaskDispatcher` 与 `RedisStreamTaskDispatcher` 已删除，未留死代码。
2. **切片 3 即接入 PDFBox 做真实页数探测**，而非占位成功。原因：Gate 要求「失败可重试」，没有真实失败源就只能造假。文本提取 / 分块 / 章节识别仍留给切片 4。

### D.3 新发现的事实

1. **上传超限返回 `42200`（规则校验），非 PDF 返回 `40000`（参数非法）**。两者语义不同：前者是「文件太大」这类业务规则，后者是「类型不对」这类入参问题。前端需按 code 分支处理。
2. **PowerShell 的 `New-Object ByteArrayContent($bytes)` 会把 byte[] 拆成多个参数**，报「找不到重载」。改用 `StreamContent` 包 `FileStream`，顺带避免整包读入内存。
3. **`javac` 在中文 Windows 下默认按 GBK 读源码**，含中文注释会编译失败，必须显式 `-encoding UTF-8`。
4. **`$PID` 是 PowerShell 只读变量**，循环里写 `foreach ($pid in ...)` 会直接报错。
5. 测试夹具用 PDFBox 现场生成（3 页合法 PDF + 截断损坏 PDF），**未读取任何用户个人文件**；夹具目录已加入 `.gitignore`。

### D.4 Gate 3 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 上传 PDF 成功落库 + 落盘 | 已完成 | `fileId` + `taskId` 返回，状态 `UPLOADED` |
| 解析完成且页数正确 | 已完成 | `COMPLETED`，`pageCount=3` |
| 非 PDF 被拒 | 已完成 | `400` + `40000` |
| 大小超限被拒 | 已完成 | `422` + `42200`（multipart 上限 + 显式校验双保险） |
| 重复上传不产生重复记录 | 已完成 | `duplicated=true` 且 `fileId` 不变 |
| 失败任务可重试、达上限禁用 | 已完成 | 损坏 PDF → `FAILED`；重试 `retryCount=1`；`maxRetry=3` |
| 未授权下载被拒 | 已完成 | 无令牌 `401`，他人 `403` + `40300` |
| 目录同父重名 | 已完成 | `409` + `40900` |
| 删除非空目录被拒 | 已完成 | `422` + `42200` |
| 移入自身子目录被拒 | 已完成 | `422` + `42200` |
| 目录过滤正确 | 已完成 | 根目录 2 条、目标目录 1 条 |
| 删除项目后文件不可达 | 已完成 | 项目删除后读取文件 `404` |
| 前端资料页与任务中心 | 已完成 | 浏览器实测：目录树渲染、新建目录成功、任务中心可打开、无 console error |

---

## 附录 E：切片 4（PDF 解析与阅读器）执行记录

### E.1 实施要点

- 解析流水线：`文本抽取 → 页映射 → 元数据 → 章节识别 → 结构感知分块 → 落库 → 建立项目关联`，一次解析完成后 `file.process_status=COMPLETED`、`paper.parse_status=COMPLETED`。
- 分块参数：目标 600 字符、最小 40 字符、块间重叠 80 字符；**不在页间重叠**，保证每个 chunk 的 `pageNumber` 精确可用于引用跳转。
- 页码语义统一为 PDF 物理页（1 起），阅读器与引用共用同一序号，不做期刊页码换算。
- 元数据启发式：PDF Info（标题/作者/创建年份）→ DOI 正则 → 关键词/摘要定位；标题取不到时回退文件名，并记录 `metadata_source`。
- 新增 `POST /files/{id}/reparse`（PRD 3.3 要求），其任务 `dedup_key` 置空以绕开唯一约束，用于验证重复解析幂等。
- 阅读器：PDF.js 三栏（目录 / 画布 + 工具栏 / AI 面板占位），文本层支持选中，卸载时销毁文档与渲染任务。

### E.2 新发现的事实

1. **批量并行写文件会静默丢弃**：一次写 5 个文件时 `PaperController`、`PdfParsePipeline`、`PaperPageResponse` 实际未落盘，但工具均返回成功。表现是编译「找不到符号」+ 接口 404。**结论：批量写后必须列目录核对**；本次通过 `/v3/api-docs` 发现 `papers` 路由完全未注册才定位。
2. **`deleted = 项目id` 不能用于可重复重解析的子表**：`(paper_id, page_number, deleted)` 唯一索引下，两次重解析会把旧行写成同一个 `deleted` 值从而撞键。必须 `deleted = 本行 id`。`ProjectCascadeMapper` 的 7 条级联语句已统一修正。
3. **pdf.js v6 依赖 `Map.prototype.getOrInsertComputed`**（较新的提案 API），旧 Chromium 直接抛 `is not a function`。已降级到 `pdfjs-dist@4.10.38`，兼容性与功能满足本项目。
4. **`page.render({ canvas: null, canvasContext })` 中显式的 `canvas: null` 无效**，去掉后正常；同时把渲染异常的真实 message 暴露到 UI，避免只显示通用文案导致无法定位。
5. 元数据启发式会把首行的通用章节名（如 `Abstract`）当成标题，已加黑名单并回退文件名。

### E.3 Gate 4 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 有文本层 PDF 解析成功且页数一致 | 已完成 | `pageCount=3`，`chunks=3` |
| 页码与文本对应 | 已完成 | 第 1 页含 `page 1`、第 3 页含 `page 3` |
| 越界页码处理 | 已完成 | `400` |
| 目录（outline）聚合 | 已完成 | 3 个章节，首个 `Abstract@1` |
| 重复解析不产生重复页/块 | 已完成 | `reparse` 后仍为 3 页且可读，无唯一键冲突 |
| 无文本层 PDF 明确失败 | 已完成 | `FAILED`，原因「需要 OCR（MVP 不支持）」 |
| 文献越权读取被拒 | 已完成 | `403` + `40300` |
| 删除项目后文献不可达 | 已完成 | `404` |
| 阅读器三栏与目录跳页 | 已完成 | 浏览器实测：目录 3 项、点击「1 Introduction」页码 1→2、画布内容随之更新 |
| PDF 画布真实渲染 | 已完成 | 页面文本可见（`Abstract`、`test page 1`），文本层 4 个 span 且可选中 |
| 无 console error | 已完成 | 仅 2 条 Vite debug 日志 |

---

## 附录 F：切片 5（文献中心）执行记录

### F.1 实施要点

- 项目文献列表：`biz_project_paper` 联 `biz_paper` 分页查询，支持关键字、阅读状态、仅收藏筛选。
- 关联/解除关联都是对**关联表**的软删除，文献本体不动；解除一个项目不影响其他项目。
- 阅读属性（状态 / 标签 / 收藏 / 最后阅读页）挂在关联表上，天然按项目隔离。
- 全局文献列表按「创建者本人 ∪ 关联到本人项目」过滤，并返回 `projectCount`。
- 元数据人工修正写 `metadata_source=MANUAL`，对**所有关联项目生效**（共享实体，避免同一文献出现矛盾元数据）。

### F.2 本轮修复的真实设计缺陷

**解除全部项目关联后，文献会变成孤儿**：既不在全局列表里，也因「关联校验只认已有项目关联」而无法再被关联回来，等于永久失联。

修复：
1. 全局列表查询增加 `p.created_by = 当前用户` 分支，孤儿文献对创建者仍可见（`projectCount=0`）。
2. `ProjectPaperService` 与 `PaperService` 的访问校验都对创建者放行，保证孤儿文献可读、可重新关联。

这个缺陷是浏览器验证报 BLOCKED 时才暴露的——纯接口按「先关联后查询」的顺序测是发现不了的。

### F.3 其他记录

1. **自定义分页 SQL 的列映射用 POJO 而非 record**：MyBatis 对 record 的构造器参数名映射不可靠，改用带 setter 的 `ProjectPaperRow` / `PaperListRow`。
2. **阅读进度回写的上下文缺口**：阅读器需要 `projectId` 才能更新关联属性，从全局文献页进入时没有项目上下文，进度与状态回写被跳过。已知限制，V1.5 可通过「按文献查可见项目」接口补齐。
3. **测试数据积累**：dev 库已积累 11 篇测试文献（多数为已删除项目的孤儿）。计划中「孤立 paper 清理」原本排在 V1.5，建议提前到切片 10 收口，否则演示数据会脏。
4. 文献元数据跨项目共享是**有意取舍**；若将来要「项目级覆盖元数据」，需新增覆盖表，属范围变更。

### F.4 Gate 5 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 项目文献列表与筛选 | 已完成 | 关键字命中 1 / 未命中 0；仅收藏筛选 1 条 |
| 阅读状态与标签更新 | 已完成 | `READING` + 2 个标签 + 收藏 + `lastReadPage=2` |
| 同一文献关联两个项目 | 已完成 | A 解除后 B 仍保留 1 条 |
| 重复关联拒绝 | 已完成 | `409` + `40900` |
| 解除关联不影响其他项目 | 已完成 | A=0、B=1，文献本体可读 |
| 孤儿文献可见且可重新关联 | 已完成 | `projectCount=0` 仍可见，重新关联 `200` |
| 全局文献与关联项目数 | 已完成 | 浏览器实测 11 条，`sample` 显示「1 个」 |
| 元数据人工修正 | 已完成 | 标题/作者/关键词/期刊/DOI 生效，`source=MANUAL` |
| 越权隔离 | 已完成 | 他人全局列表 0 条、关联我的文献 `403` |
| 前端文献中心 | 已完成 | 浏览器实测：项目文献页设置标签、收藏、解除关联提示正确；全局文献页正常；无 console error |

---

## 附录 G：切片 6（模型适配与文献分析）执行记录

### G.1 实施要点

- 模型装配策略集中在 `ModelClientConfig`：`provider=bailian` 且 Key 非空 → 真实调用；否则回退 Mock 并告警。半填的 `.env.local` 不再阻塞启动。
- `BailianModelClient`：OpenAI 兼容 HTTP，超时/重试一次，只取 `message.content`（`reasoning_content` 不透出）。
- 提示词外置到 `resources/prompts/{literature-summary,compare}.md`，代码只做拼装与校验。
- 摘要为异步任务：`SUMMARY` 任务 → 拼装带物理页标记的上下文（上限 6000 字）→ 调模型 → JSON 校验 → 落 `biz_paper_summary`（同文献同类型版本递增）。
- 输出不合法时重试一次，仍失败降级为 `PARTIAL` 并保留 `rawText`，任务仍算完成，避免整片失败。
- 比较：请求 2–4 篇，服务层校验数量；被排除文献写入 `excluded` 并给出原因；可比较不足 2 篇返回 `INSUFFICIENT`。

### G.2 与计划的偏离

**多文献比较改为同步返回，不落库**。原计划是异步任务 + 持久化，但比较结果需要即时渲染，且 MVP 没有报告导出需求；落库需要额外的多文献结果表。已记录为 V1.5（配合报告导出再加）。

### G.3 本轮修掉的缺陷

1. **`dedup_key` 唯一索引导致二次生成摘要直接 500**：唯一约束是 `(dedup_key, deleted)`，同一文献第二次入队必然撞键。改为按「任务类型 + 业务对象 + 进行中状态」去重，不再写 `dedup_key`。
2. **比较超 4 篇返回 400 而非约定的 42200**：`@Size(max=4)` 被 Bean Validation 先拦成 `40000`。移除注解，由服务层统一抛 `42200`。
3. **`MODEL_PROVIDER=bailian` 但 Key 为空会导致启动失败**：改为自动回退 Mock 并 WARN，配置不完整不再让整站不可用。
4. **模型标识诚实性**：Mock 模式下摘要 `modelName` 曾记录为 `deepseek-v4.1-flash`，会误导演示。改为 `mock(离线)`。

### G.4 Gate 6 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| 未生成摘要时明确 404 | 已完成 | `404` + `40400` |
| 摘要任务异步执行 | 已完成 | `PENDING → COMPLETED` |
| 九字段齐全 + 证据 | 已完成 | 无缺失字段，`sources=3` |
| 版本递增保留历史 | 已完成 | `v1 → v2` |
| 模型标识不误导 | 已完成 | `mock(离线)` |
| 1 篇 / 超 4 篇比较被拒 | 已完成 | 均 `422` + `42200` |
| 正常比较 | 已完成 | `COMPLETED`，6 个维度 |
| 未解析/不存在文献明确排除 | 已完成 | `excluded` 含原因，状态 `INSUFFICIENT` |
| 越权隔离 | 已完成 | 读摘要 `403`；比较时被排除 |
| 前端九字段摘要与证据跳页 | 已完成 | 浏览器实测：九字段 + `mock(离线)` + 3 条证据；点「第 1 页」跳 `/literature/9/read?page=1` |
| 前端多选比较 | 已完成 | 浏览器实测：选 2 篇 → 6 维度表格 → 无 console error |

---

## 附录 H：切片 7（知识库与审核）执行记录

### H.1 实施要点

- AI 抽取：`KNOWLEDGE` 异步任务，模型返回 `items[]`，逐条落 `biz_knowledge_item`，`review_status=PENDING`、`source_type=AI_EXTRACTED`，并写入 `biz_knowledge_source`（paperId + 页码 + 证据片段）。
- 审核：`approve` / `reject` 独立接口，写入 `reviewed_by` / `reviewed_at` / `review_note`；驳回未填原因返回 `42200`。
- 手工创建：`source_type=MANUAL`、`PENDING`，来源允许 `chunk_id` 为空；来源文献必须属于当前项目。
- 全局知识列表：按当前用户项目聚合，`ADMIN` 不限项目。
- L3/L4 边界：只有 `APPROVED` 的知识才被视为发布层内容，前端在 `PENDING` 上显式标注「暂不参与 AI 检索」。

### H.2 契约缺口（前端已兜底，列为改进项）

1. 知识列表接口不返回来源数，前端逐行懒加载 `/knowledge/{id}/sources` 统计。**改进**：列表响应增加 `sourceCount`，用一次分组查询避免 N+1。
2. 全局知识响应无项目名称，前端额外拉 `/v1/projects` 建映射。**改进**：响应补 `projectName`。
3. 抽取任务不返回生成条数，前端用「完成前后待审核数差值」推算。**改进**：任务结果写入 `output_data`（如 `{created: 2}`）。
4. 来源证据未带文献标题，界面显示「文献 #9」。**改进**：来源响应补 `paperTitle`。

### H.3 一次误操作（已记录为教训）

写 DTO 时把路径写成 `knowledge-galaxy\WeCreate\...`（少了括号），文件落到了**同级另一个项目** `knowledge-galaxy` 下。已删除误建文件，但残留一串空目录；删除被沙箱拦下（路径在工作区外），需要人工清理。**教训：所有写文件操作必须使用带括号的完整仓库前缀，批量写后必须列目录核对。**

### H.4 Gate 7 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| AI 抽取候选知识 | 已完成 | `KNOWLEDGE` 任务完成，生成 2 条 |
| 默认待审核且标记不参与检索 | 已完成 | 2 条 `PENDING` + 前端橙色标记与说明 |
| 来源证据可跳原文 | 已完成 | 详情含「第 1 页」，点击跳 `/literature/9/read?page=1` |
| 驳回必须填原因 | 已完成 | 空原因 `42200`；前端同样拦截 |
| 审核留痕 | 已完成 | `reviewedBy=2` + 时间 + 意见 |
| 通过后进入检索范围 | 已完成 | `APPROVED`，界面提示「已进入 AI 检索范围」 |
| 按状态筛选 | 已完成 | `APPROVED` 筛选仅返回对应条目 |
| 手工创建（来源可无 chunkId） | 已完成 | `MANUAL` + `PENDING` + 1 条来源 |
| 越权 / 删除 | 已完成 | 他人 `403`；删除后 `404` |

---

## 附录 I：切片 8（RAG 检索）执行记录

### I.1 实施要点

- 真实 Embedding：`BailianEmbeddingClient` 走 `/embeddings`（`text-embedding-v4`、`dimensions=1024`、单批 ≤25、失败重试 1 次）；`ModelClientConfig` 与对话模型共用同一降级策略，Key 缺失时回退 `MockEmbeddingClient`。
- 向量落库：`biz_paper_chunk.embedding` 以 float32 小端 BLOB 存储（`VectorCodec`），`embedding_model` 记录来源；`EmbeddingService` 按批生成，供 `EMBEDDING` 任务与手工重建复用。
- 自动触发：PDF 解析成功并建立项目关联后，`PdfParsePipeline` 自动入队 `EMBEDDING` 任务（类型+业务对象+进行中去重），解析与向量生成解耦。
- 双路召回：`KeywordStore` 优先 `FULLTEXT ngram`（`MATCH ... AGAINST`），异常或零命中回退 `LIKE`；`VectorStore` 按项目加载 BLOB 做余弦并过滤非正分。
- 项目隔离：检索 SQL 一律 `JOIN biz_project_paper` 且带 `project_id`，不提供仅按 `paper_id` 的检索路径。
- 重排与上下文：`0.6*向量 + 0.4*关键词`；知识条目按需向量化后同权重参与；上下文按 3000 字符预算裁剪，超预算即截断。
- 知识边界：仅 `review_status=APPROVED` 且属于当前项目的知识参与召回，`PENDING` / `REJECTED` 不进入候选集。
- 接口：`GET /api/v1/projects/{id}/retrieval/preview?query=&topK=`（topK 上限 20）；`POST /api/v1/projects/{id}/retrieval/embed`（body 可带 `paperId`，空表示整项目重建，返回异步任务）。
- 前端：项目知识库页新增「检索测试」入口，弹窗仅在 `import.meta.env.DEV` 下渲染，展示召回模式、耗时、逐条分数与上下文构建结果。

### I.2 契约与实现决策

1. 检索命中统一为 `RetrievalItem`：**文献分块**带 `paperId/chunkId/pageNumber`，**知识条目**带 `knowledgeId`，用 `type=CHUNK|KNOWLEDGE` 区分，避免两套响应结构。
2. 降级语义显式化：`vectorReady` 表示项目内是否有向量，`degraded` 表示本次查询是否缺少查询向量；无向量时 `mode=KEYWORD_ONLY` 且返回 200，不抛错。
3. 关键词分归一化到 `[0,1]`（FULLTEXT 按本次结果最大值归一，LIKE 固定 0.9），保证与向量分可直接加权。
4. 知识条目不做离线向量表，命中后按需向量化（截断 2000 字符），避免在知识编辑流程里再加一套向量同步逻辑；后续可平滑迁到独立向量表。

### I.3 Gate 8 状态

| Gate 项 | 状态 | 证据（`scripts/check-retrieval.ps1`） |
|---|---|---|
| A 项目检索不到 B 项目 chunk | 已完成 | 同一 PDF 分别上传到 A/B，双向检索 `leaked=0` |
| PENDING 不参与、APPROVED 参与 | 已完成 | `APPROVEDMARK` 命中 1 条知识；`PENDINGMARK` 命中 0 条 |
| 返回 ≤ N 条且带关键字段 | 已完成 | topK=3 返回 3 条，`paperId/chunkId/pageNumber/score` 齐全 |
| 无 Embedding 自动降级不报 500 | 已完成 | 空项目返回 200，`mode=KEYWORD_ONLY`、`degraded=true` |
| 性能基线 | 已完成 | 演示数据量下 5 次平均 11.8ms、最大 16ms |
| 参数与越权 | 已完成 | 空检索词 `40000`；他人检索 `40300` |
| 前端调试面板 | 已完成 | 浏览器实测：弹窗「检索调试面板（仅开发环境）」，`Abstract` 命中 3 条、显示「双路召回」、无控制台报错 |

### I.4 已知限制与后续改进

1. 向量检索为应用层暴力扫描，每次请求回表读取项目内全部向量；演示量级可接受，超过约 5 万 chunk 需切换 Qdrant（`VectorStore` 已是隔离点）。
2. 知识条目检索依赖标题/正文 `LIKE` 命中，未建立全文索引；知识量大时应补 `FULLTEXT` 或独立向量表。
3. 手工重建向量为同步任务内的批处理，超大项目应改为分批任务并上报进度。
4. `MATCH ... AGAINST` 的 ngram 分词对超短查询（单字）可能零命中，当前自动回退 `LIKE` 兜底。

---

## 附录 J：切片 9（AI 对话、Agent 与引用）执行记录

### J.1 实施要点

- 会话与消息：`biz_conversation` / `biz_message` / `biz_citation` 实体与 CRUD；会话只对创建者可见，绑定项目的会话额外走 `ProjectAccessGuard`。
- 发送消息：`POST /conversations/{id}/messages` 落用户消息与占位助手消息后**立即返回** `{userMessageId, assistantMessageId, runId}`，生成由 `agentExecutor` 线程池异步执行，与浏览器连接解耦。
- Agent 运行：`biz_agent_run` 记录 `PENDING/RUNNING/WAITING_USER_CONFIRMATION/COMPLETED/CANCELLED/FAILED` 与当前阶段；`biz_agent_tool_call` 逐次记录工具名、输入/输出摘要、状态、耗时与错误（不记录思维链）。
- 工具注册：按 PRD 8.4 注册 10 个工具（`get_project_context`、`list_project_papers`、`get_paper_detail`、`get_paper_chunks`、`search_knowledge`、`search_papers`、`get_citation_evidence`、`create_knowledge_draft`、`get_task_status`、`save_research_note`）；读工具直接执行，写工具标记 `requiresConfirmation`，确认前不落库。
- 意图路由：关键词规则区分 `QA / LITERATURE_ANALYSIS / COMPARE / KNOWLEDGE_WRITE / TASK_STATUS`，不同意图调用不同工具组合，不额外消耗模型调用。
- 流式输出：`GET /agent/runs/{runId}/events` 推送 8 类事件；事件在内存缓冲区保留，断线重连时先重放历史再续订，正文每累计 200 字落库一次。
- 引用校验：`CitationService` 五条规则（项目归属、分块存在、页码范围、证据子串、相关度阈值）；模型编造的引用被丢弃，无有效引用时回退使用本次召回的真实分块证据。
- 停止与重生成：`POST /agent/runs/{id}/cancel` 置 `CANCELLED` 并保留已生成内容；`POST /messages/{id}/regenerate` 将旧回答标记 `SUPERSEDED`，复用原提问新建 run。
- 写操作确认：包含"保存为知识"等意图的提问，先生成回答并进入 `WAITING_USER_CONFIRMATION`，必须调用 `POST /agent/runs/{id}/confirm` 才写入待审核知识；`POST /messages/{id}/save-knowledge` 是用户显式保存路径。
- 前端：`/assistant` 与项目内「对话」共用三栏 `ChatWorkspace`（会话列表 / 对话区 / 引用与 Agent 面板），支持流式渲染、停止生成、重新生成、复制、保存为知识、引用点击跳 PDF、断线恢复与等待确认条。

### J.2 契约与实现决策

1. 异步执行签名携带 `roleCode`：run 表只存 `userId`，为避免执行期回查用户角色，`ChatService` 把请求中的 `roleCode` 一并交给编排器；权限判定仍由 `ProjectAccessGuard` 与服务层查询完成。
2. 事件缓冲为单实例内存实现：`AgentEventPublisher` 同时负责推送与重放；进程重启后缓冲丢失，前端先 `GET /agent/runs/{id}` 拿已落库内容兜底。
3. `WAITING_USER_CONFIRMATION` 也是终态之一：回答生成完成后发布 `run_completed` 结束事件流，run 状态保持等待确认，确认后才转为 `COMPLETED`。
4. 引用不信任模型：模型只提交 `chunkId + quote`，paperId / pageNumber 由服务端回查分块与文献；模型未给出有效引用时使用召回证据兜底，保证回答"可追溯"。
5. Mock 模型在问答场景故意返回一条 `chunkId=999999` 的编造引用，用于持续验证五条校验会将其丢弃。

### J.3 Gate 9 状态

| Gate 项 | 状态 | 证据（`scripts/check-assistant.ps1`） |
|---|---|---|
| 提问 → 流式返回 → 引用展示 → 点引用跳原文 | 已完成 | SSE 收到 `content_delta`，回答 174 字；3 条引用；浏览器点击引用跳 `/literature/16/read?page=1` |
| 引用通过五条校验，编造引用被丢弃 | 已完成 | 模型伪造 `chunkId=999999` 未出现在结果；引用页码均在 1–3 范围内 |
| 无证据时明确说明资料不足 | 已完成 | 空项目回答包含「资料不足」，引用 0 条 |
| 停止生成后 `CANCELLED`，内容保留 | 已完成 | 首个增量后取消：状态 `CANCELLED`，已生成内容落库 |
| 刷新/断线重连恢复内容与状态 | 已完成 | 完成后重新订阅，重放 28 个事件、恢复 174 字正文 |
| 工具调用明细可见（名称+耗时） | 已完成 | 7 次工具调用（`get_project_context`…`get_citation_evidence`），右侧 Agent 面板展示 |
| 越权提问 → 40300 | 已完成 | 他人读取会话/运行均返回 `40300` |
| 写操作需确认 | 已完成 | 写意图 run 进入 `WAITING_USER_CONFIRMATION`；确认前待审核知识数不变，确认后 +1 |
| 重新生成 | 已完成 | 旧回答 `SUPERSEDED`，新 run 完成并产生新回答 |

### J.4 已知限制与后续改进

1. 事件总线与取消标记都是单实例内存实现；多实例部署需改为 Redis Stream/PubSub，并以数据库状态为准。
2. 意图识别为关键词规则，复杂指令可能误判；接入真实模型后可改为结构化意图分类。
3. 取消在分块边界生效（每 40 字检查一次），极短回答可能来不及取消而直接完成；脚本以"首个增量后取消"验证。
4. `WAITING_USER_CONFIRMATION` 目前仅覆盖"保存为知识"一类写操作；后续写工具（笔记、批量知识）需复用同一确认机制。
5. 前端三栏在窄屏下隐藏右侧面板（引用与工具明细需放宽窗口），后续补抽屉式交互。

---

## 附录 K：切片 10（设置、收口与验收）执行记录

### K.1 实施要点

- 设置接口：`GET/PUT /settings/profile`（资料与显示名称）、`PUT /settings/password`（旧密码校验 + BCrypt 重写）、`GET /settings/model`（只读，密钥永不下发）、`GET /settings/export`（导出占位统计）、`POST /settings/tasks/cleanup`（终态任务软删除）。
- 审计日志：`sys_operation_log` 实体与 `AuditService`，在注册、登录、项目创建/删除、知识审核、对话发起、保存知识、确认写操作、资料/密码修改、任务清理处写入；`GET /admin/audit-logs` 仅 ADMIN 可查，支持按用户、动作、资源类型/ID、时间范围过滤。
- 限流：Redis 固定窗口限流（`INCR + EXPIRE`），登录 30 次/分/IP、注册 10 次/分/IP、发送消息 30 次/分/用户；Redis 不可用时放行并告警。
- i18n：新增 `i18n/messages.properties` / `messages_en.properties` 与 `MessageResolver`，全局异常处理器按 `Accept-Language` 输出中英文错误文案；业务自定义提示保持原样。
- 前端设置四页：账户资料与改名、修改密码、模型只读展示与降级说明、数据概览/任务清理；管理员在同一页看到审计日志筛选与表格。
- 全局错误边界：`App.vue` 捕获渲染异常并展示兜底页与「重新加载」，避免整页白屏。
- prod profile：Swagger 关闭、仅执行迁移、`@Profile({"dev","test"})` 不加载演示数据；健康检查继续开放。

### K.2 契约与实现决策

1. 设置资料返回 `roleCode`（与 `sys_user.role_code` 一致），前端单独映射中文角色名；不返回密码散列。
2. 改密成功不强制下线当前会话（MVP 取舍），但旧密码校验失败返回 `40101`；新密码长度 8–64 且不得与原密码相同。
3. 数据导出为占位：返回项目/文献/知识/会话规模与说明，不生成压缩包，避免在 MVP 里引入异步导出任务。
4. 审计写入失败只告警不阻断业务；审计表只追加、不软删除，detail 禁止写入密码与令牌。
5. 限流为固定窗口、单实例按 IP/用户计数；阈值写死在控制器常量，后续可迁到配置中心。
6. 演示数据仅使用 `@research.local` 本地邮箱与「演示用户/系统管理员」名称，不包含真实个人信息。

### K.3 Gate 10 状态

| Gate 项 | 状态 | 证据 |
|---|---|---|
| PRD 13 章验收链路 | 已完成 | `check-final.ps1` 跑通建项目→上传→阅读→摘要→抽取→审核→问答→引用 8 环 |
| 未登录 / 普通用户 / 管理员三角色 | 已完成 | 未登录 `40100`；普通用户审计 `40300`；管理员审计查询成功；浏览器实测设置页与审计面板 |
| `npm run build` + 后端打包可启动 | 已完成 | 前端 1967 modules 构建成功；jar 启动健康检查 UP |
| prod 不加载 seed、不暴露 Swagger | 已完成 | 8081 prod 实例：`/v3/api-docs` = 404、日志无「演示数据已初始化」、健康 UP |
| 审计日志按用户/资源/时间查询 | 已完成 | 用户+日期过滤命中 `LOGIN`；`targetType=PROJECT&targetId` 命中 `PROJECT_CREATE`；历史日期范围 total=0 |
| 设置能力 | 已完成 | 资料读取/改名/改密/模型只读/导出占位/任务清理全部通过 |
| 限流 | 已完成 | 独立 IP 第 30 次登录 `401`，第 31 次 `429`/`42900` |
| i18n 错误文案 | 已完成 | 404 场景 `Accept-Language: en-US` → `Resource not found`；`zh-CN` → `资源不存在` |
| 浏览器验收 | 已完成 | 账户/AI/数据三页与管理员审计面板均正常，0 console error |

### K.4 已知限制与后续改进

1. 数据导出为占位统计，真实导出（含原文与分块）需异步任务与打包下载。
2. 改密后不吊销其他设备的刷新令牌；后续应在 Redis 维护用户级令牌版本并强制下线。
3. 限流为单实例固定窗口，多实例部署需改用 Redis 滑动窗口或网关限流。
4. 审计日志未做归档与保留策略，量大后需按时间分区或冷存储。
5. 设置页暂不含登录设备管理、主题/语言切换；错误文案已支持中英，界面文案仍为中文。
