-- ---------------------------------------------------------------------------
-- 多篇论文科研闭环 · 第 1 步：围绕核心论文的候选推荐与确认纳入
-- 1. 扩展 biz_reference_paper 统一承载「向前追溯（文献参考文献）」与「向后追踪（后续被引文献）」
--    候选记录，不新建重复候选表，不修改已执行脚本，不删除历史数据。
-- 2. 新增来源方向 source_type、程序初筛字段 year_priority、AI 精筛字段（内容相关性 / 方法相关性 /
--    相关性类型 / 理由 / 置信度 / 快照）、确认纳入字段（included_status / included_paper_id / included_at）。
-- 3. 向后追踪候选没有 GROBID 参考文献序号，reference_index 改为允许 NULL；
--    既有唯一索引 (project_id, core_paper_id, reference_index, deleted) 在 reference_index 为 NULL 时
--    不产生冲突，向后追踪候选由应用层按 DOI / 标题去重。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_reference_paper
    MODIFY COLUMN reference_index INT NULL COMMENT 'GROBID 提取顺序（从 1 开始；向后追踪候选为空）',
    ADD COLUMN source_type VARCHAR(16) NOT NULL DEFAULT 'REFERENCE'
        COMMENT '候选来源方向：REFERENCE / CITING / MANUAL' AFTER core_paper_id,
    ADD COLUMN content_relevance DECIMAL(5, 2) NULL
        COMMENT 'AI 精筛：研究内容相关性（0-100）' AFTER importance_score,
    ADD COLUMN method_relevance DECIMAL(5, 2) NULL
        COMMENT 'AI 精筛：研究方法相关性（0-100）' AFTER content_relevance,
    ADD COLUMN relevance_type VARCHAR(16) NULL
        COMMENT '相关性类型：CONTENT / METHOD / BOTH / GENERAL' AFTER method_relevance,
    ADD COLUMN year_priority VARCHAR(16) NULL
        COMMENT '程序初筛年份优先级：RECENT_3Y / RECENT_5Y / OLDER / UNKNOWN' AFTER relevance_type,
    ADD COLUMN screening_reason VARCHAR(2000) NULL
        COMMENT 'AI 精筛推荐理由（内容相关与方法相关综合说明）' AFTER recommendation_confidence,
    ADD COLUMN screening_confidence VARCHAR(16) NULL
        COMMENT 'AI 精筛置信度：HIGH / MEDIUM / LOW' AFTER screening_reason,
    ADD COLUMN screening_snapshot JSON NULL
        COMMENT 'AI 精筛快照（模型、任务、两类相关性、内容/方法理由、年份价值）' AFTER screening_confidence,
    ADD COLUMN included_status VARCHAR(16) NOT NULL DEFAULT 'NOT_INCLUDED'
        COMMENT '确认纳入状态：NOT_INCLUDED / INCLUDED' AFTER failure_reason,
    ADD COLUMN included_paper_id BIGINT UNSIGNED NULL
        COMMENT '确认纳入后的项目论文 biz_paper.id' AFTER included_status,
    ADD COLUMN included_at DATETIME(3) NULL
        COMMENT '确认纳入时间' AFTER included_paper_id,
    ADD KEY idx_reference_source (project_id, core_paper_id, source_type, deleted),
    ADD KEY idx_reference_included (project_id, included_status, deleted),
    ADD KEY idx_reference_file (file_id),
    ADD KEY idx_reference_screening (project_id, core_paper_id, deleted, relevance_type);

-- 历史引用文献显式标记为向前追溯来源（默认值已覆盖，这里保持幂等说明性更新）
UPDATE biz_reference_paper
SET source_type = 'REFERENCE'
WHERE source_type IS NULL OR source_type = '';
