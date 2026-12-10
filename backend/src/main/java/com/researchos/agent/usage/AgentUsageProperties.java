package com.researchos.agent.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Agent 用量预算配置：超过阈值时文档动作必须二次确认。
 */
@Component
@ConfigurationProperties(prefix = "app.agent")
public class AgentUsageProperties {

    private int usageThresholdTokens = 8000;

    public int getUsageThresholdTokens() {
        return usageThresholdTokens;
    }

    public void setUsageThresholdTokens(int usageThresholdTokens) {
        this.usageThresholdTokens = usageThresholdTokens;
    }
}
