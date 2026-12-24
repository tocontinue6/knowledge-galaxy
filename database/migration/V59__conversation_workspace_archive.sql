-- 第五十九批：科研助手历史对话栏改造 —— 会话归档标记与工作区查询索引
-- 历史会话的 project_id 归属保持不变，本脚本仅新增归档列与索引，不批量修改历史数据。

ALTER TABLE biz_conversation
    ADD COLUMN archived TINYINT NOT NULL DEFAULT 0
        COMMENT '是否归档：1 归档，0 正常' AFTER is_favorite,
    ADD KEY idx_biz_conversation_archive (user_id, archived, updated_at);
