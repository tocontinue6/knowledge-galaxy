# P0 图谱投影写路径审计与契约确认

> 阶段：P0（审计与契约）
> 日期：2026-12-18
> 依据：[ResearchOS Neo4j 接入与个人记忆建设方案](../ResearchOS%20Neo4j%20接入与个人记忆建设方案.md) §9 P0、`docs/补充要求.md` §6.3、§11
> 方式：只读代码走查，未修改任何业务代码与迁移脚本
> 结论：写路径已全覆盖，发现 6 处方案需修正项，已同步回主方案；无阻断进入 P1 的问题

---

## 1. 审计范围与方法

1. 全量搜索 `itemMapper` / `relationMapper` / `sourceMapper` 及其别名（`knowledgeItemMapper` 等）的 `insert` / `update` / `delete` 调用，共 36 处，逐项归类。
2. 搜索直接写 `biz_knowledge_item` / `biz_knowledge_relation` / `biz_knowledge_source` 的注解 SQL 与批量级联，发现 `ProjectCascadeMapper` 的批量软删。
3. 审计间接路径：项目删除、论文解除关联、论文解析与重解析、图谱版本创建/发布/恢复、去重合并与撤销、举报下架、AI 抽取与图谱草稿。
4. 确认后端无 MyBatis XML mapper，所有 SQL 均在注解或 Lambda Wrapper 中。
5. 核对现有 Controller 契约风格、权限校验方式与迁移规范。

---

## 2. 写路径清单

### 2.1 知识节点（`biz_knowledge_item`）

| 编号 | 写路径 | 入口 | 写入内容 | 投影事件 | 备注 |
|---|---|---|---|---|---|
| W1 | `KnowledgeService.create`（KnowledgeService.java:108-129） | `POST /api/v1/projects/{projectId}/knowledge` | 插入节点 `PENDING` + 人工来源证据 `APPROVED` | `node.upsert` | 证据不投影 |
| W2 | `KnowledgeService.createDraft`（KnowledgeService.java:134-154） | `ChatService.java:123/147`、`PaperSelectionService.java:126` | 插入节点 `PENDING` + 证据 `PENDING` | `node.upsert` | Agent 保存回答/笔记、选区沉淀知识 |
| W3 | `KnowledgeExtractionService.extractForTaskResult`（KnowledgeExtractionService.java:114-178） | `TaskWorker` 的 `KNOWLEDGE` / `KNOWLEDGE_GRAPH` 任务 | 批量插入节点 `PENDING` + 证据 `PENDING` | `node.upsert`（同批次） | 抽取不做删除，重复执行只新增 |
| W4 | `KnowledgeService.update`（KnowledgeService.java:156-181） | `PUT /api/v1/knowledge/{id}` | 更新标题/别名/内容/类型/标签/纠错标记 | `node.upsert` | 不改变 `review_status` |
| W5 | `KnowledgeService.review`（KnowledgeService.java:266-280） | `POST /knowledge/{id}/approve`、`/reject` | 更新 `review_status` | `node.upsert` | 节点全量投影，驳回也投影 |
| W6 | `KnowledgeService.batchReview`（KnowledgeService.java:213-252） | `POST /projects/{projectId}/knowledge/batch-review` | 批量更新 `review_status` | `node.upsert`（同批次） | 只处理 `PENDING` 节点 |
| W7 | `KnowledgeService.delete`（KnowledgeService.java:190-202） | `DELETE /api/v1/knowledge/{id}` | 软删节点 + 软删证据 | `node.delete` | **不软删关系**，消费端随节点删除停用关联关系 |
| W8 | `ModerationReportService.softDeleteKnowledge`（ModerationReportService.java:176-185） | 管理端举报处理 `TAKE_DOWN` | 软删节点 + 软删证据 | `node.delete` | 与 W7 语义一致 |
| W9 | `KnowledgeDedupReviewService.confirmMerge`（KnowledgeDedupReviewService.java:112-180） | `POST /knowledge/{id}/dedup/confirm` | 移动证据到主节点、软删重复节点的关系、软删重复节点 | `node.delete` + `relation.delete`（仅原本 `APPROVED` 的关系） | 主节点投影属性不变，无需发事件 |
| W10 | `KnowledgeDedupReviewService.undoMerge`（KnowledgeDedupReviewService.java:206-242） | `POST /knowledge/{id}/dedup/undo` | 移回证据、恢复关系 `deleted=0`、恢复节点 `deleted=0` | `node.upsert` + `relation.upsert`（仅恢复后 `APPROVED` 的关系） | 同批次 |
| W11 | `KnowledgeGraphVersionService.restore`（KnowledgeGraphVersionService.java:261-343） | `POST /projects/{projectId}/knowledge/graph/versions/{versionId}/restore` | 复用节点更新为 `APPROVED`、新建缺失节点、软删不在快照的已审核节点、软删当前全部关系、按快照插入新关系 `APPROVED` | `node.upsert` / `node.delete` / `relation.delete` / `relation.upsert`（同批次） | 关系 ID 会重建，事件按实际 ID 发布 |
| W12 | `ProjectService.delete`（ProjectService.java:146-163） | `DELETE /api/v1/projects/{projectId}` | `ProjectCascadeMapper.softDeleteKnowledge` 批量软删项目下全部节点 + 证据 | 批量 `node.delete`（同批次） | **批量 SQL 不经过单条服务**，必须在同一事务内查询受影响节点 ID 并发布事件；关系未软删，消费端随节点删除停用 |

