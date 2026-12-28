-- 平台模型 API Key 访问控制与按 IP 日额度：
-- 1) biz_platform_ip_usage 记录每个客户端 IP 每日使用平台 API Key 的估算消费（微元）；
-- 2) biz_task / biz_agent_run 记录发起请求的客户端 IP，异步任务与 Agent 运行沿用该 IP 统计额度。
CREATE TABLE `biz_platform_ip_usage` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `usage_date`  DATE            NOT NULL COMMENT '统计日期（服务器本地自然日）',
    `client_ip`   VARCHAR(64)     NOT NULL COMMENT '客户端 IP',
    `cost_micros` BIGINT          NOT NULL DEFAULT 0 COMMENT '当日累计消费（微元，1 元=1000000）',
    `call_count`  INT             NOT NULL DEFAULT 0 COMMENT '当日调用次数',
    `created_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at`  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    `deleted`     BIGINT          NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_platform_ip_day` (`usage_date`, `client_ip`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台 API Key 按 IP 每日消费额度';

ALTER TABLE `biz_task`
    ADD COLUMN `client_ip` VARCHAR(64) NULL COMMENT '发起请求的客户端 IP，用于平台 API 按 IP 日额度' AFTER `model_profile_id`;

ALTER TABLE `biz_agent_run`
    ADD COLUMN `client_ip` VARCHAR(64) NULL COMMENT '发起请求的客户端 IP，用于平台 API 按 IP 日额度' AFTER `model_profile_id`;
