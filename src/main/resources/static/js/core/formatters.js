/**
 * MeterFlow display formatters strictly preserving server-calculated decimal precision.
 * Zero JavaScript floating-point financial arithmetic is performed.
 */
window.MeterFlowFmt = (function () {
  const CURRENCY_SYMBOLS = {
    BDT: "৳",
    USD: "$"
  };

  function escapeHtml(value) {
    if (value === null || value === undefined) return "";
    return String(value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function formatMoney(amount, currency) {
    if (amount === null || amount === undefined || amount === "") {
      return "—";
    }
    const raw = String(amount).trim();
    const neg = raw.startsWith("-");
    const absRaw = neg ? raw.slice(1) : raw;
    const parts = absRaw.split(".");
    const intPart = parts[0].replace(/\B(?=(\d{3})+(?!\d))/g, ",");
    const frac = parts.length > 1 ? "." + parts[1].slice(0, 4).padEnd(2, "0") : ".00";
    const symbol = CURRENCY_SYMBOLS[currency] || (currency ? currency + " " : "");
    return (neg ? "-" : "") + symbol + " " + intPart + frac + (currency ? " " + currency : "");
  }

  function formatQuantity(val, unit) {
    if (val === null || val === undefined || val === "") return "—";
    const parts = String(val).trim().split(".");
    const intPart = parts[0].replace(/\B(?=(\d{3})+(?!\d))/g, ",");
    const frac = parts.length > 1 && /[1-9]/.test(parts[1]) ? "." + parts[1].replace(/0+$/, "") : "";
    return intPart + frac + (unit ? " " + unit : "");
  }

  function formatPercent(val) {
    if (val === null || val === undefined || val === "") return "—";
    return String(val) + "%";
  }

  function formatUtc(iso) {
    if (!iso) return "—";
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return String(iso);
    return d.toISOString().replace("T", " ").slice(0, 19) + " UTC";
  }

  function formatUtcDate(iso) {
    if (!iso) return "—";
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return String(iso);
    return d.toISOString().slice(0, 10) + " UTC";
  }

  function shortId(uuid) {
    if (!uuid) return "—";
    const s = String(uuid);
    return s.length > 12 ? s.slice(0, 8) + "…" + s.slice(-4) : s;
  }

  return {
    escapeHtml,
    formatMoney,
    formatQuantity,
    formatPercent,
    formatUtc,
    formatUtcDate,
    shortId
  };
})();
