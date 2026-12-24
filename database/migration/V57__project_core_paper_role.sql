-- 项目研究任务中的核心论文角色：与论文实体身份分离保存，切换核心论文不删除论文本体、旧核心及已有关系数据
CREATE TABLE IF NOT EXISTS biz_project_core_paper (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    project_id BIGINT UNSIGNED NOT NULL COMMENT '项目 ID',
    paper_id BIGINT UNSIGNED NOT NULL COMMENT '作为核心论文角色的论文 ID（biz_paper.id）',
    is_current TINYINT NOT NULL DEFAULT 0 COMMENT '是否为当前研究任务核心论文：1 是 / 0 否',
    set_by BIGINT UNSIGNED NULL COMMENT '最近一次设置为核心论文的用户 ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    created_by BIGINT UNSIGNED NULL,
    updated_by BIGINT UNSIGNED NULL,
    deleted BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_project_core_paper (project_id, paper_id, deleted),
    KEY idx_project_core_current (project_id, is_current, deleted),
    KEY idx_project_core_paper (project_id, paper_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '项目当前研究任务核心论文角色';
