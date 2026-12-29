CREATE TABLE admin_account (
    user_id BIGINT PRIMARY KEY,
    password_hash VARCHAR(100) NOT NULL,
    role INT NOT NULL,
    dept VARCHAR(64),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    session_version CHAR(36) NOT NULL,
    CHECK ((role IN (1,2) AND dept IS NULL) OR (role = 3 AND dept IS NOT NULL AND dept <> ''))
) /*! ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 */;

CREATE TABLE admin_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operator_id BIGINT NOT NULL,
    action VARCHAR(100) NOT NULL,
    target VARCHAR(255) NOT NULL,
    created_at BIGINT NOT NULL
) /*! ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 */;
CREATE INDEX idx_admin_log_operator ON admin_log (operator_id, id);
