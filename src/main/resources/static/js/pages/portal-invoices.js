document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const customerId = api.getContext().customerId;
  const tableEl = document.getElementById("portal-inv-table");
  const pagEl = document.getElementById("portal-inv-pag");
  const statusSel = document.getElementById("pi-status");
  let page = 0;

  async function loadInvoices() {
    ui.showLoading(tableEl, 4);
    try {
      const resp = await api.get("/api/v1/invoices", { customerId, status: statusSel.value, page, size: 20 });
      ui.renderTable(tableEl, [
        { label: "Invoice #", render: (i) => '<a href="/portal/invoices/' + encodeURIComponent(i.id) + '" class="mono" style="font-weight:600;">' + fmt.escapeHtml(i.invoiceNumber || fmt.shortId(i.id)) + "</a>" },
        { label: "Status", render: (i) => ui.statusBadge(i.status) },
        { label: "Period End", render: (i) => fmt.formatUtcDate(i.billingPeriodEnd) },
        { label: "Tax", className: "money text-right", render: (i) => fmt.escapeHtml(fmt.formatMoney(i.taxTotalAmount, i.currency)) },
        { label: "Grand Total", className: "money text-right", render: (i) => '<strong>' + fmt.escapeHtml(fmt.formatMoney(i.grandTotalAmount, i.currency)) + "</strong>" },
        { label: "Due Date", render: (i) => fmt.formatUtcDate(i.dueDate) }
      ], resp.content, "No invoices yet", "Your invoices appear once billing cycles close.");

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadInvoices(); });
    } catch (err) { ui.showError(tableEl, err, loadInvoices); }
  }

  document.getElementById("pi-filter-form")?.addEventListener("submit", (e) => { e.preventDefault(); page = 0; loadInvoices(); });
  loadInvoices();
});
