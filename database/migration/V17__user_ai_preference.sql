-- ---------------------------------------------------------------------------
-- 第十七批：用户级 AI 偏好（演示模式 / 真实调用）
-- 演示模式开启时，该用户所有 Agent 调用强制使用离线 Mock，不消耗真实 Key 与平台额度；
-- manual_override=1 表示用户手动设置，自动解除规则不再覆盖用户意图。
-- ---------------------------------------------------------------------------

CREATE TABLE biz_user_ai_preference (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    demo_mode       TINYINT      NOT NULL DEFAULT 0 COMMENT '0=真实调用 1=离线演示',
    manual_override TINYINT      NOT NULL DEFAULT 0 COMMENT '0=默认/自动 1=用户手动设置',
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED NOT NULL DEFAULT 0,
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_ai_preference_user (user_id, deleted),
    KEY idx_user_ai_preference_demo (demo_mode)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户 AI 偏好';
