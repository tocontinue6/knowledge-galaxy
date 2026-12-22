package com.researchos.integration.zotero.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Zotero 登录换取令牌请求：一次性 login code。
 */
public record ZoteroExchangeRequest(
        @NotBlank(message = "登录换取码不能为空")
        String code
) {
}
