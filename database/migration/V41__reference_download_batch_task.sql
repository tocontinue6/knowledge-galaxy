-- ---------------------------------------------------------------------------
-- 阶段 7：引用论文后台批量下载任务
-- 1. biz_reference_download_task 保存批量下载任务与计数（与引用文献记录分离）。
-- 2. biz_reference_download_task_item 保存每篇引用论文的执行状态、重试次数、来源地址与失败原因。
-- 3. 任务与明细均只做增量新增表，不修改既有引用文献与文件表结构。
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS biz_reference_download_task (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id       BIGINT UNSIGNED NOT NULL COMMENT '所属项目',
    core_paper_id    BIGINT UNSIGNED NOT NULL COMMENT '核心论文 biz_paper.id',
    user_id          BIGINT UNSIGNED NOT NULL COMMENT '发起任务用户（后台执行沿用其权限快照）',
    role_code        VARCHAR(32)     NULL COMMENT '发起任务时的角色快照（如 USER / ADMIN）',
    total_count      INT             NOT NULL DEFAULT 0 COMMENT '本次任务总条目数',
    success_count    INT             NOT NULL DEFAULT 0 COMMENT '获取成功条目数（含手动上传成功）',
    failed_count     INT             NOT NULL DEFAULT 0 COMMENT '获取失败条目数',
    pending_count    INT             NOT NULL DEFAULT 0 COMMENT '待处理/下载中条目数',
    task_status      VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RUNNING / COMPLETED / FAILED',
    error_message    VARCHAR(500)    NULL COMMENT '任务级失败原因（单篇失败不写入此列）',
    started_at       DATETIME(3)     NULL COMMENT '开始执行时间',
    completed_at     DATETIME(3)     NULL COMMENT '完成时间',
    created_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    created_by       BIGINT UNSIGNED NULL,
    updated_by       BIGINT UNSIGNED NULL,
    version          INT UNSIGNED    NOT NULL DEFAULT 0,
    deleted          BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_ref_dl_task_core (project_id, core_paper_id, deleted, id),
    KEY idx_ref_dl_task_status (task_status, deleted, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '引用论文批量 PDF 下载任务';

CREATE TABLE IF NOT EXISTS biz_reference_download_task_item (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id            BIGINT UNSIGNED NOT NULL COMMENT 'biz_reference_download_task.id',
    reference_paper_id BIGINT UNSIGNED NOT NULL COMMENT 'biz_reference_paper.id',
    status             VARCHAR(32)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / DOWNLOADING / SUCCESS / NO_OPEN_ACCESS / SUBSCRIPTION_REQUIRED / DOWNLOAD_FAILED / INVALID_PDF / MANUAL_UPLOADED',
    retry_count        INT             NOT NULL DEFAULT 0 COMMENT '人工单篇重试次数',
    source_url         VARCHAR(1024)   NULL COMMENT '实际获取/最近尝试的来源地址',
    failure_reason     VARCHAR(1000)   NULL COMMENT '单篇失败原因',
    started_at         DATETIME(3)     NULL COMMENT '单篇开始处理时间',
    completed_at       DATETIME(3)     NULL COMMENT '单篇完成时间',
    created_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted            BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ref_dl_item (task_id, reference_paper_id, deleted),
    KEY idx_ref_dl_item_task (task_id, deleted, status, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '引用论文批量 PDF 下载任务明细';
