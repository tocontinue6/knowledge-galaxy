-- ---------------------------------------------------------------------------
-- 跨论文知识关联与联合阅读（《跨论文知识关联与联合阅读功能_执行步骤_V1.0》阶段三）
-- 1. 新建共同知识实体表：同一具体实体或共同知识体系（体系节点是系统组织节点）。
-- 2. 新建原始节点映射表：保留原始论文与正式图谱节点 ID，仅记录映射关系与匹配依据；
--    同一原始节点不因重复任务产生重复映射（唯一键含 deleted）。
-- 3. 新建跨论文关联任务表：记录任务状态、处理范围、成功/失败数量与时间，支持重试。
-- 4. 全部为新增表，不修改既有单篇图谱表与论文/证据数据，不重建或合并原有图谱。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_cross_paper_entity (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id         BIGINT UNSIGNED NOT NULL,
    canonical_name     VARCHAR(255) NOT NULL COMMENT '规范名称',
    canonical_key      VARCHAR(255) NOT NULL COMMENT '规范化检索键（小写去符号），用于去重与别名召回',
    knowledge_category VARCHAR(16)  NOT NULL COMMENT 'METHOD=研究方法 / THEORY=理论与核心概念',
    knowledge_type     VARCHAR(32)  NOT NULL COMMENT '原始受控知识类型',
    definition         TEXT         NULL COMMENT '简要定义（来自原始节点摘要/内容，不编造）',
    entity_level       VARCHAR(16)  NOT NULL DEFAULT 'SPECIFIC' COMMENT 'SPECIFIC=具体实体 / FAMILY=共同知识体系',
    aliases_json       JSON         NULL COMMENT '别名与缩写列表',
    parent_entity_id   BIGINT UNSIGNED NULL COMMENT '上位体系实体 ID（仅 SPECIFIC 指向 FAMILY）',
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cross_paper_entity_key (project_id, entity_level, canonical_key, deleted),
    KEY idx_cross_paper_entity_parent (parent_entity_id, deleted),
    KEY idx_cross_paper_entity_project (project_id, knowledge_category, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '跨论文共同知识实体与知识体系';

CREATE TABLE IF NOT EXISTS biz_cross_paper_mapping (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id         BIGINT UNSIGNED NOT NULL,
    entity_id          BIGINT UNSIGNED NOT NULL COMMENT '映射到的共同知识实体 ID',
    paper_id           BIGINT UNSIGNED NOT NULL COMMENT '原始节点所属论文',
    formal_id          BIGINT UNSIGNED NOT NULL COMMENT '原始节点所属单篇正式图谱 ID',
    node_id            BIGINT UNSIGNED NOT NULL COMMENT '原始正式图谱节点 ID（不修改原始节点）',
    node_title         VARCHAR(255) NOT NULL COMMENT '映射时原始节点标题快照，用于识别正式图谱编辑后是否需要增量重算',
    node_type          VARCHAR(32)  NOT NULL COMMENT '映射时原始节点知识类型快照',
    match_type         VARCHAR(24)  NOT NULL COMMENT 'SAME_ENTITY=同一实体 / FAMILY_MEMBER=同体系成员 / VERSION_VARIANT=版本变体',
    confidence         DECIMAL(4, 3) NOT NULL DEFAULT 0.800 COMMENT '实体匹配可信度（非展示相关度）',
    match_reason       VARCHAR(1000) NULL COMMENT '匹配依据（AI 语境判定或规则校验说明）',
    evidence_reference JSON         NULL COMMENT '匹配依据引用的原始证据摘要（证据 ID/页码/片段）',
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cross_paper_mapping_node (project_id, paper_id, node_id, deleted),
    KEY idx_cross_paper_mapping_entity (entity_id, deleted),
    KEY idx_cross_paper_mapping_paper (project_id, paper_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '原始图谱节点到共同知识实体的映射';

CREATE TABLE IF NOT EXISTS biz_cross_paper_task (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id         BIGINT UNSIGNED NOT NULL,
    paper_id           BIGINT UNSIGNED NULL COMMENT '增量任务限定论文；NULL 表示处理项目内全部未映射节点',
    task_id            BIGINT UNSIGNED NULL COMMENT '对应 biz_task 任务 ID',
    scope              VARCHAR(16)  NOT NULL DEFAULT 'PAPER' COMMENT 'PAPER=增量论文 / PROJECT=项目范围',
    status             VARCHAR(32)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RUNNING / SUCCESS / FAILED',
    processed_count    INT          NOT NULL DEFAULT 0 COMMENT '本次处理的原始节点数',
    matched_count      INT          NOT NULL DEFAULT 0 COMMENT '本次建立的映射数（含新实体）',
    failed_count       INT          NOT NULL DEFAULT 0 COMMENT '处理失败的节点数',
    error_message      VARCHAR(500) NULL,
    started_at         DATETIME(3)  NULL,
    finished_at        DATETIME(3)  NULL,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT UNSIGNED NULL,
    updated_by         BIGINT UNSIGNED NULL,
    version            INT UNSIGNED NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_cross_paper_task_project (project_id, status, deleted),
    KEY idx_cross_paper_task_paper (project_id, paper_id, deleted),
    KEY idx_cross_paper_task_biz (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '跨论文知识关联任务';
