package com.researchos.agent.document.dto;

/**
 * 文档动作回执：同步动作返回 runId（订阅运行事件流获取回答），
 * 后台动作同时返回 taskId；命中缓存时不新建运行与任务，直接给出产物编号。
 */
public record DocumentActionResponse(
        Long runId,
        Long taskId,
        String status,
        boolean requiresConfirm,
        boolean cached,
        Long artifactId
) {
}
