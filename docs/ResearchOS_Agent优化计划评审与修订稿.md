# ResearchOS Agent 优化计划评审与修订稿

> 版本：1.0｜日期：2026-12-28｜状态：评审建议稿，实施前需与当前仓库复核

## 1. 总体结论

**建议有条件通过。** 原计划方向正确，尤其是：不做 DDL、保留现有 API/SSE 契约、规则+模型辅助分类、将证据评估与回答校验分离、取消选区提问的强制补引用、暂缓 DAG/Replan。

但当前稿更像接口草案，还不是可直接照单开发的完整实施计划。需要优先补齐：

1. 分类结果、任务策略、执行权限的边界；
2. 证据充分性的判定语义；
3. 引用对象、来源、原文和 claim 的联动校验；
4. claims 与前端行为的渐进启用；
5. 灰度、观测、回滚和质量评估。

## 2. 必须修改的设计

### 2.1 拆分分类、策略和执行控制

原 `TaskDefinition` 同时包含 taskType、complexity、riskLevel、requiresOriginalEvidence、requiresUserConfirmation、outputFormat 等字段，职责混杂。

建议拆成四层：

| 对象 | 职责 | 决策主体 |
|---|---|---|
| `TaskClassification` | taskType、objective、subTasks、分类来源 | 规则 + 模型辅助 |
| `TaskPolicy` | 原文证据要求、图谱证据使用方式、是否允许部分回答、输出格式 | 服务端策略 |
| `ExecutionPolicy` | 工具权限、风险等级、是否需要用户确认 | 权限系统 + 服务端规则 |
| `TaskStrategy` | 计划模式、证据预算、回答策略 | 服务端策略解析 |

模型只辅助理解用户意图，不得决定权限、风险等级、用户确认要求或工具名称。`riskLevel`、`requiresUserConfirmation` 应由服务端策略计算。

建议契约：

```java
public enum ClassificationSource { RULE, MODEL }
public enum ClassificationStatus { SUCCESS, DEGRADED }
public enum DegradedReason {
    MODEL_DISABLED, MODEL_TIMEOUT, MODEL_ERROR,
    INVALID_MODEL_OUTPUT, MODEL_OUTPUT_REJECTED
}

public record TaskClassification(
    TaskType taskType,
    List<TaskType> subTasks,
    String objective,
    String complexity,
    ClassificationSource source,
    ClassificationStatus status,
    DegradedReason degradedReason
) {}
```

建议取消 `FALLBACK_QA`。规则初判 QA、模型辅助超时，最终仍是规则 QA；这属于增强能力降级，而不是任务分类失败。可表达为 `source=RULE, status=DEGRADED, degradedReason=MODEL_TIMEOUT`。

复杂度判断不要只依赖“消息长度 ≥ 60”。长度、多问句、多目标连接词和模糊意图应作为多个可配置弱信号，并记录触发原因。

### 2.2 `TaskStrategy` 保留，但不要提前暴露未实现能力

`TaskStrategyResolver` 值得保留。第一期只负责把任务类型映射到：

- `PlanMode`
- `EvidenceBudgetProfile`
- `AnswerPolicy`

`allowReplan()` 当前恒为 false，建议先不放入接口，避免形成实际未实现的扩展点。若保留，必须在注释和测试中明确当前不启用。

`HYPOTHESIS` 不建议硬编码为只有 `RESEARCH_EXPLORATION` 才能使用。建议由 `AnswerPolicy.allowHypothesis` 控制：探索任务默认允许，其他任务默认关闭，特殊场景可由服务端策略显式开放。

### 2.3 证据充分性不能等同于 chunk 数量

原规则以 `chunkCount >= minHits`、最高 chunk 分数达到阈值作为 SUFFICIENT 的主要依据。这只能说明召回到了候选文本，不能证明证据回答了问题。

典型误判：
- 一个高分 chunk 与问题主题相关，但不包含问题所需结论；
- 多个 chunk 来自同一段重复内容；
- 分数高，但无法支持回答中的数字、因果或比较关系；
- 图谱有线索，但没有原文证据；
- 证据之间存在未解决冲突。

应区分四件事：检索是否成功、是否存在可用证据、证据是否满足任务约束、证据是否足以支撑回答。

建议 `EvidenceAssessment`：

```java
public record EvidenceAssessment(
    EvidenceStatus status,
    int evidenceCount,
    int originalChunkCount,
    int knowledgeCount,
    int relationCount,
    int relationEvidenceCount,
    boolean retrievalSucceeded,
    boolean citationAvailable,
    boolean conflictDetected,
    boolean budgetTruncated,
    List<String> insufficientReasons,
    List<String> missingEvidenceTypes,
    String assessmentVersion
) {}
```

