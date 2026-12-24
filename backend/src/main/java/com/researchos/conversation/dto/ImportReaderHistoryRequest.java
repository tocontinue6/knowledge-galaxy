package com.researchos.conversation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 阅读器旧本地对话迁移请求：按 user_id + sourceKey 幂等创建论文会话。
 */
public record ImportReaderHistoryRequest(Long paperId,
                                         Long projectId,
                                         @NotBlank(message = "迁移来源标识不能为空")
                                         @Size(max = 128, message = "迁移来源标识不能超过 128 字")
                                         String sourceKey,
                                         @Size(max = 255, message = "标题不能超过 255 字")
                                         String title,
                                         @NotEmpty(message = "历史消息不能为空")
                                         @Size(max = 40, message = "历史消息最多 40 条")
                                         @Valid List<ImportMessage> messages) {

    public record ImportMessage(@NotBlank(message = "消息角色不能为空") String role,
                                @NotBlank(message = "消息内容不能为空")
                                @Size(max = 8000, message = "消息内容不能超过 8000 字") String content,
                                SelectionContext context) {
    }
}
