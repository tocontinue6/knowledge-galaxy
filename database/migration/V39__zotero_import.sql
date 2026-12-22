-- Zotero 集成 P1-3：外部资源映射、导入批次与条目明细
-- 约定与全库一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted = 本行 id；查询显式过滤 deleted = 0。

-- ---------------------------------------------------------------------------
-- 1. 外部资源与内部实体映射：保证重复导入幂等，外部 ID 与内部主键分离
-- ---------------------------------------------------------------------------
CREATE TABLE biz_external_resource_mapping (
    id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id               BIGINT UNSIGNED NOT NULL,
    integration_id        BIGINT UNSIGNED NOT NULL,
    provider              VARCHAR(32)     NOT NULL DEFAULT 'ZOTERO',
    external_library_type VARCHAR(16)     NOT NULL COMMENT 'USER / GROUP',
    external_library_id   VARCHAR(64)     NOT NULL,
    external_key          VARCHAR(64)     NOT NULL COMMENT 'Zotero Item / Attachment / Annotation Key',
    external_version      BIGINT          NULL,
    internal_type         VARCHAR(32)     NOT NULL COMMENT 'PAPER / FILE / ANNOTATION / ATTACHMENT / COLLECTION',
    internal_id           BIGINT UNSIGNED NOT NULL DEFAULT 0,
    sync_status           VARCHAR(32)     NOT NULL DEFAULT 'SYNCED',
    last_synced_at        DATETIME(3)     NULL,
    extra                 JSON            NULL COMMENT '外部原始 JSON 或排查信息',
    created_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted               BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_external_mapping (provider, external_library_type, external_library_id, external_key, internal_type, deleted),
    KEY idx_external_mapping_internal (internal_type, internal_id, deleted),
    KEY idx_external_mapping_integration (integration_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '外部资源与内部实体映射';

-- ---------------------------------------------------------------------------
-- 2. 导入批次：记录范围、阶段与统计，支持取消与失败重试
-- ---------------------------------------------------------------------------
CREATE TABLE biz_zotero_import_job (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    project_id      BIGINT UNSIGNED NOT NULL,
    integration_id  BIGINT UNSIGNED NOT NULL,
    task_id         BIGINT UNSIGNED NULL COMMENT '关联 biz_task.id',
    library_type    VARCHAR(16)     NOT NULL COMMENT 'USER / GROUP',
    library_id      VARCHAR(64)     NOT NULL,
    scope_type      VARCHAR(16)     NOT NULL COMMENT 'ALL / COLLECTION / ITEMS',
    scope_json      JSON            NULL COMMENT 'collectionKey / itemKeys / 导入选项',
    status          VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RUNNING / PARTIAL_SUCCESS / SUCCEEDED / FAILED / CANCELLED',
    stage           VARCHAR(32)     NOT NULL DEFAULT 'METADATA' COMMENT 'METADATA / ATTACHMENT / ANNOTATION / DONE',
    total_items     INT             NOT NULL DEFAULT 0,
    processed_items INT             NOT NULL DEFAULT 0,
    success_count   INT             NOT NULL DEFAULT 0,
    skipped_count   INT             NOT NULL DEFAULT 0,
    failed_count    INT             NOT NULL DEFAULT 0,
    error_summary   VARCHAR(500)    NULL,
    started_at      DATETIME(3)     NULL,
    finished_at     DATETIME(3)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_import_job_task (task_id, deleted),
    KEY idx_import_job_project (project_id, user_id, created_at),
    KEY idx_import_job_integration (integration_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero 导入任务明细';

-- ---------------------------------------------------------------------------
-- 3. 批次内逐条结果：断点续传、失败明细与重试依据
-- ---------------------------------------------------------------------------
CREATE TABLE biz_zotero_import_item (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    job_id        BIGINT UNSIGNED NOT NULL,
    external_key  VARCHAR(64)     NOT NULL,
    item_type     VARCHAR(32)     NOT NULL DEFAULT 'ITEM' COMMENT 'ITEM / ATTACHMENT / ANNOTATION',
    title         VARCHAR(500)    NULL,
    status        VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCEEDED / SKIPPED / FAILED',
    error_code    VARCHAR(64)     NULL,
    error_message VARCHAR(500)    NULL,
    paper_id      BIGINT UNSIGNED NULL,
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted       BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_import_item (job_id, external_key, item_type, deleted),
    KEY idx_import_item_job_status (job_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Zotero 导入条目明细';
