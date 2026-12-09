document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const fmt = window.MeterFlowFmt;
  const ui = window.MeterFlowUi;

  const orgId = api.getContext().orgId;
  const canOrgUpdate = document.querySelector('meta[name="mf-can-org-update"]')?.content === "true";
  const canMembers = document.querySelector('meta[name="mf-can-members"]')?.content === "true";
  const isPlatformAdmin = document.querySelector('meta[name="mf-is-platform-admin"]')?.content === "true";

  const orgErr = document.getElementById("org-profile-err");
  const meErr = document.getElementById("my-profile-err");
  const memErr = document.getElementById("member-add-err");
  const memTable = document.getElementById("org-members-table");
  const platTable = document.getElementById("platform-orgs-table");

  async function loadMyProfile() {
    try {
      const me = await api.get("/api/v1/users/me");
      document.getElementById("me-first").value = me.firstName || "";
      document.getElementById("me-last").value = me.lastName || "";
      document.getElementById("me-disp").value = me.displayName || "";
    } catch (ignored) {
    }
  }

  async function loadMembers() {
    if (!canMembers || !orgId || !memTable) return;
    ui.showLoading(memTable, 3);
    try {
      const resp = await api.get("/api/v1/organizations/" + encodeURIComponent(orgId) + "/members", { size: 50 });
      ui.renderTable(memTable, [
        { label: "Email", render: (m) => fmt.escapeHtml(m.email) },
        { label: "Name", render: (m) => fmt.escapeHtml(m.displayName || "—") },
        { label: "Role", render: (m) => '<span class="mf-badge mf-badge-info">' + fmt.escapeHtml(m.role) + "</span>" },
        { label: "Status", render: (m) => ui.statusBadge(m.status) },
        {
          label: "Actions",
          render: (m) => !canOrgUpdate || m.role === "OWNER" ? "—"
            : '<button type="button" class="mf-btn mf-btn-danger mf-btn-sm mem-rm" data-id="' + fmt.escapeHtml(m.id) + '">Remove</button>'
        }
      ], resp.content, "No members", "Add existing MeterFlow users to this organization.");

      memTable.querySelectorAll(".mem-rm").forEach((b) => b.addEventListener("click", async () => {
        const ok = await ui.confirmAction({ title: "Remove Member", body: "Revoke this user's membership in the active organization?", confirmLabel: "Remove", danger: true });
        if (!ok) return;
        try {
          await api.del("/api/v1/organizations/" + encodeURIComponent(orgId) + "/members/" + encodeURIComponent(b.dataset.id));
          ui.toast("Member removed.", "success");
          loadMembers();
        } catch (e) { ui.toast(e.message, "error"); }
      }));
    } catch (err) { ui.showError(memTable, err, loadMembers); }
  }

  async function loadPlatformOrgs() {
    if (!isPlatformAdmin || !platTable) return;
    try {
      const resp = await api.get("/api/v1/platform/organizations", { size: 30 });
      ui.renderTable(platTable, [
        { label: "Slug", render: (o) => '<span class="mono">' + fmt.escapeHtml(o.slug) + "</span>" },
        { label: "Name", render: (o) => fmt.escapeHtml(o.name) },
        { label: "Status", render: (o) => ui.statusBadge(o.status) },
        { label: "Created", render: (o) => fmt.formatUtcDate(o.createdAt) }
      ], resp.content, "No organizations", "No platform organizations registered.");
    } catch (err) { ui.showError(platTable, err); }
  }

  document.getElementById("org-profile-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    orgErr.innerHTML = "";
    try {
      await api.patch("/api/v1/organizations/" + encodeURIComponent(orgId), {
        name: document.getElementById("org-name").value.trim(),
        legalName: document.getElementById("org-legal").value.trim() || null,
        contactEmail: document.getElementById("org-email").value.trim() || null,
        timezone: document.getElementById("org-tz").value.trim() || "UTC"
      });
      ui.toast("Organization profile updated.", "success");
    } catch (err) { orgErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("my-profile-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    meErr.innerHTML = "";
    try {
      await api.patch("/api/v1/users/me", {
        firstName: document.getElementById("me-first").value.trim(),
        lastName: document.getElementById("me-last").value.trim(),
        displayName: document.getElementById("me-disp").value.trim()
      });
      ui.toast("Profile updated.", "success");
    } catch (err) { meErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("my-pw-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    meErr.innerHTML = "";
    try {
      await api.patch("/api/v1/users/me/password", {
        currentPassword: document.getElementById("pw-cur").value,
        newPassword: document.getElementById("pw-new").value
      });
      document.getElementById("my-pw-form").reset();
      ui.toast("Password updated and active refresh tokens revoked.", "success");
    } catch (err) { meErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("member-add-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    memErr.innerHTML = "";
    try {
      await api.post("/api/v1/organizations/" + encodeURIComponent(orgId) + "/members", {
        email: document.getElementById("mem-email").value.trim(),
        role: document.getElementById("mem-role").value
      });
      document.getElementById("mem-email").value = "";
      ui.toast("Member added.", "success");
      loadMembers();
    } catch (err) { memErr.innerHTML = ui.formatApiErrorHtml(err); }
  });

  loadMyProfile();
  loadMembers();
  loadPlatformOrgs();
});
