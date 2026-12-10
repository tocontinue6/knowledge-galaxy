-- 第五批能力：科研分析报告与版本、小组申请审核时限提醒

-- ---------------------------------------------------------------------------
-- 1. AI 科研分析报告：单篇分析 / 多文献比较 / 学习路径统一归档
-- ---------------------------------------------------------------------------
CREATE TABLE biz_analysis_report (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     BIGINT UNSIGNED NOT NULL COMMENT '报告归属用户',
    project_id  BIGINT UNSIGNED NULL COMMENT '所属项目，个人文献分析可为空',
    report_type VARCHAR(32)   NOT NULL COMMENT 'PAPER_ANALYSIS / PAPER_COMPARE / LEARNING_PATH',
    title       VARCHAR(255)  NOT NULL,
    source_ids  VARCHAR(1000) NULL COMMENT 'JSON 数组：关联论文或知识节点 ID',
    content     LONGTEXT      NOT NULL COMMENT '报告内容 JSON',
    remark      TEXT          NULL COMMENT '用户批注',
    status      VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE',
    model_name  VARCHAR(100)  NULL,
    version     INT           NOT NULL DEFAULT 1 COMMENT '业务版本号，非乐观锁列',
    created_at  DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by  BIGINT UNSIGNED NULL,
    updated_by  BIGINT UNSIGNED NULL,
    deleted     BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_report_user_type (user_id, report_type, deleted),
    KEY idx_report_project (project_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 科研分析报告';

CREATE TABLE biz_analysis_report_version (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    report_id   BIGINT UNSIGNED NOT NULL,
    version     INT          NOT NULL COMMENT '业务版本号，非乐观锁列',
    title       VARCHAR(255) NOT NULL,
    content     LONGTEXT     NOT NULL,
    change_note VARCHAR(500) NULL COMMENT '本次修改说明',
    created_by  BIGINT UNSIGNED NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_report_version (report_id, version),
    KEY idx_report_version_report (report_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 科研分析报告版本（只追加历史）';

-- ---------------------------------------------------------------------------
-- 2. 加入申请审核时限：截止时间与提醒时间
-- ---------------------------------------------------------------------------
ALTER TABLE biz_group_application
    ADD COLUMN deadline_at DATETIME NULL COMMENT '审核截止时间' AFTER reviewed_at,
    ADD COLUMN reminded_at DATETIME NULL COMMENT '审核时限提醒发送时间' AFTER deadline_at,
    ADD KEY idx_application_deadline (status, deadline_at);

-- 存量待审核申请按默认 7 天时限补齐，避免升级后全部立即触发提醒
UPDATE biz_group_application
SET deadline_at = DATE_ADD(created_at, INTERVAL 7 DAY)
WHERE status = 'PENDING' AND deadline_at IS NULL;

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_analysis_report
    ADD CONSTRAINT fk_analysis_report_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_analysis_report_project FOREIGN KEY (project_id) REFERENCES biz_project (id);

ALTER TABLE biz_analysis_report_version
    ADD CONSTRAINT fk_report_version_report FOREIGN KEY (report_id) REFERENCES biz_analysis_report (id);
