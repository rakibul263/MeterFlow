document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const customerId = api.getContext().customerId;
  const tableEl = document.getElementById("portal-notif-table");
  const pagEl = document.getElementById("portal-notif-pag");
  const statusSel = document.getElementById("notif-status");
  let page = 0;

  async function loadNotifications() {
    ui.showLoading(tableEl, 4);
    try {
      const resp = await api.get("/api/v1/customer/notifications", {
        customerId,
        status: statusSel.value,
        page,
        size: 20
      });
      ui.renderTable(tableEl, [
        { label: "Event", render: (n) => '<span class="mono">' + fmt.escapeHtml(n.eventType) + "</span>" },
        { label: "Notification", render: (n) => "<strong>" + fmt.escapeHtml(n.title) + "</strong><div class=\"text-secondary\" style=\"font-size:12.5px;\">" + fmt.escapeHtml(n.message) + "</div>" },
        { label: "Status", render: (n) => ui.statusBadge(n.status) },
        { label: "Time (UTC)", render: (n) => fmt.formatUtc(n.createdAt) },
        {
          label: "Acknowledge",
          render: (n) => n.status === "UNREAD"
            ? '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm notif-read" data-id="' + fmt.escapeHtml(n.id) + '">Mark Read</button>'
            : "—"
        }
      ], resp.content, "No notifications", "Budget threshold, invoice finalization, payment, and dunning notifications appear here.");

      tableEl.querySelectorAll(".notif-read").forEach((b) => b.addEventListener("click", async () => {
        try {
          await api.post("/api/v1/customer/notifications/" + encodeURIComponent(b.dataset.id) + "/read");
          ui.toast("Notification marked read.", "success");
          loadNotifications();
        } catch (err) { ui.toast(err.message, "error"); }
      }));

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadNotifications(); });
    } catch (err) { ui.showError(tableEl, err, loadNotifications); }
  }

  document.getElementById("notif-filter-form")?.addEventListener("submit", (e) => { e.preventDefault(); page = 0; loadNotifications(); });
  loadNotifications();
});
