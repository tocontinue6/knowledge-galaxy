package com.researchos.integration.zotero.provider;

import com.researchos.integration.zotero.client.ZoteroWebApiClient;

/**
 * Provider 调用上下文：已解密的凭证 + 外部账号标识；不暴露给 Controller 或日志。
 */
public record ZoteroConnectionContext(
        ZoteroWebApiClient.ZoteroCredential credential,
        String externalUserId,
        String externalUsername
) {
}
