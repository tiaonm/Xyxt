-- Reserve account attempts in short transactions, without holding a connection during BCrypt.
ALTER TABLE auth_login_guard
    ADD COLUMN lease_token VARCHAR(36) NULL,
    ADD COLUMN lease_until BIGINT NOT NULL DEFAULT 0,
    ALGORITHM=INSTANT;
