
-- ============================================================
-- NECTAR 2.0
-- V2: AI Infrastructure
-- ============================================================

-- 1. AI MODEL REGISTRY
CREATE TABLE ai_model_registry (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_name VARCHAR(100) NOT NULL,
    model_type ENUM(
        'MARKET_PREDICTION',
        'FRAUD_DETECTION',
        'BOT_STRATEGY'
    ) NOT NULL,
    model_version VARCHAR(50) NOT NULL,
    algorithm VARCHAR(100) NOT NULL,
    status ENUM(
        'REGISTERED',
        'TRAINING',
        'ACTIVE',
        'RETIRED',
        'FAILED'
    ) NOT NULL DEFAULT 'REGISTERED',
    artifact_path VARCHAR(500) NULL,
    metrics JSON NULL,
    registered_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    activated_at TIMESTAMP(6) NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_model_version (
        model_name,
        model_version
    ),
    KEY idx_ai_model_type_status (
        model_type,
        status
    )
) ENGINE=InnoDB;


-- 2. MARKET CANDLES
CREATE TABLE market_candles (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    market_symbol VARCHAR(30) NOT NULL DEFAULT 'CHIX/INR',
    interval_seconds INT UNSIGNED NOT NULL,
    candle_start TIMESTAMP(6) NOT NULL,
    open_price DECIMAL(20,8) NOT NULL,
    high_price DECIMAL(20,8) NOT NULL,
    low_price DECIMAL(20,8) NOT NULL,
    close_price DECIMAL(20,8) NOT NULL,
    volume DECIMAL(20,8) NOT NULL DEFAULT 0,
    trade_count INT UNSIGNED NOT NULL DEFAULT 0,
    data_source ENUM(
        'SIMULATED',
        'EXTERNAL'
    ) NOT NULL DEFAULT 'SIMULATED',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uk_market_candle (
        market_symbol,
        interval_seconds,
        candle_start
    ),
    KEY idx_market_candle_time (
        market_symbol,
        candle_start
    ),

    CONSTRAINT chk_candle_prices CHECK (
        open_price > 0
        AND high_price > 0
        AND low_price > 0
        AND close_price > 0
        AND high_price >= low_price
        AND high_price >= open_price
        AND high_price >= close_price
        AND low_price <= open_price
        AND low_price <= close_price
        AND volume >= 0
    )
) ENGINE=InnoDB;


-- 3. MARKET PREDICTIONS
CREATE TABLE market_predictions (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_id BIGINT UNSIGNED NOT NULL,
    market_symbol VARCHAR(30) NOT NULL DEFAULT 'CHIX/INR',
    prediction_direction ENUM(
        'BULLISH',
        'BEARISH',
        'SIDEWAYS'
    ) NOT NULL,
    confidence DECIMAL(7,6) NOT NULL,
    prediction_horizon_seconds INT UNSIGNED NOT NULL,
    reference_price DECIMAL(20,8) NOT NULL,
    predicted_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    target_time TIMESTAMP(6) NOT NULL,
    actual_price DECIMAL(20,8) NULL,
    prediction_status ENUM(
        'PENDING',
        'EVALUATED',
        'EXPIRED'
    ) NOT NULL DEFAULT 'PENDING',

    PRIMARY KEY (id),
    KEY idx_market_prediction_time (
        market_symbol,
        predicted_at
    ),
    KEY idx_market_prediction_model (
        model_id,
        predicted_at
    ),

    CONSTRAINT fk_market_prediction_model
        FOREIGN KEY (model_id)
        REFERENCES ai_model_registry(id),

    CONSTRAINT chk_prediction_confidence
        CHECK (confidence >= 0 AND confidence <= 1),

    CONSTRAINT chk_prediction_prices
        CHECK (
            reference_price > 0
            AND (actual_price IS NULL OR actual_price > 0)
        )
) ENGINE=InnoDB;


