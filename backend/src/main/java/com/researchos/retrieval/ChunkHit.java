package com.researchos.retrieval;

/**
 * 关键词召回的命中行：chunk 文本与原始相关度。score 为数据库返回的原始分，
 * 由 KeywordStore 统一归一化后再参与重排。
 */
public class ChunkHit {

    private Long chunkId;
    private Long paperId;
    private Integer pageNumber;
    private String sectionTitle;
    private String chunkText;
    private Double score;

    public Long getChunkId() {
        return chunkId;
    }

    public void setChunkId(Long chunkId) {
        this.chunkId = chunkId;
    }

    public Long getPaperId() {
        return paperId;
    }

    public void setPaperId(Long paperId) {
        this.paperId = paperId;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(Integer pageNumber) {
        this.pageNumber = pageNumber;
    }

    public String getSectionTitle() {
        return sectionTitle;
    }

    public void setSectionTitle(String sectionTitle) {
        this.sectionTitle = sectionTitle;
    }

    public String getChunkText() {
        return chunkText;
    }

    public void setChunkText(String chunkText) {
        this.chunkText = chunkText;
    }

    public Double getScore() {
        return score;
    }

    public void setScore(Double score) {
        this.score = score;
    }
}
