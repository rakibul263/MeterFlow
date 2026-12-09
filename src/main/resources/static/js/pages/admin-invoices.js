document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const invEl = document.getElementById("invoices-table");
  const pagEl = document.getElementById("invoices-pagination");
  const taxEl = document.getElementById("tax-rules-table");
  const taxCard = document.getElementById("tax-form-card");
  const taxErr = document.getElementById("tax-form-error");
  let page = 0;

  async function loadInvoices() {
    ui.showLoading(invEl, 5);
    try {
      const resp = await api.get("/api/v1/invoices", {
        customerId: document.getElementById("inv-cust-filter").value.trim(),
        status: document.getElementById("inv-status-filter").value,
        page,
        size: 20
      }, { abortKey: "admin-invoices" });

      ui.renderTable(invEl, [
        { label: "Invoice #", render: (i) => '<a href="/admin/invoices/' + encodeURIComponent(i.id) + '" class="mono" style="font-weight:600;">' + fmt.escapeHtml(i.invoiceNumber || fmt.shortId(i.id)) + "</a>" },
        { label: "Customer", render: (i) => '<a href="/admin/customers/' + encodeURIComponent(i.customerId) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(i.customerId)) + "</a>" },
        { label: "Status", render: (i) => ui.statusBadge(i.status) },
        { label: "Subtotal", className: "money text-right", render: (i) => fmt.escapeHtml(fmt.formatMoney(i.subtotalAmount, i.currency)) },
        { label: "Tax", className: "money text-right", render: (i) => fmt.escapeHtml(fmt.formatMoney(i.taxTotalAmount, i.currency)) },
        { label: "Grand Total", className: "money text-right", render: (i) => '<strong>' + fmt.escapeHtml(fmt.formatMoney(i.grandTotalAmount, i.currency)) + "</strong>" },
        { label: "Period End", render: (i) => fmt.formatUtcDate(i.billingPeriodEnd) }
      ], resp.content, "No invoices found", "Run billing for eligible subscriptions to create invoices.");

      ui.renderPagination(pagEl, resp.page, (p) => { page = p; loadInvoices(); });
    } catch (err) {
      if (err.aborted) return;
      ui.showError(invEl, err, loadInvoices);
    }
  }

  async function loadTaxRules() {
    ui.showLoading(taxEl, 3);
    try {
      const resp = await api.get("/api/v1/tax-rules", { size: 50 });
      ui.renderTable(taxEl, [
        { label: "Code", render: (t) => '<span class="mono">' + fmt.escapeHtml(t.code) + "</span>" },
        { label: "Name", render: (t) => fmt.escapeHtml(t.name) },
        { label: "Type / Rate", className: "num", render: (t) => fmt.escapeHtml(t.taxType + " · " + t.ratePercent + "%") },
        { label: "Effective From", render: (t) => fmt.formatUtcDate(t.effectiveFrom) },
        { label: "Status", render: (t) => ui.statusBadge(t.active ? "ACTIVE" : "ARCHIVED") }
      ], resp.content, "No tax rules", "No VAT/GST tax rules configured.");
    } catch (err) {
      ui.showError(taxEl, err, loadTaxRules);
    }
  }

  document.getElementById("inv-filter-form")?.addEventListener("submit", (e) => { e.preventDefault(); page = 0; loadInvoices(); });
  document.getElementById("toggle-tax-form-btn")?.addEventListener("click", () => { taxCard.hidden = !taxCard.hidden; });

  document.getElementById("tax-rule-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    taxErr.innerHTML = "";
    try {
      await api.post("/api/v1/tax-rules", {
        code: document.getElementById("tx-code").value.trim(),
        name: document.getElementById("tx-name").value.trim(),
        taxType: document.getElementById("tx-type").value,
        ratePercent: document.getElementById("tx-rate").value.trim(),
        effectiveFrom: document.getElementById("tx-eff").value.trim(),
        calculationMode: "EXCLUSIVE",
        appliesToCategory: "ALL",
        active: true
      });
      ui.toast("Tax rule saved.", "success");
      taxCard.hidden = true;
      loadTaxRules();
    } catch (err) {
      taxErr.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  loadInvoices();
  loadTaxRules();
});
