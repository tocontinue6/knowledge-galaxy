-- ---------------------------------------------------------------------------
-- 阶段 3：单篇论文知识图谱 AI 解析链路
-- 1. 新建独立的单篇论文图谱草稿数据模型，与旧多图谱表（biz_knowledge_item /
--    biz_knowledge_relation 等）隔离，避免新旧语义混用。
-- 2. AI 草稿与人工/正式内容分离：草稿表只保存 AI 解析产物，不修改任何既有表与旧数据。
-- 3. 结构固定为：草稿（含全文理解快照/阶段快照）→ 节点（中心论文/四大板块/具体知识）
--    → 关系（层级归属 + 受控六类语义关联）→ 证据（直接/推理、段落/图/表/公式、页码/章节/块）。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_paper_graph_draft (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
    task_id            BIGINT UNSIGNED NULL COMMENT '创建该草稿的 PAPER_GRAPH 任务 ID',
    status             VARCHAR(32)  NOT NULL DEFAULT 'GENERATING' COMMENT 'GENERATING / DRAFT / FAILED',
    current_stage      VARCHAR(32)  NULL COMMENT '最后完成阶段：UNDERSTAND / EXTRACT / ASSEMBLE / RELATE / VALIDATE / COMPLETED',
    model_name         VARCHAR(128) NULL,
    model_profile_id   BIGINT UNSIGNED NULL,
    understanding_json MEDIUMTEXT   NULL COMMENT '全文理解与整体研究逻辑快照（含图表/公式线索）',
    work_json          MEDIUMTEXT   NULL COMMENT '分阶段中间产物，失败重试时从最后完成阶段继续',
    validation_json    MEDIUMTEXT   NULL COMMENT '证据/结构校验报告',
    error_message      VARCHAR(500) NULL,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_draft_paper (project_id, paper_id, deleted, id),
    KEY idx_paper_graph_draft_task (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文知识图谱 AI 草稿';

CREATE TABLE IF NOT EXISTS biz_paper_graph_node (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    draft_id           BIGINT UNSIGNED NOT NULL,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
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
    needs_confirmation TINYINT      NOT NULL DEFAULT 0 COMMENT '待确认节点：证据不足、字段缺失或模型校验标记',
    sort_order         INT          NOT NULL DEFAULT 0,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_node_draft (draft_id, deleted, board, sort_order),
    KEY idx_paper_graph_node_parent (parent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文图谱草稿节点';

CREATE TABLE IF NOT EXISTS biz_paper_graph_relation (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    draft_id           BIGINT UNSIGNED NOT NULL,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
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
    KEY idx_paper_graph_relation_draft (draft_id, deleted, relation_kind),
    KEY idx_paper_graph_relation_source (source_node_id),
    KEY idx_paper_graph_relation_target (target_node_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文图谱草稿关系';

CREATE TABLE IF NOT EXISTS biz_paper_graph_evidence (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    draft_id           BIGINT UNSIGNED NOT NULL,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NOT NULL,
    node_id            BIGINT UNSIGNED NULL COMMENT '节点证据时非空',
    relation_id        BIGINT UNSIGNED NULL COMMENT '关系证据时非空',
    evidence_nature    VARCHAR(16)  NOT NULL COMMENT 'DIRECT=直接证据 / INFERRED=推理证据',
    source_kind        VARCHAR(16)  NOT NULL DEFAULT 'PARAGRAPH' COMMENT 'PARAGRAPH / FIGURE / TABLE / FORMULA',
    chunk_id           BIGINT UNSIGNED NULL COMMENT '证据原文命中的分块 ID（校验后写入）',
    page_number        INT          NULL COMMENT '证据物理页码（以命中分块/页面为准）',
    section            VARCHAR(255) NULL COMMENT '证据所在章节',
    evidence_text      TEXT         NULL COMMENT '原文连续片段',
    reasoning          TEXT         NULL COMMENT '推理证据的推理依据',
    evidence_level     VARCHAR(16)  NULL COMMENT 'SUPPORTED=有证据支持 / TO_VERIFY=待进一步验证（AI 分析局限）',
    needs_confirmation TINYINT      NOT NULL DEFAULT 0 COMMENT '证据未能在原文命中或需人工确认',
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_graph_evidence_draft (draft_id, deleted),
    KEY idx_paper_graph_evidence_node (node_id),
    KEY idx_paper_graph_evidence_relation (relation_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '单篇论文图谱草稿证据';
