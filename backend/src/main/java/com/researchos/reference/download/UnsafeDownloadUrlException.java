package com.researchos.reference.download;

/**
 * 下载地址不符合安全策略（协议不允许、无法解析、指向内网/回环/元数据地址等）。
 */
public class UnsafeDownloadUrlException extends RuntimeException {

    public UnsafeDownloadUrlException(String message) {
        super(message);
    }
}