-- 4. FRAUD ASSESSMENTS
CREATE TABLE fraud_assessments (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NULL,
    transaction_type VARCHAR(50) NOT NULL,
    transaction_reference VARCHAR(100) NULL,
    risk_score DECIMAL(7,6) NOT NULL,
    risk_level ENUM(
        'LOW',
        'MEDIUM',
        'HIGH',
        'CRITICAL'
    ) NOT NULL,
    detected_patterns JSON NULL,
    assessment_status ENUM(
        'PENDING_REVIEW',
        'CONFIRMED',
        'FALSE_POSITIVE',
        'CLOSED'
    ) NOT NULL DEFAULT 'PENDING_REVIEW',
    assessed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_by BIGINT UNSIGNED NULL,
    reviewed_at TIMESTAMP(6) NULL,

    PRIMARY KEY (id),
    KEY idx_fraud_user_time (
        user_id,
        assessed_at
    ),
    KEY idx_fraud_risk_status (
        risk_level,
        assessment_status
    ),
    KEY idx_fraud_transaction (
        transaction_type,
        transaction_reference
    ),

    CONSTRAINT fk_fraud_model
        FOREIGN KEY (model_id)
        REFERENCES ai_model_registry(id),

    CONSTRAINT fk_fraud_user
        FOREIGN KEY (user_id)
        REFERENCES users(id),

    CONSTRAINT fk_fraud_reviewer
        FOREIGN KEY (reviewed_by)
        REFERENCES users(id),

    CONSTRAINT chk_fraud_score
        CHECK (risk_score >= 0 AND risk_score <= 1)
) ENGINE=InnoDB;


-- 5. AI BOT DECISIONS
CREATE TABLE ai_bot_decisions (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    bot_account_id BIGINT UNSIGNED NOT NULL,
    model_id BIGINT UNSIGNED NOT NULL,
    market_prediction_id BIGINT UNSIGNED NULL,
    market_condition ENUM(
        'BULLISH',
        'BEARISH',
        'SIDEWAYS',
        'HIGH_VOLATILITY',
        'UNKNOWN'
    ) NOT NULL,
    recommended_strategy VARCHAR(50) NOT NULL,
    selected_strategy VARCHAR(50) NOT NULL,
    recommendation_confidence DECIMAL(7,6) NOT NULL,
    decision_reason JSON NULL,
    execution_status ENUM(
        'RECOMMENDED',
        'ACCEPTED',
        'REJECTED',
        'EXECUTED',
        'FAILED'
    ) NOT NULL DEFAULT 'RECOMMENDED',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    KEY idx_ai_bot_decision_time (
        bot_account_id,
        created_at
    ),
    KEY idx_ai_bot_decision_model (
        model_id,
        created_at
    ),

    CONSTRAINT fk_ai_bot_account
        FOREIGN KEY (bot_account_id)
        REFERENCES bot_accounts(id),

    CONSTRAINT fk_ai_bot_model
        FOREIGN KEY (model_id)
        REFERENCES ai_model_registry(id),

    CONSTRAINT fk_ai_bot_prediction
        FOREIGN KEY (market_prediction_id)
        REFERENCES market_predictions(id),

    CONSTRAINT chk_bot_confidence
        CHECK (
            recommendation_confidence >= 0
            AND recommendation_confidence <= 1
        )
) ENGINE=InnoDB;


-- 6. AI MODEL EVALUATIONS
CREATE TABLE ai_model_evaluations (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_id BIGINT UNSIGNED NOT NULL,
    evaluation_type ENUM(
        'TRAINING',
        'VALIDATION',
        'TEST',
        'PRODUCTION'
    ) NOT NULL,
    accuracy DECIMAL(9,6) NULL,
    precision_score DECIMAL(9,6) NULL,
    recall_score DECIMAL(9,6) NULL,
    f1_score DECIMAL(9,6) NULL,
    dataset_size BIGINT UNSIGNED NOT NULL,
    evaluation_metrics JSON NULL,
    evaluated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    KEY idx_ai_evaluation_model (
        model_id,
        evaluated_at
    ),

    CONSTRAINT fk_ai_evaluation_model
        FOREIGN KEY (model_id)
        REFERENCES ai_model_registry(id),

    CONSTRAINT chk_ai_accuracy
        CHECK (
            (accuracy IS NULL OR accuracy BETWEEN 0 AND 1)
            AND (precision_score IS NULL OR precision_score BETWEEN 0 AND 1)
            AND (recall_score IS NULL OR recall_score BETWEEN 0 AND 1)
            AND (f1_score IS NULL OR f1_score BETWEEN 0 AND 1)
        )
) ENGINE=InnoDB;
