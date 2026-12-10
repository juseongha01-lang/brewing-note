const CACHE = 'brewing-note-v1';
const PREFIX = 'brewing-note-';
const SHELL = ['./', './index.html', './manifest.json', './privacy.html'];
const ICONS = ['./icon-192.png', './icon-512.png', './icon-maskable-512.png', './icon.svg'];

const fresh = (url) => new Request(url, { cache: 'reload' });

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE);
    await cache.addAll(SHELL.map(fresh));
    await Promise.allSettled(ICONS.map((url) => cache.add(fresh(url))));
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter((k) => k.startsWith(PREFIX) && k !== CACHE).map((k) => caches.delete(k)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET' || new URL(request.url).origin !== self.location.origin) return;

  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    const cached = await cache.match(request, { ignoreSearch: true });
    if (cached) return cached;
    try {
      return await fetch(request);
    } catch (error) {
      const fallback = request.mode === 'navigate' && await cache.match('./index.html');
      if (fallback) return fallback;
      throw error;
    }
  })());
});
