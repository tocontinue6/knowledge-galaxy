# ResearchOS Agent 功能完善设计（最终版）

**文档版本：** V1.1（最终版）
**初版：** [Agent功能完善设计-初版.md](./Agent功能完善设计-初版.md)
**依据文档：** 《ResearchOS 项目建设需求文档》V1.0
**代码基线：** `knowledge-galaxy` 当前工作区（Spring Boot 4.1.3 / Java 17 / MyBatis-Plus / Vue 3 + TS + Element Plus）
**本次范围：** B1~B3（图谱检索、证据融合、证据不足判定、混合编排与预算控制）
**不包含：** B4 科研分析（方法演化图谱视图、观点冲突报告）、知识抽取/消歧算法、审核中心、图数据库
**V1.1 修订：** 按"关系类型与图谱形态暂不定稿"调整，删除固定类型映射、固定视图依赖与基于关系枚举的冲突判定，改为字段原样透传与证据可回溯性判定（见 D6、A-13、3.2、3.4、3.5、8.1）。

---

## 0. 决策记录

| 编号 | 决策 | 结论 | 影响 |
|---|---|---|---|
| D1 | 编排方式 | 混合编排：模型在白名单内选工具与参数，规则引擎兜底 | 与 ADR 0001 对齐；新增 Planner 与计划校验 |
| D2 | 本期深度 | B1~B3 | 不实现受控科研分析工具，`ResearchGapService` 不接入 Agent |
| D3 | 证据落库 | `biz_citation` 增可空列 `relation_id`、`evidence_type` | 新增 V27 迁移；旧引用零改动 |
| D4 | 前端范围 | 证据面板 + 图谱跳转，不做图谱内追问入口 | 侧栏 3 Tab 扩为 4 Tab；沿用 `/graph?node=` |
| D5 | 迁移与接口 | 允许新增 V27 与后端内部接口 | 不新增对外 REST 控制器，扩展现有运行详情响应 |
| D6 | 关系模型 | **暂不定稿**：不对"做成哪些关系、以什么形态呈现"作限制，后续按调研确定 | 设计只依赖后端已有字段与透传能力，不写死关系枚举、不依赖固定图谱视图；方向确定后新增独立映射层，不动本期契约 |

**与初版的差异：** 初版把"关系引用"写成二选一，最终版定为一列两字段；初版未定 Planner 的降级触发条件、预算数值、`biz_citation.paper_id` 非空约束的处理，最终版补齐；初版前端预留的"图谱内追问"按 D4 移出本期。

---

## 1. 需求追踪矩阵

> 编号沿用初版 `A-xx`。验收标准一律可执行、可观测。

| 编号 | 业务需求 | 现有实现 | 改造方式 | 验收标准 |
|---|---|---|---|---|
| A-01 | 关键词检索必须与问题相关 | `search_knowledge` 忽略 query 取最新 5 条，结果只进留痕不进上下文；知识由 `RetrievalService` 整串 LIKE 召回 | 新增 `KnowledgeMatcher`（词元+相关度），`search_knowledge` 与 `RetrievalService` 共用；无命中返回空 | 问"量子计算"不再返回"分块策略"；`hitCount=0`；知识召回进入上下文 |
| A-02 | Agent 能检索知识图谱 | 无 | 新增 6 个只读图谱工具 | 6 个工具均有单测；跨项目入参返回 `文献/知识不属于当前项目` |
| A-03 | 向量/关键词/图谱三类互补 | 仅向量+关键词+知识 LIKE | 新增 `EvidenceFusionService`，关系与关系证据作为第三、四类材料进入上下文 | 上下文包含 `[关系]` 块；`evidence_ready` 事件四类计数正确 |
| A-04 | 多步任务 | 固定工具链 | 新增 Planner（模型选择 + 规则兜底）与工具预算 | "先总结三篇再比较"可完成；关闭开关后行为与现状一致 |
| A-05 | 关系可追溯、可点击 | 引用只认 chunk | `biz_citation` 增列 + 关系引用五条校验 | 关系引用在 `citation` 事件中 `evidenceType=RELATION` 且可跳图谱 |
| A-06 | 识别证据不足 | 仅召回为空时固定文案 | 服务端证据充分性判定 + 提示词约束段 | 仅弱相关知识时回答显式降级并说明缺哪类资料 |
| A-07 | 工具可扩展、可控 | 工具无 schema/超时/预算 | `AgentTool` 增参数 schema 与配额；执行器统一预算 | 第 9 次工具调用被拒绝；单次运行总耗时受控 |
| A-08 | Agent 读取完整关系语义 | 无关系访问 | 图谱工具返回 `relationType/label/description/confidence/judgmentType/evidence*` | 回答中"改进/差异"类结论能引出关系语义 |
| A-09 | 图谱与回答互通 | 前端无图谱证据区 | 新增 `GraphEvidencePanel` + 图谱跳转 | 点击关系卡片跳 `/graph?node=<knowledgeId>` 并高亮节点 |
| A-10 | 科研分析 | 未接入 | 本期不做，写入边界 | 回答不得声称做过"领域空白分析" |
| A-11 | 区分事实/归纳/推断 | 仅文本标记 | 结构化 `claims` + 服务端降级校验 | `FACT` 无原文分块引用时被服务端降级为 `SYNTHESIS` |
| A-12 | 可解释性 | 工具轨迹只有名称/耗时 | 工具轨迹补参数摘要、命中数、失败摘要；计划可回放 | 运行详情可还原计划 8 步与每步命中数 |
| A-13 | 类型与需求对齐 | 现有类型集与需求文档不同名；关系类型与图谱形态未定稿 | 不做类型收敛与固定映射：原样透传 `relationType`/`label`/`description`，未登记类型正常展示 | 任意关系类型可进入上下文与证据面板；未登记类型不报错、不被过滤 |

