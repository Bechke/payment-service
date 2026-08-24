-- ─────────────────────────────────────────────────────────────────
-- V6 : Support buying a boost as an add-on to a plan upgrade, in one payment
--
-- A SUBSCRIPTION_UPGRADE transaction may optionally also carry a boost for
-- one specific listing (chosen alongside the plan on first purchase) — the
-- order's amount_paise is plan price + boost price, and both effects
-- (activate the new plan, then boost this listing against its new slot
-- count) fire from the single PAYMENT_CAPTURED event. entity_id keeps
-- meaning "planId" for these transactions; this column is the add-on's
-- listing, distinct from entity_id. boost_duration_days (V5) is reused as
-- the add-on's duration.
-- ─────────────────────────────────────────────────────────────────
ALTER TABLE payment_transactions
    ADD COLUMN addon_boost_listing_id VARCHAR(255) NULL;
