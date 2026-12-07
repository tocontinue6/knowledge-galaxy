package com.researchos.literature;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 文献引用关系（本条文献引用了哪些文献）。
 * 表内只有 created_at 与 deleted，无 updated_at / version，因此实体不声明这些字段。
 * 语义分析字段由 AI 生成，analysis_status 标记是否已分析。
 */
@TableName("biz_paper_reference")
public class PaperReference {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long paperId;
    private String citedTitle;
    private String citedDoi;
    private Integer citedYear;
    private String rawText;
    private String citationIntent;
    private String relationType;
    private String analysisText;
    private Integer evidencePage;
    private String evidenceText;
    private BigDecimal confidence;
    private String analysisStatus;
    private LocalDateTime analyzedAt;
    private Long analyzedBy;
    private Integer correctedFlag;
    private Long correctedBy;
    private LocalDateTime correctedAt;
    private String correctionNote;
    private LocalDateTime createdAt;
    private Long deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getPaperId() {
        return paperId;
    }

    public void setPaperId(Long paperId) {
        this.paperId = paperId;
    }

    public String getCitedTitle() {
        return citedTitle;
    }

    public void setCitedTitle(String citedTitle) {
        this.citedTitle = citedTitle;
    }

    public String getCitedDoi() {
        return citedDoi;
    }

    public void setCitedDoi(String citedDoi) {
        this.citedDoi = citedDoi;
    }

    public Integer getCitedYear() {
        return citedYear;
    }

    public void setCitedYear(Integer citedYear) {
        this.citedYear = citedYear;
    }

    public String getRawText() {
        return rawText;
    }

    public void setRawText(String rawText) {
        this.rawText = rawText;
    }

    public String getCitationIntent() {
        return citationIntent;
    }

    public void setCitationIntent(String citationIntent) {
        this.citationIntent = citationIntent;
    }

    public String getRelationType() {
        return relationType;
    }

    public void setRelationType(String relationType) {
        this.relationType = relationType;
    }

    public String getAnalysisText() {
        return analysisText;
    }

    public void setAnalysisText(String analysisText) {
        this.analysisText = analysisText;
    }

    public Integer getEvidencePage() {
        return evidencePage;
    }

    public void setEvidencePage(Integer evidencePage) {
        this.evidencePage = evidencePage;
    }

    public String getEvidenceText() {
        return evidenceText;
    }

    public void setEvidenceText(String evidenceText) {
        this.evidenceText = evidenceText;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public void setConfidence(BigDecimal confidence) {
        this.confidence = confidence;
    }

    public String getAnalysisStatus() {
        return analysisStatus;
    }

    public void setAnalysisStatus(String analysisStatus) {
        this.analysisStatus = analysisStatus;
    }

    public LocalDateTime getAnalyzedAt() {
        return analyzedAt;
    }

    public void setAnalyzedAt(LocalDateTime analyzedAt) {
        this.analyzedAt = analyzedAt;
    }

    public Long getAnalyzedBy() {
        return analyzedBy;
    }

    public void setAnalyzedBy(Long analyzedBy) {
        this.analyzedBy = analyzedBy;
    }

    public Integer getCorrectedFlag() {
        return correctedFlag;
    }

    public void setCorrectedFlag(Integer correctedFlag) {
        this.correctedFlag = correctedFlag;
    }

    public Long getCorrectedBy() {
        return correctedBy;
    }

    public void setCorrectedBy(Long correctedBy) {
        this.correctedBy = correctedBy;
    }

    public LocalDateTime getCorrectedAt() {
        return correctedAt;
    }

    public void setCorrectedAt(LocalDateTime correctedAt) {
        this.correctedAt = correctedAt;
    }

    public String getCorrectionNote() {
        return correctionNote;
    }

    public void setCorrectionNote(String correctionNote) {
        this.correctionNote = correctionNote;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
