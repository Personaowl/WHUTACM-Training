package com.whut.training.repository;

import com.whut.training.cache.CacheRevisions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static com.whut.training.cache.CacheRevisions.Region.*;
import static org.assertj.core.api.Assertions.assertThat;

class RankingInvalidationTest {
    @Test void multipleWritesAdvanceEachAffectedRevisionOnlyOnceAfterCommit() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE users (id BIGINT PRIMARY KEY, total_points INT)");
        jdbc.update("INSERT INTO users VALUES (1, 10)");
        var revisions = new CacheRevisions();
        var users = new UserRepository(jdbc, revisions);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));

        tx.executeWithoutResult(status -> {
            revisions.dailyChanged();
            users.incrementTotalPoints(1L, 2);
            users.incrementTotalPoints(1L, 3);
            assertThat(revisions.current(RANKING)).isZero();
            assertThat(revisions.current(HOME)).isZero();
        });
        assertThat(revisions.current(RANKING)).isOne();
        assertThat(revisions.current(HOME)).isOne();
        assertThat(revisions.current(TAGS)).isZero();

        tx.executeWithoutResult(status -> {
            users.incrementTotalPoints(1L, 10);
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT total_points FROM users", Integer.class)).isEqualTo(15);
        assertThat(revisions.current(RANKING)).isOne();
        assertThat(revisions.current(HOME)).isOne();
        revisions.dailyChanged();
        assertThat(revisions.current(HOME)).isEqualTo(2);
        assertThat(revisions.current(RANKING)).isOne();
    }
}
