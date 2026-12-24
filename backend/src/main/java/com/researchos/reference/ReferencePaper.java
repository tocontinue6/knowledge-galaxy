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
    /** 候选来源方向：REFERENCE（向前追溯参考文献）/ CITING（向后追踪被引文献）/ MANUAL */
    private String sourceType;
    /** GROBID 提取顺序，从 1 开始；向后追踪候选为空 */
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
    /** AI 精筛：研究内容相关性（0-100） */
    private BigDecimal contentRelevance;
    /** AI 精筛：研究方法相关性（0-100） */
    private BigDecimal methodRelevance;
    /** 相关性类型：CONTENT / METHOD / BOTH / GENERAL */
    private String relevanceType;
    /** 程序初筛年份优先级：RECENT_3Y / RECENT_5Y / OLDER / UNKNOWN */
    private String yearPriority;
    /** AI 精筛推荐理由 */
    private String screeningReason;
    /** AI 精筛置信度：HIGH / MEDIUM / LOW */
    private String screeningConfidence;
    /** AI 精筛快照（模型、任务、两类相关性、内容/方法理由、年份价值） */
    private String screeningSnapshot;
    /** 跨论文关联类型：A 相同具体知识实体 / B 同一知识体系成员 / C 版本变体 / D 相同研究问题其他技术路线 */
    private String connectionType;
    /** 知识节点关联综合评分（0-100） */
    private BigDecimal associationScore;
    /** 推荐等级：HIGH / MEDIUM / SUPPLEMENT / NOT_RECOMMENDED */
    private String recommendationLevel;
    /** 对应的核心论文正式图谱知识节点 ID */
    private Long matchedKnowledgeNodeId;
    private String matchedKnowledgeNodeTitle;
    private String matchedKnowledgeNodeType;
    /** AI 关联推荐理由（技术异同与关联解释） */
    private String associationReason;
    /** 核心论文知识节点原文证据摘要 */
    private String coreEvidence;
    /** 候选论文原文/摘要证据摘要 */
    private String candidateEvidence;
    /** 证据完整程度：FULL_TEXT / ABSTRACT_ONLY / TITLE_ONLY / NONE */
    private String evidenceCompleteness;
    /** 关联验证状态：CONFIRMED / PENDING_VERIFY / NOT_VERIFIED */
    private String verificationStatus;
    /** AI 关联判定完整快照 */
    private String associationSnapshot;
    private LocalDateTime associationUpdatedAt;
    /** 确认纳入状态：NOT_INCLUDED / INCLUDED */
    private String includedStatus;
    /** 确认纳入后的项目论文 biz_paper.id */
    private Long includedPaperId;
    private LocalDateTime includedAt;
    /** 纳入后的基础提取状态：PENDING / PROCESSING / COMPLETED / PARTIAL / FAILED / DOWNLOAD_FAILED / PARSE_FAILED */
    private String basicExtractionStatus;
    /** 基础提取失败或未完成原因 */
    private String basicExtractionError;
    /** 关联的基础提取记录 ID */
    private Long basicExtractionId;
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

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public BigDecimal getContentRelevance() {
        return contentRelevance;
    }

    public void setContentRelevance(BigDecimal contentRelevance) {
        this.contentRelevance = contentRelevance;
    }

    public BigDecimal getMethodRelevance() {
        return methodRelevance;
    }

    public void setMethodRelevance(BigDecimal methodRelevance) {
        this.methodRelevance = methodRelevance;
    }

    public String getRelevanceType() {
        return relevanceType;
    }

    public void setRelevanceType(String relevanceType) {
        this.relevanceType = relevanceType;
    }

    public String getYearPriority() {
        return yearPriority;
    }

    public void setYearPriority(String yearPriority) {
        this.yearPriority = yearPriority;
    }

    public String getScreeningReason() {
        return screeningReason;
    }

    public void setScreeningReason(String screeningReason) {
        this.screeningReason = screeningReason;
    }

    public String getScreeningConfidence() {
        return screeningConfidence;
    }

    public void setScreeningConfidence(String screeningConfidence) {
        this.screeningConfidence = screeningConfidence;
    }

    public String getScreeningSnapshot() {
        return screeningSnapshot;
    }

    public void setScreeningSnapshot(String screeningSnapshot) {
        this.screeningSnapshot = screeningSnapshot;
    }

    public String getIncludedStatus() {
        return includedStatus;
    }

    public void setIncludedStatus(String includedStatus) {
        this.includedStatus = includedStatus;
    }

    public Long getIncludedPaperId() {
        return includedPaperId;
    }

    public void setIncludedPaperId(Long includedPaperId) {
        this.includedPaperId = includedPaperId;
    }

    public LocalDateTime getIncludedAt() {
        return includedAt;
    }

    public void setIncludedAt(LocalDateTime includedAt) {
        this.includedAt = includedAt;
    }

    public String getBasicExtractionStatus() {
        return basicExtractionStatus;
    }

    public void setBasicExtractionStatus(String basicExtractionStatus) {
        this.basicExtractionStatus = basicExtractionStatus;
    }

    public String getBasicExtractionError() {
        return basicExtractionError;
    }

    public void setBasicExtractionError(String basicExtractionError) {
        this.basicExtractionError = basicExtractionError;
    }

    public Long getBasicExtractionId() {
        return basicExtractionId;
    }

    public void setBasicExtractionId(Long basicExtractionId) {
        this.basicExtractionId = basicExtractionId;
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

    public String getConnectionType() {
        return connectionType;
    }

    public void setConnectionType(String connectionType) {
        this.connectionType = connectionType;
    }

    public BigDecimal getAssociationScore() {
        return associationScore;
    }

    public void setAssociationScore(BigDecimal associationScore) {
        this.associationScore = associationScore;
    }

    public String getRecommendationLevel() {
        return recommendationLevel;
    }

    public void setRecommendationLevel(String recommendationLevel) {
        this.recommendationLevel = recommendationLevel;
    }

    public Long getMatchedKnowledgeNodeId() {
        return matchedKnowledgeNodeId;
    }

    public void setMatchedKnowledgeNodeId(Long matchedKnowledgeNodeId) {
        this.matchedKnowledgeNodeId = matchedKnowledgeNodeId;
    }

    public String getMatchedKnowledgeNodeTitle() {
        return matchedKnowledgeNodeTitle;
    }

    public void setMatchedKnowledgeNodeTitle(String matchedKnowledgeNodeTitle) {
        this.matchedKnowledgeNodeTitle = matchedKnowledgeNodeTitle;
    }

    public String getMatchedKnowledgeNodeType() {
        return matchedKnowledgeNodeType;
    }

    public void setMatchedKnowledgeNodeType(String matchedKnowledgeNodeType) {
        this.matchedKnowledgeNodeType = matchedKnowledgeNodeType;
    }

    public String getAssociationReason() {
        return associationReason;
    }

    public void setAssociationReason(String associationReason) {
        this.associationReason = associationReason;
    }

    public String getCoreEvidence() {
        return coreEvidence;
    }

    public void setCoreEvidence(String coreEvidence) {
        this.coreEvidence = coreEvidence;
    }

    public String getCandidateEvidence() {
        return candidateEvidence;
    }

    public void setCandidateEvidence(String candidateEvidence) {
        this.candidateEvidence = candidateEvidence;
    }

    public String getEvidenceCompleteness() {
        return evidenceCompleteness;
    }

    public void setEvidenceCompleteness(String evidenceCompleteness) {
        this.evidenceCompleteness = evidenceCompleteness;
    }

    public String getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(String verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public String getAssociationSnapshot() {
        return associationSnapshot;
    }

    public void setAssociationSnapshot(String associationSnapshot) {
        this.associationSnapshot = associationSnapshot;
    }

    public LocalDateTime getAssociationUpdatedAt() {
        return associationUpdatedAt;
    }

    public void setAssociationUpdatedAt(LocalDateTime associationUpdatedAt) {
        this.associationUpdatedAt = associationUpdatedAt;
    }
}
