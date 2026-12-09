document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;
  const charts = window.MeterFlowCharts;

  const customerId = api.getContext().customerId;
  const chartBox = document.getElementById("portal-usage-chart-box");
  const tableBox = document.getElementById("portal-usage-table");

  async function loadUsage() {
    ui.showLoading(tableBox, 4);
    try {
      const data = await api.get("/api/v1/reporting/usage-series", {
        customerId,
        metricCode: document.getElementById("pu-metric").value.trim(),
        granularity: document.getElementById("pu-gran").value,
        limit: 50
      }, { abortKey: "portal-usage" });

      charts.renderBarChart(
        chartBox,
        (data || []).slice(0, 12).map((u) => u.metricCode + " " + fmt.formatUtcDate(u.windowStart).slice(5, 10)),
        (data || []).slice(0, 12).map((u) => u.aggregatedValue || 0)
      );

      ui.renderTable(tableBox, [
        { label: "Metric", render: (u) => '<span class="mono" style="font-weight:600;">' + fmt.escapeHtml(u.metricCode) + "</span>" },
        { label: "Granularity / Type", render: (u) => fmt.escapeHtml(u.granularity + " · " + u.aggregationType) },
        { label: "Window Start (UTC)", render: (u) => fmt.formatUtc(u.windowStart) },
        { label: "Aggregated Usage", className: "num text-right", render: (u) => fmt.escapeHtml(fmt.formatQuantity(u.aggregatedValue, u.unit)) },
        { label: "Events / Rev", className: "num", render: (u) => u.eventCount + " / r" + u.resultRevision }
      ], data, "No usage recorded", "No aggregated usage windows matched your filters.");
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableBox, err, loadUsage);
    }
  }

  document.getElementById("portal-usage-filter")?.addEventListener("submit", (e) => {
    e.preventDefault();
    loadUsage();
  });

  loadUsage();
});
