package com.researchos.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 创建项目请求。
 */
public record ProjectCreateRequest(
        @NotBlank(message = "项目名称不能为空")
        @Size(max = 128, message = "项目名称不能超过 128 字")
        String name,

        @Size(max = 2000, message = "项目描述不能超过 2000 字")
        String description,

        @Size(max = 128, message = "研究领域不能超过 128 字")
        String researchField,

        LocalDate startDate,
        LocalDate endDate
) {
}