---

## 2. 契约

### 2.1 统一响应与错误码

- 继续使用 `Result<T>` 与 `code` 字符串/数字枚举，不新增错误码。
- Planner 失败、预算超限、证据不足均为**降级**而非错误：不返回 4xx/5xx，只在事件与运行详情中标记。
- 仅在"规则兜底也失败"时沿用 `AGENT_RUN_FAILED(50003)`，并复用 `ModelErrorMapper` 生成可读建议。

### 2.2 SSE 事件（只增不改）

| 事件 | 时机 | 载荷 | 前端 |
|---|---|---|---|
| `plan_ready`（新） | 计划确定后 | `{planner:"MODEL"\|"RULE", steps:[{index,tool,argsSummary,reason}], degraded:boolean}` | 工具轨迹首块 |
| `evidence_ready`（新） | 证据融合后 | `{chunkCount,knowledgeCount,relationCount,relationEvidenceCount,truncated,budgetExhausted,insufficient,conflicts:[{left,right,type}],relations:[{relationId,type,label,sourceId,targetId,sourceTitle,targetTitle,confidence,judgmentType,paperId,pageNumber}]}` | 图谱证据 Tab（relations 最多 10 条） |
| `answer_claims`（新） | 结构化解析后、引用前 | `{claims:[{text,kind,evidenceRefs,downgraded}]}` | 结论依据列表 |
| 原有 8 类 | 不变 | `citation` 载荷追加 `relationId`、`evidenceType`，其余字段不变 | 旧字段可继续使用 |

> 事件顺序固定：`run_started → plan_ready → (tool_started/tool_completed)* → agent_status(FUSING) → evidence_ready → content_delta* → answer_claims → citation* → run_completed`。
> 断线重放由现有 `AgentEventPublisher` 完成，无需新存储。

### 2.3 运行详情扩展（`GET /api/v1/agent/runs/{runId}`）

`AgentRunResponse` 追加三个可空字段，旧客户端忽略即可：

```json
{
  "plan": { "planner": "MODEL", "steps": [ { "index": 1, "tool": "search_entities", "argsSummary": { "query": "Transformer" }, "reason": "定位方法实体" } ] },
  "evidence": { "chunkCount": 4, "knowledgeCount": 2, "relationCount": 3, "truncated": false, "budgetExhausted": false, "relations": [ /* 同上，≤10 */ ] },
  "claims": [ { "text": "……", "kind": "FACT", "evidenceRefs": [1], "downgraded": false } ]
}
```

计划与证据快照写入 `biz_agent_run.context_json`（JSON 列，已有）的 `agentTrace` 字段，随 `RunContext` 持久化；`claims` 在生成完成后合并进同一快照，运行详情回放时解析返回，不新增表。

### 2.4 工具协议（内部契约）

```json
{
  "name": "search_entities",
  "label": "实体检索",
  "description": "在当前项目已审核知识中按关键词与类型检索实体",
  "readOnly": true,
  "requiresConfirmation": false,
  "params": [
    { "name": "query", "type": "string", "required": true, "maxLength": 200 },
    { "name": "knowledgeType", "type": "string", "required": false, "enum": "KnowledgeTypes.all()" },
    { "name": "limit", "type": "integer", "required": false, "min": 1, "max": 10 }
  ],
  "maxCallsPerRun": 2
}
```

规则：`params` 由服务端生成并注入 Planner 提示词；**服务端仍按 schema 二次校验**，不信任模型输出。参数只允许标量、枚举与短数组（≤10 项），禁止嵌套对象。

---

## 3. 后端设计

### 3.1 类改动清单

