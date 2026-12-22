-- ---------------------------------------------------------------------------
-- 阶段 3：学术检索（Crossref / OpenAlex / Semantic Scholar / Unpaywall）
-- 为 biz_reference_paper 增量补充开放获取、外部标识与检索候选快照字段。
-- 只增量加列，不修改/删除既有列与旧表。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_reference_paper
    ADD COLUMN oa_status            VARCHAR(32)   NULL COMMENT '开放获取状态（gold/green/hybrid/bronze/closed 等）' AFTER journal,
    ADD COLUMN oa_url               VARCHAR(1000) NULL COMMENT '最佳公开全文地址（优先 PDF）' AFTER oa_status,
    ADD COLUMN landing_page_url     VARCHAR(1000) NULL COMMENT '公开全文落地页地址' AFTER oa_url,
    ADD COLUMN oa_locations         JSON          NULL COMMENT '开放获取全文位置候选列表' AFTER landing_page_url,
    ADD COLUMN openalex_id          VARCHAR(64)   NULL COMMENT 'OpenAlex 标识（如 W...）' AFTER match_source,
    ADD COLUMN semantic_scholar_id  VARCHAR(64)   NULL COMMENT 'Semantic Scholar paperId' AFTER openalex_id,
    ADD COLUMN search_candidate     JSON          NULL COMMENT '阶段 3 检索候选与核对证据快照' AFTER semantic_scholar_id;
