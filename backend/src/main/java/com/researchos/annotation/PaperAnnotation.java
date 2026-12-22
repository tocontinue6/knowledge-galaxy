package com.researchos.annotation;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * PDF 批注（统一批注模型）。按用户隔离（user_id），同一文献的批注对其他用户不可见。
 * rects 为归一化坐标 JSON 文本（x/y/width/height 均为 0-1），页内定位与缩放解耦。
 * annotationType 取值：HIGHLIGHT / UNDERLINE / TEXT / NOTE / AREA / INK；
 * source 取值：LOCAL / ZOTERO；syncStatus 取值见方案 §6.1；extra 存墨迹路径与外部原始 JSON。
 */
@TableName("biz_paper_annotation")
public class PaperAnnotation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long paperId;
    private Long pdfId;
    private Long userId;
    private Integer pageNumber;
    private String quote;
    private String comment;
    /** 颜色：hex（#RRGGBB）或历史枚举名（BLUE / GREEN / YELLOW / ...），前后端共用 */
    private String color;
    /** 批注类型：HIGHLIGHT / UNDERLINE / TEXT / NOTE / AREA / INK */
    private String annotationType;
    /** 业务状态：ACTIVE / INVALIDATED */
    private String status;
    /** JSON 数组文本： [{"x":0.1,"y":0.2,"width":0.3,"height":0.02}] */
    private String rects;
    /** JSON 对象文本：墨迹路径 inkPaths、区域几何、外部原始 JSON 等扩展信息 */
    private String extra;
    /** 来源：LOCAL / ZOTERO */
    private String source;
    /** 同步状态：LOCAL_ONLY / SYNCED / REMOTE_DELETED / SYNC_FAILED / CONFLICT */
    private String syncStatus;
    /** JSON 数组文本：批注标签 */
    private String tags;
    private BigDecimal pageWidth;
    private BigDecimal pageHeight;
    private String prefixText;
    private String suffixText;
    private Integer textOffsetStart;
    private Integer textOffsetEnd;
    private String pdfFileHash;
    private String annotationSortIndex;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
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

    public Long getPdfId() {
        return pdfId;
    }

    public void setPdfId(Long pdfId) {
        this.pdfId = pdfId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(Integer pageNumber) {
        this.pageNumber = pageNumber;
    }

    public String getQuote() {
        return quote;
    }

    public void setQuote(String quote) {
        this.quote = quote;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public String getAnnotationType() {
        return annotationType;
    }

    public void setAnnotationType(String annotationType) {
        this.annotationType = annotationType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getRects() {
        return rects;
    }

    public void setRects(String rects) {
        this.rects = rects;
    }

    public String getExtra() {
        return extra;
    }

    public void setExtra(String extra) {
        this.extra = extra;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getSyncStatus() {
        return syncStatus;
    }

    public void setSyncStatus(String syncStatus) {
        this.syncStatus = syncStatus;
    }

    public String getTags() {
        return tags;
    }

    public void setTags(String tags) {
        this.tags = tags;
    }

    public BigDecimal getPageWidth() {
        return pageWidth;
    }

    public void setPageWidth(BigDecimal pageWidth) {
        this.pageWidth = pageWidth;
    }

    public BigDecimal getPageHeight() {
        return pageHeight;
    }

    public void setPageHeight(BigDecimal pageHeight) {
        this.pageHeight = pageHeight;
    }

    public String getPrefixText() {
        return prefixText;
    }

    public void setPrefixText(String prefixText) {
        this.prefixText = prefixText;
    }

    public String getSuffixText() {
        return suffixText;
    }

    public void setSuffixText(String suffixText) {
        this.suffixText = suffixText;
    }

    public Integer getTextOffsetStart() {
        return textOffsetStart;
    }

    public void setTextOffsetStart(Integer textOffsetStart) {
        this.textOffsetStart = textOffsetStart;
    }

    public Integer getTextOffsetEnd() {
        return textOffsetEnd;
    }

    public void setTextOffsetEnd(Integer textOffsetEnd) {
        this.textOffsetEnd = textOffsetEnd;
    }

    public String getPdfFileHash() {
        return pdfFileHash;
    }

    public void setPdfFileHash(String pdfFileHash) {
        this.pdfFileHash = pdfFileHash;
    }

    public String getAnnotationSortIndex() {
        return annotationSortIndex;
    }

    public void setAnnotationSortIndex(String annotationSortIndex) {
        this.annotationSortIndex = annotationSortIndex;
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
