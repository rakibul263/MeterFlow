document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const tableEl = document.getElementById("dunning-table");
  const pagEl = document.getElementById("dunning-pagination");
  let page = 0;

  async function loadDunning() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/dunning", {
        customerId: document.getElementById("dun-cust-filter").value.trim(),
        state: document.getElementById("dun-state-filter").value,
        page,
        size: 20
      }, { abortKey: "admin-dunning" });

      ui.renderTable(tableEl, [
        { label: "Customer", render: (d) => '<a href="/admin/customers/' + encodeURIComponent(d.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(d.customerId)) + "</a>" },
        { label: "Invoice", render: (d) => '<a href="/admin/invoices/' + encodeURIComponent(d.invoiceId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(d.invoiceId)) + "</a>" },
        { label: "State / Step", render: (d) => ui.statusBadge(d.state) + ' <span class="num">Step ' + fmt.escapeHtml(d.currentStep) + "</span>" },
        { label: "Outstanding", className: "money text-right", render: (d) => fmt.escapeHtml(fmt.formatMoney(d.currentOutstandingAmount, d.currency)) },
        { label: "Next Retry", render: (d) => fmt.formatUtc(d.nextRetryAt) },
        {
          label: "Actions",
          render: (d) => {
            let html = '<button type="button" class="mf-btn mf-btn-ghost mf-btn-sm dun-view" data-id="' + fmt.escapeHtml(d.id) + '">Schedule</button>';
            if (canBilling && d.state !== "RESOLVED" && d.state !== "WRITTEN_OFF") {
              html += ' <button type="button" class="mf-btn mf-btn-danger mf-btn-sm dun-wo" data-id="' + fmt.escapeHtml(d.id) + '">Write Off</button>';
            }
            return html;
          }
        }
      ], resp.content, "No active or historical dunning records", "Failed payment invoices enter Day 1 / Day 3 / Day 7 retry tracking here.");

      const mapById = new Map((resp.content || []).map((d) => [d.id, d]));
      tableEl.querySelectorAll(".dun-view").forEach((b) => b.addEventListener("click", () => {
        const d = mapById.get(b.dataset.id);
        const rows = (d.retries || []).map((r) =>
          "<tr><td class=\"num\">Retry #" + fmt.escapeHtml(r.retryNumber) + " (Day " + fmt.escapeHtml(r.dayOffset) + ")</td><td>" + ui.statusBadge(r.status) + "</td><td>" + fmt.formatUtc(r.scheduledFor) + "</td><td>" + fmt.escapeHtml(r.failureReason || "—") + "</td></tr>"
        ).join("");
        ui.showDetailModal("Dunning Schedule · Step " + d.currentStep,
          '<div class="mf-table-wrap"><table class="mf-table"><thead><tr><th>Retry</th><th>Status</th><th>Scheduled</th><th>Outcome</th></tr></thead><tbody>' +
          (rows || '<tr><td colspan="4">No retries queued</td></tr>') + "</tbody></table></div>");
      }));

      tableEl.querySelectorAll(".dun-wo").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({
          title: "Write Off Dunning Balance",
          body: "Permanently close collection attempts as WRITTEN_OFF and reconcile customer standing?",
          confirmLabel: "Write Off",
          danger: true
        });
        if (!ok) return;
        try {
          await api.post("/api/v1/dunning/" + encodeURIComponent(b.dataset.id) + "/write-off", { reason: "Written off via Admin Console" });
          ui.toast("Dunning record written off.", "success");
          loadDunning();
        } catch (err) { ui.toast(err.message, "error"); }
      }));

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadDunning(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadDunning);
    }
  }

  document.getElementById("run-due-retries-btn")?.addEventListener("click", async () => {
    try {
      const res = await api.post("/api/v1/dunning/run-due-retries");
      ui.toast("Due retry sweep completed (" + res.processedCount + " processed).", "success");
      loadDunning();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  document.getElementById("dun-filter-form")?.addEventListener("submit", (e) => { e.preventDefault(); page = 0; loadDunning(); });
  loadDunning();
});
