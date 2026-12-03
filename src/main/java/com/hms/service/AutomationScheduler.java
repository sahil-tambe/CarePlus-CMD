package com.hms.service;

import com.hms.config.DatabaseConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class AutomationScheduler {
    private static final Logger logger = LoggerFactory.getLogger(AutomationScheduler.class);
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);

    public void start() {
        // Run pharmacy stock & expiry check every 12 hours (initial delay 5s)
        scheduler.scheduleAtFixedRate(this::runPharmacyAlerts, 5, 12 * 3600, TimeUnit.SECONDS);
        // Run automated DB backup every 24 hours (initial delay 10s)
        scheduler.scheduleAtFixedRate(this::runDatabaseBackup, 10, 24 * 3600, TimeUnit.SECONDS);
        logger.info("AutomationScheduler started (pharmacy alerts + DB backup jobs active).");
    }

    public void runPharmacyAlerts() {
        String sql = """
                SELECT sku_code, name, stock_qty, reorder_level, expiry_date
                FROM medicines
                WHERE stock_qty <= reorder_level
                   OR expiry_date <= ?
                """;
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, java.sql.Date.valueOf(LocalDate.now().plusDays(30)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    logger.warn("PHARMACY ALERT -> {} ({}): stock={}, reorder={}, expiry={}",
                            rs.getString("sku_code"),
                            rs.getString("name"),
                            rs.getInt("stock_qty"),
                            rs.getInt("reorder_level"),
                            rs.getDate("expiry_date"));
                }
            }
        } catch (Exception e) {
            logger.error("Pharmacy alert job failed: {}", e.getMessage());
        }
    }

    public void runDatabaseBackup() {
        try {
            Path backupDir = Paths.get("backups");
            Files.createDirectories(backupDir);
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
            Path backupFile = backupDir.resolve("hms_backup_" + stamp + ".sql");

            String jdbcUrl = DatabaseConfig.getProperty("db.url");
            String username = DatabaseConfig.getProperty("db.username");
            String password = DatabaseConfig.getProperty("db.password");

            // Extract host, port, and dbname from jdbc:postgresql://host:port/dbname
            String stripped = jdbcUrl.replace("jdbc:postgresql://", "");
            String[] hostAndDb = stripped.split("/");
            String dbName = hostAndDb[1].split("\\?")[0];
            String[] hostPort = hostAndDb[0].split(":");
            String host = hostPort[0];
            String port = hostPort.length > 1 ? hostPort[1] : "5432";

            ProcessBuilder pb = new ProcessBuilder(
                    "pg_dump", "--no-password", "-h", host, "-p", port, "-U", username, "-F", "p", "-f", backupFile.toString(), dbName
            );
            pb.environment().put("PGPASSWORD", password);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            Process process = pb.start();
            if (!process.waitFor(5, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                process.waitFor();
                Files.deleteIfExists(backupFile);
                logger.warn("Backup timed out.");
                return;
            }
            int exitCode = process.waitFor();
            if (exitCode == 0) {
                logger.info("Automated PostgreSQL backup saved to {}", backupFile);
            } else {
                Files.deleteIfExists(backupFile);
                logger.warn("pg_dump exited with code {} (ensure PostgreSQL bin tools are in PATH).", exitCode);
            }
        } catch (IOException e) {
            logger.warn("Automated backup failed: {}", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Backup interrupted.");
        }
    }

    public void stop() {
        scheduler.shutdownNow();
        logger.info("AutomationScheduler stopped.");
    }
}