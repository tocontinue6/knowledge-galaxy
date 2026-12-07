package com.researchos.graph.dto;

/** 版本对比中的节点字段变化。 */
public record GraphVersionNodeChange(Long id, String title, String before, String after) {
}
