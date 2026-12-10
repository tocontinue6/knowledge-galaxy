-- ---------------------------------------------------------------------------
-- S4 全文总结（后台任务）：摘要记录术语表版本用于缓存判定，
-- Agent 运行与后台任务建立关联，便于运行详情回显产物与通知。
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_summary
    ADD COLUMN glossary_version INT UNSIGNED NOT NULL DEFAULT 0
        COMMENT '生成时项目术语表版本（0=未使用术语表）' AFTER status,
    ADD KEY idx_paper_summary_latest (paper_id, summary_type, status, glossary_version, deleted);

ALTER TABLE biz_agent_run
    ADD COLUMN task_id BIGINT UNSIGNED NULL COMMENT '后台文档任务编号（业务键，不建外键）'
        AFTER model_profile_id,
    ADD KEY idx_agent_run_task (task_id);
