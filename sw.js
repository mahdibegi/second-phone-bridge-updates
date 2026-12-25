"use strict";

const CACHE_PREFIX = "phonebridge-pwa-shell-";
const CACHE_NAME = `${CACHE_PREFIX}v1.7.0`;
const ESSENTIAL_URL = "./index.html";
const SHELL_URLS = [
  ESSENTIAL_URL,
  "./",
  "./app.css",
  "./app.js",
  "./app-data.js",
  "./shell-copy.js",
  "./wifi-copy.js",
  "./wifi-transport.js",
  "./vendor/jsQR.js",
  "./manifest.webmanifest",
  "./icons/phone-bridge-1024.png",
  "./sample-preview.html"
];

// Shown only when a navigation arrives with no cached shell at all, so the phone never
// gets the browser's own "cannot connect" page while the installation is incomplete.
const OFFLINE_FALLBACK = [
  "<!doctype html>",
  '<html lang="en">',
  "<head>",
  '<meta charset="utf-8">',
  '<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">',
  "<title>PhoneBridge</title>",
  "<style>",
  "body{margin:0;padding:calc(env(safe-area-inset-top,0px) + 28px) 22px 28px;font:16px/1.55 -apple-system,BlinkMacSystemFont,\"Segoe UI\",sans-serif;color:#131a24;background:#f4f6fa}",
  "h1{margin:0 0 10px;font-size:24px;letter-spacing:-.02em}",
  "p{margin:0 0 12px;color:#5c6a7c}",
  "@media (prefers-color-scheme:dark){body{color:#eef2f7;background:#0d1219}p{color:#a5b1c1}}",
  "</style>",
  "</head>",
  "<body>",
  "<h1>PhoneBridge is offline</h1>",
  "<p>The app shell is not stored on this phone yet, so there is nothing to open without a network.</p>",
  "<p>Open the PhoneBridge HTTPS address once while online. After that the shell opens offline.</p>",
  "</body>",
  "</html>"
].join("");

// Cache each shell file on its own: a single missing or slow asset must not leave the
// whole installation without an offline shell. Only the app document is essential.
async function cacheShell() {
  const cache = await caches.open(CACHE_NAME);
  const results = await Promise.all(SHELL_URLS.map(async (url) => {
    try {
      // Bypass the HTTP cache so a fresh install never stores an already stale copy.
      await cache.add(new Request(new URL(url, self.registration.scope).href, { cache: "reload" }));
      return true;
    } catch (_) {
      try {
        await cache.add(url);
        return true;
      } catch (_) {
        return false;
      }
    }
  }));
  if (!results[SHELL_URLS.indexOf(ESSENTIAL_URL)]) {
    throw new Error("The PhoneBridge shell document could not be cached");
  }
}

self.addEventListener("install", (event) => {
  // Deliberately no immediate takeover: a new shell waits until the user accepts it from the page.
  event.waitUntil(cacheShell());
});

self.addEventListener("activate", (event) => {
  event.waitUntil((async () => {
    const names = await caches.keys();
    await Promise.all(names.filter((name) => name.startsWith(CACHE_PREFIX) && name !== CACHE_NAME)
      .map((name) => caches.delete(name)));
    await self.clients.claim();
  })());
});

self.addEventListener("message", (event) => {
  if (event.data && event.data.type === "SKIP_WAITING") self.skipWaiting();
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;

  const url = new URL(request.url);
  if (url.origin !== self.location.origin || url.pathname.includes("/api/")) return;

  if (request.mode === "navigate") {
    event.respondWith((async () => {
      try {
        const response = await fetch(request);
        if (response.ok && response.type === "basic") {
          const cache = await caches.open(CACHE_NAME);
          cache.put(ESSENTIAL_URL, response.clone()).catch(() => {});
        }
        return response;
      } catch (_) {
        const cached = (await caches.match(request)) || (await caches.match(ESSENTIAL_URL));
        if (cached) return cached;
        return new Response(OFFLINE_FALLBACK, {
          status: 503,
          headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }
        });
      }
    })());
    return;
  }

  event.respondWith((async () => {
    const cached = await caches.match(request);
    if (cached) return cached;
    try {
      return await fetch(request);
    } catch (_) {
      return new Response("", { status: 503, statusText: "Offline and not cached" });
    }
  })());
});
