-- ---------------------------------------------------------------------------
-- 第二十批：模型调用容错
-- fallback_enabled：用户级开关，主模型失败时自动回退平台默认（默认关）。
-- fallback：本次运行用量是否由自动回退产生，供回答下方用量展示。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_user_ai_preference
    ADD COLUMN fallback_enabled TINYINT NOT NULL DEFAULT 0
        COMMENT '主模型失败时是否自动回退平台模型' AFTER manual_override;

ALTER TABLE biz_run_usage
    ADD COLUMN fallback TINYINT NOT NULL DEFAULT 0
        COMMENT '本次用量是否由自动回退产生' AFTER model_name;
