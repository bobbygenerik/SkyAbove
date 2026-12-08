// Optional Vercel Serverless Function (/api/aircraft?lat=...&lon=...&dist=...)
// Relays live keyless adsb.fi / adsb.lol ADS-B data with CORS headers enabled.
export default async function handler(req, res) {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Cache-Control", "s-maxage=4, stale-while-revalidate=6");

  const lat = parseFloat(req.query.lat);
  const lon = parseFloat(req.query.lon);
  const dist = Math.min(200, Math.max(5, parseInt(req.query.dist || "50", 10)));
  if (Number.isNaN(lat) || Number.isNaN(lon)) {
    return res.status(400).json({ error: "Invalid lat/lon" });
  }

  const urls = [
    `https://opendata.adsb.fi/api/v3/lat/${lat.toFixed(4)}/lon/${lon.toFixed(4)}/dist/${dist}`,
    `https://api.adsb.lol/v2/point/${lat.toFixed(4)}/${lon.toFixed(4)}/${dist}`
  ];

  for (const url of urls) {
    try {
      const r = await fetch(url, { headers: { "User-Agent": "SkyAbove-Web/1.0" } });
      if (r.ok) {
        const data = await r.json();
        return res.status(200).json(data);
      }
    } catch (_) {}
  }
  return res.status(502).json({ error: "Upstream ADS-B unavailable" });
}
