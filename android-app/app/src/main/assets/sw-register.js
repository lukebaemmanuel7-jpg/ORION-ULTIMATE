/* Registers ORION's asset-local service worker and optional install affordance. */
(() => {
  if ("serviceWorker" in navigator && location.protocol !== "file:") {
    window.addEventListener("load", () => {
      navigator.serviceWorker.register("./sw.js", { scope: "./" })
        .then(reg => console.info("[ORION PWA] Service Worker:", reg.scope))
        .catch(err => console.warn("[ORION PWA] Registration failed:", err));
    });
  }

  const standalone = window.matchMedia?.("(display-mode: standalone)").matches ||
    window.navigator.standalone === true;
  if (standalone) document.documentElement.classList.add("pwa-standalone");

  let deferredPrompt = null;
  window.addEventListener("beforeinstallprompt", event => {
    event.preventDefault();
    deferredPrompt = event;
    if (!document.body || document.getElementById("orion-install-button")) return;
    const button = document.createElement("button");
    button.id = "orion-install-button";
    button.type = "button";
    button.textContent = "Installer ORION";
    button.setAttribute("aria-label", "Installer ORION");
    button.style.cssText = "position:fixed;bottom:80px;right:16px;z-index:1000;background:#00beff;color:#050505;border:1px solid rgba(0,229,255,.6);padding:12px 20px;border-radius:16px;font-weight:600;cursor:pointer;box-shadow:0 0 20px rgba(0,190,255,.35)";
    button.addEventListener("click", async () => {
      if (!deferredPrompt) return;
      deferredPrompt.prompt();
      const choice = await deferredPrompt.userChoice;
      console.info("[ORION PWA] Install outcome:", choice.outcome);
      deferredPrompt = null;
      button.remove();
    }, { once: true });
    document.body.appendChild(button);
  });
  window.addEventListener("appinstalled", () => {
    document.getElementById("orion-install-button")?.remove();
    deferredPrompt = null;
  });
})();