### 2.2 知识关系（`biz_knowledge_relation`）

| 编号 | 写路径 | 入口 | 写入内容 | 投影事件 | 备注 |
|---|---|---|---|---|---|
| R1 | `KnowledgeGraphService.create`（KnowledgeGraphService.java:318-353） | `POST /projects/{projectId}/knowledge/relations` | 插入关系 `APPROVED` + 证据 `APPROVED` | `relation.upsert` | 人工创建直接生效 |
| R2 | `KnowledgeGraphService.update`（KnowledgeGraphService.java:355-368） | `PUT /api/v1/knowledge/relations/{relationId}` | 更新类型/标签/描述 | 仅当前 `APPROVED` 时 `relation.upsert` | `PENDING` / `REJECTED` 不投影，不发事件 |
| R3 | `KnowledgeGraphService.delete`（KnowledgeGraphService.java:370-381） | `DELETE /api/v1/knowledge/relations/{relationId}` | 软删关系 + 软删证据 | 仅原本 `APPROVED` 时 `relation.delete` | `PENDING` 未投影，不发事件 |
| R4 | `KnowledgeGraphService.review`（KnowledgeGraphService.java:690-707） | `POST /knowledge/relations/{id}/approve`、`/reject` | 仅 `PENDING` 可审：通过置 `APPROVED`，驳回置 `REJECTED` | 通过 `relation.upsert`；驳回 `relation.delete` | 驳回即转出投影 |
| R5 | `KnowledgeGraphService.batchReviewRelations`（KnowledgeGraphService.java:398-439） | `POST /projects/{projectId}/knowledge/relations/batch-review` | 批量审核 `PENDING` 关系 | 同 R4，同批次 | 只处理 `PENDING` |
| R6 | `KnowledgeGraphService.suggest`（KnowledgeGraphService.java:445-532） | `POST /projects/{projectId}/knowledge/relations/suggest` | AI 推荐插入 `PENDING` 关系 + 证据 `PENDING` | 无 | 未达投影准入 |
| R7 | `KnowledgeGraphService.importGraph`（KnowledgeGraphService.java:534-613） | `POST /projects/{projectId}/knowledge/graph/import` | 导入节点（`PENDING` / `APPROVED`）+ 关系 `APPROVED` | `node.upsert` + `relation.upsert`（同批次） | 节点状态由请求决定，默认 `PENDING` |
| R8 | `KnowledgeGraphDraftService` 关系生成（KnowledgeGraphDraftService.java:578-586） | `KNOWLEDGE_GRAPH` 任务 | 批量插入 `PENDING` 关系 + 证据 `PENDING` | 无 | 未达投影准入 |

