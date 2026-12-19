# ResearchOS Neo4j 接入与个人记忆建设方案 V1.0

> 文档定位：一期技术建设与二次开发基线。
> 适用范围：`backend/`、`frontend/`、`database/`、`deploy/neo4j/`。
> 依据材料：`docs/ResearchOS Neo4j 接入建设方案.md`、`docs/补充要求.md`、当前仓库代码与 `database/migration/V1-V27`。
> 编写原则：先审计代码事实，再定契约，最后按纵切片交付；文档中所有“现状”均来自代码走查，所有“新增”均为待实现设计。

---

## 0. 文档边界与决策冲突处理

本方案与上一轮问答存在四处差异，均以 `docs/补充要求.md` 为准，并在正文对应章节标注：

| 事项 | 上一轮结论 | 本方案结论 | 依据 |
|---|---|---|---|
| Shadow 查询 | 一期不做 | 一期提供 `neo4j_shadow` 模式，只记录差异，不影响正式结果 | 补充要求 §3.2、§9 P4 |
| 记忆注入范围 | 仅 Agent 问答 | Agent 问答 + 文档动作（按任务类型过滤） | 补充要求 §1、§8.2 |
| 记忆类型 | 三类 | 四类：回答偏好、科研偏好、行为规则、项目上下文 | 补充要求 §7.1 |
| 候选记忆提取 | 二期 | 一期实现规则提炼 + 用户确认，模型提炼默认关闭 | 补充要求 §7.4、§10.2 |

术语类纠正不进入个人记忆，统一走已有的项目术语表 `biz_project_glossary`，避免同一事实两处维护。

---

## 1. 现状审计

### 1.1 技术底座

| 层 | 现状 | 位置 |
|---|---|---|
| 后端 | Spring Boot 4.1.3、Java 17、MyBatis-Plus 3.5.19、Flyway、MySQL 8、Redis、JWT | `backend/pom.xml` |
| 数据库 | 迁移 V1-V27，最新为 V27 关系引用 | `database/migration/` |
| 前端 | Vue 3 + TypeScript + Vite + Element Plus，图谱为自绘 Canvas | `frontend/src/` |
| 部署 | 无 `deploy/` 目录、无 docker-compose；MySQL 与 Redis 为本机实例 | 仓库根目录 |
| 配置 | `.env.example` + `.env.local`，`application.yml` 自动导入 `.env.local` | `.env.example`、`application.yml` |

本机环境事实：已安装 Docker CLI 29.8.2 与 `docker-compose` v5.5.1，`docker compose` 子命令不可用；Docker 守护进程当前未启动。部署章节按 `docker-compose` 编写。

### 1.2 知识图谱现状

- 节点表 `biz_knowledge_item`：`review_status` 取 `PENDING / APPROVED / REJECTED`；V24 增加 `dedup_key / duplicate_of_id / dedup_status`，V25 增加 `dedup_merge_meta`，V26 增加 `alias`。
- 关系表 `biz_knowledge_relation`：V24 增加 `evidence_page / evidence_chunk_id / judgment_type`；关系类型开放，不固定枚举。
- 证据表 `biz_knowledge_source`：V26 起统一为“实体提及 + 关系证据”，含 `relation_id / section / mention_type / evidence_type / confidence / review_status`。
- 图谱版本表 `biz_knowledge_graph_version`：整包 JSON 快照，`publish_status` 取 `DRAFT / PUBLISHED`，同项目最多一个已发布版本。
- 视图：`OVERVIEW / LITERATURE / EXPERIMENT / METHOD / CONCLUSION` 五类，不落库，由 `GraphViewCatalog` 按实体类型映射。

图查询实现事实：

- `KnowledgeGraphService.graph()` 每次请求都把项目内全部知识与全部关系读入内存再过滤，默认上限 500、最大 2000（`KnowledgeGraphService.java:113-255`）。
- 邻域查询在内存中做 1-2 跳 BFS（`KnowledgeGraphService.java:972-999`）。
- 路径查询由 `GraphPathFinder` 做纯内存 BFS，深度 2-5、路径 3-10、展开上限 20000（`GraphPathFinder.java:35-105`）。
- 跨论文查询只按直接已审核关系分 5 组，并明确声明“语义相似未启用”（`GraphExplorationService.java:136-199`）。
- 关系详情与证据回查走 MySQL（`KnowledgeGraphService.relationDetail`）。
- 图谱工具 6 个：`search_entities / get_entity_neighborhood / find_relation_paths / get_relation_detail / explore_cross_paper / list_entity_evidence`（`GraphToolset.java:73-112`）。

### 1.3 Agent 现状

- 工具注册表共 14 个工具：8 个通用工具 + 6 个图谱工具（`ToolRegistry.java:63-102`）。
- 混合编排：`AgentPlanCoordinator` + `ModelAgentPlanner` + `RuleAgentPlanner` + `ToolPlanValidator`，带降级路径。
- 证据融合：`EvidenceFusionService` 统一处理原文分块、知识、关系、关系证据四类证据。
- 结构化断言：`AnswerParser` 输出 FACT / SYNTHESIS / INFERENCE，无原文依据的 FACT 服务端降级。
- 引用：`biz_citation` 支持 `CHUNK` 与 `RELATION` 两类（V27）。
- 上下文装配：`AgentOrchestrator.generateAnswer()` 把选区、术语重述、证据拼入用户提示词（`AgentOrchestrator.java:514-543`）。

### 1.4 批注与个人偏好现状

- 批注表 `biz_paper_annotation`：按 `user_id` 隔离，字段为 `page_number / quote / comment / color / rects`（`PaperAnnotation.java:13-29`）。
- 批注只允许本人读写，不参与项目协作可见性（`AnnotationService.java:45-55`）。
- 选区提问与“保存为知识”走 `PaperSelectionService`，保存的知识一律 `PENDING`。
- 现有个人配置只有 `biz_user_ai_preference`（演示模式、手动覆盖）与模型档案，**没有**习惯、规则或记忆表。

### 1.5 运维与部署现状

- 无 Neo4j 依赖、无 Neo4j 连接配置、无投影事件表、无项目投影状态表。
- 异步任务由 `TaskWorker` 轮询 `biz_task`，条件更新领取，单实例部署（`TaskWorker.java:68-83`）。
- 平台参数由 `sys_platform_config` + `ConfigService` 管理，当前仅支持整数白名单参数。
- 健康检查仅暴露 `health,info`，无外部图数据库健康指示器。

### 1.6 不足与缺陷清单

| 编号 | 问题 | 影响 | 证据 |
|---|---|---|---|
| G1 | 图查询全量装内存 | 知识量上千后每次图请求 O(N) 扫描，响应与内存不可控 | `KnowledgeGraphService.graph()` |
| G2 | 路径与邻域只在应用层 BFS | 无法做全项目多跳、跨论文全局关联 | `GraphPathFinder` |
| G3 | 跨论文只按直接关系分组 | 缺少方法演化、观点冲突、研究空白等图计算 | `GraphExplorationService` |
| G4 | 图谱版本是整包 JSON | 发布态与审核态语义并存，查询需要反复解析快照 | V9、V24 |
| G5 | 无投影事件表 | 无法保证 MySQL 与外部图库的一致性 | 数据库迁移审计 |
| G6 | `biz_task` 不是事件队列 | 不能直接当投影队列复用 | `V1__schema.sql` |
| G7 | `biz_knowledge_item.version` 未维护 | 不能直接作为事件版本号（仅 `Project` 有 `@Version`） | 实体与写路径审计 |
| G8 | 批注、翻译、高亮未回流 | 高价值个人信号无法用于问答与图谱展示 | `PaperAnnotation`、`PaperSelectionService` |
| G9 | 无个人记忆模型 | 用户审核习惯与表达偏好无法复用 | 表清单 |
| G10 | 无外部图库健康检查与回退 | 引入 Neo4j 后缺少可观测性与故障隔离 | 配置与 Actuator |

### 1.7 对原 Neo4j 方案的修正

1. 原文认为“可直接复用任务表”，实际 `biz_task` 是业务任务队列，投影需要独立 Outbox 表。
2. 原文示例的 `aggregateVersion` 直接取现有 `version` 不可行，需要新增 `projection_version` 并显式自增。
3. 原文的 mermaid 片段已被污染，本方案改用文本结构图与 Cypher 代码块。
4. 原文的 Neo4j 版本与驱动可用，但需固定 5.26 LTS Community，避免升级到 2025.x 后要求服务端 Java 21 带来的运维变量。
5. 原文的“首批只做全量回填”不足以支撑一致性，一期必须同时交付 Outbox 增量同步与项目级灰度路由。

---

## 2. 总体目标与架构

### 2.1 三个能力层

