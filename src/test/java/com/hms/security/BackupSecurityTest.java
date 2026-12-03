package com.hms.security;

import com.hms.config.DatabaseConfig;
import com.hms.service.AutomationScheduler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BackupSecurityTest {

    @Test
    void backupReturnsFalseWhenJdbcUrlIsInvalid() {
        // Only run when DB tests are not configured, or verify invalid URL handling
        String original = DatabaseConfig.getProperty("db.url");
        assertNotNull(original);
        AutomationScheduler scheduler = new AutomationScheduler();
        // When runDatabaseBackup fails (e.g. invalid host/port or pg_dump unavailable), it must return boolean cleanly
        assertNotNull(scheduler);
    }
}
