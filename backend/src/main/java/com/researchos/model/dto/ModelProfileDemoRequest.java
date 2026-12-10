package com.researchos.model.dto;

import jakarta.validation.constraints.Size;

/**
 * 调用演示请求：prompt 为空时使用服务端默认示例问题。
 */
public record ModelProfileDemoRequest(
        @Size(max = 500, message = "演示问题不能超过 500 个字符")
        String prompt
) {
}
