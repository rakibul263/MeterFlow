document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const root = document.getElementById("page-content");
  const subId = root?.getAttribute("data-subscription-id");
  const summaryEl = document.getElementById("sub-detail-summary");
  const btnWrap = document.getElementById("sub-lifecycle-buttons");
  const errBox = document.getElementById("sub-action-error");
  const periodsEl = document.getElementById("sub-periods-table");
  const changesEl = document.getElementById("sub-changes-table");
  const prorationsEl = document.getElementById("sub-prorations-table");
  const historyEl = document.getElementById("sub-history-table");

  async function runAction(label, method, url, body, danger = false) {
    const ok = await ui.confirmAction({ title: label, body: "Confirm lifecycle action: " + label + "?", confirmLabel: label, danger });
    if (!ok) return;
    errBox.innerHTML = "";
    try {
      await api.request(url, { method, body, headers: { "Idempotency-Key": api.newIdempotencyKey("subact") } });
      ui.toast(label + " completed.", "success");
      loadDetail();
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  }

  async function loadDetail() {
    if (!subId) return;
    try {
      const [sub, periods, changes, prorations, history] = await Promise.all([
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId)),
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId) + "/periods"),
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId) + "/changes", { size: 50 }),
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId) + "/prorations", { size: 50 }),
        api.get("/api/v1/subscriptions/" + encodeURIComponent(subId) + "/history", { size: 50 })
      ]);

      summaryEl.innerHTML = '<div class="mf-dl">' +
        "<dt>Subscription ID</dt><dd class=\"mono\">" + fmt.escapeHtml(sub.id) + "</dd>" +
        "<dt>Status</dt><dd>" + ui.statusBadge(sub.status) + "</dd>" +
        "<dt>Customer</dt><dd><a href=\"/admin/customers/" + encodeURIComponent(sub.customerId) + "\" class=\"mono\">" + fmt.escapeHtml(sub.customerId) + "</a></dd>" +
        "<dt>Plan Version (Pinned)</dt><dd class=\"mono\">" + fmt.escapeHtml(sub.pricingPlanVersionId) + "</dd>" +
        "<dt>Cycle / Currency / Seats</dt><dd>" + fmt.escapeHtml(sub.billingCycle + " · " + sub.currency + " · " + sub.seatCount + " seats") + "</dd>" +
        "<dt>Current Period (UTC)</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(sub.currentPeriodStart) + " → " + fmt.formatUtcDate(sub.currentPeriodEnd)) + "</dd>" +
        "</div>";

      if (btnWrap) {
        btnWrap.innerHTML = "";
        const base = "/api/v1/subscriptions/" + encodeURIComponent(subId);
        if (sub.status === "PENDING") {
          const actBtn = document.createElement("button");
          actBtn.className = "mf-btn mf-btn-primary mf-btn-sm";
          actBtn.textContent = "Activate Now";
          actBtn.onclick = () => runAction("Activate Subscription", "POST", base + "/activate");
          btnWrap.appendChild(actBtn);
        }
        if (sub.status === "ACTIVE" || sub.status === "TRIALING") {
          const pauseBtn = document.createElement("button");
          pauseBtn.className = "mf-btn mf-btn-secondary mf-btn-sm";
          pauseBtn.textContent = "Pause Subscription";
          pauseBtn.onclick = () => runAction("Pause Subscription", "POST", base + "/pause", { reason: "Admin pause" });
          btnWrap.appendChild(pauseBtn);
        }
        if (sub.status === "PAUSED") {
          const resBtn = document.createElement("button");
          resBtn.className = "mf-btn mf-btn-primary mf-btn-sm";
          resBtn.textContent = "Resume Subscription";
          resBtn.onclick = () => runAction("Resume Subscription", "POST", base + "/resume");
          btnWrap.appendChild(resBtn);
        }
        if (sub.status !== "CANCELLED" && sub.status !== "EXPIRED") {
          const cPeBtn = document.createElement("button");
          cPeBtn.className = "mf-btn mf-btn-secondary mf-btn-sm";
          cPeBtn.textContent = "Cancel at Period End";
          cPeBtn.onclick = () => runAction("Schedule Cancel at Period End", "POST", base + "/cancel", { timing: "AT_PERIOD_END", reason: "Requested via Admin Console" }, true);

          const cImmBtn = document.createElement("button");
          cImmBtn.className = "mf-btn mf-btn-danger mf-btn-sm";
          cImmBtn.textContent = "Cancel Immediately";
          cImmBtn.onclick = () => runAction("Cancel Immediately", "POST", base + "/cancel", { timing: "IMMEDIATE", reason: "Immediate admin cancellation" }, true);
          btnWrap.append(cPeBtn, cImmBtn);
        }
      }

      ui.renderTable(periodsEl, [
        { label: "Start", render: (p) => fmt.formatUtcDate(p.periodStart) },
        { label: "End", render: (p) => fmt.formatUtcDate(p.periodEnd) },
        { label: "Status", render: (p) => ui.statusBadge(p.status) }
      ], periods, "No periods", "No subscription billing periods generated yet.");

      ui.renderTable(changesEl, [
        { label: "Type", render: (c) => fmt.escapeHtml(c.changeType) },
        { label: "Timing", render: (c) => fmt.escapeHtml(c.timing) },
        { label: "Status", render: (c) => ui.statusBadge(c.status) },
        {
          label: "Action",
          render: (c) => c.status === "PENDING"
            ? '<button type="button" class="mf-btn mf-btn-danger mf-btn-sm chg-cancel" data-id="' + fmt.escapeHtml(c.id) + '">Cancel Scheduled</button>'
            : "—"
        }
      ], changes.content, "No plan changes", "No upgrades or downgrades recorded.");

      changesEl.querySelectorAll(".chg-cancel").forEach((b) => {
        b.addEventListener("click", () => runAction(
          "Cancel Scheduled Plan Change", "DELETE",
          "/api/v1/subscriptions/" + encodeURIComponent(subId) + "/changes/" + encodeURIComponent(b.dataset.id), null, true
        ));
      });

      ui.renderTable(prorationsEl, [
        { label: "Type", render: (p) => fmt.escapeHtml(p.adjustmentType) },
        { label: "Description", render: (p) => fmt.escapeHtml(p.description) },
        { label: "Net Amount", className: "money text-right", render: (p) => fmt.escapeHtml(fmt.formatMoney(p.netAdjustmentAmount, p.currency)) }
      ], prorations.content, "No prorations", "No mid-cycle proration adjustments generated.");

      ui.renderTable(historyEl, [
        { label: "Event", render: (h) => fmt.escapeHtml(h.eventType) },
        { label: "Actor", render: (h) => fmt.escapeHtml(h.actorIdentity || "system") },
        { label: "At (UTC)", render: (h) => fmt.formatUtc(h.occurredAt || h.createdAt) }
      ], history.content, "No history", "No audit history events.");
    } catch (err) {
      ui.showError(summaryEl, err, loadDetail);
    }
  }

  document.getElementById("sub-change-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    const seatsVal = document.getElementById("chg-seats").value.trim();
    const body = {
      targetPlanVersionId: document.getElementById("chg-ver-id").value.trim(),
      timing: document.getElementById("chg-timing").value,
      targetSeatCount: seatsVal ? parseInt(seatsVal, 10) : null,
      reason: document.getElementById("chg-reason").value.trim() || "Plan modification via Console"
    };
    await runAction("Apply Subscription Change", "POST", "/api/v1/subscriptions/" + encodeURIComponent(subId) + "/changes", body);
  });

  loadDetail();
});
