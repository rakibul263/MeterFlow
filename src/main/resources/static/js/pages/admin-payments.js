document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const isPlatformAdmin = document.querySelector('meta[name="mf-is-platform-admin"]')?.content === "true";
  const tableEl = document.getElementById("payments-table");
  const pagEl = document.getElementById("payments-pagination");
  const mockPanel = document.getElementById("platform-mock-panel");
  const mockList = document.getElementById("mock-scenarios-list");
  const mockErr = document.getElementById("mock-scenario-err");
  let page = 0;

  async function resolveReview(paymentId, approveSuccess) {
    const ok = await ui.confirmAction({
      title: approveSuccess ? "Confirm Uncertain Payment Success" : "Confirm Uncertain Payment Failure",
      body: approveSuccess ? "Mark REQUIRES_REVIEW payment as SUCCEEDED?" : "Mark REQUIRES_REVIEW payment as FAILED and enter dunning?",
      confirmLabel: approveSuccess ? "Approve Success" : "Mark Failed",
      danger: !approveSuccess
    });
    if (!ok) return;
    try {
      await api.post("/api/v1/payments/" + encodeURIComponent(paymentId) + "/resolve-review", {
        approveSuccess,
        reason: "Resolved via MeterFlow Admin Payments UI"
      });
      ui.toast("Payment review resolved.", "success");
      loadPayments();
    } catch (err) { ui.toast(err.message, "error"); }
  }

  async function loadPayments() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/payments", {
        customerId: document.getElementById("pay-cust-filter").value.trim(),
        invoiceId: document.getElementById("pay-inv-filter").value.trim(),
        status: document.getElementById("pay-status-filter").value,
        page,
        size: 20
      }, { abortKey: "admin-payments" });

      ui.renderTable(tableEl, [
        { label: "Invoice", render: (p) => '<a href="/admin/invoices/' + encodeURIComponent(p.invoiceId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(p.invoiceId)) + "</a>" },
        { label: "Customer", render: (p) => '<a href="/admin/customers/' + encodeURIComponent(p.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(p.customerId)) + "</a>" },
        { label: "Amount", className: "money text-right", render: (p) => fmt.escapeHtml(fmt.formatMoney(p.amount, p.currency)) },
        { label: "Status", render: (p) => ui.statusBadge(p.status) },
        { label: "Provider", render: (p) => fmt.escapeHtml((p.providerName || "MOCK") + " · #" + p.attemptCount) },
        { label: "Failure / Ref", render: (p) => fmt.escapeHtml(p.failureReason || p.providerPaymentRef || "—") },
        {
          label: "Actions",
          render: (p) => {
            let btns = '<button type="button" class="mf-btn mf-btn-ghost mf-btn-sm p-attempts" data-id="' + fmt.escapeHtml(p.id) + '">Attempts</button>';
            if (canBilling && p.status === "REQUIRES_REVIEW") {
              btns += ' <button type="button" class="mf-btn mf-btn-primary mf-btn-sm p-approve" data-id="' + fmt.escapeHtml(p.id) + '">Approve</button>';
              btns += ' <button type="button" class="mf-btn mf-btn-danger mf-btn-sm p-fail" data-id="' + fmt.escapeHtml(p.id) + '">Fail</button>';
            }
            return btns;
          }
        }
      ], resp.content, "No payments recorded", "Submit a finalized invoice payment to inspect attempt logs.");

      const mapById = new Map((resp.content || []).map((p) => [p.id, p]));
      tableEl.querySelectorAll(".p-attempts").forEach((b) => b.addEventListener("click", () => {
        const p = mapById.get(b.dataset.id);
        const rows = (p.attempts || []).map((a) =>
          "<tr><td class=\"num\">#" + fmt.escapeHtml(a.attemptNumber) + "</td><td>" + ui.statusBadge(a.status) + "</td><td>" + fmt.escapeHtml(a.failureDescription || a.providerReference || "—") + "</td><td>" + fmt.formatUtc(a.initiatedAt) + "</td></tr>"
        ).join("");
        ui.showDetailModal("Payment Attempt History · " + fmt.shortId(p.id),
          '<div class="mf-table-wrap"><table class="mf-table"><thead><tr><th>Attempt</th><th>Status</th><th>Outcome</th><th>Initiated</th></tr></thead><tbody>' +
          (rows || '<tr><td colspan="4">No attempt rows</td></tr>') + "</tbody></table></div>");
      }));
      tableEl.querySelectorAll(".p-approve").forEach((b) => b.addEventListener("click", () => resolveReview(b.dataset.id, true)));
      tableEl.querySelectorAll(".p-fail").forEach((b) => b.addEventListener("click", () => resolveReview(b.dataset.id, false)));

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadPayments(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadPayments);
    }
  }

  async function loadMockScenarios() {
    if (!isPlatformAdmin || !mockList) return;
    try {
      const rules = await api.get("/api/v1/platform/payments/mock-scenarios");
      ui.renderTable(mockList, [
        { label: "Outcome", render: (r) => ui.statusBadge(r.outcome) },
        { label: "Invoice", render: (r) => fmt.escapeHtml(fmt.shortId(r.invoiceId)) },
        { label: "Customer", render: (r) => fmt.escapeHtml(fmt.shortId(r.customerId)) },
        { label: "Reason", render: (r) => fmt.escapeHtml(r.reason || "—") }
      ], rules, "No mock scenario rules", "Add a deterministic test rule above for sandbox testing.");
    } catch (err) {
      if (err.status === 404 && mockPanel) {
        mockList.innerHTML = '<div class="mf-alert mf-alert-warning">Mock scenario configuration endpoint is disabled in this environment.</div>';
      }
    }
  }

  document.getElementById("mock-scenario-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    mockErr.innerHTML = "";
    try {
      await api.post("/api/v1/platform/payments/mock-scenarios", {
        invoiceId: document.getElementById("ms-inv-id").value.trim() || null,
        customerId: document.getElementById("ms-cust-id").value.trim() || null,
        outcome: document.getElementById("ms-outcome").value,
        reason: document.getElementById("ms-reason").value.trim() || null
      });
      ui.toast("Mock scenario registered.", "success");
      loadMockScenarios();
    } catch (err) { mockErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("ms-clear-btn")?.addEventListener("click", async () => {
    try {
      await api.del("/api/v1/platform/payments/mock-scenarios");
      ui.toast("Mock scenarios cleared.", "success");
      loadMockScenarios();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  document.getElementById("pay-filter-form")?.addEventListener("submit", (e) => { e.preventDefault(); page = 0; loadPayments(); });

  loadPayments();
  loadMockScenarios();
});
