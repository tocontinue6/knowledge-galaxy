# Agent 功能全面报告：向量检索、图谱基座与混合编排

> 版本：V1.0（2026-12-18）
> 范围：ResearchOS 科研助手（Agent）后端编排、检索、图谱接入、证据与引用、前端交互
> 依据：当前仓库代码逐文件审计 + dev 环境 E2E 实测
> 说明：本文只描述已落地的实现；未实现或与规则存在偏差的部分单列在 §10。

---

## 0. 结论摘要

1. **向量库不是独立数据库**：当前以 MySQL `biz_paper_chunk.embedding`（float32 BLOB）为主存储，应用层做余弦扫描；Qdrant 为可选外部向量库，故障自动回退本地扫描。
2. **检索是双路召回**：MySQL FULLTEXT（ngram）+ 向量，按 0.6/0.4 加权；无查询向量时自动降级为纯关键词。
3. **项目没有接入 Neo4j**：全仓库仅需求文档提到 Neo4j，代码与依赖中均无 Neo4j。知识图谱是「MySQL 节点表 + 关系表 + 证据表 + 版本快照表 + 服务层图算法」。
4. **Agent 已从固定工具序列升级为混合编排**：模型在白名单内出计划，规则兜底；新增 6 个图谱只读工具，工具总数 16 个。
5. **回答具备证据分级**：原文分块、知识、关系、关系证据四类统一融合；结论标注 `FACT / SYNTHESIS / INFERENCE`，`FACT` 缺少原文分块依据时服务端自动降级。
6. **引用支持关系维度**：V27 给 `biz_citation` 增加 `relation_id`、`evidence_type`，关系引用走四条校验。
7. **E2E 三条路径通过**：项目知识问答、两篇论文方法对比、关系追溯；共 14 条断言、6 条引用。

---

## 1. 术语与边界

| 术语 | 本文含义 |
|---|---|
| 分块（chunk） | 文献解析后按页/段切分的文本单元，带页码与章节标题，是引用与向量化的基本单位 |
| 知识（knowledge） | 从文献抽取并经审核的结论/方法/实体，存放在 `biz_knowledge_item` |
| 关系（relation） | 两个知识节点之间的有向边，存放在 `biz_knowledge_relation` |
| 关系证据 | 支撑关系的原文位置与片段，存放在 `biz_knowledge_source` 及关系表的证据字段 |
| 证据融合 | Agent 把工具返回的四类材料按预算、去重、排序后装入模型上下文的过程 |
| 断言（claim） | 回答中的一条实质结论，标注来源属性与证据编号 |

---

## 2. 总体架构

```mermaid
flowchart LR
    U[用户提问] --> C[ConversationService]
    C --> O[AgentOrchestrator]
    O --> P[AgentPlanCoordinator]
    P -->|模型计划| MP[ModelAgentPlanner]
    P -->|规则兜底| RP[RuleAgentPlanner]
    MP --> V[ToolPlanValidator]
    RP --> V
    V --> T[ToolRegistry 16 个工具]
    T --> R[RetrievalService 双路召回]
    T --> K[KnowledgeMatcher 知识召回]
    T --> G[KnowledgeGraphService 图谱读取]
    T --> D[业务只读服务]
    R --> MYSQL[(MySQL: chunk.embedding + FULLTEXT)]
    R -.可选.-> Q[(Qdrant)]
    K --> MYSQL
    G --> MYSQL
    T --> F[EvidenceFusionService]
    F --> LLM[模型生成]
    LLM --> A[AnswerParser 断言与引用]
    A --> DB[(biz_message / biz_citation / biz_agent_run)]
    O --> SSE[SSE 事件流]
    SSE --> FE[前端 ChatWorkspace]
```

分层职责：

| 层 | 负责 | 不负责 |
|---|---|---|
| `AgentOrchestrator` | 运行状态机、阶段推进、工具执行、证据融合、生成、引用落库、SSE | 具体检索算法 |
| `AgentPlanCoordinator` | 模型计划/规则计划选择、校验、降级 | 执行工具 |
| `ToolRegistry` | 工具注册、参数协议、调用上限、参数解析 | 业务查询 |
| `RetrievalService` | 分块双路召回、知识召回、上下文构建 | 生成回答 |
| `EvidenceFusionService` | 四类证据去重、排序、预算、冲突、充分性 | 调用模型 |
| `AnswerParser` | 断言解析、`FACT` 降级、引用编号映射 | 生成断言 |
| `KnowledgeGraphService` | 图谱读写、路径、邻域、版本 | Agent 编排 |

