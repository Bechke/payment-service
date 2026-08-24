-- ─────────────────────────────────────────────────────────────────
-- V4 : Tighten paid-tier listing limits — product decision, original
-- BASIC/PREMIUM limits (and org FREE) were too generous. V1-V3 are
-- immutable (already applied), so this is a follow-up UPDATE.
--
-- Personal: FREE=3 (unchanged, see V2), BASIC 50→10,  PREMIUM 200→30
-- Org:      FREE 5→3,                   BASIC 75→25,  PREMIUM 300→100
-- Mirror rita.artha.shastra.service.PlanLimits in search-listing-service —
-- update both together if these ever change again.
-- ─────────────────────────────────────────────────────────────────
UPDATE subscription_plans SET listing_limit = 10  WHERE name = 'BASIC'   AND context = 'PERSONAL';
UPDATE subscription_plans SET listing_limit = 30  WHERE name = 'PREMIUM' AND context = 'PERSONAL';
UPDATE subscription_plans SET listing_limit = 3   WHERE name = 'FREE'    AND context = 'ORG';
UPDATE subscription_plans SET listing_limit = 25  WHERE name = 'BASIC'   AND context = 'ORG';
UPDATE subscription_plans SET listing_limit = 100 WHERE name = 'PREMIUM' AND context = 'ORG';
