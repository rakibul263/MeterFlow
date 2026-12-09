document.addEventListener("DOMContentLoaded", function () {
  const api = window.MeterFlowApi;
  const ui = window.MeterFlowUi;

  const errBox = document.getElementById("ps-me-err");

  async function loadMe() {
    try {
      const me = await api.get("/api/v1/users/me");
      document.getElementById("ps-first").value = me.firstName || "";
      document.getElementById("ps-last").value = me.lastName || "";
      document.getElementById("ps-disp").value = me.displayName || "";
    } catch (err) {
      errBox.innerHTML = ui.formatApiErrorHtml(err);
    }
  }

  document.getElementById("ps-me-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    try {
      await api.patch("/api/v1/users/me", {
        firstName: document.getElementById("ps-first").value.trim(),
        lastName: document.getElementById("ps-last").value.trim(),
        displayName: document.getElementById("ps-disp").value.trim()
      });
      ui.toast("Account profile saved.", "success");
    } catch (err) { errBox.innerHTML = ui.formatApiErrorHtml(err); }
  });

  document.getElementById("ps-pw-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    errBox.innerHTML = "";
    try {
      await api.patch("/api/v1/users/me/password", {
        currentPassword: document.getElementById("ps-cur-pw").value,
        newPassword: document.getElementById("ps-new-pw").value
      });
      document.getElementById("ps-pw-form").reset();
      ui.toast("Password updated and active refresh tokens revoked.", "success");
    } catch (err) { errBox.innerHTML = ui.formatApiErrorHtml(err); }
  });

  loadMe();
});
