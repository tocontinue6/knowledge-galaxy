package com.researchos.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 平台模型目录：管理员维护的模型价格与展示信息，按 model_name 关联平台默认模型。
 * 目录只决定展示与计费参数，不参与用户模型选择；所有查询显式带 deleted = 0。
 */
@TableName("biz_model_catalog")
public class ModelCatalog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String modelName;
    private String displayName;
    private String provider;
    /** 能力标签，逗号分隔：reasoning,vision,tool,long-context */
    private String capabilityTags;
    private Integer contextLength;
    /** 每千输入 token 价格（微分） */
    private Long inputPriceMicros;
    /** 每千输出 token 价格（微分） */
    private Long outputPriceMicros;
    /** 倍率，万分比；10000 = 1 倍 */
    private Integer multiplierBp;
    /** 1 = 限时免费，费用记 0 */
    private Integer freeFlag;
    private Integer active;
    private Integer sortNo;
    private String remark;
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

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getCapabilityTags() {
        return capabilityTags;
    }

    public void setCapabilityTags(String capabilityTags) {
        this.capabilityTags = capabilityTags;
    }

    public Integer getContextLength() {
        return contextLength;
    }

    public void setContextLength(Integer contextLength) {
        this.contextLength = contextLength;
    }

    public Long getInputPriceMicros() {
        return inputPriceMicros;
    }

    public void setInputPriceMicros(Long inputPriceMicros) {
        this.inputPriceMicros = inputPriceMicros;
    }

    public Long getOutputPriceMicros() {
        return outputPriceMicros;
    }

    public void setOutputPriceMicros(Long outputPriceMicros) {
        this.outputPriceMicros = outputPriceMicros;
    }

    public Integer getMultiplierBp() {
        return multiplierBp;
    }

    public void setMultiplierBp(Integer multiplierBp) {
        this.multiplierBp = multiplierBp;
    }

    public Integer getFreeFlag() {
        return freeFlag;
    }

    public void setFreeFlag(Integer freeFlag) {
        this.freeFlag = freeFlag;
    }

    public Integer getActive() {
        return active;
    }

    public void setActive(Integer active) {
        this.active = active;
    }

    public Integer getSortNo() {
        return sortNo;
    }

    public void setSortNo(Integer sortNo) {
        this.sortNo = sortNo;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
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
