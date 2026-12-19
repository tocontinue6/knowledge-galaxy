# P8 联合验收与运维报告

- 日期：2026-12-18
- 环境：dev（MySQL `research_os_dev`、Redis、Neo4j 5.26 Community 容器 `researchos-neo4j`、后端 8080、前端 5173）
- 数据库迁移：最新 `V29__user_memory.sql`（个人记忆三表）；图投影基础设施 `V28`
- 验收范围：建设方案 §10.1（Neo4j 与投影）、§10.2（个人记忆）、§10.3（联合验收）、§12.5（部署检查清单）
- 结论：**三份验收清单全部通过**；P8 运维交付（备份恢复演练、监控巡检、联合 E2E、运行手册）完成

## 一、P8 新增交付物

| 类型 | 文件 | 说明 |
|---|---|---|
| 部署配置 | `deploy/neo4j/docker-compose.yml` | 增加 `./backups:/backups` 挂载，备份产物落容器外；重建容器后数据持久化验证通过 |
| 备份/恢复脚本 | `scripts/backup-neo4j.ps1`、`scripts/restore-neo4j.ps1` | `neo4j-admin database dump/load`，自动停启容器、等待 cypher-shell 就绪、校验节点数 |
| 监控巡检 | `scripts/check-ops.ps1` | 健康、Neo4j 连接、投影状态、事件积压/死信、路由回退、个人记忆、备份产物巡检 |
| 联合验收 E2E | `scripts/check-p8-joint-acceptance.ps1` | 协议一致性、紧急回退、图谱+证据+记忆联合问答、跨项目隔离、知识质量门禁、记忆管理复核 |
| 恢复演练 | `scripts/drill-p8-recovery.ps1` | MySQL 备份/临时库恢复校验、Neo4j 备份/恢复、故障回退、容器重启持久化、MySQL 重建恢复 |
| 运行手册 | `docs/运行手册.md` | 启停、健康检查、监控告警、投影运维、备份恢复、个人记忆运维、故障排查、脚本索引 |
| 部署文档 | `docs/DEPLOY.md` §8.3 | 增加 Neo4j 投影与个人记忆运维入口与脚本说明 |

## 二、执行结果摘要

| 检查 | 命令 | 结果 |
|---|---|---|
| 运维巡检 | `scripts/check-ops.ps1` | `FAIL=0 WARN=1`；WARN 为最近 50 条路由日志含 5 次回退（`TRANSIENT:3, EMERGENCY:2`），系演练期间产生的预期记录 |
| 联合验收（功能） | `scripts/check-p8-joint-acceptance.ps1` | `FAIL=0`（39 项检查全部 PASS） |
| 备份恢复与故障演练 | `scripts/drill-p8-recovery.ps1` | `FAIL=0`（23 项检查全部 PASS） |
| 后端全量测试 | `mvn -q test -DforkCount=0` | 通过（含 P6/P7 新增记忆与注入测试） |
| 前端校验 | `npm run typecheck`、`npm run build` | 通过 |

### 2.1 运维巡检关键输出

```text
PASS 服务健康 health=UP
PASS Neo4j 连接 neo4j=UP latencyMs=17
PASS 投影状态 total=66 ready=1 pendingEvents=0 failedEvents=0
PASS 死信事件 DEAD=0
PASS 路由日志 latest=45 NEO4J=26 MYSQL=19 fallback=5
PASS 个人记忆 active=2 disabled=0 pendingCandidates=0
PASS Neo4j 备份 neo4j-20261218_215723.dump（41.9 KB）
PASS MySQL 备份 research_os_dev-20261218_215625.sql（21266.2 KB）
```

### 2.2 联合验收（功能）关键输出

```text
PASS 项目投影状态 READY / 对账 remainingDiff=0 selfCheckPassed=True
PASS READY 项目查询路由到 Neo4j engine=NEO4J fallback=False nodes=36 edges=1
PASS 紧急回退后协议结构不变 shapeSame=True nodes=36
PASS 紧急回退路由到 MySQL 并记录原因 engine=MYSQL reason=EMERGENCY
PASS 关闭回退后恢复 Neo4j engine=NEO4J fallback=False
PASS 联合问答：tools=[get_project_context,search_entities,get_entity_neighborhood,search_papers]
     citations=3 memoryIds=[17,15,5,4,16] answerChars=979
PASS 个人记忆注入（含全局与当前项目，排除其他项目）
PASS 回答体现记忆行为规则 / 记忆未污染引用证据 / 运行轨迹包含计划/证据/断言
PASS 知识质量控制：PENDING → 纠错仍 PENDING → 纠错历史 1 条 → 审核 APPROVED 后进入正式知识
PASS 记忆增改启停与历史 actions=ENABLE,DISABLE,EDIT,CONFIRM
PASS 清理后图谱节点数回到基线 final=36 baseline=36
```

