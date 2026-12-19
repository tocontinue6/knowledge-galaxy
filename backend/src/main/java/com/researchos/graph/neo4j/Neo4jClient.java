package com.researchos.graph.neo4j;

import com.researchos.graph.KnowledgeGraphProperties;
import jakarta.annotation.PostConstruct;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Neo4j 访问入口：管理连接校验、健康探测与 Session 生命周期。
 *
 * <p>启动校验规则：enabled=false 且 provider 非强制 Neo4j 时跳过；
 * provider=neo4j 时连接失败或未启用直接阻止启动；
 * mysql / neo4j_shadow / auto 模式下连接失败只告警，不阻止应用启动（图查询回退 MySQL）。</p>
 */
@Component
public class Neo4jClient {

    private static final Logger log = LoggerFactory.getLogger(Neo4jClient.class);
    private static final Set<String> VALID_PROVIDERS = Set.of("mysql", "neo4j_shadow", "auto", "neo4j");

    private final Neo4jProperties properties;
    private final KnowledgeGraphProperties graphProperties;
    private final ObjectProvider<Driver> driverProvider;
    private Driver driver;

    public Neo4jClient(Neo4jProperties properties, KnowledgeGraphProperties graphProperties,
                       ObjectProvider<Driver> driverProvider) {
        this.properties = properties;
        this.graphProperties = graphProperties;
        this.driverProvider = driverProvider;
    }

    @PostConstruct
    public void verifyOnStartup() {
        String raw = graphProperties.getProvider();
        String provider = raw == null ? "auto" : raw.trim().toLowerCase(Locale.ROOT);
        if (!VALID_PROVIDERS.contains(provider)) {
            throw new IllegalStateException("不支持的知识图谱 provider：" + raw
                    + "，可选值：mysql / neo4j_shadow / auto / neo4j");
        }
        boolean forcedNeo4j = "neo4j".equals(provider);
        if (!properties.isEnabled()) {
            if (forcedNeo4j) {
                throw new IllegalStateException("provider=neo4j 需要同时开启 app.neo4j.enabled=true");
            }
            log.info("Neo4j 未启用（app.neo4j.enabled=false），图查询保持 MySQL 实现");
            return;
        }
        this.driver = driverProvider.getIfAvailable();
        if (this.driver == null) {
            if (forcedNeo4j) {
                throw new IllegalStateException("provider=neo4j 但 Neo4j Driver 未创建");
            }
            log.warn("Neo4j Driver 未创建，图查询保持 MySQL 回退");
            return;
        }
        try {
            driver.verifyConnectivity();
            log.info("Neo4j 连接成功 uri={} database={} provider={}",
                    properties.getUri(), properties.getDatabase(), provider);
        } catch (RuntimeException ex) {
            if (forcedNeo4j) {
                throw new IllegalStateException("Neo4j 强制模式连接失败：" + properties.getUri(), ex);
            }
            log.warn("Neo4j 连接失败，图查询保持 MySQL 回退 uri={} cause={}",
                    properties.getUri(), ex.getMessage());
        }
    }

    /** 配置已启用且 Driver 已创建 */
    public boolean isEnabled() {
        return properties.isEnabled() && driver != null;
    }

    /** 打开会话，调用方必须使用 try-with-resources 关闭 */
    public Session openSession() {
        if (driver == null) {
            throw new IllegalStateException("Neo4j 未启用或 Driver 不可用");
        }
        return driver.session(SessionConfig.forDatabase(properties.getDatabase()));
    }

    /** 执行只读 Cypher 并返回记录列表；Session 自动关闭，调用方负责参数与语句安全 */
    public java.util.List<Record> query(String cypher, java.util.Map<String, Object> params) {
        try (Session session = openSession()) {
            return session.run(cypher, params == null ? java.util.Map.of() : params).list();
        }
    }

    /** 执行轻量查询 RETURN 1，供健康检查与运维探测使用 */
    public PingResult ping() {
        if (driver == null) {
            return new PingResult(false, 0L, "Neo4j 未启用");
        }
        long started = System.currentTimeMillis();
        try (Session session = openSession()) {
            Record record = session.run("RETURN 1 AS result").single();
            boolean ok = record != null && record.get("result").asInt() == 1;
            return new PingResult(ok, System.currentTimeMillis() - started, ok ? null : "返回值异常");
        } catch (RuntimeException ex) {
            String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            return new PingResult(false, System.currentTimeMillis() - started, message);
        }
    }

    public record PingResult(boolean ok, long latencyMs, String message) {
    }
}
