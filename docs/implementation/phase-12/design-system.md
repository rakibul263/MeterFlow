# Phase 12 — MeterFlow Design System

All design tokens and reusable components are defined centrally in [meterflow.css](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/css/meterflow.css). Visual choices prioritize enterprise SaaS financial clarity, restraint, and high readability over decorative chrome.

---

## 1. Color Tokens
| Token | Hex | Usage |
|---|---|---|
| `--bg-canvas` | `#F8FAFC` | Application background |
| `--bg-surface` | `#FFFFFF` | Cards, tables, dialogs, top navigation |
| `--bg-subtle` | `#F1F5F9` | Table headers, secondary panels |
| `--bg-sidebar` | `#0F172A` | Left navigation shell |
| `--bg-sidebar-hover` | `#1E293B` | Sidebar hover state |
| `--bg-sidebar-active` | `#1D4ED8` | Active route highlight |
| `--text-primary` | `#0F172A` | Headings, table body text, financial totals |
| `--text-secondary` | `#475569` | Descriptions, metadata, table subtitles |
| `--text-muted` | `#64748B` | Captions, hints, UTC labels |
| `--accent` | `#1E40AF` | Primary CTAs and links (`--accent-hover: #1D4ED8`) |
| `--success-bg / --success-fg` | `#DCFCE7 / #166534` | `ACTIVE`, `FINALIZED`, `PUBLISHED`, `SUCCEEDED`, `PAID`, `RESOLVED` |
| `--warning-bg / --warning-fg` | `#FEF3C7 / #92400E` | `DRAFT`, `PENDING`, `PAST_DUE`, `RETRY_SCHEDULED`, `REQUIRES_REVIEW` |
| `--danger-bg / --danger-fg` | `#FEE2E2 / #991B1B` | `FAILED`, `FAILED_PERMANENTLY`, `SUSPENDED`, `FROZEN`, `REJECTED` |
| `--info-bg / --info-fg` | `#DBEAFE / #1E40AF` | `TRIALING`, `PROCESSING`, `PARTIALLY_PAID`, non-final estimate banners |
| `--neutral-bg / --neutral-fg` | `#E2E8F0 / #334155` | `ARCHIVED`, `CANCELLED`, `VOIDED`, `EXPIRED`, `DEACTIVATED` |

---

## 2. Typography & Financial Formatting
- **Primary Stack (`--font-sans`)**: `-apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif`, `14px` body (`line-height: 1.5`).
- **Monospace Stack (`--font-mono`)**: `ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace` applied via `.mono` for UUIDs, metric/plan codes, invoice numbers, and webhook payload previews.
- **Tabular Numerals (`.num`, `.money`)**: `font-variant-numeric: tabular-nums; white-space: nowrap;` paired with `.text-right` on financial columns so decimal points align cleanly across multi-row invoices and ledgers.

---

## 3. Core Component Inventory
| Component | CSS Classes / JS API | Purpose |
|---|---|---|
| **App Shell** | `.mf-layout`, `.mf-sidebar`, `.mf-topbar`, `.mf-main` | Persistent sidebar + sticky 60px top bar + scrollable workspace |
| **KPI & Panel Cards** | `.mf-card`, `.mf-grid-{2,3,4}`, `.mf-kpi-label`, `.mf-kpi-value`, `.mf-kpi-meta` | High-density metric tiles and section cards (`--radius-lg: 12px`, `--shadow-sm`) |
| **Buttons** | `.mf-btn`, `.mf-btn-{primary,secondary,danger,ghost}`, `.mf-btn-sm` | Uniform `36px` (`40px` at `<=480px`) keyboard-focusable controls |
| **Forms & Validation** | `.mf-form-grid`, `.mf-field`, `.mf-input`, `.mf-select`, `.mf-textarea`, `MeterFlowUi.formatApiErrorHtml` | Accessible labeled controls + RFC 9457 field error banners |
| **Data Tables & Pagination** | `.mf-table-wrap`, `.mf-table`, `MeterFlowUi.renderTable`, `MeterFlowUi.renderPagination` | Horizontal overflow containment + page cursor controls |
| **Status & Progress** | `.mf-badge-*`, `MeterFlowUi.statusBadge`, `.mf-progress-track`, `.mf-progress-fill` | Consistent lifecycle states + 50/80/100% budget bars |
| **Alerts & Disclaimers** | `.mf-alert-{info,warning,danger,success}` | Non-final live spend estimates, dry-run simulation notice, sandbox PSP indicator |
| **Dialogs & Toasts** | `dialog.mf-dialog`, `confirmAction`, `showSecretOnce`, `showDetailModal`, `toast` | Native top-layer accessible modals including one-time webhook secret reveal |
| **Print Layout** | `@media print` | Hides chrome/sidebars/buttons for clean invoice & report printing (`window.print()`) |
