package com.researchos.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户级 AI 偏好：演示模式与设置来源。
 * manual_override=1 表示用户手动设置，自动解除规则不再覆盖用户意图。
 */
@TableName("biz_user_ai_preference")
public class UserAiPreference {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    /** 0=真实调用 1=离线演示 */
    private Integer demoMode;
    /** 0=默认/自动 1=用户手动设置 */
    private Integer manualOverride;
    /** 0=关闭 1=主模型失败时自动回退平台模型 */
    private Integer fallbackEnabled;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Integer version;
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

    public Integer getDemoMode() {
        return demoMode;
    }

    public void setDemoMode(Integer demoMode) {
        this.demoMode = demoMode;
    }

    public Integer getManualOverride() {
        return manualOverride;
    }

    public void setManualOverride(Integer manualOverride) {
        this.manualOverride = manualOverride;
    }

    public Integer getFallbackEnabled() {
        return fallbackEnabled;
    }

    public void setFallbackEnabled(Integer fallbackEnabled) {
        this.fallbackEnabled = fallbackEnabled;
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

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(Long updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
