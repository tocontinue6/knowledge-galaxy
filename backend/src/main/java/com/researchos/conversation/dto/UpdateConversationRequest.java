package com.researchos.conversation.dto;

import jakarta.validation.constraints.Size;

/**
 * 更新会话设置：标题、置顶、收藏、分类均为可选，至少提供一项。
 */
public record UpdateConversationRequest(@Size(max = 255, message = "标题不能超过 255 字") String title,
                                        Boolean pinned,
                                        Boolean favorite,
                                        Boolean archived,
                                        @Size(max = 64, message = "分类不能超过 64 字") String category) {
}
