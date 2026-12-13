-- ---------------------------------------------------------------------------
-- 多类型知识图谱统一数据模型（第一步页面框架之后的数据底座扩展）：
-- 1. 知识实体补充别名/标准名称，实体类型在应用层集中注册与校验；
-- 2. 知识来源表扩展为「论文提及 + 原文证据」统一表：
--    既可记录实体在多篇论文中的出现位置，也可记录一条关系对应的多条证据；
-- 3. 只新增可空列 / 放宽可空约束，不改历史列语义、不删数据。
--
-- 图谱类型（overview / literature / experiment / method / conclusion）不落库：
-- 节点与关系通过实体类型映射归属到多个视图，避免复制实体数据。
-- ---------------------------------------------------------------------------

-- 1. 实体别名或标准名称：同一实体的规范化名称，便于跨论文复用与检索
ALTER TABLE biz_knowledge_item
    ADD COLUMN alias VARCHAR(255) NULL COMMENT '别名或标准名称' AFTER title;

-- 2. 来源证据统一表：
--    knowledge_id 可空，relation_id 非空时表示该证据支撑一条知识关系；
--    两者都为空视为无效数据，由应用层校验，不使用数据库 CHECK 约束以兼容旧数据。
--    review_status：NULL = 历史数据未单独评估；PENDING / APPROVED / REJECTED = 显式审核状态。
ALTER TABLE biz_knowledge_source
    MODIFY COLUMN knowledge_id BIGINT UNSIGNED NULL COMMENT '关联知识实体 ID；关系证据时为空',
    ADD COLUMN relation_id   BIGINT UNSIGNED NULL COMMENT '关联知识关系 ID；实体提及或实体证据时为空' AFTER knowledge_id,
    ADD COLUMN section       VARCHAR(255)    NULL COMMENT '出现章节编号或标题' AFTER page_number,
    ADD COLUMN mention_type  VARCHAR(32)     NULL COMMENT '提及类型：DEFINITION / USAGE / RESULT / SUPPORT / REFUTE / CONTEXT' AFTER section,
    ADD COLUMN evidence_type VARCHAR(32)     NULL COMMENT '证据类型：EXPLICIT / INFERRED / RESULT / QUOTE' AFTER mention_type,
    ADD COLUMN confidence    DECIMAL(4, 3)   NULL COMMENT '抽取或证据置信度' AFTER evidence_text,
    ADD COLUMN review_status VARCHAR(32)     NULL COMMENT 'NULL=未单独评估；PENDING / APPROVED / REJECTED' AFTER confidence,
    ADD KEY idx_biz_knowledge_source_relation (relation_id),
    ADD KEY idx_biz_knowledge_source_review (review_status);

ALTER TABLE biz_knowledge_source COMMENT = '知识论文提及与原文证据';