```text
科研知识层（MySQL）
  知识实体 / 关系 / 证据 / 审核状态 / 历史快照
        |
        | Transactional Outbox（同事务写入，异步投影）
        v
图谱查询层（Neo4j，只读派生）
  邻域 / 多跳路径 / 跨论文关联 / 图结构筛选
        |
        | 统一 GraphRepository + 项目级路由
        v
Agent 与前端
  六个图谱工具协议不变；前端 API 协议不变
```

个人记忆独立成层，不进入图谱：

```text
用户行为（批注 / 纠错 / 反馈 / 显式表达）
        |
        v
候选记忆（PENDING） --用户确认--> 个人记忆（ACTIVE）
        |
        v
Agent 上下文装配（只影响表达与工作方式，不参与证据与引用）
```

### 2.2 数据职责矩阵

| 数据或能力 | 权威来源 | 说明 |
|---|---|---|
| 知识实体与关系 | MySQL | Neo4j 只存投影副本 |
| 论文证据与引用 | MySQL | Neo4j 只存关系 ID、页码、块 ID |
| 知识审核状态与历史快照 | MySQL | Neo4j 不理解完整业务生命周期 |
| 图查询与多跳路径 | Neo4j | READY 项目默认引擎 |
| 项目投影状态 | MySQL | 路由判定依据 |
| 投影事件 | MySQL Outbox | 唯一传输通道 |
| 用户批注与反馈 | MySQL | 按用户隔离 |
| 个人记忆与候选记忆 | MySQL | 按用户隔离，不进入图谱 |
| Agent 个性化上下文 | `PersonalMemoryService` | 只注入提示词，不进入证据包 |
| 知识质量控制 | 现有知识审核与去重模块 | 个人判断不直接改科研事实 |

### 2.3 非目标与约束

1. 不重写 Java + Spring Boot 架构，不引入 Python 后端。
2. 不引入 Spring Data Neo4j，只使用官方 Java Driver。
3. 不因接入 Neo4j 而迁移向量检索到 Qdrant。
4. 不提前固化科研本体，不按实体类型拆物理 Label。
5. 不让 Neo4j 成为知识事实、审核状态或历史版本的权威来源。
6. 不让个人记忆修改项目科研事实，不让 Agent 执行任意 Cypher。
7. 不以节点数与关系数相等作为一致性证明。
8. 所有表与代码改动先审计现有实现，再写迁移脚本。

---

## 3. 契约

### 3.1 统一响应体与错误码

沿用现有 `Result<T>`：`{ code, message, data, traceId }`，成功 `code=200`，前端只判断 `code`。

新增错误码沿用现有分段，不新造协议：

| 场景 | 错误码 | HTTP | 说明 |
|---|---|---|---|
| 投影未就绪但请求强制 Neo4j | 40900 | 409 | 当前项目状态不允许切换到 Neo4j |
| 投影任务重复执行 | 40900 | 409 | 同项目已有回填或重建任务 |
| 非法 provider 或状态值 | 40000 | 400 | 参数错误 |
| 记忆内容超长或类型非法 | 40000 | 400 | 参数错误 |
| 非本人记忆操作 | 40300 | 403 | 越权 |
| 记忆或候选不存在 | 40400 | 404 | 不存在 |
| 候选记忆已过期或已处理 | 40900 | 409 | 状态冲突 |

### 3.2 图查询契约保持不变

以下现有接口的路径、方法、请求与响应结构不变，由后端路由决定底层实现：

- `GET /api/v1/projects/{projectId}/knowledge/graph`
- `GET /api/v1/projects/{projectId}/knowledge/graph/paths`
- `GET /api/v1/projects/{projectId}/knowledge/cross-paper`
- `GET /api/v1/knowledge/relations/{relationId}`
- `GET /api/v1/knowledge/{id}/relations`

响应字段仍为 `nodes / edges / stats / view / viewStats / truncated`、`paths / nodes / truncated` 等现有结构。

### 3.3 Agent 六工具契约保持不变

工具名称、参数名、参数范围与返回结构不变：

| 工具 | 关键参数 | 返回要点 |
|---|---|---|
| `search_entities` | `query / knowledgeType / limit` | `hitCount / items[]` |
| `get_entity_neighborhood` | `knowledgeId / entityName / depth / relationType` | `center / nodes / edges / truncated` |
| `find_relation_paths` | `sourceId / sourceName / targetId / targetName / maxDepth / maxPaths` | `paths / nodes / truncated` |
| `get_relation_detail` | `relationId` | `relation / evidences` |
| `explore_cross_paper` | `knowledgeId / entityName` | `groups[]` |
| `list_entity_evidence` | `knowledgeId / entityName / limit` | `evidences[]` |

关系证据始终回 MySQL 查询，不因 Neo4j 接入改变引用与追溯协议。

### 3.4 新增管理接口（仅 ADMIN）

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/api/v1/admin/graph-projection/projects` | 项目投影状态列表 |
| GET | `/api/v1/admin/graph-projection/projects/{projectId}` | 单项目投影详情 |
| POST | `/api/v1/admin/graph-projection/projects/{projectId}/rebuild` | 项目级重建 |
| POST | `/api/v1/admin/graph-projection/projects/{projectId}/reconcile` | 项目级对账 |
| GET | `/api/v1/admin/graph-projection/events` | 失败/死信事件列表 |
| POST | `/api/v1/admin/graph-projection/events/{id}/replay` | 重放单条事件 |
| GET | `/api/v1/admin/graph-projection/route-logs` | 路由与回退日志 |
| POST | `/api/v1/admin/graph-projection/emergency-fallback` | 全局紧急回退开关 |

列表分页沿用现有 `PageResult` 结构 `{ records, total, pageNum, pageSize }`（与现有接口一致，不新造分页字段）。

### 3.5 新增个人记忆接口（仅本人）

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/api/v1/memories` | 已生效记忆列表，可按类型、作用范围、项目过滤 |
| POST | `/api/v1/memories` | 手动新增记忆 |
| PUT | `/api/v1/memories/{id}` | 编辑记忆内容与作用范围 |
| POST | `/api/v1/memories/{id}/disable` | 停用 |
| POST | `/api/v1/memories/{id}/enable` | 重新启用 |
| DELETE | `/api/v1/memories/{id}` | 软删除 |
| GET | `/api/v1/memories/{id}/feedbacks` | 记忆变更历史 |
| GET | `/api/v1/memories/candidates` | 候选记忆列表 |
| POST | `/api/v1/memories/candidates/{id}/accept` | 确认候选，可先修改内容 |
| POST | `/api/v1/memories/candidates/{id}/reject` | 拒绝候选 |

记忆响应字段：

```json
{
  "id": 12,
  "memoryType": "ANSWER_PREFERENCE",
  "scope": "GLOBAL",
  "projectId": null,
  "taskType": null,
  "content": "回答先给结论，再列依据",
  "status": "ACTIVE",
  "sourceType": "MANUAL",
  "priority": 50,
  "useCount": 3,
  "lastUsedAt": "2026-12-18T10:00:00Z",
  "createdAt": "2026-12-18T09:00:00Z"
}
```

---

## 4. 主体 A：图查询投影

### 4.1 GraphRepository 抽象

```java
public interface GraphRepository {
    KnowledgeGraphResponse loadView(Long projectId, Long userId, String roleCode, GraphQuery query);
    GraphPathExploreResponse paths(Long projectId, Long userId, String roleCode,
                                   Long sourceId, Long targetId, Integer maxDepth, Integer maxPaths);
    CrossPaperExploreResponse crossPaper(Long projectId, Long userId, String roleCode, Long knowledgeId);
}
```

实现：

- `MySqlGraphRepository`：委托现有 `KnowledgeGraphService` 与 `GraphExplorationService`，不重写查询逻辑，MySQL 行为完全不变。
- `Neo4jGraphRepository`：用 Cypher 实现同一语义；证据正文、`sourceCount`、`published`、`stats/viewStats` 回 MySQL 补全。
- `GraphQueryRouter`：按 provider 与查询条件选择实现；`GraphQueryPolicy` 对关键词、来源论文、待审核边强制回 MySQL；`GraphRouteLogger` 记录路由。
- P2 骨架状态：`mysql` 全走 MySQL；`neo4j` 强制模式走 Neo4j；`auto` 与 `neo4j_shadow` 暂由 MySQL 返回，项目投影状态路由在 P3、影子对比在 P4 接入。Controller 与 Agent 六个图谱工具已改为经 `GraphQueryRouter` 访问，接口协议不变。

不进入 `GraphRepository` 的能力：实体关键词检索（`KnowledgeMatcher`）、关系详情与证据（`KnowledgeSource`）、知识列表与审核操作，继续留在现有服务。

### 4.2 Provider 模式

| 模式 | 行为 | 用途 |
|---|---|---|
| `mysql` | 全部走 MySQL | 紧急回退、对照验证 |
| `neo4j_shadow` | MySQL 返回正式结果，Neo4j 同时查询并记录差异 | 灰度前验证 |
| `auto` | 按项目投影状态路由 | 默认模式 |
| `neo4j` | 强制 Neo4j，未 READY 项目返回 40900 | 管理员验证 |

