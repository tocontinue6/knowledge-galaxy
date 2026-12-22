-- 项目文献页文件夹树同步核心论文目录与关联文献目录
ALTER TABLE biz_file_folder
    ADD COLUMN folder_type VARCHAR(32) NOT NULL DEFAULT 'CUSTOM'
        COMMENT '目录类型：CUSTOM / CORE_PAPER / RELATED_LITERATURE' AFTER sort_order,
    ADD COLUMN core_paper_id BIGINT UNSIGNED NULL
        COMMENT '系统目录归属核心论文 id（CORE_PAPER / RELATED_LITERATURE）' AFTER folder_type,
    ADD KEY idx_biz_file_folder_core (project_id, folder_type, core_paper_id);