---

## 3. 向量化与向量数据库

### 3.1 存储模型

| 项 | 实现 |
|---|---|
| 向量主存储 | `biz_paper_chunk.embedding`，float32 小端字节序列（BLOB） |
| 向量模型名 | `biz_paper_chunk.embedding_model`，与向量同批写入，便于识别过期向量 |
| 文本索引 | `FULLTEXT KEY ft_biz_paper_chunk_text (chunk_text) WITH PARSER ngram` |
| 维度 | 由向量模型决定，查询向量与库内向量维度不一致的分块直接跳过 |
| 外部向量库 | Qdrant，可选；集合默认 `paper_chunks`，余弦距离 |

结构来源：[V1__schema.sql](../database/migration/V1__schema.sql)、[V15__model_profile_embedding.sql](../database/migration/V15__model_profile_embedding.sql)。

### 3.2 向量生成管线

```mermaid
flowchart LR
    A[文献解析完成/手动重建] --> B[EMBEDDING 任务]
    B --> C[EmbeddingClientResolver]
    C -->|用户设置向量来源| D[BYOK 向量档案]
    C -->|未设置| E[平台默认 Embedding]
    D --> F[EmbeddingService]
    E --> F
    F -->|每批 25 条，单条截断 3000 字| G[embedBatch]
    G --> H[UPDATE biz_paper_chunk.embedding]
    H --> I[VectorStore.upsert]
    I -->|local| J[仅落库]
    I -->|qdrant| K[写入 Qdrant，失败仅告警]
```

要点：

- 查询与建库必须同源：`EmbeddingClientResolver` 按用户解析「用作向量来源」的档案，未设置则用平台默认；解析失败回退默认。
- 单批 25 条、单条最多 3000 字符，是百炼接口限制下的保守值。
- 向量先落数据库（主存储），再同步外部索引；外部写入失败不影响任务成功。
- 向量来源切换后必须重建，否则新旧向量不可比。
- 代码：[EmbeddingService.java](../backend/src/main/java/com/researchos/retrieval/embedding/EmbeddingService.java)、[EmbeddingClientResolver.java](../backend/src/main/java/com/researchos/retrieval/embedding/EmbeddingClientResolver.java)。

### 3.3 本地向量库（默认）

[LocalVectorStore.java](../backend/src/main/java/com/researchos/retrieval/vector/LocalVectorStore.java)：

- 按项目读取最多 `max-scan-chunks`（默认 50000）条带向量的分块；
- 归一化后计算余弦，只保留 `cosine > 0`，按分数降序取前 `limit`；
- 维度不一致或零向量直接跳过；
- 达到扫描上限写 WARN，提示切换 Qdrant。

适用：单项目几万条分块以内的规模；优点是零外部依赖、可解释、易排查。

### 3.4 Qdrant 向量库（可选）

[QdrantVectorStore.java](../backend/src/main/java/com/researchos/retrieval/vector/QdrantVectorStore.java)：

- 启动条件：`app.vector.provider=qdrant`；
- 首次使用按查询向量维度创建集合，距离函数 `Cosine`；
- 检索带 `projectId` 过滤，避免跨项目串数据；
- 检索结果按 chunk 主键回查数据库，过滤已删除分块并补齐最新文本，降低向量点残留影响；
- 任何异常（连接失败、超时、集合不存在）自动回退 `LocalVectorStore`，告警 60 秒最多一次；
- 写入失败只告警，不阻断向量生成任务。

### 3.5 配置

