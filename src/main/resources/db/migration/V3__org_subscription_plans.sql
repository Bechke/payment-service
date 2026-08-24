-- ─────────────────────────────────────────────────────────────────
-- V3 : Org-context subscription plans + org-targeted payments
--
-- Orgs get their own price/limit for the same FREE/BASIC/PREMIUM tier
-- names (not a separate tier catalogue) — 'context' distinguishes which
-- price list a row belongs to. payment_transactions.organization_id lets
-- PaymentService know a SUBSCRIPTION_UPGRADE order is for an org, not the
-- calling user personally.
-- ─────────────────────────────────────────────────────────────────

ALTER TABLE subscription_plans
    ADD COLUMN context VARCHAR(20) NOT NULL DEFAULT 'PERSONAL' AFTER name;

ALTER TABLE subscription_plans
    DROP INDEX uq_plan_name,
    ADD UNIQUE KEY uq_plan_name_context (name, context);

ALTER TABLE payment_transactions
    ADD COLUMN organization_id VARCHAR(255) NULL AFTER user_id;

INSERT IGNORE INTO subscription_plans
    (name, context, display_name, price_paise, listing_limit, featured_slots, boost_enabled, duration_days)
VALUES
    ('FREE',    'ORG', 'Free',    0,      5,   0,  0, 30),
    ('BASIC',   'ORG', 'Basic',   299900, 75,  4,  1, 30),
    ('PREMIUM', 'ORG', 'Premium', 999900, 300, 15, 1, 30);
