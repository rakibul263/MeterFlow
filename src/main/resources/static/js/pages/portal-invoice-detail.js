document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const root = document.getElementById("page-content");
  const invoiceId = root?.getAttribute("data-invoice-id");
  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";

  const bannerEl = document.getElementById("pi-banner");
  const headerEl = document.getElementById("pi-header");
  const linesEl = document.getElementById("pi-lines-table");
  const taxCredEl = document.getElementById("pi-tax-credits");
  const paySumEl = document.getElementById("pi-payment-summary");
  const payBox = document.getElementById("pi-pay-box");
  const payErr = document.getElementById("pi-pay-err");
  const dispCard = document.getElementById("pi-dispute-card");
  const dispErr = document.getElementById("pi-dispute-err");

  function isPositiveDecimalString(val) {
    if (val === null || val === undefined) return false;
    const s = String(val).trim();
    return s !== "" && !s.startsWith("-") && !/^0+(\.0+)?$/.test(s);
  }

  async function loadDetail() {
    if (!invoiceId) return;
    try {
      const [trace, payOverview, credits] = await Promise.all([
        api.get("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/trace"),
        api.get("/api/v1/payments/invoices/" + encodeURIComponent(invoiceId) + "/summary").catch(() => null),
        api.get("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/credits").catch(() => [])
      ]);

      const inv = trace.invoice;
      bannerEl.innerHTML = inv.status === "FINALIZED"
        ? '<div class="mf-alert mf-alert-info mf-section"><strong>FINALIZED INVOICE</strong> — Official statement issued ' + fmt.escapeHtml(fmt.formatUtcDate(inv.finalizedAt || inv.issueDate)) + ".</div>"
        : '<div class="mf-alert mf-alert-warning mf-section"><strong>DRAFT STATEMENT</strong> — Not yet finalized for settlement.</div>';

      headerEl.innerHTML = '<div class="mf-dl">' +
        "<dt>Invoice Number</dt><dd class=\"mono\">" + fmt.escapeHtml(inv.invoiceNumber || "(Draft)") + "</dd>" +
        "<dt>Status</dt><dd>" + ui.statusBadge(inv.status) + "</dd>" +
        "<dt>Period (UTC)</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(inv.billingPeriodStart) + " → " + fmt.formatUtcDate(inv.billingPeriodEnd)) + "</dd>" +
        "<dt>Due Date</dt><dd>" + fmt.escapeHtml(fmt.formatUtcDate(inv.dueDate)) + "</dd>" +
        "<dt>Subtotal</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(inv.subtotalAmount, inv.currency)) + "</dd>" +
        "<dt>Tax Total</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(inv.taxTotalAmount, inv.currency)) + "</dd>" +
        "<dt>Grand Total</dt><dd class=\"money\" style=\"font-size:16px;\">" + fmt.escapeHtml(fmt.formatMoney(inv.grandTotalAmount, inv.currency)) + "</dd>" +
        "</div>";

      ui.renderTable(linesEl, [
        { label: "#", className: "num", render: (l) => fmt.escapeHtml(l.lineNumber) },
        { label: "Description", render: (l) => fmt.escapeHtml(l.description) },
        { label: "Billable Qty", className: "num text-right", render: (l) => fmt.escapeHtml(fmt.formatQuantity(l.billableQuantity)) },
        { label: "Net Amount", className: "money text-right", render: (l) => fmt.escapeHtml(fmt.formatMoney(l.netAmount, l.currency)) }
      ], trace.lines, "No lines", "No line items found.");

      const taxHtml = (trace.taxLines || []).map((t) =>
        "<div>" + fmt.escapeHtml(t.taxName || t.taxRuleCode) + ' (<span class="num">' + fmt.escapeHtml(t.ratePercent) + '%</span>): <strong class="money">' + fmt.escapeHtml(fmt.formatMoney(t.taxAmount, inv.currency)) + "</strong></div>"
      ).join("") || '<div class="text-muted">No tax lines applied.</div>';
      const credHtml = (credits || []).map((c) =>
        '<div>Applied Prepaid Credit: <strong class="money">' + fmt.escapeHtml(fmt.formatMoney(c.appliedAmount, c.currency)) + "</strong> · " + ui.statusBadge(c.status) + "</div>"
      ).join("") || '<div class="text-muted">No credits applied.</div>';
      taxCredEl.innerHTML = taxHtml + '<hr style="border:none;border-top:1px solid var(--border-subtle);margin:10px 0;"/>' + credHtml;

      const s = payOverview && payOverview.summary;
      if (s) {
        paySumEl.innerHTML = '<div class="mf-dl">' +
          "<dt>Payment Status</dt><dd>" + ui.statusBadge(s.paymentStatus) + "</dd>" +
          "<dt>Paid So Far</dt><dd class=\"money\">" + fmt.escapeHtml(fmt.formatMoney(s.settledPaidAmount, s.currency)) + "</dd>" +
          "<dt>Outstanding Payable</dt><dd class=\"money\" style=\"font-size:16px;\"><strong>" + fmt.escapeHtml(fmt.formatMoney(s.outstandingAmount, s.currency)) + "</strong></dd>" +
          "</div>";
        if (payBox) payBox.hidden = !(canBilling && inv.status === "FINALIZED" && isPositiveDecimalString(s.outstandingAmount));
      } else {
        paySumEl.innerHTML = '<div class="text-muted">Finalized invoice awaiting payment calculation.</div>';
        if (payBox) payBox.hidden = true;
      }

      if (dispCard) dispCard.hidden = !(canBilling && inv.status === "FINALIZED");
    } catch (err) {
      ui.showError(headerEl, err, loadDetail);
    }
  }

  document.getElementById("pi-pay-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    payErr.innerHTML = "";
    const amt = document.getElementById("pi-pay-amt").value.trim();
    try {
      const p = await api.post("/api/v1/payments/invoices/" + encodeURIComponent(invoiceId) + "/pay", {
        amount: amt || null,
        reason: "Customer Portal settlement (Sandbox)"
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("ppay") } });
      ui.toast("Payment outcome: " + p.status, p.status === "SUCCEEDED" ? "success" : "info");
      loadDetail();
    } catch (err) { payErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("pi-dispute-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    dispErr.innerHTML = "";
    try {
      await api.post("/api/v1/invoices/" + encodeURIComponent(invoiceId) + "/disputes", {
        category: document.getElementById("pd-cat").value,
        explanation: document.getElementById("pd-exp").value.trim()
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("disp") } });
      document.getElementById("pi-dispute-form").reset();
      ui.toast("Dispute submitted for finance review.", "success");
    } catch (err) { dispErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("pi-print-btn")?.addEventListener("click", () => window.print());
  loadDetail();
});
