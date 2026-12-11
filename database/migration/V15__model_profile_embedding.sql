-- ---------------------------------------------------------------------------
-- BYOK 向量模型：允许把某条档案同时用作检索向量（Embedding）来源。
-- 仅支持提供 OpenAI 兼容 /embeddings 的服务（如百炼 text-embedding-v4）；
-- 每用户最多一条档案生效，切换后必须重建已有文献的向量。
-- ---------------------------------------------------------------------------
ALTER TABLE biz_model_profile
    ADD COLUMN embedding_model_name VARCHAR(128) NULL COMMENT '向量模型名，如 text-embedding-v4' AFTER model_name,
    ADD COLUMN embedding_dim INT NULL COMMENT '向量维度，必须与服务端返回一致' AFTER embedding_model_name,
    ADD COLUMN use_for_embedding TINYINT(1) NOT NULL DEFAULT 0 COMMENT '1=用作检索向量来源' AFTER is_default;
