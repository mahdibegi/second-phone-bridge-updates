"use strict";

const CACHE_PREFIX = "phonebridge-pwa-shell-";
const CACHE_NAME = `${CACHE_PREFIX}v1.4.0`;
const SHELL_URLS = [
  "./",
  "./index.html",
  "./app.css",
  "./app.js",
  "./app-data.js",
  "./shell-copy.js",
  "./wifi-copy.js",
  "./wifi-transport.js",
  "./vendor/jsQR.js",
  "./vendor/qrcode.js",
  "./manifest.webmanifest",
  "./icons/phone-bridge-1024.png",
  "./sample-preview.html"
];

self.addEventListener("install", (event) => {
  // Deliberately no immediate takeover: a new shell waits until the user accepts it from the page.
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then((cache) => cache.addAll(SHELL_URLS))
  );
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
        if (response.ok) {
          const cache = await caches.open(CACHE_NAME);
          cache.put("./index.html", response.clone()).catch(() => {});
        }
        return response;
      } catch (_) {
        return (await caches.match(request)) || (await caches.match("./index.html"));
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
      return Response.error();
    }
  })());
});
