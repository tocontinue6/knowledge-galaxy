package com.researchos.research.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 数据集新建/编辑请求。visibility 只允许 PRIVATE / PUBLIC。
 */
public record DatasetRequest(
        @NotBlank(message = "数据集名称不能为空")
        @Size(max = 255, message = "数据集名称不能超过 255 字")
        String name,

        @Size(max = 255, message = "来源不能超过 255 字")
        String source,

        String description,

        @Size(max = 128, message = "领域不能超过 128 字")
        String domain,

        @Size(max = 128, message = "规模不能超过 128 字")
        String scale,

        @Size(max = 64, message = "数据类型不能超过 64 字")
        String dataType,

        @Size(max = 128, message = "任务类型不能超过 128 字")
        String taskType,

        @Size(max = 255, message = "评价指标不能超过 255 字")
        String metrics,

        @Size(max = 1000, message = "下载地址不能超过 1000 字")
        String downloadUrl,

        String usageTerms,

        @Size(max = 100, message = "关联文献最多 100 个")
        List<Long> paperIds,

        String visibility
) {
}
