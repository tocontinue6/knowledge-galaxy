# ResearchOS Agent 功能完善设计（初版）

**文档版本：** V0.1（初版，待确认）
**依据文档：** 《ResearchOS 项目建设需求文档》V1.0（下称"需求文档"）
**审计基线：** 当前代码库 `knowledge-galaxy`（后端 Spring Boot 4.1.3 + Java 17，前端 Vue 3 + TS）
**设计范围：** 仅 Agent 交互与检索能力（需求文档 4.7 / 4.8 / 4.9 / P2，及 7.4 可解释性）
**不在本次范围：** 知识抽取流水线改造、实体消歧算法、审核中心 UI、图数据库引入（分别对应 P1 / P3 / P4 / P5）

---

## 0. 文档说明

本文档先回答三件事：

1. 现有 Agent 到底做了什么（以代码为准，不按规划推测）。
2. 与需求文档 4.7 / 4.8 / 4.9 的差距是哪几条，分别影响什么。
3. 用什么方案补齐，方案之间怎么取舍，哪些点必须由用户拍板。

初版只给结论与方案取舍，不给完整接口字段与类清单；确认第 8 节待确认项后，再出最终版（契约、类清单、迁移脚本、提示词、验收用例）。

---

## 1. 现状审计

### 1.1 一次 Agent 问答的真实链路

```
ChatWorkspace.vue → POST /api/v1/conversations/{id}/messages
  → ChatService.send()
      · EffectiveModelResolver 解析模型档案并写入运行快照
      · IntentDetector.detect(input) 关键词判意图（6 类）
      · insert biz_message(USER) + biz_message(ASSISTANT, STREAMING)
      · insert biz_agent_run(PENDING) → 线程池异步执行
  → AgentOrchestrator.execute(runId, roleCode)
      PLANNING → 工具阶段 RUNNING → 术语重述 RESTATING → 生成 GENERATING
      → 引用校验 VALIDATING → 用量记账 → 分片伪流式推送 → COMPLETED
  → 前端 useChatRun.ts 订阅 GET /api/v1/agent/runs/{runId}/events（SSE）
```

关键事实（与规划文档不一致处已标注）：

