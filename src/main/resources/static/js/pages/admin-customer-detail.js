document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const root = document.getElementById("page-content");
  const customerId = root?.getAttribute("data-customer-id");
  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";

  const headerEl = document.getElementById("customer-360-header");
  const spendEl = document.getElementById("c360-live-spend");
  const acctEl = document.getElementById("c360-payment-account");
  const standingBadgeEl = document.getElementById("c360-standing-badge");
  const subsEl = document.getElementById("c360-subscriptions");
  const invEl = document.getElementById("c360-invoices");
  const credEl = document.getElementById("c360-credits");
  const budgetEl = document.getElementById("c360-budgets");
  const usageEl = document.getElementById("c360-usage");

  async function toggleHold(hold) {
    const ok = await ui.confirmAction({
      title: hold ? "Place Payment Suspension Hold" : "Release Payment Hold",
      body: hold ? "Suspend customer payment standing manually?" : "Release manual payment hold for this customer?",
      confirmLabel: hold ? "Place Hold" : "Release Hold",
      danger: hold
    });
    if (!ok) return;
    try {
      const path = "/api/v1/customers/" + encodeURIComponent(customerId) + "/payment-account/" + (hold ? "hold" : "release-hold");
      await api.post(path, { reason: hold ? "Admin hold via MeterFlow Console" : "Released via MeterFlow Console" });
      ui.toast("Customer standing updated.", "success");
      load360();
    } catch (err) {
      ui.toast(err.message, "error");
    }
  }

  async function load360() {
    if (!customerId) return;
    ui.showLoading(subsEl, 3);
    try {
      const data = await api.get("/api/v1/reporting/customers/" + encodeURIComponent(customerId), null, { abortKey: "c360" });

      const activeSubs = (data.subscriptions || []).filter((s) => s.status === "ACTIVE" || s.status === "TRIALING").length;
      const standing = data.paymentAccount ? data.paymentAccount.paymentStatus : "ACTIVE";
      standingBadgeEl.innerHTML = ui.statusBadge(standing);

      headerEl.innerHTML =
        '<div class="mf-card"><div class="mf-kpi-label">Customer UUID</div><div class="mono" style="font-weight:700;word-break:break-all;">' + fmt.escapeHtml(data.customerId) + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Active Subscriptions</div><div class="mf-kpi-value num">' + fmt.escapeHtml(activeSubs) + '</div><div class="mf-kpi-meta">Total subscriptions: ' + fmt.escapeHtml((data.subscriptions || []).length) + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Recent Invoices</div><div class="mf-kpi-value num">' + fmt.escapeHtml((data.recentInvoices || []).length) + '</div><div class="mf-kpi-meta">Payment Failures: ' + fmt.escapeHtml((data.recentPaymentFailures || []).length) + '</div></div>';

      if (data.liveSpendEstimate) {
        const ls = data.liveSpendEstimate;
        spendEl.innerHTML =
          '<div class="mf-alert mf-alert-info" style="margin-bottom:12px;">' + fmt.escapeHtml(ls.estimateDisclaimer || "Non-final estimate.") + "</div>" +
          '<dl class="mf-dl">' +
          "<dt>Plan / Version</dt><dd>" + fmt.escapeHtml(ls.planName + " v" + ls.versionNumber) + "</dd>" +
          "<dt>Billing Period</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(ls.billingPeriodStart) + " → " + fmt.formatUtcDate(ls.billingPeriodEnd)) + "</dd>" +
          "<dt>Estimated Pre-Tax</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(ls.estimatedPreTaxAmount, ls.currency)) + "</dd>" +
          "<dt>Estimated Amount Due</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(ls.estimatedAmountDue, ls.currency)) + "</dd>" +
          "</dl>";
      } else {
        ui.showEmpty(spendEl, "No active spend estimate", "Customer has no active billing-period subscription for estimation.");
      }

      if (data.paymentAccount) {
        const pa = data.paymentAccount;
        let controls = "";
        if (canBilling) {
          controls = '<div style="margin-top:12px;display:flex;gap:8px;flex-wrap:wrap;">' +
            (!pa.manualSuspensionHold
              ? '<button type="button" id="c360-hold-btn" class="mf-btn mf-btn-danger mf-btn-sm">Place Manual Hold</button>'
              : '<button type="button" id="c360-release-btn" class="mf-btn mf-btn-secondary mf-btn-sm">Release Manual Hold</button>') +
            "</div>";
        }
        acctEl.innerHTML =
          '<dl class="mf-dl">' +
          "<dt>Standing</dt><dd>" + ui.statusBadge(pa.paymentStatus) + "</dd>" +
          "<dt>Active Dunning</dt><dd class=\"num\">" + fmt.escapeHtml(pa.activeDunningCount) + "</dd>" +
          "<dt>Manual Hold</dt><dd>" + (pa.manualSuspensionHold ? "YES" : "NO") + "</dd>" +
          "<dt>Last Failure</dt><dd>" + fmt.escapeHtml(fmt.formatUtc(pa.lastPaymentFailureAt)) + "</dd>" +
          "</dl>" + controls;
        document.getElementById("c360-hold-btn")?.addEventListener("click", () => toggleHold(true));
        document.getElementById("c360-release-btn")?.addEventListener("click", () => toggleHold(false));
      } else {
        ui.showEmpty(acctEl, "Default Standing (ACTIVE)", "No dunning or hold records exist for this customer.");
      }

      ui.renderTable(subsEl, [
        { label: "Subscription", render: (s) => '<a href="/admin/subscriptions/' + encodeURIComponent(s.id) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(s.id)) + "</a>" },
        { label: "Status", render: (s) => ui.statusBadge(s.status) },
        { label: "Cycle / Currency", render: (s) => fmt.escapeHtml(s.billingCycle + " · " + s.currency) },
        { label: "Seats", className: "num", render: (s) => fmt.escapeHtml(s.seatCount) },
        { label: "Current Period End", render: (s) => fmt.formatUtcDate(s.currentPeriodEnd) }
      ], data.subscriptions, "No subscriptions", "Customer has no subscriptions yet.");

      ui.renderTable(invEl, [
        { label: "Invoice", render: (i) => '<a href="/admin/invoices/' + encodeURIComponent(i.id) + '" class="mono">' + fmt.escapeHtml(i.invoiceNumber || fmt.shortId(i.id)) + "</a>" },
        { label: "Status", render: (i) => ui.statusBadge(i.status) },
        { label: "Grand Total", className: "money text-right", render: (i) => fmt.escapeHtml(fmt.formatMoney(i.grandTotalAmount, i.currency)) },
        { label: "Period End", render: (i) => fmt.formatUtcDate(i.billingPeriodEnd) }
      ], data.recentInvoices, "No invoices", "No invoices generated for this customer yet.");

      ui.renderTable(credEl, [
        { label: "Currency", render: (a) => fmt.escapeHtml(a.currency) },
        { label: "Status", render: (a) => ui.statusBadge(a.status) },
        { label: "Available Balance", className: "money text-right", render: (a) => fmt.escapeHtml(fmt.formatMoney(a.availableBalanceAmount, a.currency)) },
        { label: "Applied", className: "money text-right", render: (a) => fmt.escapeHtml(fmt.formatMoney(a.appliedTotalAmount, a.currency)) }
      ], data.creditAccounts, "No credit accounts", "No prepaid credit balances exist for this customer.");

      ui.renderTable(budgetEl, [
        { label: "Name", render: (b) => fmt.escapeHtml(b.name) },
        { label: "Scope", render: (b) => fmt.escapeHtml(b.scope) },
        { label: "Limit", className: "money text-right", render: (b) => fmt.escapeHtml(fmt.formatMoney(b.budgetAmount, b.currency)) },
        { label: "Status", render: (b) => ui.statusBadge(b.status) }
      ], data.activeBudgets, "No budgets", "Customer has no configured budgets.");

      ui.renderTable(usageEl, [
        { label: "Metric", render: (u) => fmt.escapeHtml(u.metricCode) },
        { label: "Granularity", render: (u) => fmt.escapeHtml(u.granularity) },
        { label: "Value", className: "num text-right", render: (u) => fmt.escapeHtml(fmt.formatQuantity(u.aggregatedValue, u.unit)) },
        { label: "Window", render: (u) => fmt.formatUtcDate(u.windowStart) }
      ], data.recentUsage, "No recent aggregations", "No usage aggregations recorded for this customer.");
    } catch (err) {
      if (err.aborted) return;
      ui.showError(subsEl, err, load360);
    }
  }

  load360();
});
