-- Zotero 集成 P1-5：增量同步游标（按连接 + 文献库维度记录最近成功同步的库版本）
-- 约定与全库一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted = 本行 id；查询显式过滤 deleted = 0。

CREATE TABLE biz_zotero_sync_checkpoint (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    integration_id  BIGINT UNSIGNED NOT NULL,
    library_type    VARCHAR(16)     NOT NULL COMMENT 'USER / GROUP',
    library_id      VARCHAR(64)     NOT NULL,
    library_version BIGINT          NOT NULL DEFAULT 0 COMMENT '最近成功同步的 Zotero Library 版本',
    last_sync_at    DATETIME(3)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sync_checkpoint (integration_id, library_type, library_id, deleted),
    KEY idx_sync_checkpoint_integration (integration_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero 增量同步游标';
