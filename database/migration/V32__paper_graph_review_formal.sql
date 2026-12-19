-- ---------------------------------------------------------------------------
-- 阶段 4：审核与正式图谱保护
-- 1. 草稿表增量补充人工编辑与整图审核字段，不改变既有 AI 草稿数据语义。
-- 2. 新建正式图谱表（formal / formal_node / formal_relation / formal_evidence），
--    与 AI 草稿表、旧多图谱表完全隔离；正式图谱只由整图审核或正式图谱编辑产生。
-- 3. 新建修改记录表：记录草稿编辑、整图审核通过、正式图谱自动保存的操作人、
--    时间、变更摘要与必要的变更前后快照，支持追溯误操作。
-- 4. 所有变更均为增量建表/加列，不删除旧表、不清理旧数据。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_paper_graph_draft
    ADD COLUMN edited_by_user      TINYINT NOT NULL DEFAULT 0
        COMMENT '是否经用户人工编辑：0=否 / 1=是' AFTER validation_json,
    ADD COLUMN approved_formal_id  BIGINT UNSIGNED NULL
        COMMENT '整图审核通过后生成的正式图谱 ID' AFTER edited_by_user,
    ADD COLUMN approved_at         DATETIME(3) NULL
        COMMENT '整图审核通过时间' AFTER approved_formal_id,
    ADD COLUMN approved_by         BIGINT UNSIGNED NULL
        COMMENT '整图审核通过操作人' AFTER approved_at;

ALTER TABLE biz_paper_graph_evidence
    ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) AFTER created_at,
    ADD COLUMN updated_by BIGINT UNSIGNED NULL AFTER updated_at,
    ADD COLUMN version    INT UNSIGNED NOT NULL DEFAULT 0 AFTER updated_by;

