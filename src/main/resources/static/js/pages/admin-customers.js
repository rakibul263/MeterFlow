document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const tableEl = document.getElementById("customers-table");
  const pagEl = document.getElementById("customers-pagination");
  const qInput = document.getElementById("cust-query");
  const standingSel = document.getElementById("cust-standing");
  let page = 0;

  function formatCurrencySummary(mapObj) {
    const entries = Object.entries(mapObj || {});
    if (entries.length === 0) return "—";
    return entries.map(([c, v]) => '<div class="money">' + fmt.escapeHtml(fmt.formatMoney(v, c)) + "</div>").join("");
  }

  async function loadCustomers() {
    ui.showLoading(tableEl, 5);
    try {
      const resp = await api.get("/api/v1/reporting/customers", {
        query: qInput.value.trim(),
        paymentStanding: standingSel.value,
        page,
        size: 20
      }, { abortKey: "admin-customers" });

      ui.renderTable(tableEl, [
        { label: "Customer ID", render: (c) => '<a href="/admin/customers/' + encodeURIComponent(c.customerId) + '" class="mono">' + fmt.escapeHtml(c.customerId) + "</a>" },
        { label: "Standing", render: (c) => ui.statusBadge(c.paymentStanding) },
        { label: "Subscriptions (Active / Total)", className: "num", render: (c) => c.activeSubscriptionCount + " / " + c.totalSubscriptionCount },
        { label: "Invoices", className: "num", render: (c) => fmt.escapeHtml(c.invoiceCount) },
        { label: "Outstanding", className: "text-right", render: (c) => formatCurrencySummary(c.outstandingAmountByCurrency) },
        { label: "Available Credit", className: "text-right", render: (c) => formatCurrencySummary(c.availableCreditByCurrency) },
        { label: "Last Activity", render: (c) => fmt.formatUtc(c.lastActivityAt) }
      ], resp.content, "No customers found", "No tracked customer IDs match your filters in this organization.");

      ui.renderPagination(pagEl, resp.page, (nextPage) => {
        page = nextPage;
        loadCustomers();
      });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(tableEl, err, loadCustomers);
    }
  }

  document.getElementById("customers-filter-form")?.addEventListener("submit", (e) => {
    e.preventDefault();
    page = 0;
    loadCustomers();
  });

  document.getElementById("cust-reset-btn")?.addEventListener("click", () => {
    qInput.value = "";
    standingSel.value = "";
    page = 0;
    loadCustomers();
  });

  loadCustomers();
});
