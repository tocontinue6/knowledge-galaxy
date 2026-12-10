-- AI Research OS MVP 初始结构（19 张表）
-- 建表约定（fullstack-scaffold 数据模型规范）：
--   1) 主键与关联列统一 BIGINT UNSIGNED；version 为 INT UNSIGNED 乐观锁；
--   2) 时间统一 DATETIME(3)，存 UTC；状态统一 VARCHAR(32)；
--   3) 软删除 deleted BIGINT：0=未删除，删除时写入本行 id；唯一键一律带 deleted，保证删除后可复用同名业务键；
--   4) 关联完整性：默认建物理外键（RESTRICT）。业务删除只做软删除，物理外键用于兜底存在性；
--   5) 多态关联列与「0=根节点」列属于业务键（BK），不建外键，由应用层校验并在 COMMENT 标注【业务键】；
--   6) created_by / updated_by 为审计字段，不建外键，避免系统写入兜底值失败。

-- ---------------------------------------------------------------------------
-- 1. 用户
-- ---------------------------------------------------------------------------
CREATE TABLE sys_user (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    email         VARCHAR(128) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name  VARCHAR(64)  NOT NULL,
    role_code     VARCHAR(32)  NOT NULL DEFAULT 'USER',
    status        VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    last_login_at DATETIME(3)  NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by    BIGINT UNSIGNED NULL,
    updated_by    BIGINT UNSIGNED NULL,
    version       INT UNSIGNED NOT NULL DEFAULT 0,
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_user_email (email, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户';

-- ---------------------------------------------------------------------------
-- 2. 审计日志（只追加，不软删除）
-- ---------------------------------------------------------------------------
CREATE TABLE sys_operation_log (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    actor_id    BIGINT UNSIGNED NULL,
    action      VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NULL,
    target_id   BIGINT UNSIGNED NULL COMMENT '【业务键】多态目标 ID，按 target_type 解释',
    detail      JSON        NULL,
    ip          VARCHAR(45) NULL,
    trace_id    VARCHAR(64) NULL,
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_sys_operation_log_target (target_type, target_id, created_at),
    KEY idx_sys_operation_log_actor (actor_id, created_at),
    KEY idx_sys_operation_log_trace (trace_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '操作审计日志';

-- ---------------------------------------------------------------------------
-- 3. 科研项目
-- ---------------------------------------------------------------------------
CREATE TABLE biz_project (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id        BIGINT UNSIGNED NOT NULL,
    name           VARCHAR(128) NOT NULL,
    description    TEXT         NULL,
    research_field VARCHAR(128) NULL,
    status         VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    start_date     DATE         NULL,
    end_date       DATE         NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by     BIGINT UNSIGNED NULL,
    updated_by     BIGINT UNSIGNED NULL,
    version        INT UNSIGNED NOT NULL DEFAULT 0,
    deleted        BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_project_user_status (user_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研项目';

-- ---------------------------------------------------------------------------
-- 4. 项目成员（MVP 预留，不写入）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_project_member (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id  BIGINT UNSIGNED NOT NULL,
    user_id     BIGINT UNSIGNED NOT NULL,
    member_role VARCHAR(32) NOT NULL DEFAULT 'MEMBER',
    status      VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by  BIGINT UNSIGNED NULL,
    updated_by  BIGINT UNSIGNED NULL,
    version     INT UNSIGNED NOT NULL DEFAULT 0,
    deleted     BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_project_member (project_id, user_id, deleted),
    KEY idx_biz_project_member_role (project_id, member_role),
    KEY idx_biz_project_member_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目成员';

-- ---------------------------------------------------------------------------
-- 5. 文件夹（自引用树，根节点 parent_id = 0）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_file_folder (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id BIGINT UNSIGNED NOT NULL,
    parent_id  BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '【业务键】0=项目根目录，应用层校验层级与环路',
    name       VARCHAR(128) NOT NULL,
    sort_order INT          NOT NULL DEFAULT 0,
    created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by BIGINT UNSIGNED NULL,
    updated_by BIGINT UNSIGNED NULL,
    version    INT UNSIGNED NOT NULL DEFAULT 0,
    deleted    BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_file_folder (project_id, parent_id, name, deleted),
    KEY idx_biz_file_folder_parent (project_id, parent_id, sort_order)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目文件夹';

-- ---------------------------------------------------------------------------
-- 6. 文件
-- ---------------------------------------------------------------------------
CREATE TABLE biz_file (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id     BIGINT UNSIGNED NOT NULL,
    folder_id      BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '【业务键】0=项目根目录，应用层校验归属',
    file_name      VARCHAR(255) NOT NULL,
    file_type      VARCHAR(32)  NOT NULL DEFAULT 'PDF',
    file_size      BIGINT       NOT NULL DEFAULT 0,
    storage_key    VARCHAR(512) NOT NULL,
    checksum       CHAR(64)     NULL,
    process_status VARCHAR(32)  NOT NULL DEFAULT 'UPLOADING',
    page_count     INT          NULL,
    error_message  VARCHAR(500) NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by     BIGINT UNSIGNED NULL,
    updated_by     BIGINT UNSIGNED NULL,
    version        INT UNSIGNED NOT NULL DEFAULT 0,
    deleted        BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_file_project_status (project_id, process_status, deleted),
    KEY idx_biz_file_folder (folder_id),
    KEY idx_biz_file_checksum (checksum)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目文件';

-- ---------------------------------------------------------------------------
-- 7. 文献（全局实体，可被多个项目关联）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    file_id          BIGINT UNSIGNED NULL,
    title            VARCHAR(500) NULL,
    authors          JSON         NULL,
    abstract_text    MEDIUMTEXT   NULL,
    keywords         JSON         NULL,
    publication_year INT          NULL,
    journal          VARCHAR(255) NULL,
    doi              VARCHAR(128) NULL,
    language         VARCHAR(16)  NULL,
    parse_status     VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    page_count       INT          NOT NULL DEFAULT 0,
    chunk_count      INT          NOT NULL DEFAULT 0,
    metadata_source  VARCHAR(32)  NULL,
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by       BIGINT UNSIGNED NULL,
    updated_by       BIGINT UNSIGNED NULL,
    version          INT UNSIGNED NOT NULL DEFAULT 0,
    deleted          BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_paper_file (file_id),
    KEY idx_biz_paper_title (title(191)),
    KEY idx_biz_paper_doi (doi)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献';

-- ---------------------------------------------------------------------------
-- 8. 项目-文献关联（多对多）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_project_paper (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id     BIGINT UNSIGNED NOT NULL,
    paper_id       BIGINT UNSIGNED NOT NULL,
    added_by       BIGINT UNSIGNED NULL,
    reading_status VARCHAR(32) NOT NULL DEFAULT 'UNREAD',
    tags           JSON        NULL,
    is_favorite    TINYINT     NOT NULL DEFAULT 0,
    last_read_page INT         NULL,
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by     BIGINT UNSIGNED NULL,
    updated_by     BIGINT UNSIGNED NULL,
    version        INT UNSIGNED NOT NULL DEFAULT 0,
    deleted        BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_project_paper (project_id, paper_id, deleted),
    KEY idx_biz_project_paper_list (project_id, reading_status, created_at),
    KEY idx_biz_project_paper_paper (paper_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目文献关联';

-- ---------------------------------------------------------------------------
-- 9. 文献页（page_number 为 PDF 物理页，1 起）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_page (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id    BIGINT UNSIGNED NOT NULL,
    page_number INT         NOT NULL,
    page_text   MEDIUMTEXT  NULL,
    char_count  INT         NOT NULL DEFAULT 0,
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted     BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_paper_page (paper_id, page_number, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献页文本';

-- ---------------------------------------------------------------------------
-- 10. 文献分块（含向量）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_chunk (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id        BIGINT UNSIGNED NOT NULL,
    chunk_index     INT          NOT NULL,
    page_number     INT          NULL,
    section_title   VARCHAR(255) NULL,
    chunk_text      MEDIUMTEXT   NOT NULL,
    token_count     INT          NOT NULL DEFAULT 0,
    embedding       BLOB         NULL,
    embedding_model VARCHAR(64)  NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_paper_chunk (paper_id, chunk_index, deleted),
    KEY idx_biz_paper_chunk_page (paper_id, page_number),
    FULLTEXT KEY ft_biz_paper_chunk_text (chunk_text) WITH PARSER ngram
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献分块';

-- ---------------------------------------------------------------------------
-- 11. 文献结构化摘要（按类型与版本保留历史）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_summary (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id     BIGINT UNSIGNED NOT NULL,
    summary_type VARCHAR(32) NOT NULL DEFAULT 'STRUCTURED',
    content      JSON        NULL,
    model_name   VARCHAR(64) NULL,
    version      INT         NOT NULL DEFAULT 1 COMMENT '业务版本号，非乐观锁列',
    status       VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by   BIGINT UNSIGNED NULL,
    deleted      BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_paper_summary (paper_id, summary_type, version, deleted),
    KEY idx_biz_paper_summary_paper (paper_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献摘要';

-- ---------------------------------------------------------------------------
-- 12. 知识条目（必属单一项目，审核通过后才进入检索）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_knowledge_item (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id      BIGINT UNSIGNED NOT NULL,
    title           VARCHAR(255) NOT NULL,
    content         MEDIUMTEXT   NOT NULL,
    knowledge_type  VARCHAR(32)  NOT NULL DEFAULT 'FINDING',
    research_field  VARCHAR(128) NULL,
    source_type     VARCHAR(32)  NOT NULL DEFAULT 'AI_EXTRACTED',
    review_status   VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    confidence      DECIMAL(4, 3) NULL,
    tags            JSON         NULL,
    reviewed_by     BIGINT UNSIGNED NULL,
    reviewed_at     DATETIME(3)  NULL,
    review_note     VARCHAR(500) NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED NOT NULL DEFAULT 0,
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_knowledge_item_list (project_id, review_status, knowledge_type, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '知识条目';

-- ---------------------------------------------------------------------------
-- 13. 知识来源证据
-- ---------------------------------------------------------------------------
CREATE TABLE biz_knowledge_source (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    knowledge_id BIGINT UNSIGNED NOT NULL,
    paper_id     BIGINT UNSIGNED NOT NULL,
    chunk_id     BIGINT UNSIGNED NULL,
    page_number  INT         NULL,
    evidence_text TEXT       NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted      BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_knowledge_source_knowledge (knowledge_id, paper_id),
    KEY idx_biz_knowledge_source_chunk (chunk_id),
    KEY idx_biz_knowledge_source_paper (paper_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '知识来源证据';

-- ---------------------------------------------------------------------------
-- 14. AI 会话（project_id 可空表示跨文献/通用助手）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_conversation (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id         BIGINT UNSIGNED NOT NULL,
    project_id      BIGINT UNSIGNED NULL,
    title           VARCHAR(255) NULL,
    last_message_at DATETIME(3)  NULL,
    message_count   INT          NOT NULL DEFAULT 0,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED NOT NULL DEFAULT 0,
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_conversation_list (user_id, project_id, updated_at),
    KEY idx_biz_conversation_project (project_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 会话';

-- ---------------------------------------------------------------------------
-- 15. 会话消息
-- ---------------------------------------------------------------------------
CREATE TABLE biz_message (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    conversation_id   BIGINT UNSIGNED NOT NULL,
    agent_run_id      BIGINT UNSIGNED NULL,
    parent_message_id BIGINT UNSIGNED NULL,
    role              VARCHAR(16) NOT NULL,
    content           MEDIUMTEXT  NULL,
    status            VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    model_name        VARCHAR(64) NULL,
    token_count       INT         NULL,
    created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted           BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_message_conversation (conversation_id, created_at),
    KEY idx_biz_message_run (agent_run_id),
    KEY idx_biz_message_parent (parent_message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '会话消息';

-- ---------------------------------------------------------------------------
-- 16. 回答引用
-- ---------------------------------------------------------------------------
CREATE TABLE biz_citation (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    message_id   BIGINT UNSIGNED NOT NULL,
    paper_id     BIGINT UNSIGNED NOT NULL,
    chunk_id     BIGINT UNSIGNED NULL,
    page_number  INT         NULL,
    evidence_text TEXT       NULL,
    score        DECIMAL(5, 4) NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted      BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_citation_message (message_id, paper_id),
    KEY idx_biz_citation_chunk (chunk_id),
    KEY idx_biz_citation_paper (paper_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '回答引用';

-- ---------------------------------------------------------------------------
-- 17. Agent 运行
-- ---------------------------------------------------------------------------
CREATE TABLE biz_agent_run (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id      BIGINT UNSIGNED NULL,
    conversation_id BIGINT UNSIGNED NULL,
    user_id         BIGINT UNSIGNED NOT NULL,
    agent_type      VARCHAR(32)  NOT NULL,
    input_text      MEDIUMTEXT   NULL,
    status          VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    current_stage   VARCHAR(64)  NULL,
    error_code      VARCHAR(64)  NULL,
    error_message   VARCHAR(500) NULL,
    started_at      DATETIME(3)  NULL,
    ended_at        DATETIME(3)  NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_biz_agent_run_list (project_id, status, created_at),
    KEY idx_biz_agent_run_conversation (conversation_id),
    KEY idx_biz_agent_run_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Agent 运行';

-- ---------------------------------------------------------------------------
-- 18. Agent 工具调用明细（只追加）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_agent_tool_call (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    agent_run_id   BIGINT UNSIGNED NOT NULL,
    tool_name      VARCHAR(64)  NOT NULL,
    input_summary  JSON         NULL,
    output_summary JSON         NULL,
    status         VARCHAR(32)  NOT NULL DEFAULT 'RUNNING',
    duration_ms    INT          NULL,
    error_message  VARCHAR(500) NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_biz_agent_tool_call_run (agent_run_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'Agent 工具调用';

-- ---------------------------------------------------------------------------
-- 19. 异步任务
-- ---------------------------------------------------------------------------
CREATE TABLE biz_task (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id       BIGINT UNSIGNED NOT NULL,
    project_id    BIGINT UNSIGNED NULL,
    task_type     VARCHAR(32)  NOT NULL,
    business_id   BIGINT UNSIGNED NULL COMMENT '【业务键】多态业务 ID，按 task_type 解释',
    status        VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    progress      INT          NOT NULL DEFAULT 0,
    retry_count   INT          NOT NULL DEFAULT 0,
    max_retry     INT          NOT NULL DEFAULT 3,
    dedup_key     VARCHAR(128) NULL,
    input_data    JSON         NULL,
    output_data   JSON         NULL,
    error_message VARCHAR(500) NULL,
    started_at    DATETIME(3)  NULL,
    finished_at   DATETIME(3)  NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by    BIGINT UNSIGNED NULL,
    updated_by    BIGINT UNSIGNED NULL,
    version       INT UNSIGNED NOT NULL DEFAULT 0,
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_biz_task_dedup (dedup_key, deleted),
    KEY idx_biz_task_user_status (user_id, status, created_at),
    KEY idx_biz_task_project_type (project_id, task_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '异步任务';

-- ---------------------------------------------------------------------------
-- 外键约束（统一在表创建后声明，规避同文件内前向引用）
-- ---------------------------------------------------------------------------
ALTER TABLE sys_operation_log
    ADD CONSTRAINT fk_operation_log_actor FOREIGN KEY (actor_id) REFERENCES sys_user (id);

ALTER TABLE biz_project
    ADD CONSTRAINT fk_biz_project_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_project_member
    ADD CONSTRAINT fk_biz_project_member_project FOREIGN KEY (project_id) REFERENCES biz_project (id),
    ADD CONSTRAINT fk_biz_project_member_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_file_folder
    ADD CONSTRAINT fk_biz_file_folder_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_file
    ADD CONSTRAINT fk_biz_file_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_paper
    ADD CONSTRAINT fk_biz_paper_file FOREIGN KEY (file_id) REFERENCES biz_file (id);

ALTER TABLE biz_project_paper
    ADD CONSTRAINT fk_biz_project_paper_project FOREIGN KEY (project_id) REFERENCES biz_project (id),
    ADD CONSTRAINT fk_biz_project_paper_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_biz_project_paper_added_by FOREIGN KEY (added_by) REFERENCES sys_user (id);

ALTER TABLE biz_paper_page
    ADD CONSTRAINT fk_biz_paper_page_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_paper_chunk
    ADD CONSTRAINT fk_biz_paper_chunk_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_paper_summary
    ADD CONSTRAINT fk_biz_paper_summary_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_knowledge_item
    ADD CONSTRAINT fk_biz_knowledge_item_project FOREIGN KEY (project_id) REFERENCES biz_project (id),
    ADD CONSTRAINT fk_biz_knowledge_item_reviewer FOREIGN KEY (reviewed_by) REFERENCES sys_user (id);

ALTER TABLE biz_knowledge_source
    ADD CONSTRAINT fk_biz_knowledge_source_knowledge FOREIGN KEY (knowledge_id) REFERENCES biz_knowledge_item (id),
    ADD CONSTRAINT fk_biz_knowledge_source_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_biz_knowledge_source_chunk FOREIGN KEY (chunk_id) REFERENCES biz_paper_chunk (id);

ALTER TABLE biz_conversation
    ADD CONSTRAINT fk_biz_conversation_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_biz_conversation_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_message
    ADD CONSTRAINT fk_biz_message_conversation FOREIGN KEY (conversation_id) REFERENCES biz_conversation (id),
    ADD CONSTRAINT fk_biz_message_parent FOREIGN KEY (parent_message_id) REFERENCES biz_message (id),
    ADD CONSTRAINT fk_biz_message_run FOREIGN KEY (agent_run_id) REFERENCES biz_agent_run (id);

ALTER TABLE biz_citation
    ADD CONSTRAINT fk_biz_citation_message FOREIGN KEY (message_id) REFERENCES biz_message (id),
    ADD CONSTRAINT fk_biz_citation_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_biz_citation_chunk FOREIGN KEY (chunk_id) REFERENCES biz_paper_chunk (id);

ALTER TABLE biz_agent_run
    ADD CONSTRAINT fk_biz_agent_run_project FOREIGN KEY (project_id) REFERENCES biz_project (id),
    ADD CONSTRAINT fk_biz_agent_run_conversation FOREIGN KEY (conversation_id) REFERENCES biz_conversation (id),
    ADD CONSTRAINT fk_biz_agent_run_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_agent_tool_call
    ADD CONSTRAINT fk_biz_agent_tool_call_run FOREIGN KEY (agent_run_id) REFERENCES biz_agent_run (id);

ALTER TABLE biz_task
    ADD CONSTRAINT fk_biz_task_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_biz_task_project FOREIGN KEY (project_id) REFERENCES biz_project (id);
