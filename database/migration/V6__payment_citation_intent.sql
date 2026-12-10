-- 第六批能力：套餐支付订单、引用意图语义分析

-- ---------------------------------------------------------------------------
-- 1. 套餐支付订单：下单 -> 收银台 -> 支付成功 -> 开通套餐
-- ---------------------------------------------------------------------------
CREATE TABLE biz_payment_order (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    order_no       VARCHAR(64)   NOT NULL COMMENT '业务订单号',
    user_id        BIGINT UNSIGNED NOT NULL,
    plan_id        BIGINT UNSIGNED NOT NULL,
    plan_name      VARCHAR(100)  NOT NULL,
    amount         DECIMAL(10, 2) NOT NULL DEFAULT 0.00,
    payment_method VARCHAR(32)   NOT NULL DEFAULT 'SANDBOX' COMMENT 'SANDBOX 为沙箱网关',
    status         VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / PAID / CANCELLED',
    cashier_url    VARCHAR(500)  NULL COMMENT '收银台地址',
    transaction_id VARCHAR(64)   NULL COMMENT '支付流水号',
    paid_at        DATETIME(3)   NULL,
    created_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted        BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_order_no (order_no, deleted),
    KEY idx_payment_order_user (user_id, status, deleted),
    KEY idx_payment_order_plan (plan_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 套餐支付订单';

-- ---------------------------------------------------------------------------
-- 2. 引用意图语义分析：AI 判断引用目的、关系与依据
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_reference
    ADD COLUMN citation_intent VARCHAR(32)   NULL COMMENT 'BACKGROUND/METHOD/COMPARISON/DATASET/SUPPORT/CRITIQUE' AFTER raw_text,
    ADD COLUMN relation_type   VARCHAR(32)   NULL COMMENT 'SUPPORTS/EXTENDS/CONTRASTS/APPLIES' AFTER citation_intent,
    ADD COLUMN analysis_text   TEXT          NULL COMMENT 'AI 归纳的引用目的说明' AFTER relation_type,
    ADD COLUMN evidence_page   INT           NULL COMMENT '依据所在物理页' AFTER analysis_text,
    ADD COLUMN evidence_text   VARCHAR(2000) NULL COMMENT '依据原文片段' AFTER evidence_page,
    ADD COLUMN confidence      DECIMAL(3, 2) NULL COMMENT '模型置信度 0-1' AFTER evidence_text,
    ADD COLUMN analysis_status VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / ANALYZED' AFTER confidence,
    ADD COLUMN analyzed_at     DATETIME(3)   NULL AFTER analysis_status,
    ADD COLUMN analyzed_by     BIGINT UNSIGNED NULL AFTER analyzed_at;

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_payment_order
    ADD CONSTRAINT fk_payment_order_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_payment_order_plan FOREIGN KEY (plan_id) REFERENCES biz_ai_plan (id);

ALTER TABLE biz_paper_reference
    ADD CONSTRAINT fk_paper_reference_analyzed_by FOREIGN KEY (analyzed_by) REFERENCES sys_user (id);