### 2.3 证据与辅助写入（不产生投影事件）

| 编号 | 写路径 | 原因 |
|---|---|---|
| E1 | `KnowledgeService.insertSources`（KnowledgeService.java:301-322） | 实体来源证据，不投影；`sourceCount` 由 MySQL 补全 |
| E2 | `KnowledgeRelationEvidenceService.append / deleteByRelation`（KnowledgeRelationEvidenceService.java:29-54） | 关系证据正文，不投影；`evidenceText` 由 MySQL 补全 |
| E3 | `KnowledgeGraphDraftService` 去重标记更新（KnowledgeGraphDraftService.java:322-332） | 只改 `dedup_status / duplicate_of_id / dedup_key`，不在投影属性中 |
| E4 | `KnowledgeDedupReviewService.dismiss`（KnowledgeDedupReviewService.java:186-200） | 只清去重标记，不改投影属性 |
| E5 | `KnowledgeGraphVersionService.create / publish / createAndPublish`（KnowledgeGraphVersionService.java:68-124） | 只写版本快照表；`published` 标志由 MySQL 补全 |
| E6 | `ProjectPaperService.unlink`（ProjectPaperService.java:124-132） | 只软删项目-文献关联，**不修改知识、关系与证据** |
| E7 | `PdfParsePipeline` / `DocxParsePipeline` / `PaperIngestSupport` | 只写论文、页面、分块与项目关联，不修改知识 |
| E8 | `PaperEnhancementService`（PaperEnhancementService.java:118/126） | 只软删文献引用/摘要，不修改知识 |
| E9 | `ExportService`、`ResearchGapService`、`KnowledgeMatcher`、`GraphViewStatsService` | 只读 |

### 2.4 间接路径结论

| 场景 | 现状 | 一期投影处理 |
|---|---|---|
| 论文解除项目关联 | 只软删 `biz_project_paper`，知识/关系/证据保持原状 | 不产生投影事件；主方案原“论文移除重新计算来源并生成事件”的表述改为现状说明 |
| 论文解析 / 重解析 | 只写 `biz_paper` / `biz_paper_page` / `biz_paper_chunk` | 不产生投影事件；关系 `evidenceChunkId` 可能指向旧分块，属现状问题，不在一期处理 |
| 项目删除 | 批量软删节点与证据，不软删关系 | 同事务批量 `node.delete`；消费端停用关联关系 |
| 图谱版本恢复 | 复用/新建节点、软删节点、全量重建关系 | 同批次四类事件 |
| 去重合并 / 撤销 | 软删节点与关系 / 恢复节点与关系 | 按最终状态发 `node.delete` / `node.upsert` / `relation.delete` / `relation.upsert` |

---

## 3. 状态语义确认

### 3.1 三类状态互不混用

| 字段 | 所属 | 取值 | 对投影的影响 |
|---|---|---|---|
| `review_status` | 知识节点、关系各自独立 | `PENDING / APPROVED / REJECTED` | 节点全量投影；关系仅 `APPROVED` 投影 |
| `publish_status` | 图谱版本快照 `biz_knowledge_graph_version` | `DRAFT / PUBLISHED` | **不参与投影准入**，只影响响应的 `published` 标志 |
| `projection_version` | 新增列，节点与关系各一 | 单调递增整数 | 事件 `aggregateVersion` 的唯一来源 |

### 3.2 投影准入复核

- 节点：`deleted = 0` 全部投影，携带 `reviewStatus`；`PENDING` 与 `REJECTED` 节点同样投影，与当前图谱页“节点展示待审核、边只展示已审核”的现状一致。
- 关系：仅 `reviewStatus = APPROVED` 且两端节点均 `deleted = 0`。
- 关系从 `APPROVED` 变为 `REJECTED`（审核驳回）时发 `relation.delete` 墓碑；`PENDING` 关系本来不投影，不产生事件。
- 节点删除（W7/W8/W12）不软删关系，消费端处理 `node.delete` 时同步停用该节点全部投影关系；对账时排除端点已删除的关系。
- 去重合并隐藏关系（`KnowledgeDedupReviewService.confirmMerge`）按原 `review_status` 判断：`APPROVED` 发 `relation.delete`，`PENDING` 不发。

