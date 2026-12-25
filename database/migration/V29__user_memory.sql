-- ---------------------------------------------------------------------------
-- 个人记忆：用户记忆、候选记忆、记忆反馈（只追加）。
-- 个人记忆只按 user_id 隔离，不进入知识图谱，不参与科研事实与引用。
-- 直接关联列建物理外键（RESTRICT）；source_id 为多态来源业务键，不建外键。
-- ---------------------------------------------------------------------------

CREATE TABLE biz_user_memory (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    project_id      BIGINT UNSIGNED NULL COMMENT 'NULL=全局记忆；非空=项目记忆',
    memory_type     VARCHAR(32)     NOT NULL
        COMMENT 'ANSWER_PREFERENCE / RESEARCH_PREFERENCE / BEHAVIOR_RULE / PROJECT_CONTEXT',
    scope           VARCHAR(16)     NOT NULL DEFAULT 'GLOBAL' COMMENT 'GLOBAL / PROJECT / TASK_TYPE',
    task_type       VARCHAR(32)     NULL COMMENT '任务类型：QA / SUMMARIZE / TRANSLATE / SELECTION_ASK 等',
    content         VARCHAR(1000)   NOT NULL,
    status          VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED',
    source_type     VARCHAR(24)     NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL / CANDIDATE / FEEDBACK',
    source_id       BIGINT UNSIGNED NULL COMMENT '【业务键】候选记忆或反馈 ID',
    priority        INT             NOT NULL DEFAULT 50 COMMENT '数值越大越优先，范围 0-100',
    last_used_at    DATETIME(3)     NULL,
    use_count       INT             NOT NULL DEFAULT 0,
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted         BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_user_memory_list (user_id, status, memory_type),
    KEY idx_user_memory_project (project_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '用户个人记忆';

CREATE TABLE biz_memory_candidate (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id        BIGINT UNSIGNED NOT NULL,
    project_id     BIGINT UNSIGNED NULL,
    memory_type    VARCHAR(32)     NOT NULL,
    scope          VARCHAR(16)     NOT NULL DEFAULT 'GLOBAL',
    task_type      VARCHAR(32)     NULL,
    content        VARCHAR(1000)   NOT NULL,
    content_hash   CHAR(64)        NOT NULL COMMENT '规范化内容 SHA-256，用于候选去重',
    evidence_text  VARCHAR(1000)   NULL COMMENT '触发候选的原文或反馈',
    source_type    VARCHAR(24)     NOT NULL COMMENT 'CHAT / FEEDBACK / CORRECTION',
    source_id      BIGINT UNSIGNED NULL COMMENT '【业务键】来源记录 ID',
    source_ref     VARCHAR(128)    NULL COMMENT '来源补充标识，如消息 ID、批注 ID',
    confidence     DECIMAL(4, 3)   NULL,
    status         VARCHAR(16)     NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING / ACCEPTED / REJECTED / EXPIRED',
    expires_at     DATETIME(3)     NULL,
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version        INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted        BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_memory_candidate_hash (user_id, content_hash, deleted),
    KEY idx_memory_candidate_list (user_id, status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '候选个人记忆';

CREATE TABLE biz_memory_feedback (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id        BIGINT UNSIGNED NOT NULL,
    memory_id      BIGINT UNSIGNED NULL COMMENT '个人记忆 ID',
    candidate_id   BIGINT UNSIGNED NULL COMMENT '候选记忆 ID',
    action         VARCHAR(16)     NOT NULL COMMENT 'CONFIRM / EDIT / REJECT / DISABLE / ENABLE / DELETE / USE',
    before_content VARCHAR(1000)   NULL,
    after_content  VARCHAR(1000)   NULL,
    note           VARCHAR(500)    NULL,
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_memory_feedback_memory (memory_id, created_at),
    KEY idx_memory_feedback_user (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '记忆反馈与变更记录（只追加）';

ALTER TABLE biz_user_memory
    ADD CONSTRAINT fk_user_memory_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_user_memory_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_memory_candidate
    ADD CONSTRAINT fk_memory_candidate_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_memory_candidate_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_memory_feedback
    ADD CONSTRAINT fk_memory_feedback_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_memory_feedback_memory FOREIGN KEY (memory_id) REFERENCES biz_user_memory (id),
    ADD CONSTRAINT fk_memory_feedback_candidate FOREIGN KEY (candidate_id) REFERENCES biz_memory_candidate (id);
