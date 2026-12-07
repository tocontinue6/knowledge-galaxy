package com.researchos.file.storage;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * 本地目录存储实现。所有路径都做规范化与越界校验，防止 ../ 穿越。
 */
@Service
public class LocalFileStorage implements StorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStorage.class);

    private final Path root;

    public LocalFileStorage(StorageProperties properties) {
        this.root = Paths.get(properties.getRoot()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException ex) {
            throw new IllegalStateException("无法创建存储根目录: " + this.root, ex);
        }
    }

    @Override
    public void store(String storageKey, InputStream content) {
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            log.error("写入文件失败 storageKey={}", storageKey, ex);
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "文件保存失败");
        }
    }

    @Override
    public Path resolve(String storageKey) {
        Path target = root.resolve(storageKey).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "非法的文件路径");
        }
        return target;
    }

    @Override
    public boolean exists(String storageKey) {
        return Files.exists(resolve(storageKey));
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException ex) {
            log.warn("删除文件失败 storageKey={}", storageKey, ex);
        }
    }
}
