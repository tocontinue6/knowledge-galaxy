-- 第三批能力：PDF 批注、小组退出/公告已读、AI 套餐额度、定向分享快照
-- 约定与 V1 一致：主键/关联列 BIGINT UNSIGNED；软删除 deleted=本行 id；关联完整性建物理外键。

-- ---------------------------------------------------------------------------
-- 1. PDF 高亮与批注（按用户隔离，rects 为归一化坐标 JSON）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_annotation (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    paper_id    BIGINT UNSIGNED NOT NULL,
    user_id     BIGINT UNSIGNED NOT NULL,
    page_number INT         NOT NULL,
    quote       TEXT        NULL,
    comment     TEXT        NULL,
    color       VARCHAR(32) NOT NULL DEFAULT 'INK',
    rects       JSON        NULL,
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted     BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_annotation_paper_user (paper_id, user_id, page_number, deleted),
    KEY idx_annotation_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'PDF 高亮与批注';

-- ---------------------------------------------------------------------------
-- 2. 小组公告已读
-- ---------------------------------------------------------------------------
CREATE TABLE biz_group_announcement_read (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    announcement_id BIGINT UNSIGNED NOT NULL,
    user_id         BIGINT UNSIGNED NOT NULL,
    read_at         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted         BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_announcement_read (announcement_id, user_id, deleted),
    KEY idx_announcement_read_user (user_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '小组公告已读';

-- ---------------------------------------------------------------------------
-- 3. 小组退出申请
-- ---------------------------------------------------------------------------
CREATE TABLE biz_group_exit_request (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    group_id      BIGINT UNSIGNED NOT NULL,
    user_id       BIGINT UNSIGNED NOT NULL,
    reason        VARCHAR(500) NULL,
    status        VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    reviewed_by   BIGINT UNSIGNED NULL,
    reviewed_at   DATETIME(3)  NULL,
    reject_reason VARCHAR(500) NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_group_exit_group (group_id, status, deleted),
    KEY idx_group_exit_user (user_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '小组退出申请';

-- ---------------------------------------------------------------------------
-- 4. AI 套餐
-- ---------------------------------------------------------------------------
CREATE TABLE biz_ai_plan (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    code          VARCHAR(32)   NOT NULL,
    name          VARCHAR(64)   NOT NULL,
    description   VARCHAR(500)  NULL,
    monthly_quota INT           NOT NULL DEFAULT 100,
    price         DECIMAL(10, 2) NOT NULL DEFAULT 0,
    active        TINYINT       NOT NULL DEFAULT 1,
    sort_no       INT           NOT NULL DEFAULT 0,
    created_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted       BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_plan_code (code, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 套餐';

-- ---------------------------------------------------------------------------
-- 5. 用户 AI 额度（按自然月）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_ai_quota (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id       BIGINT UNSIGNED NOT NULL,
    plan_id       BIGINT UNSIGNED NULL,
    monthly_quota INT         NOT NULL DEFAULT 100,
    used_quota    INT         NOT NULL DEFAULT 0,
    period_start  DATE        NOT NULL,
    period_end    DATE        NOT NULL,
    status        VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted       BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_quota_period (user_id, period_start, deleted),
    KEY idx_ai_quota_user (user_id, status, deleted),
    KEY idx_ai_quota_plan (plan_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户 AI 额度';

-- ---------------------------------------------------------------------------
-- 6. AI 用量流水
-- ---------------------------------------------------------------------------
CREATE TABLE biz_ai_usage (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id       BIGINT UNSIGNED NOT NULL,
    business_type VARCHAR(32)  NOT NULL,
    amount        INT          NOT NULL DEFAULT 1,
    model_name    VARCHAR(128) NULL,
    note          VARCHAR(500) NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_ai_usage_user (user_id, created_at, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 用量流水';

-- ---------------------------------------------------------------------------
-- 7. 定向分享补充：资源标题、快照与备注
-- ---------------------------------------------------------------------------
ALTER TABLE biz_share_record
    ADD COLUMN resource_title VARCHAR(500) NULL AFTER resource_id,
    ADD COLUMN snapshot JSON NULL AFTER permission,
    ADD COLUMN note VARCHAR(500) NULL AFTER snapshot;

-- 基础套餐配置（业务字典数据，非演示数据）
INSERT INTO biz_ai_plan (code, name, description, monthly_quota, price, active, sort_no)
VALUES ('FREE', '基础版', '面向个人科研用户的默认套餐', 200, 0, 1, 10),
       ('PRO', '专业版', '更高 AI 调用额度，适合高频文献分析', 2000, 39, 1, 20),
       ('LAB', '团队版', '科研小组共享额度，由管理员分配', 10000, 199, 1, 30);

-- ---------------------------------------------------------------------------
-- 外键约束
-- ---------------------------------------------------------------------------
ALTER TABLE biz_paper_annotation
    ADD CONSTRAINT fk_annotation_paper FOREIGN KEY (paper_id) REFERENCES biz_paper (id),
    ADD CONSTRAINT fk_annotation_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_group_announcement_read
    ADD CONSTRAINT fk_announcement_read_announcement FOREIGN KEY (announcement_id) REFERENCES biz_group_announcement (id),
    ADD CONSTRAINT fk_announcement_read_user FOREIGN KEY (user_id) REFERENCES sys_user (id);

ALTER TABLE biz_group_exit_request
    ADD CONSTRAINT fk_group_exit_group FOREIGN KEY (group_id) REFERENCES biz_research_group (id),
    ADD CONSTRAINT fk_group_exit_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_group_exit_reviewer FOREIGN KEY (reviewed_by) REFERENCES sys_user (id);

ALTER TABLE biz_ai_quota
    ADD CONSTRAINT fk_ai_quota_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_ai_quota_plan FOREIGN KEY (plan_id) REFERENCES biz_ai_plan (id);

ALTER TABLE biz_ai_usage
    ADD CONSTRAINT fk_ai_usage_user FOREIGN KEY (user_id) REFERENCES sys_user (id);
