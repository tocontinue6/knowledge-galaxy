package com.researchos.file.dto;

/**
 * 上传结果。duplicated=true 表示命中同项目同内容的已有文件，未新建记录。
 */
public record FileUploadResponse(
        Long fileId,
        String fileName,
        Long fileSize,
        String processStatus,
        Long taskId,
        boolean duplicated
) {
}
