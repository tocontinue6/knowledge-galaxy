-- ---------------------------------------------------------------------------
-- 第十八批：模型档案能力与规格字段
-- 目的：降低自定义模型配置门槛，支持上下文长度、输出上限与能力标签，
-- 供弹窗模板填充与模型面板能力提示使用；均为可空，保持旧档案兼容。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_model_profile
    ADD COLUMN context_length INT UNSIGNED NULL
        COMMENT '上下文长度（tokens），仅展示与预估' AFTER model_name,
    ADD COLUMN max_tokens INT UNSIGNED NULL
        COMMENT '单次输出上限（tokens），非空时覆盖平台默认 max_tokens' AFTER context_length,
    ADD COLUMN capability_tags VARCHAR(255) NULL
        COMMENT '能力标签，逗号分隔：reasoning,vision,tool,long-context' AFTER max_tokens;
