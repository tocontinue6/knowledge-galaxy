package com.researchos.reference.analysis;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 引用文献 AI 重要程度分析配置（指令 §2.5）。
 * 评分权重按「方法与模型 30%、研究问题 20%、引用作用 20%、实验 15%、内容 15%」默认配置，
 * 全部支持环境变量覆盖；修改权重后不需要改代码。
 */
@Component
@ConfigurationProperties(prefix = "app.reference-analysis")
public class ReferenceAnalysisProperties {

    /** 每批发送给模型的参考文献条数 */
    private int batchSize = 8;
    /** 核心论文摘要最大字符数 */
    private int coreAbstractChars = 1500;
    /** 单条参考文献摘要最大字符数 */
    private int refAbstractChars = 900;
    /** 单条参考文献正文引用上下文最大字符数 */
    private int citationContextChars = 600;

    private Weights weights = new Weights();

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getCoreAbstractChars() {
        return coreAbstractChars;
    }

    public void setCoreAbstractChars(int coreAbstractChars) {
        this.coreAbstractChars = coreAbstractChars;
    }

    public int getRefAbstractChars() {
        return refAbstractChars;
    }

    public void setRefAbstractChars(int refAbstractChars) {
        this.refAbstractChars = refAbstractChars;
    }

    public int getCitationContextChars() {
        return citationContextChars;
    }

    public void setCitationContextChars(int citationContextChars) {
        this.citationContextChars = citationContextChars;
    }

    public Weights getWeights() {
        return weights;
    }

    public void setWeights(Weights weights) {
        this.weights = weights == null ? new Weights() : weights;
    }

    /** 五维评分权重，建议合计 1.0；后端计算时按权重总和归一化。 */
    public static class Weights {
        private BigDecimal methodModel = new BigDecimal("0.30");
        private BigDecimal researchQuestion = new BigDecimal("0.20");
        private BigDecimal citationRole = new BigDecimal("0.20");
        private BigDecimal experiment = new BigDecimal("0.15");
        private BigDecimal content = new BigDecimal("0.15");

        public BigDecimal getMethodModel() {
            return methodModel;
        }

        public void setMethodModel(BigDecimal methodModel) {
            this.methodModel = methodModel;
        }

        public BigDecimal getResearchQuestion() {
            return researchQuestion;
        }

        public void setResearchQuestion(BigDecimal researchQuestion) {
            this.researchQuestion = researchQuestion;
        }

        public BigDecimal getCitationRole() {
            return citationRole;
        }

        public void setCitationRole(BigDecimal citationRole) {
            this.citationRole = citationRole;
        }

        public BigDecimal getExperiment() {
            return experiment;
        }

        public void setExperiment(BigDecimal experiment) {
            this.experiment = experiment;
        }

        public BigDecimal getContent() {
            return content;
        }

        public void setContent(BigDecimal content) {
            this.content = content;
        }
    }
}
