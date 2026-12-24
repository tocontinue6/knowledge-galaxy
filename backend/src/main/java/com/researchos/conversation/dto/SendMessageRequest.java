package com.researchos.conversation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 发送消息。只收用户输入，项目与论文归属由会话决定，避免跨项目注入。
 * modelProfileId 为空表示平台默认模型；非空时必须是当前用户可见且启用的档案。
 * selection 为可选阅读器选区上下文，仅在会话已绑定论文时允许。
 */
public record SendMessageRequest(@NotBlank(message = "消息内容不能为空")
                                 @Size(max = 4000, message = "消息内容不能超过 4000 字") String content,
                                 Long modelProfileId,
                                 @Valid SelectionContext selection,
                                 @Size(max = 2000, message = "附加参考资料说明不能超过 2000 字")
                                 String contextNote) {
}
