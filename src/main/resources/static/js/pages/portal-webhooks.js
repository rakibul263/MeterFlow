document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canInt = document.querySelector('meta[name="mf-can-integrations"]')?.content === "true";
  const endEl = document.getElementById("pw-endpoints-table");
  const delEl = document.getElementById("pw-deliveries-table");
  const errBox = document.getElementById("pw-form-err");

  async function loadEndpoints() {
    ui.showLoading(endEl, 3);
    try {
      const resp = await api.get("/api/v1/customer/webhook-endpoints", { size: 30 });
      ui.renderTable(endEl, [
        { label: "Endpoint URL", render: (e) => '<span class="mono">' + fmt.escapeHtml(e.url) + "</span>" },
        { label: "Events", render: (e) => (e.subscribedEvents || []).map((ev) => '<span class="mf-badge mf-badge-info">' + fmt.escapeHtml(ev) + "</span> ").join("") },
        { label: "Secret Prefix", render: (e) => '<span class="mono">' + fmt.escapeHtml(e.activeSecretPrefix + " (v" + e.activeSecretVersion + ")") + "</span>" },
        { label: "Status", render: (e) => ui.statusBadge(e.active ? "ACTIVE" : "DEACTIVATED") },
        {
          label: "Actions",
          render: (e) => !canInt ? "—" :
            '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm pw-rot" data-id="' + fmt.escapeHtml(e.id) + '">Rotate Secret</button>'
        }
      ], resp.content, "No webhook endpoints", "Register an endpoint above to receive signed billing webhooks.");

      endEl.querySelectorAll(".pw-rot").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({ title: "Rotate Webhook Secret", body: "Issue a new HMAC-SHA256 secret? The old secret remains valid during a 60m grace window.", confirmLabel: "Rotate Secret" });
        if (!ok) return;
        try {
          const res = await api.post("/api/v1/customer/webhook-endpoints/" + encodeURIComponent(b.dataset.id) + "/rotate-secret", { graceMinutes: 60 });
          ui.showSecretOnce(res.signingSecret, res.secretNotice);
          loadEndpoints();
        } catch (err) { ui.toast(err.message, "error"); }
      }));
    } catch (err) { ui.showError(endEl, err, loadEndpoints); }
  }

  async function loadDeliveries() {
    ui.showLoading(delEl, 3);
    try {
      const resp = await api.get("/api/v1/customer/webhook-deliveries", { size: 25 });
      ui.renderTable(delEl, [
        { label: "Event Type", render: (d) => '<span class="mono">' + fmt.escapeHtml(d.eventType) + "</span>" },
        { label: "Status", render: (d) => ui.statusBadge(d.status) },
        { label: "Attempts / HTTP", className: "num", render: (d) => d.attemptCount + " / " + (d.lastHttpStatus || "—") },
        { label: "Last Updated", render: (d) => fmt.formatUtc(d.updatedAt) }
      ], resp.content, "No delivery events", "Webhook delivery logs appear once subscribed billing events occur.");
    } catch (err) { ui.showError(delEl, err, loadDeliveries); }
  }

  document.getElementById("pw-create-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    const subscribedEvents = Array.from(document.querySelectorAll(".pw-ev:checked")).map((c) => c.value);
    try {
      const res = await api.post("/api/v1/customer/webhook-endpoints", {
        url: document.getElementById("pw-url").value.trim(),
        description: document.getElementById("pw-desc").value.trim() || null,
        subscribedEvents,
        active: true
      });
      document.getElementById("pw-create-form").reset();
      ui.showSecretOnce(res.signingSecret, res.secretNotice);
      loadEndpoints();
    } catch (err) { errBox.innerHTML = ui.formatApiErrorHtml(err); }
  });

  loadEndpoints();
  loadDeliveries();
});
