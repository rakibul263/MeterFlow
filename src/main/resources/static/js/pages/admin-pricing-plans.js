document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const tableEl = document.getElementById("pricing-plans-table");
  const pagEl = document.getElementById("pricing-plans-pagination");
  const formCard = document.getElementById("plan-form-card");
  const errBox = document.getElementById("plan-form-error");
  const currSel = document.getElementById("plans-currency-filter");
  const statSel = document.getElementById("plans-status-filter");
  let page = 0;

  async function loadPlans() {
    ui.showLoading(tableEl, 4);
    try {
      const resp = await api.get("/api/v1/pricing-plans", {
        currency: currSel.value,
        status: statSel.value,
        page,
        size: 20
      }, { abortKey: "pricing-plans" });

      ui.renderTable(tableEl, [
        { label: "Code", render: (p) => '<a href="/admin/pricing-plans/' + encodeURIComponent(p.id) + '" class="mono" style="font-weight:600;">' + fmt.escapeHtml(p.code) + "</a>" },
        { label: "Name", render: (p) => fmt.escapeHtml(p.name) },
        { label: "Currency", render: (p) => fmt.escapeHtml(p.currency) },
        { label: "Status", render: (p) => ui.statusBadge(p.status) },
        { label: "Created", render: (p) => fmt.formatUtcDate(p.createdAt) },
        { label: "Versions", render: (p) => '<a href="/admin/pricing-plans/' + encodeURIComponent(p.id) + '" class="mf-btn mf-btn-secondary mf-btn-sm">Manage Versions</a>' }
      ], resp.content, "No pricing plans yet", "Create a logical pricing plan in BDT or USD to configure versions.");

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadPlans(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadPlans);
    }
  }

  document.getElementById("toggle-plan-form-btn")?.addEventListener("click", () => {
    errBox.innerHTML = "";
    formCard.hidden = false;
  });
  document.getElementById("cancel-plan-form-btn")?.addEventListener("click", () => { formCard.hidden = true; });

  document.getElementById("plan-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    try {
      const created = await api.post("/api/v1/pricing-plans", {
        code: document.getElementById("plan-code").value.trim(),
        name: document.getElementById("plan-name").value.trim(),
        currency: document.getElementById("plan-currency").value,
        description: document.getElementById("plan-desc").value.trim() || null
      });
      ui.toast("Pricing plan created.", "success");
      window.location.assign("/admin/pricing-plans/" + encodeURIComponent(created.id));
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  document.getElementById("plans-filter-form")?.addEventListener("submit", (e) => {
    e.preventDefault();
    page = 0;
    loadPlans();
  });

  loadPlans();
});
