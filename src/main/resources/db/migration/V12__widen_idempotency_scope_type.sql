-- Phase 13 remediation (DEF-002): command idempotency scope_type was VARCHAR(50),
-- but subscription lifecycle commands persist per-subscription scopes such as
-- 'SUBSCRIPTION_CHANGE:<uuid>' (55 chars) and budgets persist
-- 'BUDGET_CREATE:<uuid>' (54 chars), causing SQL 22001 (value too long for
-- type character varying(50)) on the first use of subscription change,
-- pause, resume, cancel, and budget create commands.
ALTER TABLE idempotency_records
    ALTER COLUMN scope_type TYPE VARCHAR(100);
