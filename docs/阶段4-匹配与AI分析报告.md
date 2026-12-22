# 引用论文自动获取模块：阶段 4 匹配与 AI 分析报告

> 依据：`d:\knowledge-galaxy\引用论文自动获取_开发指令.md` §2.4、§2.5、§3 阶段 4
> 执行日期：2026-12-22
> 执行范围：实现正式匹配置信度定级（HIGH / MEDIUM / LOW）与 AI 重要程度分析（CORE / IMPORTANT / NORMAL、加权评分、引用类型、推荐理由、置信度），结果落库并接入任务与额度体系；不包含阶段 5 前端选择弹窗、不包含 PDF 下载与手动上传。

---

## 1. 本次完成内容

1. 按 §2.4 新增 `MatchConfidenceEvaluator`：
   - HIGH：DOI 一致且标题相符，或标题、作者、年份均一致 → `match_status=MATCHED`（自动确认）；
   - MEDIUM：标题相似但部分信息缺失或不一致 → `match_status=CANDIDATE`（保留候选，用户确认）；
   - LOW：无可靠候选 → `match_status=FAILED`，不下载。
2. 检索服务（阶段 3）接入正式定级：命中后按检索前原始元数据与候选元数据定级并写入 `match_confidence`；检索无可靠候选时写入 `FAILED + LOW`；`search_candidate` 快照增加原始元数据、定级结果与原因，便于追溯与重新定级。
3. 按 §2.5 新增 `ReferenceAnalysisService`（异步任务 `REFERENCE_ANALYSIS`）：
   - 输入核心论文标题、摘要、关键词及最新已完成结构化摘要中的研究问题、方法、实验设计；
   - 输入参考文献元数据、摘要与正文引用上下文；
   - 提示词外置到 `prompts/reference-importance.md`，包含有重要程度等级、8 类引用类型、五维评分、推荐理由与置信度规则；
   - 评分权重做成可配置项（默认：方法与模型 30%、研究问题 20%、引用作用 20%、实验 15%、内容 15%）；提示词按当前权重生成，后端按模型返回的五维分数用同一套权重重新加权计算总分（归一无误），避免模型算分不稳定；
   - 缺少正文引用上下文时由后端强制 `confidence=LOW`，不猜测；
   - 校验模型输出：仅接受本批 `referenceId`，未知/重复 ID 忽略，非法枚举回退，缺少分数/理由的条目不写入，保证不污染已有文献数据。
4. AI 调用遵循项目统一规范：
   - 使用 `EffectiveModelResolver.resolveSnapshot` 做任务模型快照解析（含账号/项目默认与离线 mock）；
   - 使用其返回的 `ModelClient`（由 `ModelClientFactory` / `ModelClientConfig` 包装为 `InstrumentedModelClient`）调用模型；
   - 使用 `ModelCallContext.open` 记录调用日志上下文；
   - 使用 `QuotaService.consume` 按批次扣除额度；任务写入 `biz_task`，由 `TaskWorker` 轮询执行并更新进度。
5. AI 失败保护：单批失败只影响本批，其余批次继续；全部批次失败时任务标记 `FAILED`，已入库文献元数据、检索结果与匹配等级保持不变，列表接口仍可查看全部文献；额度不足时立即中止任务。
6. 分析快照写入 `biz_reference_paper.analysis_snapshot`，包含任务 ID、模型档案/模型名/provider/计费来源、五维分数、权重、AI 原始分、是否采用后端加权分、最终等级/类型/理由/置信度、是否有引用上下文等。

---

## 2. 新增与修改文件

### 2.1 新增代码与资源

| 文件 | 说明 |
|---|---|
| `backend/src/main/resources/prompts/reference-importance.md` | AI 重要程度分析提示词（等级/类型/权重/理由/置信度/严格 JSON 约束） |
| `backend/src/main/java/com/researchos/reference/analysis/ReferenceAnalysisProperties.java` | 分析配置：批次大小、摘要/上下文截断长度、五维权重 |
| `backend/src/main/java/com/researchos/reference/analysis/ReferenceAnalysisService.java` | 匹配定级刷新、AI 分批调用、输出解析校验、加权算分、结果与快照落库、任务执行 |
| `backend/src/main/java/com/researchos/reference/search/MatchConfidenceEvaluator.java` | §2.4 匹配置信度评估器（候选定级 + 已入库记录重评估） |
| `backend/src/main/java/com/researchos/reference/dto/ReferenceAnalyzeRequest.java` | 分析任务请求（可选 `referenceIds`） |