| 类型 | 类/文件 | 职责 | 改动 |
|---|---|---|---|
| 新增 | `agent/plan/AgentPlanCoordinator` | 混合编排协调：模型计划优先，规则兜底，超时/解析/校验失败降级 | 新增 |
| 新增 | `agent/plan/ModelAgentPlanner` | 构建工具清单提示词并解析计划 JSON，返回调用字符数用于记账 | 新增 |
| 新增 | `agent/plan/RuleAgentPlanner` | 规则计划：原有固定链 + 图谱分支 + 文献占位符 | 新增 |
| 新增 | `agent/plan/ToolPlan` / `ToolPlanStep` / `PlanRequest` | 计划、步骤与请求记录 | 新增 |
| 新增 | `agent/plan/ToolPlanValidator` | 白名单、参数 schema、步数、写工具位置、去重 | 新增 |
| 新增 | `agent/plan/PlannerProperties` / `ExecutionProperties` | `app.agent.planner.*` 与 `app.agent.execution.*` | 新增 |
| 新增 | `agent/evidence/EvidenceItem` | 四类证据统一记录（kind/refs/text/score/meta） | 新增 |
| 新增 | `agent/evidence/EvidenceBundle` | 证据集合、计数、截断、冲突标记、上下文渲染 | 新增 |
| 新增 | `agent/evidence/EvidenceFusionService` | 合并、去重、排序、预算分配、冲突检测、充分性判定 | 新增 |
| 新增 | `agent/evidence/EvidenceProperties` | `app.agent.evidence.*` | 新增 |
| 新增 | `agent/answer/AnswerPayload` / `AnswerParser` | 结构化解析 answer/claims/citations，FACT 无分块依据时降级 | 新增 |
| 新增 | `agent/dto/ClaimView` | 断言视图：文本、类型、证据编号、是否降级 | 新增 |
| 修改 | `agent/tool/ToolContext` | 增加知识与图谱证据回填（去重、限量）与工具预算标记 | 扩展 |
| 新增 | `agent/tool/GraphToolset` | 6 个图谱工具实现，并把关系/证据回填证据包 | 新增 |
| 新增 | `agent/dto/PlanView` / `EvidenceView` / `ClaimView` / `RelationEvidenceView` | 事件与详情 DTO | 新增 |
| 修改 | `agent/tool/AgentTool` | 增 `params`、`maxCallsPerRun`、`readOnly` 语义 | 改 record 结构，同步 10 个注册项 |
| 修改 | `agent/tool/ToolRegistry` | 合并 `GraphToolset`；重写 `search_knowledge` | 改造 |
| 新增 | `knowledge/KnowledgeMatcher` | 知识词元切分与相关度打分，检索与 Agent 共用 | 新增 |
| 修改 | `retrieval/RetrievalService` | 知识召回从整串 LIKE 改为 `KnowledgeMatcher`，双路召回其余逻辑不变 | 改造 |
| 修改 | `agent/AgentOrchestrator` | 计划 → 执行 → 融合 → 生成 → 校验；发布新事件 | 主体改造 |
| 修改 | `agent/AgentRunService` | `detail()` 输出 plan/evidence/claims；`saveContext` 合并 | 扩展 |
| 修改 | `agent/dto/RunContext` | 追加 `plan`、`evidence` 字段与 `withPlan/withEvidence` | 扩展（向后兼容） |
| 修改 | `agent/dto/AgentRunResponse` | 追加三字段 | 扩展 |
| 修改 | `citation/CitationService` | 关系引用校验与落库；`ModelCitation` 增 `relationId` | 扩展 |
| 修改 | `conversation/dto/CitationResponse` | 追加 `relationId`、`evidenceType` | 扩展（6 处构造点同步） |
| 修改 | `conversation/Citation` | 追加 `relationId`、`evidenceType` 映射列 | 扩展 |
| 修改 | `model/PromptTemplates` + `resources/prompts/qa-system.md` | 新增 `agent-planner.md`；QA 提示词增证据类型与 claims 契约 | 改造 |
| 复用 | `graph/KnowledgeGraphService` | `graph()`、`relationDetail()` | 不改 |
| 复用 | `graph/GraphExplorationService` | `paths()`、`crossPaper()` | 不改 |
| 复用 | `knowledge/KnowledgeTypes`、`graph/KnowledgeRelationTypes` | 仅使用其常量做现状兼容判断，**不做类型归一化与映射** | 只读引用，不改 |
| 复用 | `AgentEventPublisher`、`AgentRunService.startToolCall/finishToolCall` | 事件与留痕 | 不改 |

### 3.2 编排流程

```
execute(runId)
 ├─ PLANNING
 │   ├─ 术语重述（现有 restateGlossary 前移，重述后的问句交给 Planner）
 │   ├─ 解析模型快照（现有 resolveExecution）
 │   ├─ 选择 Planner：
 │   │    模型可用 且 planner.enabled 且 非 offline → ModelAgentPlanner
 │   │    否则 → RuleAgentPlanner
 │   ├─ ToolPlanValidator 校验 → 失败一次重试 → 仍失败则规则计划
 │   └─ 发布 plan_ready；计划写入 context_json
 ├─ TOOLING
 │   ├─ 顺序执行步骤（不并行：避免事务与连接池争用）
 │   ├─ 每步：预算检查 → startToolCall → 执行 → finishToolCall → 事件
 │   └─ 预算耗尽/取消 → 停止，标记 budgetExhausted
 ├─ FUSING
 │   ├─ EvidenceFusionService 合并工具回填的 retrievalItems、knowledge、relations、relationEvidence
 │   ├─ 去重、排序、预算分配、冲突检测、充分性判定
 │   └─ 发布 evidence_ready
 ├─ GENERATING
 │   ├─ PromptAssembler 组装：选区块 + 问题 + 术语 + 证据块 + 不足约束
 │   ├─ ModelClient.complete（不变）
 │   └─ AnswerParser 容错解析
 ├─ VALIDATING
 │   ├─ 服务端断言校验（FACT 必须有原文分块证据，否则降级）
 │   ├─ CitationService 校验并保存（chunk + relation）
 │   └─ 发布 answer_claims → citation*
 └─ COMPLETED / WAITING_USER_CONFIRMATION
```

关键约束：

