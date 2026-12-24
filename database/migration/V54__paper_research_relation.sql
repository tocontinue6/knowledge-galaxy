-- ---------------------------------------------------------------------------
-- 多篇论文科研闭环 · 第 3 步：核心论文 ↔ 已纳入关联论文的重要研究关系分析
-- 1. 新建 biz_paper_relation_analysis：保存每对（核心论文, 关联论文）的分析版本、状态、摘要、
--    输入指纹、依据的研究主线与基础提取版本、模型与任务信息，以及“可能过期”状态。
-- 2. 新建 biz_paper_research_relation：保存具体研究关系类型（6 类正向关系）、双方对应对象、
--    关系说明、双方原文证据与页码、置信度、证据状态、用户确认状态。
-- 3. 仅分析当前核心论文与所选关联论文，不自动做关联论文之间的两两分析；仅增量新增表，不修改旧表数据。
-- ---------------------------------------------------------------------------

CREATE TABLE biz_paper_relation_analysis (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    project_id BIGINT UNSIGNED NOT NULL COMMENT '项目 ID',
    core_paper_id BIGINT UNSIGNED NOT NULL COMMENT '核心论文 ID（biz_paper.id）',
    related_paper_id BIGINT UNSIGNED NOT NULL COMMENT '关联论文 ID（biz_paper.id）',
    source_reference_id BIGINT UNSIGNED NULL COMMENT '来源候选记录 ID（biz_reference_paper.id）',
    relation_version INT NOT NULL DEFAULT 1 COMMENT '同一论文对的分析版本，递增保留历史',
    status VARCHAR(24) NOT NULL COMMENT '分析状态：RELATION_FOUND / NO_RELATION / UNCERTAIN / FAILED',
    summary VARCHAR(2000) NULL COMMENT '总体关系结论或无法判断说明',
    error_message VARCHAR(1000) NULL COMMENT '分析失败原因',
    input_fingerprint VARCHAR(64) NULL COMMENT '分析时输入指纹（研究主线 / 基础提取 / 论文元数据）',
    core_mainline_id BIGINT UNSIGNED NULL COMMENT '分析时核心论文最新研究主线 ID',
    core_mainline_version INT NULL COMMENT '分析时核心论文研究主线版本号',
    core_basic_extraction_id BIGINT UNSIGNED NULL COMMENT '分析时核心论文基础提取记录 ID（可空）',
    related_basic_extraction_id BIGINT UNSIGNED NULL COMMENT '分析时关联论文基础提取记录 ID',
    model_name VARCHAR(128) NULL COMMENT '分析使用的模型名称',
    model_profile_id BIGINT UNSIGNED NULL COMMENT '模型档案 ID，NULL=平台默认',
    task_id BIGINT UNSIGNED NULL COMMENT '来源异步任务 ID',
    analyzed_at DATETIME(3) NULL COMMENT '分析完成时间',
    stale TINYINT NOT NULL DEFAULT 0 COMMENT '是否可能过期：0 否 1 是（输入变化后不静默覆盖旧结果）',
    stale_reason VARCHAR(500) NULL COMMENT '可能过期原因',
    stale_at DATETIME(3) NULL COMMENT '标记可能过期的时间',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by BIGINT UNSIGNED NULL,
    updated_by BIGINT UNSIGNED NULL,
    deleted BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_relation_analysis_pair (project_id, core_paper_id, related_paper_id, deleted, relation_version),
    KEY idx_relation_analysis_core (project_id, core_paper_id, deleted, id),
    KEY idx_relation_analysis_related (project_id, related_paper_id, deleted, id),
    KEY idx_relation_analysis_task (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '核心论文与关联论文重要研究关系分析';

CREATE TABLE biz_paper_research_relation (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    analysis_id BIGINT UNSIGNED NOT NULL COMMENT '所属分析记录 ID',
    project_id BIGINT UNSIGNED NOT NULL COMMENT '项目 ID',
    core_paper_id BIGINT UNSIGNED NOT NULL COMMENT '核心论文 ID',
    related_paper_id BIGINT UNSIGNED NOT NULL COMMENT '关联论文 ID',
    relation_type VARCHAR(40) NOT NULL COMMENT '关系类型：INHERIT / IMPROVE / COMBINE / REPLACE / APPLICATION_EXTENSION / PROBLEM_EXTENSION',
    relation_label VARCHAR(64) NOT NULL COMMENT '关系类型中文名称',
    core_object VARCHAR(500) NULL COMMENT '核心论文侧关联的研究问题、方法或技术模块',
    related_object VARCHAR(500) NULL COMMENT '关联论文侧关联的研究问题、方法或技术模块',
    explanation TEXT NULL COMMENT '关系说明（区分方法变化、作者声称改进、实验验证改善）',
    core_evidence TEXT NULL COMMENT '核心论文侧原文证据',
    core_page INT NULL COMMENT '核心论文证据 PDF 物理页码（1 起）',
    related_evidence TEXT NULL COMMENT '关联论文侧原文证据',
    related_page INT NULL COMMENT '关联论文证据 PDF 物理页码（1 起）',
    confidence VARCHAR(16) NOT NULL DEFAULT 'LOW' COMMENT '置信度：HIGH / MEDIUM / LOW',
    evidence_status VARCHAR(24) NOT NULL DEFAULT 'INSUFFICIENT' COMMENT '证据状态：SUPPORTED / INSUFFICIENT',
    confirm_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT '用户确认状态：PENDING / CONFIRMED / REJECTED',
    confirmed_by BIGINT UNSIGNED NULL,
    confirmed_at DATETIME(3) NULL,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_research_relation_analysis (analysis_id, deleted, sort_order),
    KEY idx_research_relation_pair (project_id, core_paper_id, related_paper_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '核心论文与关联论文重要研究关系明细';
