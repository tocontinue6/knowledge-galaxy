package com.researchos.conversation.dto;

import jakarta.validation.constraints.Size;

/**
 * 新建会话。projectId 为空表示未绑定项目；paperId 为空表示非论文会话。
 * 同时提供时后端校验项目归属、论文可访问且论文属于该项目。
 */
public record CreateConversationRequest(Long projectId,
                                        Long paperId,
                                        @Size(max = 255, message = "标题不能超过 255 字") String title,
                                        @Size(max = 64, message = "分类不能超过 64 字") String category) {
}
