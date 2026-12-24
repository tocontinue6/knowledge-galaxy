-- 第五十批：统一 AI 助手 —— 阅读器本地历史迁移幂等键与消息选区上下文
-- V35 已为 biz_conversation 增加 paper_id 与索引，本脚本只补缺失列，不改历史数据。

ALTER TABLE biz_conversation
    ADD COLUMN source_key VARCHAR(128) NULL
        COMMENT '外部来源幂等键（如阅读器本地历史迁移）' AFTER paper_id,
    ADD UNIQUE KEY uk_biz_conversation_source (user_id, source_key, deleted);

ALTER TABLE biz_message
    ADD COLUMN context_json TEXT NULL
        COMMENT '用户消息选区上下文 JSON（paperId/pageFrom/pageTo/selectionText）' AFTER content;
