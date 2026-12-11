/* 브루잉 노트 서비스 워커 — "캐시 우선 + 백그라운드 갱신(Stale-While-Revalidate)"
   - 화면은 항상 기기에 저장된 사본으로 즉시 엽니다. 인터넷이 없거나 느려도 기다리지 않습니다(오프라인 우선).
   - 동시에 뒤에서 새 파일을 받아 봅니다. 내용이 바뀌었으면 사본을 바꾸고 화면에 "새 버전" 알림을 보냅니다.
     사용자가 [지금 적용]을 누르면 새로고침, 누르지 않아도 다음에 열 때 새 버전이 열립니다.
   - 그래서 index.html만 교체해 배포해도 업데이트가 전달됩니다. 이 파일(sw.js)을 바꿀 때만 CACHE 버전을 올립니다.
   - Firebase SDK(vendor/)와 아이콘은 버전별 고정 파일이라 저장된 사본만 씁니다. */
const CACHE = 'brewing-note-v10';
const PREFIX = 'brewing-note-';
const SHELL = ['./', './index.html', './manifest.json', './privacy.html'];
const VENDOR = ['./vendor/firebase/10.14.1/firebase-app.js', './vendor/firebase/10.14.1/firebase-auth.js', './vendor/firebase/10.14.1/firebase-firestore.js', './vendor/firebase/10.14.1/firebase-app-check.js'];
const ICONS = ['./icon-192.png', './icon-512.png', './icon-maskable-512.png', './icon.svg'];

const fresh = (url) => new Request(url, { cache: 'reload' });

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE);
    await cache.addAll(SHELL.map(fresh));
    await Promise.allSettled(VENDOR.concat(ICONS).map((url) => cache.add(fresh(url))));
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter((k) => k.startsWith(PREFIX) && k !== CACHE).map((k) => caches.delete(k)));
    await self.clients.claim();
  })());
});

/* 화면에서 [지금 적용]을 누르면 대기 중인 새 서비스 워커를 바로 켭니다 */
self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'skip-waiting') self.skipWaiting();
});

/* 화면 문서인지: 페이지 이동, .html, manifest.json, 폴더 주소(./) */
function isDocument(request, url) {
  return request.mode === 'navigate' || /\.(html|json)$/.test(url.pathname) || url.pathname.endsWith('/');
}

async function notifyClients() {
  const list = await self.clients.matchAll({ type: 'window' });
  list.forEach((c) => c.postMessage({ type: 'update-ready' }));
}

/* 뒤에서 새 파일을 받아 사본과 비교하고, 바뀌었으면 사본을 바꾼 뒤 (화면 문서일 때) 알립니다 */
async function revalidate(request, cache, cached, isNav) {
  try {
    const res = await fetch(request, { cache: 'no-cache' });
    if (!res || !res.ok || res.type !== 'basic') return;
    const next = await res.clone().text();
    const prev = cached ? await cached.text() : null;
    if (prev === next) return;
    await cache.put(request, res);
    if (prev !== null && isNav) await notifyClients();
  } catch (error) { /* 오프라인·느린 연결: 다음 기회에 다시 확인 */ }
}

async function staleWhileRevalidate(event, cache, url) {
  const { request } = event;
  const cached = await cache.match(request, { ignoreSearch: true })
    || (request.mode === 'navigate' && (await cache.match('./index.html') || await cache.match('./')));
  /* 페이지 이동 요청은 주소만으로 새 요청을 만들어 받습니다(이동 요청을 그대로 다시 쓰면 리디렉션 응답을 못 받는 문제 방지) */
  const isNav = request.mode === 'navigate';
  /* 사본 응답은 곧 화면에 넘겨져 내용이 읽히므로, 비교용 복사본을 미리 만들어 둡니다 */
  const update = revalidate(isNav ? new Request(url.origin + url.pathname) : request, cache, cached ? cached.clone() : null, isNav);
  event.waitUntil(update);
  if (cached) return cached;
  /* 저장된 사본이 없을 때(처음 방문)만 네트워크를 기다립니다 */
  await update;
  return (await cache.match(request, { ignoreSearch: true })) || fetch(request);
}

/* 캐시 우선 (SDK·아이콘 등 고정 파일) */
async function cacheFirst(request, cache) {
  const cached = await cache.match(request, { ignoreSearch: true });
  if (cached) return cached;
  const res = await fetch(request);
  if (res && res.ok && res.type === 'basic') cache.put(request, res.clone()).catch(() => {});
  return res;
}

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return; /* Firebase 통신 등 외부 요청은 건드리지 않음 */

  event.respondWith((async () => {
    const cache = await caches.open(CACHE);
    return isDocument(request, url) ? staleWhileRevalidate(event, cache, url) : cacheFirst(request, cache);
  })());
});
