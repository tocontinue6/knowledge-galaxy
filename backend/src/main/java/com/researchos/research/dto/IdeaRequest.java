package com.researchos.research.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 科研想法新建/编辑请求。status 取值见 ResearchAssetService；progress 为 0-100 的百分比。
 */
public record IdeaRequest(
        @NotBlank(message = "标题不能为空")
        @Size(max = 255, message = "标题不能超过 255 字")
        String title,

        @NotBlank(message = "内容不能为空")
        @Size(max = 20000, message = "内容不能超过 20000 字")
        String content,

        String status,

        @Size(max = 16, message = "优先级不能超过 16 字")
        String priority,

        @Min(value = 0, message = "进度不能小于 0")
        @Max(value = 100, message = "进度不能大于 100")
        Integer progress,

        @Size(max = 20, message = "标签最多 20 个")
        List<String> tags,

        @Size(max = 100, message = "关联知识最多 100 个")
        List<Long> linkedKnowledgeIds
) {
}