第一期不建议把 `qualityScore` 和 `sourceCoverage` 作为核心判定字段：
- 最高 chunk 分数不代表整体证据质量；
- 不同来源的分数不一定可比较；
- 四类来源数量占比不代表问题覆盖程度；
- 未经校准的小数容易被误解为置信度。

可以暂存原始分数和来源计数作内部诊断，但不要直接用于用户可见的置信度表达。

建议状态语义：

| 状态 | 定义 | 回答行为 |
|---|---|---|
| `SUFFICIENT` | 当前任务要求的关键证据已满足，且无未解决关键冲突 | 正常回答 |
| `PARTIAL` | 有可用证据，但覆盖不足、存在冲突、关键证据被截断或缺少必要证据类型 | 允许回答已支持部分，明确缺口 |
| `INSUFFICIENT` | 无可用证据，或任务硬性要求的原文证据缺失/不达最低门槛 | 不生成无依据的事实结论 |

判定必须任务相关：
- QA 可基于部分证据回答，但披露缺口；
- PAPER_COMPARE 只有一侧证据时应为 PARTIAL；
- LITERATURE_REVIEW 来源覆盖不足时应为 PARTIAL；
- 项目清单/数量查询可用经授权的数据概览回答；
- SELECTION_ASK 中选区文本是上下文，不自动等于充分证据。

原方案“有 userOverview 就直接 SUFFICIENT”过宽。必须同时满足：任务确属项目数据查询、概览来自当前用户有权访问的数据、项目/时间范围明确、问题仅询问概览实际包含的数量/清单/状态。涉及原因、评价或学术结论时不能直接判充分。

预算截断也不必然等于证据不足。关键证据被截断应 PARTIAL；若仅截断重复或低相关证据，仍可能 SUFFICIENT。若第一期无法判断重要性，可暂时保守判 PARTIAL，并记录为已知限制。

继续沿用现网字符预算，避免同时改变检索行为：

| 来源 | 默认预算 |
|---|---:|
| 原文 chunk | 2400 字 |
| 关系 | 1800 字 |
| 知识 | 1200 字 |
| 关系证据 | 600 字 |
| 总计 | 6000 字 |

`EvidenceFusionService` 只改为读取 `EvidenceBudgetProfile`，不复制第二套融合算法。QA 默认档案必须与现网一致。

### 2.4 引用校验需要分阶段，并与 claims 联动

`AnswerParser` 只负责容错解析和 DTO 转换；`AnswerValidator` 负责统一裁决：

1. 回答结构；
2. 引用对象是否属于本次 EvidenceBundle；
3. paperId/projectId/page 等来源是否一致；
4. quote 是否匹配原文；
5. 是否违反选区/任务来源约束；
6. claim 与 evidenceRef 是否匹配；
7. 去重与数量上限；
8. 空回答和超长回答处理。

建议把 `CIT_INVALID_CHUNK` 与 `CIT_INVALID_RELATION` 分开。quote 规范化第一期只做确定性规则：空白归一、CRLF/LF 统一、首尾空白清理、明确可识别的 Unicode 空白处理。不要用语义相似度兜底，否则可能把模型改写误判为原文引用。

PDF 断行连字符、上下标、公式字符等问题，应先用真实 PDF 样本建立正反例测试，再决定是否加入规范化规则。

引用被 DROP 后，必须重新检查依赖该引用的 claim。不能删除引用，却保留原来的 FACT 标签。

建议 `ValidatedAnswer` 增加联动结果：

```java
public record ValidatedAnswer(
    AnswerPayload payload,
    List<ValidationIssue> issues,
    boolean modified,
    boolean hasDroppedCitations,
    boolean hasDowngradedClaims
) {}
```

Claim 约束：
- FACT 必须有 CHUNK 证据；
- SYNTHESIS 必须有有效支持证据，或明确标记为非证据性概括；
- INFERENCE 要有可追溯依据，但不能伪装成原文陈述；
- HYPOTHESIS 必须标记待验证，并受 `AnswerPolicy` 控制。

### 2.5 选区文本与正式引用资格分离

明确以下原则：

```text
选区文本 = 用户提供的任务上下文
选区文本 ≠ 自动获得正式引用资格
选区文本 ≠ 必然足以回答问题
正式引用 = 必须通过证据对象与原文匹配校验
```

