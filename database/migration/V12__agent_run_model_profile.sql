-- 第十二批：Agent 运行级模型选择（会话内可切换平台模型或 BYOK 档案）
-- model_profile_id 为业务键：NULL=平台默认模型；非空时由应用层校验归属与可用状态。

ALTER TABLE biz_agent_run
    ADD COLUMN model_profile_id BIGINT UNSIGNED NULL
        COMMENT '【业务键】本次运行使用的模型档案，NULL=平台默认' AFTER agent_type,
    ADD KEY idx_agent_run_model_profile (model_profile_id);