### 3.3 投影版本维护规则

1. `projection_version` 初始为 0，每次投影相关写操作在同一事务内自增 1。
2. 事件携带自增后的版本作为 `aggregateVersion`；删除事件同样携带新版本。
3. 现有 `biz_knowledge_item.version` 与 `biz_knowledge_relation.version` 只有表结构，代码未维护，不复用。
4. 批量路径（W6、W11、W12、R5、R7）在同事务内逐条或批量更新 `projection_version`，保证同批事件版本单调。
5. 消费端只接受 `incomingVersion > storedProjectionVersion`，旧事件不覆盖新版本。

---

## 4. 接口契约确认

### 4.1 现有图接口与路由条件

| 接口 | 参数/条件 | 路由 |
|---|---|---|
| `GET /api/v1/projects/{projectId}/knowledge/graph` | `keyword != null` | 强制 MySQL（保持 `title / alias / content` 匹配语义） |
| 同上 | `paperId != null` | 强制 MySQL（来源论文关系在 MySQL 证据表） |
| 同上 | `includePendingRelations = true` | 强制 MySQL（投影不含 `PENDING` 关系） |
| 同上 | 其余组合（`view / knowledgeType / relationType / reviewStatus / nodeId / depth / limit`） | READY 走 Neo4j，其余走 MySQL |
| `GET /api/v1/projects/{projectId}/knowledge/graph/paths` | 无 | READY 走 Neo4j，其余走 MySQL |
| `GET /api/v1/projects/{projectId}/knowledge/cross-paper` | 无 | 图取直接邻居：READY 走 Neo4j；论文分组、证据、年份等始终 MySQL |
| `GET /api/v1/knowledge/relations/{relationId}` | 无 | 始终 MySQL（关系详情与证据） |
| `GET /api/v1/knowledge/{id}/relations` | 无 | 始终 MySQL（知识详情页直接关联，需标题补全） |
| `GET /api/v1/knowledge/{id}/graph-views` | 无 | 始终 MySQL（类型映射） |

### 4.2 图谱视图查询的响应补全（Neo4j 只返回图结构）

`GraphNodeResponse` / `GraphEdgeResponse` / `KnowledgeGraphResponse` 字段不变；Neo4j 查询后由 MySQL 补全：

| 响应字段 | 来源 | 说明 |
|---|---|---|
| `nodes[].sourceCount` | MySQL `biz_knowledge_source` 按 `knowledge_id` 计数 | 不投影到 Neo4j |
| `nodes[].degree` | 返回边端点计数 | 与 MySQL 实现口径一致（当前返回子图度数） |
| `nodes[].published`、`edges[].published` | MySQL 已发布快照 `publishedMembership` | 解析快照得到节点 ID 与边键集合 |
| `edges[].sourceType`、`edges[].evidenceText` | MySQL `biz_knowledge_relation` 批量 `IN` 查询 | 证据正文不进 Neo4j |
| `stats`、`viewStats` | MySQL 全量查询与 `GraphViewStatsService` | 一期保持口径一致，后续可优化为缓存或图库聚合 |

排序与截断：图谱视图按 `mysqlId DESC` 排序，取 `limit + 1` 判断 `truncated`，与现有 MySQL 实现一致。

`relationTypeFilter != null` 时只保留关系两端节点；`nodeId != null` 时在满足视图、类型、审核筛选的可见关系上做 1-2 跳 BFS；`center` 不在筛选结果中时返回空。这些语义由 `Neo4jGraphRepository` 等价实现，并在 P2 单测中逐条对照 MySQL 结果。

### 4.3 Agent 六工具兼容确认