取消 `ensureSelectionCitation` 是正确的，但必须保留：
- 选区仍是本次任务的重要上下文；
- 不得为了凑引用数量引用无关段落；
- 用户输入的选区文本不能伪装成已验证的数据库 chunk；
- 需要跨文献补充时，必须确认任务允许且权限范围有效，并区分来源；
- 删除 `resolveChunkId` fallback 后，检查所有旧调用方是否仍依赖它。

## 3. SSE 与前端契约

### 3.1 `task_classified`

建议事件只暴露稳定、对前端有意义的分类信息：

```json
{
  "taskType": "QA",
  "objective": "回答用户的科研问题",
  "complexity": "MEDIUM",
  "source": "RULE",
  "status": "SUCCESS"
}
```

不要把模型对风险或确认要求的判断作为事件字段。

### 3.2 `evidence_ready.assessment`

建议稳定字段：

```json
{
  "status": "PARTIAL",
  "evidenceCount": 4,
  "originalChunkCount": 3,
  "citationAvailable": true,
  "conflictDetected": false,
  "budgetTruncated": false,
  "insufficientReasons": [],
  "missingEvidenceTypes": [],
  "assessmentVersion": "v1"
}
```

旧字段 `insufficient` 必须由服务端统一派生：

```java
insufficient = assessment.status() == EvidenceStatus.INSUFFICIENT;
```

不得让新旧字段分别计算。

前端先只解析 assessment，不立即展示未经校准的分数。后续文案应说明“当前证据能支持什么、还缺少什么”，而不是展示看似精确的置信度。

### 3.3 渐进启用

- 新增事件先只记录 taskType，不改变主要交互；
- assessment 先作为可选字段，旧事件无该字段时照常工作；
- claims 先在测试流量验证，再逐步启用；
- 模型不输出 claims 时继续兼容旧格式；
- 引用上限 3→12 不与校验器重构同时上线。

## 4. 建议实施顺序

### 阶段 0：代码映射与契约冻结

核对：
- `IntentDetector`
- `AgentPlanCoordinator` / `RuleAgentPlanner`
- `AgentOrchestrator`
- `RunContext`
- `EvidenceFusionService`
- `EvidenceProperties`
- `EvidenceBundle`
- `AnswerParser`
- 选区引用补齐与 `resolveChunkId`
- `AgentRunController`
- `AgentEventPublisher`
- 前端 `useChatRun.ts`、`types/assistant.ts`
- `biz_agent_run`、`biz_agent_tool_call`、`biz_run_usage` 真实字段和索引
- Flyway 最新迁移版本

交付 KEEP / MODIFY / ADD 映射表、真实 DTO 差异表、SSE 样例、测试基线和变更文件清单。

**Gate 0：** 未确认真实类、方法、字段和调用链前，不批量编码；无法从代码确认的现状标记为“待核实”。

### 阶段 1：任务分类与策略接入

- 新增分类契约和 `TaskClassifier`；
- 适配现有 `IntentDetector`，不替换现有规划主链路；
- 新增 `TaskStrategyResolver`；
- 先映射 QA、对比、分析、选区、文档动作等入口；
- 分类模型辅助由配置开关控制；
- `RunContext` 增加可选快照；
- 新增 `task_classified`，不改变既有计划执行逻辑。

**Gate 1：** 既有入口行为一致；模型关闭时完全可用；超时/异常/非法 JSON 均回退；分类器不能改变权限；无非预期模型调用；SSE 与对话回归通过。

### 阶段 2：引用校验与证据评估

先做引用校验，再接入证据状态提示。

A. 引用校验：
- 抽取 `AnswerValidator`；
- 移除选区强制补引用；
- 移除不可靠 chunk fallback；
- 建立 quote 规范化测试集；
- claim 与引用删除联动。

B. 证据评估：
- 新增 `EvidenceAssessor`；
- 明确三种状态；
- 保留现网字符预算；
- E4 概览按任务类型和权限范围判定；
- assessment 先影子运行，再启用面向用户的行为变化。

**Gate 2：** 不生成伪引用；选区不足时不补无关引用；判定矩阵通过；新旧 insufficient 一致；项目数据查询不被错误判不足；QA/对比/分析/选区回归通过。

### 阶段 3：提示词与前端能力启用

- 后端校验稳定后再启用 claims；
- 先验证 claims 输出稳定性与成本；
- 扩展前端 `ClaimKind`；
- 再决定是否放宽引用数量；
- 根据真实误判和用户反馈调整提示文案。

**Gate 3：** 无 claims 时正常回答；claims 异常可降级；FACT 无原文证据必降级；HYPOTHESIS 受策略控制；前端类型检查、SSE 和控制台检查通过。

## 5. 测试矩阵补充

