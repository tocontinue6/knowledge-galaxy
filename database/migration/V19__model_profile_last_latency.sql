-- ---------------------------------------------------------------------------
-- 第十九批：模型档案最近一次测试延迟
-- 管理页展示「最近测试（时间 + 延迟）」，并与 last_tested_at 同步更新。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_model_profile
    ADD COLUMN last_latency_ms INT UNSIGNED NULL
        COMMENT '最近一次连通性测试延迟（毫秒）' AFTER last_tested_at;
