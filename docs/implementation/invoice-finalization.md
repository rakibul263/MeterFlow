# Invoice Finalization, Sequential Numbering & Immutability (Phase 7)

## 1. Concurrency-Safe Sequential Invoice Numbering

[JdbcInvoiceNumberAllocator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/infrastructure/persistence/JdbcInvoiceNumberAllocator.java) allocates organization-scoped yearly human-readable invoice numbers (`INV-2026-000001`) atomically inside the finalization transaction without JVM memory counters:

```sql
INSERT INTO invoice_sequences (organization_id, sequence_year, last_value, updated_at)
VALUES (?, ?, 1, ?)
ON CONFLICT (organization_id, sequence_year)
DO UPDATE SET last_value = invoice_sequences.last_value + 1, updated_at = EXCLUDED.updated_at
RETURNING last_value
```

Numbers allocate strictly upon `DRAFT -> FINALIZED` (preventing sequence gaps on draft deletion/recalculation) and carry a PostgreSQL partial unique guard (`uq_invoice_org_number`).

---

## 2. Transactional Finalization & Outbox Emission ([InvoiceFinalizer.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/application/InvoiceFinalizer.java))

1. Acquires pessimistic row lock (`findByIdAndOrganizationIdForUpdate`) + executes inside [CommandIdempotencyApi.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/shared/api/CommandIdempotencyApi.java) (`scopeType = "INVOICE_FINALIZE:" + invoiceId`).
2. Validates `InvoiceStateMachine.assertFinalizable(status)` (recording `OPERATION_FAILED` in `REQUIRES_NEW` if already `FINALIZED` or `VOIDED`).
3. Reconciles line net sum == `subtotal`, tax line sum == `taxTotal`, uniform currency, and `grandTotal == subtotal - discountTotal + taxTotal`.
4. Allocates sequential [InvoiceNumber.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceNumber.java), sets `issueDate`, `dueDate` (`+ defaultDueDays`), and `finalizedAt`.
5. Records `invoice_history (FINALIZED)`, publishes `InvoiceFinalizedEvent` via Spring Modulith, and writes an atomic `outbox_events` entry (`aggregate_type = 'INVOICE'`, `event_type = 'invoice.finalized'`).

---

## 3. Dual-Layer Finalized Immutability

Both application logic (`InvoiceStateMachine`) and PostgreSQL triggers ([V7__init_billing_and_invoicing.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V7__init_billing_and_invoicing.sql): `trg_invoices_immutable_finalized`, `trg_invoice_lines_immutable_finalized`, `trg_invoice_tax_lines_immutable_finalized`) forbid mutating or deleting any finalized invoice or its line/tax children. Post-finalization corrections belong exclusively to Phase 8 (`CreditNote` / `InvoiceAdjustment`).
