-- 第七批能力：支付宝真实支付接入、引用意图人工纠错

-- ---------------------------------------------------------------------------
-- 1. 支付订单：支付宝签名后的收银台 URL 可能超过 500 字符
-- ---------------------------------------------------------------------------
ALTER TABLE biz_payment_order
    MODIFY COLUMN cashier_url VARCHAR(2000) NULL COMMENT '收银台地址（支付宝为签名后的跳转 URL）';

-- ---------------------------------------------------------------------------
-- 2. 引用意图人工纠错：纠错人、时间、备注
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_reference
    ADD COLUMN corrected_flag TINYINT      NOT NULL DEFAULT 0 COMMENT '是否被人工校正' AFTER analyzed_by,
    ADD COLUMN corrected_by   BIGINT UNSIGNED NULL AFTER corrected_flag,
    ADD COLUMN corrected_at   DATETIME(3)  NULL AFTER corrected_by,
    ADD COLUMN correction_note VARCHAR(500) NULL AFTER corrected_at;

CREATE TABLE biz_paper_reference_analysis_history (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id     BIGINT UNSIGNED NOT NULL,
    reference_id BIGINT UNSIGNED NOT NULL,
    before_json  TEXT         NULL COMMENT '纠错前语义字段快照',
    after_json   TEXT         NULL COMMENT '纠错后语义字段快照',
    note         VARCHAR(500) NULL COMMENT '纠错说明',
    operator_id  BIGINT UNSIGNED NULL,
    created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_reference_history (reference_id, id),
    KEY idx_reference_history_paper (paper_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '引用意图纠错历史（只追加）';

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_reference
    ADD CONSTRAINT fk_paper_reference_corrected_by FOREIGN KEY (corrected_by) REFERENCES sys_user (id);

ALTER TABLE biz_paper_reference_analysis_history
    ADD CONSTRAINT fk_reference_history_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_reference_history_reference FOREIGN KEY (reference_id) REFERENCES biz_paper_reference (id),
    ADD CONSTRAINT fk_reference_history_operator FOREIGN KEY (operator_id) REFERENCES sys_user (id);
