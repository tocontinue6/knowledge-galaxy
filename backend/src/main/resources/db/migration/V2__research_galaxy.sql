-- Knowledge Galaxy 能力扩展：知识图谱、科研空白、科研过程、科研小组、通知与分享
-- 约定与 V1 一致：不建物理外键；软删除 deleted=本行 id；时间 DATETIME(3) 存 UTC；状态统一 VARCHAR(32)。

-- ---------------------------------------------------------------------------
-- 0. 用户扩展：导师认证与个人科研档案
-- ---------------------------------------------------------------------------
ALTER TABLE sys_user
    ADD COLUMN mentor_verified    TINYINT      NOT NULL DEFAULT 0 COMMENT '导师身份是否已认证' AFTER role_code,
    ADD COLUMN research_field     VARCHAR(128) NULL COMMENT '研究领域' AFTER mentor_verified,
    ADD COLUMN research_interests VARCHAR(500) NULL COMMENT '关注方向，逗号分隔' AFTER research_field,
    ADD COLUMN bio                VARCHAR(1000) NULL COMMENT '个人简介' AFTER research_interests,
    ADD COLUMN profile_public     TINYINT      NOT NULL DEFAULT 0 COMMENT '个人主页是否公开' AFTER bio;

-- ---------------------------------------------------------------------------
-- 1. 知识关系（知识图谱的边）
-- ---------------------------------------------------------------------------
CREATE TABLE biz_knowledge_relation (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    project_id           BIGINT       NOT NULL,
    source_knowledge_id  BIGINT       NOT NULL,
    target_knowledge_id  BIGINT       NOT NULL,
    relation_type        VARCHAR(32)  NOT NULL DEFAULT 'RELATED_TO',
    label                VARCHAR(255) NULL,
    description          VARCHAR(1000) NULL,
    source_type          VARCHAR(32)  NOT NULL DEFAULT 'MANUAL',
    review_status        VARCHAR(32)  NOT NULL DEFAULT 'APPROVED',
    confidence           DECIMAL(4, 3) NULL,
    paper_id             BIGINT       NULL,
    evidence_text        TEXT         NULL,
    reviewed_by          BIGINT       NULL,
    reviewed_at          DATETIME(3)  NULL,
    review_note          VARCHAR(500) NULL,
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by           BIGINT       NULL,
    updated_by           BIGINT       NULL,
    version              INT          NOT NULL DEFAULT 0,
    deleted              BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_relation_project (project_id, review_status, deleted),
    KEY idx_relation_source (source_knowledge_id),
    KEY idx_relation_target (target_knowledge_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '知识关系（图谱边）';

-- ---------------------------------------------------------------------------
-- 2. 前沿科研空白 / 创新思路
-- ---------------------------------------------------------------------------
CREATE TABLE biz_research_gap (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    project_id      BIGINT       NOT NULL,
    title           VARCHAR(255) NOT NULL,
    description     MEDIUMTEXT   NOT NULL,
    gap_type        VARCHAR(32)  NOT NULL DEFAULT 'RESEARCH_GAP',
    rationale       TEXT         NULL,
    feasibility     TEXT         NULL,
    potential_value TEXT         NULL,
    confidence      DECIMAL(4, 3) NULL,
    status          VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    evidence        JSON         NULL,
    model_name      VARCHAR(128) NULL,
    reviewed_by     BIGINT       NULL,
    reviewed_at     DATETIME(3)  NULL,
    review_note     VARCHAR(500) NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by      BIGINT       NULL,
    updated_by      BIGINT       NULL,
    version         INT          NOT NULL DEFAULT 0,
    deleted         BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_gap_project (project_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研空白与创新思路';

-- ---------------------------------------------------------------------------
-- 3. 科研想法
-- ---------------------------------------------------------------------------
CREATE TABLE biz_research_idea (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    project_id           BIGINT       NOT NULL,
    title                VARCHAR(255) NOT NULL,
    content              MEDIUMTEXT   NOT NULL,
    status               VARCHAR(32)  NOT NULL DEFAULT 'DRAFT',
    priority             VARCHAR(16)  NOT NULL DEFAULT 'MEDIUM',
    progress             INT          NOT NULL DEFAULT 0,
    tags                 JSON         NULL,
    linked_knowledge_ids JSON         NULL,
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by           BIGINT       NULL,
    updated_by           BIGINT       NULL,
    version              INT          NOT NULL DEFAULT 0,
    deleted              BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_idea_project (project_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研想法';

-- ---------------------------------------------------------------------------
-- 4. 数据集
-- ---------------------------------------------------------------------------
CREATE TABLE biz_dataset (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    project_id   BIGINT       NOT NULL,
    name         VARCHAR(255) NOT NULL,
    source       VARCHAR(255) NULL,
    description  TEXT         NULL,
    domain       VARCHAR(128) NULL,
    scale        VARCHAR(128) NULL,
    data_type    VARCHAR(64)  NULL,
    task_type    VARCHAR(128) NULL,
    metrics      VARCHAR(255) NULL,
    download_url VARCHAR(1000) NULL,
    usage_terms  TEXT         NULL,
    paper_ids    JSON         NULL,
    visibility   VARCHAR(16)  NOT NULL DEFAULT 'PRIVATE',
    created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by   BIGINT       NULL,
    updated_by   BIGINT       NULL,
    version      INT          NOT NULL DEFAULT 0,
    deleted      BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_dataset_project (project_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '数据集';

-- ---------------------------------------------------------------------------
-- 5. 模型与算法
-- ---------------------------------------------------------------------------
CREATE TABLE biz_model_asset (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    project_id         BIGINT       NOT NULL,
    name               VARCHAR(255) NOT NULL,
    category           VARCHAR(64)  NULL,
    principle          TEXT         NULL,
    architecture       TEXT         NULL,
    pros               TEXT         NULL,
    cons               TEXT         NULL,
    applicable_tasks   VARCHAR(500) NULL,
    versions           TEXT         NULL,
    experiment_results TEXT         NULL,
    paper_ids          JSON         NULL,
    code_url           VARCHAR(1000) NULL,
    visibility         VARCHAR(16)  NOT NULL DEFAULT 'PRIVATE',
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by         BIGINT       NULL,
    updated_by         BIGINT       NULL,
    version            INT          NOT NULL DEFAULT 0,
    deleted            BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_model_project (project_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '模型与算法';

-- ---------------------------------------------------------------------------
-- 6. 实验记录
-- ---------------------------------------------------------------------------
CREATE TABLE biz_experiment (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    project_id     BIGINT       NOT NULL,
    name           VARCHAR(255) NOT NULL,
    objective      TEXT         NULL,
    method         TEXT         NULL,
    model_name     VARCHAR(255) NULL,
    dataset_name   VARCHAR(255) NULL,
    params         TEXT         NULL,
    metrics        TEXT         NULL,
    comparisons    TEXT         NULL,
    ablations      TEXT         NULL,
    result_summary TEXT         NULL,
    paper_id       BIGINT       NULL,
    status         VARCHAR(32)  NOT NULL DEFAULT 'PLANNED',
    started_at     DATETIME(3)  NULL,
    finished_at    DATETIME(3)  NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by     BIGINT       NULL,
    updated_by     BIGINT       NULL,
    version        INT          NOT NULL DEFAULT 0,
    deleted        BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_experiment_project (project_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '实验记录';

-- ---------------------------------------------------------------------------
-- 7. 科研成果
-- ---------------------------------------------------------------------------
CREATE TABLE biz_achievement (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    project_id       BIGINT       NOT NULL,
    title            VARCHAR(500) NOT NULL,
    achievement_type VARCHAR(32)  NOT NULL DEFAULT 'PAPER',
    status           VARCHAR(32)  NOT NULL DEFAULT 'IN_PROGRESS',
    achieved_at      DATE         NULL,
    venue            VARCHAR(255) NULL,
    author_order     VARCHAR(64)  NULL,
    proof_url        VARCHAR(1000) NULL,
    description      TEXT         NULL,
    public_visible   TINYINT      NOT NULL DEFAULT 0,
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by       BIGINT       NULL,
    updated_by       BIGINT       NULL,
    version          INT          NOT NULL DEFAULT 0,
    deleted          BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_achievement_project (project_id, status, deleted),
    KEY idx_achievement_public (public_visible, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研成果';

-- ---------------------------------------------------------------------------
-- 8. 科研小组
-- ---------------------------------------------------------------------------
CREATE TABLE biz_research_group (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    name                 VARCHAR(255) NOT NULL,
    mentor_id            BIGINT       NOT NULL,
    description          TEXT         NULL,
    research_fields      VARCHAR(500) NULL,
    keywords             JSON         NULL,
    recruit_status       VARCHAR(32)  NOT NULL DEFAULT 'OPEN',
    recruit_count        INT          NOT NULL DEFAULT 0,
    recruit_requirements TEXT         NULL,
    team_features        TEXT         NULL,
    achievements         TEXT         NULL,
    mentor_intro         TEXT         NULL,
    visibility           VARCHAR(16)  NOT NULL DEFAULT 'PUBLIC',
    max_members          INT          NOT NULL DEFAULT 20,
    status               VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by           BIGINT       NULL,
    updated_by           BIGINT       NULL,
    version              INT          NOT NULL DEFAULT 0,
    deleted              BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_group_mentor (mentor_id, status, deleted),
    KEY idx_group_discover (visibility, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研小组';

CREATE TABLE biz_group_member (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    group_id   BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    member_role VARCHAR(32) NOT NULL DEFAULT 'MEMBER',
    status     VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    joined_at  DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted    BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_group_member (group_id, user_id, deleted),
    KEY idx_group_member_user (user_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研小组成员';

CREATE TABLE biz_group_application (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    group_id            BIGINT       NOT NULL,
    applicant_id        BIGINT       NOT NULL,
    name                VARCHAR(64)  NOT NULL,
    major               VARCHAR(128) NULL,
    grade               VARCHAR(64)  NULL,
    intro               TEXT         NULL,
    research_experience TEXT         NULL,
    interests           VARCHAR(500) NULL,
    skills              VARCHAR(500) NULL,
    attachment_url      VARCHAR(1000) NULL,
    status              VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    reject_reason       VARCHAR(500) NULL,
    reviewed_by         BIGINT       NULL,
    reviewed_at         DATETIME(3)  NULL,
    created_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted             BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_group_application (group_id, status, deleted),
    KEY idx_group_application_user (applicant_id, status, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '科研小组加入申请';

CREATE TABLE biz_group_paper (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    group_id   BIGINT       NOT NULL,
    paper_id   BIGINT       NOT NULL,
    shared_by  BIGINT       NOT NULL,
    note       VARCHAR(500) NULL,
    created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted    BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_group_paper (group_id, paper_id, deleted),
    KEY idx_group_paper_group (group_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '小组共享文献';

CREATE TABLE biz_group_discussion (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    group_id   BIGINT      NOT NULL,
    paper_id   BIGINT      NULL,
    user_id    BIGINT      NOT NULL,
    parent_id  BIGINT      NULL,
    content    TEXT        NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted    BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_group_discussion (group_id, paper_id, created_at, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '小组讨论';

CREATE TABLE biz_group_announcement (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    group_id     BIGINT       NOT NULL,
    title        VARCHAR(255) NOT NULL,
    content      MEDIUMTEXT   NOT NULL,
    pinned       TINYINT      NOT NULL DEFAULT 0,
    published_by BIGINT       NOT NULL,
    created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted      BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_group_announcement (group_id, pinned, created_at, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '小组公告';

-- ---------------------------------------------------------------------------
-- 9. 站内通知
-- ---------------------------------------------------------------------------
CREATE TABLE biz_notification (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    notify_type   VARCHAR(32)  NOT NULL DEFAULT 'SYSTEM',
    title         VARCHAR(255) NOT NULL,
    content       TEXT         NULL,
    business_type VARCHAR(32)  NULL,
    business_id   BIGINT       NULL,
    read_flag     TINYINT      NOT NULL DEFAULT 0,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_notification_user (user_id, read_flag, created_at, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '站内通知';

-- ---------------------------------------------------------------------------
-- 10. 定向分享记录
-- ---------------------------------------------------------------------------
CREATE TABLE biz_share_record (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    owner_id       BIGINT      NOT NULL,
    resource_type  VARCHAR(32) NOT NULL,
    resource_id    BIGINT      NOT NULL,
    target_user_id BIGINT      NOT NULL,
    permission     VARCHAR(16) NOT NULL DEFAULT 'VIEW',
    expires_at     DATETIME(3) NULL,
    revoked        TINYINT     NOT NULL DEFAULT 0,
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted        BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_share_target (target_user_id, resource_type, revoked, deleted),
    KEY idx_share_owner (owner_id, resource_type, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '定向分享记录';

-- ---------------------------------------------------------------------------
-- 11. 文献引用关系与版本档案
-- ---------------------------------------------------------------------------
CREATE TABLE biz_paper_reference (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    paper_id     BIGINT        NOT NULL,
    cited_title  VARCHAR(1000) NULL,
    cited_doi    VARCHAR(255)  NULL,
    cited_year   INT           NULL,
    raw_text     TEXT          NULL,
    created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted      BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_reference_paper (paper_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献引用关系';

CREATE TABLE biz_paper_version (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    paper_id      BIGINT       NOT NULL,
    file_id       BIGINT       NULL,
    version_label VARCHAR(64)  NOT NULL,
    venue         VARCHAR(255) NULL,
    published_at  DATE         NULL,
    note          VARCHAR(500) NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    deleted       BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_paper_version_paper (paper_id, deleted)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '文献版本档案';