1. **Planner 只做规划，不产生事实**：输出仅工具名与参数；任何自由文本结论一律丢弃。
2. **Planner 提示词不含知识内容**，只含工具清单、项目规模（文献数/知识数）与问句，避免把检索结果当成事实提前污染规划。
3. **Planner 与 QA 使用同一模型快照**；Planner 调用计入 token 用量（`action=AGENT_PLAN`），但**不额外扣平台对话次数**（一次问答仍计 1 次），BYOK 照常记账。
4. **写工具只能出现在计划最后一步且至多 1 个**；执行到写工具时不落库，只标记 `WAITING_USER_CONFIRMATION`（沿用现有确认链路）。
5. **降级不改变状态机**：降级只影响 `plan_ready.degraded` 与 `evidence_ready.budgetExhausted`。
6. **关系模型不锁定**：本期不做关系类型枚举收敛、不做固定映射、不依赖固定图谱视图；Agent 只透传后端已有字段。后续关系方向定稿后，以独立映射/规范化层接入，不回调本期契约。

### 3.3 Planner 契约

输入（`prompts/agent-planner.md`）：
- 问句（术语重述后）
- 工具清单（名称、描述、参数 schema）
- 项目概况：`paperCount`、`approvedKnowledgeCount`、`relationCount`
- 约束：步数 1~6；只读工具可重复 2 次以内；`search_papers` 在 `needEvidence=true` 时必须出现

输出（严格 JSON）：

```json
{
  "intent": "RELATION_QUERY",
  "needEvidence": true,
  "steps": [
    { "tool": "search_entities", "args": { "query": "Transformer", "limit": 5 }, "reason": "定位方法实体" },
    { "tool": "get_entity_neighborhood", "args": { "knowledgeId": 42, "depth": 2 }, "reason": "查看改进关系" },
    { "tool": "search_papers", "args": { "query": "Transformer 改进" }, "reason": "补充原文证据" }
  ]
}
```

降级触发（任一命中即走规则计划）：

| 条件 | 判定 |
|---|---|
| `app.agent.planner.enabled=false` | 启动即判定 |
| 模型为 offline（Mock） | `execution.offline()` |
| JSON 解析失败或字段缺失 | 重试 1 次后判定 |
| 同步调用耗时 > `timeout-ms`（默认 3000） | 调用返回后按耗时判定，回退规则计划；不额外引入线程池 |
| 含未知工具/非法参数/步数超限/写工具位置错误 | `ToolPlanValidator` 判定 |
| 连续 2 次失败 | 熔断本次运行，后续运行恢复 |

> 例外：`COMPARE` 与 `LITERATURE_ANALYSIS` 固定使用规则计划，不调用模型计划器——模型无法可靠给出文献 ID，实测会让 `get_paper_detail` 拿到错误编号导致零证据。

规则计划器规则（保持现状语义并补图谱分支）：

| 意图关键词 | 规则计划 |
|---|---|
| 任务状态/进度 | `get_project_context` → `get_task_status` |
| 保存为知识（写） | 现有链路 + 末尾 `create_knowledge_draft` |
| 对比/比较/差异 | `list_project_papers` → 前 2 篇 `get_paper_detail/get_paper_chunks` → `search_entities` → `search_papers` |
| 关系/改进/演化/冲突/引用 | `search_entities` → `get_entity_neighborhood` → `search_papers` |
| 选区提问 | 现有 `runSelectionTools` |
| 其余 | `get_project_context` → `search_papers` → `get_citation_evidence` |

### 3.4 图谱工具规格

全部只读；项目来源为已校验的 Agent 运行上下文，图谱服务内部仍会再次校验项目权限；`limit` 超上限按上限截断并在输出标 `truncated`。

| 工具 | 参数 | 复用 | 输出 | 上限 |
|---|---|---|---|---|
| `search_entities` | `query`(必填)、`knowledgeType?`、`limit`(≤10) | `KnowledgeMatcher`（与知识检索同一套相关度） | `{items:[{knowledgeId,title,knowledgeType,confidence,score}], hitCount}` | 10 |
| `get_entity_neighborhood` | `knowledgeId` 或 `entityName`、`depth`(1-2)、`relationType?`（自由文本） | `graph(nodeId, depth)`，不指定 view；关系类型结果侧匹配 | `{center, nodes[], edges[{relationId,sourceId,targetId,relationType,label,description,confidence,judgmentType,paperId,pageNumber,chunkId,evidenceText}]}` | 30 边 |
| `find_relation_paths` | `sourceId`/`sourceName`、`targetId`/`targetName`、`maxDepth`(2-4)、`maxPaths`(≤3) | `GraphExplorationService.paths` | `{paths:[{nodeIds,edges[]}], truncated}` | 3 路径 |
| `get_relation_detail` | `relationId` | `relationDetail` | `{relation, evidences:[{paperId,pageNumber,chunkId,evidenceText,reviewStatus,evidenceType}]}` | 8 证据 |
| `explore_cross_paper` | `knowledgeId` 或 `entityName` | `crossPaper` | 现有分组原样返回（组内论文 ≤6） | 6/组 |
| `list_entity_evidence` | `knowledgeId` 或 `entityName`、`limit`(≤8) | `biz_knowledge_source` 查询 | `{evidences:[{paperId,pageNumber,chunkId,evidenceText,evidenceType,reviewStatus}]}` | 8 |

