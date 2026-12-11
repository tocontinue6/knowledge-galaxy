-- 第二十一批：P6 商业化与用量 —— 平台模型目录、账单项目与倍率快照
-- 约定与 V1 一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted=本行 id；唯一键带 deleted；
-- 时间 DATETIME(3) 存 UTC；价格单位为「微分 / 千 token」，倍率用万分比表达（10000=1 倍）。

-- ---------------------------------------------------------------------------
-- 1. 平台模型目录：管理员维护，按 model_name 关联平台默认模型，用于展示与计费参数
-- ---------------------------------------------------------------------------
CREATE TABLE biz_model_catalog (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_name          VARCHAR(128) NOT NULL COMMENT '模型 ID，与平台默认模型 chatModel 对应',
    display_name        VARCHAR(64)  NOT NULL COMMENT '面板展示名',
    provider            VARCHAR(32)  NOT NULL COMMENT 'bailian / deepseek / openai-compatible 等',
    capability_tags     VARCHAR(128) NULL COMMENT '能力标签，逗号分隔：reasoning,vision,tool,long-context',
    context_length      INT          NULL COMMENT '上下文长度（tokens），仅展示',
    input_price_micros  BIGINT       NOT NULL DEFAULT 0 COMMENT '每千输入 token 价格（微分）',
    output_price_micros BIGINT       NOT NULL DEFAULT 0 COMMENT '每千输出 token 价格（微分）',
    multiplier_bp       INT          NOT NULL DEFAULT 10000 COMMENT '倍率，万分比；10000=1 倍',
    free_flag           TINYINT      NOT NULL DEFAULT 0 COMMENT '1=限时免费，费用记 0',
    active              TINYINT      NOT NULL DEFAULT 1 COMMENT '1=启用，0=停用',
    sort_no             INT          NOT NULL DEFAULT 0,
    remark              VARCHAR(255) NULL,
    created_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by          BIGINT UNSIGNED NULL,
    updated_by          BIGINT UNSIGNED NULL,
    version             INT UNSIGNED NOT NULL DEFAULT 0,
    deleted             BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_model_catalog_model (model_name, deleted),
    KEY idx_model_catalog_active (active, deleted, sort_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '平台模型目录';

-- ---------------------------------------------------------------------------
-- 2. 运行用量补充：按项目统计与倍率快照（历史行 project_id 为空、倍率按 1 倍处理）
-- ---------------------------------------------------------------------------
ALTER TABLE biz_run_usage
    ADD COLUMN project_id BIGINT UNSIGNED NULL COMMENT '【业务键】所属项目，NULL=未绑定项目' AFTER user_id,
    ADD COLUMN multiplier_bp INT NOT NULL DEFAULT 10000 COMMENT '账单倍率快照，万分比' AFTER bill_source,
    ADD KEY idx_run_usage_project (project_id, created_at);