### 2.2 修改文件

| 文件 | 修改说明 |
|---|---|
| `ReferencePaper.java` | 新增 `analysisSnapshot` 字段与访问器 |
| `ReferenceSearchService.java` | 接入 `MatchConfidenceEvaluator`，命中写入正式置信度与 `MATCHED/CANDIDATE`，无候选写入 `FAILED + LOW`，快照记录原始元数据与定级信息 |
| `ReferenceSearchItemResponse.java` | 新增 `matchConfidence` 字段 |
| `ReferencePaperController.java` | 新增 `POST .../reference-papers/analyze` 异步任务接口 |
| `TaskService.java` | 新增 `createReferenceAnalysisTask`（项目+论文+模型快照进行中任务去重，保存 `referenceIds` 到 `outputData`） |
| `TaskWorker.java` | 注册 `REFERENCE_ANALYSIS` 任务分支 |
| `PromptTemplates.java` | 加载 `reference-importance.md` 并提供 `referenceImportance()` |
| `application.yml` | 新增 `app.reference-analysis.*` 配置块（支持环境变量覆盖） |
| `.env.example` | 增加阶段 4 权重与批次大小环境变量说明 |

### 2.3 新增迁移与测试

| 文件 | 说明 |
|---|---|
| `database/migration/V39__reference_analysis_snapshot.sql` | `biz_reference_paper` 增量增加 `analysis_snapshot JSON` 列 |
| `backend/src/test/java/com/researchos/reference/search/MatchConfidenceEvaluatorTest.java` | HIGH / MEDIUM / LOW 定级、历史快照重评估、未检索保持未分类等 6 个用例 |
| `backend/src/test/java/com/researchos/reference/analysis/ReferenceAnalysisServiceTest.java` | 加权评分落库、缺上下文强制 LOW、自定义权重与非法字段回退、部分批次失败、全部失败不改库、任务请求校验等 8 个用例 |
| `backend/src/test/java/com/researchos/reference/search/ReferenceSearchServiceTest.java` | 更新并补充 DOI 精确但标题不符 → MEDIUM/CANDIDATE 用例等 |

---

## 3. 新增接口

```
POST /api/v1/projects/{projectId}/papers/{paperId}/reference-papers/analyze
Authorization: Bearer <token>
Content-Type: application/json（可选）

{ "referenceIds": [533, 544, 548] }   // 省略或为空数组时分析全部有效引用文献
```

- 返回 `data` 为 `TaskResponse`（`taskType=REFERENCE_ANALYSIS`、`businessId=paperId`、`status`、`progress` 等）；通过现有 `GET /api/v1/tasks/{id}` 查询进度与结果。
- 权限：执行 `PaperService#requireAccessibleInProject`；未登录 401，跨项目文献 42200。
- 请求校验：传入的 `referenceIds` 必须全部属于当前项目与核心论文；该论文没有引用文献时返回 42200。

---

## 4. 实现规则与配置

### 4.1 匹配置信度（§2.4）

| 情形 | 置信度 | match_status | 说明 |
|---|---|---|---|
| DOI 查询命中且标题相似度 ≥ 0.80 | HIGH | MATCHED | 自动确认 |
| DOI 一致但标题缺失/不相似 | MEDIUM | CANDIDATE | 保留候选，用户确认 |
| 无 DOI 标题检索：标题、作者、年份均一致（标题分数 ≥ 0.80、作者有重合、年份相等） | HIGH | MATCHED | 自动确认 |
| 标题通过但作者/年份缺失或不一致，或标题仅部分相似 | MEDIUM | CANDIDATE | 保留候选，用户确认 |
| 无可靠候选（检索完成且原为 UNMATCHED） | LOW | FAILED | 标记失败，不下载 |

