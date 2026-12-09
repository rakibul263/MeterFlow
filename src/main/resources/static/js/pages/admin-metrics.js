document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const tableEl = document.getElementById("metrics-table");
  const pagEl = document.getElementById("metrics-pagination");
  const statusSel = document.getElementById("metric-status-filter");

  const formCard = document.getElementById("metric-form-card");
  const form = document.getElementById("metric-form");
  const formTitle = document.getElementById("metric-form-title");
  const errBox = document.getElementById("metric-form-error");
  const editIdInput = document.getElementById("metric-edit-id");
  const codeInput = document.getElementById("m-code");
  const nameInput = document.getElementById("m-name");
  const unitInput = document.getElementById("m-unit");
  const aggSel = document.getElementById("m-agg-type");
  const propInput = document.getElementById("m-event-prop");
  const propTypeSel = document.getElementById("m-prop-type");
  const descInput = document.getElementById("m-desc");
  const filtersRows = document.getElementById("metric-filters-rows");

  let page = 0;

  function addFilterRow(f = {}) {
    const row = document.createElement("div");
    row.className = "mf-filter-bar";
    row.style.marginBottom = "8px";
    row.innerHTML =
      '<div class="mf-field"><label>Property</label><input type="text" class="mf-input mono f-prop" value="' + fmt.escapeHtml(f.propertyName || "") + '" placeholder="region"/></div>' +
      '<div class="mf-field"><label>Type</label><select class="mf-select f-type">' +
      ["STRING", "NUMBER", "BOOLEAN"].map((t) => '<option value="' + t + '"' + (f.propertyType === t ? " selected" : "") + ">" + t + "</option>").join("") +
      "</select></div>" +
      '<div class="mf-field"><label>Operator</label><select class="mf-select f-op">' +
      ["EQUALS", "NOT_EQUALS", "IN", "GREATER_THAN", "LESS_THAN", "EXISTS"].map((o) => '<option value="' + o + '"' + (f.operator === o ? " selected" : "") + ">" + o + "</option>").join("") +
      "</select></div>" +
      '<div class="mf-field"><label>Value</label><input type="text" class="mf-input mono f-val" value="' + fmt.escapeHtml(f.value !== undefined ? f.value : "") + '" placeholder="asia"/></div>' +
      '<div><button type="button" class="mf-btn mf-btn-ghost mf-btn-sm f-rm">Remove</button></div>';
    row.querySelector(".f-rm").addEventListener("click", () => row.remove());
    filtersRows.appendChild(row);
  }

  function collectFilters() {
    const rows = Array.from(filtersRows.querySelectorAll(".mf-filter-bar"));
    return rows.map((r) => {
      const propertyType = r.querySelector(".f-type").value;
      const rawVal = r.querySelector(".f-val").value.trim();
      let val = rawVal;
      if (propertyType === "NUMBER" && rawVal !== "") val = Number(rawVal);
      if (propertyType === "BOOLEAN") val = rawVal.toLowerCase() === "true";
      return {
        propertyName: r.querySelector(".f-prop").value.trim(),
        propertyType,
        operator: r.querySelector(".f-op").value,
        value: val
      };
    }).filter((f) => f.propertyName);
  }

  function openForm(metric = null) {
    errBox.innerHTML = "";
    filtersRows.innerHTML = "";
    if (metric) {
      formTitle.textContent = "Edit Metric · " + metric.code;
      editIdInput.value = metric.id;
      codeInput.value = metric.code;
      codeInput.readOnly = true;
      nameInput.value = metric.name || "";
      unitInput.value = metric.unit || "";
      aggSel.value = metric.aggregationType || "SUM";
      propInput.value = metric.eventProperty || "";
      propTypeSel.value = metric.eventPropertyType || "";
      descInput.value = metric.description || "";
      (metric.filters || []).forEach(addFilterRow);
    } else {
      formTitle.textContent = "New Billable Metric";
      editIdInput.value = "";
      codeInput.value = "";
      codeInput.readOnly = false;
      nameInput.value = "";
      unitInput.value = "";
      aggSel.value = "SUM";
      propInput.value = "";
      propTypeSel.value = "";
      descInput.value = "";
    }
    formCard.hidden = false;
  }

  async function archiveMetric(metric) {
    const ok = await ui.confirmAction({
      title: "Archive Metric " + metric.code,
      body: "Archived metrics cannot receive new events. Historical aggregations remain preserved.",
      confirmLabel: "Archive",
      danger: true
    });
    if (!ok) return;
    try {
      await api.post("/api/v1/metrics/" + encodeURIComponent(metric.id) + "/archive");
      ui.toast("Metric archived.", "success");
      loadMetrics();
    } catch (err) {
      ui.toast(err.message, "error");
    }
  }

  async function loadMetrics() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/metrics", { status: statusSel.value, page, size: 20 }, { abortKey: "metrics-list" });
      ui.renderTable(tableEl, [
        { label: "Code", render: (m) => '<span class="mono" style="font-weight:600;">' + fmt.escapeHtml(m.code) + "</span>" },
        { label: "Name", render: (m) => fmt.escapeHtml(m.name) },
        { label: "Aggregation", render: (m) => '<span class="mf-badge mf-badge-info">' + fmt.escapeHtml(m.aggregationType) + "</span>" },
        { label: "Unit / Property", render: (m) => fmt.escapeHtml(m.unit) + (m.eventProperty ? ' · <span class="mono">' + fmt.escapeHtml(m.eventProperty) + "</span>" : "") },
        { label: "Filters", className: "num", render: (m) => fmt.escapeHtml((m.filters || []).length) },
        { label: "Status", render: (m) => ui.statusBadge(m.status) },
        {
          label: "Actions",
          render: (m) => {
            if (!canBilling || m.status === "ARCHIVED") return '<span class="text-muted">—</span>';
            return '<div style="display:flex;gap:6px;">' +
              '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm m-edit" data-id="' + fmt.escapeHtml(m.id) + '">Edit</button>' +
              '<button type="button" class="mf-btn mf-btn-danger mf-btn-sm m-arch" data-id="' + fmt.escapeHtml(m.id) + '">Archive</button>' +
              "</div>";
          }
        }
      ], resp.content, "No metrics defined", "Create a billable metric such as API_REQUESTS or AI_TOKENS to begin metering.");

      const byId = new Map((resp.content || []).map((m) => [m.id, m]));
      tableEl.querySelectorAll(".m-edit").forEach((b) => {
        b.addEventListener("click", () => openForm(byId.get(b.dataset.id)));
      });
      tableEl.querySelectorAll(".m-arch").forEach((b) => {
        b.addEventListener("click", () => archiveMetric(byId.get(b.dataset.id)));
      });

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadMetrics(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadMetrics);
    }
  }

  document.getElementById("toggle-metric-form-btn")?.addEventListener("click", () => openForm(null));
  document.getElementById("cancel-metric-form-btn")?.addEventListener("click", () => { formCard.hidden = true; });
  document.getElementById("add-metric-filter-btn")?.addEventListener("click", () => addFilterRow({}));
  statusSel?.addEventListener("change", () => { page = 0; loadMetrics(); });

  form?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    const id = editIdInput.value;
    const basePayload = {
      name: nameInput.value.trim(),
      description: descInput.value.trim() || null,
      unit: unitInput.value.trim(),
      aggregationType: aggSel.value,
      eventProperty: propInput.value.trim() || null,
      eventPropertyType: propTypeSel.value || null,
      filters: collectFilters()
    };
    try {
      if (id) {
        await api.patch("/api/v1/metrics/" + encodeURIComponent(id), basePayload);
        ui.toast("Metric updated.", "success");
      } else {
        await api.post("/api/v1/metrics", { ...basePayload, code: codeInput.value.trim() });
        ui.toast("Metric created.", "success");
      }
      formCard.hidden = true;
      loadMetrics();
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  loadMetrics();
});
