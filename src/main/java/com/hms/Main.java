package com.hms;

import com.hms.config.DatabaseConfig;
import com.hms.ui.ConsoleMenu;

public class Main {
    public static void main(String[] args) {
        if (!DatabaseConfig.testConnection()) {
            System.err.println("Cannot start HMS: PostgreSQL connection failed.");
            DatabaseConfig.shutdown();
            return;
        }
        try { new ConsoleMenu().start(); } finally { DatabaseConfig.shutdown(); }
    }
}
