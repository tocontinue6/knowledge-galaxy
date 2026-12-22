-- 邮箱验证码登录：验证码只存 SHA-256 散列，一次性使用并限制重发与尝试次数。
-- 约定与全库一致：主键 BIGINT UNSIGNED；软删除 deleted = 本行 id；查询显式过滤 deleted = 0。

CREATE TABLE sys_email_login_code (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    email      VARCHAR(128)    NOT NULL COMMENT '登录邮箱（小写）',
    code_hash  CHAR(64)        NOT NULL COMMENT 'SHA-256(email:code) 散列',
    attempts   INT             NOT NULL DEFAULT 0 COMMENT '错误尝试次数',
    used       TINYINT         NOT NULL DEFAULT 0 COMMENT '0 未使用 / 1 已使用或作废',
    expires_at DATETIME(3)     NOT NULL,
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted    BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_email_login_code_email (email, used, deleted, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '邮箱验证码登录';
