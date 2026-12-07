package com.researchos.share.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 被分享者编辑知识节点：标题与内容必填，类型缺省为 FINDING。
 */
public record SharedNodeRequest(
        @NotBlank(message = "标题不能为空")
        @Size(max = 255, message = "标题不能超过 255 字")
        String title,

        @NotBlank(message = "内容不能为空")
        @Size(max = 20000, message = "内容不能超过 20000 字")
        String content,

        String knowledgeType
) {
}
