# 科研 Agent 接入计划（P0）

> 状态：已对齐待确认 ｜ 日期：2026-12-10 ｜ 范围：项目内科研助手
> 说明：文中的文档动作（总结全文/选区提问/全文翻译/收集链接）为默认参考项；后续若提出新的具体需求，以新需求为准调整。

## 1. 结论摘要（已确认决策）

| # | 决策点 | 结论 |
|---|---|---|
| 1 | 产品边界 | 项目内科研助手：只读当前 `project_id` 的文献、分块与已审核知识，回答必须带可跳转引用 |
| 2 | 决策方式 | 混合编排：模型在白名单工具内选工具与参数，规则兜底降级，写操作二次确认 |
| 3 | Key 策略 | 平台 Key + 可选 BYOK：自有 Key 会话不扣平台积分，只记用量与预估费用 |
| 4 | 多模型 | 本期只做会话级单模型切换，请求层与工具协议预留多模型联动 |
| 5 | 知识库 | 不训练专属模型：RAG + 项目术语表 + 摘要缓存 |
| 6 | 术语消歧 | 术语表 + 上下文重述：只处理命中术语表/疑似缩写的片段，可人工纠正回写 |
| 7 | 文档动作 | 四类均纳入 P0：总结全文、选区提问、全文翻译、收集链接 |
| 8 | Token 策略 | 预估 + 分档确认：超阈值二次确认，流式展示已用 token，超预算可暂停续跑 |
| 9 | 交互入口 | 助手页 + 阅读器浮层双入口，统一落到同一会话与运行记录 |
| 10 | 前端改版 | 所有新增入口加功能标记（`data-feature` + 同名注释），后端接口与页面解耦 |
| 11 | Word 支持 | docx 段落级：标题路径 + 段落序号 + 字符偏移，不做分页/表格/修订 |
| 12 | 收集链接 | 仅从当前文献的参考文献、DOI、正文 URL 提取归档，不联网抓正文 |
| 13 | 密钥存储 | AES-256-GCM 加密入库，主密钥走环境变量，只写不回显 |
| 14 | 翻译产物 | 项目内持久化 + 双语对照 + 断点续译，同参数命中缓存不重复计费 |
| 15 | 交付顺序 | 先基建再功能：运行时/模型/计量/术语 → 选区 → 总结 → 翻译 → 链接 → docx |
| 16 | 执行模式 | 问答与选区同步 SSE；总结/翻译/收链接转后台任务，任务中心可查并通知 |

对应 ADR：[混合编排](../docs/adr/0001-hybrid-agent-orchestration.md)、[BYOK 加密与计费分流](../docs/adr/0002-byok-encrypted-key-billing.md)。

## 2. 现状盘点（事实）

- 后端已有固定编排：`IntentDetector` 关键词路由 → `ToolRegistry` 固定顺序 → RAG → 单次模型 JSON → 引用校验 → SSE；10 个工具（8 只读 + 2 待确认写）。
- 前端已有：会话列表、`ChatWorkspace`、`AgentTracePanel`（工具名与耗时）、`CitationPanel`；无模型选择器、无文档动作入口、无选区浮层。
- 模型配置全局单例（`ModelProperties`），Key 来自环境变量；设置页只读展示，无运行时切换。
- `biz_ai_quota / biz_ai_usage / biz_ai_plan` 已存在，但仅在摘要、图谱、学习路径、选读、引用意图、科研空白、文件等 7 处扣减；**助手对话不扣额度**。
- 上传只识别 PDF（`FileService` 写死 `fileType=PDF`），无 docx 解析。
- 现有可复用资产：`biz_agent_run`、`biz_agent_tool_call`、`biz_message`、`biz_citation`、`biz_paper_summary`、`biz_task`、SSE 事件存储、引用五条校验。

## 3. 目标架构