| 配置 | 默认 | 说明 |
|---|---|---|
| `app.vector.provider` | `local` | `local` / `qdrant` |
| `app.vector.qdrant-url` | `http://127.0.0.1:6333` | Qdrant REST 地址 |
| `app.vector.collection` | `paper_chunks` | 集合名 |
| `app.vector.dimension` | `1024` | 兜底维度，实际以查询向量维度为准 |
| `app.vector.timeout-ms` | `3000` | Qdrant 连接/读取超时 |
| `app.vector.max-scan-chunks` | `50000` | 本地扫描上限 |
| `VECTOR_PROVIDER` / `QDRANT_URL` / `VECTOR_MAX_SCAN_CHUNKS` | - | 环境变量入口 |

### 3.6 现状与限制

- BLOB 全表扫描是 O(N)；项目分块量增长后需要 Qdrant 或 ANN 索引。
- Qdrant 删除同步尚未实现，依赖检索时回查过滤；长期运行建议补删除/重建入口。
- 维度变更后旧向量只会被「维度不一致」跳过，不会自动清理；需要显式重建。

---

## 4. 检索链路

### 4.1 双路召回

[RetrievalService.java](../backend/src/main/java/com/researchos/retrieval/RetrievalService.java)：

| 步骤 | 实现 |
|---|---|
| 权限 | `ProjectAccessGuard` 前置校验项目访问权 |
| 关键词召回 | `KeywordStore` 走 MySQL FULLTEXT（ngram），取 `topK × 3` 候选 |
| 向量召回 | `VectorStore.search`，同一候选上限 |
| 融合 | 以 `CHUNK:{chunkId}` 去重，分数 = `0.6 × 向量分 + 0.4 × 关键词分` |
| 知识召回 | `KnowledgeMatcher` 按分词相关度召回已审核知识，单独计分 |
| 降级 | 无向量或查询向量生成失败 → 只用关键词分，响应标记 `KEYWORD_ONLY` |
| 上下文 | 按分数排序取前 `topK`（上限 20），拼接到 3000 字预算 |

其它约束：

- 分块查询一律经 `biz_project_paper`，保证项目隔离；
- 选区提问可传 `paperIdFilter`，只取所选文献分块，知识仍按项目召回；
- 引用只来自分块，知识用于补充上下文。

### 4.2 知识召回（本次新增）

[KnowledgeMatcher.java](../backend/src/main/java/com/researchos/knowledge/KnowledgeMatcher.java)：

- 英文按词、中文按二元组切分，过滤停用词；
- 标题命中权重 3、正文命中权重 1，按项目内相对得分归一；
- 只召回 `review_status='APPROVED' AND deleted=0` 且属于当前项目的知识；
- 替代了原先「整串 LIKE」的召回方式，避免问句与知识标题措辞不一致时零命中。

### 4.3 阈值校准

E2E 发现混合检索分常见区间为 0.05~0.10，原 `min-score=0.15` 会把有证据的问题误判为「资料不足」。默认已调整为 `0.02`，配置项为 `app.agent.evidence.min-score`。

### 4.4 检索接口

`GET /api/v1/projects/{projectId}/retrieval/preview` 返回：

- 模式：`HYBRID` / `KEYWORD_ONLY`；
- `degraded`、`vectorReady`、`elapsedMs`；
- `items`：类型、论文/知识编号、页码、分数、文本；
- `context`：拼装后的上下文。

### 4.5 与业务规则的偏差

规则要求检索硬条件包含「所属图谱版本 `publish_status='PUBLISHED'`」。当前 `KnowledgeMatcher` 与图谱工具只校验 `review_status='APPROVED'`，**未校验版本发布状态**。这属于待补齐项，见 §10。

---

## 5. 图谱基座与「Neo4j 对齐」说明

### 5.1 事实澄清

- 代码、`pom.xml`、`application.yml` 中均无 Neo4j 依赖或连接配置；
- 全仓库唯一出现 `neo4j` 的位置是《ResearchOS 项目建设需求文档.md》；
- 当前图谱是**关系型图谱**：MySQL 存节点、边、证据与版本，应用层做遍历与路径搜索；
- 因此本文所说的「基座对齐」指**数据模型与图语义对齐**，不是与 Neo4j 实例对接。

### 5.2 数据模型

