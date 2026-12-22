package com.researchos.integration.zotero.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 开发/测试期手动 API Key 连接请求。
 */
public record ZoteroApiKeyRequest(
        @NotBlank(message = "API Key 不能为空")
        @Size(max = 255, message = "API Key 过长")
        String apiKey
) {
}
