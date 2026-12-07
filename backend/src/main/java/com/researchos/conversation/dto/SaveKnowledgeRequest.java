package com.researchos.conversation.dto;

import jakarta.validation.constraints.Size;

/**
 * 把回答保存为知识。标题可为空，缺省时取回答首行；类型缺省为 FINDING。
 */
public record SaveKnowledgeRequest(@Size(max = 255, message = "标题不能超过 255 字") String title,
                                   String knowledgeType) {
}
