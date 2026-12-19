package com.researchos.graph.neo4j;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Config;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * Neo4j Driver 配置：仅在 app.neo4j.enabled=true 时创建应用级单例 Driver。
 * Session 由 Neo4jClient 按次打开并 try-with-resources 关闭，不在请求中重建 Driver。
 */
@Configuration
@ConditionalOnProperty(prefix = "app.neo4j", name = "enabled", havingValue = "true")
public class Neo4jConfig {

    @Bean(destroyMethod = "close")
    public Driver neo4jDriver(Neo4jProperties properties) {
        Neo4jProperties.Connection connection = properties.getConnection();
        Config config = Config.builder()
                .withMaxConnectionPoolSize(connection.getMaxPoolSize())
                .withConnectionTimeout(connection.getConnectionTimeoutSeconds(), TimeUnit.SECONDS)
                .withConnectionAcquisitionTimeout(connection.getAcquisitionTimeoutSeconds(), TimeUnit.SECONDS)
                .withMaxTransactionRetryTime(connection.getMaxTransactionRetrySeconds(), TimeUnit.SECONDS)
                .build();
        return GraphDatabase.driver(properties.getUri(),
                AuthTokens.basic(properties.getUsername(), properties.getPassword()), config);
    }
}