### 5.1 分类边界

- 短消息但语义复杂；
- 长消息但只是简单事实查询；
- 多目标任务；
- 选区入口与普通 QA 冲突；
- 文档动作与普通总结词冲突；
- 模型给出未授权 taskType；
- 模型试图改变风险/确认要求；
- 项目或论文上下文缺失、无权限。

### 5.2 证据评估

| 场景 | 预期 |
|---|---|
| 无证据、无概览 | INSUFFICIENT |
| 只有图谱线索但任务要求原文 | PARTIAL 或 INSUFFICIENT，按任务策略 |
| 一个 chunk 相关但未覆盖关键点 | PARTIAL |
| 多个重复 chunk | 不因数量增加自动 SUFFICIENT |
| 关键证据存在未解决冲突 | PARTIAL |
| 关键证据被截断 | PARTIAL |
| 项目清单查询且有权威概览 | SUFFICIENT |
| 概览越权或范围不清 | 不得 SUFFICIENT |
| 对比任务只有一侧证据 | PARTIAL |

### 5.3 引用边界

- quote 跨行、CRLF/LF、Unicode 空白；
- PDF 断行连字符；
- 同一 quote 在同一论文多个位置出现；
- 同一 chunk 多个引用；
- 引用删除后 claim 仍引用已删除 evidenceRef；
- paperId 正确但 chunkId 不属于本次 EvidenceBundle；
- 选区文本不是数据库 chunk；
- 模型引用召回结果之外的 chunk。

## 6. 灰度、观测与回滚

原计划缺少这一部分，建议增加独立开关：

| 功能 | 初始策略 |
|---|---|
| 模型辅助分类 | 先关闭，完成规则回归后开启 |
| EvidenceAssessment | 先影子运行 |
| 新 AnswerValidator | 完成回归后启用 |
| claims 输出 | 先关闭，测试稳定后灰度 |
| 引用数量上限 | 先保持现网值 |

关键观测指标：

- 分类模型调用率、超时率、规则回退率、分类耗时 P50/P95；
- 各任务的证据状态分布、无原文 chunk 回答比例、冲突数、预算截断率；
- 引用 DROP 比例、quote 不匹配比例、FACT 降级比例、选区无引用比例；
- 分类额外 token、总回答 token、Agent 总耗时、SSE 失败率。

回滚原则：
- 分类模型可独立关闭，规则分类继续运行；
- 证据评估可停止消费结果，保留影子日志；
- claims 可独立关闭，解析器兼容旧格式；
- 不得因关闭新校验器而恢复已确认有风险的伪引用自动回填；
- 本轮无 DDL，`context_json` 新字段必须可空、向后兼容。

## 7. 原草案逐项修改清单

| 原位置 | 修改 |
|---|---|
| §2.1 `task_classified` | 去掉模型决策风险/确认字段；增加分类状态和降级原因 |
| §2.2 assessment | 暂缓核心使用 qualityScore/sourceCoverage；增加 assessmentVersion |
| §2.3 HYPOTHESIS | 改由 AnswerPolicy 控制 |
| §2.4 claims 提示词 | 后置启用，先验证解析和校验 |
| §2.5 选区引用 | 区分上下文与正式引用资格 |
| §3.1 TaskDefinition | 拆分 Classification / TaskPolicy / ExecutionPolicy |
| §3.1 分类降级 | 取消 FALLBACK_QA |
| §3.2 TaskStrategy | 暂缓 allowReplan |
| §3.4 EvidenceAssessment | 增加原文 chunk 计数、截断和版本字段 |
| §3.5 AnswerValidator | 增加引用删除与 claims 联动 |
| §4 数据模型 | 保持无 DDL |
| §5 测试 | 增加边界测试与质量指标 |
| §6 风险 | 增加灰度、观测和回滚 |

## 8. 最终建议

推荐路线：

**代码映射与契约冻结 → 任务分类与策略接入 → 引用校验修正 → 证据评估影子运行 → claims、前端提示和引用上限渐进启用。**

三个最重要的决策：

1. 分类器只理解任务，不决定权限和执行风险。
2. 证据充分性是任务相关的可回答性判断，不是 chunk 数量或最高相似度的简单阈值。
3. 引用校验优先保证真实性；宁可明确无引用或证据不足，也不能为了界面完整性自动补造引用。

本轮无需推翻现有 Agent 主链路，也无需新增数据库表。实施前必须对照当前仓库核对 Java 类、DTO、Mapper、Flyway 和前端事件消费位置。任何无法从代码确认的现状都应标记为“待核实”，不要把建议新增的类或字段误写为现有能力。
