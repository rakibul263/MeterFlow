# C4 Context Diagram (System Level)

This diagram depicts **MeterFlow** within its operational environment, identifying every human actor and external system boundary.

```mermaid
flowchart TB
    ADMIN["SaaS Business Administrator<br/>(SUPER_ADMIN / ADMIN)<br/>Configures pricing plans, metrics, tax rules, users, and system settings"]
    OPERATOR["Billing Operator<br/>(BILLING_OPERATOR)<br/>Executes billing runs, issues credit notes, inspects dunning and webhook deliveries"]
    CUSTOMER_USER["Customer User<br/>(CUSTOMER)<br/>Views live spend, usage, budgets, invoices, and triggers manual payments"]

    USAGE_APPS["External Usage-Producing Applications<br/>(SaaS/API Backends)<br/>Emit batched usage events with idempotency keys"]
    MOCK_PSP["Mock Payment Provider<br/>(External Gateway Simulator)<br/>Processes payment charges and returns deterministic success/failure outcomes"]
    WEBHOOK_CONSUMER["Customer Webhook Consumers<br/>(Customer HTTPS Endpoints)<br/>Receive HMAC-SHA256 signed billing, payment, and budget threshold events"]

    METERFLOW["MeterFlow Platform<br/>(Spring Modulith Usage-Based Billing Engine)<br/>Ingests events, aggregates usage, evaluates versioned pricing, generates traceable invoices, manages credits, dunning, and live spend"]

    ADMIN -- "Manages plans, metrics, users, and configurations via Web UI / REST API (HTTPS)" --> METERFLOW
    OPERATOR -- "Triggers billing runs, handles disputes/credit notes, replays webhooks via Web UI / REST API (HTTPS)" --> METERFLOW
    CUSTOMER_USER -- "Views live spend, budgets, invoices, and pays balances via Customer Portal / REST API (HTTPS)" --> METERFLOW

    USAGE_APPS -- "POST /api/v1/usage-events/batch (up to 1,000 events, API Key / JWT)" --> METERFLOW
    METERFLOW -- "Initiates charge requests and reads payment responses (Gateway Adapter)" --> MOCK_PSP
    METERFLOW -- "Delivers signed events: invoice.finalised, payment.failed, usage.threshold_reached (HMAC-SHA256)" --> WEBHOOK_CONSUMER
```

## Actor & System Boundary Summary

| Actor / External System | Interaction Direction | Protocol / Auth | Key Capabilities |
|---|---|---|---|
| **SaaS Business Administrator** | Inbound | HTTPS (Session + CSRF for UI / JWT for API) | Manage customers, tax rules, metrics, immutable pricing plan versions, users, and roles. |
| **Billing Operator** | Inbound | HTTPS (Session / JWT) | Launch/restart Spring Batch billing runs, issue credit notes & dispute adjustments, monitor dunning, replay failed webhooks. |
| **Customer** | Inbound | HTTPS (Session / JWT, tenant-isolated) | Inspect live spend & budgets, configure alert thresholds, download/explain own invoices, view usage, make payments, configure webhooks. |
| **External Usage-Producing Apps** | Inbound | HTTPS (`X-API-Key` or Bearer JWT) | Push high-throughput usage event batches (`<= 1,000` events/request) with idempotency keys. |
| **Mock Payment Provider** | Outbound (Simulated) | Gateway Port (`MockPaymentProvider`) | Simulates synchronous/async charge outcomes and failure reasons without paid external APIs. |
| **Customer Webhook Consumers** | Outbound | HTTPS (`X-MeterFlow-Signature` HMAC-SHA256) | Receive `invoice.finalised`, `payment.failed`, and `usage.threshold_reached` notifications with retry guarantees. |