### 2.3 备份恢复与故障演练关键输出

```text
-- MySQL 备份与恢复校验 --
PASS MySQL 备份生成（21266.2 KB）且含 Dump completed
PASS 导入临时库成功；表数量一致（dev=69, drill=69）；7 张关键表行数一致；临时库已清理

-- Neo4j 备份 --
PASS neo4j-admin database dump 生成 neo4j-20261218_215723.dump（41.9 KB）；容器自动拉起且 neo4j=UP

-- Neo4j 故障回退 --
PASS 停止容器后应用整体仍 UP，neo4j=DOWN
PASS 图查询回退 MySQL：nodes=36 engine=MYSQL reason=TRANSIENT
PASS 故障期间 Agent 问答仍可用：status=COMPLETED
PASS 重启容器后健康恢复；数据持久化且路由回 Neo4j：engine=NEO4J nodes=36

-- Neo4j 备份恢复 --
PASS restore-neo4j.ps1 执行成功；恢复后节点数与备份时一致（36/36）；图查询走 Neo4j 且结果一致

-- MySQL 重建恢复 --
PASS 模拟清空 Neo4j（nodes=0）
PASS 触发项目 94 重建后回到 READY；对账 remainingDiff=0 selfCheck=True
PASS 图谱完整恢复：engine=NEO4J nodes=36/36 edges=1/1
```

## 三、验收清单逐项结论

### 3.1 §10.1 Neo4j 与投影（全部通过）

- [x] Neo4j 可稳定部署与连接，数据目录持久化，重启不丢数据 —— P1 部署；P8 重建容器与 `docker stop/start` 演练后节点数保持一致
- [x] MySQL 仍是唯一知识事实源，Neo4j 只读 —— 重建演练仅凭 MySQL 恢复完整图数据
- [x] `GraphRepository` 抽象完成，MySQL 与 Neo4j 两套实现均可使用 —— P2/P5 交付；`GraphQueryRouterTest` 等全量测试通过
- [x] 四类 Outbox 事件正常工作 —— P3 交付；`GraphProjectionWorkerTest` 通过；P8 演练期间增量事件正常处理
- [x] 全量回填与增量同步正常，回填期间业务写入不阻塞 —— P3/P4 交付；P8 重建演练通过
- [x] 重复事件不产生重复节点或关系 —— P3 幂等消费与版本保护，全量测试通过
- [x] 旧事件不覆盖新版本；删除后旧 upsert 不复活对象 —— P3 版本保护，全量测试通过
- [x] 删除、合并、拆分、历史恢复、项目删除场景通过测试 —— P3 交付与测试通过
- [x] 项目投影状态与灰度切换正常；READY 项目默认走 Neo4j —— P8 联合验收：`engine=NEO4J fallback=False`
- [x] 非 READY 项目全部走 MySQL，不出现空图 —— P4/P5 交付；`GraphQueryRouterTest` 覆盖
- [x] 无正式知识的新项目可完成空图初始化并进入 READY —— P3/P4 验收记录
- [x] Neo4j 可恢复故障自动回退 MySQL，记录原因、次数、耗时与项目 ID —— P8 演练：`engine=MYSQL reason=TRANSIENT`，路由日志记录项目与耗时
- [x] Cypher 程序缺陷与瞬时故障分开记录，不伪装成普通回退 —— P4/P5 交付；`GraphQueryRouterTest` 覆盖 `ENGINE_ERROR` 与 `TRANSIENT`
- [x] 全局紧急开关有效，操作写入审计日志 —— P8 联合验收：开关切换后路由 `MYSQL/EMERGENCY` 并可恢复 `NEO4J`；P5 审计记录
- [x] 项目权限隔离测试通过，路径上每个节点与关系都带项目过滤 —— P2/P5 交付与全量测试通过
- [x] 六个 Agent 图谱工具接口兼容，关系证据仍可回 MySQL 追溯 —— P5 交付；P8 联合问答实际调用 `search_entities`、`get_entity_neighborhood`
- [x] 支持项目级重建、全量重建、对账与失败事件重放 —— P4/P5 管理接口；P8 演练重建与对账通过
- [x] 容器重启后数据仍在，备份目录在容器外可用 —— P8 演练与 `deploy/neo4j/backups` 挂载验证

### 3.2 §10.2 个人记忆（全部通过）

