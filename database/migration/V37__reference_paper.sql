-- ---------------------------------------------------------------------------
-- 阶段 2：引用论文自动获取模块（GROBID 参考文献提取入库）
-- 1. 新建 biz_reference_paper 保存核心论文的直接参考文献（与旧 biz_paper_reference 语义隔离，不读写旧表）。
-- 2. 文献记录包含后续阶段所需的匹配/推荐/下载状态字段，本阶段仅写入提取字段与默认状态。
-- 3. 下载任务表与任务明细表在后续阶段新增，文献记录与下载任务分离。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_reference_paper (
    id                        BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id                BIGINT UNSIGNED NOT NULL COMMENT '所属项目',
    core_paper_id             BIGINT UNSIGNED NOT NULL COMMENT '核心论文 biz_paper.id',
    reference_index           INT             NOT NULL COMMENT 'GROBID 提取顺序（从 1 开始）',
    tei_id                    VARCHAR(64)     NULL COMMENT 'TEI biblStruct 的 xml:id（如 b0），用于关联正文引用上下文',
    title                     VARCHAR(1000)   NULL COMMENT '参考文献标题（缺失为空）',
    authors                   JSON            NULL COMMENT '作者展示名列表',
    year                      INT             NULL COMMENT '出版年份',
    doi                       VARCHAR(255)    NULL COMMENT 'DOI',
    journal                   VARCHAR(500)    NULL COMMENT '期刊/会议/出版载体',
    abstract_text             TEXT            NULL COMMENT '摘要（后续检索阶段补充）',
    reference_text            TEXT            NULL COMMENT 'GROBID 返回的原始参考文献文本',
    citation_context          JSON            NULL COMMENT '正文引用上下文句子列表',
    match_status              VARCHAR(32)     NOT NULL DEFAULT 'UNMATCHED' COMMENT 'UNMATCHED / CANDIDATE / MATCHED / FAILED',
    match_confidence          VARCHAR(16)     NULL COMMENT 'HIGH / MEDIUM / LOW',
    match_source              VARCHAR(32)     NULL COMMENT '匹配来源（CROSSREF / OPENALEX / SEMANTIC_SCHOLAR 等）',
    external_id               VARCHAR(128)    NULL COMMENT '外部来源标识（如 OpenAlex ID）',
    importance_level          VARCHAR(16)     NULL COMMENT 'CORE / IMPORTANT / NORMAL',
    importance_score          DECIMAL(5, 2)   NULL COMMENT 'AI 重要程度得分',
    citation_type             VARCHAR(64)     NULL COMMENT '引用类型',
    recommendation_reason     VARCHAR(2000)   NULL COMMENT '推荐理由',
    recommendation_confidence VARCHAR(16)     NULL COMMENT 'HIGH / MEDIUM / LOW',
    download_status           VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / DOWNLOADING / SUCCESS / NO_OPEN_ACCESS / SUBSCRIPTION_REQUIRED / DOWNLOAD_FAILED / INVALID_PDF / MANUAL_UPLOADED',
    file_id                   BIGINT UNSIGNED NULL COMMENT '获取到的 PDF 对应 biz_file.id',
    file_path                 VARCHAR(1000)   NULL COMMENT '相对存储路径',
    file_source               VARCHAR(64)     NULL COMMENT '文件来源',
    version_type              VARCHAR(32)     NULL COMMENT 'PUBLISHER / REPOSITORY / PREPRINT',
    failure_reason            VARCHAR(1000)   NULL COMMENT '失败原因',
    created_at                DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by                BIGINT UNSIGNED NULL,
    updated_by                BIGINT UNSIGNED NULL,
    version                   INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted                   BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_reference_paper_index (project_id, core_paper_id, reference_index, deleted),
    KEY idx_reference_paper_core (project_id, core_paper_id, deleted, reference_index),
    KEY idx_reference_paper_doi (project_id, core_paper_id, doi, deleted),
    KEY idx_reference_paper_download (project_id, download_status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '核心论文直接参考文献记录';
