-- ---------------------------------------------------------------------------
-- 多篇论文科研闭环 · 第 2 步：关联论文基础研究信息自动提取与归档
-- 1. 新建 biz_paper_basic_extraction：记录每篇项目论文最近一次基础提取的版本、状态（含摘要缺失标记、
--    失败原因）、模型快照与任务来源；同一论文允许保留多个版本。
-- 2. 新建 biz_paper_basic_extraction_item：逐项保存提取内容、原文证据、PDF 页码、来源性质
--    （作者陈述 / 模型归纳）与提取状态（EXTRACTED / MISSING / UNCONFIRMED）。
-- 3. 扩展 biz_reference_paper：记录候选论文纳入后的基础提取状态、失败原因与提取结果 ID，
--    便于在候选列表中展示下载失败 / 解析失败 / 提取失败等状态。仅增量变更，不删除历史数据。
-- ---------------------------------------------------------------------------

CREATE TABLE biz_paper_basic_extraction (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    project_id BIGINT UNSIGNED NOT NULL COMMENT '项目 ID',
    paper_id BIGINT UNSIGNED NOT NULL COMMENT '文献 ID（biz_paper.id）',
    core_paper_id BIGINT UNSIGNED NULL COMMENT '触发纳入的核心论文 ID（biz_paper.id）',
    source_reference_id BIGINT UNSIGNED NULL COMMENT '来源候选记录 ID（biz_reference_paper.id）',
    extraction_version INT NOT NULL DEFAULT 1 COMMENT '同一论文的提取版本，递增保留历史',
    status VARCHAR(16) NOT NULL COMMENT '提取状态：COMPLETED / PARTIAL / FAILED',
    abstract_missing TINYINT NOT NULL DEFAULT 0 COMMENT '摘要是否缺失：0 否 1 是（缺失时基于全文提取）',
    error_message VARCHAR(1000) NULL COMMENT '失败原因',
    model_name VARCHAR(128) NULL COMMENT '提取使用的模型名称',
    model_profile_id BIGINT UNSIGNED NULL COMMENT '模型档案 ID，NULL=平台默认',
    task_id BIGINT UNSIGNED NULL COMMENT '来源异步任务 ID（biz_task.id）',
    extracted_at DATETIME(3) NULL COMMENT '提取完成时间',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by BIGINT UNSIGNED NULL,
    updated_by BIGINT UNSIGNED NULL,
    deleted BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_basic_extraction_paper (project_id, paper_id, deleted, id),
    KEY idx_basic_extraction_core (project_id, core_paper_id, deleted),
    KEY idx_basic_extraction_task (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '关联论文基础研究信息提取';

CREATE TABLE biz_paper_basic_extraction_item (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    extraction_id BIGINT UNSIGNED NOT NULL COMMENT '所属提取记录 ID',
    project_id BIGINT UNSIGNED NOT NULL COMMENT '项目 ID',
    paper_id BIGINT UNSIGNED NOT NULL COMMENT '文献 ID',
    field_key VARCHAR(64) NOT NULL COMMENT '字段键：RESEARCH_PROBLEM / CORE_METHOD / MODELS_ALGORITHMS / EXPERIMENT_DESIGN / DATASET / METRICS / RESULTS / CONCLUSION / LIMITATIONS',
    field_label VARCHAR(128) NOT NULL COMMENT '字段中文名称',
    content TEXT NULL COMMENT '提取结果内容；论文未提及时为“论文未提及”',
    evidence_text TEXT NULL COMMENT '原文证据片段',
    page_number INT NULL COMMENT 'PDF 物理页码（1 起），无法定位时为 NULL',
    source_kind VARCHAR(32) NOT NULL DEFAULT 'MODEL_INFERENCE' COMMENT '来源性质：AUTHOR_STATEMENT / MODEL_INFERENCE / NONE',
    extraction_status VARCHAR(32) NOT NULL DEFAULT 'UNCONFIRMED' COMMENT '提取状态：EXTRACTED / MISSING / UNCONFIRMED',
    reason VARCHAR(500) NULL COMMENT '状态说明（如证据不足、页码越界、模型归纳等）',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_basic_extraction_item_extraction (extraction_id, deleted, sort_order),
    KEY idx_basic_extraction_item_paper (project_id, paper_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '关联论文基础研究信息提取明细';

ALTER TABLE biz_reference_paper
    ADD COLUMN basic_extraction_status VARCHAR(32) NULL
        COMMENT '纳入后的基础提取状态：PENDING / PROCESSING / COMPLETED / PARTIAL / FAILED / DOWNLOAD_FAILED / PARSE_FAILED'
        AFTER included_at,
    ADD COLUMN basic_extraction_error VARCHAR(1000) NULL
        COMMENT '基础提取失败或未完成原因' AFTER basic_extraction_status,
    ADD COLUMN basic_extraction_id BIGINT UNSIGNED NULL
        COMMENT '关联的基础提取记录 ID（biz_paper_basic_extraction.id）' AFTER basic_extraction_error,
    ADD KEY idx_reference_basic_extraction (project_id, included_status, deleted);
