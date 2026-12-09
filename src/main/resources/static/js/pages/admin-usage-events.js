document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const tableEl = document.getElementById("usage-events-table");
  const pagEl = document.getElementById("usage-events-pagination");
  const custFilter = document.getElementById("evt-cust-filter");
  const batchForm = document.getElementById("batch-ingest-form");
  const batchErr = document.getElementById("batch-ingest-error");
  const batchOut = document.getElementById("batch-ingest-result");
  let page = 0;

  async function loadEvents() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/usage/events", {
        customerId: custFilter.value.trim(),
        page,
        size: 20
      }, { abortKey: "usage-events" });

      ui.renderTable(tableEl, [
        { label: "Metric", render: (e) => '<span class="mono" style="font-weight:600;">' + fmt.escapeHtml(e.metricCodeSnapshot) + "</span>" },
        { label: "Customer", render: (e) => '<a href="/admin/customers/' + encodeURIComponent(e.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(e.customerId)) + "</a>" },
        { label: "Quantity", className: "num text-right", render: (e) => fmt.escapeHtml(fmt.formatQuantity(e.quantity)) },
        { label: "Event Timestamp", render: (e) => fmt.formatUtc(e.eventTimestamp) },
        { label: "Arrival", render: (e) => ui.statusBadge(e.lateArrivalStatus) },
        { label: "Processing", render: (e) => ui.statusBadge(e.processingStatus) },
        { label: "Idempotency Key", render: (e) => '<span class="mono">' + fmt.escapeHtml(e.idempotencyKey) + "</span>" },
        {
          label: "Properties",
          render: (e) => '<button type="button" class="mf-btn mf-btn-ghost mf-btn-sm evt-props-btn" data-idx="' + fmt.escapeHtml(e.id) + '">Inspect</button>'
        }
      ], resp.content, "No usage events recorded", "Ingest batch usage events via API or the controlled form above.");

      const mapById = new Map((resp.content || []).map((e) => [e.id, e]));
      tableEl.querySelectorAll(".evt-props-btn").forEach((b) => {
        b.addEventListener("click", () => {
          const item = mapById.get(b.dataset.idx);
          ui.showDetailModal("Usage Event Payload · " + item.metricCodeSnapshot,
            '<pre class="mono" style="margin:0;white-space:pre-wrap;">' + fmt.escapeHtml(JSON.stringify(item, null, 2)) + "</pre>");
        });
      });

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadEvents(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadEvents);
    }
  }

  document.getElementById("events-filter-form")?.addEventListener("submit", (e) => {
    e.preventDefault();
    page = 0;
    loadEvents();
  });

  document.getElementById("evt-reset-btn")?.addEventListener("click", () => {
    custFilter.value = "";
    page = 0;
    loadEvents();
  });

  batchForm?.addEventListener("submit", async (e) => {
    e.preventDefault();
    batchErr.innerHTML = "";
    batchOut.innerHTML = "";
    let propsObj = {};
    const rawProps = document.getElementById("ing-props").value.trim();
    if (rawProps) {
      try {
        propsObj = JSON.parse(rawProps);
      } catch (parseErr) {
        batchErr.innerHTML = ui.formatApiErrorHtml({ title: "Invalid Properties JSON", message: parseErr.message });
        return;
      }
    }
    const payload = {
      events: [{
        customerId: document.getElementById("ing-cust-id").value.trim(),
        metricCode: document.getElementById("ing-metric-code").value.trim(),
        quantity: document.getElementById("ing-qty").value.trim(),
        timestamp: new Date().toISOString(),
        idempotencyKey: document.getElementById("ing-idemp").value.trim(),
        properties: propsObj
      }]
    };
    try {
      const res = await api.post("/api/v1/usage-events/batch", payload);
      batchOut.innerHTML = '<div class="mf-alert mf-alert-success">Batch ' + fmt.escapeHtml(res.status) +
        ' · Accepted: ' + fmt.escapeHtml(res.accepted) +
        ', Duplicates: ' + fmt.escapeHtml(res.duplicates) +
        ', Rejected: ' + fmt.escapeHtml(res.rejected) + "</div>";
      ui.toast("Batch ingestion request processed.", "success");
      loadEvents();
    } catch (err) {
      batchErr.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  loadEvents();
});