| 图概念 | 表 | 关键字段 |
|---|---|---|
| 节点 | `biz_knowledge_item` | `project_id`、`title`、`content`、`knowledge_type`、`review_status`、`confidence` |
| 边 | `biz_knowledge_relation` | `source_knowledge_id`、`target_knowledge_id`、`relation_type`、`label`、`confidence`、`paper_id`、`evidence_text`、`review_status` |
| 节点证据 | `biz_knowledge_source` | `knowledge_id`、`paper_id`、`chunk_id`、`page_number`、`evidence_text` |
| 关系证据 | 关系表证据字段 + V24 扩展 | `evidence_page`、`evidence_chunk_id`、`judgment_type`（`EXPLICIT` / `INFERRED`） |
| 版本快照 | `biz_knowledge_graph_version` | `publish_status`（`DRAFT` / `PUBLISHED`）、版本对比与恢复 |

- 节点与关系分别审核；关系类型不锁定枚举，`relation_type` 为自由字符串，`label` 可为空。
- 关系表默认 `review_status='APPROVED'`，但新抽取流程会落 `PENDING`，由人工审核。

### 5.3 图算法

| 能力 | 实现 | 约束 |
|---|---|---|
| 项目图加载 | `KnowledgeGraphService.graph()` | 按项目取节点与关系，支持类型/审核状态/视图过滤 |
| 邻域 | `graph()` 指定 `nodeId` + `depth` | 1~2 跳，返回完整边语义与证据 |
| 路径 | `GraphPathFinder` BFS | 只走 `APPROVED` 边；深度 2~5（默认 4）；路径 1~10（默认 5）；单次最多 20000 次扩展，超限标记 `truncated` |
| 关系详情 | `relationDetail()` | 关系语义、置信度、判断方式、多份原文证据 |
| 跨论文 | `GraphExplorationService` | 按实体聚合不同论文的提及、方法与结论 |
| 版本 | `KnowledgeGraphVersionService` | 快照、对比、恢复；同项目最多一个已发布版本 |

### 5.4 Agent 图谱工具映射

| 工具 | 作用 | 参数 | 单次上限 |
|---|---|---|---|
| `search_entities` | 按关键词检索已审核实体 | `query`、`knowledgeType`（可空，未登记时忽略）、`limit` | 2 |
| `get_entity_neighborhood` | 读取 1~2 跳子图 | `knowledgeId` 或 `entityName`、`depth`、`relationType`（自由文本） | 2 |
| `find_relation_paths` | 两实体间可验证路径 | `sourceId/sourceName`、`targetId/targetName`、`maxDepth`、`maxPaths` | 1 |
| `get_relation_detail` | 单条关系完整语义与证据 | `relationId` | 2 |
| `explore_cross_paper` | 实体在其他论文中的提及与不同结论 | `knowledgeId` 或 `entityName` | 1 |
| `list_entity_evidence` | 实体原文证据与页码 | `knowledgeId` 或 `entityName`、`limit` | 2 |

实现约束：

- 不限定关系类型枚举，未登记类型原样透传；
- `search_entities` 复用 `KnowledgeMatcher`，避免为一次检索加载全图；
- 实体名称按项目内相关度解析；解析不到返回可读失败，不抛异常；
- 所有工具只读，不写图谱；跨项目访问由项目校验拒绝。

### 5.5 与 Neo4j 概念对照

| Neo4j | 当前实现 | 差异 |
|---|---|---|
| Node | `biz_knowledge_item` 一行 | 无原生图存储，节点属性即列 |
| Label | `knowledge_type` | 单标签字符串，非多标签 |
| Relationship | `biz_knowledge_relation` 一行 | 有向边，支持自环校验与应用层约束 |
| Relationship Type | `relation_type` + `label` | 不锁定枚举 |
| Property | 表字段 | 结构化字段，非任意键值 |
| Path | `GraphPathFinder` BFS | 深度/路径/扩展次数受限 |
| Index | B-tree 组合索引 + FULLTEXT | 无图原生索引、无 Cypher |
| Transaction | Spring 事务 | 跨表写入同一事务 |

### 5.6 若要迁移 Neo4j（未实施）

建议路线，不在本期范围：