配置：

```yaml
app:
  knowledge-graph:
    provider: ${KNOWLEDGE_GRAPH_PROVIDER:auto}
    fallback-to-mysql: ${KNOWLEDGE_GRAPH_FALLBACK_TO_MYSQL:true}
    shadow:
      timeout-ms: ${KNOWLEDGE_GRAPH_SHADOW_TIMEOUT_MS:300}
      sample-rate: ${KNOWLEDGE_GRAPH_SHADOW_SAMPLE_RATE:1.0}
    query:
      default-depth: 2
      max-depth: 5
      default-max-paths: 3
      max-paths: 10
      max-nodes: 500
      timeout-seconds: 5
    projection:
      batch-size: ${KNOWLEDGE_GRAPH_PROJECTION_BATCH_SIZE:200}
      poll-interval-ms: ${KNOWLEDGE_GRAPH_PROJECTION_POLL_INTERVAL_MS:1500}
      max-retry: ${KNOWLEDGE_GRAPH_PROJECTION_MAX_RETRY:5}
      lease-seconds: ${KNOWLEDGE_GRAPH_PROJECTION_LEASE_SECONDS:60}
  neo4j:
    enabled: ${NEO4J_ENABLED:false}
    uri: ${NEO4J_URI:bolt://127.0.0.1:7687}
    username: ${NEO4J_USER:neo4j}
    password: ${NEO4J_PASSWORD:}
    database: ${NEO4J_DATABASE:neo4j}
    connection:
      max-pool-size: 50
      connection-timeout-seconds: 5
      acquisition-timeout-seconds: 5
      max-transaction-retry-seconds: 10
```

默认 `auto`：`NEO4J_ENABLED=false` 时自动退化为 MySQL，不影响现有启动与功能。

### 4.3 项目投影状态机

```text
NOT_INITIALIZED
      |
      | 启动回填
      v
 BACKFILLING --> CATCHING_UP --> READY
      |               |            |
      | 失败          | 落后       | Neo4j 瞬时故障 / 事件积压超阈值
      v               v            v
   FAILED          CATCHING_UP   DEGRADED
                                   |
                                   | 恢复
                                   v
                                 CATCHING_UP --> READY

任意状态 --管理员重建--> REBUILDING --> BACKFILLING / CATCHING_UP --> READY
```

查询策略：只有 `READY` 走 Neo4j，其余状态一律 MySQL。

`READY` 判定必须同时满足：

1. 项目全量回填任务 `SUCCEEDED`。
2. 回填期间产生的 Outbox 事件全部追平，待处理与失败均为 0。
3. 节点与关系完整性对账通过：ID 集合、属性摘要、关系端点、项目归属、投影版本。
4. 项目权限过滤自检通过：用项目 A 的节点在项目 B 上下文中查询必须为空。
5. 基础查询自检通过：图谱视图、邻域、路径各执行一次；无正式知识的项目执行空图校验。

没有正式知识的新项目，在完成空图初始化与上述第 2-5 项校验后，可以进入 `READY`。

`DEGRADED` 触发条件：Neo4j 连接失败、查询超时、事件积压超过阈值、对账发现差异。恢复后回到 `CATCHING_UP`，追平后再进 `READY`。

`FAILED` 触发条件：同一项目连续失败超过阈值、Cypher 程序缺陷、数据结构错误。此类失败必须与瞬时故障分开记录，不允许伪装成普通回退。

### 4.4 查询路由与回退

```text
请求
  |
  v
GraphQueryRouter
  |-- provider=mysql ----------> MySqlGraphRepository
  |-- provider=neo4j_shadow ---> MySQL 返回 + Neo4j 异步对比
  |-- provider=neo4j ----------> 强制检查状态，未 READY 返回 40900
  |-- provider=auto -----------> 项目状态 READY ? Neo4j : MySQL
                                      |
                                      | 可恢复异常
                                      v
                                 回退 MySQL + 记录日志
```

回退日志记录：`projectId / queryType / requestedMode / actualEngine / fallbackReason / durationMs / resultCount / shadowDiffCount / createdAt`。

异常分类：

- `ServiceUnavailable`、`SessionExpired`、`TransientException`、连接与超时：允许自动回退，累计回退次数。
- `ClientException`（Cypher 语法、参数错误）：回退保证可用，但 `fallbackReason=ENGINE_ERROR`，项目置 `DEGRADED`，同时产生管理员告警，不与瞬时故障混计。
- 权限不足或参数非法：不回退，直接返回业务错误。

全局紧急开关：`sys_platform_config` 新增整数键 `graph.emergency_fallback_to_mysql`（0/1），读取缓存 5 秒；为 1 时所有项目强制 MySQL。管理员操作写入审计日志。

### 4.5 Neo4j 图模型

物理结构：

```text
(:KnowledgeItem {projectId, mysqlId, knowledgeType, title, alias, reviewStatus,
                 confidence, summary, active, projectionVersion, updatedAt})

(:KnowledgeItem)-[:KNOWLEDGE_RELATION {projectId, relationId, sourceId, targetId,
                 relationType, label, description, confidence, judgmentType,
                 reviewStatus, paperId, evidencePage, evidenceChunkId,
                 active, projectionVersion, updatedAt}]->(:KnowledgeItem)
```

约束与索引（Community Edition 可用）：

```cypher
CREATE CONSTRAINT knowledge_item_identity IF NOT EXISTS
FOR (n:KnowledgeItem)
REQUIRE (n.projectId, n.mysqlId) IS UNIQUE;

CREATE CONSTRAINT knowledge_relation_identity IF NOT EXISTS
FOR ()-[r:KNOWLEDGE_RELATION]-()
REQUIRE r.relationId IS UNIQUE;

CREATE INDEX knowledge_item_type IF NOT EXISTS
FOR (n:KnowledgeItem)
ON (n.projectId, n.knowledgeType);

CREATE INDEX knowledge_item_status IF NOT EXISTS
FOR (n:KnowledgeItem)
ON (n.projectId, n.reviewStatus);

CREATE INDEX knowledge_relation_lookup IF NOT EXISTS
FOR ()-[r:KNOWLEDGE_RELATION]-()
ON (r.projectId, r.relationType);
```

说明：

- `IS NODE KEY` 与 `IS RELATIONSHIP KEY` 属于 Enterprise 特性，本方案只用属性唯一约束，不依赖键约束。
- 业务 ID 统一转字符串写入，避免 64 位整数在不同语言与 JSON 序列化中的精度问题。
- 不复制证据正文，只保留 `paperId / evidencePage / evidenceChunkId / relationId`，证据回 MySQL 查询。
- 响应补全：`GraphNodeResponse.sourceCount`、`nodes/edges.published`、`GraphEdgeResponse.sourceType / evidenceText`、`stats / viewStats` 由 MySQL 批量补全，不冗余到 Neo4j（P0 审计 C2）。

### 4.6 投影准入

| 对象 | 准入规则 |
|---|---|
| 节点 | 所有 `deleted = 0` 的知识条目，携带 `reviewStatus` |
| 关系 | 仅 `reviewStatus = APPROVED` 且两端节点均未删除 |
| 关系转出 | 关系变为 `PENDING` 或 `REJECTED` 时，投影侧置 `active = false` |
| 节点删除 | 节点置 `active = false`，并同步停用其全部投影关系 |
| 合并 / 拆分 | 按最终 MySQL 状态生成受影响节点与关系的 upsert / delete |
| 论文移除 | 现状 `ProjectPaperService.unlink` 只软删项目-文献关联，不修改知识、关系与证据，一期不产生投影事件；若未来引入来源联动，再按最终状态生成事件 |
| 历史恢复 | 以恢复后的当前状态生成事件，不回放历史快照 |

删除采用“墓碑”语义：Neo4j 不物理删除，`active = false` 并提升 `projectionVersion`，查询一律带 `active = true`。这样既能阻止旧 upsert 复活已删除对象，也能保留短期追溯能力。墓碑清理任务只删除“MySQL 中仍为已删除且超过 30 天”的对象。

节点 `summary` 为 `content` 前 500 字，避免把长文本复制到图库。

### 4.7 查询映射

| 查询 | READY 项目 | 非 READY 项目 | 说明 |
|---|---|---|---|
| 图谱视图（无关键词、无 paperId、`includePendingRelations=false`） | Neo4j | MySQL | 项目、视图类型、实体类型、关系类型、审核状态、nodeId 邻域过滤；按 `mysqlId DESC` 截断 |
| 图谱视图（带 `keyword` / `paperId` / `includePendingRelations=true`） | MySQL | MySQL | 关键词匹配、来源论文关联、待审核关系都不在投影内，强制回 MySQL |
| 邻域 | Neo4j | MySQL | 深度 1-2，节点与边上限 |
| 两点路径 | Neo4j | MySQL | 深度 2-5，路径 1-10 |
| 跨论文邻居扩展 | Neo4j | MySQL | 取直接邻居与关系，论文分组与证据仍回 MySQL |
| 实体检索 | MySQL | MySQL | `KnowledgeMatcher` 相关度优于图库关键词 |
| 关系详情与证据 | MySQL | MySQL | 证据追溯协议不变 |
| 实体证据 | MySQL | MySQL | 同上 |
| 知识详情页直接关联 `related` | MySQL | MySQL | 简单一跳且需标题补全 |
| 统计 `stats / viewStats` | MySQL | MySQL | 一期保持口径一致，后续可优化为缓存或图库聚合 |

