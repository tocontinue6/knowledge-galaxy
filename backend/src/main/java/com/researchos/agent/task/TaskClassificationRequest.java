package com.researchos.agent.task;

import java.util.List;
import java.util.Map;

/** 任务分类请求：只读快照，分类器不得据此修改权限或范围。 */
public record TaskClassificationRequest(
        String userMessage,
        String conversationType,
        Long projectId,
        Long paperId,
        List<Long> contextPaperIds,
        boolean hasSelection,
        String agentType,
        Map<String, Object> requestMetadata) {

    public TaskClassificationRequest {
        userMessage = userMessage == null ? "" : userMessage;
        conversationType = conversationType == null ? "GLOBAL" : conversationType;
        contextPaperIds = contextPaperIds == null ? List.of() : List.copyOf(contextPaperIds);
        agentType = agentType == null ? "" : agentType;
        requestMetadata = requestMetadata == null ? Map.of() : Map.copyOf(requestMetadata);
    }
}
