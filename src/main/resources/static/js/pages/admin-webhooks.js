document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canInt = document.querySelector('meta[name="mf-can-integrations"]')?.content === "true";
  const endEl = document.getElementById("wh-endpoints-table");
  const delEl = document.getElementById("wh-deliveries-table");
  const pagEl = document.getElementById("wh-deliveries-pagination");
  const statusSel = document.getElementById("wh-del-status");
  const formErr = document.getElementById("wh-form-err");
  let page = 0;

  async function loadEndpoints() {
    ui.showLoading(endEl, 3);
    try {
      const resp = await api.get("/api/v1/customer/webhook-endpoints", { size: 50 });
      ui.renderTable(endEl, [
        { label: "URL", render: (e) => '<span class="mono">' + fmt.escapeHtml(e.url) + "</span>" },
        { label: "Events", render: (e) => (e.subscribedEvents || []).map((ev) => '<span class="mf-badge mf-badge-info">' + fmt.escapeHtml(ev) + "</span> ").join("") },
        { label: "Secret Prefix", render: (e) => '<span class="mono">' + fmt.escapeHtml(e.activeSecretPrefix + " (v" + e.activeSecretVersion + ")") + "</span>" },
        { label: "Status", render: (e) => ui.statusBadge(e.active ? "ACTIVE" : "DEACTIVATED") },
        {
          label: "Actions",
          render: (e) => !canInt ? "—" :
            '<div style="display:flex;gap:6px;">' +
            '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm wh-rot" data-id="' + fmt.escapeHtml(e.id) + '">Rotate Secret</button>' +
            (e.active ? '<button type="button" class="mf-btn mf-btn-danger mf-btn-sm wh-deact" data-id="' + fmt.escapeHtml(e.id) + '">Deactivate</button>' : "") +
            "</div>"
        }
      ], resp.content, "No webhook endpoints registered", "Register an HTTPS endpoint to subscribe to billing events.");

      endEl.querySelectorAll(".wh-rot").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({ title: "Rotate Signing Secret", body: "Generate a new HMAC-SHA256 signing secret for this endpoint?", confirmLabel: "Rotate Secret" });
        if (!ok) return;
        try {
          const res = await api.post("/api/v1/customer/webhook-endpoints/" + encodeURIComponent(b.dataset.id) + "/rotate-secret", { graceMinutes: 60 });
          ui.showSecretOnce(res.signingSecret, res.secretNotice);
          loadEndpoints();
        } catch (err) { ui.toast(err.message, "error"); }
      }));

      endEl.querySelectorAll(".wh-deact").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({ title: "Deactivate Webhook Endpoint", body: "Stop delivering future events to this URL?", confirmLabel: "Deactivate", danger: true });
        if (!ok) return;
        try {
          await api.del("/api/v1/customer/webhook-endpoints/" + encodeURIComponent(b.dataset.id));
          ui.toast("Webhook endpoint deactivated.", "success");
          loadEndpoints();
        } catch (err) { ui.toast(err.message, "error"); }
      }));
    } catch (err) {
      ui.showError(endEl, err, loadEndpoints);
    }
  }

  async function inspectDelivery(delId) {
    try {
      const detail = await api.get("/api/v1/customer/webhook-deliveries/" + encodeURIComponent(delId));
      const attemptsRows = (detail.attempts || []).map((a) =>
        "<tr><td class=\"num\">#" + fmt.escapeHtml(a.attemptNumber) + "</td><td>" + fmt.escapeHtml(a.httpStatus || "—") + "</td><td>" + ui.statusBadge(a.outcome || a.failureCategory || "SENT") + "</td><td>" + fmt.formatUtc(a.attemptedAt || a.createdAt) + "</td></tr>"
      ).join("");
      ui.showDetailModal("Webhook Delivery · " + detail.delivery.eventType,
        '<p class="mono" style="font-size:12px;">URL: ' + fmt.escapeHtml(detail.endpointUrl) + "</p>" +
        '<h4>Stored Immutable Payload</h4><pre class="mono" style="background:#F1F5F9;padding:10px;border-radius:6px;white-space:pre-wrap;max-height:180px;overflow:auto;">' + fmt.escapeHtml(detail.rawPayload) + "</pre>" +
        "<h4>HTTP Delivery Attempts</h4><div class=\"mf-table-wrap\"><table class=\"mf-table\"><thead><tr><th>Attempt</th><th>HTTP</th><th>Outcome</th><th>Time</th></tr></thead><tbody>" +
        (attemptsRows || '<tr><td colspan="4">No delivery attempts recorded yet</td></tr>') + "</tbody></table></div>");
    } catch (err) { ui.toast(err.message, "error"); }
  }

  async function loadDeliveries() {
    ui.showLoading(delEl, 4);
    try {
      const resp = await api.get("/api/v1/customer/webhook-deliveries", { status: statusSel.value, page, size: 20 });
      ui.renderTable(delEl, [
        { label: "Event Type", render: (d) => '<span class="mono">' + fmt.escapeHtml(d.eventType) + "</span>" },
        { label: "Status", render: (d) => ui.statusBadge(d.status) },
        { label: "Attempts / HTTP", className: "num", render: (d) => d.attemptCount + " / " + (d.lastHttpStatus || "—") },
        { label: "Updated", render: (d) => fmt.formatUtc(d.updatedAt) },
        {
          label: "Actions",
          render: (d) => {
            let btns = '<button type="button" class="mf-btn mf-btn-ghost mf-btn-sm wh-det" data-id="' + fmt.escapeHtml(d.id) + '">Inspect</button>';
            if (canInt) {
              btns += ' <button type="button" class="mf-btn mf-btn-secondary mf-btn-sm wh-replay" data-id="' + fmt.escapeHtml(d.id) + '">Replay</button>';
            }
            return btns;
          }
        }
      ], resp.content, "No deliveries logged", "Deliveries appear when invoice.finalised, payment.failed, or usage.threshold_reached occur.");

      delEl.querySelectorAll(".wh-det").forEach((b) => b.addEventListener("click", () => inspectDelivery(b.dataset.id)));
      delEl.querySelectorAll(".wh-replay").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({ title: "Replay Webhook Delivery", body: "Re-queue this exact immutable event payload for immediate delivery?", confirmLabel: "Replay" });
        if (!ok) return;
        try {
          await api.post("/api/v1/customer/webhook-deliveries/" + encodeURIComponent(b.dataset.id) + "/replay",
            { reason: "Manual admin replay via MeterFlow Console" },
            { headers: { "Idempotency-Key": api.newIdempotencyKey("whrep") } });
          ui.toast("Delivery queued for replay.", "success");
          loadDeliveries();
        } catch (err) { ui.toast(err.message, "error"); }
      }));

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadDeliveries(); });
    } catch (err) {
      ui.showError(delEl, err, loadDeliveries);
    }
  }

  document.getElementById("wh-create-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    formErr.innerHTML = "";
    const subscribedEvents = Array.from(document.querySelectorAll(".wh-ev:checked")).map((c) => c.value);
    try {
      const res = await api.post("/api/v1/customer/webhook-endpoints", {
        url: document.getElementById("wh-url").value.trim(),
        description: document.getElementById("wh-desc").value.trim() || null,
        subscribedEvents,
        active: true
      });
      ui.showSecretOnce(res.signingSecret, res.secretNotice);
      document.getElementById("wh-create-form").reset();
      loadEndpoints();
    } catch (err) { formErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("wh-dispatch-due-btn")?.addEventListener("click", async () => {
    try {
      const res = await api.post("/api/v1/customer/webhook-deliveries/dispatch-due");
      ui.toast("Dispatched " + res.processedCount + " due deliveries.", "success");
      loadDeliveries();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  statusSel?.addEventListener("change", () => { page = 0; loadDeliveries(); });
  loadEndpoints();
  loadDeliveries();
});
