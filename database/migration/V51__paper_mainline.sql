-- ---------------------------------------------------------------------------
-- 单篇论文研究主线流程图（固定五阶段 + AI 动态扩展）
-- 1. 研究主线独立保存，拥有自己的生成状态、版本与来源图谱版本，不修改层级图谱及其证据。
-- 2. 节点引用现有正式图谱节点（origin_formal_node_id）作为来源，证据引用现有正式图谱证据
--    （formal_evidence_id）；仅缺失阶段补充原文分析时才保存补充证据自身摘录，并标记待确认。
-- 3. 修改记录复用 biz_paper_graph_change_log，仅新增可空 mainline_id 列。
-- 4. 全部为增量建表/加列，不修改、不删除既有表与数据。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_paper_graph_mainline (
    id                        BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id                BIGINT UNSIGNED NOT NULL,
    paper_id                  BIGINT UNSIGNED NOT NULL,
    version_no                INT UNSIGNED NOT NULL DEFAULT 1 COMMENT '研究主线版本号，每次重新生成递增',
    status                    VARCHAR(16)  NOT NULL DEFAULT 'GENERATING' COMMENT 'GENERATING / READY / FAILED / ARCHIVED',
    source_formal_id          BIGINT UNSIGNED NULL COMMENT '生成时依据的正式图谱 ID',
    source_formal_revision    INT UNSIGNED NULL COMMENT '生成时依据的正式图谱修订号',
    source_formal_updated_at  DATETIME(3) NULL COMMENT '生成时依据的正式图谱更新时间',
    task_id                   BIGINT UNSIGNED NULL COMMENT '生成该版本的 PAPER_MAINLINE 任务 ID',
    model_name                VARCHAR(128) NULL,
    model_profile_id          BIGINT UNSIGNED NULL,
    validation_json           MEDIUMTEXT   NULL COMMENT '结构校验与补充分析报告',
    error_message             VARCHAR(500) NULL,
    edited_by_user            TINYINT      NOT NULL DEFAULT 0 COMMENT '是否经用户手动编辑',
    created_at                DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by                BIGINT UNSIGNED NULL,
    updated_by                BIGINT UNSIGNED NULL,
    version                   INT UNSIGNED NOT NULL DEFAULT 0,
    deleted                   BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_mainline_paper (project_id, paper_id, deleted, version_no),
    KEY idx_paper_mainline_task (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文研究主线（版本）';

CREATE TABLE IF NOT EXISTS biz_paper_graph_mainline_node (
    id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    mainline_id            BIGINT UNSIGNED NOT NULL,
    project_id             BIGINT UNSIGNED NOT NULL,
    paper_id               BIGINT UNSIGNED NOT NULL,
    stage                  VARCHAR(32)  NOT NULL COMMENT 'PROBLEM / METHOD / EXPERIMENT_DESIGN / RESULT / CONCLUSION',
    title                  VARCHAR(255) NOT NULL,
    summary                VARCHAR(1000) NULL COMMENT 'AI 整理的内容说明',
    content                TEXT         NULL COMMENT '节点展开说明',
    method_mark            VARCHAR(32)  NULL COMMENT 'EXISTING=已有方法 / IMPROVED=本文改进 / INNOVATIVE=本文创新 / COMBINED=组合应用 / UNCONFIRMED=证据不足待确认；非方法节点为空',
    method_mark_reason     VARCHAR(1000) NULL COMMENT '方法标记依据说明',
    origin_formal_node_id  BIGINT UNSIGNED NULL COMMENT '来源正式图谱节点 ID（仅追溯，不复制知识库）',
    needs_confirmation     TINYINT      NOT NULL DEFAULT 0,
    sort_order             INT          NOT NULL DEFAULT 0,
    created_at             DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at             DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by             BIGINT UNSIGNED NULL,
    updated_by             BIGINT UNSIGNED NULL,
    version                INT UNSIGNED NOT NULL DEFAULT 0,
    deleted                BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_mainline_node (mainline_id, deleted, stage, sort_order),
    KEY idx_paper_mainline_node_origin (origin_formal_node_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文研究主线节点';

CREATE TABLE IF NOT EXISTS biz_paper_graph_mainline_edge (
    id                        BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    mainline_id               BIGINT UNSIGNED NOT NULL,
    project_id                BIGINT UNSIGNED NOT NULL,
    paper_id                  BIGINT UNSIGNED NOT NULL,
    source_node_id            BIGINT UNSIGNED NOT NULL,
    target_node_id            BIGINT UNSIGNED NOT NULL,
    edge_type                 VARCHAR(16)  NOT NULL DEFAULT 'FLOW' COMMENT 'FLOW=流程连接 / BRANCH=分支 / MERGE=汇合 / VERIFY=实验结果与方法或模块关联',
    label                     VARCHAR(64)  NULL,
    description               VARCHAR(1000) NULL,
    origin_formal_relation_id BIGINT UNSIGNED NULL COMMENT '来源正式图谱语义关联 ID（仅追溯）',
    needs_confirmation        TINYINT      NOT NULL DEFAULT 0,
    sort_order                INT          NOT NULL DEFAULT 0,
    created_at                DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by                BIGINT UNSIGNED NULL,
    updated_by                BIGINT UNSIGNED NULL,
    version                   INT UNSIGNED NOT NULL DEFAULT 0,
    deleted                   BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_mainline_edge (mainline_id, deleted, edge_type),
    KEY idx_paper_mainline_edge_source (source_node_id),
    KEY idx_paper_mainline_edge_target (target_node_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文研究主线流程连接';

CREATE TABLE IF NOT EXISTS biz_paper_graph_mainline_evidence (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    mainline_id         BIGINT UNSIGNED NOT NULL,
    project_id          BIGINT UNSIGNED NOT NULL,
    paper_id            BIGINT UNSIGNED NOT NULL,
    node_id             BIGINT UNSIGNED NULL COMMENT '节点证据时非空',
    edge_id             BIGINT UNSIGNED NULL COMMENT '连接证据时非空',
    formal_evidence_id  BIGINT UNSIGNED NULL COMMENT '引用现有正式图谱证据 ID；原文补充证据为空',
    evidence_nature     VARCHAR(16)  NOT NULL DEFAULT 'DIRECT' COMMENT 'DIRECT / INFERRED',
    source_kind         VARCHAR(16)  NOT NULL DEFAULT 'PARAGRAPH' COMMENT 'PARAGRAPH / FIGURE / TABLE / FORMULA',
    chunk_id            BIGINT UNSIGNED NULL,
    page_number         INT          NULL COMMENT '仅为命中真实页面/分块时的物理页码，未命中为空',
    section             VARCHAR(255) NULL,
    evidence_text       TEXT         NULL,
    reasoning           TEXT         NULL,
    evidence_level      VARCHAR(16)  NULL,
    needs_confirmation  TINYINT      NOT NULL DEFAULT 0,
    created_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted             BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_mainline_evidence (mainline_id, deleted),
    KEY idx_paper_mainline_evidence_node (node_id),
    KEY idx_paper_mainline_evidence_edge (edge_id),
    KEY idx_paper_mainline_evidence_formal (formal_evidence_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文研究主线证据引用';

ALTER TABLE biz_paper_graph_change_log
    ADD COLUMN mainline_id BIGINT UNSIGNED NULL COMMENT '研究主线 ID（研究主线编辑或重新生成时非空）' AFTER formal_id,
    ADD KEY idx_paper_graph_change_mainline (mainline_id, id);
