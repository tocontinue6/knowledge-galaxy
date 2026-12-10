-- 第十一批：科研 Agent 基建（模型档案 / BYOK、项目术语表、翻译、文献内链接、运行用量）
-- 约定与 V1 一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted=本行 id；唯一键带 deleted；
-- 时间 DATETIME(3) 存 UTC；关联完整性默认建物理外键；多态/0=平台共享的列属于业务键，由应用层校验。

-- ---------------------------------------------------------------------------
-- 1. 模型档案（含 BYOK）：user_id=0 表示平台共享，按业务键处理，不建外键
-- ---------------------------------------------------------------------------
CREATE TABLE biz_model_profile (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id             BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '【业务键】0=平台共享档案',
    name                VARCHAR(64)  NOT NULL,
    provider            VARCHAR(32)  NOT NULL COMMENT 'mock / bailian / openai-compatible',
    base_url            VARCHAR(500) NOT NULL,
    model_name          VARCHAR(128) NOT NULL,
    api_key_cipher      VARBINARY(1024) NULL COMMENT 'AES-256-GCM 密文（IV+密文+认证标签）',
    api_key_mask        VARCHAR(32)  NULL COMMENT '密钥末四位掩码，仅用于展示',
    input_price_micros  BIGINT       NOT NULL DEFAULT 0 COMMENT '每千输入 token 价格（微分）',
    output_price_micros BIGINT       NOT NULL DEFAULT 0 COMMENT '每千输出 token 价格（微分）',
    is_default          TINYINT      NOT NULL DEFAULT 0,
    status              VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    last_tested_at      DATETIME(3)  NULL,
    created_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by          BIGINT UNSIGNED NULL,
    updated_by          BIGINT UNSIGNED NULL,
    version             INT UNSIGNED NOT NULL DEFAULT 0,
    deleted             BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_model_profile_owner_name (user_id, name, deleted),
    KEY idx_model_profile_user (user_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模型档案（含用户自带 Key）';

-- ---------------------------------------------------------------------------
-- 2. 项目术语表
-- ---------------------------------------------------------------------------
CREATE TABLE biz_project_glossary (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id      BIGINT UNSIGNED NOT NULL,
    term            VARCHAR(128) NOT NULL,
    aliases         JSON         NULL COMMENT '别名/缩写数组',
    definition      TEXT         NULL,
    domain          VARCHAR(64)  NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'CANDIDATE' COMMENT 'CANDIDATE/CONFIRMED/DEPRECATED',
    source_paper_id BIGINT UNSIGNED NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT UNSIGNED NULL,
    updated_by      BIGINT UNSIGNED NULL,
    version         INT UNSIGNED NOT NULL DEFAULT 0,
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_glossary_project_term (project_id, term, deleted),
    KEY idx_glossary_project_status (project_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目术语表';

-- ---------------------------------------------------------------------------
-- 3. 全文翻译（同文献 + 目标语言保留一份，换模型重译覆盖并记录 model_profile_id）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_document_translation (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id         BIGINT UNSIGNED NOT NULL,
    source_lang      VARCHAR(16)  NULL,
    target_lang      VARCHAR(16)  NOT NULL,
    model_profile_id BIGINT UNSIGNED NULL COMMENT '【业务键】0/NULL=平台默认，应用层校验',
    glossary_version INT UNSIGNED NOT NULL DEFAULT 0,
    status           VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/COMPLETED/PAUSED/FAILED',
    segment_count    INT          NOT NULL DEFAULT 0,
    translated_count INT          NOT NULL DEFAULT 0,
    error_message    VARCHAR(500) NULL,
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version          INT UNSIGNED NOT NULL DEFAULT 0,
    deleted          BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_translation_paper_lang (paper_id, target_lang, deleted),
    KEY idx_translation_status (status, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献全文翻译';

CREATE TABLE biz_document_translation_segment (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    translation_id  BIGINT UNSIGNED NOT NULL,
    segment_index   INT          NOT NULL,
    page_number     INT          NULL,
    paragraph_index INT          NULL,
    source_text     MEDIUMTEXT   NOT NULL,
    target_text     MEDIUMTEXT   NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    token_count     INT          NOT NULL DEFAULT 0,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_translation_segment (translation_id, segment_index, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '翻译段落（双语对照）';

-- ---------------------------------------------------------------------------
-- 4. 文献内链接（仅从参考文献/DOI/正文 URL 提取，不联网抓正文）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_document_link (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id    BIGINT UNSIGNED NOT NULL,
    link_type   VARCHAR(16)  NOT NULL COMMENT 'REFERENCE/DOI/URL',
    url         VARCHAR(1000) NULL,
    url_hash    CHAR(64)     NULL COMMENT '规范化 URL 的 SHA-256，用于去重',
    doi         VARCHAR(255) NULL,
    title       VARCHAR(500) NULL,
    source_page INT          NULL,
    raw_text    VARCHAR(1000) NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted     BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_document_link_hash (paper_id, url_hash, deleted),
    KEY idx_document_link_doi (paper_id, doi, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献内链接';

-- ---------------------------------------------------------------------------
-- 5. 模型运行用量（平台与 BYOK 共用，bill_source 区分）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_run_usage (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    run_id            BIGINT UNSIGNED NULL,
    task_id           BIGINT UNSIGNED NULL,
    user_id           BIGINT UNSIGNED NOT NULL,
    model_profile_id  BIGINT UNSIGNED NULL COMMENT '【业务键】NULL=平台默认',
    bill_source       VARCHAR(16)  NOT NULL COMMENT 'PLATFORM/BYOK',
    model_name        VARCHAR(128) NULL,
    action            VARCHAR(32)  NOT NULL COMMENT 'CHAT/SELECTION_ASK/SUMMARIZE/TRANSLATE/COLLECT_LINKS',
    prompt_tokens     INT          NOT NULL DEFAULT 0,
    completion_tokens INT          NOT NULL DEFAULT 0,
    cost_micros       BIGINT       NOT NULL DEFAULT 0,
    created_at        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_run_usage_user (user_id, created_at),
    KEY idx_run_usage_run (run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模型运行用量';

-- ---------------------------------------------------------------------------
-- 6. Agent 运行上下文：文献、选区、术语命中、模型档案
-- ---------------------------------------------------------------------------
ALTER TABLE biz_agent_run
    ADD COLUMN context_json JSON NULL COMMENT '文档动作上下文：paperId/selection/glossaryHits/modelProfileId';

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_project_glossary
    ADD CONSTRAINT fk_glossary_project FOREIGN KEY (project_id) REFERENCES biz_project (id),
    ADD CONSTRAINT fk_glossary_source_paper FOREIGN KEY (source_paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_document_translation
    ADD CONSTRAINT fk_translation_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_document_translation_segment
    ADD CONSTRAINT fk_translation_segment_translation FOREIGN KEY (translation_id) REFERENCES biz_document_translation (id);

ALTER TABLE biz_document_link
    ADD CONSTRAINT fk_document_link_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_run_usage
    ADD CONSTRAINT fk_run_usage_run FOREIGN KEY (run_id) REFERENCES biz_agent_run (id),
    ADD CONSTRAINT fk_run_usage_task FOREIGN KEY (task_id) REFERENCES biz_task (id),
    ADD CONSTRAINT fk_run_usage_user FOREIGN KEY (user_id) REFERENCES sys_user (id);