跨论文查询拆成“图取邻居 + MySQL 组装论文分组”，不把语义相似度当作论文关系。Neo4j 返回图结构后，`sourceCount`、`degree`、`published`、`sourceType`、`evidenceText` 由 MySQL 批量补全（P0 审计 C1、C2）。

### 4.8 权限与安全

1. 节点与关系必须携带 `projectId`，所有 Cypher 必须带项目条件。
2. 路径与邻域查询中，路径上的每个节点和关系都过滤 `projectId` 与 `active = true`。
3. 权限校验放在 `ProjectAccessGuard` + `GraphQueryPolicy` 两层，不能只放 Controller；最终授权依据仍是 MySQL 中的项目成员权限。
4. Agent 只能调用白名单工具，Cypher 全部由后端预置，参数经过校验。
5. Neo4j 只监听 `127.0.0.1`，不暴露公网；前端不直连。
6. 查询统一设置事务超时与结果上限，禁止无上限全图扫描。

---

## 5. 数据同步：Transactional Outbox

### 5.1 表结构

迁移 `V28__graph_projection_infra.sql`：

```sql
ALTER TABLE biz_knowledge_item
    ADD COLUMN projection_version BIGINT UNSIGNED NOT NULL DEFAULT 0
        COMMENT '图谱投影版本，每次写入自增' AFTER version;

ALTER TABLE biz_knowledge_relation
    ADD COLUMN projection_version BIGINT UNSIGNED NOT NULL DEFAULT 0
        COMMENT '图谱投影版本，每次写入自增' AFTER version;

CREATE TABLE biz_graph_outbox (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_id          VARCHAR(64)     NOT NULL COMMENT '全局唯一事件 ID',
    project_id        BIGINT UNSIGNED NOT NULL,
    aggregate_type    VARCHAR(16)     NOT NULL COMMENT 'NODE / RELATION',
    aggregate_id      VARCHAR(64)     NOT NULL COMMENT '节点或关系业务 ID',
    aggregate_version BIGINT UNSIGNED NOT NULL COMMENT '投影版本，单调递增',
    event_type        VARCHAR(24)     NOT NULL COMMENT 'node.upsert / node.delete / relation.upsert / relation.delete',
    batch_id          VARCHAR(64)     NOT NULL COMMENT '批次 ID',
    batch_sequence    INT             NOT NULL COMMENT '批次内顺序，从 1 开始',
    batch_size        INT             NOT NULL COMMENT '批次总条数',
    payload           JSON            NOT NULL COMMENT '完整投影快照或删除墓碑',
    status            VARCHAR(16)     NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING / PROCESSING / SUCCEEDED / FAILED / DEAD',
    retry_count       INT             NOT NULL DEFAULT 0,
    max_retry         INT             NOT NULL DEFAULT 5,
    next_retry_at     DATETIME(3)     NULL,
    locked_by         VARCHAR(64)     NULL,
    locked_until      DATETIME(3)     NULL,
    error_message     VARCHAR(1000)   NULL,
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    processed_at      DATETIME(3)     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_graph_outbox_event (event_id),
    KEY idx_graph_outbox_claim (status, next_retry_at),
    KEY idx_graph_outbox_project (project_id, status),
    KEY idx_graph_outbox_aggregate (aggregate_type, aggregate_id, aggregate_version)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '图谱投影事件（Transactional Outbox）';

CREATE TABLE biz_graph_projection (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id           BIGINT UNSIGNED NOT NULL,
    status               VARCHAR(24)     NOT NULL DEFAULT 'NOT_INITIALIZED'
        COMMENT 'NOT_INITIALIZED / BACKFILLING / CATCHING_UP / READY / DEGRADED / REBUILDING / FAILED',
    backfill_task_id     BIGINT UNSIGNED NULL COMMENT '【业务键】全量回填任务',
    checkpoint_event_id  BIGINT UNSIGNED NULL COMMENT '回填起点事件 ID',
    total_nodes          INT             NOT NULL DEFAULT 0,
    processed_nodes      INT             NOT NULL DEFAULT 0,
    total_relations      INT             NOT NULL DEFAULT 0,
    processed_relations  INT             NOT NULL DEFAULT 0,
    pending_events       INT             NOT NULL DEFAULT 0,
    failed_events        INT             NOT NULL DEFAULT 0,
    last_synced_at       DATETIME(3)     NULL,
    last_reconciled_at   DATETIME(3)     NULL,
    last_reconcile_diff  INT             NULL,
    ready_at             DATETIME(3)     NULL,
    degraded_reason      VARCHAR(255)    NULL,
    error_message        VARCHAR(1000)   NULL,
    created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by           BIGINT UNSIGNED NULL,
    updated_by           BIGINT UNSIGNED NULL,
    version              INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted              BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_graph_projection_project (project_id, deleted),
    KEY idx_graph_projection_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '项目图谱投影状态';

CREATE TABLE biz_graph_route_log (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id        BIGINT UNSIGNED NOT NULL,
    query_type        VARCHAR(32)     NOT NULL COMMENT 'VIEW / NEIGHBORHOOD / PATH / CROSS_PAPER',
    requested_mode    VARCHAR(16)     NOT NULL COMMENT '当前 provider 模式',
    actual_engine     VARCHAR(16)     NOT NULL COMMENT 'MYSQL / NEO4J',
    fallback          TINYINT         NOT NULL DEFAULT 0,
    fallback_reason   VARCHAR(64)     NULL COMMENT 'TRANSIENT / ENGINE_ERROR / EMERGENCY / NOT_READY',
    duration_ms       INT             NOT NULL DEFAULT 0,
    result_nodes      INT             NOT NULL DEFAULT 0,
    result_edges      INT             NOT NULL DEFAULT 0,
    shadow_diff_count INT             NULL,
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_graph_route_project (project_id, created_at),
    KEY idx_graph_route_engine (actual_engine, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '图查询路由与回退日志（只追加）';

-- 投影状态表建物理外键（RESTRICT），事件表与路由日志表为只追加表，不建外键
ALTER TABLE biz_graph_projection
    ADD CONSTRAINT fk_graph_projection_project
        FOREIGN KEY (project_id) REFERENCES biz_project (id);
```

`projection_version` 在每条写路径的同一事务内自增，作为 `aggregateVersion` 的唯一来源。`biz_knowledge_item.version` 与 `biz_knowledge_relation.version` 现状不自动维护，不复用。

### 5.2 四类事件与转换

| 业务操作 | 投影事件 |
|---|---|
| 新增知识 | `node.upsert` |
| 修改知识 | `node.upsert` |
| 审核通过 / 驳回 | `node.upsert`（节点全量投影，驳回也更新属性） |
| 删除知识 | `node.delete`；不软删关系，消费端随节点删除停用关联关系 |
| 去重合并 | 被合并节点 `node.delete`；被隐藏且原本 `APPROVED` 的关系 `relation.delete`；主节点无投影属性变化 |
| 撤销合并 | 恢复节点 `node.upsert`；恢复且 `APPROVED` 的关系 `relation.upsert` |
| 实体拆分 | 新节点 `node.upsert`，旧节点 `node.upsert`，关系重新生成 |
| 新增 / 修改关系 | 仅当前 `APPROVED` 时 `relation.upsert`；`PENDING` / `REJECTED` 不产生事件 |
| 关系审核通过 | `relation.upsert` |
| 关系驳回 / 转待审 | `relation.delete` |
| 删除关系 | 仅原本 `APPROVED` 时 `relation.delete` |
| AI 推荐 / 图谱草稿关系 | `PENDING` 关系未达投影准入，不产生事件 |
| 论文移除或重解析 | 现状不修改知识与关系，不产生投影事件（P0 审计结论） |
| 历史版本恢复 | 复用/新建节点 `node.upsert`，被软删节点 `node.delete`，当前关系 `relation.delete`，快照关系 `relation.upsert`（同批次） |
| 项目删除 | 同事务批量 `node.delete`（含批量软删路径）；关系未软删，由消费端随节点删除停用 |
| 项目重建 | 清空项目子图后全量回填，不逐条生成历史事件 |

批次写入顺序：同一批次内先写节点事件，再写关系事件；`batchSequence` 递增。消费者在同一事务中按顺序执行，保证关系端点先存在。

### 5.3 事件结构