1. 明确图查询需求是否超出「邻域 + 路径 + 关系详情」；当前需求未超出。
2. 建节点/边标签与属性映射，保留 MySQL 为主存储，Neo4j 作为读模型。
3. 以任务方式全量回填 + 增量双写，校验节点数、边数、证据数一致。
4. 将 `graph()`、路径、邻域替换为 Cypher 查询，保留现有服务接口不变。
5. 灰度切换读流量，保留 MySQL 回退路径与对账任务。

当前不建议迁移：图规模与查询复杂度都在关系型可承受范围内，引入 Neo4j 会增加运维与一致性成本。

---

## 6. Agent 新增能力

### 6.1 混合编排

[AgentPlanCoordinator.java](../backend/src/main/java/com/researchos/agent/plan/AgentPlanCoordinator.java)：

```mermaid
flowchart TD
    A[开始] --> B{开关/离线/无客户端}
    B -->|是| R[规则计划]
    B -->|否| C{COMPARE / LITERATURE}
    C -->|是| R
    C -->|否| D[模型生成计划 JSON]
    D --> E{解析成功?}
    E -->|否| F{还有重试?}
    F -->|是| D
    F -->|否| R
    E -->|是| G[占位词归一 + 白名单校验]
    G -->|失败| F
    G -->|通过| H{耗时超限?}
    H -->|是| R
    H -->|否| I[模型计划]
```

- 计划最多 6 步；模型调用超时 3 秒；解析失败重试 1 次；
- 模型只能从白名单选工具，参数有类型/枚举/范围校验；
- `COMPARE` / `LITERATURE_ANALYSIS` 固定走规则计划：模型无法提供可靠文献 ID，实测会导致零证据；
- 降级时 `plan_ready` 事件带 `degraded=true`，前端显示「已降级」。

### 6.2 工具集（16 个）

基础 10 个：`get_project_context`、`list_project_papers`、`get_paper_detail`、`get_paper_chunks`、`search_knowledge`、`search_papers`、`get_citation_evidence`、`get_task_status`、`create_knowledge_draft`、`save_research_note`。

图谱 6 个：见 §5.4。

统一约束：

- 每个工具声明参数（`ToolParam`）与单次运行调用上限；
- 单次运行还有总工具次数与总耗时预算；
- 写工具需确认，只读工具直接执行；
- 工具结果同时写入 `biz_agent_tool_call`，失败原因持久化。

### 6.3 证据融合

[EvidenceFusionService.java](../backend/src/main/java/com/researchos/agent/evidence/EvidenceFusionService.java)：

| 证据类型 | 来源 | 默认预算（字符） |
|---|---|---|
| 原文分块 | 检索与分块工具 | 2400 |
| 关系 | 图谱工具 | 1800 |
| 知识 | 知识召回 | 1200 |
| 关系证据 | 关系对应的原文 | 600 |
| 总计 | - | 6000 |

- 去重键：分块 `chunkId`、知识 `knowledgeId`、关系 `relationId`、关系证据 `relationId + 来源`；
- 排序：原文分块 > 有原文证据的关系 > 知识 > 无原文证据的关系；
- 超出预算截断并标记 `truncated`；工具预算耗尽标记 `budgetExhausted`；
- 冲突检测：同一对实体存在方向/语义互斥关系，或不同论文结论相反，输出 `conflicts`；
- 充分性：实际进入上下文的分块数小于 `min-hits`，或最高分低于 `min-score`，标记 `insufficient`。

### 6.4 结构化断言与引用

- 提示词要求回答末尾输出 `claims`，每条断言标注 `FACT / SYNTHESIS / INFERENCE` 与证据编号；
- `FACT` 必须引用原文分块；缺少分块依据的 `FACT` 由服务端降级为 `SYNTHESIS` 并标记 `downgraded`；
- 引用解析：`[n]` → 上下文第 n 条；`[R]` → 关系引用；`[E]` → 关系证据；
- `biz_citation` 支持 `evidence_type=CHUNK/RELATION` 与 `relation_id`；
- 关系引用四条校验：项目匹配、关系已审核、引文可溯源、`paper_id` 可解析；解析不到论文的关系不落引用表，只保留在证据面板。

### 6.5 SSE 事件

