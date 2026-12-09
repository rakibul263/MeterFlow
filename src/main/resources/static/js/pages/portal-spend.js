document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;
  const charts = window.MeterFlowCharts;

  const customerId = api.getContext().customerId;
  const disclaimerEl = document.getElementById("spend-disclaimer-banner");
  const kpisEl = document.getElementById("spend-kpis");
  const compEl = document.getElementById("spend-components-dl");
  const freshEl = document.getElementById("spend-freshness");
  const chartEl = document.getElementById("spend-breakdown-chart");
  const tableEl = document.getElementById("spend-metrics-table");
  const histEl = document.getElementById("spend-history-table");

  async function loadSpend() {
    ui.showLoading(tableEl, 4);
    try {
      const [current, breakdown, history] = await Promise.all([
        api.get("/api/v1/customer/spend/current", { customerId }, { abortKey: "spend-cur" }),
        api.get("/api/v1/customer/spend/breakdown", { customerId }, { abortKey: "spend-bd" }),
        api.get("/api/v1/customer/spend/history", { customerId, size: 12 }, { abortKey: "spend-hist" })
      ]);

      if (current.estimateDisclaimer) {
        disclaimerEl.innerHTML = "<strong>Non-Final Live Estimate:</strong> " + fmt.escapeHtml(current.estimateDisclaimer);
      }

      freshEl.textContent = "Updated " + fmt.formatUtc(current.lastUpdatedAt) + " (" + (current.freshnessStatus || "FRESH") + ")";

      kpisEl.innerHTML =
        '<div class="mf-card"><div class="mf-kpi-label">Estimated Pre-Tax</div><div class="mf-kpi-value money">' + fmt.escapeHtml(fmt.formatMoney(current.estimatedPreTaxAmount, current.currency)) + '</div><div class="mf-kpi-meta">Non-final estimate</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Estimated Tax</div><div class="mf-kpi-value money">' + fmt.escapeHtml(current.taxDetermined ? fmt.formatMoney(current.estimatedTaxAmount, current.currency) : "Pending Final Invoice") + '</div><div class="mf-kpi-meta">' + fmt.escapeHtml(current.taxDeterminationNote || "Estimated") + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Eligible Credits Offset</div><div class="mf-kpi-value money">' + fmt.escapeHtml(fmt.formatMoney(current.estimatedCreditOffset, current.currency)) + '</div><div class="mf-kpi-meta">Available: ' + fmt.escapeHtml(fmt.formatMoney(current.eligibleCreditBalance, current.currency)) + '</div></div>' +
        '<div class="mf-card"><div class="mf-kpi-label">Estimated Amount Due</div><div class="mf-kpi-value money">' + fmt.escapeHtml(fmt.formatMoney(current.estimatedAmountDue, current.currency)) + '</div><div class="mf-kpi-meta">Budget Used: ' + fmt.escapeHtml(fmt.formatPercent(current.budgetConsumptionPercentage)) + '</div></div>';

      compEl.innerHTML = '<div class="mf-dl">' +
        "<dt>Plan Version</dt><dd>" + fmt.escapeHtml(current.planName + " (" + current.planCode + " v" + current.versionNumber + ")") + "</dd>" +
        "<dt>Billing Period (UTC)</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(current.billingPeriodStart) + " → " + fmt.formatUtcDate(current.billingPeriodEnd)) + "</dd>" +
        "<dt>Recurring Charges</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(current.estimatedRecurringCharges, current.currency)) + "</dd>" +
        "<dt>Usage Charges</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(current.estimatedUsageCharges, current.currency)) + "</dd>" +
        "<dt>Package Charges</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(current.estimatedPackageCharges, current.currency)) + "</dd>" +
        "<dt>Min Commitment Impact</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(current.estimatedMinimumCommitmentImpact, current.currency)) + "</dd>" +
        "</div>";

      const items = (breakdown && breakdown.metrics) || current.metricBreakdown || [];
      charts.renderBarChart(
        chartEl,
        items.map((m) => m.metricCode),
        items.map((m) => m.estimatedCharge || 0),
        current.currency
      );

      ui.renderTable(tableEl, [
        { label: "Metric", render: (m) => '<span class="mono" style="font-weight:600;">' + fmt.escapeHtml(m.metricCode) + "</span>" },
        { label: "Charge Type", render: (m) => fmt.escapeHtml(m.chargeType) },
        { label: "Usage", className: "num text-right", render: (m) => fmt.escapeHtml(fmt.formatQuantity(m.usageQuantity, m.unit)) },
        { label: "Free Allowance", className: "num text-right", render: (m) => fmt.escapeHtml(fmt.formatQuantity(m.freeAllowanceDeducted, m.unit)) },
        { label: "Billable Qty", className: "num text-right", render: (m) => fmt.escapeHtml(fmt.formatQuantity(m.billableQuantity, m.unit)) },
        { label: "Est. Charge", className: "money text-right", render: (m) => '<strong>' + fmt.escapeHtml(fmt.formatMoney(m.estimatedCharge, m.currency)) + "</strong>" }
      ], items, "No metered metric components", "Your active plan has no metered components or no usage recorded yet.");

      ui.renderTable(histEl, [
        { label: "Period", render: (h) => fmt.formatUtcDate(h.billingPeriodStart) + " → " + fmt.formatUtcDate(h.billingPeriodEnd) },
        { label: "Source", render: (h) => ui.statusBadge(h.sourceRecordType) },
        { label: "Pre-Tax", className: "money text-right", render: (h) => fmt.escapeHtml(fmt.formatMoney(h.preTaxAmount, h.currency)) },
        { label: "Amount Due", className: "money text-right", render: (h) => fmt.escapeHtml(fmt.formatMoney(h.amountDue, h.currency)) }
      ], history.content, "No historical spend periods", "Closed periods appear here.");
    } catch (err) {
      if (err.aborted) return;
      ui.showError(kpisEl, err, loadSpend);
    }
  }

  document.getElementById("spend-refresh-btn")?.addEventListener("click", async () => {
    try {
      await api.post("/api/v1/customer/spend/refresh", { customerId });
      ui.toast("Live spend estimate recalculated.", "success");
      loadSpend();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  // Periodic background refresh aligned to <= 60s SLA when tab is visible
  setInterval(() => {
    if (!document.hidden) loadSpend();
  }, 55000);

  loadSpend();
});