**实体定位规则**：`knowledgeId` 优先；未给编号时按 `entityName` 在当前项目已审核知识中取相关度最高项。这样单轮计划不必先拿 ID 再调用，未命中时返回可读失败而不是抛异常。

统一失败语义：`ToolResult.fail("知识不属于当前项目")`，不抛异常；异常由 `executeTool` 捕获并记录 `FAILED`。

**类型与形态的容错规则（本期强制）**

1. 不向图谱服务下发未登记的 `knowledgeType` / `relationType` 枚举，避免被现有注册表校验拦截返回 422；需要过滤时改为结果侧字符串匹配。
2. 不指定 `view`，统一走默认总览 + `nodeId/limit`，不依赖 `GraphViewType` 的分类是否稳定。
3. 关系字段原样返回：`relationType` 未知时照常输出，`label` 为空时前端显示原代码，不静默丢弃、不替换成 `RELATED_TO`。
4. `explore_cross_paper` 直接透传现有分组，不新增分组规则；分组名仅作展示，不作为语义断言。

### 3.5 证据融合

**数据模型**

```java
record EvidenceItem(
    EvidenceKind kind,        // CHUNK / KNOWLEDGE / RELATION / RELATION_EVIDENCE
    Long refId,               // chunkId / knowledgeId / relationId / sourceId
    Long paperId, Long chunkId, Long knowledgeId, Long relationId,
    Integer pageNumber,
    String title, String text,
    double score,
    Map<String,Object> meta  // 关系类型、标签、置信度、判定方式、审核状态
) {}
```

**融合顺序**

1. 收集：工具回填的 `retrievalItems`（CHUNK/KNOWLEDGE）+ 图谱工具返回的 relations 与 relation evidences。
2. 去重：`kind + refId + paperId + chunkId` 唯一；同一 relation 的多份证据合并为 1 个 RELATION 块 + 证据子列表。
3. 排序：原文分块（按 score）> 有原文证据的关系 > 知识条目（按 confidence）> 无原文证据的关系 > 关系证据；若关系带 `judgmentType`，仅在同类内按"原文明确优先于归纳"微调，**不按关系类型排序**。
4. 预算：总字符 `6000`（可配），按 2400 / 1800 / 1200 / 600 分配；单类超预算截断，整体标 `truncated`。
5. 冲突检测：不依赖固定关系枚举。仅当命中以下信号才标记 `conflicts`：① 同一对实体存在方向相反或语义互斥的两条关系（依据 `label`/`description` 文本，或后续定稿的冲突字段）；② 不同论文对同一问题给出相反结论。信号不足时返回空数组，不臆造冲突。
6. 充分性判定（服务端）：按实际进入上下文的分块判断——`chunkCount < min-hits`（默认 1）或最高分低于 `min-score`（默认 0.15）；被预算截断的分块不计入。判定只看证据是否可回溯，不区分关系类型。

**上下文渲染**

```
[1] 原文｜文献#7 第4页
……原文……
[2] 知识｜知识#42 Transformer（METHOD，置信度 0.900）
……知识内容……
[R1] 关系｜A —[relationType｜label]→ B
置信度 0.840｜EXPLICIT｜来源文献#3 第5页｜证据块#211
描述：A 在 B 的固定长度分块基础上改为按章节边界切分……
证据：「本文在 B 的固定长度分块基础上，改为按章节边界切分……」

> 关系行原样使用后端 `relationType` 与 `label`，`label` 为空时只显示 `relationType`；不在此处做类型翻译或归并。
```

编号 `[n]` 只用于本次上下文，`[R*n*]` 单独前缀避免与 chunk 引用混淆；提示词明确"`[R]` 只能作为线索，不能当作原文事实"。

### 3.6 引用扩展

**模型输出（`citations`）**

```json
{ "chunkId": null, "relationId": 12, "paperId": 7, "pageNumber": 5, "quote": "原文片段", "claim": "……" }
```

- `relationId` 非空 → 按关系引用校验；`chunkId` 与 `relationId` 同时给时以 `chunkId` 为准。
- 关系引用校验（新增四条，叠加原有五条中适用项）：
  1. 关系存在、未删除、`review_status=APPROVED`、`project_id` 匹配；
  2. `quote` 是该关系 `evidence_text` 或其名下 `biz_knowledge_source.evidence_text` 的子串（空白归一化后）；
  3. `paperId` 可由关系 `paper_id` 或其证据 `paper_id` 解析；**`biz_citation.paper_id` 非空**，解析不到则不落库，仅保留在上下文与证据面板；
  4. `pageNumber` 与关系 `evidence_page` 或证据 `page_number` 一致（缺失时取证据值）。
- 落库：`evidence_type=RELATION`、`relation_id=12`、`chunk_id` 为空、`score=confidence`。
- 回退：关系引用全部失效时，仍按现有逻辑回退分块引用（最多 3 条）。

**响应扩展**

`CitationResponse` 追加 `relationId`、`evidenceType`，前端 `CitationItem` 同步；`evidenceType` 缺省按 `CHUNK` 处理，兼容历史数据。

### 3.7 提示词变更

`prompts/qa-system.md`（修改点，不重写全文）：

