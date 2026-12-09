document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const root = document.getElementById("page-content");
  const planId = root?.getAttribute("data-plan-id");
  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";

  const summaryEl = document.getElementById("plan-summary-card");
  const versionsEl = document.getElementById("plan-versions-table");
  const detailEl = document.getElementById("version-detail-box");
  const actionsEl = document.getElementById("version-lifecycle-actions");
  const compWrap = document.getElementById("dv-components-wrap");
  const draftForm = document.getElementById("draft-version-form");
  const draftVerIdInput = document.getElementById("draft-version-id");
  const errBox = document.getElementById("draft-builder-error");

  let planData = null;
  let metricsList = [];

  function addComponentRow(c = {}) {
    if (!compWrap) return;
    const row = document.createElement("div");
    row.className = "mf-card";
    row.style.marginBottom = "10px";
    const metricOpts = '<option value="">None (Flat / Seat)</option>' +
      metricsList.map((m) => '<option value="' + fmt.escapeHtml(m.code) + '"' + (c.metricCode === m.code ? " selected" : "") + ">" + fmt.escapeHtml(m.code + " (" + m.aggregationType + ")") + "</option>").join("");

    const tiersJson = c.tiers && c.tiers.length > 0 ? JSON.stringify(c.tiers.map((t) => ({
      tierIndex: t.tierIndex, lowerBound: t.lowerBound, upperBound: t.upperBound, unitPrice: t.unitPrice, flatFee: t.flatFee
    }))) : "";

    const cfg = c.configuration || {};
    row.innerHTML =
      '<div class="mf-form-grid">' +
      '<div class="mf-field"><label>Component Name<span class="mf-req">*</span></label><input type="text" class="mf-input c-name" required value="' + fmt.escapeHtml(c.displayName || "") + '" placeholder="Platform Base / API Calls"/></div>' +
      '<div class="mf-field"><label>Charge Strategy<span class="mf-req">*</span></label><select class="mf-select c-type">' +
      ["FLAT_FEE", "PER_UNIT", "GRADUATED_TIER", "VOLUME_TIER", "PACKAGE", "PER_SEAT"].map((t) => '<option value="' + t + '"' + (c.chargeType === t ? " selected" : "") + ">" + t + "</option>").join("") +
      "</select></div>" +
      '<div class="mf-field"><label>Metric Code</label><select class="mf-select c-metric">' + metricOpts + "</select></div>" +
      '<div class="mf-field"><label>Flat / Unit / Seat Amount</label><input type="number" step="0.0001" class="mf-input num c-amt" value="' + fmt.escapeHtml(cfg.flatAmount ?? cfg.unitPrice ?? cfg.seatPrice ?? cfg.packagePrice ?? "") + '" placeholder="e.g. 29.00"/></div>' +
      '<div class="mf-field"><label>Package Size</label><input type="number" step="1" class="mf-input num c-pkg-size" value="' + fmt.escapeHtml(cfg.packageSize ?? "") + '" placeholder="For PACKAGE"/></div>' +
      '<div class="mf-field"><label>Free Allowance Qty</label><input type="number" step="1" class="mf-input num c-allow" value="' + fmt.escapeHtml(c.freeAllowance ? c.freeAllowance.allowanceQuantity : "") + '" placeholder="Optional"/></div>' +
      "</div>" +
      '<div class="mf-field" style="margin-top:8px;"><label>Tiers JSON Array (for GRADUATED_TIER / VOLUME_TIER)</label><input type="text" class="mf-input mono c-tiers" value="' + fmt.escapeHtml(tiersJson) + '" placeholder=\'[{"tierIndex":1,"lowerBound":0,"upperBound":1000,"unitPrice":0.01}]\'/></div>' +
      '<div style="margin-top:8px;"><button type="button" class="mf-btn mf-btn-ghost mf-btn-sm c-rm">Remove Component</button></div>';
    row.querySelector(".c-rm").addEventListener("click", () => row.remove());
    compWrap.appendChild(row);
  }

  function collectComponents() {
    const cards = Array.from(compWrap.querySelectorAll(".mf-card"));
    return cards.map((card, idx) => {
      const chargeType = card.querySelector(".c-type").value;
      const amtStr = card.querySelector(".c-amt").value.trim();
      const pkgSizeStr = card.querySelector(".c-pkg-size").value.trim();
      const allowStr = card.querySelector(".c-allow").value.trim();
      const tiersStr = card.querySelector(".c-tiers").value.trim();
      const metricCode = card.querySelector(".c-metric").value || null;

      const config = {};
      if (chargeType === "FLAT_FEE") config.flatAmount = amtStr || "0";
      else if (chargeType === "PER_UNIT") config.unitPrice = amtStr || "0";
      else if (chargeType === "PER_SEAT") { config.seatPrice = amtStr || "0"; config.integerSeatsOnly = true; }
      else if (chargeType === "PACKAGE") {
        config.packageSize = pkgSizeStr || "100";
        config.packagePrice = amtStr || "0";
        config.packageRoundingPolicy = "CEILING";
      }

      let tiers = [];
      if (tiersStr) {
        tiers = JSON.parse(tiersStr);
      }
      const freeAllowance = allowStr ? { allowanceQuantity: Number(allowStr), windowGranularity: "BILLING_PERIOD", rolloverAllowed: false } : null;

      return {
        sortOrder: idx + 1,
        displayName: card.querySelector(".c-name").value.trim(),
        chargeType,
        metricCode,
        proratable: true,
        taxable: true,
        configuration: config,
        tiers,
        freeAllowance
      };
    });
  }

  async function inspectVersion(verId) {
    try {
      const v = await api.get("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions/" + encodeURIComponent(verId));
      actionsEl.innerHTML = "";
      if (canBilling) {
        if (v.status === "DRAFT") {
          const valBtn = document.createElement("button");
          valBtn.className = "mf-btn mf-btn-secondary mf-btn-sm";
          valBtn.textContent = "Validate";
          valBtn.onclick = async () => {
            try {
              const res = await api.post("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions/" + encodeURIComponent(v.id) + "/validate");
              ui.toast(res.valid ? "Valid (" + res.componentCount + " components)." : res.message, res.valid ? "success" : "error");
            } catch (e) { ui.toast(e.message, "error"); }
          };

          const editBtn = document.createElement("button");
          editBtn.className = "mf-btn mf-btn-secondary mf-btn-sm";
          editBtn.textContent = "Load into Editor";
          editBtn.onclick = () => {
            draftVerIdInput.value = v.id;
            document.getElementById("draft-builder-heading").textContent = "Edit DRAFT v" + v.versionNumber;
            document.getElementById("dv-cycle").value = v.billingCycle;
            document.getElementById("dv-min-commit").value = v.planMinimumCommitment ? v.planMinimumCommitment.minimumAmount : "";
            compWrap.innerHTML = "";
            (v.components || []).forEach(addComponentRow);
          };

          const pubBtn = document.createElement("button");
          pubBtn.className = "mf-btn mf-btn-primary mf-btn-sm";
          pubBtn.textContent = "Publish Version";
          pubBtn.onclick = async () => {
            const ok = await ui.confirmAction({
              title: "Publish Immutable Plan Version v" + v.versionNumber,
              body: "Once PUBLISHED, this version cannot be modified so existing subscriptions remain price-locked.",
              confirmLabel: "Publish"
            });
            if (!ok) return;
            try {
              await api.post("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions/" + encodeURIComponent(v.id) + "/publish", {});
              ui.toast("Version published and locked.", "success");
              loadAll();
            } catch (e) { ui.toast(e.message, "error"); }
          };

          actionsEl.append(valBtn, editBtn, pubBtn);
        }
        if (v.status !== "ARCHIVED") {
          const archBtn = document.createElement("button");
          archBtn.className = "mf-btn mf-btn-danger mf-btn-sm";
          archBtn.textContent = "Archive";
          archBtn.onclick = async () => {
            const ok = await ui.confirmAction({ title: "Archive Version v" + v.versionNumber, body: "New subscriptions cannot bind archived versions.", confirmLabel: "Archive", danger: true });
            if (!ok) return;
            try {
              await api.post("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions/" + encodeURIComponent(v.id) + "/archive");
              ui.toast("Version archived.", "success");
              loadAll();
            } catch (e) { ui.toast(e.message, "error"); }
          };
          actionsEl.appendChild(archBtn);
        }
      }

      detailEl.innerHTML =
        '<dl class="mf-dl" style="margin-bottom:12px;">' +
        "<dt>Version ID</dt><dd class=\"mono\">" + fmt.escapeHtml(v.id) + "</dd>" +
        "<dt>Status / Cycle</dt><dd>" + ui.statusBadge(v.status) + " · " + fmt.escapeHtml(v.billingCycle) + "</dd>" +
        "<dt>Currency</dt><dd>" + fmt.escapeHtml(v.currency) + "</dd>" +
        "<dt>Published At</dt><dd>" + fmt.escapeHtml(fmt.formatUtc(v.publishedAt)) + "</dd>" +
        "</dl>" +
        '<div id="ver-comps-list"></div>';

      ui.renderTable(document.getElementById("ver-comps-list"), [
        { label: "Component", render: (c) => fmt.escapeHtml(c.displayName) },
        { label: "Strategy", render: (c) => fmt.escapeHtml(c.chargeType) },
        { label: "Metric", render: (c) => fmt.escapeHtml(c.metricCode || "—") }
      ], v.components, "No components", "Add charge components using the Draft Builder below.");
    } catch (err) {
      ui.showError(detailEl, err);
    }
  }

  async function loadAll() {
    if (!planId) return;
    try {
      const [plan, vers, metrics] = await Promise.all([
        api.get("/api/v1/pricing-plans/" + encodeURIComponent(planId)),
        api.get("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions", { size: 50 }),
        api.get("/api/v1/metrics", { status: "ACTIVE", size: 100 }).catch(() => ({ content: [] }))
      ]);
      planData = plan;
      metricsList = metrics.content || [];

      summaryEl.innerHTML = '<div class="mf-dl">' +
        "<dt>Code</dt><dd class=\"mono\">" + fmt.escapeHtml(plan.code) + "</dd>" +
        "<dt>Name</dt><dd>" + fmt.escapeHtml(plan.name) + "</dd>" +
        "<dt>Currency</dt><dd>" + fmt.escapeHtml(plan.currency) + "</dd>" +
        "<dt>Status</dt><dd>" + ui.statusBadge(plan.status) + "</dd>" +
        "</div>";

      ui.renderTable(versionsEl, [
        { label: "Version", render: (v) => "v" + fmt.escapeHtml(v.versionNumber) },
        { label: "Cycle", render: (v) => fmt.escapeHtml(v.billingCycle) },
        { label: "Status", render: (v) => ui.statusBadge(v.status) },
        { label: "Inspect", render: (v) => '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm v-pick" data-id="' + fmt.escapeHtml(v.id) + '">Inspect</button>' }
      ], vers.content, "No versions created", "Use the builder below to configure v1 DRAFT.");

      versionsEl.querySelectorAll(".v-pick").forEach((b) => b.addEventListener("click", () => inspectVersion(b.dataset.id)));
      if ((vers.content || []).length > 0) {
        inspectVersion(vers.content[0].id);
      } else {
        ui.showEmpty(detailEl, "No version selected", "Create a draft version first.");
      }
      if (compWrap && compWrap.children.length === 0) addComponentRow({});
    } catch (err) {
      ui.showError(summaryEl, err, loadAll);
    }
  }

  document.getElementById("add-comp-row-btn")?.addEventListener("click", () => addComponentRow({}));
  document.getElementById("reset-draft-form-btn")?.addEventListener("click", () => {
    draftVerIdInput.value = "";
    document.getElementById("draft-builder-heading").textContent = "Create / Edit DRAFT Version";
    compWrap.innerHTML = "";
    addComponentRow({});
  });

  draftForm?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    try {
      const minAmt = document.getElementById("dv-min-commit").value.trim();
      const payload = {
        billingCycle: document.getElementById("dv-cycle").value,
        planMinimumCommitment: minAmt ? { minimumAmount: minAmt, currency: planData.currency } : null,
        components: collectComponents()
      };
      const verId = draftVerIdInput.value;
      if (verId) {
        await api.put("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions/" + encodeURIComponent(verId), payload);
        ui.toast("Draft version updated.", "success");
      } else {
        await api.post("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions", payload);
        ui.toast("New draft version created.", "success");
      }
      loadAll();
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  loadAll();
});
