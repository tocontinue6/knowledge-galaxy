-- 第二十二批：P7 可观测性 —— 模型调用日志与回答质量反馈
-- 调用日志只追加，不记录提示词或用户输入全文，只保留长度与 SHA-256。

-- ---------------------------------------------------------------------------
-- 1. 模型调用日志：每次模型调用一行，供管理看板与用户侧模型状态使用
-- ---------------------------------------------------------------------------
CREATE TABLE biz_model_call_log (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    request_id        VARCHAR(64)  NULL COMMENT '请求链路 traceId',
    run_id            BIGINT UNSIGNED NULL COMMENT '【业务键】Agent 运行编号',
    task_id           BIGINT UNSIGNED NULL COMMENT '【业务键】后台任务编号',
    user_id           BIGINT UNSIGNED NULL COMMENT '【业务键】调用用户',
    model_profile_id  BIGINT UNSIGNED NULL COMMENT '【业务键】NULL=平台默认',
    provider          VARCHAR(32)  NULL COMMENT 'bailian / deepseek / mock 等',
    model_name        VARCHAR(128) NULL,
    action            VARCHAR(32)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'CHAT/SELECTION_ASK/SUMMARIZE/TRANSLATE/...',
    latency_ms        INT          NOT NULL DEFAULT 0,
    status            VARCHAR(16)  NOT NULL COMMENT 'SUCCESS/FAILED',
    retry_count       INT          NOT NULL DEFAULT 0,
    prompt_tokens     INT          NOT NULL DEFAULT 0 COMMENT '估算值，按字符数折算',
    completion_tokens INT          NOT NULL DEFAULT 0 COMMENT '估算值，按字符数折算',
    error_code        INT          NULL,
    input_chars       INT          NOT NULL DEFAULT 0,
    input_hash        CHAR(64)     NULL COMMENT '输入 SHA-256，用于去重与排查，不存全文',
    created_at        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_call_user_time (user_id, created_at),
    KEY idx_call_model_time (model_name, created_at),
    KEY idx_call_status_time (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模型调用日志（只追加，不记录提示词全文）';

-- ---------------------------------------------------------------------------
-- 2. 回答质量反馈：同一用户对同一消息只保留一条，可修改或取消
-- ---------------------------------------------------------------------------
CREATE TABLE biz_answer_feedback (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    message_id       BIGINT UNSIGNED NOT NULL,
    run_id           BIGINT UNSIGNED NULL,
    user_id          BIGINT UNSIGNED NOT NULL,
    model_profile_id BIGINT UNSIGNED NULL,
    model_name       VARCHAR(128) NULL,
    rating           VARCHAR(8)   NOT NULL COMMENT 'GOOD/BAD',
    comment          VARCHAR(500) NULL,
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted          BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_feedback_user_message (user_id, message_id, deleted),
    KEY idx_feedback_message (message_id),
    KEY idx_feedback_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '回答质量反馈';
