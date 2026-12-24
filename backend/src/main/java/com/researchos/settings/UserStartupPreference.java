package com.researchos.settings;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户启动偏好：登录后的启动模式、首次产品介绍完成状态、最近观看版本与减少动态效果。
 * 所有查询显式带 deleted = 0。
 */
@TableName("biz_user_startup_preference")
public class UserStartupPreference {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    /** AUTO_FAST / SHOW_INTRO / ASK_EACH_TIME */
    private String startupMode;
    /** 0=未完成首次产品介绍 1=已完成 */
    private Integer onboardingCompleted;
    private String lastIntroVersion;
    /** 0=关闭 1=开启减少动态效果 */
    private Integer reduceMotion;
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

    public String getStartupMode() {
        return startupMode;
    }

    public void setStartupMode(String startupMode) {
        this.startupMode = startupMode;
    }

    public Integer getOnboardingCompleted() {
        return onboardingCompleted;
    }

    public void setOnboardingCompleted(Integer onboardingCompleted) {
        this.onboardingCompleted = onboardingCompleted;
    }

    public String getLastIntroVersion() {
        return lastIntroVersion;
    }

    public void setLastIntroVersion(String lastIntroVersion) {
        this.lastIntroVersion = lastIntroVersion;
    }

    public Integer getReduceMotion() {
        return reduceMotion;
    }

    public void setReduceMotion(Integer reduceMotion) {
        this.reduceMotion = reduceMotion;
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
