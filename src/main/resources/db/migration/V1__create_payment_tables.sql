-- ─────────────────────────────────────────────────────────────────
-- V1 : Payment Service Schema
-- ─────────────────────────────────────────────────────────────────

-- Subscription plan catalogue (seeded by PlanDataSeeder on startup)
CREATE TABLE IF NOT EXISTS subscription_plans (
    id               BIGINT       AUTO_INCREMENT PRIMARY KEY,
    name             VARCHAR(50)  NOT NULL,          -- FREE | BASIC | PREMIUM
    display_name     VARCHAR(100) NOT NULL,
    razorpay_plan_id VARCHAR(100),                   -- populated after Razorpay plan creation
    price_paise      BIGINT       NOT NULL DEFAULT 0, -- 0 / 49900 / 99900
    listing_limit    INT          NOT NULL DEFAULT 5,  -- max active listings
    featured_slots   INT          NOT NULL DEFAULT 0,  -- featured ad slots per month
    boost_enabled    TINYINT(1)   NOT NULL DEFAULT 0,
    duration_days    INT          NOT NULL DEFAULT 30,
    active           TINYINT(1)   NOT NULL DEFAULT 1,
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_plan_name (name)
);

-- One active subscription per user at any time
CREATE TABLE IF NOT EXISTS user_subscriptions (
    id                        BIGINT       AUTO_INCREMENT PRIMARY KEY,
    user_id                   VARCHAR(255) NOT NULL,      -- Keycloak sub
    plan_id                   BIGINT       NOT NULL,
    razorpay_subscription_id  VARCHAR(100),
    status                    VARCHAR(30)  NOT NULL DEFAULT 'PENDING',
    -- PENDING | ACTIVE | HALTED | CANCELLED | EXPIRED
    current_period_start      DATE,
    current_period_end        DATE,
    created_at                DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE  KEY uq_user_sub   (user_id),
    FOREIGN KEY fk_sub_plan   (plan_id) REFERENCES subscription_plans(id)
);

-- Every payment attempt (subscription upgrade or listing boost)
CREATE TABLE IF NOT EXISTS payment_transactions (
    id                   BIGINT       AUTO_INCREMENT PRIMARY KEY,
    user_id              VARCHAR(255) NOT NULL,             -- Keycloak sub
    user_email           VARCHAR(255),                     -- cached for event publishing
    user_name            VARCHAR(255),                     -- cached for personalised emails
    razorpay_order_id    VARCHAR(100) NOT NULL UNIQUE,
    razorpay_payment_id  VARCHAR(100),
    razorpay_signature   VARCHAR(512),
    purpose              VARCHAR(30)  NOT NULL,             -- SUBSCRIPTION_UPGRADE | LISTING_BOOST
    entity_id            VARCHAR(255),                     -- planId or listingId
    amount_paise         BIGINT       NOT NULL,
    currency             VARCHAR(10)  NOT NULL DEFAULT 'INR',
    status               VARCHAR(30)  NOT NULL DEFAULT 'CREATED',
    -- CREATED | CAPTURED | FAILED | REFUND_INITIATED | REFUNDED
    failure_reason       TEXT,
    created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_tx_user    (user_id),
    INDEX idx_tx_status  (status)
);

-- Refund requests and their lifecycle
CREATE TABLE IF NOT EXISTS refunds (
    id                  BIGINT       AUTO_INCREMENT PRIMARY KEY,
    transaction_id      BIGINT       NOT NULL,
    razorpay_refund_id  VARCHAR(100),
    amount_paise        BIGINT       NOT NULL,
    reason              TEXT         NOT NULL,
    status              VARCHAR(30)  NOT NULL DEFAULT 'INITIATED',
    -- INITIATED | PROCESSED | REJECTED
    rejection_reason    TEXT,                               -- set when status = REJECTED
    requested_by        VARCHAR(255),                      -- admin Keycloak sub
    created_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY fk_refund_tx (transaction_id) REFERENCES payment_transactions(id)
);

-- ─────────────────────────────────────────────────────────────────
-- Seed: default subscription plans
-- ─────────────────────────────────────────────────────────────────
INSERT IGNORE INTO subscription_plans
    (name, display_name, price_paise, listing_limit, featured_slots, boost_enabled, duration_days)
VALUES
    ('FREE',    'Free',    0,     5,  0, 0, 30),
    ('BASIC',   'Basic',   49900, 50, 2, 1, 30),
    ('PREMIUM', 'Premium', 99900, 200,10, 1, 30);
