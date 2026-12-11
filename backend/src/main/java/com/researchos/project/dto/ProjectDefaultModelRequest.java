package com.researchos.project.dto;

/**
 * 项目默认模型请求：modelProfileId 为空表示清除项目默认。
 */
public record ProjectDefaultModelRequest(Long modelProfileId) {
}