```
用户（助手页 / 阅读器浮层）
        │  POST 文档动作 / 发送消息（携带 modelProfileId 与上下文）
        ▼
Agent 编排运行时（混合编排）
  ├─ Planner：模型 tool-calling（白名单）→ 规则兜底（mock / 低配 / 超时）
  ├─ ToolExecutor：项目隔离 + 参数校验 + 幂等 + 工具轨迹
  ├─ Context Builder：检索证据 + 术语表重述 + 选区上下文 + 历史压缩
  └─ Generator：流式输出 + 引用校验
        │
        ├─ 用量与计费：token 预估 → 阈值确认 → 记录 bill_source → 平台积分或 BYOK 账单
        ├─ 长任务：biz_task（总结/翻译/收链接）→ 完成通知 → 回写产物
        └─ 产物：摘要（复用 biz_paper_summary）、译文、链接、知识草稿
```

## 4. API 契约（新增或变更）

统一沿用现有 `Result<T>` 与错误码；新增业务码：

| 码 | 含义 |
|---|---|
| 42210 | 预估超预算，需要确认后重试 |
| 42211 | 模型档案不可用（Key 无效/未配置/连通性失败） |
| 42212 | 平台额度不足 |
| 40902 | 同类文档动作正在进行中 |
| 40004 | 不支持的文档类型 |

### 4.1 模型档案与 BYOK

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/ai/model-profiles` | 列表（`apiKey` 永不返回，只回 `keyMask`） |
| POST | `/api/v1/ai/model-profiles` | 新建自有档案：`name/provider/baseUrl/modelName/apiKey/inputPricePer1k/outputPricePer1k` |
| PUT | `/api/v1/ai/model-profiles/{id}` | 更新；`apiKey` 为空表示不修改 |
| DELETE | `/api/v1/ai/model-profiles/{id}` | 软删除，不能删除平台档案 |
| POST | `/api/v1/ai/model-profiles/{id}/test` | 连通性测试，返回延迟与模型回显 |
| POST | `/api/v1/ai/model-profiles/{id}/demo` | 调用演示：服务端用加密存储的 Key 真实调用一次，返回回答、耗时与 token 估算 |
| POST | `/api/v1/ai/model-profiles/{id}/default` | 设为账号默认模型，新会话自动使用；`POST /default/clear` 恢复平台默认 |
| POST | `/api/v1/ai/model-profiles/{id}/rebuild-vectors` | 按档案重建本人全部项目的检索向量（逐项目投递 EMBEDDING 任务） |

档案新增字段：`embeddingModelName`（向量模型名）、`embeddingDim`（向量维度）、`useForEmbedding`（是否用作向量来源，每账号仅一条生效）。仅提供 OpenAI 兼容 `/embeddings` 的服务可用作向量来源；切换后必须重建，否则查询向量与库内向量不同源。

`baseUrl` 支持「完整 URL」：以 `/chat/completions` 结尾时原样使用，否则由服务端自动补齐；表单开关与校验见 `ModelProfileDialog`。

会话级切换：`POST /api/v1/conversations/{id}/messages` 请求体新增可选 `modelProfileId`；不传则用平台默认。

### 4.2 用量预估与确认

`POST /api/v1/agent/usage/estimate`

```json
// 请求
{ "action": "SUMMARIZE", "paperId": 12, "targetLang": null,
  "selection": null, "modelProfileId": 3 }
// 响应
{ "estimatedPromptTokens": 8200, "estimatedCompletionTokens": 1800,
  "estimatedCostMicros": 5200, "currency": "CNY", "billSource": "BYOK",
  "thresholdTokens": 8000, "requiresConfirm": true }
```

### 4.3 文档动作

`POST /api/v1/agent/document-actions`

```json
{ "projectId": 1, "paperId": 12, "action": "SELECTION_ASK",
  "conversationId": 8, "modelProfileId": 3, "confirmOverBudget": false,
  "selection": { "pageFrom": 3, "pageTo": 3, "text": "……",
    "rects": [[0.1,0.2,0.3,0.02]],
    "paragraphIndex": null, "charOffset": null },
  "targetLang": null }
