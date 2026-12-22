-- Zotero 集成 P0：统一批注模型扩展（基于 V3 biz_paper_annotation，复用 V35 已加的 pdf_id / annotation_type / status / extra 列）
-- 约定与 V1/V3/V35 一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted = 本行 id；查询显式过滤 deleted = 0。
-- 说明：V35 新增的其余表（锚点/笔记/书签/大纲/AI 引用等）本期弃用，不读不写，保留不动。

ALTER TABLE biz_paper_annotation
    ADD COLUMN source                VARCHAR(32)  NOT NULL DEFAULT 'LOCAL' COMMENT '来源：LOCAL / ZOTERO',
    ADD COLUMN sync_status           VARCHAR(32)  NOT NULL DEFAULT 'LOCAL_ONLY' COMMENT '同步状态：LOCAL_ONLY / SYNCED / REMOTE_DELETED / SYNC_FAILED / CONFLICT',
    ADD COLUMN tags                  JSON         NULL COMMENT '批注标签',
    ADD COLUMN page_width            DECIMAL(10, 2) NULL COMMENT '定位时的页面宽度（PDF pt）',
    ADD COLUMN page_height           DECIMAL(10, 2) NULL COMMENT '定位时的页面高度（PDF pt）',
    ADD COLUMN prefix_text           VARCHAR(500) NULL COMMENT '选中文本前文锚点',
    ADD COLUMN suffix_text           VARCHAR(500) NULL COMMENT '选中文本后文锚点',
    ADD COLUMN text_offset_start     INT          NULL COMMENT '文本层字符偏移起点',
    ADD COLUMN text_offset_end       INT          NULL COMMENT '文本层字符偏移终点',
    ADD COLUMN pdf_file_hash         VARCHAR(128) NULL COMMENT '定位依据的 PDF 文件哈希',
    ADD COLUMN annotation_sort_index VARCHAR(128) NULL COMMENT '外部批注排序键（Zotero annotationSortIndex）',
    ADD KEY idx_annotation_source (paper_id, user_id, source, deleted),
    ADD KEY idx_annotation_sort (paper_id, user_id, page_number, annotation_sort_index);