1. 第一节补充证据类型：`原文 / 知识 / 关系 / 关系证据`，并说明 `[R]` 前缀。
2. 第四节补充"关系只能作为线索"的约束，明确禁止把 `INFERRED` 关系写成作者结论；关系类型以证据原样为准，**提示词不列举关系枚举**，避免把未定稿的类型体系写进模型约束。
3. 第七节输出结构增加 `claims`；`relationsUsed` 不要求模型输出，关系由服务端证据包与 `evidence_ready` 事件提供，避免模型编造 relationId。
4. 第八节自检增加两条：`claims` 中 `FACT` 是否都有原文分块引用；引用的 `relationId` 是否在证据中出现。
5. 证据不足判定条件由服务端注入，提示词只保留"如何使用该约束"。

`prompts/agent-planner.md`（新增，约 60 行）：工具清单、参数 schema、步数上限、输出 JSON 与非法示例、禁止编造工具与参数、写工具位置约束。

### 3.8 数据库迁移 V27

```sql
-- 关系引用：Agent 回答可以把"已审核关系"作为引用对象
ALTER TABLE biz_citation
    ADD COLUMN relation_id   BIGINT UNSIGNED NULL COMMENT '关系引用时指向 biz_knowledge_relation' AFTER chunk_id,
    ADD COLUMN evidence_type VARCHAR(16) NOT NULL DEFAULT 'CHUNK' COMMENT 'CHUNK / RELATION' AFTER relation_id,
    ADD KEY idx_citation_relation (relation_id);

ALTER TABLE biz_citation
    ADD CONSTRAINT fk_biz_citation_relation
        FOREIGN KEY (relation_id) REFERENCES biz_knowledge_relation (id);
```

- 全部可空/有默认值，存量行自动为 `CHUNK`，无需数据回填。
- 与既有 `fk_biz_citation_chunk/paper` 保持一致的物理外键（RESTRICT）。
- 迁移脚本只新增，不改 V1~V26。

### 3.9 配置项

```yaml
app:
  agent:
    planner:
      enabled: true
      timeout-ms: 3000
      max-steps: 6
      max-retry: 1
    execution:
      max-tools: 8
      max-tool-millis: 15000
      max-graph-entities: 10
      max-relations: 30
      max-paths: 3
    evidence:
      total-chars: 6000
      chunk-chars: 2400
      relation-chars: 1800
      knowledge-chars: 1200
      relation-evidence-chars: 600
      min-hits: 1
      min-score: 0.02   # 按真实检索分数分布校准，0.15 会误判证据不足
```

沿用现有 `app.agent` 前缀（与 `AgentUsageProperties` 同级），dev/test/prod 只在 `application-{profile}.yml` 覆盖阈值，不在代码里写死。

### 3.10 可观测性

| 埋点 | 位置 | 内容 |
|---|---|---|
| `biz_agent_tool_call` | `startToolCall/finishToolCall` | `input_summary` 记录工具名与参数摘要；`output_summary` 记录 `hitCount/truncated/节点数`，**不写证据全文** |
| `biz_model_call_log` | `ModelCallContext` | Planner 调用 `action=AGENT_PLAN`，QA 调用 `CHAT`；只记字符数与哈希，不记提示词 |
| 日志 | Orchestrator | 计划来源、步数、融合计数、截断与降级原因 |
| 前端 | `plan_ready/evidence_ready` | 用户可见"用了哪些工具、多少条证据" |

---

## 4. 前端设计

### 4.1 类型与请求层

| 文件 | 改动 |
|---|---|
| `types/assistant.ts` | `AgentStreamEvent` 增加 `plan_ready/evidence_ready/answer_claims`；`AgentRunDetail` 增加 `plan/evidence/claims`；新增 `GraphEvidenceItem`、`ClaimItem` |
| `composables/useChatRun.ts` | 新增 `plan`、`evidence`、`claims` 三个 ref；`handleEvent` 三个新分支；`hydrate` 从详情恢复 |
| `api/agent.ts` | 不改（复用运行详情） |
| `types/citation.ts`（或现有引用类型） | `CitationItem` 增加 `relationId?: number \| null`、`evidenceType?: 'CHUNK' \| 'RELATION'` |

### 4.2 组件改动

| 组件 | 改动 | data-feature |
|---|---|---|
| `ChatWorkspace.vue` | `sideTab` 联合类型增加 `'evidence'`；侧栏插入"图谱证据"Tab；`.chat-side` 高度沿用现有布局 | `agent-graph-evidence` |
| 新增 `GraphEvidencePanel.vue` | 证据计数条 + 关系卡片列表（类型、方向、置信度、EXPLICIT/INFERRED、证据条数）+ 空态/截断提示 + "查看图谱"按钮 | `agent-graph-evidence` |
| `AgentTracePanel.vue` | 工具行补充参数摘要、命中数、失败摘要；计划来源徽章（模型计划 / 规则计划） | `agent-tool-detail` |
| `MessageBubble.vue` | 回答下方渲染"结论依据"折叠块：`FACT/SYNTHESIS/INFERENCE` 弱色标 + 证据序号；`downgraded=true` 显示"已降级为归纳" | `agent-claim-kind` |
| `CitationPanel.vue` | 关系引用显示 `label`（为空显示原 `relationType`）与"查看关系"（跳图谱） | `agent-relation-citation` |

