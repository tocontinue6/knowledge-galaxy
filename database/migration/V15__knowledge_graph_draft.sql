-- ---------------------------------------------------------------------------
-- 知识图谱草稿链路：AI 抽取后直接生成候选节点与候选关系。
-- 只新增可空列与索引，不改历史列、不删数据，存量记录保持原有语义。
-- ---------------------------------------------------------------------------

-- 1. 知识去重标记：dedup_key 仅用于预筛，是否重复由标题/内容/模型共同判定。
--    dedup_status：NULL=未评估，UNIQUE=独立，POSSIBLE_DUP=疑似重复，CONFIRMED_DUP=确认重复（仍待人工合并）。
ALTER TABLE biz_knowledge_item
    ADD COLUMN dedup_key       VARCHAR(64)     NULL COMMENT '标题归一化哈希，仅用于去重预筛' AFTER tags,
    ADD COLUMN duplicate_of_id BIGINT UNSIGNED NULL COMMENT '疑似/确认重复时指向项目内已有知识' AFTER dedup_key,
    ADD COLUMN dedup_status    VARCHAR(16)     NULL COMMENT 'UNIQUE / POSSIBLE_DUP / CONFIRMED_DUP；NULL 表示未评估' AFTER duplicate_of_id,
    ADD KEY idx_knowledge_dedup (project_id, dedup_key),
    ADD KEY idx_knowledge_duplicate_of (duplicate_of_id);

-- 2. 关系证据定位：每条 AI 关系都必须能回跳到原文页码或原文块。
ALTER TABLE biz_knowledge_relation
    ADD COLUMN evidence_page     INT             NULL COMMENT '证据所在物理页码' AFTER evidence_text,
    ADD COLUMN evidence_chunk_id BIGINT UNSIGNED NULL COMMENT '证据所在原文块 ID' AFTER evidence_page,
    ADD COLUMN judgment_type     VARCHAR(16)     NULL COMMENT 'EXPLICIT / INFERRED' AFTER evidence_chunk_id,
    ADD KEY idx_relation_evidence_chunk (evidence_chunk_id);

-- 3. 图谱版本发布状态：审核通过（APPROVED）不等于已发布，
--    只有发布快照（PUBLISHED）中的节点与关系才属于正式图谱。
ALTER TABLE biz_knowledge_graph_version
    ADD COLUMN publish_status VARCHAR(16)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PUBLISHED',
    ADD COLUMN published_at   DATETIME(3)     NULL,
    ADD COLUMN published_by   BIGINT UNSIGNED NULL,
    ADD KEY idx_graph_version_publish (project_id, publish_status);

-- 4. 任务阶段：KNOWLEDGE_GRAPH 按抽取 → 去重 → 关系生成分阶段执行，
--    current_stage 记录最后完成的阶段，失败重试时从未完成阶段继续。
ALTER TABLE biz_task
    ADD COLUMN current_stage VARCHAR(32) NULL COMMENT '最后完成阶段：EXTRACTING / DEDUPING / RELATING / COMPLETED' AFTER status,
    ADD KEY idx_task_project_paper (project_id, task_type, business_id, status);
