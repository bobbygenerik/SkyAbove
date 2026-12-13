const SOURCES = [
  {
    name: 'adsb.lol',
    url: (lat, lon, dist) => `https://api.adsb.lol/v2/point/${lat}/${lon}/${dist}`
  },
  {
    name: 'adsb.fi',
    url: (lat, lon, dist) => `https://opendata.adsb.fi/api/v3/lat/${lat}/lon/${lon}/dist/${dist}`
  }
];

function reply(body, status = 200) {
  return Response.json(body, {
    status,
    headers: {
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': status === 200 ? 'public, max-age=8' : 'no-store'
    }
  });
}

function coordinate(query, key, limit) {
  const raw = query.get(key);
  if (!raw?.trim()) return null;
  const value = Number(raw);
  return Number.isFinite(value) && Math.abs(value) <= limit ? value.toFixed(2) : null;
}

async function getSnapshot(lat, lon, dist) {
  let empty;
  for (const source of SOURCES) {
    try {
      const response = await fetch(source.url(lat, lon, dist), {
        headers: { Accept: 'application/json' },
        signal: AbortSignal.timeout(3200)
      });
      if (!response.ok) continue;
      const payload = await response.json();
      const aircraft = payload?.ac ?? payload?.aircraft;
      if (!Array.isArray(aircraft)) continue;
      const snapshot = { source: source.name, ac: aircraft };
      if (aircraft.some(a => a && Number.isFinite(a.lat) && Number.isFinite(a.lon) && a.alt_baro !== 'ground')) {
        return snapshot;
      }
      empty ??= snapshot;
    } catch {
      // Try the other provider after a network or response failure.
    }
  }
  return empty;
}

export default {
  async fetch(request, _env, ctx) {
    const url = new URL(request.url);
    if (url.pathname !== '/aircraft') return reply({ error: 'Not found' }, 404);
    if (request.method !== 'GET') return reply({ error: 'Use GET' }, 405);

    const lat = coordinate(url.searchParams, 'lat', 90);
    const lon = coordinate(url.searchParams, 'lon', 180);
    const dist = Number(url.searchParams.get('dist') ?? 62);
    if (lat === null || lon === null || !Number.isInteger(dist) || dist < 5 || dist > 250) {
      return reply({ error: 'Invalid coordinates or radius' }, 400);
    }

    url.search = new URLSearchParams({ lat, lon, dist });
    const cache = globalThis.caches?.default;
    const cached = await cache?.match(url.href);
    if (cached) return cached;

    const snapshot = await getSnapshot(lat, lon, dist);
    if (!snapshot) return reply({ error: 'Flight providers unavailable' }, 502);
    const response = reply(snapshot);
    if (cache) ctx.waitUntil(cache.put(url.href, response.clone()));
    return response;
  }
};
