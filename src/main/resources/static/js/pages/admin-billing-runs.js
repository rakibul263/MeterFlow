document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const runsEl = document.getElementById("billing-runs-table");
  const pagEl = document.getElementById("billing-runs-pagination");
  const itemsEl = document.getElementById("billing-run-items-table");
  const statusSel = document.getElementById("br-status-filter");
  const errBox = document.getElementById("billing-run-error");
  let page = 0;

  async function loadItems(runId) {
    ui.showLoading(itemsEl, 4);
    try {
      const resp = await api.get("/api/v1/billing-runs/" + encodeURIComponent(runId) + "/items", { size: 50 });
      ui.renderTable(itemsEl, [
        { label: "Customer", render: (i) => '<a href="/admin/customers/' + encodeURIComponent(i.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(i.customerId)) + "</a>" },
        { label: "Period", render: (i) => fmt.formatUtcDate(i.periodStart) + " → " + fmt.formatUtcDate(i.periodEnd) },
        { label: "Status", render: (i) => ui.statusBadge(i.status) },
        { label: "Invoice", render: (i) => i.invoiceId ? '<a href="/admin/invoices/' + encodeURIComponent(i.invoiceId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(i.invoiceId)) + "</a>" : (i.errorMessage ? '<span class="text-danger">' + fmt.escapeHtml(i.errorMessage) + "</span>" : "—") }
      ], resp.content, "No run items", "No staged items in this billing run.");
    } catch (err) {
      ui.showError(itemsEl, err);
    }
  }

  async function loadRuns() {
    ui.showLoading(runsEl, 4);
    try {
      const resp = await api.get("/api/v1/billing-runs", { status: statusSel.value, page, size: 20 }, { abortKey: "billing-runs" });
      ui.renderTable(runsEl, [
        { label: "Run ID", render: (r) => '<span class="mono">' + fmt.escapeHtml(fmt.shortId(r.id)) + "</span>" },
        { label: "Status", render: (r) => ui.statusBadge(r.status) },
        { label: "Elig / Succeeded / Failed", className: "num", render: (r) => r.totalEligible + " / " + r.succeededCount + " / " + r.failedCount },
        { label: "Started", render: (r) => fmt.formatUtc(r.startedAt) },
        {
          label: "Actions",
          render: (r) => {
            let btns = '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm br-items" data-id="' + fmt.escapeHtml(r.id) + '">Items</button>';
            if (canBilling && (r.status === "FAILED" || r.failedCount > 0)) {
              btns += ' <button type="button" class="mf-btn mf-btn-primary mf-btn-sm br-retry" data-id="' + fmt.escapeHtml(r.id) + '">Retry</button>';
            }
            return btns;
          }
        }
      ], resp.content, "No billing runs executed", "Use the trigger form above to run billing for eligible periods.");

      runsEl.querySelectorAll(".br-items").forEach((b) => b.addEventListener("click", () => loadItems(b.dataset.id)));
      runsEl.querySelectorAll(".br-retry").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({ title: "Retry Billing Run", body: "Safely restart failed items without duplicating existing invoices?", confirmLabel: "Retry Run" });
        if (!ok) return;
        try {
          await api.post("/api/v1/billing-runs/" + encodeURIComponent(b.dataset.id) + "/retry");
          ui.toast("Billing run retry submitted.", "success");
          loadRuns();
        } catch (err) { ui.toast(err.message, "error"); }
      }));

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadRuns(); });
      if (resp.content && resp.content.length > 0) loadItems(resp.content[0].id);
      else ui.showEmpty(itemsEl, "No billing run selected", "Select a billing run to inspect staged subscription period items.");
    } catch (err) {
      if (err.aborted) return;
      ui.showError(runsEl, err, loadRuns);
    }
  }

  document.getElementById("billing-run-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    const cust = document.getElementById("br-cust-id").value.trim();
    const cutoff = document.getElementById("br-cutoff").value.trim();
    try {
      await api.post("/api/v1/billing-runs", {
        customerId: cust || null,
        cutoffTimestamp: cutoff || null,
        autoFinalize: document.getElementById("br-auto-fin").checked
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("run") } });
      ui.toast("Billing run executed.", "success");
      loadRuns();
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  statusSel?.addEventListener("change", () => { page = 0; loadRuns(); });
  loadRuns();
});
