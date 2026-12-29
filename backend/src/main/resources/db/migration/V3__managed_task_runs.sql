CREATE TABLE managed_task_run (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_key VARCHAR(32) NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    state VARCHAR(20) NOT NULL,
    started_ms BIGINT NOT NULL,
    finished_ms BIGINT,
    detail VARCHAR(240) NOT NULL,
    INDEX idx_task_started (task_key, started_ms, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
