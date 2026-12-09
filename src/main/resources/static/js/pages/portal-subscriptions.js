document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const customerId = api.getContext().customerId;
  const listEl = document.getElementById("portal-sub-list");

  async function inspectSub(subId) {
    try {
      const [periods, prorations] = await Promise.all([
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId) + "/periods"),
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId) + "/prorations", { size: 20 })
      ]);
      const pHtml = (periods || []).map((p) => "<tr><td>" + fmt.formatUtcDate(p.periodStart) + "</td><td>" + fmt.formatUtcDate(p.periodEnd) + "</td><td>" + ui.statusBadge(p.status) + "</td></tr>").join("");
      const prHtml = ((prorations && prorations.content) || []).map((a) => "<div>" + fmt.escapeHtml(a.description) + ': <strong class="money">' + fmt.escapeHtml(fmt.formatMoney(a.netAdjustmentAmount, a.currency)) + "</strong></div>").join("");
      ui.showDetailModal("Subscription Periods & Prorations",
        '<div class="mf-table-wrap"><table class="mf-table"><thead><tr><th>Start</th><th>End</th><th>Status</th></tr></thead><tbody>' +
        (pHtml || '<tr><td colspan="3">No periods</td></tr>') + "</tbody></table></div>" +
        '<h4 style="margin-top:14px;">Proration Adjustments</h4>' + (prHtml || '<p class="text-muted">None recorded.</p>'));
    } catch (err) { ui.toast(err.message, "error"); }
  }

  async function loadSubs() {
    ui.showLoading(listEl, 4);
    try {
      const resp = await api.get("/api/v1/subscriptions", { customerId, size: 30 });
      ui.renderTable(listEl, [
        { label: "Subscription ID", render: (s) => '<span class="mono">' + fmt.escapeHtml(fmt.shortId(s.id)) + "</span>" },
        { label: "Status", render: (s) => ui.statusBadge(s.status) },
        { label: "Cycle / Currency", render: (s) => fmt.escapeHtml(s.billingCycle + " · " + s.currency) },
        { label: "Seats", className: "num", render: (s) => fmt.escapeHtml(s.seatCount) },
        { label: "Current Period (UTC)", render: (s) => fmt.formatUtcDate(s.currentPeriodStart) + " → " + fmt.formatUtcDate(s.currentPeriodEnd) },
        { label: "Trial Ends", render: (s) => s.trialEnd ? fmt.formatUtcDate(s.trialEnd) : "—" },
        { label: "Detail", render: (s) => '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm ps-det" data-id="' + fmt.escapeHtml(s.id) + '">Periods</button>' }
      ], resp.content, "No subscriptions found", "No subscriptions exist for this customer context.");

      listEl.querySelectorAll(".ps-det").forEach((b) => b.addEventListener("click", () => inspectSub(b.dataset.id)));
    } catch (err) { ui.showError(listEl, err, loadSubs); }
  }

  loadSubs();
});
