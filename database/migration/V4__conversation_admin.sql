-- 第四批能力：对话置顶/收藏/分类、平台参数配置

-- ---------------------------------------------------------------------------
-- 1. 会话管理扩展：置顶、收藏、分类
-- ---------------------------------------------------------------------------
ALTER TABLE biz_conversation
    ADD COLUMN is_pinned   TINYINT     NOT NULL DEFAULT 0 COMMENT '是否置顶' AFTER message_count,
    ADD COLUMN is_favorite TINYINT     NOT NULL DEFAULT 0 COMMENT '是否收藏' AFTER is_pinned,
    ADD COLUMN category    VARCHAR(64) NULL COMMENT '会话分类' AFTER is_favorite,
    ADD KEY idx_conversation_user_flags (user_id, is_pinned, is_favorite, deleted);

-- ---------------------------------------------------------------------------
-- 2. 平台参数：小组上限、成员上限、申请审核时限
-- ---------------------------------------------------------------------------
CREATE TABLE sys_platform_config (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    config_key   VARCHAR(64)  NOT NULL,
    config_value VARCHAR(500) NOT NULL,
    description  VARCHAR(255) NULL,
    created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    updated_by   BIGINT UNSIGNED NULL,
    deleted      BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_platform_config_key (config_key, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '平台参数配置';

INSERT INTO sys_platform_config (config_key, config_value, description)
VALUES ('group.max_per_mentor', '5', '每位导师最多可创建的小组数量'),
       ('group.max_members', '50', '每个科研小组最大成员数'),
       ('group.application_review_days', '7', '加入申请审核时限（天）');
