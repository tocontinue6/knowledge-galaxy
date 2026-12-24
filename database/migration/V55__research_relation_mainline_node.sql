-- ---------------------------------------------------------------------------
-- 多篇论文科研闭环 · 第 4 步：研究主线节点关联入口
-- 在 biz_paper_research_relation 上记录该关系对应的核心论文研究主线方法节点 ID，
-- 用于研究主线具体方法节点展示“关联 N”标识与右侧详情关联论文区域；仅增量变更。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_paper_research_relation
    ADD COLUMN core_mainline_node_id BIGINT UNSIGNED NULL
        COMMENT '对应的核心论文研究主线方法节点 ID（应用层校验节点存在且为 METHODS 阶段）'
        AFTER core_paper_id,
    ADD KEY idx_research_relation_mainline_node
        (project_id, core_paper_id, core_mainline_node_id, deleted);