| 工具 | 参数 | 底层方法 | 路由 |
|---|---|---|---|
| `search_entities` | `query / knowledgeType / limit` | `KnowledgeMatcher` | 始终 MySQL |
| `get_entity_neighborhood` | `knowledgeId / entityName / depth / relationType` | `KnowledgeGraphService.graph` | 走 4.1 路由（`includePendingRelations=false`，无 keyword/paperId，可走 Neo4j） |
| `find_relation_paths` | `sourceId / sourceName / targetId / targetName / maxDepth / maxPaths` | `GraphExplorationService.paths` | 走路由 |
| `get_relation_detail` | `relationId` | `KnowledgeGraphService.relationDetail` | 始终 MySQL |
| `explore_cross_paper` | `knowledgeId / entityName` | `GraphExplorationService.crossPaper` | 邻居走路由，分组与证据 MySQL |
| `list_entity_evidence` | `knowledgeId / entityName / limit` | `KnowledgeSourceMapper` | 始终 MySQL |

工具名称、参数、返回结构与证据引用协议均不变；关系证据继续回 MySQL。

### 4.4 路径与跨论文的补全字段

- 路径边：`sourceTitle / targetTitle` 由返回节点映射补全；`sourceType`、`paperTitle`、`evidenceText` 由 MySQL 批量补全；其余字段来自投影。
- 跨论文：Neo4j 只替换 `GraphExplorationService` 中“读取已审核关系与直接邻居”的取数步骤，`matchesOf`、分组与证据仍使用现有 MySQL 逻辑。

### 4.5 分页结构修正

现有 `PageResult` 字段为 `{ records, total, pageNum, pageSize }`（PageResult.java:10-58），不是主方案原写的 `{ items, page, pageSize, total }`。新增管理接口与记忆接口的分页响应统一使用 `PageResult`。

### 4.6 新增接口风格确认

- 管理接口：`@RequestMapping("/api/v1/admin/graph-projection")`，每个方法 `@Operation` + `@WebLog`，`@AuthenticationPrincipal AuthPrincipal`，方法内 `requireAdmin`（`!"ADMIN".equals(principal.roleCode())` 抛 `ResultCode.FORBIDDEN`），返回 `Result<T>`；与 `AdminConfigController` 一致。
- 记忆接口：`@RequestMapping("/api/v1/memories")`，用户级，使用 `principal.userId()` 做归属校验；返回 `Result<T>`；与 `AiPreferenceController` 风格一致。
- 错误码沿用现有 `ResultCode`：`STATE_CONFLICT(40900)`、`PARAM_INVALID(40000)`、`FORBIDDEN(40300)`、`NOT_FOUND(40400)`。

---

## 5. 迁移设计核对（V28 / V29）

### 5.1 核对结论

| 规范项 | V28 投影基础设施 | V29 个人记忆 | 结论 |
|---|---|---|---|
| 主键 `BIGINT UNSIGNED AUTO_INCREMENT` | 是 | 是 | 通过 |
| 关联列 `BIGINT UNSIGNED` | 是 | 是 | 通过 |
| 时间 `DATETIME(3)` | 是 | 是 | 通过 |
| 状态列不超过 `VARCHAR(32)` | 是 | 是 | 通过（沿用 V24/V25 短状态列习惯） |
| 软删 `deleted BIGINT` | 投影状态表有；事件表与日志表为只追加无 `deleted` | 三张表均有 | 通过 |
| 唯一键带 `deleted` | `uk_graph_projection_project(project_id, deleted)`；`uk_graph_outbox_event(event_id)` 为只追加表唯一键 | `uk_memory_candidate_hash(user_id, content_hash, deleted)` | 通过 |
| 物理外键 RESTRICT | **缺 `biz_graph_projection.project_id` 外键** | **缺 `project_id`、`memory_id`、`candidate_id` 外键** | 需修正 |
| 多态业务键不建外键 | `aggregate_id` 字符串业务键 | `source_id` 多态来源 ID | 通过 |
| `created_by / updated_by` 不建外键 | 是 | 是 | 通过 |
| 只追加事件/日志表不建外键 | `biz_graph_outbox`、`biz_graph_route_log` | `biz_memory_feedback` | 通过（与 `biz_model_call_log`、`biz_agent_tool_call` 一致） |
| 不修改历史脚本 | 新增 V28 | 新增 V29 | 通过 |

