/**
 * Centralized MeterFlow REST API Client.
 * Uses server HttpOnly session cookies + Synchronizer CSRF tokens (zero tokens in localStorage),
 * parses RFC 9457 Problem Details, supports read-only retries, and cancels obsolete reads via AbortController.
 */
window.MeterFlowApi = (function () {
  const activeControllers = new Map();

  function getMeta(name) {
    const el = document.querySelector('meta[name="' + name + '"]');
    return el ? el.getAttribute("content") : "";
  }

  function getContext() {
    return {
      orgId: getMeta("mf-org-id") || "",
      customerId: getMeta("mf-customer-id") || "",
      csrfToken: getMeta("_csrf") || "",
      csrfHeader: getMeta("_csrf_header") || "X-CSRF-TOKEN",
      workspace: getMeta("mf-workspace") || "PORTAL"
    };
  }

  function buildQuery(params) {
    if (!params) return "";
    const qs = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== "") {
        qs.append(k, String(v));
      }
    });
    const out = qs.toString();
    return out ? "?" + out : "";
  }

  async function request(url, options = {}) {
    const method = (options.method || "GET").toUpperCase();
    const ctx = getContext();
    const abortKey = options.abortKey;
    if (abortKey && activeControllers.has(abortKey)) {
      activeControllers.get(abortKey).abort();
    }

    const controller = new AbortController();
    if (abortKey) activeControllers.set(abortKey, controller);

    const timeoutMs = options.timeoutMs || 15000;
    const timer = setTimeout(() => controller.abort(), timeoutMs);

    const headers = new Headers(options.headers || {});
    headers.set("Accept", "application/json");
    if (ctx.orgId && !headers.has("X-Organization-Id")) {
      headers.set("X-Organization-Id", ctx.orgId);
    }
    if (method !== "GET" && method !== "HEAD" && method !== "OPTIONS") {
      if (ctx.csrfToken) {
        headers.set(ctx.csrfHeader, ctx.csrfToken);
      }
      if (options.body !== undefined && !headers.has("Content-Type")) {
        headers.set("Content-Type", "application/json");
      }
    }

    const fetchOpts = {
      method,
      headers,
      credentials: "same-origin",
      signal: controller.signal
    };
    if (options.body !== undefined) {
      fetchOpts.body = typeof options.body === "string" ? options.body : JSON.stringify(options.body);
    }

    const maxAttempts = method === "GET" && options.retryRead !== false ? 2 : 1;
    let lastError = null;

    try {
      for (let attempt = 1; attempt <= maxAttempts; attempt++) {
        try {
          const resp = await fetch(url, fetchOpts);

          if (resp.redirected && resp.url && (resp.url.includes("/login") || resp.url.includes("/session-expired"))) {
            window.location.assign("/session-expired");
            throw { status: 401, code: "SESSION_EXPIRED", message: "Your session has expired. Redirecting to login." };
          }

          const contentType = resp.headers.get("content-type") || "";
          const isJson = contentType.includes("json");
          const payload = isJson ? await resp.json().catch(() => null) : await resp.text().catch(() => "");

          if (!resp.ok) {
            if (resp.status === 401) {
              if (!options.suppressAuthRedirect) {
                window.location.assign("/session-expired");
              }
            }
            if (attempt < maxAttempts && (resp.status === 502 || resp.status === 503)) {
              await new Promise((r) => setTimeout(r, 300));
              continue;
            }
            const err = {
              status: resp.status,
              code: (payload && payload.errorCode) || ("HTTP_" + resp.status),
              title: (payload && payload.title) || "Request failed",
              message: (payload && (payload.detail || payload.message || payload.title))
                || (resp.status === 403 ? "You do not have permission to perform this action."
                  : resp.status === 401 ? "Authentication is required or your session expired."
                  : "Request failed with status " + resp.status),
              fieldErrors: (payload && payload.fieldErrors) || []
            };
            throw err;
          }
          return payload;
        } catch (err) {
          if (err && err.name === "AbortError") {
            throw { status: 0, code: "ABORTED", message: "Request cancelled or timed out.", aborted: true };
          }
          if (err && err.status !== undefined) {
            throw err;
          }
          lastError = {
            status: 0,
            code: "NETWORK_UNAVAILABLE",
            message: "Network unavailable. Verify MeterFlow server connectivity."
          };
          if (attempt < maxAttempts) {
            await new Promise((r) => setTimeout(r, 300));
          } else {
            throw lastError;
          }
        }
      }
      throw lastError;
    } finally {
      clearTimeout(timer);
      if (abortKey && activeControllers.get(abortKey) === controller) {
        activeControllers.delete(abortKey);
      }
    }
  }

  function newIdempotencyKey(prefix) {
    const clean = (prefix || "ui").replace(/[^a-zA-Z0-9_-]/g, "");
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      return clean + "-" + window.crypto.randomUUID();
    }
    return clean + "-" + Date.now() + "-" + Math.floor(Math.random() * 1e6);
  }

  function debounce(fn, delayMs = 300) {
    let timer = null;
    return function (...args) {
      clearTimeout(timer);
      timer = setTimeout(() => fn.apply(this, args), delayMs);
    };
  }

  return {
    getContext,
    buildQuery,
    request,
    get: (url, params, opts = {}) => request(url + buildQuery(params), { ...opts, method: "GET" }),
    post: (url, body, opts = {}) => request(url, { ...opts, method: "POST", body }),
    put: (url, body, opts = {}) => request(url, { ...opts, method: "PUT", body }),
    patch: (url, body, opts = {}) => request(url, { ...opts, method: "PATCH", body }),
    del: (url, opts = {}) => request(url, { ...opts, method: "DELETE" }),
    newIdempotencyKey,
    debounce
  };
})();
