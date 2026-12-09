# Credit Expiration & FEFO Consumption Policy (Phase 8)

## 1. First-Expiring-First-Out (FEFO) Policy ([FefoGrantAllocator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/domain/FefoGrantAllocator.java))

Active grants (`status = 'ACTIVE'`, `remainingAmount > 0`, and `expiresAt == null || expiresAt.isAfter(now)`) are ordered deterministically:
1. Expiring grants sorted by earliest `expiresAt ASC` (`expiresAt IS NOT NULL` first).
2. Non-expiring grants (`expiresAt IS NULL`) last.
3. Tie-breaker for identical `expiresAt`: oldest `createdAt ASC`, then `grantId ASC`.

- Grants whose `expiresAt <= now` are excluded at read/allocation time even prior to scheduled persistence.
- Adding newer grants with different expiration dates never alters the expiration timestamp of earlier grants (`expires_at` is `updatable = false`).

---

## 2. Bounded Idempotent Expiration Processing

- [CreditExpirationScheduler.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/CreditExpirationScheduler.java) and manual trigger `POST /api/v1/credits/expirations/run` invoke bounded batches (`meterflow.credits.expiration-batch-size`, default `50`) of `findDueExpirableGrantIds(now, batchSize)`.
- [SingleGrantExpirationExecutor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/credits/application/SingleGrantExpirationExecutor.java) expires each grant in `Propagation.REQUIRES_NEW` locking **`CreditAccountEntity` BEFORE `CreditGrantEntity`**, matching `CreditApplicationService` to prevent deadlocks.
- `credit_expirations` enforces `UNIQUE (credit_grant_id)` (`uq_ce_grant`), expiring only remaining unused balance into `CREDIT_EXPIRED` ledger entries cleanly.
