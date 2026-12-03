package com.hms.config;

import com.hms.exception.DatabaseException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

public final class DatabaseConfig {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseConfig.class);
    private static HikariDataSource dataSource;
    private static final Properties appProperties = new Properties();

    static {
        try (InputStream input = DatabaseConfig.class.getClassLoader()
                .getResourceAsStream("application.properties")) {
            if (input == null) {
                throw new IllegalStateException(
                        "Missing src/main/resources/application.properties. Copy from application.properties.example first.");
            }
            appProperties.load(input);
            for (String key : appProperties.stringPropertyNames()) {
                String env = System.getenv("HMS_" + key.replace('.', '_').toUpperCase(java.util.Locale.ROOT));
                if (env != null) appProperties.setProperty(key, env);
            }

            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(appProperties.getProperty("db.url"));
            config.setUsername(appProperties.getProperty("db.username"));
            config.setPassword(appProperties.getProperty("db.password"));
            config.setMaximumPoolSize(Integer.parseInt(appProperties.getProperty("db.pool.maxSize", "10")));
            config.setMinimumIdle(2);
            config.setConnectionTimeout(5000);
            config.setPoolName("HMS-HikariPool");

            config.setInitializationFailTimeout(-1);
            dataSource = new HikariDataSource(config);
            logger.info("HikariCP connection pool initialized successfully.");
        } catch (IOException e) {
            throw new ExceptionInInitializerError("Failed to load application.properties: " + e.getMessage());
        }
    }

    private DatabaseConfig() {
    }

    public static Connection getConnection() {
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            throw new DatabaseException("Unable to acquire JDBC connection from pool.", e);
        }
    }

    public static String getProperty(String key) {
        return appProperties.getProperty(key);
    }

    public static boolean testConnection() {
        try (Connection conn = getConnection()) {
            return conn != null && conn.isValid(2);
        } catch (Exception e) {
            logger.error("Database connection health check failed: {}", e.getMessage());
            return false;
        }
    }

    public static synchronized void switchDatabase(String jdbcUrl) {
        switchDatabase(
                jdbcUrl,
                appProperties.getProperty("db.username"),
                appProperties.getProperty("db.password")
        );
    }

    public static synchronized void switchDatabase(String jdbcUrl, String username, String password) {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(Integer.parseInt(appProperties.getProperty("db.pool.maxSize", "10")));
        config.setMinimumIdle(2);
        config.setConnectionTimeout(5000);
        config.setPoolName("HMS-HikariPool-Switched");
        dataSource = new HikariDataSource(config);
    }

    public static void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            logger.info("HikariCP connection pool closed.");
        }
    }
}