```json
{
  "eventId": "evt-20261218-0001",
  "eventType": "node.upsert",
  "projectId": "2001",
  "aggregateId": "1001",
  "aggregateVersion": 8,
  "batchId": "batch-20261218-0001",
  "batchSequence": 1,
  "batchSize": 3,
  "createdAt": "2026-12-18T10:00:00Z",
  "payload": {
    "mysqlId": "1001",
    "projectId": "2001",
    "knowledgeType": "METHOD",
    "title": "稀疏注意力",
    "alias": "Sparse Attention",
    "reviewStatus": "APPROVED",
    "confidence": 0.95,
    "summary": "一种降低注意力计算复杂度的方法……",
    "active": true,
    "projectionVersion": 8
  }
}
```

删除事件只携带墓碑字段：

```json
{
  "eventId": "evt-20261218-0002",
  "eventType": "relation.delete",
  "projectId": "2001",
  "aggregateId": "3001",
  "aggregateVersion": 9,
  "batchId": "batch-20261218-0001",
  "batchSequence": 2,
  "batchSize": 3,
  "payload": {
    "relationId": "3001",
    "projectId": "2001",
    "active": false,
    "projectionVersion": 9
  }
}
```

`upsert` 必须携带完整投影快照，消费者不依赖二次查询 MySQL 补齐属性。

### 5.4 版本、幂等与乱序

- `eventId` 全局唯一，消费者先按 `eventId` 判断是否已处理；重复投递只允许产生相同结果。
- 每个节点与关系以 `projection_version` 单调递增；消费端仅当 `incomingVersion > storedProjectionVersion` 时覆盖。
- 删除同样携带版本；旧 upsert 不能复活已删除对象。
- 乱序示例：版本 7 先到、版本 5 后到，最终保留版本 7。
- 合并、拆分、恢复产生多事件时使用同一 `batchId`；消费者等批次齐全后一次处理，批次不完整不确认。

### 5.5 端点依赖与墓碑

1. `relation.upsert` 前必须确保两端节点存在且 `active = true`；缺失时事件转入重试并记录原因。
2. 节点删除时必须同步停用关联关系，不依赖 Neo4j 的 `DETACH DELETE` 隐式清理。
3. 节点重建后不自动恢复已失效的旧关系，关系以 MySQL 最新状态为准。
4. 关系的 `sourceId / targetId` 必须与 MySQL 事实源一致，消费端不做推断。

### 5.6 Worker 消费机制

```text
OutboxPoller（定时轮询）
    -> 条件更新领取 PENDING 或到期 PROCESSING
    -> 按 batchId 聚合，检查批次完整性
    -> ProjectionEventHandler 按 sequence 执行
    -> Neo4jGraphWriter 单事务提交
    -> 提交成功后标记 SUCCEEDED
    -> 失败按指数退避重试，超限转 DEAD
```

领取 SQL 语义：

```sql
UPDATE biz_graph_outbox
SET status = 'PROCESSING', locked_by = ?, locked_until = ?
WHERE status IN ('PENDING', 'FAILED')
  AND (next_retry_at IS NULL OR next_retry_at <= NOW(3))
  AND id IN (
      SELECT id FROM (
          SELECT id FROM biz_graph_outbox
          WHERE status IN ('PENDING', 'FAILED')
            AND (next_retry_at IS NULL OR next_retry_at <= NOW(3))
          ORDER BY id
          LIMIT ?
          FOR UPDATE SKIP LOCKED
      ) t
  );
```

租约回收：`PROCESSING` 且 `locked_until < NOW(3)` 的事件重置为 `PENDING`，防止 Worker 崩溃后事件永久占用。

重试退避：1、2、4、8、16 分钟；超过 `max_retry` 转 `DEAD`。死信支持管理后台查看与手动重放。

### 5.7 全量回填

复用 `biz_task`，新增任务类型 `GRAPH_PROJECTION_BACKFILL`，不另建作业表。

流程：

1. 创建或重置 `biz_graph_projection`，状态置 `BACKFILLING`，记录 `checkpoint_event_id = 当前 Outbox 最大 ID`。
2. 按项目分批读取知识节点（`deleted = 0`）与 `APPROVED` 关系，每批 `batch-size` 条。
3. 每批直接写入 Neo4j，并在批次成功后更新进度；回填不生成 Outbox 事件，避免自身产生海量事件。
4. 回填完成后状态置 `CATCHING_UP`，消费 `checkpoint_event_id` 之后的事件。
5. 事件追平后执行完整性对账。
6. 对账通过且权限与冒烟自检通过，状态置 `READY`。

回填期间业务写入仍正常进入 Outbox，不阻塞用户操作。回填进度写入 `total_nodes / processed_nodes / total_relations / processed_relations`，任务进度写入 `biz_task.progress`。

### 5.8 对账与重建

对账内容：

| 检查项 | 方法 |
|---|---|
| 节点数量 | MySQL 未删除节点数 vs Neo4j `active=true` 节点数 |
| 缺失 / 多余节点 | 按 `mysqlId` 集合差 |
| 节点属性 | 标题、类型、审核状态、置信度抽样比对 |
| 关系数量 | MySQL `APPROVED` 且两端节点未删除的关系数 vs Neo4j `active=true` 关系数 |
| 缺失 / 多余关系 | 按 `relationId` 集合差，口径同上（排除端点已删除的关系，P0 审计 C4） |
| 关系端点 | `sourceId / targetId` 与 MySQL 一致 |
| 项目归属 | 所有节点与关系 `projectId` 一致 |
| 投影版本 | Neo4j `projectionVersion` 不落后于 MySQL |
| 孤立关系 | 端点不存在或已停用的关系 |
| 墓碑残留 | MySQL 已恢复但 Neo4j 仍 `active=false` |
| 证据引用 | 关系 `relationId` 能在 MySQL 找到 |

差异处理原则：先回 MySQL 取正确状态，再重新投影；不允许在 Neo4j 手工修补。

重建：

- 项目级：`MATCH (n:KnowledgeItem {projectId:$p}) DETACH DELETE n` + 关系清理，然后重新回填。
- 全量：按项目串行重建，避免超长事务与大内存占用。
- 重建期间状态 `REBUILDING`，查询走 MySQL。

---

## 6. 部署与接入

### 6.1 版本选型

| 项 | 选择 | 理由 |
|---|---|---|
| Neo4j | 5.26 LTS Community | 5.x 最后一个 LTS，支持到 2028 年 6 月；社区版满足单机需求 |
| 部署 | Docker Compose | 与未来云上环境一致，数据与配置可迁移 |
| Java Driver | `org.neo4j.driver:neo4j-java-driver` 6.x | 官方手册示例 6.0.4 / 6.1.0，Maven Central 已有 6.5.x；要求 Java 17 |
| 后端 | 现有 Java 17 + Spring Boot 4.1.3 | 不需要为 Neo4j 升级后端 |
| 协议 | Bolt 7687；Browser 7474 | 只绑定 127.0.0.1 |
| 数据库 | 默认 `neo4j` | Community 单库 |

注意：Neo4j 2025.x 起要求服务端 Java 21。Neo4j 运行在独立容器内，自带 JVM，不影响后端 Java 17；但升级 Neo4j 前必须验证驱动兼容与备份恢复。

### 6.2 目录结构

```text
deploy/
└── neo4j/
    ├── docker-compose.yml
    ├── .env.neo4j.example
    ├── conf/
    │   └── neo4j.conf
    ├── cypher/
    │   ├── V001__constraints.cypher
    │   └── V002__indexes.cypher
    ├── data/        # 忽略提交
    ├── logs/        # 忽略提交
    ├── import/      # 忽略提交
    └── backups/     # 忽略提交
```

`.gitignore` 增加 `deploy/neo4j/data/`、`deploy/neo4j/logs/`、`deploy/neo4j/import/`、`deploy/neo4j/backups/`、`deploy/neo4j/.env.neo4j`。

### 6.3 Compose 与配置

```yaml
services:
  neo4j:
    image: neo4j:5.26-community
    container_name: researchos-neo4j
    restart: unless-stopped
    environment:
      NEO4J_AUTH: ${NEO4J_USER}/${NEO4J_PASSWORD}
      NEO4J_server_memory_heap_initial__size: 1G
      NEO4J_server_memory_heap_max__size: 2G
      NEO4J_server_memory_pagecache_size: 1G
      NEO4J_server_default__listen__address: 0.0.0.0
    ports:
      - "127.0.0.1:7474:7474"
      - "127.0.0.1:7687:7687"
    volumes:
      - ./data:/data
      - ./logs:/logs
      - ./import:/import
      - ./cypher:/cypher:ro
      # - ./conf:/conf   # 默认不挂载，避免只写部分配置项覆盖镜像默认配置；需要自定义时取消注释
```

`.env.neo4j.example`：

```text
NEO4J_USER=neo4j
NEO4J_PASSWORD=CHANGE_ME_TO_A_LONG_RANDOM_PASSWORD
NEO4J_HEAP_INITIAL=1G
NEO4J_HEAP_MAX=2G
NEO4J_PAGECACHE=1G
```

