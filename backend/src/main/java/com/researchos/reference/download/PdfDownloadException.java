package com.researchos.reference.download;

/**
 * PDF 下载或校验失败，携带 §2.7 下载状态枚举、是否可重试标记与可选来源地址。
 */
public class PdfDownloadException extends RuntimeException {

    private final String status;
    private final boolean retryable;
    private final String sourceUrl;

    public PdfDownloadException(String status, String message, boolean retryable) {
        this(status, message, retryable, null);
    }

    public PdfDownloadException(String status, String message, boolean retryable, String sourceUrl) {
        super(message);
        this.status = status;
        this.retryable = retryable;
        this.sourceUrl = sourceUrl;
    }

    public String getStatus() {
        return status;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }
}
