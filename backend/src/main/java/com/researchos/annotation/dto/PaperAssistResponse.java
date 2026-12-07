package com.researchos.annotation.dto;

/**
 * 选中文本 AI 响应：纯文本，前端按普通段落展示，不做 JSON 解析。
 */
public record PaperAssistResponse(String text) {
}
