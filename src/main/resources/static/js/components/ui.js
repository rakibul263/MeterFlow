/**
 * Reusable accessible UI components: StatusBadge, DataTable, Pagination, Empty/Error/Loading States,
 * Toasts, ConfirmDialog, SecretModal, DetailModal, and Validation Banner helpers.
 */
window.MeterFlowUi = (function () {
  const { escapeHtml } = window.MeterFlowFmt;

  const STATUS_CLASSES = {
    ACTIVE: "mf-badge-success",
    PUBLISHED: "mf-badge-success",
    FINALIZED: "mf-badge-success",
    SUCCEEDED: "mf-badge-success",
    COMPLETED: "mf-badge-success",
    PAID: "mf-badge-success",
    RESOLVED: "mf-badge-success",
    READ: "mf-badge-neutral",
    UNREAD: "mf-badge-info",

    TRIALING: "mf-badge-info",
    PROCESSING: "mf-badge-info",
    UNDER_REVIEW: "mf-badge-info",
    PARTIALLY_PAID: "mf-badge-info",

    DRAFT: "mf-badge-warning",
    PENDING: "mf-badge-warning",
    PAST_DUE: "mf-badge-warning",
    PAUSED: "mf-badge-warning",
    RETRY_SCHEDULED: "mf-badge-warning",
    REQUIRES_REVIEW: "mf-badge-warning",
    OPEN: "mf-badge-warning",
    PENDING_APPROVAL: "mf-badge-warning",
    GRACE: "mf-badge-warning",

    FAILED: "mf-badge-danger",
    FAILED_PERMANENTLY: "mf-badge-danger",
    SUSPENDED: "mf-badge-danger",
    REJECTED: "mf-badge-danger",
    VOIDED: "mf-badge-neutral",
    CANCELLED: "mf-badge-neutral",
    EXPIRED: "mf-badge-neutral",
    ARCHIVED: "mf-badge-neutral",
    DEACTIVATED: "mf-badge-neutral",
    FROZEN: "mf-badge-danger"
  };

  function statusBadge(status) {
    const label = status ? String(status) : "UNKNOWN";
    const cls = STATUS_CLASSES[label.toUpperCase()] || "mf-badge-neutral";
    return '<span class="mf-badge ' + cls + '">' + escapeHtml(label) + "</span>";
  }

  function showLoading(container, rows = 4) {
    if (!container) return;
    let html = '<div class="mf-loading-state" role="status" aria-live="polite"><span class="sr-only">Loading data</span>';
    for (let i = 0; i < rows; i++) {
      html += '<div class="mf-skeleton" style="width:' + (95 - i * 8) + '%"></div>';
    }
    html += "</div>";
    container.innerHTML = html;
  }

  function showEmpty(container, title, message, actionHtml = "") {
    if (!container) return;
    container.innerHTML =
      '<div class="mf-empty-state">' +
      "<strong>" + escapeHtml(title) + "</strong>" +
      '<p class="text-secondary" style="margin:6px 0 0;">' + escapeHtml(message) + "</p>" +
      (actionHtml ? '<div style="margin-top:12px;">' + actionHtml + "</div>" : "") +
      "</div>";
  }

  function showError(container, err, onRetry) {
    if (!container) return;
    const msg = (err && err.message) ? err.message : "Unable to load data.";
    const retryBtnId = "mf-retry-" + Math.random().toString(36).slice(2, 8);
    container.innerHTML =
      '<div class="mf-error-state" role="alert">' +
      "<strong>Could not load view</strong>" +
      '<p class="text-secondary" style="margin:6px 0 0;">' + escapeHtml(msg) + "</p>" +
      (onRetry ? '<div style="margin-top:12px;"><button type="button" class="mf-btn mf-btn-secondary mf-btn-sm" id="' + retryBtnId + '">Retry</button></div>' : "") +
      "</div>";
    if (onRetry) {
      const btn = document.getElementById(retryBtnId);
      if (btn) btn.addEventListener("click", onRetry);
    }
  }

  function renderTable(container, columns, rows, emptyTitle, emptyMsg) {
    if (!container) return;
    if (!rows || rows.length === 0) {
      showEmpty(container, emptyTitle || "No records found", emptyMsg || "Adjust filters or create a new record.");
      return;
    }
    let html = '<div class="mf-table-wrap"><table class="mf-table"><thead><tr>';
    columns.forEach((col) => {
      html += '<th scope="col"' + (col.className ? ' class="' + col.className + '"' : "") + ">" + escapeHtml(col.label) + "</th>";
    });
    html += "</tr></thead><tbody>";
    rows.forEach((row) => {
      html += "<tr>";
      columns.forEach((col) => {
        const val = typeof col.render === "function" ? col.render(row) : escapeHtml(row[col.key]);
        html += "<td" + (col.className ? ' class="' + col.className + '"' : "") + ">" + (val !== undefined ? val : "—") + "</td>";
      });
      html += "</tr>";
    });
    html += "</tbody></table></div>";
    container.innerHTML = html;
  }

  function renderPagination(container, pageMeta, onPageChange) {
    if (!container || !pageMeta) return;
    const totalPages = pageMeta.totalPages || 0;
    const num = pageMeta.number || 0;
    const totalElements = pageMeta.totalElements || 0;
    if (totalElements === 0) {
      container.innerHTML = "";
      return;
    }
    const prevId = "mf-pg-prev-" + Math.random().toString(36).slice(2, 7);
    const nextId = "mf-pg-next-" + Math.random().toString(36).slice(2, 7);
    container.innerHTML =
      '<div class="mf-pagination">' +
      "<span>Showing page <strong>" + (num + 1) + "</strong> of <strong>" + Math.max(1, totalPages) + "</strong> (" + totalElements + " total)</span>" +
      '<div class="mf-pagination-controls">' +
      '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm" id="' + prevId + '"' + (!pageMeta.hasPrevious ? " disabled" : "") + ">Previous</button>" +
      '<button type="button" class="mf-btn mf-btn-secondary mf-btn-sm" id="' + nextId + '"' + (!pageMeta.hasNext ? " disabled" : "") + ">Next</button>" +
      "</div></div>";
    const prev = document.getElementById(prevId);
    const next = document.getElementById(nextId);
    if (prev && pageMeta.hasPrevious) prev.addEventListener("click", () => onPageChange(num - 1));
    if (next && pageMeta.hasNext) next.addEventListener("click", () => onPageChange(num + 1));
  }

  function toast(message, type = "info") {
    const region = document.getElementById("mf-toast-region");
    if (!region) return;
    const el = document.createElement("div");
    el.className = "mf-toast " + (type === "error" ? "is-error" : type === "success" ? "is-success" : "");
    el.setAttribute("role", "status");
    el.textContent = message;
    region.appendChild(el);
    setTimeout(() => el.remove(), 5000);
  }

  function confirmAction({ title, body, confirmLabel = "Confirm", danger = false }) {
    return new Promise((resolve) => {
      const dlg = document.getElementById("mf-confirm-dialog");
      if (!dlg) {
        resolve(window.confirm(body));
        return;
      }
      dlg.querySelector("[data-confirm-title]").textContent = title || "Confirm Action";
      dlg.querySelector("[data-confirm-body]").textContent = body || "Proceed?";
      const yesBtn = dlg.querySelector("[data-confirm-yes]");
      const noBtn = dlg.querySelector("[data-confirm-no]");
      yesBtn.textContent = confirmLabel;
      yesBtn.className = "mf-btn " + (danger ? "mf-btn-danger" : "mf-btn-primary");

      const cleanup = (result) => {
        yesBtn.removeEventListener("click", onYes);
        noBtn.removeEventListener("click", onNo);
        dlg.removeEventListener("cancel", onCancel);
        if (dlg.open) dlg.close();
        resolve(result);
      };
      const onYes = () => cleanup(true);
      const onNo = () => cleanup(false);
      const onCancel = (e) => { e.preventDefault(); cleanup(false); };

      yesBtn.addEventListener("click", onYes);
      noBtn.addEventListener("click", onNo);
      dlg.addEventListener("cancel", onCancel);
      dlg.showModal();
      yesBtn.focus();
    });
  }

  function showSecretOnce(secretValue, notice) {
    const dlg = document.getElementById("mf-secret-dialog");
    if (!dlg) return;
    dlg.querySelector("[data-secret-value]").textContent = secretValue;
    dlg.querySelector("[data-secret-notice]").textContent = notice || "Copy this signing secret now. It will not be shown again.";
    const copyBtn = dlg.querySelector("[data-secret-copy]");
    const closeBtn = dlg.querySelector("[data-secret-close]");
    copyBtn.onclick = () => {
      navigator.clipboard?.writeText(secretValue).then(() => toast("Signing secret copied to clipboard.", "success"));
    };
    closeBtn.onclick = () => dlg.close();
    dlg.showModal();
  }

  function showDetailModal(title, htmlBody) {
    const dlg = document.getElementById("mf-detail-dialog");
    if (!dlg) return;
    dlg.querySelector("[data-detail-title]").textContent = title;
    dlg.querySelector("[data-detail-body]").innerHTML = htmlBody;
    dlg.querySelector("[data-detail-close]").onclick = () => dlg.close();
    dlg.showModal();
  }

  function formatApiErrorHtml(err) {
    let html = '<div class="mf-alert mf-alert-danger" role="alert"><strong>' + escapeHtml((err && err.title) || "Action failed") + "</strong>";
    html += "<div>" + escapeHtml((err && err.message) || "Unexpected error") + "</div>";
    if (err && Array.isArray(err.fieldErrors) && err.fieldErrors.length > 0) {
      html += '<ul style="margin:6px 0 0;padding-left:18px;">';
      err.fieldErrors.forEach((fe) => {
        html += "<li><code>" + escapeHtml(fe.field) + "</code>: " + escapeHtml(fe.message) + "</li>";
      });
      html += "</ul>";
    }
    html += "</div>";
    return html;
  }

  return {
    statusBadge,
    showLoading,
    showEmpty,
    showError,
    renderTable,
    renderPagination,
    toast,
    confirmAction,
    showSecretOnce,
    showDetailModal,
    formatApiErrorHtml
  };
})();