- 是否命中仍由阶段 3 的候选校验（标题/作者/年份/期刊评分）把关；阶段 4 在此基础上做正式定级。
- 所有数据源均失败时仍保持原记录不变（阶段 3 逻辑），不误标为 LOW/FAILED。

### 4.2 AI 重要程度（§2.5）

- **等级**：`CORE` / `IMPORTANT` / `NORMAL`；提示词明确要求模型来源、关键理论、核心基线即使总分不高也要重点推荐；引用不代表认同，对比/批评引用按实际作用判断。
- **五维评分**：`methodModel`（方法与模型）、`researchQuestion`（研究问题）、`citationRole`（引用作用）、`experiment`（实验）、`content`（内容），每维 0–100；默认权重 30/20/20/15/15，可配置。后端优先使用五维分数加权（按当前配置权重归一化）得到 `importance_score`，模型未返回完整五维分时回退使用模型给出的 `score`。
- **引用类型**：严格限制为 8 个中文枚举：理论基础、方法或模型来源、核心技术依据、对比基线、研究问题依据、实验设计或指标依据、背景介绍、一般参考；非法值回退为“一般参考”。
- **置信度**：`HIGH` / `MEDIUM` / `LOW`；模型给出的非法值回退 LOW；**参考文献无正文引用上下文时后端强制 LOW**，避免猜测。
- **推荐理由**：截断至 2000 字符；缺失时使用保守占位并仍可查看该文献。
- **核心论文上下文来源**：`biz_paper.title / abstract_text / keywords` + 最新一条 `biz_paper_summary`（`summary_type=STRUCTURED`、`status=COMPLETED`）中的 `researchProblem`、`method`、`experiments`、`dataAndMaterials`；若不存在则明确标注“未提供”，提示模型不得猜测。

### 4.3 环境变量（可选）

```
REFERENCE_ANALYSIS_BATCH_SIZE=8
REFERENCE_ANALYSIS_CORE_ABSTRACT_CHARS=1500
REFERENCE_ANALYSIS_REF_ABSTRACT_CHARS=900
REFERENCE_ANALYSIS_CITATION_CONTEXT_CHARS=600
REFERENCE_WEIGHT_METHOD_MODEL=0.30
REFERENCE_WEIGHT_RESEARCH_QUESTION=0.20
REFERENCE_WEIGHT_CITATION_ROLE=0.20
REFERENCE_WEIGHT_EXPERIMENT=0.15
REFERENCE_WEIGHT_CONTENT=0.15
```

---

## 5. 数据库变更

- Flyway 已应用 `V39__reference_analysis_snapshot.sql`（`version=39, description=reference analysis snapshot, success=1`）。
- `biz_reference_paper` 新增 `analysis_snapshot JSON NULL`；阶段 4 复用 V37 既有字段 `match_confidence`、`importance_level`、`importance_score`、`citation_type`、`recommendation_reason`、`recommendation_confidence`，未修改既有列。
- 旧表 `biz_paper_reference` 未读写。

---

## 6. 验证结果

### 6.1 构建与单元测试

- 全量测试：`mvn -q test` 共 51 个测试类、250 个用例，0 失败、0 错误、0 跳过。
- `mvn -q -DskipTests package` 成功；重启后端后 `/actuator/health=UP`，Flyway V39 已应用。
- 测试覆盖：DOI/标题匹配 HIGH 与 MEDIUM、缺作者/年份降级、拒绝候选 LOW；加权总分服务端重算；缺少上下文强制 LOW；非法模型输出与越界 referenceId 过滤；部分批次失败保留成功结果；全部批次失败抛错且不改文献数据；任务请求权限/归属/空引用校验。

### 6.2 真实论文联调（2026-12-22）

验证样本：`project 6 / paper 16`（FR-PatchCore 论文），重新 GROBID 提取得到 32 条引用文献（id 533–564）。

