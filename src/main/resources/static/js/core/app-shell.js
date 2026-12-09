/**
 * Shared MeterFlow App Shell behavior: mobile drawer sidebar, ESC closing, active org switcher,
 * and safe print helper.
 */
document.addEventListener("DOMContentLoaded", function () {
  const sidebar = document.getElementById("mf-sidebar");
  const menuBtn = document.getElementById("mf-mobile-menu-btn");
  const backdrop = document.getElementById("mf-backdrop");

  function setDrawerOpen(open) {
    if (!sidebar || !menuBtn || !backdrop) return;
    sidebar.classList.toggle("is-open", open);
    backdrop.classList.toggle("is-open", open);
    menuBtn.setAttribute("aria-expanded", open ? "true" : "false");
    if (open) {
      const firstLink = sidebar.querySelector("a, button");
      if (firstLink) firstLink.focus();
    } else {
      menuBtn.focus();
    }
  }

  if (menuBtn) {
    menuBtn.addEventListener("click", () => {
      const isOpen = sidebar && sidebar.classList.contains("is-open");
      setDrawerOpen(!isOpen);
    });
  }
  if (backdrop) {
    backdrop.addEventListener("click", () => setDrawerOpen(false));
  }
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && sidebar && sidebar.classList.contains("is-open")) {
      setDrawerOpen(false);
    }
  });

  const orgSelect = document.getElementById("mf-org-switcher");
  if (orgSelect && orgSelect.form) {
    orgSelect.addEventListener("change", () => orgSelect.form.submit());
  }
});
