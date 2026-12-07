package com.researchos.agent;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 事件存储装配：默认 Redis Stream（多实例），可配置 memory 用于无 Redis 的本地调试。
 */
@Configuration
public class AgentEventStoreConfig {

    @Bean
    @ConditionalOnProperty(name = "app.agent.event-store", havingValue = "memory")
    public AgentEventStore memoryAgentEventStore() {
        return new MemoryAgentEventStore();
    }

    @Bean
    @ConditionalOnProperty(name = "app.agent.event-store", havingValue = "redis", matchIfMissing = true)
    public AgentEventStore redisAgentEventStore(StringRedisTemplate redisTemplate) {
        return new RedisAgentEventStore(redisTemplate, new MemoryAgentEventStore());
    }
}
