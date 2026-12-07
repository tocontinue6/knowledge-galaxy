package com.researchos.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 更新项目请求。version 用于乐观锁，缺失或过期都会被拒绝。
 */
public record ProjectUpdateRequest(
        @NotBlank(message = "项目名称不能为空")
        @Size(max = 128, message = "项目名称不能超过 128 字")
        String name,

        @Size(max = 2000, message = "项目描述不能超过 2000 字")
        String description,

        @Size(max = 128, message = "研究领域不能超过 128 字")
        String researchField,

        String status,
        LocalDate startDate,
        LocalDate endDate,

        @NotNull(message = "版本号不能为空")
        Integer version
) {
}
