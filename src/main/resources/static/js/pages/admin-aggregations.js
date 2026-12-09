document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const tableEl = document.getElementById("aggregations-table");
  const pagEl = document.getElementById("aggregations-pagination");
  const custInput = document.getElementById("agg-cust-filter");
  const granSel = document.getElementById("agg-granularity-filter");
  const metricSel = document.getElementById("rec-metric-id");
  const recomputeForm = document.getElementById("recompute-form");
  const recomputeErr = document.getElementById("recompute-error");
  const recomputeOut = document.getElementById("recompute-result");
  let page = 0;

  async function populateMetricsSelect() {
    if (!metricSel) return;
    try {
      const mResp = await api.get("/api/v1/metrics", { size: 100 });
      metricSel.innerHTML = (mResp.content || [])
        .map((m) => '<option value="' + fmt.escapeHtml(m.id) + '">' + fmt.escapeHtml(m.code + " · " + m.name) + "</option>")
        .join("");
    } catch (ignored) {
    }
  }

  async function inspectTrace(aggId) {
    try {
      const trace = await api.get("/api/v1/usage/aggregations/" + encodeURIComponent(aggId) + "/trace", { page: 0, size: 20 });
      const revHtml = (trace.revisionHistory || []).length === 0
        ? '<p class="text-muted">Single initial revision (no late-arrival corrections).</p>'
        : '<ul>' + trace.revisionHistory.map((r) => "<li>Rev " + fmt.escapeHtml(r.revisionNumber) + ": " + fmt.escapeHtml(r.previousValue) + " → " + fmt.escapeHtml(r.newValue) + " (" + fmt.escapeHtml(fmt.formatUtc(r.revisedAt)) + ")</li>").join("") + "</ul>";

      const srcRows = (trace.sourceEvents && trace.sourceEvents.content) || [];
      const srcHtml = srcRows.length === 0
        ? '<p class="text-muted">No source events attached.</p>'
        : '<div class="mf-table-wrap"><table class="mf-table"><thead><tr><th>Event ID</th><th>Qty</th><th>Status</th><th>Timestamp</th></tr></thead><tbody>' +
          srcRows.map((s) => "<tr><td class=\"mono\">" + fmt.escapeHtml(fmt.shortId(s.eventId)) + '</td><td class="num">' + fmt.escapeHtml(s.quantity) + "</td><td>" + fmt.escapeHtml(s.contributionStatus) + "</td><td>" + fmt.escapeHtml(fmt.formatUtc(s.eventTimestamp)) + "</td></tr>").join("") +
          "</tbody></table></div>";

      ui.showDetailModal("Aggregation Trace · " + trace.metricCode,
        '<dl class="mf-dl" style="margin-bottom:14px;">' +
        "<dt>Aggregated Value</dt><dd class=\"num\">" + fmt.escapeHtml(fmt.formatQuantity(trace.aggregatedValue, trace.unit)) + "</dd>" +
        "<dt>Revision / Events</dt><dd class=\"num\">v" + fmt.escapeHtml(trace.resultRevision) + " · " + fmt.escapeHtml(trace.eventCount) + " events</dd>" +
        "<dt>Window</dt><dd>" + fmt.escapeHtml(fmt.formatUtc(trace.windowStart) + " → " + fmt.formatUtc(trace.windowEnd)) + "</dd>" +
        "<dt>Aggregation Type</dt><dd>" + fmt.escapeHtml(trace.aggregationType) + "</dd>" +
        "</dl>" +
        "<h4>Revision History</h4>" + revHtml +
        '<h4 style="margin-top:14px;">Contributing Source Events (Page 1)</h4>' + srcHtml);
    } catch (err) {
      ui.toast(err.message, "error");
    }
  }

  async function loadAggregations() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/usage/aggregations", {
        customerId: custInput.value.trim(),
        granularity: granSel.value,
        page,
        size: 20
      }, { abortKey: "agg-list" });

      ui.renderTable(tableEl, [
        { label: "Metric", render: (a) => '<span class="mono" style="font-weight:600;">' + fmt.escapeHtml(a.metricCode) + "</span>" },
        { label: "Customer", render: (a) => '<a href="/admin/customers/' + encodeURIComponent(a.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(a.customerId)) + "</a>" },
        { label: "Type / Granularity", render: (a) => fmt.escapeHtml(a.aggregationType + " · " + a.granularity) },
        { label: "Window Start (UTC)", render: (a) => fmt.formatUtc(a.windowStart) },
        { label: "Value", className: "num text-right", render: (a) => fmt.escapeHtml(a.aggregatedValue !== null ? a.aggregatedValue : (a.latestValueText || "0")) },
        { label: "Events / Rev", className: "num", render: (a) => a.eventCount + " / r" + a.resultRevision },
        { label: "Trace", render: (a) => '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm agg-trace-btn" data-id="' + fmt.escapeHtml(a.id) + '">Trace</button>' }
      ], resp.content, "No aggregation results found", "No usage aggregations matched the current window filters.");

      tableEl.querySelectorAll(".agg-trace-btn").forEach((b) => {
        b.addEventListener("click", () => inspectTrace(b.dataset.id));
      });
      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadAggregations(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadAggregations);
    }
  }

  recomputeForm?.addEventListener("submit", async (e) => {
    e.preventDefault();
    recomputeErr.innerHTML = "";
    recomputeOut.innerHTML = "";
    try {
      const run = await api.post("/api/v1/usage/aggregations/recompute", {
        customerId: document.getElementById("rec-cust-id").value.trim(),
        metricId: metricSel.value,
        granularity: document.getElementById("rec-granularity").value,
        windowStart: document.getElementById("rec-start").value.trim(),
        windowEnd: document.getElementById("rec-end").value.trim(),
        reconcileOnly: document.getElementById("rec-only").checked,
        applyCorrectionsOnMismatch: !document.getElementById("rec-only").checked
      });
      recomputeOut.innerHTML = '<div class="mf-alert mf-alert-info">Run <span class="mono">' + fmt.escapeHtml(run.id) + "</span> · " +
        fmt.escapeHtml(run.status) + " · Processed: " + fmt.escapeHtml(run.eventsProcessed) +
        ", Mismatches: " + fmt.escapeHtml(run.mismatchCount) + "</div>";
      loadAggregations();
    } catch (err) {
      recomputeErr.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  document.getElementById("agg-filter-form")?.addEventListener("submit", (e) => {
    e.preventDefault();
    page = 0;
    loadAggregations();
  });

  populateMetricsSelect();
  loadAggregations();
});
