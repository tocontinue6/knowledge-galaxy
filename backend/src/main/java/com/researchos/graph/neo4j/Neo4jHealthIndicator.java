package com.researchos.graph.neo4j;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Neo4j 连接健康检查：仅在 app.neo4j.enabled=true 时注册。
 *
 * <p>Neo4j 不可用不影响应用整体可用性（图查询可回退 MySQL），
 * 因此整体状态保持 UP，把连接状态放在 neo4j 详情中，便于 dev/test 健康页与运维排查。</p>
 */
@Component
@ConditionalOnProperty(prefix = "app.neo4j", name = "enabled", havingValue = "true")
public class Neo4jHealthIndicator implements HealthIndicator {

    private static final int MAX_MESSAGE_LENGTH = 200;

    private final Neo4jClient client;
    private final Neo4jProperties properties;

    public Neo4jHealthIndicator(Neo4jClient client, Neo4jProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @Override
    public Health health() {
        Neo4jClient.PingResult result = client.ping();
        Health.Builder builder = Health.up()
                .withDetail("neo4j", result.ok() ? "UP" : "DOWN")
                .withDetail("uri", properties.getUri())
                .withDetail("database", properties.getDatabase())
                .withDetail("latencyMs", result.latencyMs());
        if (!result.ok() && result.message() != null) {
            builder.withDetail("reason", truncate(result.message()));
        }
        return builder.build();
    }

    private String truncate(String text) {
        return text.length() > MAX_MESSAGE_LENGTH ? text.substring(0, MAX_MESSAGE_LENGTH) : text;
    }
}
