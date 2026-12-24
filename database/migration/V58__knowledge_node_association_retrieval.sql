-- ---------------------------------------------------------------------------
-- 跨论文关联检索优化：
-- 在现有候选论文表 biz_reference_paper 上增量增加「知识节点关联」结果字段，
-- 用于保存 A/B/C/D 关联类型、综合评分、推荐等级、对应核心知识节点、双方证据、
-- 证据完整程度、验证状态和 AI 判定快照；不新建重复候选表，不修改历史数据。
-- ---------------------------------------------------------------------------

ALTER TABLE biz_reference_paper
    ADD COLUMN connection_type VARCHAR(8) NULL
        COMMENT '跨论文关联类型：A 相同具体知识实体 / B 同一知识体系成员 / C 版本变体 / D 相同研究问题其他技术路线' AFTER relevance_type,
    ADD COLUMN association_score DECIMAL(5, 2) NULL
        COMMENT '知识节点关联综合评分（0-100，按配置权重计算）' AFTER connection_type,
    ADD COLUMN recommendation_level VARCHAR(16) NULL
        COMMENT '推荐等级：HIGH / MEDIUM / SUPPLEMENT / NOT_RECOMMENDED' AFTER association_score,
    ADD COLUMN matched_knowledge_node_id BIGINT UNSIGNED NULL
        COMMENT '对应的核心论文正式图谱知识节点 ID' AFTER recommendation_level,
    ADD COLUMN matched_knowledge_node_title VARCHAR(255) NULL
        COMMENT '对应的核心论文知识节点标题' AFTER matched_knowledge_node_id,
    ADD COLUMN matched_knowledge_node_type VARCHAR(64) NULL
        COMMENT '对应的核心论文知识节点类型' AFTER matched_knowledge_node_title,
    ADD COLUMN association_reason TEXT NULL
        COMMENT 'AI 关联推荐理由（技术异同与关联解释）' AFTER matched_knowledge_node_type,
    ADD COLUMN core_evidence TEXT NULL
        COMMENT '核心论文知识节点原文证据摘要' AFTER association_reason,
    ADD COLUMN candidate_evidence TEXT NULL
        COMMENT '候选论文原文/摘要证据摘要' AFTER core_evidence,
    ADD COLUMN evidence_completeness VARCHAR(16) NULL
        COMMENT '证据完整程度：FULL_TEXT / ABSTRACT_ONLY / TITLE_ONLY / NONE' AFTER candidate_evidence,
    ADD COLUMN verification_status VARCHAR(24) NULL
        COMMENT '关联验证状态：CONFIRMED / PENDING_VERIFY / NOT_VERIFIED' AFTER evidence_completeness,
    ADD COLUMN association_snapshot JSON NULL
        COMMENT 'AI 关联判定完整快照（维度分、原始输出、模型、任务）' AFTER verification_status,
    ADD COLUMN association_updated_at DATETIME(3) NULL
        COMMENT '最近一次关联判定时间' AFTER association_snapshot,
    ADD KEY idx_reference_association (project_id, core_paper_id, deleted, connection_type, association_score),
    ADD KEY idx_reference_matched_node (project_id, core_paper_id, matched_knowledge_node_id, deleted);

-- 扩展候选来源说明：除 REFERENCE / CITING / MANUAL 外，新增 KNOWLEDGE（基于知识节点多路检索）
ALTER TABLE biz_reference_paper
    MODIFY COLUMN source_type VARCHAR(16) NOT NULL DEFAULT 'REFERENCE'
        COMMENT '候选来源方向：REFERENCE / CITING / MANUAL / KNOWLEDGE';
