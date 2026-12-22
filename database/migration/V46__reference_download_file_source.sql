-- ---------------------------------------------------------------------------
-- 阶段 6：引用论文单篇 PDF 下载
-- 复用 biz_file 记录下载文件，补充来源、版本与关联引用文献字段（§2.6）。
-- 仅增量加列，既有上传文件默认 source=UPLOAD。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_file
    ADD COLUMN source VARCHAR(32) NOT NULL DEFAULT 'UPLOAD' COMMENT '文件来源：UPLOAD / REFERENCE_DOWNLOAD' AFTER process_status,
    ADD COLUMN version_type VARCHAR(32) NULL COMMENT '引用论文版本类型：PUBLISHER / REPOSITORY / PREPRINT' AFTER source,
    ADD COLUMN reference_paper_id BIGINT UNSIGNED NULL COMMENT '关联 biz_reference_paper.id（引用论文下载文件）' AFTER version_type,
    ADD KEY idx_biz_file_reference_paper (reference_paper_id),
    ADD KEY idx_biz_file_checksum_source (project_id, checksum, source);