// 响应：{ "runId": 101, "taskId": null, "status": "RUNNING", "requiresConfirm": false }
```

- 同步动作（选区提问）返回 `runId`，沿用 `GET /api/v1/agent/runs/{runId}/events` 订阅。
- 长动作（总结/翻译/收链接）返回 `runId + taskId`，进度走任务中心；完成后写入产物并发送站内通知。
- 运行详情 `GET /api/v1/agent/runs/{runId}` 增加 `artifact` 字段（摘要/译文/链接/草稿的引用信息）。

### 4.4 术语表

| 方法 | 路径 |
|---|---|
| GET/POST | `/api/v1/projects/{projectId}/glossary` |
| PUT/DELETE | `/api/v1/projects/{projectId}/glossary/{id}` |
| POST | `/api/v1/projects/{projectId}/glossary/import`（从文献候选术语批量导入，P1） |

### 4.5 翻译与链接产物

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/papers/{paperId}/translations` | 按目标语言列已译版本 |
| GET | `/api/v1/papers/{paperId}/translations/{id}/segments` | 分页读取双语段落 |
| POST | `/api/v1/papers/{paperId}/translations/{id}/resume` | 断点续译 |
| GET | `/api/v1/papers/{paperId}/links` | 文献内链接列表（去重后） |

## 5. 数据模型（迁移 V11 草案）

新增表沿用现有规范：`BIGINT UNSIGNED` 主键、软删除 `deleted=本行 id`、唯一键带 `deleted`、物理外键、时间 `DATETIME(3)`。

