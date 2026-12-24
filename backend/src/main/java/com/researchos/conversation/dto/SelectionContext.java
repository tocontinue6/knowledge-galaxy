package com.researchos.conversation.dto;

/**
 * 阅读器选区上下文：随用户消息提交，用于 Agent 选区提示与证据检索。
 */
public record SelectionContext(String text, Integer pageFrom, Integer pageTo) {
}
