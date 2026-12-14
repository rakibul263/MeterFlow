# Phase 12 — Responsive Design Verification

Responsive layout rules are defined centrally in [meterflow.css](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/css/meterflow.css) paired with mobile navigation drawer behavior in [app-shell.js](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/static/js/core/app-shell.js).

---

## Breakpoint Layout Matrix

| Viewport Class | Media Query | Structural Behavior Implemented in CSS & JS |
|---|---|---|
| **Desktop (`> 1120px`)** | Default rules | Fixed `248px` dark left sidebar (`.mf-sidebar`), `60px` sticky top navigation, `4`-column KPI grids (`.mf-grid-4`), `2`-column and `3`-column cards (`.mf-grid-2`, `.mf-grid-3`), multi-column `.mf-form-grid` (`minmax(220px, 1fr)`). |
| **Compact Laptop / Landscape Tablet (`<= 1120px`)** | `@media (max-width: 1120px)` | `.mf-grid-4` adapts to `repeat(2, minmax(0, 1fr))` preventing KPI value truncation on 1024px–1120px viewports. |
| **Tablet Portrait & Small Desktop (`<= 820px`)** | `@media (max-width: 820px)` | Sidebar slides off-canvas (`left: -260px`) and opens via `#mf-mobile-menu-btn` (`aria-expanded`), backdrop scrim `.mf-backdrop`, and Escape-key close. `.mf-grid-3`, `.mf-grid-2`, `.mf-form-grid`, and `.mf-dl` stack cleanly to `1fr`. Top bar padding condenses (`0 14px`), content padding (`16px`). |
| **Mobile Phone (`<= 480px`, `360px`–`390px`)** | `@media (max-width: 480px)` | `.mf-grid-4` collapses to single column (`1fr`); `.mf-org-switch select` constrains width (`max-width: 145px`); `.mf-page-title` scales down cleanly (`19px`); buttons enlarge minimum touch target (`min-height: 40px`). Wide financial tables scroll smoothly inside `.mf-table-wrap { overflow-x: auto; }` without page-level horizontal overflow. |
| **Print (`@media print`)** | `@media print` | Hides `.mf-sidebar`, `.mf-topbar`, `.mf-page-actions`, `.mf-no-print`, and `.mf-toast-region`, removes card shadows/borders, and sets `#FFFFFF` page background for clean invoice & report printing (`admin/invoice-detail.html`, `portal/invoice-detail.html`, `admin/reports.html`). |
