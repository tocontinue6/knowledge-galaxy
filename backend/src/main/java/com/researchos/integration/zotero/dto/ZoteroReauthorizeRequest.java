package com.researchos.integration.zotero.dto;

/**
 * 发起连接/重新授权请求：reconnectId 为空表示新建连接。
 */
public record ZoteroReauthorizeRequest(Long reconnectId) {
}