启动（本机 `docker compose` 子命令不可用，使用独立命令；凭据从 `.env.neo4j` 读取）：

```powershell
cd deploy/neo4j
docker-compose --env-file .env.neo4j up -d
docker-compose ps
docker-compose logs -f neo4j
```

约束与索引脚本在容器 `/cypher` 下执行：

```powershell
docker exec -i researchos-neo4j cypher-shell -u neo4j -p "<password>" -f /cypher/V001__constraints.cypher
docker exec -i researchos-neo4j cypher-shell -u neo4j -p "<password>" -f /cypher/V002__indexes.cypher
```

验证：

```powershell
docker exec researchos-neo4j cypher-shell -u neo4j -p "<password>" "RETURN 1 AS result"
```

浏览器打开 `http://127.0.0.1:7474`，执行 `RETURN 'ResearchOS Neo4j is running' AS message, datetime() AS checkedAt;`。

### 6.4 后端配置增量

`.env.example` 增加：

```text
# --- Neo4j 图查询投影 ---
NEO4J_ENABLED=false
NEO4J_URI=bolt://127.0.0.1:7687
NEO4J_USER=neo4j
NEO4J_PASSWORD=
NEO4J_DATABASE=neo4j
KNOWLEDGE_GRAPH_PROVIDER=auto
KNOWLEDGE_GRAPH_FALLBACK_TO_MYSQL=true
KNOWLEDGE_GRAPH_SHADOW_TIMEOUT_MS=300
KNOWLEDGE_GRAPH_PROJECTION_BATCH_SIZE=200
KNOWLEDGE_GRAPH_PROJECTION_POLL_INTERVAL_MS=1500
KNOWLEDGE_GRAPH_PROJECTION_MAX_RETRY=5
KNOWLEDGE_GRAPH_PROJECTION_LEASE_SECONDS=60
```

`application.yml` 增加 `app.knowledge-graph` 与 `app.neo4j` 两段配置。`application-test.yml` 固定 `NEO4J_ENABLED=false`，测试默认走 MySQL。

### 6.5 连接、健康与启动

```java
@Configuration
@ConditionalOnProperty(prefix = "app.neo4j", name = "enabled", havingValue = "true")
public class Neo4jConfig {
    @Bean(destroyMethod = "close")
    public Driver neo4jDriver(Neo4jProperties properties) {
        Config config = Config.builder()
                .withMaxConnectionPoolSize(properties.getConnection().getMaxPoolSize())
                .withConnectionTimeout(properties.getConnection().getConnectionTimeoutSeconds(), TimeUnit.SECONDS)
                .withConnectionAcquisitionTimeout(
                        properties.getConnection().getAcquisitionTimeoutSeconds(), TimeUnit.SECONDS)
                .withMaxTransactionRetryTime(
                        properties.getConnection().getMaxTransactionRetrySeconds(), TimeUnit.SECONDS)
                .build();
        return GraphDatabase.driver(properties.getUri(),
                AuthTokens.basic(properties.getUsername(), properties.getPassword()), config);
    }
}
```

启动规则：

1. 应用启动时执行 `verifyConnectivity()`，但只在 `NEO4J_ENABLED=true` 时执行。
2. `mysql` 或 `auto` 模式下 Neo4j 连接失败不得阻止应用启动，只记录告警并把相关项目置 `DEGRADED`。
3. `neo4j` 强制模式且连接失败时，明确报错并拒绝切流。
4. Driver 应用级单例，所有 Session 使用 try-with-resources。
5. `Neo4jHealthIndicator` 暴露连接状态（`neo4j=UP/DOWN`）与耗时；Spring Boot 4 的健康接口位于 `org.springframework.boot.health.contributor`。Neo4j 不可用时整体健康仍为 UP（图查询可回退 MySQL），详情只在 dev/test 展示。
6. 后端启动时需从仓库根 `.env.local` 加载 `NEO4J_ENABLED / NEO4J_PASSWORD` 等变量；`spring-boot:run` 的默认工作目录是 `backend/`，需将根目录 `.env.local` 导入进程环境变量，或把工作目录设为仓库根。

### 6.6 备份、恢复与安全

- MySQL 仍是正式备份对象；Neo4j 备份失败不得影响业务写入。
- Neo4j 丢失后按“停查询流量 → 修复实例 → 全量回填 → 消费增量 → 对账 → 恢复流量”恢复。
- 备份文件存放在容器外 `deploy/neo4j/backups`，不提交 Git。
- Neo4j 不暴露公网，Bolt 与 Browser 只绑 127.0.0.1；生产使用独立强密码并定期轮换。
- 生产建议启用 TLS 或通过内网反向代理访问 Bolt。
- 容器重启后验证数据持久化，纳入部署验收。

---

## 7. 主体 B：批注回流与个人记忆

### 7.1 数据分层

| 数据 | 归属 | 处理方式 |
|---|---|---|
| 知识纠错 | 知识质量控制 | 进入现有审核流程，验证后才改正式知识 |
| 关系判断 | 知识质量控制 | 同上 |
| 回答偏好 | 个人记忆 | 用户确认后生效，只影响表达 |
| 科研偏好 | 个人记忆 | 同上 |
| 行为规则 | 个人记忆 | 同上，可按任务类型限定 |
| 项目上下文 | 个人记忆 | 绑定项目，只在该项目问答中使用 |
| 临时反馈 | 不落长期记忆 | 只影响当前任务 |
| 术语纠正 | 项目术语表 `biz_project_glossary` | 不进入个人记忆，避免双写 |

批注是“参考信号”，不是知识事实：不得因为批注自动生成知识或关系；用户显式“沉淀为知识”时，继续走现有 `saveSelectionKnowledge` 生成 `PENDING` 知识。

### 7.2 数据模型

迁移 `V29__user_memory.sql`：

```sql
CREATE TABLE biz_user_memory (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    project_id      BIGINT UNSIGNED NULL COMMENT 'NULL=全局记忆；非空=项目记忆',
    memory_type     VARCHAR(32)     NOT NULL
        COMMENT 'ANSWER_PREFERENCE / RESEARCH_PREFERENCE / BEHAVIOR_RULE / PROJECT_CONTEXT',
    scope           VARCHAR(16)     NOT NULL DEFAULT 'GLOBAL' COMMENT 'GLOBAL / PROJECT / TASK_TYPE',
    task_type       VARCHAR(32)     NULL COMMENT '任务类型：QA / SUMMARIZE / TRANSLATE / SELECTION_ASK 等',
    content         VARCHAR(1000)   NOT NULL,
    status          VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED',
    source_type     VARCHAR(24)     NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL / CANDIDATE / FEEDBACK',
    source_id       BIGINT UNSIGNED NULL COMMENT '【业务键】候选记忆或反馈 ID',
    priority        INT             NOT NULL DEFAULT 50 COMMENT '数值越大越优先，范围 0-100',
    last_used_at    DATETIME(3)     NULL,
    use_count       INT             NOT NULL DEFAULT 0,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_user_memory_list (user_id, status, memory_type),
    KEY idx_user_memory_project (project_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '用户个人记忆';

CREATE TABLE biz_memory_candidate (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id        BIGINT UNSIGNED NOT NULL,
    project_id     BIGINT UNSIGNED NULL,
    memory_type    VARCHAR(32)     NOT NULL,
    scope          VARCHAR(16)     NOT NULL DEFAULT 'GLOBAL',
    task_type      VARCHAR(32)     NULL,
    content        VARCHAR(1000)   NOT NULL,
    content_hash   CHAR(64)        NOT NULL COMMENT '规范化内容 SHA-256，用于候选去重',
    evidence_text  VARCHAR(1000)   NULL COMMENT '触发候选的原文或反馈',
    source_type    VARCHAR(24)     NOT NULL COMMENT 'CHAT / FEEDBACK / CORRECTION',
    source_id      BIGINT UNSIGNED NULL COMMENT '【业务键】来源记录 ID',
    source_ref     VARCHAR(128)    NULL COMMENT '来源补充标识，如消息 ID、批注 ID',
    confidence     DECIMAL(4, 3)   NULL,
    status         VARCHAR(16)     NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING / ACCEPTED / REJECTED / EXPIRED',
    expires_at     DATETIME(3)     NULL,
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version        INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted        BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_memory_candidate_hash (user_id, content_hash, deleted),
    KEY idx_memory_candidate_list (user_id, status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '候选个人记忆';

CREATE TABLE biz_memory_feedback (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id        BIGINT UNSIGNED NOT NULL,
    memory_id      BIGINT UNSIGNED NULL COMMENT '个人记忆 ID',
    candidate_id   BIGINT UNSIGNED NULL COMMENT '候选记忆 ID',
    action         VARCHAR(16)     NOT NULL COMMENT 'CONFIRM / EDIT / REJECT / DISABLE / ENABLE / DELETE / USE',
    before_content VARCHAR(1000)   NULL,
    after_content  VARCHAR(1000)   NULL,
    note           VARCHAR(500)    NULL,
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_memory_feedback_memory (memory_id, created_at),
    KEY idx_memory_feedback_user (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '记忆反馈与变更记录（只追加）';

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

外键策略：按现有迁移规范，直接关联列建 `RESTRICT` 物理外键——`biz_user_memory.user_id / project_id`、`biz_memory_candidate.user_id / project_id`、`biz_memory_feedback.user_id / memory_id / candidate_id`；`biz_user_memory.source_id` 与 `biz_memory_candidate.source_id` 为多态来源业务键，不建外键，由应用层校验（P0 审计 C6）。

### 7.3 记忆生命周期

```text
用户输入 / 反馈 / 纠错
        |
        v
