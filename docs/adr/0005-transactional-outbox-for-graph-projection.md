# 图谱投影使用 Transactional Outbox

MySQL 知识写入与图谱投影事件在同一个本地事务中提交，由定时 Worker 异步消费事件并写入 Neo4j。这样做的原因是：MySQL 与 Neo4j 没有跨库 ACID 事务，若业务写入后直接写 Neo4j，一旦图库不可用或进程崩溃就会丢事件，且无法区分“业务成功、投影失败”的状态；Outbox 把事件持久化在 MySQL，图库恢复后可继续消费，重复投递也能通过事件 ID 与投影版本保证幂等。

备选方案一是提交后监听事件直写 Neo4j，实现更轻但故障即丢事件；备选方案二是定时按 `updated_at` 扫描变化，无法可靠捕获删除、合并与历史恢复。两者都不满足一致性要求，因此不采用。

后果：新增 `biz_graph_outbox` 表与四类事件（`node.upsert`、`node.delete`、`relation.upsert`、`relation.delete`）；每条知识写路径必须在同一事务内发布事件；业务表新增 `projection_version` 作为单调版本；系统需要 Worker 租约、重试、死信、对账与项目级重建能力。
