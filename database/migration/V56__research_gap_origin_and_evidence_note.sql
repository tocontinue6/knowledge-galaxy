-- 科研空白分析：区分作者明确提出与 AI 综合推断，并记录证据与文献覆盖限制提示
ALTER TABLE biz_research_gap
    ADD COLUMN origin VARCHAR(32) NULL COMMENT '候选空白来源：AUTHOR_EXPLICIT 作者明确提出 / AI_INFERENCE AI 综合推断' AFTER gap_type,
    ADD COLUMN evidence_note VARCHAR(1000) NULL COMMENT '证据与文献覆盖限制提示' AFTER confidence;
