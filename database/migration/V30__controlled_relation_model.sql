-- ---------------------------------------------------------------------------
-- 阶段 2：关系模型收敛
-- 1. 备份旧关系记录为独立快照表：只复制、不删除原记录、不改变旧数据语义。
-- 2. 为关系表增加模型/类别标记列，隔离旧多图谱关系与新版受控语义关联。
--
-- 新版受控关系（《单篇研究论文知识图谱设计规范 V1.0》§6）：
--   - 层级归属（HIERARCHY）：论文 → 四大板块 → 具体知识 → 更细知识；
--   - 重要语义关联（SEMANTIC）：支撑 / 使用 / 验证 / 支持 / 改进 / 比较。
-- 存量旧 28 类关系保留原 relation_type，不强行转换，统一标记为 LEGACY。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_knowledge_relation_legacy_backup LIKE biz_knowledge_relation;

INSERT INTO biz_knowledge_relation_legacy_backup
SELECT src.*
FROM biz_knowledge_relation src
WHERE NOT EXISTS (
    SELECT 1
    FROM biz_knowledge_relation_legacy_backup backup
    WHERE backup.id = src.id
);

ALTER TABLE biz_knowledge_relation
    ADD COLUMN relation_model VARCHAR(16) NOT NULL DEFAULT 'LEGACY'
        COMMENT '关系模型：CONTROLLED=新版受控语义关联 / LEGACY=旧多图谱关系（兼容保留）' AFTER relation_type,
    ADD COLUMN relation_kind VARCHAR(16) NULL
        COMMENT '关系类别：HIERARCHY / SEMANTIC / LEGACY（旧记录）' AFTER relation_model,
    ADD KEY idx_relation_model (project_id, relation_model, deleted);

UPDATE biz_knowledge_relation
SET relation_kind = 'LEGACY'
WHERE relation_kind IS NULL
  AND relation_model = 'LEGACY';
