-- 第二十三批：P5 会话与项目偏好 —— 会话锁定模型与项目默认模型
-- 两列均为业务键：NULL 表示未锁定/未设置，由应用层校验档案可见性与启用状态。

ALTER TABLE biz_conversation
    ADD COLUMN model_profile_id BIGINT UNSIGNED NULL
        COMMENT '【业务键】会话锁定模型，NULL=未锁定' AFTER project_id,
    ADD KEY idx_conversation_model (model_profile_id);

ALTER TABLE biz_project
    ADD COLUMN model_profile_id BIGINT UNSIGNED NULL
        COMMENT '【业务键】项目默认模型，NULL=未设置' AFTER research_field,
    ADD KEY idx_project_model (model_profile_id);
