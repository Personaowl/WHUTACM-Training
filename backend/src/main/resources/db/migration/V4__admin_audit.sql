CREATE TABLE admin_audit (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operation_id CHAR(36) NOT NULL UNIQUE,
    created_ms BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    actor_role VARCHAR(20) NOT NULL,
    category VARCHAR(24) NOT NULL,
    action_name VARCHAR(48) NOT NULL,
    target_label VARCHAR(120) NOT NULL,
    http_status INT,
    summary VARCHAR(500) NOT NULL,
    INDEX idx_audit_actor (actor_id, id),
    INDEX idx_audit_category (category, id),
    INDEX idx_audit_created (created_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