```sql
-- 模型档案：user_id=0 表示平台共享档案
CREATE TABLE biz_model_profile (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id              BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '0=平台共享',
  name                 VARCHAR(64)  NOT NULL,
  provider             VARCHAR(32)  NOT NULL COMMENT 'mock / bailian / openai-compatible',
  base_url             VARCHAR(500) NOT NULL,
  model_name           VARCHAR(128) NOT NULL,
  api_key_cipher       VARBINARY(1024) NULL COMMENT 'AES-256-GCM 密文',
  api_key_mask         VARCHAR(32)  NULL COMMENT '末四位掩码，仅展示',
  input_price_micros   BIGINT       NOT NULL DEFAULT 0 COMMENT '每千输入 token 价格（微分）',
  output_price_micros  BIGINT       NOT NULL DEFAULT 0 COMMENT '每千输出 token 价格（微分）',
  is_default           TINYINT      NOT NULL DEFAULT 0,
  status               VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
  last_tested_at       DATETIME(3)  NULL,
  created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  created_by           BIGINT UNSIGNED NULL,
  updated_by           BIGINT UNSIGNED NULL,
  version              INT UNSIGNED NOT NULL DEFAULT 0,
  deleted              BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_model_profile_owner_name (user_id, name, deleted),
  KEY idx_model_profile_user (user_id, status, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模型档案（含 BYOK）';

-- 项目术语表
CREATE TABLE biz_project_glossary (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  project_id       BIGINT UNSIGNED NOT NULL,
  term             VARCHAR(128) NOT NULL,
  aliases          JSON         NULL COMMENT '别名/缩写数组',
  definition       TEXT         NULL,
  domain           VARCHAR(64)  NULL,
  status           VARCHAR(16)  NOT NULL DEFAULT 'CANDIDATE' COMMENT 'CANDIDATE/CONFIRMED/DEPRECATED',
  source_paper_id  BIGINT UNSIGNED NULL,
  created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  created_by       BIGINT UNSIGNED NULL,
  updated_by       BIGINT UNSIGNED NULL,
  version          INT UNSIGNED NOT NULL DEFAULT 0,
  deleted          BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_glossary_project_term (project_id, term, deleted),
  KEY idx_glossary_project_status (project_id, status, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目术语表';

-- 全文翻译（同文献+语言只保留一份，换模型则覆盖并记录）
CREATE TABLE biz_document_translation (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  paper_id            BIGINT UNSIGNED NOT NULL,
  source_lang         VARCHAR(16)  NULL,
  target_lang         VARCHAR(16)  NOT NULL,
  model_profile_id    BIGINT UNSIGNED NULL,
  glossary_version    INT UNSIGNED NOT NULL DEFAULT 0,
  status              VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/COMPLETED/PAUSED/FAILED',
  segment_count       INT          NOT NULL DEFAULT 0,
  translated_count    INT          NOT NULL DEFAULT 0,
  error_message       VARCHAR(500) NULL,
  created_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  version             INT UNSIGNED NOT NULL DEFAULT 0,
  deleted             BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_translation_paper_lang (paper_id, target_lang, deleted),
  KEY idx_translation_status (status, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文献全文翻译';

CREATE TABLE biz_document_translation_segment (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  translation_id   BIGINT UNSIGNED NOT NULL,
  segment_index    INT          NOT NULL,
  page_number      INT          NULL,
  paragraph_index  INT          NULL,
  source_text      MEDIUMTEXT   NOT NULL,
  target_text      MEDIUMTEXT   NULL,
  status           VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
  token_count      INT          NOT NULL DEFAULT 0,
  created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  deleted          BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_translation_segment (translation_id, segment_index, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='翻译段落（双语对照）';

-- 文献内链接
CREATE TABLE biz_document_link (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  paper_id     BIGINT UNSIGNED NOT NULL,
  link_type    VARCHAR(16)  NOT NULL COMMENT 'REFERENCE/DOI/URL',
  url          VARCHAR(1000) NULL,
  url_hash     CHAR(64)     NULL COMMENT '规范化 URL 的 SHA-256，用于去重',
  doi          VARCHAR(255) NULL,
  title        VARCHAR(500) NULL,
  source_page  INT          NULL,
  raw_text     VARCHAR(1000) NULL,
  created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  deleted      BIGINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_document_link_hash (paper_id, url_hash, deleted),
  KEY idx_document_link_doi (paper_id, doi, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文献内链接';

-- 运行用量（平台与 BYOK 共用，bill_source 区分）
CREATE TABLE biz_run_usage (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  run_id            BIGINT UNSIGNED NULL,
  task_id           BIGINT UNSIGNED NULL,
  user_id           BIGINT UNSIGNED NOT NULL,
  model_profile_id  BIGINT UNSIGNED NULL,
  bill_source       VARCHAR(16)  NOT NULL COMMENT 'PLATFORM/BYOK',
  model_name        VARCHAR(128) NULL,
  action            VARCHAR(32)  NOT NULL COMMENT 'CHAT/SELECTION_ASK/SUMMARIZE/TRANSLATE/COLLECT_LINKS',
  prompt_tokens     INT          NOT NULL DEFAULT 0,
  completion_tokens INT          NOT NULL DEFAULT 0,
  cost_micros       BIGINT       NOT NULL DEFAULT 0,
  created_at        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_run_usage_user (user_id, created_at),
  KEY idx_run_usage_run (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模型运行用量';

-- 运行上下文：文献、选区、术语命中、模型档案
ALTER TABLE biz_agent_run
  ADD COLUMN context_json JSON NULL COMMENT '文档动作上下文：paperId/selection/glossaryHits/modelProfileId';
```

外键：`biz_project_glossary.project_id → biz_project`、`source_paper_id → biz_paper`；`biz_document_translation.paper_id → biz_paper`；`biz_document_translation_segment.translation_id → biz_document_translation`；`biz_document_link.paper_id → biz_paper`；`biz_run_usage.user_id → sys_user`。`model_profile_id` 因存在"平台档案 0"与可空语义，按【业务键】由应用层校验。

## 6. 用量与计费规则

1. 估算公式：`prompt = 文档字符 / 1.6 + 选区 + 历史摘要 + 术语表`；`completion` 按动作给默认上限（总结 2k、翻译 1.2×源文、问答 1k）。
2. 阈值默认 8000 token，可在设置中调整；超阈值必须携带 `confirmOverBudget=true` 才能执行，否则返回 `42210`。
3. `bill_source` 判定：请求携带自有档案 → `BYOK`，不扣平台积分；否则 `PLATFORM`，按现有额度服务扣减。
4. 流式过程每累计 200 token 推送一次 `usage_delta`；超出预算自动暂停，允许续跑。
5. 翻译/总结命中缓存（同文献、同语言、同术语表版本、同模型签名）直接返回，不重复计费。

