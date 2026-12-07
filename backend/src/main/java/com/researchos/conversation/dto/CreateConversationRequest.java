package com.researchos.conversation.dto;

import jakarta.validation.constraints.Size;

/**
 * 新建会话。projectId 为空表示通用助手；非空时后端校验项目归属。
 */
public record CreateConversationRequest(Long projectId,
                                        @Size(max = 255, message = "标题不能超过 255 字") String title,
                                        @Size(max = 64, message = "分类不能超过 64 字") String category) {
}
