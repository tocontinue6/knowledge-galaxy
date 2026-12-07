package com.researchos.file.storage;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * 对象存储抽象。业务层只依赖本接口，便于从本地目录平滑切到对象存储。
 */
public interface StorageService {

    /**
     * 写入文件。storageKey 形如 projects/1/files/uuid.pdf。
     */
    void store(String storageKey, InputStream content);

    /**
     * 解析为本地可读路径（仅本地实现有意义）。
     */
    Path resolve(String storageKey);

    boolean exists(String storageKey);

    void delete(String storageKey);
}