- [x] 用户可以手动新增、编辑、确认、停用、启用、删除记忆 —— P6 冒烟与浏览器验收；P8 联合验收复核增改启停与历史
- [x] 支持候选记忆提炼，候选必须经用户确认后才生效 —— P6 规则提炼与候选确认/拒绝测试；P7 浏览器确认候选截图（`.screenshots/p6-memory.jpg`）
- [x] 支持记忆反馈记录与来源追溯 —— `biz_memory_feedback` 记录 CONFIRM/EDIT/REJECT/DISABLE/ENABLE/DELETE/USE；P8 复核 `actions=ENABLE,DISABLE,EDIT,CONFIRM`
- [x] 支持全局记忆、项目记忆与任务类型记忆 —— P6/P7 冒烟与单元测试；P8 联合验收创建并验证项目隔离
- [x] Agent 问答与文档动作可按范围读取相关记忆 —— P7 真实问答与选中文本追问验证；P8 联合问答 `memoryIds` 含全局与当前项目记忆
- [x] 个人记忆不替代科研证据，不进入引用，不改变断言类型 —— P8 联合验收：引用证据不含记忆内容，`plan/evidence/claims` 结构完整；`AnswerParser` 未改动
- [x] 用户之间记忆严格隔离，接口不返回他人内容 —— P6 冒烟 40300/40400；P7 单元测试；P8 跨项目记忆未注入
- [x] 临时反馈不写入长期记忆 —— `MemoryExtractionServiceTest` 覆盖一次性标记、问句与敏感信息排除
- [x] 记忆注入受 token 预算限制，超出按优先级截断 —— `MemoryContextServiceTest` 覆盖 8 条 / 800 字 / 每条 120 字预算与优先级丢弃

### 3.3 §10.3 联合验收（全部通过）

- [x] Agent 能同时使用图谱知识、论文证据与个人记忆，且来源标记清晰 —— 联合问答工具链含图谱工具与 `search_papers`，引用 3 条，记忆 5 条（含全局与当前项目），回答体现行为规则标记，计划/证据/断言轨迹完整
- [x] 图谱引擎切换不影响 Agent 工具协议与前端接口 —— 紧急回退前后图查询响应字段与节点字段集合完全一致（`shapeSame=True`），节点数一致；前端类型检查与构建通过
- [x] 个人记忆不会跨项目污染科研事实或图谱数据 —— 其他项目记忆未进入 `memoryIds`；创建/使用记忆前后图谱节点数不变（36），图谱响应不含记忆内容
- [x] 知识纠错经过质量控制后才修改正式知识 —— 新建与纠错编辑均保持 `PENDING`，纠错写入历史；未审核不出现在正式知识列表，审核通过后才进入正式知识
- [x] Neo4j 故障不会导致整个 Agent 服务不可用 —— 停止容器后整体健康 `UP`，Agent 问答 `COMPLETED`
- [x] 系统可以通过 MySQL 恢复完整图查询能力 —— 清空 Neo4j 后项目重建回到 `READY`，对账 `remainingDiff=0`，图谱恢复 36 节点 / 1 关系且路由回 Neo4j

### 3.4 §12.5 部署检查清单（全部通过）

- [x] Docker Desktop 已启动，`docker-compose version` 可用
- [x] `deploy/neo4j/.env.neo4j` 已创建且未提交（`.gitignore` 已覆盖）
- [x] `docker-compose --env-file .env.neo4j up -d` 成功，容器状态正常
- [x] `cypher-shell` 返回正常（`RETURN 1` / 节点统计）
- [x] 约束与索引脚本已执行（`deploy/neo4j/cypher/V001/V002`）
- [x] 后端 `NEO4J_ENABLED=true` 后健康检查通过（`neo4j=UP`）
- [x] 容器重启/重建后数据仍在（节点数一致）
- [x] 备份目录在容器外可用（`deploy/neo4j/backups` 已挂载并生成 dump）

## 四、遗留风险与后续建议

1. **单实例部署**：投影 Worker、任务 Worker 与后端均为单实例；后续多实例需引入分布式锁/选举。
2. **Neo4j Community 限制**：无集群、无在线热备；`backup-neo4j.ps1` 备份窗口需短暂停止容器（期间图查询自动回退 MySQL），建议在低峰期执行。
3. **备份演练产物**：dev 环境保留了演练生成的 MySQL/Neo4j 备份与少量测试消息/记忆（测试数据仅允许存在于 dev/test）；生产需配置定时备份与保留策略。
4. **Neo4j 恢复后的短暂回退**：容器刚重启时连接池可能存在陈旧连接，首次图查询可能瞬时回退 MySQL，随后自动恢复 Neo4j；监控上表现为一次 `TRANSIENT` 回退，属预期行为。
5. **生产安全**：生产环境需使用独立强密码、仅绑定 `127.0.0.1`、启用 TLS 或内网反代，并按 `docs/DEPLOY.md` 关闭健康详情与 Swagger。
