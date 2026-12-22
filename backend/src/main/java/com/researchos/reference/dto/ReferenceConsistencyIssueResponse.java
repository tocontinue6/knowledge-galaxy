package com.researchos.reference.dto;

/**
 * 引用论文文件与状态一致性检查发现的问题。
 * 文件级问题（重复文件/孤立文件）的 referenceId / referenceIndex / title 为空。
 */
public record ReferenceConsistencyIssueResponse(
        Long referenceId,
        Integer referenceIndex,
        String title,
        Long fileId,
        String issueType,
        String message,
        boolean repaired) {
}
