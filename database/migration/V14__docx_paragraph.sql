-- ---------------------------------------------------------------------------
-- S6 DOCX 段落级支持：分块记录段落序号与标题路径，引用可回跳到段落。
-- DOCX 不分页，biz_paper_page 只保留 1 页全文，供检索与回退上下文使用。
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_chunk
    ADD COLUMN heading_path VARCHAR(500) NULL COMMENT 'DOCX 标题路径，如 2 方法 > 2.1 数据' AFTER section_title,
    ADD COLUMN paragraph_index INT NULL COMMENT 'DOCX 段落序号（1 起）' AFTER heading_path;

ALTER TABLE biz_citation
    ADD COLUMN paragraph_index INT NULL COMMENT 'DOCX 段落序号（1 起）；PDF 引用为空' AFTER page_number;
