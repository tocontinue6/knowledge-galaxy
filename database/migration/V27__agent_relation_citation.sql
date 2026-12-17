-- ---------------------------------------------------------------------------
-- Agent 关系引用：回答可以把已审核关系作为引用对象，并在前端跳转到图谱。
-- 只新增可空列与索引，存量引用保持 CHUNK 语义，无需数据回填。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_citation
    ADD COLUMN relation_id   BIGINT UNSIGNED NULL COMMENT '关系引用时指向 biz_knowledge_relation' AFTER chunk_id,
    ADD COLUMN evidence_type VARCHAR(16) NOT NULL DEFAULT 'CHUNK' COMMENT 'CHUNK / RELATION' AFTER relation_id,
    ADD KEY idx_citation_relation (relation_id);

ALTER TABLE biz_citation
    ADD CONSTRAINT fk_biz_citation_relation
        FOREIGN KEY (relation_id) REFERENCES biz_knowledge_relation (id);
