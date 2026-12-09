document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const customerId = api.getContext().customerId;
  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const budgetsEl = document.getElementById("portal-budgets-list");
  const alertsEl = document.getElementById("portal-alerts-table");
  const formCard = document.getElementById("budget-form-card");
  const errBox = document.getElementById("budget-form-err");

  async function loadBudgetsAndAlerts() {
    ui.showLoading(budgetsEl, 3);
    try {
      const [bResp, aResp] = await Promise.all([
        api.get("/api/v1/customer/budgets", { customerId, size: 50 }),
        api.get("/api/v1/customer/alerts", { customerId, size: 30 })
      ]);

      const budgets = bResp.content || [];
      if (budgets.length === 0) {
        ui.showEmpty(budgetsEl, "No budgets defined", "Create a budget to trigger alerts at 50%, 80%, and 100% consumption.");
      } else {
        const summaries = await Promise.all(budgets.map((b) =>
          api.get("/api/v1/customer/budgets/" + encodeURIComponent(b.id) + "/consumption").catch(() => null)
        ));
        budgetsEl.innerHTML = budgets.map((b, idx) => {
          const sum = summaries[idx];
          const pct = sum ? Math.min(100, Math.max(0, Number(sum.consumptionPercentage) || 0)) : 0;
          const fillCls = pct >= 100 ? "is-danger" : pct >= 80 ? "is-warning" : "";
          const consText = sum ? fmt.formatMoney(sum.budgetConsumed, b.currency) + " / " + fmt.formatMoney(sum.budgetLimit, b.currency) + " (" + fmt.formatPercent(sum.consumptionPercentage) + ")"
            : fmt.formatMoney(b.budgetAmount, b.currency);
          return '<div class="mf-card" style="margin-bottom:10px;">' +
            '<div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:6px;">' +
            '<div><strong>' + fmt.escapeHtml(b.name) + "</strong> " + ui.statusBadge(b.status) + "</div>" +
            '<div class="money">' + fmt.escapeHtml(consText) + "</div></div>" +
            '<div class="mf-progress-track" style="margin-bottom:8px;"><div class="mf-progress-fill ' + fillCls + '" style="width:' + pct + '%"></div></div>' +
            '<div style="display:flex;justify-content:space-between;align-items:center;font-size:12px;">' +
            '<span class="text-muted">Thresholds: ' + fmt.escapeHtml((b.thresholds || [50, 80, 100]).join("%, ")) + "%</span>" +
            (canBilling && b.active ? '<button type="button" class="mf-btn mf-btn-danger mf-btn-sm bg-deact" data-id="' + fmt.escapeHtml(b.id) + '">Deactivate</button>' : "") +
            "</div></div>";
        }).join("");

        budgetsEl.querySelectorAll(".bg-deact").forEach((btn) => btn.addEventListener("click", async () => {
          const ok = await ui.confirmAction({ title: "Deactivate Budget", body: "Deactivate this spend guardrail while preserving alert history?", confirmLabel: "Deactivate", danger: true });
          if (!ok) return;
          try {
            await api.del("/api/v1/customer/budgets/" + encodeURIComponent(btn.dataset.id));
            ui.toast("Budget deactivated.", "success");
            loadBudgetsAndAlerts();
          } catch (e) { ui.toast(e.message, "error"); }
        }));
      }

      ui.renderTable(alertsEl, [
        { label: "Threshold", className: "num", render: (a) => ui.statusBadge(a.thresholdPercent + "%") },
        { label: "Consumed / Budget", className: "money text-right", render: (a) => fmt.escapeHtml(fmt.formatMoney(a.consumedAmount, a.currency)) + " / " + fmt.escapeHtml(fmt.formatMoney(a.budgetAmount, a.currency)) },
        { label: "Delivery", render: (a) => ui.statusBadge(a.deliveryStatus) },
        { label: "Triggered At", render: (a) => fmt.formatUtc(a.triggeredAt) }
      ], aResp.content, "No threshold alerts triggered", "Alerts fire automatically when estimated spend reaches 50%, 80%, or 100%.");
    } catch (err) {
      ui.showError(budgetsEl, err, loadBudgetsAndAlerts);
    }
  }

  document.getElementById("toggle-budget-form-btn")?.addEventListener("click", () => { errBox.innerHTML = ""; formCard.hidden = false; });
  document.getElementById("cancel-budget-form-btn")?.addEventListener("click", () => { formCard.hidden = true; });

  document.getElementById("budget-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    try {
      await api.post("/api/v1/customer/budgets", {
        customerId,
        name: document.getElementById("bg-name").value.trim(),
        budgetAmount: document.getElementById("bg-amount").value.trim(),
        currency: document.getElementById("bg-currency").value,
        periodType: document.getElementById("bg-period").value,
        thresholds: [50, 80, 100]
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("budget") } });
      formCard.hidden = true;
      document.getElementById("budget-form").reset();
      ui.toast("Budget created.", "success");
      loadBudgetsAndAlerts();
    } catch (err) { errBox.innerHTML = ui.formatApiErrorHtml(err); }
  });

  loadBudgetsAndAlerts();
});