| 事件 | 时机 | 主要载荷 |
|---|---|---|
| `run_started` | 运行创建 | `runId`、`conversationId` |
| `agent_status` | 阶段切换 | `stage`、`label` |
| `plan_ready` | 计划确定 | `planner`、`degraded`、`steps` |
| `tool_started` / `tool_completed` | 工具执行 | 工具名、耗时、`summary`（命中数/节点数/截断/错误） |
| `evidence_ready` | 证据融合后 | 四类计数、`insufficient`、`truncated`、`conflicts`、`relations` |
| `content_delta` | 生成中 | 增量文本 |
| `answer_claims` | 正文后 | 断言列表与降级标记 |
| `citation` | 引用落库 | 论文/页码/段落/关系、证据类型 |
| `glossary_restated` | 术语重述 | 命中的项目术语 |
| `run_completed` / `run_failed` | 结束 | 状态、错误码、消息 |

### 6.6 前端

| 能力 | 组件 |
|---|---|
| 图谱证据 Tab：四类计数、证据不足/截断/预算/冲突提示、关系卡片与图谱跳转 | `GraphEvidencePanel.vue` |
| 工具计划与降级徽章、单次命中摘要 | `AgentTracePanel.vue` |
| 结论依据：事实/归纳/推断 + 降级提示 | `MessageBubble.vue` |
| 关系引用样式与跳转 | `CitationPanel.vue` |
| 侧栏 Tab、关系跳转、运行详情回放 | `ChatWorkspace.vue`、`useChatRun.ts` |

---

## 7. 一次问答的端到端时序

```mermaid
sequenceDiagram
    participant U as 用户
    participant API as Conversation API
    participant O as Orchestrator
    participant P as PlanCoordinator
    participant T as Tools
    participant F as EvidenceFusion
    participant L as LLM
    participant DB as MySQL

    U->>API: POST /conversations/{id}/messages
    API->>O: 创建运行（RUNNING）
    O-->>U: run_started
    O->>O: 术语重述
    O->>P: 生成工具计划
    P-->>O: ToolPlan（模型/规则）
    O-->>U: plan_ready
    loop 每个工具
        O->>T: 执行（参数、预算、超时）
        T->>DB: 检索/图谱/业务查询
        T-->>O: ToolResult
        O-->>U: tool_started / tool_completed
    end
    O-->>U: agent_status(FUSING)
    O->>F: 融合四类证据
    F-->>O: EvidenceBundle
    O-->>U: evidence_ready
    O->>L: 生成回答（证据上下文 + 约束）
    L-->>O: 正文 + claims
    O-->>U: content_delta
    O->>O: 解析断言、FACT 降级
    O-->>U: answer_claims
    O->>DB: 写 message、citation、run 轨迹
    O-->>U: citation / run_completed
```

---

## 8. 配置与开关

| 配置 | 默认 | 作用 |
|---|---|---|
| `app.agent.planner.enabled` | `true` | 关闭后完全使用规则计划 |
| `app.agent.planner.timeout-ms` | `3000` | 模型计划耗时上限 |
| `app.agent.planner.max-steps` | `6` | 工具计划最大步数 |
| `app.agent.planner.max-retry` | `1` | 计划解析重试次数 |
| `app.agent.execution.max-tools` | 见实现 | 单次运行工具总次数预算 |
| `app.agent.execution.max-tool-millis` | 见实现 | 单次运行工具总耗时预算 |
| `app.agent.evidence.total-chars` | `6000` | 证据总预算 |
| `app.agent.evidence.min-hits` | `1` | 最少分块数 |
| `app.agent.evidence.min-score` | `0.02` | 证据分阈值（已按真实分布校准） |
| `app.vector.provider` | `local` | 向量库实现 |
| `MODEL_EMBEDDING_MODEL` / `MODEL_EMBEDDING_DIM` | - | 平台向量模型与维度 |
| `AGENT_USAGE_THRESHOLD_TOKENS` | `8000` | 长文预算确认阈值 |

---

## 9. 测试与验收

