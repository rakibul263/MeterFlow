document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;
  const charts = window.MeterFlowCharts;

  const summaryEl = document.getElementById("reports-summary");
  const chartEl = document.getElementById("reports-usage-chart");
  const tableEl = document.getElementById("reports-usage-table");
  const granSel = document.getElementById("rep-granularity");
  let latestSeries = [];

  async function loadReports() {
    ui.showLoading(tableEl, 4);
    try {
      const [overview, series] = await Promise.all([
        api.get("/api/v1/reporting/admin-overview"),
        api.get("/api/v1/reporting/usage-series", { granularity: granSel.value, limit: 50 })
      ]);
      latestSeries = series || [];

      summaryEl.innerHTML = '<div class="mf-dl">' +
        "<dt>Customers Tracked</dt><dd class=\"num\">" + fmt.escapeHtml(overview.totalCustomers) + "</dd>" +
        "<dt>Active Subscriptions</dt><dd class=\"num\">" + fmt.escapeHtml(overview.activeSubscriptions) + "</dd>" +
        "<dt>Finalized Invoices</dt><dd class=\"num\">" + fmt.escapeHtml(overview.finalizedInvoicesCount) + "</dd>" +
        "<dt>Generated Timestamp</dt><dd>" + fmt.escapeHtml(fmt.formatUtc(overview.generatedAt)) + "</dd>" +
        "</div>";

      charts.renderBarChart(
        chartEl,
        latestSeries.slice(0, 12).map((p) => p.metricCode + " " + fmt.formatUtcDate(p.windowStart).slice(5, 10)),
        latestSeries.slice(0, 12).map((p) => p.aggregatedValue || 0)
      );

      ui.renderTable(tableEl, [
        { label: "Metric", render: (p) => '<span class="mono">' + fmt.escapeHtml(p.metricCode) + "</span>" },
        { label: "Type / Granularity", render: (p) => fmt.escapeHtml(p.aggregationType + " · " + p.granularity) },
        { label: "Window Start (UTC)", render: (p) => fmt.formatUtc(p.windowStart) },
        { label: "Aggregated Value", className: "num text-right", render: (p) => fmt.escapeHtml(fmt.formatQuantity(p.aggregatedValue, p.unit)) },
        { label: "Events / Rev", className: "num", render: (p) => p.eventCount + " / r" + p.resultRevision }
      ], latestSeries, "No usage data points", "No usage aggregations recorded for the selected granularity.");
    } catch (err) {
      ui.showError(summaryEl, err, loadReports);
    }
  }

  document.getElementById("rep-export-csv-btn")?.addEventListener("click", () => {
    const header = ["metricCode,metricName,unit,aggregationType,granularity,windowStart,windowEnd,aggregatedValue,eventCount,resultRevision"];
    const lines = latestSeries.map((r) =>
      [r.metricCode, r.metricName, r.unit, r.aggregationType, r.granularity, r.windowStart, r.windowEnd, r.aggregatedValue, r.eventCount, r.resultRevision]
        .map((v) => '"' + String(v ?? "").replace(/"/g, '""') + '"').join(",")
    );
    const blob = new Blob([header.concat(lines).join("\n")], { type: "text/csv;charset=utf-8;" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "meterflow-usage-report.csv";
    a.click();
    URL.revokeObjectURL(url);
  });

  granSel?.addEventListener("change", loadReports);
  loadReports();
});
