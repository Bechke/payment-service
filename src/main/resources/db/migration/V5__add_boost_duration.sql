-- ─────────────────────────────────────────────────────────────────
-- V5 : Track the purchased boost duration on the transaction
--
-- A LISTING_BOOST order picks one of a few fixed durations (3/7/30 days),
-- each at a different fixed price (see PaymentService.BoostPricing) — the
-- server decides the price for the chosen duration, never the client.
-- Null for SUBSCRIPTION_UPGRADE transactions.
-- ─────────────────────────────────────────────────────────────────
ALTER TABLE payment_transactions
    ADD COLUMN boost_duration_days INT NULL;
