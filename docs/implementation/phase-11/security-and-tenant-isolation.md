# Phase 11 — Security & Tenant Isolation

## Tenant Context Resolution
Both [WebhookOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/webhook/application/WebhookOrganizationContextResolver.java) and [SimulationOrganizationContextResolver.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/simulation/application/SimulationOrganizationContextResolver.java) derive `organizationId` strictly from `CurrentActorAccessor` + `OrganizationAccessApi` (`X-Organization-Id` validated against active memberships) — never trusting an arbitrary tenant ID in request payloads.

## Permission Matrix
| Endpoint Group | Required Permission | Allowed Org Roles | Denied Roles |
|---|---|---|---|
| Webhook `POST`/`PATCH`/`DELETE`/`rotate-secret`/`replay`/`dispatch-due` | `API_INTEGRATION_MANAGE` | `OWNER`, `ADMIN`, `DEVELOPER` | `BILLING_ADMIN`, `VIEWER` (`403`) |
| Webhook `GET` endpoints / deliveries / attempts | `ORG_READ` | All active org members (`OWNER`..`VIEWER`) | Cross-tenant / non-members (`403`/`404`) |
| Pricing Simulator `POST`/`GET`/`rerun` | `BILLING_MANAGE` | `OWNER`, `ADMIN`, `BILLING_ADMIN` | `DEVELOPER`, `VIEWER`, cross-tenant (`403`/`404`) |

## Secret & Cross-Tenant Isolation Safeguards
- **Master Key Handling**: `METERFLOW_WEBHOOK_ENCRYPTION_KEY` is mandatory in `prod` (zero hardcoded secret fallback) and validated `>= 32` chars at boot.
- **Zero Secret Leakage**: `WebhookEndpointEntity` holds no raw secret; GET/list DTOs return only `activeSecretPrefix`; webhook payloads never serialize keys, credentials, or internal exceptions; response excerpts cap at `4096` characters.
- **SQL Tenant Filtering**: Every repository finder and `FOR UPDATE` query filters explicitly on `organization_id = :orgId`.