CREATE TABLE IF NOT EXISTS biz_paper_graph_formal (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
    approved_draft_id  BIGINT UNSIGNED NULL COMMENT '最近一次整图审核来源草稿 ID',
    revision           INT UNSIGNED NOT NULL DEFAULT 1 COMMENT '整图审核修订号，每次审核通过递增',
    status             VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE',
    approved_by        BIGINT UNSIGNED NULL,
    approved_at        DATETIME(3)  NULL,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_paper_graph_formal (project_id, paper_id, deleted),
    KEY idx_paper_graph_formal_paper (paper_id, deleted, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文正式知识图谱';

CREATE TABLE IF NOT EXISTS biz_paper_graph_formal_node (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    formal_id          BIGINT UNSIGNED NOT NULL,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
    origin_node_id     BIGINT UNSIGNED NULL COMMENT '来源草稿节点 ID（仅追溯，不参与业务关联）',
    parent_id          BIGINT UNSIGNED NULL,
    board              VARCHAR(32)  NULL COMMENT 'BACKGROUND / METHOD / EXPERIMENT / LIMITATION；中心论文节点为空',
    knowledge_type     VARCHAR(32)  NOT NULL COMMENT '受控知识类型：PAPER / BOARD / 板块内知识类型',
    title              VARCHAR(255) NOT NULL,
    summary            VARCHAR(1000) NULL,
    content            MEDIUMTEXT   NULL,
    claim_nature       VARCHAR(32)  NOT NULL DEFAULT 'AUTHOR_EXPLICIT' COMMENT 'AUTHOR_EXPLICIT=作者明确陈述 / AI_ANALYSIS=AI 分析',
    method_nature      VARCHAR(32)  NULL COMMENT 'ORIGINAL / IMPROVED / ADOPTED / REFERENCED（方法类节点）',
    attributes_json    JSON         NULL COMMENT '按知识类型保存差异化内部结构（模型组成/流程、算法步骤、实验记录等）',
    confidence         DECIMAL(4, 3) NULL,
    needs_confirmation TINYINT      NOT NULL DEFAULT 0,
    sort_order         INT          NOT NULL DEFAULT 0,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_formal_node_formal (formal_id, deleted, board, sort_order),
    KEY idx_paper_graph_formal_node_parent (parent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文正式图谱节点';

CREATE TABLE IF NOT EXISTS biz_paper_graph_formal_relation (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    formal_id          BIGINT UNSIGNED NOT NULL,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
    origin_relation_id BIGINT UNSIGNED NULL COMMENT '来源草稿关系 ID（仅追溯）',
    source_node_id     BIGINT UNSIGNED NOT NULL,
    target_node_id     BIGINT UNSIGNED NOT NULL,
    relation_kind      VARCHAR(16)  NOT NULL COMMENT 'HIERARCHY=层级归属 / SEMANTIC=重要语义关联',
    relation_type      VARCHAR(32)  NOT NULL COMMENT 'HIERARCHY 或受控六类语义关联',
    label              VARCHAR(64)  NULL,
    description        VARCHAR(1000) NULL,
    evidence_nature    VARCHAR(16)  NULL COMMENT 'DIRECT=直接证据 / INFERRED=推理证据',
    confidence         DECIMAL(4, 3) NULL,
    needs_confirmation TINYINT      NOT NULL DEFAULT 0,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_formal_relation_formal (formal_id, deleted, relation_kind),
    KEY idx_paper_graph_formal_relation_source (source_node_id),
    KEY idx_paper_graph_formal_relation_target (target_node_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文正式图谱关系';

CREATE TABLE IF NOT EXISTS biz_paper_graph_formal_evidence (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    formal_id          BIGINT UNSIGNED NOT NULL,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
    origin_evidence_id BIGINT UNSIGNED NULL COMMENT '来源草稿证据 ID（仅追溯）',
    node_id            BIGINT UNSIGNED NULL COMMENT '节点证据时非空（正式图谱节点 ID）',
    relation_id        BIGINT UNSIGNED NULL COMMENT '关系证据时非空（正式图谱关系 ID）',
    evidence_nature    VARCHAR(16)  NOT NULL COMMENT 'DIRECT=直接证据 / INFERRED=推理证据',
    source_kind        VARCHAR(16)  NOT NULL DEFAULT 'PARAGRAPH' COMMENT 'PARAGRAPH / FIGURE / TABLE / FORMULA',
    chunk_id           BIGINT UNSIGNED NULL COMMENT '证据原文命中的分块 ID',
    page_number        INT          NULL COMMENT '证据物理页码',
    section            VARCHAR(255) NULL COMMENT '证据所在章节',
    evidence_text      TEXT         NULL COMMENT '原文连续片段',
    reasoning          TEXT         NULL COMMENT '推理证据的推理依据',
    evidence_level     VARCHAR(16)  NULL COMMENT 'SUPPORTED=有证据支持 / TO_VERIFY=待进一步验证（AI 分析局限）',
    needs_confirmation TINYINT      NOT NULL DEFAULT 0,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_formal_evidence_formal (formal_id, deleted),
    KEY idx_paper_graph_formal_evidence_node (node_id),
    KEY idx_paper_graph_formal_evidence_relation (relation_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文正式图谱证据';

CREATE TABLE IF NOT EXISTS biz_paper_graph_change_log (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id    BIGINT UNSIGNED NOT NULL,
    paper_id      BIGINT UNSIGNED NOT NULL,
    draft_id      BIGINT UNSIGNED NULL COMMENT '草稿编辑或审核来源草稿 ID',
    formal_id     BIGINT UNSIGNED NULL COMMENT '正式图谱 ID（审核通过或正式图谱编辑时非空）',
    target_scope  VARCHAR(16)  NOT NULL COMMENT 'DRAFT=草稿 / FORMAL=正式图谱',
    target_type   VARCHAR(16)  NOT NULL COMMENT 'GRAPH / NODE / RELATION / EVIDENCE',
    target_id     BIGINT UNSIGNED NULL,
    action        VARCHAR(32)  NOT NULL COMMENT 'CREATE / UPDATE / DELETE / APPROVE',
    summary       VARCHAR(500) NULL,
    before_json   MEDIUMTEXT   NULL COMMENT '变更前快照或差异',
    after_json    MEDIUMTEXT   NULL COMMENT '变更后快照或差异',
    actor_id      BIGINT UNSIGNED NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_change_paper (project_id, paper_id, id),
    KEY idx_paper_graph_change_formal (formal_id, id),
    KEY idx_paper_graph_change_draft (draft_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文图谱修改记录';