### 4.3 交互与三态

- 计划为空/降级：工具轨迹顶部显示"规则编排"徽章，不弹错误。
- 证据为空：`GraphEvidencePanel` 空态文案"本次回答未使用图谱证据"，不引导跳转。
- 预算截断：面板顶部提示"证据较多，已按优先级截断"；`truncated=true` 才出现。
- 冲突：关系卡片分组"存在不同结论"，两组分列，不做合并。
- 图谱跳转：`router.push({ name: 'knowledge-graph', query: { node: String(knowledgeId), view: 'overview' } })`；沿用现有查询参数解析，不新增路由。
- 图谱跳转按钮在无 `knowledgeId` 的关系证据上禁用（title 说明原因）。

### 4.4 视觉与规范

- 全部颜色/间距走现有 token，不散写色值；`FACT/SYNTHESIS/INFERENCE` 用同一强调色的三档透明度，避免引入新色板。
- 每页仍只有一个主操作（发送）；"查看图谱"为次级文字按钮。
- 关系卡片显示后端 `label`；`label` 为空时显示原始 `relationType` 代码（小号等宽），**不做中文映射**，等关系体系定稿后再补展示层。
- 新增入口全部加 `data-feature`，便于后续裁剪。

---

## 5. 测试与验收

### 5.1 单元测试

| 目标 | 用例 |
|---|---|
| `ToolPlanValidator` | 未知工具、第 9 步、写工具不在最后、参数越界、重复工具超次数 → 全部拒绝并给出原因 |
| `RuleAgentPlanner` | 6 类关键词各生成预期步骤；关系类问题生成图谱分支 |
| `EvidenceFusionService` | 去重、四类预算截断、有原文证据优先、冲突检测、充分性判定（4 种不足条件） |
| `AnswerParser` | 缺 `claims`、`FACT` 无 chunk 引用、`relationId` 不存在、非法 JSON → 降级不抛错 |
| `CitationService` | 跨项目关系、未审核关系、quote 非证据子串、页码越界、paperId 解析失败 → 全部拒绝 |
| `GraphToolset` | 6 工具 happy path + 跨项目 + 空结果 + 截断 + **未登记关系类型透传** |

### 5.2 集成测试

1. Mock 模式下完整运行：事件顺序、`plan_ready.degraded=true`、回答非空。
2. Planner 开关关闭：步骤与现状一致（回归基线）。
3. 预算：构造 12 步计划 → 第 9 步起拒绝，`budgetExhausted=true`，回答仍生成。
4. 断线恢复：运行结束后订阅 `/events`，重放包含 3 个新事件。
5. V27 在空库与存量库均可重放；旧引用 `evidenceType` 读出为 `CHUNK`。

### 5.3 验收用例（E2E）

| 用例 | 期望 |
|---|---|
| 单篇总结 | 有原文引用；无关系时 `relationCount=0`，面板空态正确 |
| 两篇方法比较 | 关系或原文证据 ≥2 篇；回答区分事实/归纳 |
| 方法改进追溯 | 至少 1 条关系（**类型不限**）+ 原文证据；关系可跳图谱 |
| 观点冲突问题 | 出现 `conflicts`；回答分述两方并标注来源 |
| 无资料问题（如"该项目的量子实验"） | 触发证据不足；不出现具体数字与结论 |
| 跨项目越权 | 工具返回失败，不泄露项目外标题 |

指标门槛：`FACT` 无原文引用率 ≤ 2%；引用有效率 ≥ 90%；单次平均工具调用 ≤ 5；P95 端到端耗时不超过现状 1.5 倍（Mock 除外）。

### 5.4 质量集

建立固定问题集（12~15 题，覆盖 6 类意图 + 3 类证据不足），记录：期望证据类型、期望关系（**类型不限**）、是否应拒答。每期回归一次，数据存 `database/test-fixtures`，不进入源码资源目录。

---

## 6. 实施顺序（纵切）

| 片 | 内容 | Gate（完成即停，等服务确认） |
|---|---|---|
| S1 | 工具协议升级 + `search_knowledge` 修正 + 规则计划器抽取 | 编译通过；10 个既有工具行为回归；Mock 冒烟；重启 8080/5173 供测试 |
| S2 | 6 个图谱工具 + 项目隔离用例 | 工具单测全绿；越权用例返回可读失败 |
| S3 | 证据融合 + 提示词改造 + 证据不足判定 | `evidence_ready` 四类计数正确；不足问题按规则降级 |
| S4 | V27 + 关系引用校验 + 响应/事件扩展 | 空库与存量库迁移重放通过；关系引用可回跳 |
| S5 | Planner 接入 + 预算 + 降级开关 | 多步任务可完成；关闭开关回归基线；熔断生效 |
| S6 | 前端证据面板 + 工具轨迹 + 结论依据 + 图谱跳转 | 三态齐全；0 console error；截图留存 |
| S7 | 回归、E2E、指标与文档 | 验收指标达标；README/CHANGELOG 更新；服务重启供最终测试 |

每片收尾按 `fullstack-scaffold` 的 Gate 模板汇报：做了什么 / 证据（编译、测试、HTTP、截图）/ 待确认。每片启动新服务前先终止 8080、5173 上的存量进程。

---

## 7. 边界（明确不做）

