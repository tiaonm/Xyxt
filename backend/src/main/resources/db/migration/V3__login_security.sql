-- Technical state: persistent throttling across service restarts and instances.
CREATE TABLE auth_login_guard (
    scope VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    key_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    window_started BIGINT NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    locked_until BIGINT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (scope, key_hash),
    INDEX ix_auth_guard_updated (updated_at)
) ENGINE=InnoDB;

-- One-time policy upgrade. Flyway does not repeat this on later restarts.
UPDATE sys_user SET must_change_password=TRUE, credential_version=credential_version+1;
