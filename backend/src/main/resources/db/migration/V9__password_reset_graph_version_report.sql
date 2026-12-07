-- 第九批能力：邮箱找回密码、知识图谱版本、举报处理

-- ---------------------------------------------------------------------------
-- 1. 找回密码验证码
-- ---------------------------------------------------------------------------
CREATE TABLE biz_password_reset_code (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    user_id    BIGINT       NOT NULL,
    email      VARCHAR(128) NOT NULL,
    code_hash  VARCHAR(64)  NOT NULL COMMENT 'SHA-256 验证码散列',
    attempts   INT          NOT NULL DEFAULT 0 COMMENT '校验失败次数',
    used       TINYINT      NOT NULL DEFAULT 0,
    expires_at DATETIME(3)  NOT NULL,
    created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted    BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_reset_email (email, used, created_at),
    KEY idx_reset_user (user_id, used)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '找回密码验证码';

-- ---------------------------------------------------------------------------
-- 2. 知识图谱版本快照
-- ---------------------------------------------------------------------------
CREATE TABLE biz_knowledge_graph_version (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    project_id  BIGINT       NOT NULL,
    version_no  INT          NOT NULL,
    change_note VARCHAR(500) NULL COMMENT '版本说明（修改原因）',
    node_count  INT          NOT NULL DEFAULT 0,
    edge_count  INT          NOT NULL DEFAULT 0,
    snapshot    LONGTEXT     NOT NULL COMMENT '节点与关系快照 JSON',
    created_by  BIGINT       NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted     BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_graph_version (project_id, version_no),
    KEY idx_graph_version_project (project_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '知识图谱版本快照';

-- ---------------------------------------------------------------------------
-- 3. 资源举报
-- ---------------------------------------------------------------------------
CREATE TABLE biz_report (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    reporter_id    BIGINT       NOT NULL,
    resource_type  VARCHAR(32)  NOT NULL COMMENT 'KNOWLEDGE / ACHIEVEMENT / PAPER',
    resource_id    BIGINT       NOT NULL,
    resource_title VARCHAR(500) NULL,
    project_id     BIGINT       NULL,
    reason         VARCHAR(64)  NOT NULL,
    description    VARCHAR(1000) NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RESOLVED / DISMISSED',
    handler_id     BIGINT       NULL,
    handled_at     DATETIME(3)  NULL,
    handle_note    VARCHAR(500) NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted        BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_report_status (status, id),
    KEY idx_report_reporter (reporter_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '资源举报';
