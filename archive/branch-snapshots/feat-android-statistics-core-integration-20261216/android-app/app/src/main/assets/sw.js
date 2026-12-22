/* ORION PWA service worker.
 * API, authenticated and non-GET requests are never cached.
 * Optional static assets are cached when present; a missing HTML shell must
 * not prevent the worker itself from installing during staged integration.
 */
const CACHE_NAME = "orion-assets-v2";
const OPTIONAL_PRECACHE = [
  "./orion-ui.html",
  "./manifest.json",
  "./icon-192.png",
  "./icon-512.png"
];

self.addEventListener("install", event => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);
    await Promise.all(OPTIONAL_PRECACHE.map(async path => {
      try {
        const response = await fetch(path, { cache: "reload" });
        if (response.ok && response.type === "basic") {
          await cache.put(path, response);
        }
      } catch (_) {
        // Asset not integrated or temporarily unavailable: keep installation viable.
      }
    }));
    await self.skipWaiting();
  })());
});

self.addEventListener("activate", event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys
        .filter(key => key.startsWith("orion-assets-") && key !== CACHE_NAME)
        .map(key => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin ||
      url.pathname.includes("/api/") ||
      url.pathname.endsWith("/ws/chat") ||
      request.headers.has("Authorization") ||
      request.credentials === "include") return;

  event.respondWith((async () => {
    const cached = await caches.match(request);
    if (cached) return cached;
    try {
      const response = await fetch(request);
      if (response.ok && response.type === "basic" &&
          !url.pathname.includes("/api/")) {
        const cache = await caches.open(CACHE_NAME);
        await cache.put(request, response.clone());
      }
      return response;
    } catch (error) {
      if (request.mode === "navigate") {
        const fallback = await caches.match("./orion-ui.html");
        if (fallback) return fallback;
      }
      throw error;
    }
  })());
});
