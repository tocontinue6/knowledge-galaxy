-- DOI / 标识符导入的文献记录归属文件夹：无全文文献也需要在对应文件夹中可检索与展示。
-- 约定与全库一致：主键 BIGINT UNSIGNED；软删除 deleted = 本行 id；查询显式过滤 deleted = 0。

ALTER TABLE biz_project_paper
    ADD COLUMN folder_id BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '导入目标文件夹（0=根目录）' AFTER paper_id,
    ADD KEY idx_biz_project_paper_folder (project_id, folder_id, deleted);
