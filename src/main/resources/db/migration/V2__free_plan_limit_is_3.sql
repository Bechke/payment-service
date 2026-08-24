-- ─────────────────────────────────────────────────────────────────
-- V2 : FREE plan listing limit was seeded as 5 in V1 — correct to 3.
-- V1 is immutable (already applied), so this is a follow-up UPDATE
-- rather than an edit to the original seed.
-- ─────────────────────────────────────────────────────────────────
UPDATE subscription_plans SET listing_limit = 3 WHERE name = 'FREE';
