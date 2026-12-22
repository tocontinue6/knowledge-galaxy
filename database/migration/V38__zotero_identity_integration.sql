-- Zotero 集成 P1-1：多身份登录映射与第三方服务授权连接
-- 约定与全库一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted = 本行 id；查询显式过滤 deleted = 0。

-- ---------------------------------------------------------------------------
-- 1. sys_user 支持无邮箱/无密码的第三方登录账号（Zotero 首次登录自动创建）
-- ---------------------------------------------------------------------------
ALTER TABLE sys_user
    MODIFY COLUMN email VARCHAR(128) NULL,
    MODIFY COLUMN password_hash VARCHAR(100) NULL;

-- ---------------------------------------------------------------------------
-- 2. 登录身份映射：同一 ResearchOS 用户可绑定多个登录身份
-- ---------------------------------------------------------------------------
CREATE TABLE sys_user_identity (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id           BIGINT UNSIGNED NOT NULL,
    provider          VARCHAR(32)     NOT NULL COMMENT '登录身份提供方：ZOTERO / GOOGLE / GITHUB 等',
    provider_user_id  VARCHAR(128)    NOT NULL COMMENT '第三方稳定用户标识',
    provider_username VARCHAR(128)    NULL COMMENT '第三方用户名，仅作展示',
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted           BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_identity_provider (provider, provider_user_id, deleted),
    KEY idx_user_identity_user (user_id, provider, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '登录身份映射';

-- ---------------------------------------------------------------------------
-- 3. 第三方服务授权连接：登录身份与服务授权分离，凭证加密保存
-- ---------------------------------------------------------------------------
CREATE TABLE biz_user_integration (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id              BIGINT UNSIGNED NOT NULL,
    provider             VARCHAR(32)     NOT NULL DEFAULT 'ZOTERO',
    external_user_id     VARCHAR(128)    NOT NULL COMMENT 'Zotero 用户 ID',
    external_username    VARCHAR(128)    NULL COMMENT 'Zotero 用户名',
    credential_type      VARCHAR(32)     NOT NULL COMMENT 'OAUTH1 / API_KEY',
    credential_encrypted VARBINARY(2048) NULL COMMENT 'AES-256-GCM 密文（SecretCipher）',
    permission_scope     VARCHAR(255)    NULL COMMENT '授权范围摘要',
    status               VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / EXPIRED / REVOKED / ERROR',
    last_sync_at         DATETIME(3)     NULL,
    last_sync_status     VARCHAR(32)     NULL,
    last_sync_message    VARCHAR(500)    NULL,
    created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted              BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_integration (user_id, provider, external_user_id, deleted),
    KEY idx_user_integration_status (user_id, provider, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '第三方服务授权连接';
