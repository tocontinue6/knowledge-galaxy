package com.researchos.annotation;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * PDF 高亮与批注。按用户隔离（user_id），同一文献的批注对其他用户不可见。
 * rects 为归一化坐标 JSON 文本（x/y/width/height 均为 0-1），页内定位与缩放解耦。
 */
@TableName("biz_paper_annotation")
public class PaperAnnotation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long paperId;
    private Long userId;
    private Integer pageNumber;
    private String quote;
    private String comment;
    /** BLUE / GREEN / YELLOW / ORANGE / PINK / PURPLE / RED / INK / GRAY，与前端保持同一取值 */
    private String color;
    /** JSON 数组文本： [{"x":0.1,"y":0.2,"width":0.3,"height":0.02}] */
    private String rects;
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

    public String getRects() {
        return rects;
    }

    public void setRects(String rects) {
        this.rects = rects;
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