| 项 | 结果 |
|---|---|
| 新增单测 | 49 个，全部通过（检索匹配、计划校验、图谱工具、证据融合、断言解析、关系引用、计划协调） |
| 后端全量单测 | 通过 |
| 前端类型检查 / 构建 | 通过 |
| V27 迁移 | 空库重放 27 个脚本成功；dev 库 `version=27, success=1` |
| E2E-1 项目知识问答 | 通过：MODEL 计划 4 步，3 分块 + 2 知识，1 FACT + 3 SYNTHESIS |
| E2E-2 两篇论文对比 | 通过：RULE 计划含文献列表与两篇详情，4 分块，引用 2 篇不同论文 |
| E2E-3 关系追溯 | 通过：3 分块 + 3 知识 + 1 条 `PART_OF` 关系，3 条引用 |

E2E 期间修复的 4 个问题：

1. `min-score=0.15` 误判证据不足 → 改为 `0.02`；
2. 模型把「用户问题关键词」当检索词 → 计划协调器替换真实问句；
3. 模型无法给文献 ID → 对比/分析固定规则计划；
4. 旧后端进程未退出导致命中旧代码 → 启动前清理同名 Java 进程。

---

## 10. 风险、限制与建议

| 级别 | 问题 | 影响 | 建议 |
|---|---|---|---|
| 高 | 检索未校验图谱版本 `publish_status='PUBLISHED'` | 未发布版本的知识可能进入回答，与规则 §3.1 不一致 | 在 `KnowledgeMatcher` 与图谱工具查询中补版本过滤 |
| 中 | 规则文档 SSE 事件清单未登记新增的 3 个事件 | 契约文档与实现不一致 | 在 `.trae/rules/规则.md` §4 与 §11 登记 |
| 中 | BLOB 全表扫描 | 分块量增长后检索变慢 | 评估 Qdrant 或向量索引 |
| 中 | Qdrant 删除同步缺失 | 向量点残留，依赖回查过滤 | 补删除/重建入口与对账任务 |
| 中 | 历史运行回放工具明细无命中摘要 | 仅历史查看，实时不受影响 | 将摘要写入 `biz_agent_tool_call` |
| 低 | 模型仍偶发把归纳标成 `FACT` | 服务端已降级，不影响事实性 | 优化提示词与 few-shot |
| 低 | 关系类型未锁定 | 有利于演进，但前端展示依赖 `label`/原值 | 后续调研后再定枚举与视图分类 |
| 低 | 无 Neo4j | 当前规模无必要；复杂图查询会受限 | 需求超出邻域/路径时再评估迁移 |

---

## 11. 文件索引

### 后端

| 模块 | 文件 |
|---|---|
| 编排 | `agent/AgentOrchestrator.java`、`agent/AgentRunService.java` |
| 计划 | `agent/plan/AgentPlanCoordinator.java`、`ModelAgentPlanner.java`、`RuleAgentPlanner.java`、`ToolPlanValidator.java`、`PlannerProperties.java` |
| 工具 | `agent/tool/ToolRegistry.java`、`GraphToolset.java`、`AgentTool.java`、`ToolParam.java`、`ToolArgs.java`、`ToolContext.java` |
| 证据 | `agent/evidence/EvidenceItem.java`、`EvidenceBundle.java`、`EvidenceFusionService.java`、`EvidenceProperties.java` |
| 回答 | `agent/answer/AnswerParser.java`、`agent/dto/ClaimView.java` |
| 检索 | `retrieval/RetrievalService.java`、`retrieval/embedding/*`、`retrieval/vector/*`、`knowledge/KnowledgeMatcher.java` |
| 图谱 | `graph/KnowledgeGraphService.java`、`GraphPathFinder.java`、`GraphExplorationService.java`、`KnowledgeGraphVersionService.java` |
| 引用 | `citation/CitationService.java`、`conversation/Citation.java` |
| 迁移 | `database/migration/V27__agent_relation_citation.sql` |

### 前端

| 模块 | 文件 |
|---|---|
| 事件与状态 | `request/sse.ts`、`composables/useChatRun.ts`、`types/assistant.ts` |
| 工作区 | `views/assistant/components/ChatWorkspace.vue` |
| 证据与轨迹 | `GraphEvidencePanel.vue`、`AgentTracePanel.vue` |
| 回答与引用 | `MessageBubble.vue`、`CitationPanel.vue` |

### 文档

- 《Agent 功能完善设计-最终版.md》
- 《Agent 功能完善设计-初版.md》
- 本文
