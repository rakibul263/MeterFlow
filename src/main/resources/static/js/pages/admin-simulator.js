document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const verSelect = document.getElementById("sim-alt-ver");
  const listEl = document.getElementById("sim-list-table");
  const pagEl = document.getElementById("sim-list-pagination");
  const detailEl = document.getElementById("sim-detail-box");
  const errBox = document.getElementById("sim-form-err");
  let page = 0;

  async function populatePublishedVersions() {
    if (!verSelect) return;
    try {
      const plansResp = await api.get("/api/v1/pricing-plans", { size: 50 });
      const opts = [];
      for (const p of (plansResp.content || [])) {
        const vers = await api.get("/api/v1/pricing-plans/" + encodeURIComponent(p.id) + "/versions", { status: "PUBLISHED", size: 20 });
        (vers.content || []).forEach((v) => {
          opts.push('<option value="' + fmt.escapeHtml(v.id) + '">' + fmt.escapeHtml(p.code + " v" + v.versionNumber + " (" + v.currency + " / " + v.billingCycle + ")") + "</option>");
        });
      }
      verSelect.innerHTML = opts.join("") || '<option value="">No PUBLISHED plan versions available</option>';
    } catch (ignored) {
    }
  }

  function renderSimulationDetail(s) {
    const diffClass = Number(s.differenceAmount) > 0 ? "text-danger" : Number(s.differenceAmount) < 0 ? "text-success" : "";
    const driftBanner = s.revisionDriftDetected
      ? '<div class="mf-alert mf-alert-warning" style="margin-bottom:10px;">Aggregation revision drift detected since the original invoice was computed (e.g., late-arriving event adjustment).</div>'
      : "";

    detailEl.innerHTML = driftBanner +
      '<dl class="mf-dl" style="margin-bottom:14px;">' +
      "<dt>Original Comparable</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(s.originalComparableSubtotal, s.currency)) + "</dd>" +
      "<dt>Simulated Comparable</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(s.simulatedComparableSubtotal, s.currency)) + "</dd>" +
      "<dt>Charge Delta</dt><dd class=\"money " + diffClass + "\">" + fmt.escapeHtml(fmt.formatMoney(s.differenceAmount, s.currency)) + " (" + fmt.escapeHtml(fmt.formatPercent(s.differencePercentage)) + ")</dd>" +
      "<dt>Comparison Basis</dt><dd>" + fmt.escapeHtml(s.comparisonBasis) + "</dd>" +
      "</dl>" +
      (canBilling ? '<div style="margin-bottom:12px;"><button type="button" id="sim-rerun-btn" class="mf-btn mf-btn-secondary mf-btn-sm">Re-run Simulation</button></div>' : "") +
      '<div id="sim-lines-wrap"></div>';

    document.getElementById("sim-rerun-btn")?.addEventListener("click", async () => {
      try {
        const rerun = await api.post("/api/v1/admin/pricing-simulations/" + encodeURIComponent(s.id) + "/rerun");
        ui.toast("Re-executed into new simulation record.", "success");
        loadSimulations();
        renderSimulationDetail(rerun);
      } catch (e) { ui.toast(e.message, "error"); }
    });

    ui.renderTable(document.getElementById("sim-lines-wrap"), [
      { label: "Metric", render: (l) => fmt.escapeHtml(l.metricCode || l.originalComponentName || l.alternativeComponentName || "—") },
      { label: "Orig Amount", className: "money text-right", render: (l) => fmt.escapeHtml(fmt.formatMoney(l.originalAmount, l.currency)) },
      { label: "Sim Amount", className: "money text-right", render: (l) => fmt.escapeHtml(fmt.formatMoney(l.alternativeAmount, l.currency)) },
      { label: "Delta", className: "money text-right", render: (l) => fmt.escapeHtml(fmt.formatMoney(l.differenceAmount, l.currency)) },
      { label: "Pricing Rule Reason", render: (l) => fmt.escapeHtml(l.explanationReason || "—") }
    ], s.lines, "No comparison lines", "No pricing lines generated.");
  }

  async function loadSimulations() {
    ui.showLoading(listEl, 4);
    try {
      const resp = await api.get("/api/v1/admin/pricing-simulations", { page, size: 15 }, { abortKey: "sim-list" });
      ui.renderTable(listEl, [
        { label: "Status", render: (s) => ui.statusBadge(s.status) },
        { label: "Delta", className: "money text-right", render: (s) => fmt.escapeHtml(fmt.formatMoney(s.differenceAmount, s.currency)) + " (" + fmt.escapeHtml(fmt.formatPercent(s.differencePercentage)) + ")" },
        { label: "Created", render: (s) => fmt.formatUtc(s.createdAt) },
        { label: "Inspect", render: (s) => '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm sim-pick" data-id="' + fmt.escapeHtml(s.id) + '">Compare</button>' }
      ], resp.content, "No simulations yet", "Run a what-if comparison against an alternative pricing plan version.");

      const mapById = new Map((resp.content || []).map((s) => [s.id, s]));
      listEl.querySelectorAll(".sim-pick").forEach((b) => b.addEventListener("click", () => renderSimulationDetail(mapById.get(b.dataset.id))));
      if (resp.content && resp.content.length > 0) renderSimulationDetail(resp.content[0]);
      else ui.showEmpty(detailEl, "No simulation selected", "Select or create a simulation to review rule explainability.");

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadSimulations(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(listEl, err, loadSimulations);
    }
  }

  document.getElementById("sim-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    const invId = document.getElementById("sim-inv-id").value.trim();
    const custId = document.getElementById("sim-cust-id").value.trim();
    try {
      const sim = await api.post("/api/v1/admin/pricing-simulations", {
        originalInvoiceId: invId || null,
        customerId: custId || null,
        alternativePricingPlanVersionId: verSelect.value,
        includeTaxComparison: true,
        notes: document.getElementById("sim-notes").value.trim() || null
      });
      ui.toast("Pricing simulation completed.", "success");
      loadSimulations();
      renderSimulationDetail(sim);
    } catch (err) { errBox.innerHTML = ui.formatApiErrorHtml(err); }
  });

  populatePublishedVersions();
  loadSimulations();
});
