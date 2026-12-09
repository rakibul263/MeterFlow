document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const root = document.getElementById("page-content");
  const invoiceId = root?.getAttribute("data-invoice-id");
  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";

  const bannerEl = document.getElementById("inv-detail-banner");
  const headerEl = document.getElementById("inv-detail-header");
  const linesEl = document.getElementById("inv-lines-table");
  const taxCredEl = document.getElementById("inv-tax-credits-box");
  const payEl = document.getElementById("inv-payment-box");
  const cnDispEl = document.getElementById("inv-cn-disputes");
  const histEl = document.getElementById("inv-history-table");
  const finBtn = document.getElementById("finalize-invoice-btn");
  const applyCreditBox = document.getElementById("apply-credit-box");
  const payBox = document.getElementById("admin-pay-box");

  async function loadInvoice() {
    if (!invoiceId) return;
    try {
      const [trace, payOverview, credits, notes, disputes, history] = await Promise.all([
        api.get("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/trace"),
        api.get("/api/v1/payments/invoices/" + encodeURIComponent(invoiceId) + "/summary").catch(() => null),
        api.get("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/credits").catch(() => []),
        api.get("/api/v1/credit-notes", { invoiceId, size: 20 }).catch(() => ({ content: [] })),
        api.get("/api/v1/disputes", { invoiceId, size: 20 }).catch(() => ({ content: [] })),
        api.get("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/history", { size: 30 }).catch(() => ({ content: [] }))
      ]);

      const inv = trace.invoice;
      if (finBtn) finBtn.hidden = !(canBilling && inv.status === "DRAFT");
      if (applyCreditBox) applyCreditBox.hidden = !(canBilling && inv.status === "FINALIZED");
      const outstanding = payOverview && payOverview.summary ? payOverview.summary.outstandingAmount : inv.grandTotalAmount;
      if (payBox) payBox.hidden = !(canBilling && inv.status === "FINALIZED" && Number(outstanding) > 0);

      bannerEl.innerHTML = inv.status === "FINALIZED"
        ? '<div class="mf-alert mf-alert-info mf-section"><strong>FINALIZED INVOICE (IMMUTABLE)</strong> — Issued ' + fmt.escapeHtml(fmt.formatUtc(inv.finalizedAt || inv.issueDate)) + ". Historical totals cannot be edited; use Credit Notes or Disputes for adjustments.</div>"
        : '<div class="mf-alert mf-alert-warning mf-section"><strong>DRAFT INVOICE</strong> — Pending review and finalization before invoice numbering is permanently locked.</div>';

      headerEl.innerHTML = '<div class="mf-dl">' +
        "<dt>Invoice Number</dt><dd class=\"mono\">" + fmt.escapeHtml(inv.invoiceNumber || "(Draft)") + "</dd>" +
        "<dt>Status</dt><dd>" + ui.statusBadge(inv.status) + "</dd>" +
        "<dt>Customer</dt><dd><a href=\"/admin/customers/" + encodeURIComponent(inv.customerId) + "\" class=\"mono\">" + fmt.escapeHtml(inv.customerId) + "</a></dd>" +
        "<dt>Billing Period (UTC)</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(inv.billingPeriodStart) + " → " + fmt.formatUtcDate(inv.billingPeriodEnd)) + "</dd>" +
        "<dt>Subtotal</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(inv.subtotalAmount, inv.currency)) + "</dd>" +
        "<dt>Tax Total</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(inv.taxTotalAmount, inv.currency)) + "</dd>" +
        "<dt>Grand Total</dt><dd class=\"money\" style=\"font-size:16px;\">" + fmt.escapeHtml(fmt.formatMoney(inv.grandTotalAmount, inv.currency)) + "</dd>" +
        "<dt>Due Date</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(inv.dueDate)) + "</dd>" +
        "</div>";

      ui.renderTable(linesEl, [
        { label: "#", className: "num", render: (l) => fmt.escapeHtml(l.lineNumber) },
        { label: "Type", render: (l) => fmt.escapeHtml(l.lineType) },
        { label: "Description", render: (l) => fmt.escapeHtml(l.description) },
        { label: "Billable Qty", className: "num text-right", render: (l) => fmt.escapeHtml(fmt.formatQuantity(l.billableQuantity)) },
        { label: "Net Amount", className: "money text-right", render: (l) => fmt.escapeHtml(fmt.formatMoney(l.netAmount, l.currency)) }
      ], trace.lines, "No line items", "No invoice lines attached.");

      const taxHtml = (trace.taxLines || []).map((t) =>
        '<div>' + fmt.escapeHtml(t.taxName || t.taxRuleCode || "Tax") + ' (<span class="num">' + fmt.escapeHtml(t.ratePercent) + '%</span>): <strong class="money">' + fmt.escapeHtml(fmt.formatMoney(t.taxAmount, inv.currency)) + "</strong></div>"
      ).join("") || '<div class="text-muted">No tax lines applied.</div>';

      const credHtml = (credits || []).map((c) =>
        '<div>Applied Credit: <strong class="money">' + fmt.escapeHtml(fmt.formatMoney(c.appliedAmount, c.currency)) + "</strong> · " + ui.statusBadge(c.status) + "</div>"
      ).join("") || '<div class="text-muted">No credits applied.</div>';
      taxCredEl.innerHTML = taxHtml + '<hr style="border:none;border-top:1px solid var(--border-subtle);margin:10px 0;"/>' + credHtml;

      if (payOverview && payOverview.summary) {
        const s = payOverview.summary;
        payEl.innerHTML = '<div class="mf-dl">' +
          "<dt>Settlement Status</dt><dd>" + ui.statusBadge(s.paymentStatus) + "</dd>" +
          "<dt>Credits Applied</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(s.appliedCreditTotal, s.currency)) + "</dd>" +
          "<dt>Settled Paid</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(s.settledPaidAmount, s.currency)) + "</dd>" +
          "<dt>Outstanding Balance</dt><dd class=\"money\"><strong>" + fmt.escapeHtml(fmt.formatMoney(s.outstandingAmount, s.currency)) + "</strong></dd>" +
          "</div>";
      } else {
        payEl.innerHTML = '<div class="text-muted">Finalized invoice awaiting payment summary.</div>';
      }

      const cnRows = (notes.content || []).map((n) => '<div>Credit Note <span class="mono">' + fmt.escapeHtml(n.creditNoteNumber || fmt.shortId(n.id)) + "</span> · " + ui.statusBadge(n.status) + ' · <span class="money">' + fmt.escapeHtml(fmt.formatMoney(n.totalAmount, n.currency)) + "</span></div>").join("");
      const dpRows = (disputes.content || []).map((d) => '<div>Dispute <span class="mono">' + fmt.escapeHtml(fmt.shortId(d.id)) + "</span> · " + ui.statusBadge(d.status) + " · " + fmt.escapeHtml(d.category) + "</div>").join("");
      cnDispEl.innerHTML = (cnRows + dpRows) || '<div class="text-muted">No credit notes or disputes recorded on this invoice.</div>';

      ui.renderTable(histEl, [
        { label: "Event", render: (h) => fmt.escapeHtml(h.eventType) },
        { label: "Actor", render: (h) => fmt.escapeHtml(h.actorIdentity || "system") },
        { label: "Timestamp", render: (h) => fmt.formatUtc(h.occurredAt || h.createdAt) }
      ], history.content, "No history", "No invoice history entries.");
    } catch (err) {
      ui.showError(headerEl, err, loadInvoice);
    }
  }

  finBtn?.addEventListener("click", async () => {
    const ok = await ui.confirmAction({
      title: "Finalize Draft Invoice",
      body: "Finalizing locks totals permanently, assigns sequential invoice number, and triggers settlement.",
      confirmLabel: "Finalize"
    });
    if (!ok) return;
    try {
      await api.post("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/finalize", {});
      ui.toast("Invoice finalized.", "success");
      loadInvoice();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  document.getElementById("apply-credit-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const raw = document.getElementById("apply-credit-amt").value.trim();
    try {
      await api.post("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/credits/apply", {
        requestedAmount: raw || null,
        reason: "Admin credit application"
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("credapply") } });
      ui.toast("Credit applied to invoice.", "success");
      loadInvoice();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  document.getElementById("admin-pay-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const raw = document.getElementById("admin-pay-amt").value.trim();
    try {
      const p = await api.post("/api/v1/payments/invoices/" + encodeURIComponent(invoiceId) + "/pay", {
        amount: raw || null,
        reason: "Admin payment initiation (Mock PSP Sandbox)"
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("pay") } });
      ui.toast("Payment status: " + p.status, p.status === "SUCCEEDED" ? "success" : "info");
      loadInvoice();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  document.getElementById("print-invoice-btn")?.addEventListener("click", () => window.print());
  loadInvoice();
});
