CREATE TABLE IF NOT EXISTS `user` (
    id BIGINT NOT NULL PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    dept VARCHAR(64) NOT NULL,
    location VARCHAR(64) NOT NULL,
    email VARCHAR(128) NOT NULL,
    github_id VARCHAR(128),
    grade INT,
    learn VARCHAR(128) NOT NULL,
    role INT NOT NULL DEFAULT 0
);

CREATE INDEX idx_user_grade ON `user` (grade);
CREATE INDEX idx_user_role ON `user` (role);

CREATE TABLE IF NOT EXISTS attendance_record (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    `start` BIGINT,
    `end` BIGINT,
    status INT NOT NULL,
    operator_id BIGINT,
    term VARCHAR(32) NOT NULL,
    accumulated_time BIGINT
);

CREATE INDEX idx_record_user_term ON attendance_record (user_id, term);
CREATE INDEX idx_record_user_status ON attendance_record (user_id, status);

CREATE TABLE IF NOT EXISTS attendance_rank (
    id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    week INT NOT NULL,
    total_time BIGINT NOT NULL DEFAULT 0,
    term VARCHAR(32) NOT NULL
);

CREATE UNIQUE INDEX uk_rank_user_week_term ON attendance_rank (user_id, week, term);
CREATE INDEX idx_rank_term_week ON attendance_rank (term, week);

CREATE TABLE IF NOT EXISTS appeal_record (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    sign_record_id VARCHAR(64),
    appeal_user_id BIGINT NOT NULL,
    require_add_time VARCHAR(32),
    status INT NOT NULL DEFAULT 0,
    appeal_image_urls TEXT,
    reason TEXT,
    operator_id BIGINT,
    appeal_time BIGINT NOT NULL,
    deal_time BIGINT DEFAULT 0,
    real_add_time VARCHAR(32),
    failed_reason TEXT,
    term VARCHAR(32) NOT NULL
);

CREATE INDEX idx_appeal_status_term ON appeal_record (status, term);
CREATE INDEX idx_appeal_user_time ON appeal_record (appeal_user_id, appeal_time);
