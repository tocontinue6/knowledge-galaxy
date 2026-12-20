-- ---------------------------------------------------------------------------
-- 知识库与项目级知识图谱生成机制优化（V1.0）
-- 1. 论文表补充知识提取状态列，与解析状态分离。
-- 2. 新建项目级多论文图谱表：图谱主表、版本、来源论文、节点、节点来源、
--    关系、关系来源、实体合并候选、新增论文更新建议。
-- 3. 全部为新增表/加列，不修改旧表结构与旧数据；旧图谱表与旧投影保持不变。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_paper
    ADD COLUMN knowledge_status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        COMMENT '知识提取状态：PENDING / PROCESSING / SUCCEEDED / FAILED' AFTER parse_status,
    ADD COLUMN knowledge_extracted_at DATETIME(3) NULL
        COMMENT '知识提取成功时间' AFTER knowledge_status;

-- 已有知识来源记录的论文回填为抽取成功，避免升级后被重复自动抽取
UPDATE biz_paper p
JOIN (SELECT DISTINCT paper_id FROM biz_knowledge_source WHERE deleted = 0) s ON s.paper_id = p.id
SET p.knowledge_status = 'SUCCEEDED',
    p.knowledge_extracted_at = COALESCE(p.updated_at, NOW(3))
WHERE p.deleted = 0;