| 事实 | 代码位置 | 说明 |
|---|---|---|
| 工具选择是**固定序列**，不是模型自主选工具 | [AgentOrchestrator.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/agent/AgentOrchestrator.java#L213-L243) | `runTools()` 按 agentType 分支硬编码调用顺序；`ToolRegistry.invoke()` 只在编排器内部被调用 |
| 意图只有 6 类关键词规则 | [IntentDetector.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/agent/tool/IntentDetector.java) | QA / LITERATURE_ANALYSIS / COMPARE / KNOWLEDGE_WRITE / TASK_STATUS / SELECTION_ASK |
| 对话是"先生成完整答案，再按 40 字切片推送" | AgentOrchestrator#streamAnswer | 非模型原生 token 流；单次 `client.complete()` |
| 工具只有 10 个，全部围绕文献与知识条目 | [ToolRegistry.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/agent/tool/ToolRegistry.java#L56-L79) | 8 只读 + 2 待确认写；**没有任何图谱类工具** |
| `search_knowledge` 忽略查询词 | ToolRegistry#L190-L204 | 实际返回"项目最新 5 条已审核知识"，与用户问题无关也会进入上下文 |
| 证据上下文只有"分块 + 知识条目" | [RetrievalService.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/retrieval/RetrievalService.java) | 双路召回（关键词 0.4 + 向量 0.6）+ 知识 LIKE 召回；上下文预算 3000 字；**关系不参与召回** |
| 引用只认 chunk | [CitationService.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/citation/CitationService.java) | 五条校验；模型无有效引用时回退前 3 条分块引用；`biz_citation` 无 relation 字段 |
| SSE 事件固定 7 类 | [AgentEventPublisher.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/agent/AgentEventPublisher.java) | run_started / agent_status / tool_started / tool_completed / content_delta / citation / glossary_restated / run_completed / run_failed |
| 工具元数据只有 5 个字段 | [AgentTool.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/agent/tool/AgentTool.java) | name / label / description / write / requiresConfirmation；无参数 schema、无超时、无预算 |
| 所有工具调用都留痕 | [AgentRunService.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/agent/AgentRunService.java#L149-L171) | `biz_agent_tool_call` 记录输入摘要、状态、耗时、错误 |

### 1.2 已有可复用资产（不要重复建设）

| 能力 | 位置 | 现成接口/方法 | Agent 可直接复用 |
|---|---|---|---|
| 多视图图谱查询 | [KnowledgeGraphService.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/graph/KnowledgeGraphService.java#L113-L255) | `graph(view, keyword, nodeId, depth(1-2), relationType, paperId, includePendingRelations, limit)` | 是（实体检索、局部子图） |
| 关系路径搜索 | [GraphExplorationService.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/graph/GraphExplorationService.java#L87-L131) | `paths(sourceId, targetId, maxDepth≤5, maxPaths≤10)`；只遍历 APPROVED | 是（多跳溯源） |
| 跨论文证据 | 同上 `crossPaper(knowledgeId)` | 5 组：同实体提及 / 相关方法 / 相似问题 / 不同结论 / 相同数据集 | 是（跨论文检索） |
| 关系详情与多份证据 | `KnowledgeGraphService.relationDetail(relationId)` | 关系 + `biz_knowledge_source` 多条证据 | 是（证据追溯） |
| 知识实体/关系类型注册表 | [KnowledgeTypes.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/knowledge/KnowledgeTypes.java)、[KnowledgeRelationTypes.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/graph/KnowledgeRelationTypes.java) | 34 种实体类型、30 种关系类型（AI 只允许 7 种） | 仅作现状说明；本期 Agent **不复用其归一化能力**，类型原样透传 |
| 研究空白分析 | [ResearchGapService.java](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/backend/src/main/java/com/researchos/insight/ResearchGapService.java) | `analyze(projectId)` 生成 PENDING 空白并落库、扣额度 | 需改造为只读能力后才可由 Agent 调用 |
| 回答评价 | `biz_answer_feedback` + feedback 包 | 点赞/点踩 | 是（持续改进数据源） |
| 模型调用可观测 | observability 包 | 输入字符数、哈希、耗时、错误码 | 是（工具级埋点） |

### 1.3 前端现状

| 组件 | 职责 | 现状局限 |
|---|---|---|
| [ChatWorkspace.vue](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/frontend/src/views/assistant/components/ChatWorkspace.vue)（1672 行） | 会话列表、消息流、模型选择、用量预估、侧栏三 Tab | 侧栏只有 引用 / 工具轨迹 / 术语；无图谱证据、无关系详情 |
| [useChatRun.ts](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/frontend/src/composables/useChatRun.ts) | SSE 订阅、增量拼接、断线恢复 | 只处理 7 类事件；无 plan / 图谱证据事件 |
| [AgentTracePanel.vue](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/frontend/src/views/assistant/components/AgentTracePanel.vue) | 工具名 + 耗时 + 状态 | 不展示命中数、命中类型、失败原因摘要 |
| [api/agent.ts](file:///d:/AI+PBL%E9%A1%B9%E7%9B%AE%E5%AE%9E%E8%B7%B5/%E5%AE%9E%E8%AE%AD%E9%A1%B9%E7%9B%AE%E4%B8%80/knowledge-galaxy(WeCreate)/knowledge-galaxy/frontend/src/api/agent.ts) | 运行详情 / 取消 / 确认 | 缺少图谱相关查询入口 |

---

## 2. 需求映射与差距清单

> 编号规则：`A-xx` 为本次 Agent 设计要闭环的差距项，后续最终版按此编号逐条给出改造与验收。

| 编号 | 需求文档依据 | 现状 | 差距与影响 |
|---|---|---|---|
| A-01 | 4.7 关键词检索、4.8B 跨论文检索 | `search_knowledge` 忽略查询词取最新 5 条，且结果只进工具留痕、不进入回答上下文；知识实际由 `RetrievalService` 整串 LIKE 召回 | 知识检索既不相关也不生效：整串问句 LIKE 几乎零命中，等于没有知识证据；已修正为词元匹配并接入召回 |
| A-02 | 4.7 知识图谱检索、P2-1~4 | 无任何图谱工具 | Agent 完全无法回答"某方法被哪些论文改进""两者关系是什么" |
| A-03 | 4.7 三类检索互补、P2-7 | 检索只融合向量 + 关键词 + 知识 LIKE | 关系与证据不进入上下文；提示词第 1 节写了"可能还会出现关系类证据"，实际永远不会出现 |
| A-04 | 4.8 多类能力、ADR 0001 混合编排 | 固定工具链 + 6 类关键词意图 | 无法完成"先看三篇再比较""沿方法演化链找源头"等多步任务；与已落地的 ADR 不一致 |
| A-05 | 4.8D 引用要求、7.4 可解释性 | 引用只能是 chunk | 关系类结论无法标注来源；图谱证据无法点回原文，也无法在回答里区分"原文事实 / 归纳"的引用对象 |
| A-06 | 4.8D、10.4 识别证据不足 | 仅当召回为空才走"资料不足"固定文案 | 部分证据、证据冲突、只有弱相关证据时仍会生成确定结论；需求明确要求"识别证据不足而不是编造" |
| A-07 | 7.3 可扩展、7.4 可解释 | 工具无参数 schema、无超时、无单次预算 | 无法升级为模型选工具；一次运行可能无限检索；工具失败无可读降级 |
| A-08 | 4.8D"读取完整关系语义" | 编排器不接触任何关系 | 违反需求硬要求；图谱只服务前端展示，不服务 Agent |
| A-09 | 4.6C 节点详情含"相关 Agent 分析入口"、4.8D | 前端无图谱证据区、无节点跳转 | 回答与图谱两套体验互不相通 |
| A-10 | 4.9 科研分析、P4 | `ResearchGapService` 存在但未接入 Agent，且调用即落库扣额度 | 侧写、冲突、方法演化类问题无入口 |
| A-11 | 4.9"区分原文事实、跨论文归纳和 AI 推断" | 仅靠提示词文本标记 `【原文事实】/【模型归纳】` | 服务端不解析、前端不分区，无法按需求渲染；也无法统计"推断占比" |
| A-12 | 7.4 可解释性 | 工具轨迹只有名称与耗时 | 无法回答"为什么认为两个实体有关系""置信度来自哪些维度" |
| A-13 | 3.1 实体类型、3.2 关系类型 | 现有类型集与需求文档不完全一致；**关系类型与图谱形态的正式方向尚未定稿**（本期明确不做限制） | 不做类型收敛、不做固定映射：Agent 透传后端已有 `relationType`/`label`，未登记类型原样展示、不丢弃、不报错；新增或变更关系类型不需要改 Agent 代码 | 任意关系类型都能进入上下文与证据面板；未登记类型不被过滤、不触发 422 |

**结论：** 现有 Agent 是一条"能用但不够可信"的 RAG 管道。核心问题不是模型能力，而是**证据面太窄（缺图谱）、证据选择不够准（A-01）、证据不足无法识别（A-06）、证据不可解释（A-05/A-12）**。这四项直接决定需求文档 10.4 验收能否通过。

---

## 3. 设计目标与约束

### 3.1 目标

1. Agent 能在一次运行中同时使用**原文分块、已审核知识、图谱关系与证据**四类材料。
2. 每条实质结论都能回溯到原文（chunk）或关系（relation + 证据），并可前端定位。
3. 证据不足、证据冲突、仅有归纳时，回答显式降级，不编造。
4. 工具调用可审计、可限额、可降级；Mock 模式下全链路仍可演示。
5. 新能力以独立模块接入，不改动文献解析、向量检索、图谱审核等既有主链路。

### 3.2 硬约束（来自项目规范与需求文档）

- 项目隔离：所有工具查询必须带 `projectId`，并先过 `ProjectAccessGuard`；不得跨项目。
- 只读优先：Agent 默认只读；写操作必须 `requiresConfirmation` 且落库为 PENDING。
- 知识准入：只有 `APPROVED` 的知识与关系可进入正式回答证据；`PENDING` 只能在"候选线索"语境出现。
- 不重复造轮子：图谱、路径、跨论文、证据表全部复用现有服务与表。
- Mock 可用：无 API Key 时必须能跑通完整演示（规则编排 + Mock 模型）。
- 不破坏现有契约：统一 `Result<T>`、错误码、SSE 事件保持向后兼容（只增不改）。
- 迁移脚本只增不改，新脚本从 V27 起。
- **关系模型暂不定稿**：本期不对"做成哪些关系、以什么形态呈现"作限制；Agent 只消费后端已有字段（`relationType`、`label`、`description`、`evidenceText`、`confidence`、`judgmentType`），不写死枚举、不依赖固定图谱视图。后续方向确定后，再在展示层或独立映射模块接入，不影响本期契约。

---

## 4. 候选方案对比

| 维度 | 方案 A：规则链增强（最小闭环） | 方案 B：混合编排 + 图谱工具集（推荐） | 方案 C：完整对齐 P2/P3/P4 |
|---|---|---|---|
| 编排 | 保留固定工具链，只加分支 | 模型在白名单内选工具与参数，规则兜底（符合 ADR 0001） | 同 B，再加自主多轮 ReAct |
| 工具 | 新增 3~4 个图谱只读工具 | 新增 6 个图谱/证据工具 + 工具协议元数据 | 同 B，再加分析类工具 |
| 证据 | 图谱关系拼进上下文 | 三类证据统一建模 + 关系引用 | 同 B + 冲突/演化专门证据结构 |
| 数据 | 不改表 | 视确认结果：`biz_citation` 增可空列 **或** 新建 `biz_answer_evidence` | 同 B + 置信度校准表 |
| 前端 | 工具轨迹加图谱项 | 证据面板三分类 + 图谱跳转 + 计划轨迹 | 同 B + 图谱内追问入口 + 审核中心 |
| 工作量 | 小 | 中 | 大（超出 Agent 范围） |
| 风险 | 多步任务仍做不到，需求 4.9 无法覆盖 | 编排复杂度上升，需严格预算与降级 | 与 P1/P3 交叉，容易失控 |
| 与 ADR 0001 | 继续偏离 | 对齐 | 超出 ADR |

**建议：采用 B，但按纵切分四期落地**，第一期只做"图谱检索 + 证据融合 + 检索修正"，先把 10.4 的"能利用图谱关系、能提供原文证据"做实，再上混合编排与分析能力。方案 C 中"实体消歧、审核中心、图数据库"不属于 Agent 层，建议交回 P1/P3/P5。

---

## 5. 推荐架构（初版草案，待确认后细化）

### 5.1 分层

```
接口层   ConversationController / AgentRunController（不变，新增只读证据接口）
契约层   AgentEvent（新增事件）、CitationView（扩展）、EvidenceBundle
编排层   AgentPlanner（模型选工具，规则兜底） → ToolExecutor（预算/超时/留痕）
工具层   ExistingTools(10) + GraphTools(6)
证据层   EvidenceFusionService（四类材料去重、排序、预算分配、冲突标记）
生成层   PromptAssembler → ModelClient → AnswerParser（结构化分段 + 引用）
校验层   CitationService（扩展关系引用校验）
```

### 5.2 运行阶段（新增两段，兼容旧字段）

```
PLANNING(意图与工具计划) → TOOLING(工具执行) → FUSING(证据融合)
→ GENERATING → VALIDATING(引用与断言校验) → COMPLETED / WAITING_USER_CONFIRMATION
```

`biz_agent_run.current_stage` 为自由字符串，新增阶段不需要迁移。

### 5.3 新增工具（草案）

| 工具 | 输入 | 复用 | 输出要点 | 限额 |
|---|---|---|---|---|
| `search_entities` | query / knowledgeType?（仅当已登记时下发） / limit | `KnowledgeGraphService.graph`（keyword + 可选类型过滤，不指定 view） | 实体 ID、标题、类型、证据数 | ≤10 |
| `get_entity_neighborhood` | knowledgeId / depth(1-2) / relationType?（自由文本，结果侧匹配） | `graph(nodeId, depth)`（不指定 view） | 节点 + 有向边 + 证据页码/chunk，原样保留 `relationType`/`label` | ≤30 边 |
| `find_relation_paths` | sourceId / targetId / maxDepth≤4 | `GraphExplorationService.paths` | 路径 + 每跳关系语义 | ≤3 条 |
| `get_relation_detail` | relationId | `relationDetail` | 完整语义、置信度、EXPLICIT/INFERRED、多份证据 | 单条 |
| `explore_cross_paper` | knowledgeId | `crossPaper` | 5 组跨论文证据 | 单实体 |
| `list_entity_evidence` | knowledgeId | `KnowledgeSource` 查询 | 每条证据的论文、页码、chunk、审核状态 | ≤8 |

全部只读、全部先过项目权限；默认只返回 `APPROVED` 的知识与关系（这是审核状态约束，与关系类型无关）；关系类型不做白名单过滤，未登记类型原样返回，不用枚举校验拦截。

### 5.4 证据融合规则（草案）

1. 四类材料统一编号 `[n]`，但类型显式标注：`原文|知识|关系|关系证据`。
2. 去重：同一 chunk 只保留一次；同一 relation 的多份证据合并为一条关系块 + 证据列表。
3. 排序：与问题强相关的原文 > 有原文证据的关系 > 知识条目 > 无原文证据的关系；**不按关系类型排序**，未定稿前不做类型优先级。
4. 预算：总预算可配置（默认 6000 字），按 4:3:2:1 分配给原文/关系/知识/关系证据，超预算截断并标记 `truncated`。
5. 冲突检测：不做关系类型枚举判断。只在两类可观察信号命中时标记 `conflict`：① 同一对实体存在方向相反或语义互斥的两条关系（依据关系 `label`/`description` 文本，或后续定稿的冲突字段）；② 同一问题下不同论文给出相反结论。信号不足时宁可不标。
6. 证据不足判定（服务端，不只靠模型）：命中数 < 阈值、仅 INFERRED 关系、仅弱相关知识时，注入"证据不足"约束段。

### 5.5 回答结构（草案）

在保持 `answer` 文本不变的前提下，新增结构化字段：

```json
{
  "answer": "……",
  "claims": [
    { "text": "结论句", "kind": "FACT|SYNTHESIS|INFERENCE", "evidenceRefs": [1, 3] }
  ],
  "citations": [ { "chunkId": null, "paperId": 7, "pageNumber": 4, "quote": "……", "claim": "……" } ],
  "relationsUsed": [ { "relationId": 12, "type": "后端原值", "label": "后端原值，可为空" } ]
}
```

`claims` 与 `relationsUsed` 缺省为空数组，旧模型输出解析失败时退化为纯文本 + citations，不影响现有链路。

### 5.6 数据变更候选（V27，待确认二选一）

- **候选 1（最小）**：`biz_citation` 增可空列 `relation_id BIGINT UNSIGNED NULL`、`evidence_type VARCHAR(16) NULL`；关系引用不新增表，回填 chunk 仍走原逻辑。
- **候选 2（清晰）**：新建 `biz_answer_evidence`（message_id、evidence_type、paper_id、chunk_id、relation_id、knowledge_id、page、text、score），`biz_citation` 保持不变，查询时合并。

两者都不改历史表语义；候选 2 查询更清晰但要双写一段时间。

### 5.7 前端改造点（草案）

| 位置 | 改动 | data-feature |
|---|---|---|
| `useChatRun.ts` | 新增 `plan`、`evidence` 事件处理；`evidence` 按类型分组 | `agent-graph-evidence` |
| `ChatWorkspace.vue` 侧栏 | 由 3 Tab 扩为 4 Tab：引用 / 图谱证据 / 工具轨迹 / 术语 | 同上 |
| 新增 `GraphEvidencePanel.vue` | 关系卡片（类型、方向、置信度、EXPLICIT/INFERRED、证据条数）+ "查看图谱"跳转 | 同上 |
| `AgentTracePanel.vue` | 工具行补命中数、失败摘要、参数摘要（脱敏） | `agent-tool-detail` |
| 回答气泡 | 按 `claims.kind` 分段着色（FACT/SYNTHESIS/INFERENCE 三种弱色标） | `agent-claim-kind` |
| 图谱节点详情 | 增加"问 Agent 这个实体"入口，携带 `knowledgeId` 上下文发起会话 | `graph-ask-agent` |

前端不新增路由；图谱跳转沿用现有图谱页参数。

### 5.8 分期与验收（草案）

| 期 | 内容 | 验收 |
|---|---|---|
| B1 | A-01 检索修正 + 6 个图谱只读工具 + 证据融合 v1 | 问"某方法有哪些改进"能给出关系与原文证据；上下文不再混入无关知识 |
| B2 | A-06/A-11/A-12 证据不足判定、断言结构化、工具轨迹增强 | 无证据/弱证据问题会显式降级；每条结论可点到证据 |
| B3 | A-04 混合编排（Planner + 规则兜底）+ 预算与超时 | 多步任务可完成；Mock 模式仍全流程可跑；单次工具调用 ≤8 次 |
| B4 | A-09/A-10 图谱跳转、实体追问、受控科研分析 | 从回答可跳图谱定位；分析结论带证据且标注推断属性 |

---

## 6. 风险与回滚

| 风险 | 处理 |
|---|---|
| 混合编排后答案不稳定 | Planner 输出严格 JSON + 参数白名单校验；解析失败立即降级固定链；保留开关 `agent.planner.enabled=false` 一键回退 |
| 上下文变长导致成本上升 | 预算硬上限 + 证据条数上限 + 超限截断标记；用量预估接口同步口径 |
| 关系证据把模型带偏（INFERRED 当事实） | 提示词限定关系只能作线索；服务端在 `claims` 校验中拦截"关系被表述为原文事实"的情况 |
| 引用扩展影响旧数据 | 新增列全部可空；旧引用照常读取；前端按 `evidenceType` 缺省为 CHUNK |
| 图谱查询放大 | 复用现有 depth≤2、limit、path ≤5、expansions ≤20000 限制，并加 Agent 侧总预算 |

---

## 7. 与需求文档的对应关系（初版结论）

| 需求条目 | 本方案覆盖情况 |
|---|---|
| 4.7 多维科研检索（三类互补） | B1 覆盖，关系作为第三类证据进入上下文 |
| 4.8A 单篇论文理解 | 现状已支持，B2 补证据不足判定 |
| 4.8B 跨论文知识检索 | B1 覆盖（crossPaper + 实体邻域） |
| 4.8C 科研分析 | B4 部分覆盖（方法演化、观点冲突）；研究空白需受控只读改造 |
| 4.8D 证据与回答要求 | B1/B2 覆盖（关系语义、证据、页码、chunk） |
| 4.9 科研知识分析 | B4 部分覆盖，完整能力留待 P4 |
| 7.4 可解释性 | B2/B3 覆盖（claims + 关系轨迹 + 置信度维度展示） |
| 10.4 Agent 验收 | B1~B4 全部对齐 |

---

## 8. 待确认项（确认后出最终版）

| 编号 | 待确认 | 可选值 | 建议 |
|---|---|---|---|
| D1 | 编排方式 | ① 保持固定链只补工具 ② 混合编排 + 规则兜底 ③ 自主多轮 | ② |
| D2 | 本期深度 | ① 只做 B1 ② B1+B2 ③ B1~B3 ④ B1~B4 | ③（B4 分析能力可下一轮） |
| D3 | 引用与证据契约 | ① `biz_citation` 增列 ② 新建 `biz_answer_evidence` ③ 暂不改表、关系只在上下文出现 | ① |
| D4 | 前端范围 | ① 对话内证据面板 + 工具增强 ② 再加图谱跳转 ③ 再加图谱内追问 | ② |
| D5 | 是否允许新增 V27 迁移与后端接口 | 允许 / 不允许 | 允许 |
| D6 | 关系类型与图谱形态 | 本期定稿 / 暂不定稿 | **暂不定稿**（后续根据调研确定正式方向，本期设计不依赖类型枚举与固定形态） |

> 初版到此。确认 D1~D5 后，最终版将补齐：接口字段与错误码、SSE 事件表、工具 JSON Schema、类级改动清单（新增/修改/复用）、数据库迁移脚本、提示词全文变更点、测试与验收用例、逐期 Gate。
