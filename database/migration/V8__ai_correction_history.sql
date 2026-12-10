-- 第八批能力：科研空白与知识抽取的人工纠错及历史记录

-- ---------------------------------------------------------------------------
-- 1. 科研空白：人工纠错标记
-- ---------------------------------------------------------------------------
ALTER TABLE biz_research_gap
    ADD COLUMN corrected_flag  TINYINT      NOT NULL DEFAULT 0 COMMENT '是否被人工校正' AFTER review_note,
    ADD COLUMN corrected_by    BIGINT UNSIGNED NULL AFTER corrected_flag,
    ADD COLUMN corrected_at    DATETIME(3)  NULL AFTER corrected_by,
    ADD COLUMN correction_note VARCHAR(500) NULL AFTER corrected_at;

-- ---------------------------------------------------------------------------
-- 2. 知识条目：人工纠错标记
-- ---------------------------------------------------------------------------
ALTER TABLE biz_knowledge_item
    ADD COLUMN corrected_flag  TINYINT      NOT NULL DEFAULT 0 COMMENT '是否被人工校正' AFTER review_note,
    ADD COLUMN corrected_by    BIGINT UNSIGNED NULL AFTER corrected_flag,
    ADD COLUMN corrected_at    DATETIME(3)  NULL AFTER corrected_by,
    ADD COLUMN correction_note VARCHAR(500) NULL AFTER corrected_at;

-- ---------------------------------------------------------------------------
-- 3. 通用 AI 结果纠错历史：科研空白与知识抽取共用
-- ---------------------------------------------------------------------------
CREATE TABLE biz_ai_correction_history (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    resource_type VARCHAR(32)  NOT NULL COMMENT 'RESEARCH_GAP / KNOWLEDGE',
    resource_id   BIGINT UNSIGNED NOT NULL COMMENT '【业务键】多态资源 ID，按 resource_type 解释',
    project_id    BIGINT UNSIGNED NULL,
    before_json   TEXT         NULL COMMENT '纠错前字段快照',
    after_json    TEXT         NULL COMMENT '纠错后字段快照',
    note          VARCHAR(500) NULL COMMENT '纠错说明',
    operator_id   BIGINT UNSIGNED NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_correction_resource (resource_type, resource_id, id),
    KEY idx_correction_project (project_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 结果人工纠错历史（只追加）';

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_research_gap
    ADD CONSTRAINT fk_research_gap_corrected_by FOREIGN KEY (corrected_by) REFERENCES sys_user (id);

ALTER TABLE biz_knowledge_item
    ADD CONSTRAINT fk_knowledge_item_corrected_by FOREIGN KEY (corrected_by) REFERENCES sys_user (id);

ALTER TABLE biz_ai_correction_history
    ADD CONSTRAINT fk_correction_history_project FOREIGN KEY (project_id) REFERENCES biz_project (id),
    ADD CONSTRAINT fk_correction_history_operator FOREIGN KEY (operator_id) REFERENCES sys_user (id);
