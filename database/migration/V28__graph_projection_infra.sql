-- ---------------------------------------------------------------------------
-- 图谱投影基础设施：projection_version 列、Outbox 事件表、项目投影状态表、路由日志表。
-- 投影状态表建物理外键（RESTRICT）；事件表与路由日志表为只追加表，不建外键。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_knowledge_item
    ADD COLUMN projection_version BIGINT UNSIGNED NOT NULL DEFAULT 0
        COMMENT '图谱投影版本，每次写入自增' AFTER version;

ALTER TABLE biz_knowledge_relation
    ADD COLUMN projection_version BIGINT UNSIGNED NOT NULL DEFAULT 0
        COMMENT '图谱投影版本，每次写入自增' AFTER version;

CREATE TABLE biz_graph_outbox (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_id          VARCHAR(64)     NOT NULL COMMENT '全局唯一事件 ID',
    project_id        BIGINT          NOT NULL,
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
    project_id           BIGINT          NOT NULL,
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
    project_id        BIGINT          NOT NULL,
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
