-- 第十批能力：审计日志归档冷存储
-- 说明：归档表只追加，不设 updated_at / version / deleted；id 沿用主表主键便于追溯，
--      但主表归档后会物理删除，因此 archive.id 不建外键。

CREATE TABLE sys_operation_log_archive (
    id          BIGINT UNSIGNED NOT NULL COMMENT '沿用主表主键，便于追溯',
    actor_id    BIGINT UNSIGNED NULL,
    action      VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NULL,
    target_id   BIGINT UNSIGNED NULL COMMENT '【业务键】多态目标 ID，按 target_type 解释',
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
