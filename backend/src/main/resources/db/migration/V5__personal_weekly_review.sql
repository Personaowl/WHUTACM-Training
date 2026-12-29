CREATE TABLE weekly_cf_activity (
    user_id BIGINT NOT NULL,
    handle VARCHAR(100) NOT NULL,
    week_start VARCHAR(10) NOT NULL,
    synced_at BIGINT NOT NULL,
    truncated TINYINT NOT NULL,
    activity_json MEDIUMTEXT NOT NULL,
    PRIMARY KEY (user_id, handle, week_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Keep the public member results, not problem statements or private training standings.
CREATE TABLE weekly_contest_history (
    platform VARCHAR(16) NOT NULL,
    contest_id VARCHAR(100) NOT NULL,
    ends_at BIGINT NOT NULL,
    schedule_json TEXT NOT NULL,
    results_json MEDIUMTEXT,
    attempted_at BIGINT,
    PRIMARY KEY (platform, contest_id),
    KEY idx_weekly_contest_end (ends_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