## 7. 纵向切片与验收门槛

| 切片 | 内容 | Gate |
|---|---|---|
| S0 契约与基建 | V11 迁移、ModelProfile + AES-GCM、RunUsage、估算接口、功能标记约定 | 编译启动；Swagger 可见；单测覆盖加解密与估算 |
| S1 模型切换与 BYOK | 设置页档案 CRUD + 连通性测试、会话模型选择器、账单展示 | 平台 Key 与自有 Key 两条链路都可答；积分只在前者扣减 |
| S2 术语表与重述 | 术语 CRUD、命中重述、回答标注、纠正回写 | 同一缩写两种含义的用例回答正确并标注 |
| S3 选区提问（PDF） | 阅读器浮层、页码/坐标定位、上下文构造 | 引用可跳转原文页码；越权选区返回 403 |
| S4 总结全文 | 复用摘要表、长任务转后台、任务中心通知 | 30 页 PDF 全流程；断线后从 run 详情恢复 |
| S5 翻译与链接 | 段落翻译、双语对照、续译、链接提取去重 | 同参数重复请求不重复计费；链接去重正确 |
| S6 docx 段落级 | 上传解析、标题路径与段落定位、选区提问 | docx 段落提问定位正确；不支持格式返回 40004 |
| S8 模型添加与快速切换（增量） | 共享「自定义模型」弹窗（含完整 URL 开关）、输入区模型切换面板、新建后自动选中 | 一次配置后可在多个模型间切换；添加成功即生效且不回归 S1 计费分流 |

每片收尾按 `fullstack-scaffold` 的 Gate 模板汇报：做了什么 / 证据 / 待确认；前端新增入口必须带功能标记。

## 8. 前端改造与功能标记

- 标记规范：入口元素加 `data-feature="agent.summarize"` 等属性，并在组件顶部注释同名标记；统一登记到 `frontend/src/config/features.ts`。
- 建议标记位：`agent.summarize`、`agent.translate`、`agent.selectionAsk`、`agent.collectLinks`、`model.switcher`、`model.add`、`model.byok`、`model.apiDemo`、`glossary.panel`、`usage.badge`。
- 模型相关前端复用两个共享组件：`components/model/ModelProfileDialog.vue`（添加/编辑弹窗，设置页与对话页共用）与 `components/model/ModelPicker.vue`（输入区切换面板），避免多处维护同一套表单与切换逻辑。
- 助手页与阅读器浮层共用同一套会话、运行与引用组件，避免两套实现。
- 后续页面美化/裁剪时按标记定位；后端接口不依赖具体页面结构。

## 9. 演示与回归

- 新增 `scripts/check-agent.ps1`：模型切换 → 选区提问 → 总结（后台）→ 翻译（缓存命中）→ 收集链接 → 越权与超预算拦截。
- Mock 模式：不配置任何 Key 也可完整演示，界面标注"离线模拟"；真实模式用 BYOK 档案演示"积分不变、只记用量"。
- 现有 `check-auth / check-project / check-assistant` 必须保持全绿。

## 10. 风险与待确认

| 风险/问题 | 说明 | 建议 |
|---|---|---|
| docx 解析依赖 | 需引入 Apache POI，属于新依赖 | 实现前确认；如不允许则 Word 先占位 |
| 长文上下文 | 全文直塞 token 成本高 | 分层摘要 + 分块翻译 + 预算暂停 |
| BYOK 密钥轮换 | 用户换 Key 后旧密文需清理 | 更新即覆盖，删除档案即清除密文 |
| 平台价格维护 | 单价来源未定 | 先用配置默认值，管理端维护列为 P1 |
| 多模型联动 | 本期只预留 | 工具协议保留 `modelProfileId` 参数位 |
| 前端改版 | 页面可能大幅调整 | 功能标记 + 接口解耦，改版前先核对标记清单 |
