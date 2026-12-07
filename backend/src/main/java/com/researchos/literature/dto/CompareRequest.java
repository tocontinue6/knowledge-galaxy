package com.researchos.literature.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 多文献比较请求。数量上限由服务层校验并返回 42200，
 * 不用 @Size 以免被参数校验先拦成 400。
 */
public record CompareRequest(
        @NotEmpty(message = "至少选择 2 篇文献")
        List<Long> paperIds
) {
}
