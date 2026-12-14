-- Treezip database schema (MySQL / MariaDB).
-- The app creates these tables automatically on first start, so running this file is optional.
-- Run manually:   mysql -u root -p < schema.sql

CREATE DATABASE IF NOT EXISTS treezip CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE treezip;

CREATE TABLE IF NOT EXISTS users (
    username   VARCHAR(20)  NOT NULL PRIMARY KEY,
    salt       VARCHAR(64)  NOT NULL,          -- Base64 salt
    pass_hash  VARCHAR(128) NOT NULL,          -- Base64 PBKDF2 hash (never the password)
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS records (
    id               BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username         VARCHAR(20)  NOT NULL,
    created_at       VARCHAR(40)  NOT NULL,    -- ISO date-time
    preview          VARCHAR(100) NOT NULL,
    original_bytes   INT          NOT NULL,
    compressed_bytes INT          NOT NULL,
    unique_symbols   INT          NOT NULL,
    saved_percent    DOUBLE       NOT NULL,
    codes            MEDIUMTEXT   NOT NULL,    -- JSON: byte value -> Huffman code
    bits             LONGTEXT     NOT NULL,    -- full encoded bit string
    share_token      VARCHAR(64)  NULL,        -- secret token of the public share link (NULL = not shared)
    UNIQUE INDEX uq_records_share (share_token),
    INDEX idx_records_user (username, id),
    CONSTRAINT fk_records_user FOREIGN KEY (username) REFERENCES users(username) ON DELETE CASCADE
) ENGINE=InnoDB;
