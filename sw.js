const CACHE = 'rodovia-infinita-v4';
const CORE = ['./', 'index.html', 'manifest.webmanifest', 'icon.svg',
  'assets/kaze-cc0.glb.b64.part1','assets/kaze-cc0.glb.b64.part2','assets/kaze-cc0.glb.b64.part3',
  'assets/ranchero-400k.glb.b64.part1','assets/ranchero-400k.glb.b64.part2','assets/ranchero-400k.glb.b64.part3','assets/ranchero-400k.glb.b64.part4',
  'assets/sky.png.b64', 'assets/asphalt_diff.jpg.b64',
  'assets/asphalt_nor.jpg.b64', 'assets/asphalt_rough.jpg.b64'];
self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(CORE)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET') return;
  e.respondWith(caches.match(e.request, { ignoreSearch: true }).then(hit => {
    const net = fetch(e.request).then(r => {
      if (r.ok && new URL(e.request.url).origin === location.origin) {
        const copy = r.clone();
        caches.open(CACHE).then(c => c.put(e.request, copy));
      }
      return r;
    }).catch(() => hit);
    return hit || net;
  }));
});