1. 不新增 REST 控制器；不改变发送消息、运行详情、SSE 的路径与方法。
2. 不改 `KnowledgeGraphService` / `GraphExplorationService` / `KnowledgeExtractionService` 内部逻辑。
3. 不改关系类型注册表，也不建立固定类型映射；Agent 原样透传 `relationType`/`label`，未登记类型不报错、不丢弃、不替换默认值。
4. 不让 Agent 触发知识抽取、关系推荐、审核、研究空白生成等写操作。
5. 不引入 Redis 之外的中间件、不引入图数据库、不引入新的向量库。
6. 不做模型原生流式；保持现有"完整生成 + 分片推送"，避免改动计费与取消语义。
7. 不做多轮自主 ReAct 与工具自反思；Planner 单轮出计划，执行后不再二次规划。

---

## 8. 附录

### 8.1 关系透传与容错（本期，替代固定映射）

本期**不定义**关系类型体系，只保证"已有关系不丢、未知类型不炸"：

1. 后端返回什么就传什么：`relationType`、`label`、`description`、`evidenceText`、`confidence`、`judgmentType` 字段全部原样进入证据块与前端。
2. 展示顺序：`label` 优先；为空显示 `relationType` 原值；再为空显示"关系"。
3. 不做类型白名单、不做中文同义改写、不把未知类型归并为 `RELATED_TO`。
4. 需要过滤时只做字符串包含匹配，不下发枚举给现有校验入口。
5. 后续关系体系定稿后，在此处新增独立映射层（配置化），不改 Agent 编排、工具接口与前端契约。

### 8.2 证据不足判定优先级

`chunkCount=0` → `关系均无原文证据（无 paperId/pageNumber/evidenceText）` → `最高分 < min-score` → `chunkCount < min-hits`。命中即注入约束段，并在 `evidence_ready` 标 `insufficient=true`（前端用于提示"证据不足"，不阻断回答）；判定只看证据是否可回溯，不区分关系类型。

### 8.3 取消与预算的关系

取消优先：每次工具执行前后、融合前后、生成前后均检查 `isCancelled`；预算耗尽只停止后续工具，不中断已开始的模型调用；取消则立即终止并保留已生成内容（沿用现状）。

---

## 9. 实施记录（2026-12-17）

| 切片 | 状态 | 主要产出 |
|---|---|---|
| S1 工具协议与检索修正 | 已完成 | `KnowledgeMatcher`、`ToolParam`、`ToolRegistry` 参数化、`RuleAgentPlanner`、`plan_ready` |
| S2 图谱工具集 | 已完成 | `GraphToolset` 6 个只读工具、实体名称解析、未知关系类型透传 |
| S3 证据融合与断言 | 已完成 | `EvidenceItem/Bundle/FusionService`、`evidence_ready`、`answer_claims`、FACT 降级 |
| S4 关系引用 | 已完成 | V27 迁移、`CitationService` 关系校验、引用响应与事件扩展 |
| S5 混合编排 | 已完成 | `AgentPlanCoordinator`、`ModelAgentPlanner`、预算与 `AGENT_PLAN` 记账 |
| S6 前端 | 已完成 | 图谱证据 Tab、计划轨迹、结论依据、关系引用跳图谱、运行详情回放 |
| S7 回归与交付 | 已完成（E2E 待登录实测） | 工具命中数、README、构建与启动验证 |

**已验证**：后端全量单测通过；前端 `typecheck` 与 `build` 通过；V27 在全新库重放与外键创建通过，dev 库迁移 `version=27, success=1`；后端健康检查 UP。

**E2E 实测（dev，admin 种子账号，真实模型）**

| 用例 | 结果 | 关键数据 |
|---|---|---|
| 项目知识问答（项目 96） | 通过 | MODEL 计划 4 步；证据 3 分块 + 2 知识；引用 1 条；断言 1 FACT + 3 SYNTHESIS，服务端降级 2 条 |
| 两篇论文方法对比（项目 96） | 通过 | RULE 计划含文献列表与两篇详情；证据 4 分块 + 1 知识；引用 2 篇不同论文；断言 3 FACT + 2 SYNTHESIS，降级 0 |
| 关系追溯（项目 94） | 通过 | MODEL 计划 3 步图谱链路；证据 3 分块 + 3 知识 + 1 条 `PART_OF` 关系；引用 3 条；断言 1 FACT + 4 SYNTHESIS，降级 3 |

**E2E 中发现并修复**

1. `min-score=0.15` 高于真实混合检索分（0.05~0.10），误判证据不足 → 默认改为 0.02。
2. 模型会把提示词占位词「用户问题关键词」当作检索词 → 计划协调器统一替换为真实问句。
3. 模型无法提供可靠文献 ID，对比问题会零证据 → `COMPARE` / `LITERATURE_ANALYSIS` 固定走规则计划。
4. 旧后端进程未完全退出导致请求命中旧代码 → 启动前统一清理 `research-os` 相关 Java 进程。

**待完成**：验收指标仍以 3 次 E2E 样本为准（事实断言 5 条、服务端降级 5 条、引用 6 条全部通过分块校验、平均工具调用 5.3 次），尚不足以作为稳定统计；关系路径验证时已将项目 94 的知识 132/134 审核为 APPROVED（仅 dev 数据）。
