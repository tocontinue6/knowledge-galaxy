package com.researchos.quota.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 套餐新建/编辑请求。code 统一转大写后落库，active 取 0/1，缺省视为启用。
 */
public record PlanUpsertRequest(
        @NotBlank(message = "套餐编码不能为空")
        @Size(max = 32, message = "套餐编码不能超过 32 字")
        String code,

        @NotBlank(message = "套餐名称不能为空")
        @Size(max = 64, message = "套餐名称不能超过 64 字")
        String name,

        @Size(max = 500, message = "套餐说明不能超过 500 字")
        String description,

        @NotNull(message = "月度额度不能为空")
        @Min(value = 0, message = "月度额度不能为负数")
        Integer monthlyQuota,

        @DecimalMin(value = "0", message = "价格不能为负数")
        BigDecimal price,

        Integer active,

        Integer sortNo
) {
}
