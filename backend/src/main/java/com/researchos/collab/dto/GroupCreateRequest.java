package com.researchos.collab.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建科研小组。visibility 默认 PUBLIC、recruitStatus 默认 OPEN、maxMembers 默认 20。
 */
public record GroupCreateRequest(
        @NotBlank(message = "小组名称不能为空")
        @Size(max = 255, message = "小组名称不能超过 255 字")
        String name,

        String description,
        @Size(max = 500, message = "研究领域不能超过 500 字")
        String researchFields,
        @Size(max = 20, message = "关键词最多 20 个")
        List<String> keywords,
        String recruitStatus,
        @Min(value = 0, message = "招募人数不能为负")
        @Max(value = 1000, message = "招募人数不能超过 1000")
        Integer recruitCount,
        String recruitRequirements,
        String teamFeatures,
        String achievements,
        String mentorIntro,
        String visibility,
        @Min(value = 1, message = "人数上限至少为 1")
        @Max(value = 500, message = "人数上限不能超过 500")
        Integer maxMembers
) {
}
