-- ---------------------------------------------------------------------------
-- 第六十批：登录与启动体验 —— 用户启动偏好服务端持久化
-- 首次登录由 onboarding_completed = 0 触发完整产品介绍；默认启动模式 AUTO_FAST。
-- 仅新增表，不修改既有表与数据；未存在记录时按默认值返回。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_user_startup_preference (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id              BIGINT UNSIGNED NOT NULL COMMENT '用户 ID',
    startup_mode         VARCHAR(24)     NOT NULL DEFAULT 'AUTO_FAST'
        COMMENT '启动模式：AUTO_FAST / SHOW_INTRO / ASK_EACH_TIME',
    onboarding_completed TINYINT         NOT NULL DEFAULT 0
        COMMENT '是否完成首次产品介绍：0 否 1 是',
    last_intro_version   VARCHAR(20)     NULL COMMENT '最近观看的产品介绍版本',
    reduce_motion        TINYINT         NOT NULL DEFAULT 0
        COMMENT '是否开启减少动态效果：0 否 1 是',
    created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by           BIGINT UNSIGNED NULL,
    updated_by           BIGINT UNSIGNED NULL,
    version              INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted              BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_startup_preference_user (user_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户启动偏好';
