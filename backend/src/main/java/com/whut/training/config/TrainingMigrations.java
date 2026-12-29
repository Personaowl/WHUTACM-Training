package com.whut.training.config;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Single-instance upgrade: never stamp an arbitrary nonempty schema as V1. */
@Component
public class TrainingMigrations implements FlywayMigrationStrategy {
    @Override
    public void migrate(Flyway flyway) {
        var config = flyway.getConfiguration();
        boolean adopt;
        try (var connection = config.getDataSource().getConnection()) {
            Set<String> tables = new HashSet<>();
            try (var rs = connection.getMetaData().getTables(connection.getCatalog(), connection.getSchema(),
                    "%", new String[]{"TABLE", "BASE TABLE", "VIEW"})) {
                while (rs.next()) tables.add(rs.getString("TABLE_NAME").toLowerCase(Locale.ROOT));
            }
            adopt = !tables.isEmpty() && !tables.contains(config.getTable().toLowerCase(Locale.ROOT));
            if (adopt) {
                if (!"1".equals(config.getBaselineVersion().toString()) || tables.contains("daily_check_in_job")
                        || tables.contains("managed_task_run") || tables.contains("admin_audit")) {
                    throw new IllegalStateException("Unexpected migration state; refusing to baseline");
                }
                verifyLegacySchema(connection);
            }
        } catch (SQLException | IOException ex) {
            throw new IllegalStateException("Cannot verify WHUT training V1 schema; no baseline applied", ex);
        }
        if (adopt) flyway.baseline();
        flyway.migrate();
    }

    private void verifyLegacySchema(Connection connection) throws SQLException, IOException {
        var required = new ClassPathResource("db/legacy-v1.columns").getContentAsString(StandardCharsets.UTF_8);
        try (var statement = connection.createStatement()) {
            for (String line : required.lines().toList()) {
                String[] parts = line.split(":", 2);
                try (var ignored = statement.executeQuery("SELECT " + parts[1] + " FROM " + parts[0] + " WHERE 1=0")) {
                    // Compile each projection without loading business data. Extra legacy columns are allowed.
                }
            }
        }
    }
}