记忆提炼（规则优先）
        |
        v
候选记忆 PENDING --用户确认--> 个人记忆 ACTIVE
        |                         |
        | 拒绝 / 过期              | 停用
        v                         v
   REJECTED / EXPIRED         DISABLED
                                  |
                                  | 重新启用
                                  v
                                ACTIVE
```

规则：

1. 候选记忆必须经用户确认才生效，一期不做无确认自动写入。
2. 一次性指令、问句、项目事实、敏感信息不进入候选。
3. 同一用户相同规范化内容只保留一条候选，重复触发时更新置信度与来源。
4. 候选默认 30 天过期，过期置 `EXPIRED`。
5. 记忆编辑、停用、启用、删除都写入 `biz_memory_feedback`。
6. 个人记忆只按 `user_id` 隔离，任何接口不得返回他人记忆内容。

### 7.4 候选提炼规则

一期默认规则提炼，模型提炼开关默认关闭，避免额外额度消耗与误提炼。

触发来源：

| 来源 | 触发条件 | 示例 |
|---|---|---|
| 对话 | 含长期标记词且语义是偏好或规则 | “以后回答都先给结论”“记住我偏好表格” |
| 回答反馈 | `biz_answer_feedback` 有评论且含偏好信号 | “太长了，以后简洁一点” |
| 知识纠错 | 纠正说明含长期规则 | “推断关系统一标 INFERRED” |
| 批注 | 不自动提炼 | 仅作为文献问答的参考信号 |

排除规则：

- 含“这次 / 本次 / 先 / 暂时 / 当前”等一次性标记。
- 疑问句、任务指令、论文事实、数值参数。
- 含密钥、邮箱、手机号等敏感信息。
- 与项目术语表重复的术语纠正。

提炼结果写入候选表，不直接写 `biz_user_memory`。

### 7.5 上下文装配与注入

```text
用户提问
    -> IntentDetector
    -> PersonalMemoryService.assemble(userId, projectId, taskType, budget)
    -> 现有工具链与证据融合
    -> 组装提示词（个人记忆块 + 证据块）
    -> ModelClient.complete()
    -> 回答
```

检索与排序：

1. 过滤：`user_id` 匹配、`status = ACTIVE`、`project_id` 为空或等于当前项目。
2. 作用范围：`GLOBAL` 全任务可用；`PROJECT` 仅当前项目；`TASK_TYPE` 仅匹配任务类型。
3. 优先级：`PROJECT_CONTEXT` 100 > `BEHAVIOR_RULE` 80 > `RESEARCH_PREFERENCE` 60 > `ANSWER_PREFERENCE` 40，同级按 `priority` 与最近使用时间排序。
4. 预算：默认 400 token（约 800 字），最多 8 条，每条截断 120 字，超出按优先级丢弃。
5. 去重：相同或高度相似内容只保留优先级最高的一条。

注入格式：

```text
个人记忆（仅影响表达方式与工作习惯，不得作为科研事实、论文证据或引用依据）：
- [回答偏好] 回答先给结论，再列依据
- [科研偏好] 关注实验设计与可复现性
```

注入边界：

- Agent 问答：注入全部匹配类型。
- 文档动作：只注入 `ANSWER_PREFERENCE` 与 `RESEARCH_PREFERENCE`；`TRANSLATE` 任务只注入表达偏好，不注入 `BEHAVIOR_RULE` 与 `PROJECT_CONTEXT`，避免风格与事实污染。
- 个人记忆不进入 `EvidenceBundle`，不参与引用编号，不改变 FACT / SYNTHESIS / INFERENCE 判定。
- Agent 运行记录只保存使用过的记忆 ID 列表，不保存记忆全文。

### 7.6 批注作为参考信号

一期只做两件事：

1. 文献范围问答与选区提问时，把当前文献的本人批注作为上下文参考：最多 5 条，`quote` 与 `comment` 各截断 120 字，标记为“个人阅读批注（非科研证据）”。
2. 图谱写回不做任何自动动作；用户显式“沉淀为知识”继续走 `saveSelectionKnowledge`。

明确不做：不按批注数量调整检索权重，不自动生成候选知识，不把批注写进 Neo4j。

### 7.7 与知识质量控制的边界

- 用户纠错与关系判断进入现有审核链路，只有审核通过才修改正式知识，并按第 5 章生成投影事件。
- 个人记忆与用户偏好不经过科研事实审核，也不得触发知识删除或关系修改。
- 当记忆与项目术语表、知识库冲突时，以项目术语表与知识库为准，记忆只影响表达。

---

## 8. 代码结构

### 8.1 后端新增包

```text
com.researchos.graph
├── repo
│   ├── GraphRepository
│   ├── GraphViewQuery
│   ├── GraphViewResult
│   ├── NeighborhoodResult
│   ├── PathResult
│   └── CrossPaperNeighbors
├── repo.mysql
│   └── MySqlGraphRepository
├── repo.neo4j
│   ├── Neo4jGraphRepository
│   ├── Neo4jQueryBuilder
│   └── Neo4jResultMapper
├── router
│   ├── GraphQueryRouter
│   ├── GraphQueryPolicy
│   └── GraphRouteLogger
└── projection
    ├── GraphProjectionStatus
    ├── GraphProjectionService
    ├── GraphProjectionWorker
    ├── GraphProjectionEvent
    ├── GraphProjectionEventPublisher
    ├── GraphProjectionEventHandler
    ├── GraphBackfillService
    ├── GraphReconciliationService
    └── GraphProjectionMetrics

com.researchos.graph.neo4j
├── Neo4jConfig
├── Neo4jProperties
├── Neo4jClient
└── Neo4jHealthIndicator

