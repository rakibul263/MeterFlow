document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const customerId = api.getContext().customerId;
  const standEl = document.getElementById("pp-standing");
  const payEl = document.getElementById("pp-payments-table");
  const pagEl = document.getElementById("pp-payments-pag");
  let page = 0;

  async function loadStandingAndDunning() {
    if (!customerId) {
      ui.showEmpty(standEl, "No customer selected", "Select a customer context under Account Settings.");
      return;
    }
    try {
      const [acct, dunning] = await Promise.all([
        api.get("/api/v1/customers/" + encodeURIComponent(customerId) + "/payment-account").catch(() => null),
        api.get("/api/v1/dunning", { customerId, size: 10 }).catch(() => ({ content: [] }))
      ]);

      const standingHtml = acct
        ? '<dl class="mf-dl" style="margin-bottom:12px;">' +
          "<dt>Standing</dt><dd>" + ui.statusBadge(acct.paymentStatus) + "</dd>" +
          "<dt>Active Dunning Cases</dt><dd class=\"num\">" + fmt.escapeHtml(acct.activeDunningCount) + "</dd>" +
          "<dt>Last Succeeded Payment</dt><dd>" + fmt.escapeHtml(fmt.formatUtc(acct.lastPaymentSucceededAt)) + "</dd>" +
          "<dt>Last Failure</dt><dd>" + fmt.escapeHtml(fmt.formatUtc(acct.lastPaymentFailureAt)) + "</dd>" +
          "</dl>"
        : '<div class="mf-alert mf-alert-success" style="margin-bottom:12px;">Standing: <strong>ACTIVE</strong> — No past-due dunning records.</div>';

      const activeDun = (dunning.content || []).filter((d) => d.state !== "RESOLVED" && d.state !== "WRITTEN_OFF");
      const dunHtml = activeDun.length === 0 ? "" :
        '<div class="mf-alert mf-alert-warning">' + activeDun.length + " invoice(s) currently in automatic retry schedule (Day 1 / Day 3 / Day 7). Pay outstanding invoices under Invoices to reactivate immediately.</div>";

      standEl.innerHTML = standingHtml + dunHtml;
    } catch (err) {
      ui.showError(standEl, err, loadStandingAndDunning);
    }
  }

  async function loadPayments() {
    ui.showLoading(payEl, 4);
    try {
      const resp = await api.get("/api/v1/payments", { customerId, page, size: 20 });
      ui.renderTable(payEl, [
        { label: "Invoice", render: (p) => '<a href="/portal/invoices/' + encodeURIComponent(p.invoiceId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(p.invoiceId)) + "</a>" },
        { label: "Amount", className: "money text-right", render: (p) => fmt.escapeHtml(fmt.formatMoney(p.amount, p.currency)) },
        { label: "Status", render: (p) => ui.statusBadge(p.status) },
        { label: "Provider", render: (p) => fmt.escapeHtml((p.providerName || "MOCK") + " · #" + p.attemptCount) },
        { label: "Timestamp", render: (p) => fmt.formatUtc(p.completedAt || p.initiatedAt) },
        { label: "Details", render: (p) => '<button type="button" class="mf-btn mf-btn-ghost mf-btn-sm pp-det" data-id="' + fmt.escapeHtml(p.id) + '">Attempts</button>' }
      ], resp.content, "No payments yet", "Finalized invoice payments appear here.");

      const mapById = new Map((resp.content || []).map((p) => [p.id, p]));
      payEl.querySelectorAll(".pp-det").forEach((b) => b.addEventListener("click", () => {
        const p = mapById.get(b.dataset.id);
        const rows = (p.attempts || []).map((a) =>
          "<tr><td class=\"num\">#" + fmt.escapeHtml(a.attemptNumber) + "</td><td>" + ui.statusBadge(a.status) + "</td><td>" + fmt.escapeHtml(a.failureDescription || a.providerReference || "—") + "</td><td>" + fmt.formatUtc(a.initiatedAt) + "</td></tr>"
        ).join("");
        ui.showDetailModal("Payment Attempts",
          '<div class="mf-table-wrap"><table class="mf-table"><thead><tr><th>Attempt</th><th>Status</th><th>Detail</th><th>Time</th></tr></thead><tbody>' +
          (rows || '<tr><td colspan="4">No attempt rows</td></tr>') + "</tbody></table></div>");
      }));

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadPayments(); });
    } catch (err) { ui.showError(payEl, err, loadPayments); }
  }

  loadStandingAndDunning();
  loadPayments();
});
