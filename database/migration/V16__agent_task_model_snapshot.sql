-- ---------------------------------------------------------------------------
-- 第十六批：Agent 后台任务的模型快照
-- 目标：任务创建时记录生效模型档案，重试沿用快照，不再按当时的账号默认重新解析；
-- 摘要记录同步写入模型档案，参与同参数缓存判定（换模型后重新生成）。
-- model_profile_id 为业务键：NULL=平台默认模型；非空时由应用层校验归属与可用状态。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_task
    ADD COLUMN model_profile_id BIGINT UNSIGNED NULL
        COMMENT '【业务键】任务创建时使用的模型档案，NULL=平台默认' AFTER business_id,
    ADD KEY idx_biz_task_model_profile (model_profile_id);

ALTER TABLE biz_paper_summary
    ADD COLUMN model_profile_id BIGINT UNSIGNED NULL
        COMMENT '【业务键】生成摘要使用的模型档案，NULL=平台默认' AFTER model_name,
    ADD KEY idx_paper_summary_model_profile (model_profile_id);