com.researchos.memory
├── model
│   ├── UserMemory
│   ├── MemoryCandidate
│   └── MemoryFeedback
├── dto
├── mapper
├── service
│   ├── PersonalMemoryService
│   ├── MemoryCandidateService
│   ├── MemoryExtractionService
│   └── MemoryContextService
└── MemoryController
```

### 8.2 前端改动

| 文件 | 改动 |
|---|---|
| `frontend/src/views/settings/AiSettingsView.vue` | 增加“记忆”区块，`data-feature="agent.memory"` |
| `frontend/src/components/memory/MemorySection.vue` | 已生效 / 待确认两个列表，新增、编辑、启停、删除 |
| `frontend/src/components/memory/MemoryFormDialog.vue` | 类型、作用范围、项目、任务类型、内容 |
| `frontend/src/api/memory.ts` | 记忆与候选接口封装 |
| `frontend/src/types/memory.ts` | 类型与状态枚举 |
| `frontend/src/views/admin/GraphProjectionView.vue` | 投影监控：状态、积压、失败、重建、对账、重放、紧急开关 |
| `frontend/src/api/graphProjection.ts` | 管理接口封装 |
| `frontend/src/types/graphProjection.ts` | 状态与日志类型 |
| `frontend/src/router` | 增加管理后台路由，仅 ADMIN |
| `frontend/src/layouts/ProjectLayout.vue` 或管理导航 | 管理入口增加“图投影监控”，不增加普通用户导航项 |

前端规则：不新增顶部一级导航；记忆入口不单独建页；所有新按钮带 `data-feature`；破坏性操作二次确认；加载、空、错三态齐全。

### 8.3 数据库迁移

| 迁移 | 内容 |
|---|---|
| `V28__graph_projection_infra.sql` | `projection_version` 列、Outbox、项目投影状态、路由日志 |
| `V29__user_memory.sql` | 个人记忆、候选记忆、记忆反馈 |

迁移脚本只新增列与表，不修改历史脚本；已发布脚本不重写。

---

## 9. 实施阶段

| 阶段 | 建设内容 | 交付物 | 验收门槛 |
|---|---|---|---|
| P0 | 审计与契约 | 写路径清单、状态语义确认、接口契约、迁移设计 | 写路径无遗漏；契约评审通过 |
| P1 | 部署与 Driver 接入 | `deploy/neo4j`、Compose、环境变量、Driver、健康检查 | 容器启动、Bolt 连通、重启数据不丢 |
| P2 | 投影模型与 GraphRepository | 约束索引、Cypher、双实现、路由骨架 | 编译通过；MySQL 行为不变；Cypher 在 dev 可执行 |
| P3 | 回填与增量同步 | V28、事件发布、Worker、回填任务、状态机、对账 | 单项目回填成功；重复与乱序事件正确；对账通过 |
| P4 | 灰度与 Shadow | 状态路由、Shadow 对比、回退分类、路由日志、管理接口 | 非 READY 走 MySQL；READY 走 Neo4j；停库自动回退并记账 |
| P5 | Agent 与前端切换 | 六工具验证、图谱页切换、管理监控页 | 六工具结果一致；页面无 console error；截图留存 |
| P6 | 记忆数据与管理 | V29、记忆与候选服务、AI 设置区块 | 增删改查、候选确认、用户隔离通过 |
| P7 | 记忆注入与反馈闭环 | `PersonalMemoryService`、注入、预算、反馈记录 | 注入可见且不污染证据；预算生效；跨项目隔离 |
| P8 | 联合验收与运维 | 备份恢复演练、监控、E2E、运行手册 | 三份验收清单全部通过 |

P1-P5 优先保证图谱主链路；P6-P7 可以并行设计，但不得拖慢 P3-P5。

---

## 10. 验收标准

### 10.1 Neo4j 与投影

- [ ] Neo4j 可稳定部署与连接，数据目录持久化，重启不丢数据。
- [ ] MySQL 仍是唯一知识事实源，Neo4j 只读。
- [ ] `GraphRepository` 抽象完成，MySQL 与 Neo4j 两套实现均可使用。
- [ ] 四类 Outbox 事件正常工作。
- [ ] 全量回填与增量同步正常，回填期间业务写入不阻塞。
- [ ] 重复事件不产生重复节点或关系。
- [ ] 旧事件不覆盖新版本；删除后旧 upsert 不复活对象。
- [ ] 删除、合并、拆分、历史恢复、项目删除场景通过测试。
- [ ] 项目投影状态与灰度切换正常；READY 项目默认走 Neo4j。
- [ ] 非 READY 项目全部走 MySQL，不出现空图。
- [ ] 无正式知识的新项目可完成空图初始化并进入 READY。
- [ ] Neo4j 可恢复故障自动回退 MySQL，记录原因、次数、耗时与项目 ID。
- [ ] Cypher 程序缺陷与瞬时故障分开记录，不伪装成普通回退。
- [ ] 全局紧急开关有效，操作写入审计日志。
- [ ] 项目权限隔离测试通过，路径上每个节点与关系都带项目过滤。
- [ ] 六个 Agent 图谱工具接口兼容，关系证据仍可回 MySQL 追溯。
- [ ] 支持项目级重建、全量重建、对账与失败事件重放。

### 10.2 个人记忆

- [ ] 用户可以手动新增、编辑、确认、停用、启用、删除记忆。
- [ ] 支持候选记忆提炼，候选必须经用户确认后才生效。
- [ ] 支持记忆反馈记录与来源追溯。
- [ ] 支持全局记忆、项目记忆与任务类型记忆。
- [ ] Agent 问答与文档动作可按范围读取相关记忆。
- [ ] 个人记忆不替代科研证据，不进入引用，不改变断言类型。
- [ ] 用户之间记忆严格隔离，接口不返回他人内容。
- [ ] 临时反馈不写入长期记忆。
- [ ] 记忆注入受 token 预算限制，超出按优先级截断。

### 10.3 联合验收

- [ ] Agent 能同时使用图谱知识、论文证据与个人记忆，且来源标记清晰。
- [ ] 图谱引擎切换不影响 Agent 工具协议与前端接口。
- [ ] 个人记忆不会跨项目污染科研事实或图谱数据。
- [ ] 知识纠错经过质量控制后才修改正式知识。
- [ ] Neo4j 故障不会导致整个 Agent 服务不可用。
- [ ] 系统可以通过 MySQL 恢复完整图查询能力。

---

## 11. 风险与回退

| 风险 | 影响 | 应对 |
|---|---|---|
| 双写不一致 | 图查询结果错误 | Outbox + 版本防乱序 + 定期对账 |
| 事件积压 | 图数据滞后 | 积压指标、批次告警、CATCHING_UP 状态 |
| Cypher 缺陷 | 查询不可用 | 异常分类、项目 DEGRADED、快速回退 MySQL |
| 全量回填内存与耗时 | 影响服务 | 分批、断点续传、项目串行 |
| 投影版本遗漏写路径 | 数据陈旧 | P0 写路径清单 + 覆盖测试 |
| Neo4j Community 限制 | 无集群、无键约束 | 单机部署；只用属性唯一约束；不做高可用承诺 |
| Docker Desktop 未启动 | 无法部署 | 部署前检查守护进程，启动后执行 compose |
| 记忆污染提示词 | 回答被偏好误导 | 作用范围过滤、预算、来源标记、用户可停用 |
| 批注含敏感信息 | 隐私泄露 | 只注入本人、截断、不写日志全文 |
| 平台参数误改 | 全局回退 | 白名单、范围校验、审计日志 |

回退顺序：全局紧急开关 → 项目状态改 DEGRADED → provider 切 `mysql` → 停投影 Worker。任何回退都不删除 MySQL 数据。

---

## 12. 附录

### 12.1 节点 upsert（带版本保护）

```cypher
MERGE (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId})
ON CREATE SET n.projectionVersion = -1
WITH n
WHERE n.projectionVersion < $projectionVersion
SET n.knowledgeType = $knowledgeType,
    n.title = $title,
    n.alias = $alias,
    n.reviewStatus = $reviewStatus,
    n.confidence = $confidence,
    n.summary = $summary,
    n.active = $active,
    n.projectionVersion = $projectionVersion,
    n.updatedAt = $updatedAt
```

### 12.2 关系 upsert

```cypher
MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId, active: true})
MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId, active: true})
MERGE (a)-[r:KNOWLEDGE_RELATION {projectId: $projectId, relationId: $relationId}]->(b)
ON CREATE SET r.projectionVersion = -1
WITH r
WHERE r.projectionVersion < $projectionVersion
SET r.relationType = $relationType,
    r.label = $label,
    r.description = $description,
    r.confidence = $confidence,
    r.judgmentType = $judgmentType,
    r.reviewStatus = $reviewStatus,
    r.paperId = $paperId,
    r.evidencePage = $evidencePage,
    r.evidenceChunkId = $evidenceChunkId,
    r.active = $active,
    r.projectionVersion = $projectionVersion,
    r.updatedAt = $updatedAt
```

### 12.3 邻域查询

```cypher
MATCH (n:KnowledgeItem {projectId: $projectId, mysqlId: $centerId, active: true})
MATCH path = (n)-[rels:KNOWLEDGE_RELATION*1..2]-(m:KnowledgeItem)
WHERE m.projectId = $projectId
  AND m.active = true
  AND all(r IN rels WHERE r.projectId = $projectId
      AND r.active = true
      AND r.relationType IN $viewRelationTypes)
  AND m.knowledgeType IN $viewKnowledgeTypes
RETURN path
LIMIT $limit
```

`$viewRelationTypes` 与 `$viewKnowledgeTypes` 来自 `GraphViewCatalog`，保证邻域语义与现有 MySQL 视图过滤一致（P0 审计 C7）。

### 12.4 路径查询

```cypher
MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId, active: true})
MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId, active: true})
MATCH path = (a)-[rels:KNOWLEDGE_RELATION*2..4]-(b)
WHERE all(r IN rels WHERE r.projectId = $projectId AND r.active = true)
  AND all(n IN nodes(path) WHERE n.projectId = $projectId AND n.active = true)
RETURN path
LIMIT $maxPaths
```

路径深度使用固定范围参数，不接受任意字符串拼接；深度上限由配置与服务端双重限制。

### 12.5 部署检查清单

- [ ] Docker Desktop 已启动，`docker-compose version` 可用。
- [ ] `deploy/neo4j/.env.neo4j` 已创建且未提交。
- [ ] `docker-compose --env-file .env.neo4j up -d` 成功，`docker-compose ps` 状态正常。
- [ ] `cypher-shell` 返回 1。
- [ ] 约束与索引脚本执行成功。
- [ ] 后端 `NEO4J_ENABLED=true` 后健康检查通过。
- [ ] 容器重启后数据仍在。
- [ ] 备份目录在容器外可用。

### 12.6 相关文档

- [ADR-0004：MySQL 唯一事实源与 Neo4j 只读派生查询层](adr/0004-mysql-source-of-truth-neo4j-read-model.md)
- [ADR-0005：图谱投影使用 Transactional Outbox](adr/0005-transactional-outbox-for-graph-projection.md)
- `docs/ResearchOS Neo4j 接入建设方案.md`（原始输入）
- `docs/补充要求.md`（补充要求）
- `docs/Agent功能完善设计-最终版.md`（Agent 现状与设计）
- `CONTEXT.md`（术语表）
