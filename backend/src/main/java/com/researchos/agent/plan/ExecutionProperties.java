package com.researchos.agent.plan;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 工具执行预算：单次运行的工具调用次数与总耗时上限，超出后停止后续工具并继续生成回答。
 */
@Component
@ConfigurationProperties(prefix = "app.agent.execution")
public class ExecutionProperties {

    private int maxTools = 8;
    private long maxToolMillis = 15000L;

    public int getMaxTools() {
        return maxTools;
    }

    public void setMaxTools(int maxTools) {
        this.maxTools = maxTools;
    }

    public long getMaxToolMillis() {
        return maxToolMillis;
    }

    public void setMaxToolMillis(long maxToolMillis) {
        this.maxToolMillis = maxToolMillis;
    }
}
