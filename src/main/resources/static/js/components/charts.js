/**
 * Accessible zero-dependency Canvas bar chart with screen-reader <table> fallback.
 */
window.MeterFlowCharts = (function () {
  const { escapeHtml } = window.MeterFlowFmt;

  function renderBarChart(container, labels, values, unitLabel = "") {
    if (!container) return;
    if (!labels || labels.length === 0) {
      container.innerHTML = '<div class="mf-empty-state">No chart data available for this selection.</div>';
      return;
    }

    container.innerHTML = "";
    const wrap = document.createElement("div");
    wrap.className = "mf-chart-box";

    const canvas = document.createElement("canvas");
    canvas.className = "mf-chart-canvas";
    canvas.setAttribute("role", "img");
    canvas.setAttribute("aria-label", "Usage and financial summary chart");
    wrap.appendChild(canvas);

    // Accessible screen-reader data table
    const srTable = document.createElement("table");
    srTable.className = "sr-only";
    srTable.innerHTML = "<thead><tr><th>Label</th><th>Value</th></tr></thead><tbody>" +
      labels.map((lbl, idx) => "<tr><td>" + escapeHtml(lbl) + "</td><td>" + escapeHtml(values[idx]) + " " + escapeHtml(unitLabel) + "</td></tr>").join("") +
      "</tbody>";
    wrap.appendChild(srTable);
    container.appendChild(wrap);

    const dpr = window.devicePixelRatio || 1;
    const width = Math.max(320, container.clientWidth || 560);
    const height = 220;
    canvas.width = width * dpr;
    canvas.height = height * dpr;
    canvas.style.width = width + "px";
    canvas.style.height = height + "px";

    const ctx = canvas.getContext("2d");
    ctx.scale(dpr, dpr);

    const numeric = values.map((v) => Number(v) || 0);
    const maxVal = Math.max(1, ...numeric);
    const count = labels.length;
    const plotW = width - 56 - 16;
    const slotW = plotW / count;
    // Horizontal character budget per label (11px font ≈ 6.2px/char). When a
    // single row cannot fit a readable label, labels alternate between two rows
    // so each label gets twice the horizontal room — never overlapping.
    const hChars = Math.max(3, Math.floor((slotW - 8) / 6.2));
    const staggered = hChars < 12;
    const maxChars = staggered ? Math.max(6, Math.floor((slotW * 2 - 10) / 6.2)) : hChars;
    const pad = { top: 20, right: 16, bottom: staggered ? 46 : 40, left: 56 };
    const plotH = height - pad.top - pad.bottom;

    ctx.clearRect(0, 0, width, height);
    ctx.strokeStyle = "#E2E8F0";
    ctx.fillStyle = "#64748B";
    ctx.font = "11px -apple-system, BlinkMacSystemFont, sans-serif";

    for (let i = 0; i <= 4; i++) {
      const y = pad.top + (plotH * i) / 4;
      ctx.beginPath();
      ctx.moveTo(pad.left, y);
      ctx.lineTo(width - pad.right, y);
      ctx.stroke();

      const tick = (maxVal * (4 - i)) / 4;
      ctx.textAlign = "right";
      ctx.fillText(tick >= 1000 ? Math.round(tick).toLocaleString() : tick.toFixed(tick % 1 === 0 ? 0 : 2), pad.left - 8, y + 4);
    }

    const barW = Math.min(44, Math.max(12, slotW * 0.56));

    labels.forEach((lbl, idx) => {
      const val = Math.max(0, numeric[idx]);
      const barH = (val / maxVal) * plotH;
      const x = pad.left + idx * slotW + (slotW - barW) / 2;
      const y = pad.top + plotH - barH;

      ctx.fillStyle = "#1E40AF";
      if (typeof ctx.roundRect === "function") {
        ctx.beginPath();
        ctx.roundRect(x, y, barW, Math.max(barH, 2), [4, 4, 0, 0]);
        ctx.fill();
      } else {
        ctx.fillRect(x, y, barW, Math.max(barH, 2));
      }

      // Value label above the bar (only when it fits comfortably).
      if (barW >= 26) {
        ctx.fillStyle = "#334155";
        ctx.textAlign = "center";
        const valueLabel = val >= 1000 ? Math.round(val).toLocaleString() : String(val);
        if (ctx.measureText(valueLabel).width <= slotW - 4) {
          ctx.fillText(valueLabel, x + barW / 2, y - 6);
        }
      }

      ctx.fillStyle = "#475569";
      const text = String(lbl);
      const shortLbl = text.length > maxChars ? text.slice(0, maxChars - 1) + "…" : text;
      ctx.textAlign = "center";
      const labelY = staggered && idx % 2 === 1 ? height - 29 : height - 13;
      ctx.fillText(shortLbl, x + barW / 2, labelY);
    });
  }

  return { renderBarChart };
})();
