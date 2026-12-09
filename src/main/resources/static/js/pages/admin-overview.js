document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;
  const charts = window.MeterFlowCharts;

  const kpiWrap = document.getElementById("overview-kpis");
  const currencyPanel = document.getElementById("overview-currency-panel");
  const usageChart = document.getElementById("overview-usage-chart");
  const billingRunsEl = document.getElementById("overview-billing-runs");
  const failuresEl = document.getElementById("overview-payment-failures");
  const alertsEl = document.getElementById("overview-threshold-alerts");
  const genAtEl = document.getElementById("overview-generated-at");

  function renderCurrencyMap(title, mapObj) {
    const entries = Object.entries(mapObj || {});
    if (entries.length === 0) {
      return "<div><span class=\"text-muted\">" + fmt.escapeHtml(title) + "</span>: —</div>";
    }
    return "<div><div class=\"text-muted\" style=\"font-size:12px;\">" + fmt.escapeHtml(title) + "</div>" +
      entries.map(([curr, amt]) => "<div class=\"money\" style=\"font-weight:700;font-size:16px;\">" + fmt.escapeHtml(fmt.formatMoney(amt, curr)) + "</div>").join("") +
      "</div>";
  }

  async function loadOverview() {
    ui.showLoading(billingRunsEl, 3);
    ui.showLoading(failuresEl, 3);
    ui.showLoading(alertsEl, 3);

    try {
      const [overview, series] = await Promise.all([
        api.get("/api/v1/reporting/admin-overview", null, { abortKey: "admin-overview" }),
        api.get("/api/v1/reporting/usage-series", { limit: 10 }, { abortKey: "admin-usage-series" }).catch(() => [])
      ]);

      genAtEl.textContent = "Updated " + fmt.formatUtc(overview.generatedAt);

      kpiWrap.innerHTML =
        '<div class="mf-card"><div class="mf-kpi-label">Customers Tracked</div><div class="mf-kpi-value num">' + fmt.escapeHtml(overview.totalCustomers) + '</div><div class="mf-kpi-meta">Past Due: ' + fmt.escapeHtml(overview.pastDueAccountsCount) + ' · Suspended: ' + fmt.escapeHtml(overview.suspendedAccountsCount) + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Active Subscriptions</div><div class="mf-kpi-value num">' + fmt.escapeHtml(overview.activeSubscriptions) + '</div><div class="mf-kpi-meta">Trial: ' + fmt.escapeHtml(overview.trialingSubscriptions) + ' · Paused: ' + fmt.escapeHtml(overview.pausedSubscriptions) + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Invoices (Final / Draft)</div><div class="mf-kpi-value num">' + fmt.escapeHtml(overview.finalizedInvoicesCount) + ' / ' + fmt.escapeHtml(overview.draftInvoicesCount) + '</div><div class="mf-kpi-meta">Payments Succeeded: ' + fmt.escapeHtml(overview.succeededPaymentsCount) + ' · Review: ' + fmt.escapeHtml(overview.requiresReviewPaymentsCount) + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Webhook Health</div><div class="mf-kpi-value num">' + fmt.escapeHtml(overview.activeWebhookEndpointsCount) + ' Active</div><div class="mf-kpi-meta">Pending: ' + fmt.escapeHtml(overview.pendingWebhookDeliveriesCount) + ' · Failed: ' + fmt.escapeHtml(overview.failedWebhookDeliveriesCount) + '</div></div>';

      currencyPanel.innerHTML = '<div class="mf-dl">' +
        renderCurrencyMap("Finalized Invoiced Total", overview.finalizedInvoicedAmountByCurrency) +
        renderCurrencyMap("Outstanding Receivable Balance", overview.outstandingInvoiceAmountByCurrency) +
        renderCurrencyMap("Available Prepaid Credits", overview.availableCreditBalanceByCurrency) +
        "<div><div class=\"text-muted\" style=\"font-size:12px;\">Failed Payments</div><div class=\"num\" style=\"font-weight:700;font-size:16px;\">" + fmt.escapeHtml(overview.failedPaymentsCount) + "</div></div>" +
        "</div>";

      charts.renderBarChart(
        usageChart,
        (series || []).map((pt) => pt.metricCode + " (" + fmt.formatUtcDate(pt.windowStart).slice(5, 10) + ")"),
        (series || []).map((pt) => pt.aggregatedValue || 0),
        ""
      );

      ui.renderTable(billingRunsEl, [
        { label: "Run", render: (r) => '<span class="mono">' + fmt.escapeHtml(fmt.shortId(r.id)) + "</span>" },
        { label: "Status", render: (r) => ui.statusBadge(r.status) },
        { label: "Eligible / Succeeded / Failed", className: "num", render: (r) => r.totalEligible + " / " + r.succeededCount + " / " + r.failedCount },
        { label: "Started", render: (r) => fmt.formatUtc(r.startedAt) }
      ], overview.recentBillingRuns, "No billing runs yet", "Trigger a billing run to generate draft or finalized invoices.");

      ui.renderTable(failuresEl, [
        { label: "Invoice", render: (f) => '<a href="/admin/invoices/' + encodeURIComponent(f.invoiceId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(f.invoiceId)) + "</a>" },
        { label: "Amount", className: "money text-right", render: (f) => fmt.escapeHtml(fmt.formatMoney(f.amount, f.currency)) },
        { label: "Reason", render: (f) => fmt.escapeHtml(f.failureReason || f.failureCode || "Failed") },
        { label: "Time", render: (f) => fmt.formatUtc(f.createdAt) }
      ], overview.recentPaymentFailures, "No payment failures", "No recent failed payment attempts in this organization.");

      ui.renderTable(alertsEl, [
        { label: "Customer", render: (a) => '<a href="/admin/customers/' + encodeURIComponent(a.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(a.customerId)) + "</a>" },
        { label: "Threshold", className: "num", render: (a) => ui.statusBadge(a.thresholdPercent + "%") },
        { label: "Consumed / Limit", className: "money text-right", render: (a) => fmt.escapeHtml(fmt.formatMoney(a.consumedAmount, a.currency)) + " / " + fmt.escapeHtml(fmt.formatMoney(a.budgetAmount, a.currency)) },
        { label: "Triggered", render: (a) => fmt.formatUtc(a.triggeredAt) }
      ], overview.recentThresholdAlerts, "No threshold alerts", "Configured budgets have not crossed 50%, 80%, or 100% yet.");
    } catch (err) {
      if (err.aborted) return;
      ui.showError(kpiWrap, err, loadOverview);
      ui.showError(billingRunsEl, err, loadOverview);
      ui.showError(failuresEl, err, loadOverview);
      ui.showError(alertsEl, err, loadOverview);
    }
  }

  document.getElementById("admin-overview-refresh")?.addEventListener("click", loadOverview);
  loadOverview();
});
