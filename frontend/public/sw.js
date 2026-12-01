const CACHE = "intellicart-shell-v3";
const shell = ["/", "/icon.svg", "/manifest.webmanifest"];

self.addEventListener("install", event => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(shell)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", event => {
  event.waitUntil(caches.keys().then(keys => Promise.all(keys
    .filter(name => name.startsWith("intellicart-shell-") && name !== CACHE)
    .map(name => caches.delete(name)))).then(() => self.clients.claim()));
});

self.addEventListener("message", event => {
  if (event.data?.type !== "CACHE_ASSETS" || !Array.isArray(event.data.assets)) return;
  const urls = event.data.assets.filter(value => {
    if (typeof value !== "string") return false;
    const url = new URL(value, self.location.origin);
    return url.origin === self.location.origin && url.pathname.startsWith("/assets/");
  });
  event.waitUntil(caches.open(CACHE).then(cache => Promise.allSettled(urls.map(url => cache.add(url)))));
});

self.addEventListener("fetch", event => {
  const request = event.request;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin
      || url.pathname.startsWith("/api/") || url.pathname === "/openapi.json") return;

  if (request.mode === "navigate") {
    event.respondWith(fetch(request).catch(() => caches.match("/", { cacheName: CACHE, ignoreVary: true })));
    return;
  }

  const isStatic = ["/assets/", "/images/", "/fonts/"].some(prefix => url.pathname.startsWith(prefix));
  if (!isStatic) return;
  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    // A module request can carry an Origin header that a prefetch omits. The build
    // serves the same static bytes for each URL, regardless of request headers.
    const cached = await cache.match(url.href, { ignoreVary: true });
    if (cached) return cached;
    const response = await fetch(request);
    if (response.ok) await cache.put(url.href, response.clone()).catch(() => {});
    return response;
  })());
});
