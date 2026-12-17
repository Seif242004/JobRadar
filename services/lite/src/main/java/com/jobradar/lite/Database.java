package com.jobradar.lite;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Prepares the shared database before any service migrates: pgvector must exist before ingestion's and
 * matching's migrations use the {@code vector} type, and it goes in the {@code extensions} schema
 * (Supabase's convention), which every service has on its search path.
 */
final class Database {

    private static final Logger log = LoggerFactory.getLogger(Database.class);

    private Database() {
    }

    static void prepare(LiteSettings settings) throws SQLException {
        try (Connection connection = DriverManager.getConnection(settings.jdbcUrl(), settings.dbUser(),
                settings.dbPassword()); Statement statement = connection.createStatement()) {
            statement.execute("create schema if not exists extensions");
            try {
                statement.execute("create extension if not exists vector with schema extensions");
            } catch (SQLException e) {
                // Already installed elsewhere, or not allowed: the migrations' own check decides.
                log.warn("Could not create the vector extension: {}", e.getMessage());
            }
        }
    }
}
