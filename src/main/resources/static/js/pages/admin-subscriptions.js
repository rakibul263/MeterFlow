document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const tableEl = document.getElementById("subscriptions-table");
  const pagEl = document.getElementById("subscriptions-pagination");
  const custFilter = document.getElementById("sub-cust-filter");
  const statusFilter = document.getElementById("sub-status-filter");
  const formCard = document.getElementById("sub-form-card");
  const planSel = document.getElementById("sub-plan-select");
  const verSel = document.getElementById("sub-ver-select");
  const errBox = document.getElementById("sub-form-error");
  let page = 0;

  async function loadVersionsForPlan(planId) {
    if (!verSel || !planId) return;
    verSel.innerHTML = "<option value=\"\">Loading...</option>";
    try {
      const resp = await api.get("/api/v1/pricing-plans/" + encodeURIComponent(planId) + "/versions", { status: "PUBLISHED", size: 50 });
      verSel.innerHTML = (resp.content || []).map((v) =>
        '<option value="' + fmt.escapeHtml(v.id) + '">v' + fmt.escapeHtml(v.versionNumber) + " · " + fmt.escapeHtml(v.billingCycle) + " (" + fmt.escapeHtml(v.currency) + ")</option>"
      ).join("") || '<option value="">No PUBLISHED versions</option>';
    } catch (ignored) {
      verSel.innerHTML = '<option value="">Unable to load</option>';
    }
  }

  async function loadPlans() {
    if (!planSel) return;
    try {
      const resp = await api.get("/api/v1/pricing-plans", { status: "ACTIVE", size: 100 });
      planSel.innerHTML = (resp.content || []).map((p) =>
        '<option value="' + fmt.escapeHtml(p.id) + '">' + fmt.escapeHtml(p.code + " · " + p.name + " (" + p.currency + ")") + "</option>"
      ).join("");
      if (resp.content && resp.content.length > 0) {
        loadVersionsForPlan(resp.content[0].id);
      }
    } catch (ignored) {
    }
  }

  async function loadSubscriptions() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/subscriptions", {
        customerId: custFilter.value.trim(),
        status: statusFilter.value,
        page,
        size: 20
      }, { abortKey: "subs-list" });

      ui.renderTable(tableEl, [
        { label: "Subscription", render: (s) => '<a href="/admin/subscriptions/' + encodeURIComponent(s.id) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(s.id)) + "</a>" },
        { label: "Customer", render: (s) => '<a href="/admin/customers/' + encodeURIComponent(s.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(s.customerId)) + "</a>" },
        { label: "Status", render: (s) => ui.statusBadge(s.status) },
        { label: "Cycle / Currency", render: (s) => fmt.escapeHtml(s.billingCycle + " · " + s.currency) },
        { label: "Seats", className: "num", render: (s) => fmt.escapeHtml(s.seatCount) },
        { label: "Current Period End", render: (s) => fmt.formatUtcDate(s.currentPeriodEnd) },
        { label: "Inspect", render: (s) => '<a href="/admin/subscriptions/' + encodeURIComponent(s.id) + '" class="mf-btn mf-btn-secondary mf-btn-sm">Manage</a>' }
      ], resp.content, "No subscriptions found", "Provision a subscription against a published pricing plan version.");

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadSubscriptions(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadSubscriptions);
    }
  }

  document.getElementById("toggle-sub-form-btn")?.addEventListener("click", () => { errBox.innerHTML = ""; formCard.hidden = false; });
  document.getElementById("cancel-sub-form-btn")?.addEventListener("click", () => { formCard.hidden = true; });
  planSel?.addEventListener("change", () => loadVersionsForPlan(planSel.value));

  document.getElementById("sub-create-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    const startTrial = document.getElementById("sub-trial-chk").checked;
    const trialDays = parseInt(document.getElementById("sub-trial-days").value, 10) || 14;
    try {
      const created = await api.post("/api/v1/subscriptions", {
        customerId: document.getElementById("sub-cust-id").value.trim(),
        pricingPlanVersionId: verSel.value,
        seatCount: parseInt(document.getElementById("sub-seats").value, 10) || 1,
        startTrial,
        trialConfig: startTrial ? { trialDays, autoConvertToPaid: true, usageIncludedDuringTrial: true } : null
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("sub") } });
      ui.toast("Subscription created.", "success");
      window.location.assign("/admin/subscriptions/" + encodeURIComponent(created.id));
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  document.getElementById("subs-filter-form")?.addEventListener("submit", (e) => {
    e.preventDefault();
    page = 0;
    loadSubscriptions();
  });

  loadPlans();
  loadSubscriptions();
});
