-- 单篇论文图谱审核语义调整：审核通过后正式图谱不再保留待确认标记
-- 仅清理历史正式图谱数据，不修改草稿表（草稿仍保留待确认标注供人工核对）

UPDATE biz_paper_graph_formal_node
SET needs_confirmation = 0
WHERE needs_confirmation <> 0 AND deleted = 0;

UPDATE biz_paper_graph_formal_relation
SET needs_confirmation = 0
WHERE needs_confirmation <> 0 AND deleted = 0;

UPDATE biz_paper_graph_formal_evidence
SET needs_confirmation = 0
WHERE needs_confirmation <> 0 AND deleted = 0;
