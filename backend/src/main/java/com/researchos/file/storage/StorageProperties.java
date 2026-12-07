package com.researchos.file.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 文件存储配置。当前为本地目录实现，后续可替换为对象存储而不改业务代码。
 */
@Component
@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

    private String root = "./database/storage";
    private long uploadMaxSizeMb = 50L;

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }

    public long getUploadMaxSizeMb() {
        return uploadMaxSizeMb;
    }

    public void setUploadMaxSizeMb(long uploadMaxSizeMb) {
        this.uploadMaxSizeMb = uploadMaxSizeMb;
    }
}
