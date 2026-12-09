document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const canBilling = document.querySelector('meta[name="mf-can-billing"]')?.content === "true";
  const custSelect = document.getElementById("cred-cust-select");
  const custUuid = document.getElementById("cred-cust-uuid");
  const acctSumEl = document.getElementById("cred-accounts-summary");
  const ledgerEl = document.getElementById("cred-ledger-table");
  const notesEl = document.getElementById("cred-notes-table");
  const dispEl = document.getElementById("cred-disputes-table");
  const grantErr = document.getElementById("cred-grant-err");

  function selectedCustomerId() {
    return (custUuid.value || custSelect.value || "").trim();
  }

  async function populateCustomers() {
    const params = new URLSearchParams(window.location.search);
    if (params.get("customerId")) custUuid.value = params.get("customerId");
    try {
      const resp = await api.get("/api/v1/reporting/customers", { size: 50 });
      custSelect.innerHTML = '<option value="">-- Choose tracked customer --</option>' +
        (resp.content || []).map((c) => '<option value="' + fmt.escapeHtml(c.customerId) + '">' + fmt.escapeHtml(c.customerId + " (" + c.paymentStanding + ")") + "</option>").join("");
      if (!custUuid.value && resp.content && resp.content.length > 0) {
        custUuid.value = resp.content[0].customerId;
      }
      if (custUuid.value) loadCustomerCredits();
    } catch (ignored) {
    }
  }

  async function loadCustomerCredits() {
    const cid = selectedCustomerId();
    if (!cid) {
      ui.showEmpty(acctSumEl, "Select customer", "Pick or paste a Customer UUID to inspect credit accounts.");
      return;
    }
    try {
      const [summary, ledger] = await Promise.all([
        api.get("/api/v1/customers/" + encodeURIComponent(cid) + "/credits"),
        api.get("/api/v1/customers/" + encodeURIComponent(cid) + "/credits/ledger", { size: 25 })
      ]);

      const accts = summary.accounts || [];
      if (accts.length === 0) {
        ui.showEmpty(acctSumEl, "No credit accounts", "Issue a credit grant to open a currency-specific ledger account.");
      } else {
        acctSumEl.innerHTML = '<div class="mf-grid mf-grid-3">' + accts.map((a) =>
          '<div class="mf-card"><div class="mf-kpi-label">' + fmt.escapeHtml(a.currency) + " Credit Account · " + ui.statusBadge(a.status) + '</div>' +
          '<div class="mf-kpi-value money">' + fmt.escapeHtml(fmt.formatMoney(a.availableBalanceAmount, a.currency)) + "</div>" +
          '<div class="mf-kpi-meta">Granted: ' + fmt.escapeHtml(fmt.formatMoney(a.grantedTotalAmount, a.currency)) + " · Applied: " + fmt.escapeHtml(fmt.formatMoney(a.appliedTotalAmount, a.currency)) + "</div></div>"
        ).join("") + "</div>";
      }

      ui.renderTable(ledgerEl, [
        { label: "Type", render: (e) => fmt.escapeHtml(e.transactionType) },
        { label: "Delta", className: "money text-right", render: (e) => fmt.escapeHtml(fmt.formatMoney(e.signedWalletDelta, e.currency)) },
        { label: "Balance After", className: "money text-right", render: (e) => fmt.escapeHtml(fmt.formatMoney(e.balanceAfter, e.currency)) },
        { label: "Time", render: (e) => fmt.formatUtc(e.effectiveAt || e.createdAt) }
      ], ledger.content, "No ledger movements", "Append-only ledger entries appear here.");
    } catch (err) {
      ui.showError(acctSumEl, err, loadCustomerCredits);
    }
  }

  async function loadOrgNotesAndDisputes() {
    try {
      const [notes, disputes, lateAdjs] = await Promise.all([
        api.get("/api/v1/credit-notes", { size: 20 }),
        api.get("/api/v1/disputes", { size: 20 }),
        api.get("/api/v1/late-event-adjustments", { size: 20 }).catch(() => ({ content: [] }))
      ]);

      ui.renderTable(notesEl, [
        { label: "Number", render: (n) => '<span class="mono">' + fmt.escapeHtml(n.creditNoteNumber || fmt.shortId(n.id)) + "</span>" },
        { label: "Settlement", render: (n) => fmt.escapeHtml(n.settlementType) },
        { label: "Total", className: "money text-right", render: (n) => fmt.escapeHtml(fmt.formatMoney(n.totalAmount, n.currency)) },
        { label: "Status", render: (n) => ui.statusBadge(n.status) },
        {
          label: "Action",
          render: (n) => {
            if (!canBilling) return "—";
            if (n.status === "DRAFT") return '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm cn-approve" data-id="' + fmt.escapeHtml(n.id) + '">Approve</button>';
            if (n.status === "APPROVED") return '<button type="button" class="mf-btn mf-btn-primary mf-btn-sm cn-finalize" data-id="' + fmt.escapeHtml(n.id) + '">Finalize</button>';
            return "—";
          }
        }
      ], notes.content, "No credit notes", "No credit notes issued for this organization.");

      notesEl.querySelectorAll(".cn-approve").forEach((b) => b.addEventListener("click", async () => {
        try {
          await api.post("/api/v1/credit-notes/" + encodeURIComponent(b.dataset.id) + "/approve", { comment: "Approved via Admin Console" });
          ui.toast("Credit note approved.", "success");
          loadOrgNotesAndDisputes();
        } catch (e) { ui.toast(e.message, "error"); }
      }));

      notesEl.querySelectorAll(".cn-finalize").forEach((b) => b.addEventListener("click", async () => {
        try {
          await api.post("/api/v1/credit-notes/" + encodeURIComponent(b.dataset.id) + "/finalize", {}, { headers: { "Idempotency-Key": api.newIdempotencyKey("cnfin") } });
          ui.toast("Credit note finalized.", "success");
          loadOrgNotesAndDisputes();
          loadCustomerCredits();
        } catch (e) { ui.toast(e.message, "error"); }
      }));

      const combined = (disputes.content || []).map((d) => ({
        kind: "DISPUTE",
        id: d.id,
        ref: d.invoiceId,
        status: d.status,
        detail: d.category
      })).concat((lateAdjs.content || []).map((a) => ({
        kind: "LATE_ADJ",
        id: a.id,
        ref: a.originalInvoiceId,
        status: a.status,
        detail: fmt.formatMoney(a.netTotalDelta, a.currency)
      })));

      ui.renderTable(dispEl, [
        { label: "Kind", render: (r) => fmt.escapeHtml(r.kind) },
        { label: "Invoice", render: (r) => '<a href="/admin/invoices/' + encodeURIComponent(r.ref) + '" class="mono">' + fmt.escapeHtml(fmt.shortId(r.ref)) + "</a>" },
        { label: "Detail", render: (r) => fmt.escapeHtml(r.detail) },
        { label: "Status", render: (r) => ui.statusBadge(r.status) }
      ], combined, "No disputes or late adjustments", "Clean billing audit log.");
    } catch (err) {
      ui.showError(notesEl, err, loadOrgNotesAndDisputes);
    }
  }

  custSelect?.addEventListener("change", () => { if (custSelect.value) { custUuid.value = custSelect.value; loadCustomerCredits(); } });
  document.getElementById("cred-load-btn")?.addEventListener("click", loadCustomerCredits);
  document.getElementById("cred-expire-btn")?.addEventListener("click", async () => {
    try {
      const res = await api.post("/api/v1/credits/expirations/run");
      ui.toast("Expiration pass completed (" + res.expiredGrantsCount + " grants expired).", "success");
      loadCustomerCredits();
    } catch (err) { ui.toast(err.message, "error"); }
  });

  document.getElementById("cred-grant-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    grantErr.innerHTML = "";
    const cid = selectedCustomerId();
    if (!cid) { grantErr.innerHTML = ui.formatApiErrorHtml({ title: "Customer required", message: "Select a Customer UUID first." }); return; }
    try {
      await api.post("/api/v1/customers/" + encodeURIComponent(cid) + "/credits/grants", {
        currency: document.getElementById("cg-currency").value,
        amount: document.getElementById("cg-amount").value.trim(),
        category: document.getElementById("cg-cat").value,
        reason: document.getElementById("cg-reason").value.trim(),
        fundingConfirmed: document.getElementById("cg-cat").value === "PURCHASED"
      }, { headers: { "Idempotency-Key": api.newIdempotencyKey("grant") } });
      ui.toast("Credit grant posted to ledger.", "success");
      loadCustomerCredits();
    } catch (err) {
      grantErr.innerHTML = ui.formatApiErrorHtml(err);
    }
  });

  populateCustomers();
  loadOrgNotesAndDisputes();
});
