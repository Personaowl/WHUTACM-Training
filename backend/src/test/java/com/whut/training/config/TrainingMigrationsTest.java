package com.whut.training.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class TrainingMigrationsTest {
    private final DriverManagerDataSource source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    private final JdbcTemplate jdbc = new JdbcTemplate(source);
    private final TrainingMigrations migrations = new TrainingMigrations();
    private final Flyway flyway = Flyway.configure().dataSource(source).load();

    @Test void createsEmptySchemaAndValidatesOnRestart() {
        migrations.migrate(flyway);
        migrations.migrate(flyway);
        assertThat(flyway.info().applied()).hasSize(5);
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("5");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM weekly_cf_activity", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM managed_task_run", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM daily_check_in_job", Integer.class)).isZero();
    }

    @Test void adoptsExistingInstallationWithoutReplayingLegacyUpdates() {
        new MySqlInitializer(jdbc).init();
        jdbc.update("INSERT INTO users(username,password,total_points,avatar_url) VALUES ('legacy','hash',99,'old')");
        jdbc.execute("CREATE TABLE old_feature (id INT)");
        migrations.migrate(flyway);
        migrations.migrate(flyway);
        assertThat(flyway.info().applied()[0].getType().name()).isEqualTo("BASELINE");
        assertThat(jdbc.queryForObject("SELECT total_points FROM users WHERE avatar_url='old'", Integer.class)).isEqualTo(99);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM old_feature", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM daily_check_in_job", Integer.class)).isZero();
    }

    @Test void refusesIncompleteSchemaBeforeCreatingHistory() {
        jdbc.execute("CREATE TABLE users (id BIGINT)");
        assertThatThrownBy(() -> migrations.migrate(flyway)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='public'",
                Integer.class)).isOne();
    }
}
