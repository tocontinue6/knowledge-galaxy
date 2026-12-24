package com.researchos.researchrelation.dto;

/**
 * 用户确认或驳回某条研究关系：confirmed=true 确认，false 驳回。
 */
public record ResearchRelationConfirmRequest(Boolean confirmed) {
}