### 5.2 需修正的迁移项

1. V28 增加：

```sql
ALTER TABLE biz_graph_projection
    ADD CONSTRAINT fk_graph_projection_project
        FOREIGN KEY (project_id) REFERENCES biz_project (id);
```

2. V29 增加外键：

```sql
ALTER TABLE biz_user_memory
    ADD CONSTRAINT fk_user_memory_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_user_memory_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_memory_candidate
    ADD CONSTRAINT fk_memory_candidate_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_memory_candidate_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_memory_feedback
    ADD CONSTRAINT fk_memory_feedback_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_memory_feedback_memory FOREIGN KEY (memory_id) REFERENCES biz_user_memory (id),
    ADD CONSTRAINT fk_memory_feedback_candidate FOREIGN KEY (candidate_id) REFERENCES biz_memory_candidate (id);
```

`biz_user_memory.source_id`、`biz_memory_candidate.source_id` 为多态来源业务键，不建外键。

3. 主方案 §7.2 原“`project_id`、`source_id`、`memory_id`、`candidate_id` 作为业务键不建外键”改为：仅多态 `source_id` 不建外键；`project_id`、`memory_id`、`candidate_id` 建 `RESTRICT` 外键。

### 5.3 现有偏差记录（P0 不改代码）

| 偏差 | 位置 | 对投影的影响 |
|---|---|---|
| 版本恢复时关系软删写 `deleted = versionId` 而非本行 id | `KnowledgeGraphVersionService.java:318-321` | 事件按关系 ID 发布，不依赖 `deleted` 值，无影响 |
| 知识删除与项目删除不软删关系 | `KnowledgeService.java:190-202`、`ProjectCascadeMapper.java:24-29` | 消费端随 `node.delete` 停用关联关系；对账排除端点已删的关系 |
| 关系证据与实体来源证据不联动投影 | `KnowledgeRelationEvidenceService`、`KnowledgeService.insertSources` | 响应由 MySQL 补全 |

---

## 6. 对主方案的修正清单（已同步）

| 编号 | 修正点 | 主方案位置 |
|---|---|---|
| C1 | 图谱视图路由条件补充：`keyword`、`paperId`、`includePendingRelations=true` 强制 MySQL；`stats`/`viewStats` 由 MySQL 计算 | §4.7 |
| C2 | 节点投影属性移除 `sourceType`；关系 `sourceType`、`evidenceText` 回 MySQL 补全；明确响应补全字段清单 | §4.5、§4.7 |
| C3 | 论文移除改为现状说明：`unlink` 不改知识，一期不产生投影事件 | §4.6、§5.2 |
| C4 | 补充项目删除批量 `node.delete`、去重合并/撤销、版本恢复的事件细则；对账口径排除端点已删除的关系 | §5.2、§5.8 |
| C5 | 分页结构改为 `PageResult { records, total, pageNum, pageSize }` | §3.4 |
| C6 | V28/V29 外键策略修正 | §5.1、§7.2 |
| C7 | 节点 upsert Cypher 去掉 `sourceType`；邻域 Cypher 注明关系类型集合过滤 | §12.1、§12.3 |

---

## 7. P0 门槛自检

- [x] 写路径清单覆盖全部 36 处 mapper 写入点，无遗漏。
- [x] 批量路径（项目删除、版本恢复、批量审核、导入、去重合并）均已识别并给出事件映射。
- [x] 明确列出 9 类不产生投影事件的路径。
- [x] 状态语义（`review_status` / `publish_status` / `projection_version`）确认完毕。
- [x] 现有前端图接口与 Agent 六工具契约确认，路由条件矩阵成型。
- [x] 响应补全字段清单成型。
- [x] V28/V29 迁移规范核对完成，修正项已列。
- [x] 主方案修正清单已同步回主文档。
- [ ] 待用户评审确认后进入 P1（部署与 Driver 接入）。
