package com.researchos.agent.evidence;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 证据融合预算：按材料类型分配上下文字符数，超出即截断并标记。
 */
@Component
@ConfigurationProperties(prefix = "app.agent.evidence")
public class EvidenceProperties {

    private int totalChars = 6000;
    private int chunkChars = 2400;
    private int relationChars = 1800;
    private int knowledgeChars = 1200;
    private int relationEvidenceChars = 600;
    private int minHits = 1;
    /** 按真实检索分数分布校准：向量+关键词混合分常见 0.05~0.10，过高会误判证据不足 */
    private double minScore = 0.02;

    public int getTotalChars() {
        return totalChars;
    }

    public void setTotalChars(int totalChars) {
        this.totalChars = totalChars;
    }

    public int getChunkChars() {
        return chunkChars;
    }

    public void setChunkChars(int chunkChars) {
        this.chunkChars = chunkChars;
    }

    public int getRelationChars() {
        return relationChars;
    }

    public void setRelationChars(int relationChars) {
        this.relationChars = relationChars;
    }

    public int getKnowledgeChars() {
        return knowledgeChars;
    }

    public void setKnowledgeChars(int knowledgeChars) {
        this.knowledgeChars = knowledgeChars;
    }

    public int getRelationEvidenceChars() {
        return relationEvidenceChars;
    }

    public void setRelationEvidenceChars(int relationEvidenceChars) {
        this.relationEvidenceChars = relationEvidenceChars;
    }

    public int getMinHits() {
        return minHits;
    }

    public void setMinHits(int minHits) {
        this.minHits = minHits;
    }

    public double getMinScore() {
        return minScore;
    }

    public void setMinScore(double minScore) {
        this.minScore = minScore;
    }
}
