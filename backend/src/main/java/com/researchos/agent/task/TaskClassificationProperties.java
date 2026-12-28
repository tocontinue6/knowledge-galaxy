package com.researchos.agent.task;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 任务分类配置：模型辅助分类默认关闭（先完成规则回归再开启），
 * 复杂度弱信号阈值与模型调用超时均可配置。
 */
@Component
@ConfigurationProperties(prefix = "app.agent.task")
public class TaskClassificationProperties {

    /** 模型辅助分类开关；关闭时复杂请求仍是规则分类，状态记为 DEGRADED/MODEL_DISABLED */
    private boolean modelAssistEnabled = false;
    /** 消息长度弱信号阈值（字符） */
    private int complexityCharThreshold = 60;
    /** 模型输出子任务数量上限 */
    private int maxSubTasks = 3;
    /** 模型辅助分类同步耗时上限 */
    private long timeoutMs = 3000L;

    public boolean isModelAssistEnabled() {
        return modelAssistEnabled;
    }

    public void setModelAssistEnabled(boolean modelAssistEnabled) {
        this.modelAssistEnabled = modelAssistEnabled;
    }

    public int getComplexityCharThreshold() {
        return complexityCharThreshold;
    }

    public void setComplexityCharThreshold(int complexityCharThreshold) {
        this.complexityCharThreshold = complexityCharThreshold;
    }

    public int getMaxSubTasks() {
        return maxSubTasks;
    }

    public void setMaxSubTasks(int maxSubTasks) {
        this.maxSubTasks = maxSubTasks;
    }

    public long getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }
}
