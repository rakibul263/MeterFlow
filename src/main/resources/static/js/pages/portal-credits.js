document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const customerId = api.getContext().customerId;
  const balEl = document.getElementById("pc-balances");
  const grantsEl = document.getElementById("pc-grants-table");
  const notesEl = document.getElementById("pc-notes-table");
  const ledgerEl = document.getElementById("pc-ledger-table");

  async function loadCredits() {
    if (!customerId) {
      ui.showEmpty(balEl, "No customer selected", "Select a customer under Account Settings.");
      return;
    }
    ui.showLoading(ledgerEl, 4);
    try {
      const [summary, grants, notes, ledger] = await Promise.all([
        api.get("/api/v1/customers/" + encodeURIComponent(customerId) + "/credits"),
        api.get("/api/v1/customers/" + encodeURIComponent(customerId) + "/credits/grants", { size: 25 }),
        api.get("/api/v1/credit-notes", { customerId, size: 20 }),
        api.get("/api/v1/customers/" + encodeURIComponent(customerId) + "/credits/ledger", { size: 30 })
      ]);

      const accts = summary.accounts || [];
      if (accts.length === 0) {
        balEl.innerHTML = '<div class="mf-card" style="grid-column:1 / -1;"><div class="mf-empty-state"><strong>No credit balances</strong><p class="text-secondary" style="margin:6px 0 0;">No BDT or USD prepaid credit accounts exist yet.</p></div></div>';
      } else {
        balEl.innerHTML = accts.map((a) =>
          '<div class="mf-card"><div class="mf-kpi-label">' + fmt.escapeHtml(a.currency) + " Prepaid Balance · " + ui.statusBadge(a.status) + "</div>" +
          '<div class="mf-kpi-value money">' + fmt.escapeHtml(fmt.formatMoney(a.availableBalanceAmount, a.currency)) + "</div>" +
          '<div class="mf-kpi-meta">Applied: ' + fmt.escapeHtml(fmt.formatMoney(a.appliedTotalAmount, a.currency)) + " · Expired: " + fmt.escapeHtml(fmt.formatMoney(a.expiredTotalAmount, a.currency)) + "</div></div>"
        ).join("");
      }

      ui.renderTable(grantsEl, [
        { label: "Category", render: (g) => fmt.escapeHtml(g.category) },
        { label: "Remaining", className: "money text-right", render: (g) => fmt.escapeHtml(fmt.formatMoney(g.remainingAmount, g.currency)) },
        { label: "Expires", render: (g) => g.expiresAt ? fmt.formatUtcDate(g.expiresAt) : "Never" },
        { label: "Status", render: (g) => ui.statusBadge(g.status) }
      ], grants.content, "No credit grants", "No prepaid grants or promotional credits recorded.");

      ui.renderTable(notesEl, [
        { label: "Credit Note #", render: (n) => '<span class="mono">' + fmt.escapeHtml(n.creditNoteNumber || fmt.shortId(n.id)) + "</span>" },
        { label: "Settlement", render: (n) => fmt.escapeHtml(n.settlementType) },
        { label: "Amount", className: "money text-right", render: (n) => fmt.escapeHtml(fmt.formatMoney(n.totalAmount, n.currency)) },
        { label: "Status", render: (n) => ui.statusBadge(n.status) }
      ], notes.content, "No credit notes", "No invoice adjustment credit notes exist.");

      ui.renderTable(ledgerEl, [
        { label: "Transaction Type", render: (e) => fmt.escapeHtml(e.transactionType) },
        { label: "Delta", className: "money text-right", render: (e) => fmt.escapeHtml(fmt.formatMoney(e.signedWalletDelta, e.currency)) },
        { label: "Balance After", className: "money text-right", render: (e) => fmt.escapeHtml(fmt.formatMoney(e.balanceAfter, e.currency)) },
        { label: "Reason", render: (e) => fmt.escapeHtml(e.description || "—") },
        { label: "Timestamp (UTC)", render: (e) => fmt.formatUtc(e.effectiveAt || e.createdAt) }
      ], ledger.content, "No ledger entries", "Every credit grant, expiration, or invoice application creates an immutable ledger row.");
    } catch (err) {
      ui.showError(ledgerEl, err, loadCredits);
    }
  }

  loadCredits();
});
