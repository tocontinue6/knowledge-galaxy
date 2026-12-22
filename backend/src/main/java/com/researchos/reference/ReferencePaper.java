package com.researchos.reference;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 核心论文的直接参考文献记录（阶段 2 起落库）。
 * 与旧 biz_paper_reference（引用关系/引用意图）语义隔离，不混写。
 * 文献记录与下载任务分离，下载状态仅作为文献记录的当前状态。
 */
@TableName("biz_reference_paper")
public class ReferencePaper {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long corePaperId;
    /** GROBID 提取顺序，从 1 开始 */
    private Integer referenceIndex;
    /** TEI biblStruct 的 xml:id（如 b0），用于关联正文引用上下文 */
    private String teiId;
    private String title;
    /** JSON 数组文本（作者展示名列表） */
    private String authors;
    private Integer year;
    private String doi;
    private String journal;
    private String oaStatus;
    private String oaUrl;
    private String landingPageUrl;
    private String oaLocations;
    private String abstractText;
    /** GROBID 返回的原始参考文献文本（仅压缩空白） */
    private String referenceText;
    /** JSON 数组文本（正文引用上下文句子） */
    private String citationContext;
    private String matchStatus;
    private String matchConfidence;
    private String matchSource;
    private String openalexId;
    private String semanticScholarId;
    private String searchCandidate;
    /** AI 重要程度分析快照（模型、权重、五维分与最终结论） */
    private String analysisSnapshot;
    private String externalId;
    private String importanceLevel;
    private BigDecimal importanceScore;
    private String citationType;
    private String recommendationReason;
    private String recommendationConfidence;
    private String downloadStatus;
    private Long fileId;
    private String filePath;
    private String fileSource;
    private String versionType;
    private String failureReason;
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

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public Long getCorePaperId() {
        return corePaperId;
    }

    public void setCorePaperId(Long corePaperId) {
        this.corePaperId = corePaperId;
    }

    public Integer getReferenceIndex() {
        return referenceIndex;
    }

    public void setReferenceIndex(Integer referenceIndex) {
        this.referenceIndex = referenceIndex;
    }

    public String getTeiId() {
        return teiId;
    }

    public void setTeiId(String teiId) {
        this.teiId = teiId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAuthors() {
        return authors;
    }

    public void setAuthors(String authors) {
        this.authors = authors;
    }

    public Integer getYear() {
        return year;
    }

    public void setYear(Integer year) {
        this.year = year;
    }

    public String getDoi() {
        return doi;
    }

    public void setDoi(String doi) {
        this.doi = doi;
    }

    public String getJournal() {
        return journal;
    }

    public void setJournal(String journal) {
        this.journal = journal;
    }

    public String getOaStatus() {
        return oaStatus;
    }

    public void setOaStatus(String oaStatus) {
        this.oaStatus = oaStatus;
    }

    public String getOaUrl() {
        return oaUrl;
    }

    public void setOaUrl(String oaUrl) {
        this.oaUrl = oaUrl;
    }

    public String getLandingPageUrl() {
        return landingPageUrl;
    }

    public void setLandingPageUrl(String landingPageUrl) {
        this.landingPageUrl = landingPageUrl;
    }

    public String getOaLocations() {
        return oaLocations;
    }

    public void setOaLocations(String oaLocations) {
        this.oaLocations = oaLocations;
    }

    public String getOpenalexId() {
        return openalexId;
    }

    public void setOpenalexId(String openalexId) {
        this.openalexId = openalexId;
    }

    public String getSemanticScholarId() {
        return semanticScholarId;
    }

    public void setSemanticScholarId(String semanticScholarId) {
        this.semanticScholarId = semanticScholarId;
    }

    public String getSearchCandidate() {
        return searchCandidate;
    }

    public void setSearchCandidate(String searchCandidate) {
        this.searchCandidate = searchCandidate;
    }

    public String getAnalysisSnapshot() {
        return analysisSnapshot;
    }

    public void setAnalysisSnapshot(String analysisSnapshot) {
        this.analysisSnapshot = analysisSnapshot;
    }

    public String getAbstractText() {
        return abstractText;
    }

    public void setAbstractText(String abstractText) {
        this.abstractText = abstractText;
    }

    public String getReferenceText() {
        return referenceText;
    }

    public void setReferenceText(String referenceText) {
        this.referenceText = referenceText;
    }

    public String getCitationContext() {
        return citationContext;
    }

    public void setCitationContext(String citationContext) {
        this.citationContext = citationContext;
    }

    public String getMatchStatus() {
        return matchStatus;
    }

    public void setMatchStatus(String matchStatus) {
        this.matchStatus = matchStatus;
    }

    public String getMatchConfidence() {
        return matchConfidence;
    }

    public void setMatchConfidence(String matchConfidence) {
        this.matchConfidence = matchConfidence;
    }

    public String getMatchSource() {
        return matchSource;
    }

    public void setMatchSource(String matchSource) {
        this.matchSource = matchSource;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public String getImportanceLevel() {
        return importanceLevel;
    }

    public void setImportanceLevel(String importanceLevel) {
        this.importanceLevel = importanceLevel;
    }

    public BigDecimal getImportanceScore() {
        return importanceScore;
    }

    public void setImportanceScore(BigDecimal importanceScore) {
        this.importanceScore = importanceScore;
    }

    public String getCitationType() {
        return citationType;
    }

    public void setCitationType(String citationType) {
        this.citationType = citationType;
    }

    public String getRecommendationReason() {
        return recommendationReason;
    }

    public void setRecommendationReason(String recommendationReason) {
        this.recommendationReason = recommendationReason;
    }

    public String getRecommendationConfidence() {
        return recommendationConfidence;
    }

    public void setRecommendationConfidence(String recommendationConfidence) {
        this.recommendationConfidence = recommendationConfidence;
    }

    public String getDownloadStatus() {
        return downloadStatus;
    }

    public void setDownloadStatus(String downloadStatus) {
        this.downloadStatus = downloadStatus;
    }

    public Long getFileId() {
        return fileId;
    }

    public void setFileId(Long fileId) {
        this.fileId = fileId;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getFileSource() {
        return fileSource;
    }

    public void setFileSource(String fileSource) {
        this.fileSource = fileSource;
    }

    public String getVersionType() {
        return versionType;
    }

    public void setVersionType(String versionType) {
        this.versionType = versionType;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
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