| 步骤 | 请求 | 结果 |
|---|---|---|
| 学术检索与正式定级 | `POST .../reference-papers/search` body `{"referenceIds":[533,548,544]}` | 3/3 `FOUND`；533 `MATCHED/HIGH/CROSSREF`、544 `MATCHED/HIGH/CROSSREF`、548 `MATCHED/HIGH/OPENALEX`；均获取摘要 |
| 发起 AI 分析 | `POST .../reference-papers/analyze` body `{"referenceIds":[533,544,548]}` | HTTP 200，创建任务 id=88，`taskType=REFERENCE_ANALYSIS`、`businessId=16`、`status=PENDING` |
| 任务执行 | 轮询 `GET /api/v1/tasks/88` | `COMPLETED`，进度 100 |
| 结果 544（PatchCore，核心基线/方法来源） | `GET .../reference-papers` | `importanceLevel=CORE`、`importanceScore=93.00`、`citationType=方法或模型来源`、`recommendationConfidence=HIGH`；理由明确说明本文 FR-PatchCore 是该文献 PatchCore 的扩展，属于核心方法来源与主要基线 |
| 结果 533（AnoDFDNet，背景性引用） | 同上 | `NORMAL`、`26.25`、`背景介绍`、`LOW`；理由说明仅在异常来源回顾中引用，与本文 PatchCore 方法关联有限 |
| 结果 548（早期 GAN/自编码器背景） | 同上 | `NORMAL`、`23.75`、`背景介绍`、`LOW`；理由说明属于背景性回顾，无直接方法支撑 |
| 数据库核对 | 只读 SQL | 3 条均为 `match_status=MATCHED`、`match_confidence=HIGH`；`analysis_snapshot` 约 700 字符，包含 `dimensionScores`（如 544：methodModel 100 / researchQuestion 85 / citationRole 95 / experiment 85 / content 95）、权重、`modelName=deepseek-v4.1-flash`、`dimensionWeighted=true`；平台已按 30/20/20/15/15 重算分数（544 加权结果 93.00 与落库一致） |

原始响应保存在 `D:\knowledge-galaxy\引用论文测试输出\`（`stage4_extract_p16.json`、`stage4_search_p16.json`、`stage4_analyze_request.json`、`stage4_task_result.json`、`stage4_list_p16.json`）。

### 6.3 未执行的真实场景

- 未对 32 条全部引用文献执行完整 AI 分析（仅选择 3 条做真实模型联调，控制调用量）；全量分批、部分失败与全部失败行为由单元测试覆盖。
- 未做前端页面验证（阶段 5 范围）。

---

## 7. 已知限制与遗留事项

1. **未检索的文献不自动定级**：若未先执行学术检索，引用文献保持 `UNMATCHED` 且无 `match_confidence`；匹配定级依赖检索结果。前端流程应在检索后触发分析（阶段 5 处理）。
2. **核心论文上下文**：研究问题/方法/实验设计来自最新已完成结构化摘要；若核心论文尚未生成结构化摘要，提示词中标记“未提供”，AI 判断质量与置信度会下降，但不会编造。
3. **权重与等级**：后端按配置权重重算总分；等级由模型结合评分与“核心方法/理论/基线优先”规则给出，后端不做机械强制提升，避免把普通引用误升为 CORE。如后续需要更严格阈值，可在配置中增加等级阈值与强制提升规则。
4. **批次耗时与额度**：每批默认 8 条消耗 1 次额度；整篇 32 条约 4 批，100+ 条需更多批次与模型调用时间，依赖异步任务轮询；可在 `.env` 调整 `REFERENCE_ANALYSIS_BATCH_SIZE`。
5. **阶段 3 外部数据源限制延续**：OpenAlex 无 Key 共享每日预算、Semantic Scholar 标题检索易 429、Unpaywall 需真实邮箱；建议生产配置 API Key 与联系邮箱。
6. **验证测试记录**：阶段 4 验证产生的 32 条引用文献记录（project 6 / paper 16）及 1 条 `REFERENCE_ANALYSIS` 任务记录（id=88）已按用户确认全部清空；`biz_reference_paper` 与 `biz_task` 中的 `REFERENCE_ANALYSIS` 记录当前为 0，V39 表结构与既有数据未受影响。审计日志与额度流水保留。
