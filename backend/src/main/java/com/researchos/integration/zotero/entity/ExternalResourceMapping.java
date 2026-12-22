package com.researchos.integration.zotero.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 外部资源与内部实体映射：外部 ID 与内部主键分离，唯一键保证重复导入幂等。
 * 软删除采用 deleted = 本行 id，查询显式过滤 deleted = 0。
 */
@TableName("biz_external_resource_mapping")
public class ExternalResourceMapping {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long integrationId;
    private String provider;
    private String externalLibraryType;
    private String externalLibraryId;
    private String externalKey;
    private Long externalVersion;
    /** PAPER / FILE / ANNOTATION / ATTACHMENT / COLLECTION */
    private String internalType;
    private Long internalId;
    private String syncStatus;
    private LocalDateTime lastSyncedAt;
    private String extra;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getIntegrationId() {
        return integrationId;
    }

    public void setIntegrationId(Long integrationId) {
        this.integrationId = integrationId;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getExternalLibraryType() {
        return externalLibraryType;
    }

    public void setExternalLibraryType(String externalLibraryType) {
        this.externalLibraryType = externalLibraryType;
    }

    public String getExternalLibraryId() {
        return externalLibraryId;
    }

    public void setExternalLibraryId(String externalLibraryId) {
        this.externalLibraryId = externalLibraryId;
    }

    public String getExternalKey() {
        return externalKey;
    }

    public void setExternalKey(String externalKey) {
        this.externalKey = externalKey;
    }

    public Long getExternalVersion() {
        return externalVersion;
    }

    public void setExternalVersion(Long externalVersion) {
        this.externalVersion = externalVersion;
    }

    public String getInternalType() {
        return internalType;
    }

    public void setInternalType(String internalType) {
        this.internalType = internalType;
    }

    public Long getInternalId() {
        return internalId;
    }

    public void setInternalId(Long internalId) {
        this.internalId = internalId;
    }

    public String getSyncStatus() {
        return syncStatus;
    }

    public void setSyncStatus(String syncStatus) {
        this.syncStatus = syncStatus;
    }

    public LocalDateTime getLastSyncedAt() {
        return lastSyncedAt;
    }

    public void setLastSyncedAt(LocalDateTime lastSyncedAt) {
        this.lastSyncedAt = lastSyncedAt;
    }

    public String getExtra() {
        return extra;
    }

    public void setExtra(String extra) {
        this.extra = extra;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
