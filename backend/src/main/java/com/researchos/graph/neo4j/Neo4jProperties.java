package com.researchos.graph.neo4j;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Neo4j 连接配置。enabled=false 时不创建 Driver，不影响现有 MySQL 图谱功能。
 */
@Component
@ConfigurationProperties(prefix = "app.neo4j")
public class Neo4jProperties {

    private boolean enabled = false;
    private String uri = "bolt://127.0.0.1:7687";
    private String username = "neo4j";
    private String password = "";
    private String database = "neo4j";
    private Connection connection = new Connection();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getUri() {
        return uri;
    }

    public void setUri(String uri) {
        this.uri = uri;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getDatabase() {
        return database;
    }

    public void setDatabase(String database) {
        this.database = database;
    }

    public Connection getConnection() {
        return connection;
    }

    public void setConnection(Connection connection) {
        this.connection = connection;
    }

    /** 连接池与超时参数，与 application.yml 的 app.neo4j.connection 对应 */
    public static class Connection {

        private int maxPoolSize = 50;
        private int connectionTimeoutSeconds = 5;
        private int acquisitionTimeoutSeconds = 5;
        private int maxTransactionRetrySeconds = 10;

        public int getMaxPoolSize() {
            return maxPoolSize;
        }

        public void setMaxPoolSize(int maxPoolSize) {
            this.maxPoolSize = maxPoolSize;
        }

        public int getConnectionTimeoutSeconds() {
            return connectionTimeoutSeconds;
        }

        public void setConnectionTimeoutSeconds(int connectionTimeoutSeconds) {
            this.connectionTimeoutSeconds = connectionTimeoutSeconds;
        }

        public int getAcquisitionTimeoutSeconds() {
            return acquisitionTimeoutSeconds;
        }

        public void setAcquisitionTimeoutSeconds(int acquisitionTimeoutSeconds) {
            this.acquisitionTimeoutSeconds = acquisitionTimeoutSeconds;
        }

        public int getMaxTransactionRetrySeconds() {
            return maxTransactionRetrySeconds;
        }

        public void setMaxTransactionRetrySeconds(int maxTransactionRetrySeconds) {
            this.maxTransactionRetrySeconds = maxTransactionRetrySeconds;
        }
    }
}
