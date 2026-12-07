package com.researchos.research.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 模型与算法新建/编辑请求。visibility 只允许 PRIVATE / PUBLIC。
 */
public record ModelRequest(
        @NotBlank(message = "模型名称不能为空")
        @Size(max = 255, message = "模型名称不能超过 255 字")
        String name,

        @Size(max = 64, message = "类别不能超过 64 字")
        String category,

        String principle,

        String architecture,

        String pros,

        String cons,

        @Size(max = 500, message = "适用任务不能超过 500 字")
        String applicableTasks,

        String versions,

        String experimentResults,

        @Size(max = 100, message = "关联文献最多 100 个")
        List<Long> paperIds,

        @Size(max = 1000, message = "代码地址不能超过 1000 字")
        String codeUrl,

        String visibility
) {
}
