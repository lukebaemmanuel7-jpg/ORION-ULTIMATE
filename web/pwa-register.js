/**
 * ORION PWA bootstrap.
 * À charger dans orion-ui.html avant </body> :
 * <script src="./pwa-register.js" defer></script>
 */
(() => {
  "use strict";

  // Enregistrement du worker : nom et chemin alignés sur le fichier du dépôt.
  if ("serviceWorker" in navigator) {
    window.addEventListener("load", () => {
      navigator.serviceWorker.register("./service-worker.js")
        .then(registration => {
          console.info("[ORION PWA] Service Worker enregistré :", registration.scope);
        })
        .catch(error => {
          console.warn("[ORION PWA] Échec de l'enregistrement :", error);
        });
    }, { once: true });
  }

  // Détection du mode application installée.
  const isStandalone =
    window.matchMedia("(display-mode: standalone)").matches ||
    window.navigator.standalone === true;

  if (isStandalone) {
    document.documentElement.classList.add("pwa-standalone");
  }

  // Le navigateur garde la décision d'installation ; aucun prompt automatique.
  let deferredPrompt = null;
  let installButton = null;

  function removeInstallButton() {
    if (installButton) {
      installButton.remove();
      installButton = null;
    }
  }

  window.addEventListener("beforeinstallprompt", event => {
    event.preventDefault();
    deferredPrompt = event;

    // Évite les doublons si l'événement est émis plusieurs fois.
    if (installButton || isStandalone) return;

    installButton = document.createElement("button");
    installButton.type = "button";
    installButton.textContent = "Installer ORION";
    installButton.setAttribute("aria-label", "Installer ORION sur cet appareil");
    installButton.style.cssText = [
      "position:fixed",
      "right:16px",
      "bottom:calc(80px + env(safe-area-inset-bottom, 0px))",
      "z-index:1000",
      "min-height:48px",
      "padding:12px 20px",
      "border:1px solid rgba(0,190,255,.35)",
      "border-radius:16px",
      "background:#00beff",
      "color:#050505",
      "font:600 14px system-ui,sans-serif",
      "cursor:pointer",
      "box-shadow:0 0 20px rgba(0,190,255,.35)"
    ].join(";");

    installButton.addEventListener("click", async () => {
      if (!deferredPrompt) return;

      const promptEvent = deferredPrompt;
      deferredPrompt = null;
      installButton.disabled = true;

      try {
        await promptEvent.prompt();
        const choice = await promptEvent.userChoice;
        console.info("[ORION PWA] Résultat de l'installation :", choice.outcome);
      } catch (error) {
        console.warn("[ORION PWA] Prompt d'installation indisponible :", error);
      } finally {
        removeInstallButton();
      }
    });

    document.body.appendChild(installButton);
  });

  window.addEventListener("appinstalled", () => {
    deferredPrompt = null;
    removeInstallButton();
    document.documentElement.classList.add("pwa-standalone");
    console.info("[ORION PWA] Application installée.");
  });
})();
