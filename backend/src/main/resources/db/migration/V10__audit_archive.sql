-- 第十批能力：审计日志归档冷存储

CREATE TABLE sys_operation_log_archive (
    id          BIGINT      NOT NULL COMMENT '沿用主表主键，便于追溯',
    actor_id    BIGINT      NULL,
    action      VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NULL,
    target_id   BIGINT      NULL,
    detail      JSON        NULL,
    ip          VARCHAR(45) NULL,
    trace_id    VARCHAR(64) NULL,
    created_at  DATETIME(3) NOT NULL,
    archived_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_archive_actor (actor_id, created_at),
    KEY idx_archive_target (target_type, target_id, created_at),
    KEY idx_archive_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '操作审计日志归档';
