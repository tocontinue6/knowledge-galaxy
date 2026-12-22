-- 论文阅读标注与笔记系统：扩展现有批注表，新增锚点、笔记、引用、关联、书签、阅读大纲与 AI 索引关联
-- 约定与 V1/V3 一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted=本行 id；查询显式过滤 deleted=0。

-- ---------------------------------------------------------------------------
-- 1. 扩展 PDF 批注：标注类型、PDF 附件、状态与几何扩展信息
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_annotation
    ADD COLUMN pdf_id          BIGINT UNSIGNED NULL AFTER paper_id,
    ADD COLUMN annotation_type VARCHAR(32)     NOT NULL DEFAULT 'HIGHLIGHT' AFTER pdf_id,
    ADD COLUMN status          VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE' AFTER color,
    ADD COLUMN extra           JSON            NULL AFTER rects,
    ADD KEY idx_annotation_type (paper_id, user_id, annotation_type, deleted);

-- ---------------------------------------------------------------------------
-- 2. 标注文本锚点：页码、页面尺寸、前后文、字符偏移与文件哈希
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_annotation_anchor (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    annotation_id     BIGINT UNSIGNED NOT NULL,
    page_number       INT             NOT NULL,
    page_width        DECIMAL(10, 2)  NULL,
    page_height       DECIMAL(10, 2)  NULL,
    coordinate_system VARCHAR(32)     NOT NULL DEFAULT 'NORMALIZED',
    rects             JSON            NULL,
    selected_text     TEXT            NULL,
    prefix_text       VARCHAR(500)    NULL,
    suffix_text       VARCHAR(500)    NULL,
    text_offset_start INT             NULL,
    text_offset_end   INT             NULL,
    pdf_file_hash     VARCHAR(128)    NULL,
    anchor_version    INT             NOT NULL DEFAULT 1,
    ocr_text          TEXT            NULL,
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted           BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_annotation_anchor (annotation_id, deleted),
    KEY idx_annotation_anchor_page (page_number)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '标注文本锚点';

-- ---------------------------------------------------------------------------
-- 3. 论文笔记与独立笔记（content_json 为 TipTap/ProseMirror 文档 JSON）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_note (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id      BIGINT UNSIGNED NOT NULL,
    paper_id     BIGINT UNSIGNED NULL COMMENT '独立笔记为空',
    title        VARCHAR(500)    NOT NULL,
    note_type    VARCHAR(32)     NOT NULL DEFAULT 'PAPER',
    content_json LONGTEXT        NULL,
    template_id  VARCHAR(64)     NULL,
    tags         JSON            NULL,
    version      INT             NOT NULL DEFAULT 0,
    created_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by   BIGINT UNSIGNED NULL,
    updated_by   BIGINT UNSIGNED NULL,
    deleted      BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_note_user_paper (user_id, paper_id, note_type, deleted),
    KEY idx_note_user_updated (user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '论文笔记与独立笔记';

-- ---------------------------------------------------------------------------
-- 4. 笔记与标注引用关系
-- ---------------------------------------------------------------------------
CREATE TABLE biz_note_annotation_ref (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    note_id       BIGINT UNSIGNED NOT NULL,
    annotation_id BIGINT UNSIGNED NOT NULL,
    sort_order    INT             NOT NULL DEFAULT 0,
    invalidated   TINYINT         NOT NULL DEFAULT 0 COMMENT '来源标注删除后置 1，引用保留并标记失效',
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted       BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_note_annotation_ref (note_id, annotation_id, deleted),
    KEY idx_note_ref_annotation (annotation_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '笔记标注引用';

-- ---------------------------------------------------------------------------
-- 5. 笔记关联对象（论文 / 其他笔记 / 标注）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_note_relation (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    note_id     BIGINT UNSIGNED NOT NULL,
    target_type VARCHAR(32)     NOT NULL COMMENT 'PAPER / NOTE / ANNOTATION',
    target_id   BIGINT UNSIGNED NOT NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted     BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_note_relation (note_id, target_type, target_id, deleted),
    KEY idx_note_relation_target (target_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '笔记关联对象';

-- ---------------------------------------------------------------------------
-- 6. PDF 用户书签
-- ---------------------------------------------------------------------------
CREATE TABLE biz_pdf_bookmark (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id       BIGINT UNSIGNED NOT NULL,
    user_id        BIGINT UNSIGNED NOT NULL,
    page_number    INT             NOT NULL,
    position_ratio DECIMAL(8, 5)   NULL COMMENT '页内纵向位置比例 0-1',
    title          VARCHAR(255)    NOT NULL,
    sort_order     INT             NOT NULL DEFAULT 0,
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted        BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_bookmark_paper_user (paper_id, user_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'PDF 用户书签';

-- ---------------------------------------------------------------------------
-- 7. 用户自定义阅读大纲
-- ---------------------------------------------------------------------------
CREATE TABLE biz_user_outline (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id      BIGINT UNSIGNED NOT NULL,
    user_id       BIGINT UNSIGNED NOT NULL,
    parent_id     BIGINT UNSIGNED NOT NULL DEFAULT 0,
    title         VARCHAR(255)    NOT NULL,
    page_number   INT             NULL,
    annotation_id BIGINT UNSIGNED NULL,
    sort_order    INT             NOT NULL DEFAULT 0,
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted       BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_user_outline_paper (paper_id, user_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户阅读大纲';

-- ---------------------------------------------------------------------------
-- 8. 索引标注与 AI 问答关联
-- ---------------------------------------------------------------------------
CREATE TABLE biz_annotation_ai_ref (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    annotation_id       BIGINT UNSIGNED NOT NULL,
    conversation_id     BIGINT UNSIGNED NOT NULL,
    question_message_id BIGINT UNSIGNED NULL,
    answer_message_id   BIGINT UNSIGNED NULL,
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted             BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_annotation_ai_annotation (annotation_id, deleted),
    KEY idx_annotation_ai_conversation (conversation_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '索引标注与 AI 问答关联';

-- ---------------------------------------------------------------------------
-- 9. 会话补充论文归属：阅读器 AI 会话绑定单篇论文
-- ---------------------------------------------------------------------------
ALTER TABLE biz_conversation
    ADD COLUMN paper_id BIGINT UNSIGNED NULL AFTER project_id,
    ADD KEY idx_biz_conversation_paper (user_id, paper_id, updated_at);

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_annotation_anchor
    ADD CONSTRAINT fk_annotation_anchor_annotation FOREIGN KEY (annotation_id) REFERENCES biz_paper_annotation (id);

ALTER TABLE biz_paper_note
    ADD CONSTRAINT fk_paper_note_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_paper_note_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);

ALTER TABLE biz_note_annotation_ref
    ADD CONSTRAINT fk_note_ref_note FOREIGN KEY (note_id) REFERENCES biz_paper_note (id),
    ADD CONSTRAINT fk_note_ref_annotation FOREIGN KEY (annotation_id) REFERENCES biz_paper_annotation (id);

ALTER TABLE biz_note_relation
    ADD CONSTRAINT fk_note_relation_note FOREIGN KEY (note_id) REFERENCES biz_paper_note (id);

ALTER TABLE biz_pdf_bookmark
    ADD CONSTRAINT fk_bookmark_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_bookmark_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_user_outline
    ADD CONSTRAINT fk_user_outline_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_user_outline_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_annotation_ai_ref
    ADD CONSTRAINT fk_annotation_ai_annotation FOREIGN KEY (annotation_id) REFERENCES biz_paper_annotation (id),
    ADD CONSTRAINT fk_annotation_ai_conversation FOREIGN KEY (conversation_id) REFERENCES biz_conversation (id);

ALTER TABLE biz_conversation
    ADD CONSTRAINT fk_biz_conversation_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id);
