document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;
  const charts = window.MeterFlowCharts;

  const customerId = api.getContext().customerId;
  const bannerEl = document.getElementById("portal-standing-banner");
  const spendEl = document.getElementById("portal-spend-summary");
  const subsEl = document.getElementById("portal-subs-table");
  const budgetsEl = document.getElementById("portal-budgets-summary");
  const invEl = document.getElementById("portal-invoices-table");
  const chartEl = document.getElementById("portal-usage-chart");

  async function loadPortalOverview() {
    ui.showLoading(subsEl, 3);
    ui.showLoading(invEl, 3);
    try {
      const ov = await api.get("/api/v1/reporting/customer-overview", { customerId }, { abortKey: "portal-overview" });

      if (ov.paymentAccount && (ov.paymentAccount.paymentStatus === "PAST_DUE" || ov.paymentAccount.paymentStatus === "SUSPENDED")) {
        bannerEl.innerHTML = '<div class="mf-alert mf-alert-danger mf-section" role="alert"><strong>Account Standing: ' +
          fmt.escapeHtml(ov.paymentAccount.paymentStatus) + "</strong> — Unpaid invoices require attention in <a href=\"/portal/payments\">Payments</a>.</div>";
      } else {
        bannerEl.innerHTML = "";
      }

      if (ov.liveSpendEstimate) {
        const ls = ov.liveSpendEstimate;
        spendEl.innerHTML =
          '<div class="mf-alert mf-alert-info" style="margin-bottom:12px;">' + fmt.escapeHtml(ls.estimateDisclaimer || "Estimated non-final usage charges for current period.") + "</div>" +
          '<dl class="mf-dl">' +
          "<dt>Plan / Billing Period</dt><dd>" + fmt.escapeHtml(ls.planName + " v" + ls.versionNumber + " · " + fmt.formatUtcDate(ls.billingPeriodStart) + " → " + fmt.formatUtcDate(ls.billingPeriodEnd)) + "</dd>" +
          "<dt>Pre-Tax Estimate</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(ls.estimatedPreTaxAmount, ls.currency)) + "</dd>" +
          "<dt>Eligible Prepaid Credits</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(ls.eligibleCreditBalance, ls.currency)) + "</dd>" +
          "<dt>Estimated Amount Due</dt><dd class=\"money\" style=\"font-size:16px;\">" + fmt.escapeHtml(fmt.formatMoney(ls.estimatedAmountDue, ls.currency)) + "</dd>" +
          "</dl>";
      } else {
        ui.showEmpty(spendEl, "No active billing estimate", "No active subscription period is currently generating live spend estimates.");
      }

      ui.renderTable(subsEl, [
        { label: "Status", render: (s) => ui.statusBadge(s.status) },
        { label: "Cycle / Currency", render: (s) => fmt.escapeHtml(s.billingCycle + " · " + s.currency) },
        { label: "Seats", className: "num", render: (s) => fmt.escapeHtml(s.seatCount) },
        { label: "Next Renewal", render: (s) => fmt.formatUtcDate(s.nextRenewalAt || s.currentPeriodEnd) }
      ], ov.activeSubscriptions, "No active subscriptions", "Contact your administrator to provision a subscription.");

      const budgets = (ov.liveSpendEstimate && ov.liveSpendEstimate.budgets) || [];
      if (budgets.length === 0) {
        ui.showEmpty(budgetsEl, "No budgets configured", "Set budget guardrails on the Budgets page to track 50% / 80% / 100% alerts.");
      } else {
        budgetsEl.innerHTML = budgets.map((b) => {
          const pct = Math.min(100, Math.max(0, Number(b.consumptionPercentage) || 0));
          const fillCls = pct >= 100 ? "is-danger" : pct >= 80 ? "is-warning" : "";
          return '<div style="margin-bottom:12px;">' +
            '<div style="display:flex;justify-content:space-between;font-size:13px;margin-bottom:4px;"><strong>' + fmt.escapeHtml(b.budgetName) + '</strong><span class="money">' + fmt.escapeHtml(fmt.formatMoney(b.budgetConsumed, b.currency)) + " / " + fmt.escapeHtml(fmt.formatMoney(b.budgetLimit, b.currency)) + " (" + fmt.escapeHtml(fmt.formatPercent(b.consumptionPercentage)) + ")</span></div>" +
            '<div class="mf-progress-track"><div class="mf-progress-fill ' + fillCls + '" style="width:' + pct + '%"></div></div></div>';
        }).join("");
      }

      ui.renderTable(invEl, [
        { label: "Invoice #", render: (i) => '<a href="/portal/invoices/' + encodeURIComponent(i.id) + '" class="mono">' + fmt.escapeHtml(i.invoiceNumber || fmt.shortId(i.id)) + "</a>" },
        { label: "Status", render: (i) => ui.statusBadge(i.status) },
        { label: "Grand Total", className: "money text-right", render: (i) => fmt.escapeHtml(fmt.formatMoney(i.grandTotalAmount, i.currency)) },
        { label: "Due Date", render: (i) => fmt.formatUtcDate(i.dueDate) }
      ], ov.recentInvoices, "No invoices yet", "Invoices generated after billing periods close appear here.");

      charts.renderBarChart(
        chartEl,
        (ov.recentUsage || []).slice(0, 8).map((u) => u.metricCode + " " + fmt.formatUtcDate(u.windowStart).slice(5, 10)),
        (ov.recentUsage || []).slice(0, 8).map((u) => u.aggregatedValue || 0)
      );
    } catch (err) {
      if (err.aborted) return;
      ui.showError(spendEl, err, loadPortalOverview);
    }
  }

  loadPortalOverview();
});
