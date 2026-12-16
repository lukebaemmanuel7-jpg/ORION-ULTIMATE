/**
 * ORION Service Worker
 * Cache les ressources statiques pour l'accès hors ligne.
 * Les API, WebSockets et requêtes non-GET ne sont jamais interceptés.
 */
const CACHE_PREFIX = "orion-";
const CACHE_NAME = "orion-v1";
const APP_SHELL = ["./orion-ui.html", "./manifest.json"];

self.addEventListener("install", event => {
  event.waitUntil(
    caches.open(CACHE_NAME).then(async cache => {
      // Les ressources absentes ne bloquent pas l'installation.
      await Promise.allSettled(APP_SHELL.map(asset => cache.add(asset)));
    }).then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", event => {
  event.waitUntil(
    caches.keys().then(keys => {
      const obsolete = keys.filter(key =>
        key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME
      );
      return Promise.all(obsolete.map(key => caches.delete(key)));
    }).then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", event => {
  const request = event.request;
  const url = new URL(request.url);

  // API, WebSockets, écritures, requêtes authentifiées et cross-origin :
  // transmission directe au réseau, sans cache ni interception.
  if (
    request.method !== "GET" ||
    url.origin !== self.location.origin ||
    url.pathname.startsWith("/api/") ||
    url.pathname.endsWith("/ws/chat") ||
    request.headers.has("authorization")
  ) return;

  event.respondWith(
    caches.match(request).then(cached => {
      if (cached) return cached;

      return fetch(request).then(response => {
        if (
          response.ok &&
          response.type === "basic" &&
          request.destination !== "document"
        ) {
          const copy = response.clone();
          event.waitUntil(
            caches.open(CACHE_NAME).then(cache => cache.put(request, copy))
          );
        }
        return response;
      }).catch(async () => {
        if (request.mode === "navigate") {
          return (await caches.match("./orion-ui.html")) ||
            new Response(
              "ORION est hors ligne. L'interface n'est pas encore disponible dans le cache.",
              { status: 503, headers: { "Content-Type": "text/plain; charset=utf-8" } }
            );
        }
        throw new Error("Ressource indisponible hors ligne.");
      });
    })
  );
});
