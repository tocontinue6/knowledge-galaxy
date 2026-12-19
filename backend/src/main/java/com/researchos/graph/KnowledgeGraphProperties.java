package com.researchos.graph;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 知识图谱查询引擎配置。
 *
 * <p>provider：mysql=全部走 MySQL；neo4j_shadow=MySQL 正式返回、Neo4j 对比；
 * auto=按项目投影状态路由；neo4j=管理员强制 Neo4j。fallback-to-mysql 为全局紧急回退开关。</p>
 */
@Component
@ConfigurationProperties(prefix = "app.knowledge-graph")
public class KnowledgeGraphProperties {

    private String provider = "auto";
    private boolean fallbackToMysql = true;
    private Shadow shadow = new Shadow();
    private Projection projection = new Projection();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public boolean isFallbackToMysql() {
        return fallbackToMysql;
    }

    public void setFallbackToMysql(boolean fallbackToMysql) {
        this.fallbackToMysql = fallbackToMysql;
    }

    public Shadow getShadow() {
        return shadow;
    }

    public void setShadow(Shadow shadow) {
        this.shadow = shadow;
    }

    public Projection getProjection() {
        return projection;
    }

    public void setProjection(Projection projection) {
        this.projection = projection;
    }

    /** Shadow 对比参数：超时与采样率，对应 app.knowledge-graph.shadow */
    public static class Shadow {

        private long timeoutMs = 300;
        private double sampleRate = 1.0;

        public long getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(long timeoutMs) {
            this.timeoutMs = timeoutMs;
        }

        public double getSampleRate() {
            return sampleRate;
        }

        public void setSampleRate(double sampleRate) {
            this.sampleRate = sampleRate;
        }
    }

    /** 投影回填与 Outbox 消费参数，对应 app.knowledge-graph.projection */
    public static class Projection {

        private int batchSize = 200;
        private long pollIntervalMs = 1500;
        private int maxRetry = 5;
        private int leaseSeconds = 60;

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public long getPollIntervalMs() {
            return pollIntervalMs;
        }

        public void setPollIntervalMs(long pollIntervalMs) {
            this.pollIntervalMs = pollIntervalMs;
        }

        public int getMaxRetry() {
            return maxRetry;
        }

        public void setMaxRetry(int maxRetry) {
            this.maxRetry = maxRetry;
        }

        public int getLeaseSeconds() {
            return leaseSeconds;
        }

        public void setLeaseSeconds(int leaseSeconds) {
            this.leaseSeconds = leaseSeconds;
        }
    }
}
