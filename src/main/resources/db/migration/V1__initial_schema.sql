
-- ============================================================
-- NECTAR 2.0
-- V1: Initial Database Schema
-- MySQL 8.x
-- ============================================================

-- 1. USERS
CREATE TABLE users (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    email VARCHAR(255) NOT NULL,
    role ENUM('STUDENT', 'ADMIN') NOT NULL DEFAULT 'STUDENT',
    status ENUM('ACTIVE', 'SUSPENDED', 'LOCKED') NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username),
    UNIQUE KEY uk_users_email (email),
    KEY idx_users_status (status)
) ENGINE=InnoDB;


-- 2. USER CREDENTIALS
CREATE TABLE user_credentials (
    user_id BIGINT UNSIGNED NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    hash_version VARCHAR(50) NOT NULL,
    password_updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (user_id),

    CONSTRAINT fk_credentials_user
        FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 3. USER TOTP
CREATE TABLE user_totp (
    user_id BIGINT UNSIGNED NOT NULL,
    encrypted_secret VARBINARY(512),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    key_version VARCHAR(50),
    last_accepted_time_step BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (user_id),

    CONSTRAINT fk_totp_user
        FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 4. USER SIGNING KEYS
CREATE TABLE user_signing_keys (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    key_id VARCHAR(100) NOT NULL,
    algorithm VARCHAR(30) NOT NULL DEFAULT 'ECDSA-P256',
    public_key TEXT NOT NULL,
    status ENUM('ACTIVE', 'ROTATED', 'REVOKED') NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    rotated_at TIMESTAMP(6),
    revoked_at TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_signing_key_id (key_id),
    KEY idx_signing_user (user_id),

    CONSTRAINT fk_signing_user
        FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 5. SESSIONS
CREATE TABLE sessions (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    token_hash CHAR(64) NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6) NOT NULL,
    last_activity_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    revoked BOOLEAN NOT NULL DEFAULT FALSE,

    PRIMARY KEY (id),
    UNIQUE KEY uk_session_token_hash (token_hash),
    KEY idx_sessions_user (user_id),
    KEY idx_sessions_expiry (expires_at),

    CONSTRAINT fk_sessions_user
        FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 6. WALLETS
CREATE TABLE wallets (
    user_id BIGINT UNSIGNED NOT NULL,
    available_inr DECIMAL(20,8) NOT NULL DEFAULT 0.00000000,
    reserved_inr DECIMAL(20,8) NOT NULL DEFAULT 0.00000000,
    available_chix DECIMAL(20,8) NOT NULL DEFAULT 0.00000000,
    reserved_chix DECIMAL(20,8) NOT NULL DEFAULT 0.00000000,
    version BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    PRIMARY KEY (user_id),

    CONSTRAINT fk_wallet_user
        FOREIGN KEY (user_id) REFERENCES users(id),

    CONSTRAINT chk_wallet_inr
        CHECK (available_inr >= 0 AND reserved_inr >= 0),

    CONSTRAINT chk_wallet_chix
        CHECK (available_chix >= 0 AND reserved_chix >= 0)
) ENGINE=InnoDB;


-- 7. WALLET LEDGER ENTRIES
CREATE TABLE wallet_ledger_entries (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    transaction_group_id CHAR(36) NOT NULL,
    account_type VARCHAR(50) NOT NULL,
    user_id BIGINT UNSIGNED,
    asset_code ENUM('INR', 'CHIX') NOT NULL,
    direction ENUM('DEBIT', 'CREDIT') NOT NULL,
    amount DECIMAL(20,8) NOT NULL,
    reference_type VARCHAR(50) NOT NULL,
    reference_id VARCHAR(100) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    KEY idx_ledger_group (transaction_group_id),
    KEY idx_ledger_user_time (user_id, created_at),

    CONSTRAINT fk_ledger_user
        FOREIGN KEY (user_id) REFERENCES users(id),

    CONSTRAINT chk_ledger_amount
        CHECK (amount > 0)
) ENGINE=InnoDB;


-- 8. ORDERS
CREATE TABLE orders (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    side ENUM('BUY', 'SELL') NOT NULL,
    order_type ENUM('MARKET', 'LIMIT') NOT NULL,
    limit_price DECIMAL(20,8),
    original_quantity DECIMAL(20,8) NOT NULL,
    remaining_quantity DECIMAL(20,8) NOT NULL,
    status ENUM('OPEN', 'PARTIALLY_FILLED', 'FILLED', 'CANCELLED', 'REJECTED') NOT NULL,
    sequence_number BIGINT UNSIGNED NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_order_sequence (sequence_number),
    KEY idx_order_book (side, status, limit_price, sequence_number),
    KEY idx_orders_user (user_id, created_at),

    CONSTRAINT fk_orders_user
        FOREIGN KEY (user_id) REFERENCES users(id),

    CONSTRAINT chk_order_quantity
        CHECK (
            original_quantity > 0
            AND remaining_quantity >= 0
            AND remaining_quantity <= original_quantity
        ),

    CONSTRAINT chk_order_price
        CHECK (
            (order_type = 'MARKET' AND limit_price IS NULL)
            OR (order_type = 'LIMIT' AND limit_price > 0)
        )
) ENGINE=InnoDB;


-- 9. TRADES
CREATE TABLE trades (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    buy_order_id BIGINT UNSIGNED NOT NULL,
    sell_order_id BIGINT UNSIGNED NOT NULL,
    buyer_user_id BIGINT UNSIGNED NOT NULL,
    seller_user_id BIGINT UNSIGNED NOT NULL,
    execution_price DECIMAL(20,8) NOT NULL,
    quantity DECIMAL(20,8) NOT NULL,
    executed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    KEY idx_trades_time (executed_at),
    KEY idx_trades_buyer (buyer_user_id, executed_at),
    KEY idx_trades_seller (seller_user_id, executed_at),

    CONSTRAINT fk_trade_buy_order
        FOREIGN KEY (buy_order_id) REFERENCES orders(id),

    CONSTRAINT fk_trade_sell_order
        FOREIGN KEY (sell_order_id) REFERENCES orders(id),

    CONSTRAINT fk_trade_buyer
        FOREIGN KEY (buyer_user_id) REFERENCES users(id),

    CONSTRAINT fk_trade_seller
        FOREIGN KEY (seller_user_id) REFERENCES users(id),

    CONSTRAINT chk_trade_values
        CHECK (execution_price > 0 AND quantity > 0)
) ENGINE=InnoDB;


-- 10. P2P TRANSFERS
CREATE TABLE p2p_transfers (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sender_user_id BIGINT UNSIGNED NOT NULL,
    recipient_user_id BIGINT UNSIGNED NOT NULL,
    asset_code ENUM('CHIX') NOT NULL DEFAULT 'CHIX',
    amount DECIMAL(20,8) NOT NULL,
    nonce VARCHAR(100) NOT NULL,
    signature TEXT NOT NULL,
    status ENUM('PENDING', 'COMPLETED', 'REJECTED', 'EXPIRED') NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6) NOT NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uk_transfer_sender_nonce (sender_user_id, nonce),
    UNIQUE KEY uk_transfer_idempotency (sender_user_id, idempotency_key),
    KEY idx_transfer_recipient (recipient_user_id, created_at),

    CONSTRAINT fk_transfer_sender
        FOREIGN KEY (sender_user_id) REFERENCES users(id),

    CONSTRAINT fk_transfer_recipient
        FOREIGN KEY (recipient_user_id) REFERENCES users(id),

    CONSTRAINT chk_transfer_amount
        CHECK (amount > 0),

    CONSTRAINT chk_transfer_participants
        CHECK (sender_user_id <> recipient_user_id)
) ENGINE=InnoDB;


-- 11. AUDIT LOGS
CREATE TABLE audit_logs (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sequence_number BIGINT UNSIGNED NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    actor_user_id BIGINT UNSIGNED,
    canonical_event_data JSON NOT NULL,
    previous_hash CHAR(64),
    current_hash CHAR(64) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_audit_sequence (sequence_number),
    UNIQUE KEY uk_audit_hash (current_hash),

    CONSTRAINT fk_audit_actor
        FOREIGN KEY (actor_user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 12. SECURITY EVENTS
CREATE TABLE security_events (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_type VARCHAR(100) NOT NULL,
    user_id BIGINT UNSIGNED,
    ip_address VARCHAR(45),
    severity ENUM('INFO', 'WARNING', 'CRITICAL') NOT NULL,
    correlation_id VARCHAR(100),
    event_metadata JSON,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    KEY idx_security_time (created_at),
    KEY idx_security_user (user_id, created_at),

    CONSTRAINT fk_security_user
        FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 13. IDEMPOTENCY RECORDS
CREATE TABLE idempotency_records (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    operation VARCHAR(100) NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    status ENUM('PROCESSING', 'COMPLETED', 'FAILED') NOT NULL,
    response_reference VARCHAR(255),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_idempotency_scope (
        user_id,
        operation,
        idempotency_key
    ),

    CONSTRAINT fk_idempotency_user
        FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;


-- 14. BOT ACCOUNTS
CREATE TABLE bot_accounts (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    strategy ENUM(
        'MOMENTUM',
        'CONTRARIAN',
        'LIQUIDITY',
        'OPPORTUNISTIC'
    ) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    max_order_value DECIMAL(20,8) NOT NULL,
    max_exposure DECIMAL(20,8) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_bot_user_strategy (user_id, strategy),

    CONSTRAINT fk_bot_user
        FOREIGN KEY (user_id) REFERENCES users(id),

    CONSTRAINT chk_bot_limits
        CHECK (max_order_value > 0 AND max_exposure > 0)
) ENGINE=InnoDB;


-- 15. BOT ACTIVITY
CREATE TABLE bot_activity (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    bot_account_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED,
    decision_metadata JSON,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    KEY idx_bot_activity_time (bot_account_id, created_at),

    CONSTRAINT fk_bot_activity_account
        FOREIGN KEY (bot_account_id) REFERENCES bot_accounts(id),

    CONSTRAINT fk_bot_activity_order
        FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB;
