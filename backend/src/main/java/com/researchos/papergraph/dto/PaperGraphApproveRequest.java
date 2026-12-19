package com.researchos.papergraph.dto;

/**
 * 整图审核通过请求，可填写审核说明。
 */
public record PaperGraphApproveRequest(String note) {
}
