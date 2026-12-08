/* Campus Ledger service worker: keeps the static app shell available offline so the
   installed app opens without a network. The Java backend stays the only source of truth:
   /api/* requests are never intercepted or cached, and the shell is network-first, so a
   running server always serves fresh files and the cache is only a fallback when offline. */
const SHELL_CACHE = "campus-ledger-shell-v1";
const SHELL = [
  "/",
  "index.html",
  "styles.css",
  "app.js",
  "icons.svg",
  "campus-ledger.svg",
  "manifest.webmanifest",
  "app-icon-192.png",
  "app-icon-512.png",
  "app-icon-maskable-192.png",
  "app-icon-maskable-512.png",
  "fonts/eb-garamond-latin.woff2",
  "fonts/eb-garamond-italic-latin.woff2"
];

self.addEventListener("install", event => {
  event.waitUntil(caches.open(SHELL_CACHE).then(cache => cache.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", event => {
  event.waitUntil(caches.keys()
    .then(keys => Promise.all(keys.filter(key => key !== SHELL_CACHE).map(key => caches.delete(key))))
    .then(() => self.clients.claim()));
});

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin || url.pathname.startsWith("/api/")) return;
  event.respondWith(fetch(request).then(response => {
    if (response.ok && response.type === "basic") {
      const copy = response.clone();
      caches.open(SHELL_CACHE).then(cache => cache.put(request, copy));
    }
    return response;
  }).catch(() => caches.match(request, {ignoreSearch: true})
    .then(hit => hit || (request.mode === "navigate" ? caches.match("/") : Response.error()))));
});