CREATE TABLE IF NOT EXISTS biz_project_graph (
    id                          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id                  BIGINT UNSIGNED NOT NULL,
    name                        VARCHAR(128)    NOT NULL DEFAULT '项目知识图谱',
    research_topic              VARCHAR(255)    NULL,
    description                 VARCHAR(1000)   NULL,
    status                      VARCHAR(24)     NOT NULL DEFAULT 'NOT_CREATED'
        COMMENT 'NOT_CREATED / BUILDING / DRAFT / PUBLISHED / FAILED',
    current_published_version_id BIGINT UNSIGNED NULL,
    latest_draft_version_id     BIGINT UNSIGNED NULL,
    update_status               VARCHAR(24)     NOT NULL DEFAULT 'NO_UPDATE'
        COMMENT 'NO_UPDATE / UPDATE_AVAILABLE',
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by                  BIGINT UNSIGNED NULL,
    updated_by                  BIGINT UNSIGNED NULL,
    version                     INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted                     BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_project_graph_project (project_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目级知识图谱';

CREATE TABLE IF NOT EXISTS biz_project_graph_version (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    graph_id            BIGINT UNSIGNED NOT NULL,
    project_id          BIGINT UNSIGNED NOT NULL,
    version_no          INT             NOT NULL,
    base_version_id     BIGINT UNSIGNED NULL COMMENT '增量/更新所基于的版本',
    build_type          VARCHAR(16)     NOT NULL DEFAULT 'FULL' COMMENT 'FULL / INCREMENTAL（预留）',
    status              VARCHAR(16)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PUBLISHED / ARCHIVED / FAILED',
    source_paper_count  INT             NOT NULL DEFAULT 0,
    node_count          INT             NOT NULL DEFAULT 0,
    relation_count      INT             NOT NULL DEFAULT 0,
    build_config        MEDIUMTEXT      NULL COMMENT '构建参数与模型/提示词版本快照',
    error_message       VARCHAR(500)    NULL,
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by          BIGINT UNSIGNED NULL,
    updated_by          BIGINT UNSIGNED NULL,
    published_by        BIGINT UNSIGNED NULL,
    published_at        DATETIME(3)     NULL,
    version             INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted             BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_project_graph_version_no (graph_id, version_no),
    KEY idx_project_graph_version_graph (graph_id, deleted, id),
    KEY idx_project_graph_version_project (project_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱构建版本';

CREATE TABLE IF NOT EXISTS biz_project_graph_version_paper (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    version_id      BIGINT UNSIGNED NOT NULL,
    paper_id        BIGINT UNSIGNED NOT NULL,
    formal_id       BIGINT UNSIGNED NOT NULL COMMENT '来源单篇正式图谱 ID',
    formal_revision INT UNSIGNED    NULL COMMENT '来源单篇正式图谱修订号',
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_project_graph_version_paper (version_id, paper_id),
    KEY idx_project_graph_version_paper_paper (paper_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱版本来源论文';

CREATE TABLE IF NOT EXISTS biz_project_graph_node (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    graph_id        BIGINT UNSIGNED NOT NULL,
    version_id      BIGINT UNSIGNED NOT NULL,
    project_id      BIGINT UNSIGNED NOT NULL,
    node_key        VARCHAR(64)     NOT NULL COMMENT '版本内稳定标识，用于对比与图库映射',
    name            VARCHAR(255)    NOT NULL,
    normalized_name VARCHAR(255)    NOT NULL,
    aliases         MEDIUMTEXT      NULL COMMENT 'JSON 数组',
    node_type       VARCHAR(64)     NOT NULL COMMENT '沿用单篇图谱受控知识类型',
    description     VARCHAR(1000)   NULL,
    confidence      DECIMAL(4, 3)   NULL,
    review_status   VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / REJECTED',
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_project_graph_node_version (version_id, deleted, node_type),
    KEY idx_project_graph_node_key (version_id, node_key),
    KEY idx_project_graph_node_name (version_id, normalized_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱节点';

CREATE TABLE IF NOT EXISTS biz_project_graph_node_source (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    node_id              BIGINT UNSIGNED NOT NULL,
    version_id           BIGINT UNSIGNED NOT NULL,
    paper_id             BIGINT UNSIGNED NOT NULL,
    source_formal_node_id BIGINT UNSIGNED NOT NULL,
    created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_project_graph_node_source_node (node_id),
    KEY idx_project_graph_node_source_paper (paper_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱节点来源';

CREATE TABLE IF NOT EXISTS biz_project_graph_relation (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    graph_id          BIGINT UNSIGNED NOT NULL,
    version_id        BIGINT UNSIGNED NOT NULL,
    project_id        BIGINT UNSIGNED NOT NULL,
    relation_key      VARCHAR(128)    NOT NULL COMMENT '版本内稳定标识',
    source_node_id    BIGINT UNSIGNED NOT NULL,
    target_node_id    BIGINT UNSIGNED NOT NULL,
    relation_type     VARCHAR(32)     NOT NULL COMMENT 'HIERARCHY 或受控六类语义关联',
    relation_category VARCHAR(16)     NOT NULL COMMENT 'STRUCTURE / SEMANTIC / CROSS_PAPER',
    source_type       VARCHAR(24)     NOT NULL DEFAULT 'INHERITED' COMMENT 'INHERITED / AI_CROSS_PAPER',
    confidence        DECIMAL(4, 3)   NULL,
    review_status     VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / REJECTED',
    description       VARCHAR(1000)   NULL,
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by        BIGINT UNSIGNED NULL,
    updated_by        BIGINT UNSIGNED NULL,
    version           INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted           BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_project_graph_relation_version (version_id, deleted, relation_type),
    KEY idx_project_graph_relation_key (version_id, relation_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱关系';

CREATE TABLE IF NOT EXISTS biz_project_graph_relation_source (
    id                       BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    relation_id              BIGINT UNSIGNED NOT NULL,
    version_id               BIGINT UNSIGNED NOT NULL,
    paper_id                 BIGINT UNSIGNED NOT NULL,
    source_formal_relation_id BIGINT UNSIGNED NULL,
    evidence_text            TEXT            NULL,
    evidence_nature          VARCHAR(16)     NULL COMMENT 'DIRECT / INFERRED',
    confidence               DECIMAL(4, 3)   NULL,
    created_at               DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_project_graph_relation_source_relation (relation_id),
    KEY idx_project_graph_relation_source_paper (paper_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱关系来源与证据';

CREATE TABLE IF NOT EXISTS biz_project_graph_merge_candidate (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    graph_id        BIGINT UNSIGNED NOT NULL,
    version_id      BIGINT UNSIGNED NOT NULL,
    source_node_id  BIGINT UNSIGNED NOT NULL,
    target_node_id  BIGINT UNSIGNED NOT NULL,
    similarity      DECIMAL(4, 3)   NULL,
    reason          VARCHAR(1000)   NULL,
    status          VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / ACCEPTED / REJECTED',
    reviewed_by     BIGINT UNSIGNED NULL,
    reviewed_at     DATETIME(3)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_project_graph_merge_version (version_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱实体合并候选';

CREATE TABLE IF NOT EXISTS biz_project_graph_update_suggestion (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    graph_id             BIGINT UNSIGNED NOT NULL,
    project_id           BIGINT UNSIGNED NOT NULL,
    based_version_id     BIGINT UNSIGNED NOT NULL,
    new_paper_ids        MEDIUMTEXT      NOT NULL COMMENT 'JSON 数组',
    matched_entity_count INT             NOT NULL DEFAULT 0,
    new_entity_count     INT             NOT NULL DEFAULT 0,
    new_relation_count   INT             NOT NULL DEFAULT 0,
    status               VARCHAR(24)     NOT NULL DEFAULT 'UPDATE_AVAILABLE'
        COMMENT 'UPDATE_AVAILABLE / DISMISSED',
    created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_project_graph_suggestion_project (project_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目图谱新增论文更新建议';
