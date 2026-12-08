/* SkyAbove Web Companion — 3D Airspace, Overhead 3D, Virtual Sky, Radar & Live Map */
(() => {
  const WORLD_EXTENT = 48;
  const METERS_PER_NM = 1852;
  const EARTH_RADIUS_M = 6371000;

  const state = {
    mode: "3d", // "3d" | "overhead" | "sky" | "radar" | "map"
    home: { lat: 39.8561, lon: -104.6737, label: "Detecting location..." },
    radiusMiles: 50,
    altExaggeration: 2.5,
    radarColor: "green",
    terrainTint: "blue",
    dataMode: "auto",
    isSimulated: true,
    providerLabel: "Simulated Airspace",
    weather: { tempC: null, windKmh: null, cloudCover: 52, condition: "" },
    aircraft: [],
    spotlightId: null,
    skyAzimuth: 0,
    skyElevation: 18,
    radarSweep: 0,
    terrainGrid: null,
    horizonProfile: null
  };

  // ---------- Aviation Math ----------
  const toRad = d => (d * Math.PI) / 180;
  const toDeg = r => (r * 180) / Math.PI;
  const shortestAngle = (a, b) => (((b - a + 540) % 360) - 180);

  function haversineNm(lat1, lon1, lat2, lon2) {
    const dLat = toRad(lat2 - lat1), dLon = toRad(lon2 - lon1);
    const a = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2;
    return 3440.065 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
  }

  function bearingDeg(lat1, lon1, lat2, lon2) {
    const y = Math.sin(toRad(lon2 - lon1)) * Math.cos(toRad(lat2));
    const x = Math.cos(toRad(lat1)) * Math.sin(toRad(lat2)) -
      Math.sin(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.cos(toRad(lon2 - lon1));
    return (toDeg(Math.atan2(y, x)) + 360) % 360;
  }

  function toEnu(hLat, hLon, lat, lon, altFt) {
    const north = toRad(lat - hLat) * EARTH_RADIUS_M;
    const east = toRad(lon - hLon) * EARTH_RADIUS_M * Math.cos(toRad((hLat + lat) * 0.5));
    const curv = (east * east + north * north) / (2 * EARTH_RADIUS_M);
    const up = altFt * 0.3048 - curv;
    return { east, north, up };
  }

  function deadReckon(lat, lon, gsKt, hdg, dtSec) {
    const distM = gsKt * (METERS_PER_NM / 3600) * dtSec;
    const ang = distM / EARTH_RADIUS_M;
    const brg = toRad(hdg);
    const lat1 = toRad(lat), lon1 = toRad(lon);
    const lat2 = Math.asin(Math.max(-1, Math.min(1, Math.sin(lat1) * Math.cos(ang) + Math.cos(lat1) * Math.sin(ang) * Math.cos(brg))));
    const lon2 = lon1 + Math.atan2(Math.sin(brg) * Math.sin(ang) * Math.cos(lat1), Math.cos(ang) - Math.sin(lat1) * Math.sin(lat2));
    return [toDeg(lat2), ((toDeg(lon2) + 540) % 360) - 180];
  }

  function cardinal(deg) {
    const dirs = ["N","NNE","NE","ENE","E","ESE","SE","SSE","S","SSW","SW","WSW","W","WNW","NW","NNW"];
    return dirs[Math.floor((((deg % 360) + 360) % 360) / 22.5 + 0.5) % 16];
  }

  function computeCpa(hLat, hLon, ac) {
    if (!ac.gs || ac.gs < 15 || ac.heading == null) return null;
    const enu = toEnu(hLat, hLon, ac.lat, ac.lon, 0);
    const spd = ac.gs * (METERS_PER_NM / 3600);
    const vx = spd * Math.sin(toRad(ac.heading));
    const vy = spd * Math.cos(toRad(ac.heading));
    const vSq = vx * vx + vy * vy;
    if (vSq < 1e-3) return null;
    const t = -(enu.east * vx + enu.north * vy) / vSq;
    if (t <= 0 || t > 7200) return null;
    return Math.round(t);
  }

  function formatEta(sec) {
    if (sec == null) return "—";
    const m = Math.floor(sec / 60), s = sec % 60;
    return m > 0 ? `${m}m ${s}s` : `${s}s`;
  }

  function wmoText(c) {
    if (c === 0) return "Clear";
    if (c <= 2) return "Partly Cloudy";
    if (c === 3) return "Overcast";
    if (c === 45 || c === 48) return "Fog";
    if (c >= 51 && c <= 67) return "Rain";
    if (c >= 71 && c <= 77) return "Snow";
    if (c >= 95) return "Storm";
    return "Fair";
  }

  // ---------- Simulated Airspace Engine ----------
  const SIM_TEMPLATES = [
    ["DAL402","Delta Air Lines","Boeing 737-900","N856DN","COMMERCIAL",28000,445,"ATL → BOS"],
    ["UAL184","United Airlines","Boeing 787-9","N27519","COMMERCIAL",37000,492,"SFO → LHR"],
    ["AAL100","American Airlines","Boeing 777-300ER","N735AT","COMMERCIAL",35000,488,"ORD → LHR"],
    ["JBU516","JetBlue Airways","Airbus A321neo","N982JB","COMMERCIAL",14500,335,"BOS → FLL"],
    ["BAW212","British Airways","Airbus A350-1000","G-XWBA","COMMERCIAL",36000,495,"BOS → LHR"],
    ["DLH423","Lufthansa","Airbus A340-600","D-AIHI","COMMERCIAL",34000,502,"BOS → FRA"],
    ["SWA2214","Southwest Airlines","Boeing 737 MAX 8","N8812Q","COMMERCIAL",19000,395,"MDW → BDL"],
    ["RPA4420","Republic Airways","Embraer E175","N228JQ","COMMERCIAL",7200,248,"DCA → BOS"],
    ["FDX119","FedEx Express","Boeing 777F","N892FD","CARGO",31000,472,"MEM → EWR"],
    ["UPS1058","UPS Airlines","Boeing 767-300F","N314UP","CARGO",16500,340,"SDF → MHT"],
    ["N650GA","Private Aviation","Gulfstream G650","N650GA","PRIVATE",43000,505,"BED → VNY"],
    ["N172SP","Private","Cessna 172 Skyhawk","N172SP","PRIVATE",3600,108,""],
    ["RCH841","US Air Force","Boeing C-17 Globemaster","08-8192","MILITARY",26000,435,"WRI → RMS"],
    ["N407MA","MedFlight","Airbus H135","N407MA","HELICOPTER",1500,118,""],
    ["UAE238","Emirates","Boeing 777-300ER","A6-EUX","COMMERCIAL",39000,510,"BOS → DXB"],
    ["ACA765","Air Canada","Airbus A220-300","C-GROV","COMMERCIAL",22000,420,"YUL → DCA"]
  ];

  let simFlights = [];
  function initSimulatedFlights() {
    const rNm = state.radiusMiles * 0.868976;
    simFlights = SIM_TEMPLATES.map((t, i) => {
      const ang = (i / SIM_TEMPLATES.length) * Math.PI * 2 + (i % 3) * 0.18;
      const dist = rNm * (i % 4 === 0 ? 0.16 : i % 2 === 0 ? 0.42 : 0.72);
      const lat = state.home.lat + (dist * Math.cos(ang)) / 60;
      const lon = state.home.lon + (dist * Math.sin(ang)) / (60 * Math.max(0.15, Math.cos(toRad(state.home.lat))));
      const toHome = bearingDeg(lat, lon, state.home.lat, state.home.lon);
      const heading = (toHome + ((i * 29) % 80) - 40 + 360) % 360;
      const vs = i % 4 === 0 ? 1200 : i % 4 === 1 ? -950 : 0;
      const trail = [];
      let pLat = lat, pLon = lon, pAlt = t[5];
      const backHdg = (heading + 180) % 360;
      for (let k = 0; k < 22; k++) {
        trail.unshift({ lat: pLat, lon: pLon, altFt: pAlt });
        [pLat, pLon] = deadReckon(pLat, pLon, t[6], backHdg, 12);
        pAlt = Math.max(1000, pAlt - (vs / 60) * 12);
      }
      return {
        id: `sim_${i}`, callsign: t[0], airline: t[1], model: t[2], reg: t[3],
        category: t[4], altFt: t[5], gs: t[6], route: t[7],
        lat, lon, heading, vs, trail, lastTrailT: 0
      };
    });
  }

  function stepSimulatedFlights(dt) {
    const maxNm = state.radiusMiles * 0.868976 * 1.05;
    const now = performance.now();
    for (const f of simFlights) {
      if (f.category === "HELICOPTER" || f.category === "PRIVATE") {
        f.heading = (f.heading + dt * 1.2 + 360) % 360;
      }
      [f.lat, f.lon] = deadReckon(f.lat, f.lon, f.gs, f.heading, dt);
      f.altFt = Math.max(1000, Math.min(45000, f.altFt + (f.vs / 60) * dt));
      const d = haversineNm(state.home.lat, state.home.lon, f.lat, f.lon);
      if (d > maxNm) {
        f.heading = (bearingDeg(f.lat, f.lon, state.home.lat, state.home.lon) + ((f.id.charCodeAt(4) % 40) - 20) + 360) % 360;
      }
      if (now - f.lastTrailT > 2500) {
        f.trail.push({ lat: f.lat, lon: f.lon, altFt: f.altFt });
        if (f.trail.length > 48) f.trail.shift();
        f.lastTrailT = now;
      }
    }
    updateAircraftState(simFlights);
  }

  function updateAircraftState(rawList) {
    state.aircraft = rawList.map(ac => {
      const distNm = haversineNm(state.home.lat, state.home.lon, ac.lat, ac.lon);
      const brg = bearingDeg(state.home.lat, state.home.lon, ac.lat, ac.lon);
      const enu = toEnu(state.home.lat, state.home.lon, ac.lat, ac.lon, ac.altFt || 0);
      const horiz = Math.hypot(enu.east, enu.north);
      const elevDeg = horiz < 1 ? 90 : toDeg(Math.atan2(enu.up, horiz));
      return { ...ac, distNm, brg, elevDeg, cpaSec: computeCpa(state.home.lat, state.home.lon, ac) };
    }).sort((a, b) => a.distNm - b.distNm);

    if (!state.spotlightId || !state.aircraft.some(a => a.id === state.spotlightId)) {
      state.spotlightId = state.aircraft[0]?.id || null;
    }
  }

  const liveTrails = new Map();

  async function pollLiveOrSimulated() {
    if (state.dataMode === "simulated") {
      state.isSimulated = true;
      state.providerLabel = "Simulated Airspace";
      return;
    }
    const rNm = Math.round(state.radiusMiles * 0.868976);
    try {
      const res = await fetch(`/api/aircraft?lat=${state.home.lat.toFixed(4)}&lon=${state.home.lon.toFixed(4)}&dist=${rNm}`);
      if (!res.ok) throw new Error("No serverless proxy");
      const data = await res.json();
      const list = (data.ac || []).filter(a => a.lat != null && a.lon != null).map(a => {
        const altFt = typeof a.alt_baro === "number" ? a.alt_baro : (a.alt_geom || 0);
        let tr = liveTrails.get(a.hex);
        if (!tr) { tr = []; liveTrails.set(a.hex, tr); }
        tr.push({ lat: a.lat, lon: a.lon, altFt });
        if (tr.length > 48) tr.shift();
        return {
          id: a.hex,
          callsign: (a.flight || a.r || a.hex || "").trim().toUpperCase(),
          airline: a.ownOp || "",
          model: a.desc || a.t || "",
          reg: a.r || "",
          category: (a.dbFlags & 1) ? "MILITARY" : a.category === "A7" ? "HELICOPTER" : "COMMERCIAL",
          altFt,
          gs: a.gs || 0,
          heading: a.track || 0,
          vs: a.baro_rate || 0,
          route: "",
          lat: a.lat,
          lon: a.lon,
          trail: tr
        };
      });
      state.isSimulated = false;
      state.providerLabel = "Live ADS-B";
      updateAircraftState(list);
    } catch (_) {
      state.isSimulated = true;
      state.providerLabel = "Simulated Airspace";
    }
  }

  function stepLiveDeadReckoning(dt) {
    if (state.isSimulated || !state.aircraft.length) return;
    for (const ac of state.aircraft) {
      if (ac.gs > 20 && ac.heading != null) {
        [ac.lat, ac.lon] = deadReckon(ac.lat, ac.lon, ac.gs, ac.heading, dt);
      }
      if (ac.vs) ac.altFt = Math.max(0, ac.altFt + (ac.vs / 60) * dt);
    }
  }

  // ---------- Auto-Location, Weather & Real USGS + Esri Terrain ----------
  async function autoDetectLocation() {
    try {
      const r = await fetch("https://get.geojs.io/v1/ip/geo.json");
      const d = await r.json();
      const lat = parseFloat(d.latitude), lon = parseFloat(d.longitude);
      if (!Number.isNaN(lat) && !Number.isNaN(lon)) {
        const label = [d.city, d.region, d.country_code].filter(Boolean).join(", ");
        setHomeLocation(lat, lon, label || "Auto-Detected");
        return;
      }
    } catch (_) {}
    setHomeLocation(39.8561, -104.6737, "Denver Area");
  }

  function setHomeLocation(lat, lon, label) {
    state.home = { lat, lon, label };
    liveTrails.clear();
    document.getElementById("loc-current").textContent = `${label} (${lat.toFixed(4)}, ${lon.toFixed(4)})`;
    initSimulatedFlights();
    pollLiveOrSimulated();
    fetchWeather();
    loadRealTerrain();
    if (maplibreMap) maplibreMap.flyTo({ center: [lon, lat], zoom: 9 });
  }

  async function fetchWeather() {
    try {
      const url = `https://api.open-meteo.com/v1/forecast?latitude=${state.home.lat.toFixed(4)}&longitude=${state.home.lon.toFixed(4)}&current=temperature_2m,weather_code,wind_speed_10m,cloud_cover`;
      const r = await fetch(url);
      const d = await r.json();
      const c = d.current;
      if (c) {
        state.weather = {
          tempC: c.temperature_2m,
          windKmh: c.wind_speed_10m,
          cloudCover: c.cloud_cover ?? 50,
          condition: wmoText(c.weather_code)
        };
        const tempF = Math.round(c.temperature_2m * 9 / 5 + 32);
        const windKt = Math.round(c.wind_speed_10m * 0.539957);
        document.getElementById("weather-line").textContent = `${tempF}°F · ${state.weather.condition} · Wind ${windKt} kt`;
        if (cloudUniforms) cloudUniforms.uCover.value = Math.max(0.28, Math.min(0.92, state.weather.cloudCover / 100));
      }
    } catch (_) {}
  }

  function latLonToExactTile(lat, lon, z) {
    const n = 2 ** z;
    const rad = toRad(lat);
    return [(lon + 180) / 360 * n, (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2 * n];
  }

  function loadImageCORS(url) {
    return new Promise((resolve) => {
      const img = new Image();
      img.crossOrigin = "anonymous";
      img.onload = () => resolve(img);
      img.onerror = () => resolve(null);
      img.src = url;
    });
  }

  async function loadRealTerrain() {
    const extentNm = state.radiusMiles * 0.868976;
    const z = extentNm <= 18 ? 10 : extentNm <= 65 ? 9 : 8;
    const latDelta = extentNm / 60;
    const lonDelta = extentNm / (60 * Math.max(0.15, Math.cos(toRad(state.home.lat))));
    const minLat = state.home.lat - latDelta, maxLat = state.home.lat + latDelta;
    const minLon = state.home.lon - lonDelta, maxLon = state.home.lon + lonDelta;
    const [minFx, minFy] = latLonToExactTile(maxLat, minLon, z);
    const [maxFx, maxFy] = latLonToExactTile(minLat, maxLon, z);
    const nTiles = 1 << z;

    const coords = [];
    for (let ty = Math.floor(minFy); ty <= Math.floor(maxFy); ty++) {
      if (ty < 0 || ty >= nTiles) continue;
      for (let tx = Math.floor(minFx); tx <= Math.floor(maxFx); tx++) {
        coords.push([((tx % nTiles) + nTiles) % nTiles, ty]);
      }
    }

    const demPromises = coords.slice(0, 20).map(([tx, ty]) =>
      loadImageCORS(`https://s3.amazonaws.com/elevation-tiles-prod/terrarium/${z}/${tx}/${ty}.png`).then(img => ({ tx, ty, img }))
    );
    const satPromises = coords.slice(0, 20).map(([tx, ty]) =>
      loadImageCORS(`https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${z}/${ty}/${tx}`).then(img => ({ tx, ty, img }))
    );

    const [demTiles, satTiles] = await Promise.all([Promise.all(demPromises), Promise.all(satPromises)]);
    const spanX = Math.max(0.01, maxFx - minFx), spanY = Math.max(0.01, maxFy - minFy);

    // Stitch Satellite texture (1024x1024)
    const satCanvas = document.createElement("canvas");
    satCanvas.width = 1024; satCanvas.height = 1024;
    const sctx = satCanvas.getContext("2d");
    sctx.fillStyle = "#061020"; sctx.fillRect(0, 0, 1024, 1024);
    for (const { tx, ty, img } of satTiles) {
      if (!img) continue;
      const x = ((tx - minFx) / spanX) * 1024;
      const y = ((ty - minFy) / spanY) * 1024;
      const w = (1 / spanX) * 1024 + 1;
      const h = (1 / spanY) * 1024 + 1;
      sctx.drawImage(img, x, y, w, h);
    }

    // Stitch DEM canvas (256x256 for fast sampling)
    const demCanvas = document.createElement("canvas");
    demCanvas.width = 256; demCanvas.height = 256;
    const dctx = demCanvas.getContext("2d");
    for (const { tx, ty, img } of demTiles) {
      if (!img) continue;
      const x = ((tx - minFx) / spanX) * 256;
      const y = ((ty - minFy) / spanY) * 256;
      dctx.drawImage(img, x, y, (1 / spanX) * 256 + 1, (1 / spanY) * 256 + 1);
    }
    const pixels = dctx.getImageData(0, 0, 256, 256).data;

    const segs = 72;
    const elev = new Float32Array((segs + 1) * (segs + 1));
    let minE = 1e9, maxE = -1e9;
    for (let iz = 0; iz <= segs; iz++) {
      const py = Math.min(255, Math.floor((iz / segs) * 255));
      for (let ix = 0; ix <= segs; ix++) {
        const px = Math.min(255, Math.floor((ix / segs) * 255));
        const idx = (py * 256 + px) * 4;
        const m = (pixels[idx] * 256 + pixels[idx + 1] + pixels[idx + 2] / 256) - 32768;
        elev[iz * (segs + 1) + ix] = m;
        if (m < minE) minE = m;
        if (m > maxE) maxE = m;
      }
    }
    state.terrainGrid = { segs, elev, minE: Math.max(0, minE), maxE: Math.max(minE + 120, maxE) };
    updateThreeTerrain(satCanvas);
  }

  function sampleTerrainY(wx, wz) {
    const g = state.terrainGrid;
    if (!g) return 0.2;
    const u = Math.max(0, Math.min(1, (wx / WORLD_EXTENT) * 0.5 + 0.5)) * g.segs;
    const v = Math.max(0, Math.min(1, (wz / WORLD_EXTENT) * 0.5 + 0.5)) * g.segs;
    const ix = Math.min(g.segs, Math.round(u)), iz = Math.min(g.segs, Math.round(v));
    const m = g.elev[iz * (g.segs + 1) + ix];
    if (m <= 0.5) return 0;
    const span = Math.max(120, g.maxE - g.minE);
    const ceil = span < 350 ? 2.8 : span < 1000 ? 4.2 : 6.0;
    return 0.12 + Math.max(0, Math.min(1, (m - g.minE) / span)) * ceil;
  }

  // ---------- Three.js 3D Airspace & Overhead 3D ----------
  let renderer3d, scene3d, camera3d, terrainMesh3d, terrainUniforms, cloudUniforms;
  let aircraftGroup, trailGroup, dropGroup;
  let camAngle = 0.5, camElev = 0.48, camDist = 44, lookX = 0, lookZ = 0, manualCamUntil = 0;

  function buildRealisticAircraftGeometry() {
    const group = new THREE.Group();
    const metal = new THREE.MeshStandardMaterial({ color: 0xeaf2fb, metalness: 0.35, roughness: 0.35 });
    const glass = new THREE.MeshStandardMaterial({ color: 0x1e293b, metalness: 0.7, roughness: 0.2 });
    const accent = new THREE.MeshStandardMaterial({ color: 0x38bdf8, metalness: 0.25, roughness: 0.4 });

    // Smoothly lathe-lofted aerodynamic fuselage
    const profile = [
      new THREE.Vector2(0.005, -1.45),
      new THREE.Vector2(0.075, -1.32),
      new THREE.Vector2(0.135, -1.08),
      new THREE.Vector2(0.15, -0.70),
      new THREE.Vector2(0.15,  0.55),
      new THREE.Vector2(0.09,  1.00),
      new THREE.Vector2(0.012, 1.35)
    ];
    const fuseGeo = new THREE.LatheGeometry(profile, 14);
    fuseGeo.rotateX(Math.PI / 2);
    group.add(new THREE.Mesh(fuseGeo, metal));

    // Cockpit visor ring
    const visorGeo = new THREE.CylinderGeometry(0.115, 0.138, 0.16, 12);
    visorGeo.rotateX(Math.PI / 2);
    const visor = new THREE.Mesh(visorGeo, glass);
    visor.position.set(0, 0.02, -1.14);
    group.add(visor);

    // Swept main wings
    const wingShape = new THREE.Shape();
    wingShape.moveTo(0.08, -0.32);
    wingShape.lineTo(1.34, 0.36);
    wingShape.lineTo(1.34, 0.52);
    wingShape.lineTo(0.08, 0.22);
    wingShape.closePath();
    const wingGeo = new THREE.ExtrudeGeometry(wingShape, { depth: 0.035, bevelEnabled: false });
    wingGeo.rotateX(Math.PI / 2);
    const rightWing = new THREE.Mesh(wingGeo, metal);
    rightWing.position.set(0, 0.02, 0);
    rightWing.rotation.z = 0.06;
    group.add(rightWing);
    const leftWing = rightWing.clone();
    leftWing.scale.x = -1;
    leftWing.rotation.z = -0.06;
    group.add(leftWing);

    // Horizontal tailplanes
    const tailShape = new THREE.Shape();
    tailShape.moveTo(0.04, 0.85);
    tailShape.lineTo(0.52, 1.12);
    tailShape.lineTo(0.52, 1.24);
    tailShape.lineTo(0.04, 1.15);
    tailShape.closePath();
    const tailGeo = new THREE.ExtrudeGeometry(tailShape, { depth: 0.02, bevelEnabled: false });
    tailGeo.rotateX(Math.PI / 2);
    const rt = new THREE.Mesh(tailGeo, metal);
    rt.position.y = 0.05;
    group.add(rt);
    const lt = rt.clone(); lt.scale.x = -1; group.add(lt);

    // Swept vertical tail fin
    const finShape = new THREE.Shape();
    finShape.moveTo(0.68, 0.08);
    finShape.lineTo(1.22, 0.08);
    finShape.lineTo(1.28, 0.58);
    finShape.lineTo(1.06, 0.58);
    finShape.closePath();
    const finGeo = new THREE.ExtrudeGeometry(finShape, { depth: 0.03, bevelEnabled: false });
    finGeo.rotateY(-Math.PI / 2);
    const fin = new THREE.Mesh(finGeo, accent);
    fin.position.x = 0.015;
    group.add(fin);

    // Cylindrical underwing turbofan engines
    const engGeo = new THREE.CylinderGeometry(0.055, 0.068, 0.38, 10);
    engGeo.rotateX(Math.PI / 2);
    for (const s of [-1, 1]) {
      const eng = new THREE.Mesh(engGeo, metal);
      eng.position.set(s * 0.46, -0.075, -0.05);
      group.add(eng);
    }
    return group;
  }

  let baseAircraftTemplate;
  function initThree() {
    const canvas = document.getElementById("canvas-3d");
    renderer3d = new THREE.WebGLRenderer({ canvas, antialias: true });
    renderer3d.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    renderer3d.setSize(window.innerWidth, window.innerHeight);

    scene3d = new THREE.Scene();
    scene3d.background = new THREE.Color(0x050b18);
    scene3d.fog = new THREE.FogExp2(0x071224, 0.012);

    camera3d = new THREE.PerspectiveCamera(48, window.innerWidth / window.innerHeight, 0.5, 260);

    const sun = new THREE.DirectionalLight(0xdbeafe, 1.35);
    sun.position.set(25, 55, 22);
    scene3d.add(sun);
    scene3d.add(new THREE.AmbientLight(0x385880, 0.85));

    // Textured Blue-Graded Terrain Mesh
    terrainUniforms = {
      uTex: { value: null },
      uHasTex: { value: 0 },
      uBlueMode: { value: 1 },
      uLightDir: { value: new THREE.Vector3(0.4, 0.85, 0.35).normalize() },
      uFogColor: { value: new THREE.Color(0x071224) }
    };
    const tGeo = new THREE.PlaneGeometry(WORLD_EXTENT * 2, WORLD_EXTENT * 2, 72, 72);
    tGeo.rotateX(-Math.PI / 2);
    const tMat = new THREE.ShaderMaterial({
      uniforms: terrainUniforms,
      vertexShader: `
        varying vec2 vUv; varying vec3 vNormal; varying float vDist;
        void main() {
          vUv = uv; vNormal = normalize(normal); vDist = length(position.xz);
          gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
        }`,
      fragmentShader: `
        uniform sampler2D uTex; uniform float uHasTex; uniform float uBlueMode;
        uniform vec3 uLightDir; uniform vec3 uFogColor;
        varying vec2 vUv; varying vec3 vNormal; varying float vDist;
        void main() {
          float diff = max(dot(normalize(vNormal), uLightDir), 0.0);
          vec3 baseCol = vec3(0.04, 0.11, 0.22);
          if (uHasTex > 0.5) {
            vec3 tex = texture2D(uTex, vUv).rgb;
            if (uBlueMode > 0.5) {
              float lum = clamp(dot(tex, vec3(0.299, 0.587, 0.114)) * 1.38, 0.0, 1.0);
              vec3 c0 = vec3(0.02, 0.055, 0.14);
              vec3 c1 = vec3(0.07, 0.22, 0.44);
              vec3 c2 = vec3(0.28, 0.65, 0.92);
              baseCol = lum < 0.4 ? mix(c0, c1, lum / 0.4) : mix(c1, c2, (lum - 0.4) / 0.6);
            } else {
              baseCol = tex;
            }
          }
          vec3 lit = baseCol * (0.58 + diff * 0.72);
          float fog = smoothstep(28.0, 50.0, vDist);
          gl_FragColor = vec4(mix(lit, uFogColor, fog * 0.85), 1.0);
        }`
    });
    terrainMesh3d = new THREE.Mesh(tGeo, tMat);
    scene3d.add(terrainMesh3d);

    // Concentric Range Rings & Home Beacon
    const ringMat = new THREE.LineBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0.28 });
    for (let i = 1; i <= 4; i++) {
      const r = (WORLD_EXTENT * 0.92) * (i / 4);
      const pts = [];
      for (let s = 0; s <= 96; s++) {
        const a = (s / 96) * Math.PI * 2;
        pts.push(new THREE.Vector3(Math.cos(a) * r, 0.25, Math.sin(a) * r));
      }
      scene3d.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(pts), ringMat));
    }
    const beacon = new THREE.Mesh(
      new THREE.CylinderGeometry(0.12, 0.25, 3.2, 10),
      new THREE.MeshBasicMaterial({ color: 0xf59e0b, transparent: true, opacity: 0.85 })
    );
    beacon.position.y = 1.6;
    scene3d.add(beacon);

    // Smooth GLSL Procedural fBM Volumetric Clouds
    cloudUniforms = { uTime: { value: 0 }, uCover: { value: 0.52 } };
    const cloudMat = new THREE.ShaderMaterial({
      uniforms: cloudUniforms, transparent: true, depthWrite: false, side: THREE.DoubleSide,
      vertexShader: `varying vec2 vXZ; void main(){ vXZ = position.xz; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }`,
      fragmentShader: `
        uniform float uTime; uniform float uCover; varying vec2 vXZ;
        float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float noise(vec2 p){
          vec2 i = floor(p), f = fract(p), u = f*f*(3.0-2.0*f);
          return mix(mix(hash(i), hash(i+vec2(1,0)), u.x), mix(hash(i+vec2(0,1)), hash(i+vec2(1,1)), u.x), u.y);
        }
        float fbm(vec2 p){
          float v = 0.0, a = 0.5;
          for(int i=0;i<4;i++){ v += a*noise(p); p = p*2.03 + vec2(11.3, 6.7); a *= 0.5; }
          return v;
        }
        void main(){
          float fade = 1.0 - smoothstep(24.0, 48.0, length(vXZ));
          float n = fbm(vXZ * 0.075 + vec2(uTime * 0.35, uTime * 0.12));
          float th = mix(0.64, 0.36, uCover);
          float d = smoothstep(th, th + 0.30, n);
          float a = d * fade * 0.42;
          if(a < 0.01) discard;
          gl_FragColor = vec4(mix(vec3(0.55, 0.70, 0.88), vec3(0.88, 0.94, 1.0), d), a);
        }`
    });
    const cGeo = new THREE.PlaneGeometry(WORLD_EXTENT * 2.2, WORLD_EXTENT * 2.2);
    cGeo.rotateX(-Math.PI / 2);
    const cMesh1 = new THREE.Mesh(cGeo, cloudMat); cMesh1.position.y = 8.5; scene3d.add(cMesh1);
    const cMesh2 = new THREE.Mesh(cGeo, cloudMat); cMesh2.position.y = 12.8; cMesh2.rotation.y = 1.1; scene3d.add(cMesh2);

    aircraftGroup = new THREE.Group();
    trailGroup = new THREE.Group();
    dropGroup = new THREE.Group();
    scene3d.add(aircraftGroup, trailGroup, dropGroup);
    baseAircraftTemplate = buildRealisticAircraftGeometry();

    // Pointer drag & wheel zoom
    let dragging = false, lx = 0, ly = 0;
    canvas.addEventListener("pointerdown", e => { dragging = true; lx = e.clientX; ly = e.clientY; });
    window.addEventListener("pointerup", () => { dragging = false; });
    window.addEventListener("pointermove", e => {
      if (!dragging) return;
      const dx = e.clientX - lx, dy = e.clientY - ly;
      lx = e.clientX; ly = e.clientY;
      manualCamUntil = performance.now() + 12000;
      if (state.mode === "overhead") {
        lookX = Math.max(-32, Math.min(32, lookX - dx * 0.08));
        lookZ = Math.max(-32, Math.min(32, lookZ - dy * 0.08));
      } else {
        camAngle -= dx * 0.006;
        camElev = Math.max(0.18, Math.min(1.38, camElev + dy * 0.005));
      }
    });
    canvas.addEventListener("wheel", e => {
      e.preventDefault();
      manualCamUntil = performance.now() + 12000;
      camDist = Math.max(16, Math.min(84, camDist + e.deltaY * 0.03));
    }, { passive: false });
  }

  function updateThreeTerrain(satCanvas) {
    if (!terrainMesh3d) return;
    const tex = new THREE.CanvasTexture(satCanvas);
    tex.anisotropy = 4;
    terrainUniforms.uTex.value = tex;
    terrainUniforms.uHasTex.value = 1;
    const pos = terrainMesh3d.geometry.attributes.position;
    for (let i = 0; i < pos.count; i++) {
      const wx = pos.getX(i), wz = pos.getZ(i);
      pos.setY(i, sampleTerrainY(wx, wz));
    }
    pos.needsUpdate = true;
    terrainMesh3d.geometry.computeVertexNormals();
  }

  const acMeshes = new Map();
  function render3D(dt) {
    if (state.mode !== "3d" && state.mode !== "overhead") return;
    cloudUniforms.uTime.value += dt * 0.25;

    const now = performance.now();
    const smooth = Math.min(1, dt * 2.2);
    if (state.mode === "overhead") {
      camElev += (1.43 - camElev) * smooth; // ~82 deg top-down
      camAngle += (0 - camAngle) * smooth;
      if (now > manualCamUntil) {
        camDist += (52 - camDist) * smooth;
        lookX += (0 - lookX) * dt;
        lookZ += (0 - lookZ) * dt;
      }
    } else {
      if (now > manualCamUntil) {
        camAngle += dt * 0.08;
        camElev += (0.46 + Math.sin(camAngle * 0.5) * 0.08 - camElev) * smooth;
        camDist += (42 - camDist) * smooth;
      }
      lookX += (0 - lookX) * dt;
      lookZ += (0 - lookZ) * dt;
    }

    camera3d.position.set(
      lookX + camDist * Math.cos(camElev) * Math.sin(camAngle),
      2.5 + camDist * Math.sin(camElev),
      lookZ + camDist * Math.cos(camElev) * Math.cos(camAngle)
    );
    camera3d.lookAt(lookX, 2.2, lookZ);

    // Sync aircraft meshes, trails & labels
    const rNm = Math.max(5, state.radiusMiles * 0.868976);
    const scaleNm = WORLD_EXTENT / rNm;
    const altScale = state.altExaggeration * 0.00042;

    while (trailGroup.children.length) trailGroup.remove(trailGroup.children[0]);
    while (dropGroup.children.length) dropGroup.remove(dropGroup.children[0]);

    const activeIds = new Set();
    const labelHtml = [];
    const proj = new THREE.Vector3();

    for (const ac of state.aircraft) {
      activeIds.add(ac.id);
      let mesh = acMeshes.get(ac.id);
      if (!mesh) {
        mesh = baseAircraftTemplate.clone();
        aircraftGroup.add(mesh);
        acMeshes.set(ac.id, mesh);
      }
      const enu = toEnu(state.home.lat, state.home.lon, ac.lat, ac.lon, ac.altFt || 0);
      const wx = (enu.east / METERS_PER_NM) * scaleNm;
      const wz = -(enu.north / METERS_PER_NM) * scaleNm;
      const gy = sampleTerrainY(wx, wz);
      const wy = gy + Math.max(0.5, (ac.altFt || 0) * altScale);
      const isSpot = ac.id === state.spotlightId;

      mesh.position.set(wx, wy, wz);
      mesh.rotation.y = -toRad(ac.heading || 0);
      const s = isSpot ? 1.35 : 0.95;
      mesh.scale.set(s, s, s);

      const colorHex = isSpot ? 0xf59e0b : (ac.altFt < 10000 ? 0x22d3ee : ac.altFt < 28000 ? 0x38bdf8 : 0x818cf8);

      // Vertical ground drop-line
      const dropGeo = new THREE.BufferGeometry().setFromPoints([
        new THREE.Vector3(wx, wy - 0.2, wz),
        new THREE.Vector3(wx, gy + 0.05, wz)
      ]);
      dropGroup.add(new THREE.Line(dropGeo, new THREE.LineBasicMaterial({ color: colorHex, transparent: true, opacity: isSpot ? 0.65 : 0.25 })));

      // Glowing 3D flight trail
      if (ac.trail && ac.trail.length >= 2) {
        const pts = ac.trail.map(p => {
          const pe = toEnu(state.home.lat, state.home.lon, p.lat, p.lon, p.altFt);
          const tx = (pe.east / METERS_PER_NM) * scaleNm;
          const tz = -(pe.north / METERS_PER_NM) * scaleNm;
          return new THREE.Vector3(tx, sampleTerrainY(tx, tz) + Math.max(0.5, p.altFt * altScale), tz);
        });
        trailGroup.add(new THREE.Line(
          new THREE.BufferGeometry().setFromPoints(pts),
          new THREE.LineBasicMaterial({ color: colorHex, transparent: true, opacity: isSpot ? 0.92 : 0.65 })
        ));
      }

      // Project 3D label
      proj.set(wx, wy + 1.2, wz).project(camera3d);
      if (proj.z < 1 && Math.abs(proj.x) < 0.96 && Math.abs(proj.y) < 0.92) {
        const sx = (proj.x * 0.5 + 0.5) * window.innerWidth;
        const sy = (-proj.y * 0.5 + 0.5) * window.innerHeight;
        labelHtml.push(
          `<div class="ac-label ${isSpot ? "spot" : ""}" data-id="${ac.id}" style="left:${sx.toFixed(0)}px;top:${sy.toFixed(0)}px">` +
          `<div><b>${ac.callsign}</b></div><div class="sub">${Math.round(ac.altFt).toLocaleString()} ft · ${Math.round(ac.gs)} kt</div></div>`
        );
      }
    }

    for (const [id, mesh] of acMeshes.entries()) {
      if (!activeIds.has(id)) { aircraftGroup.remove(mesh); acMeshes.delete(id); }
    }

    const labelEl = document.getElementById("labels-3d");
    labelEl.innerHTML = labelHtml.slice(0, 16).join("");
    renderer3d.render(scene3d, camera3d);
  }

  // ---------- Virtual Sky 2D Canvas ----------
  function renderVirtualSky(dt) {
    if (state.mode !== "sky") return;
    state.skyAzimuth = (state.skyAzimuth + dt * 3.5) % 360;
    const canvas = document.getElementById("canvas-sky");
    if (canvas.width !== window.innerWidth || canvas.height !== window.innerHeight) {
      canvas.width = window.innerWidth; canvas.height = window.innerHeight;
    }
    const ctx = canvas.getContext("2d");
    const W = canvas.width, H = canvas.height;
    const horizonY = H * 0.74;

    const grad = ctx.createLinearGradient(0, 0, 0, H);
    grad.addColorStop(0, "#05142d");
    grad.addColorStop(0.65, "#153a6b");
    grad.addColorStop(1, "#040811");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, W, H);

    // Horizon ridge
    ctx.beginPath();
    ctx.moveTo(0, H); ctx.lineTo(0, horizonY);
    for (let x = 0; x <= W; x += 18) {
      const az = state.skyAzimuth - 52 + (x / W) * 104;
      const ridge = Math.sin(az * 0.08) * 18 + Math.cos(az * 0.19) * 9;
      ctx.lineTo(x, horizonY - Math.max(-4, ridge));
    }
    ctx.lineTo(W, H); ctx.closePath();
    ctx.fillStyle = "#081224";
    ctx.fill();
    ctx.strokeStyle = "rgba(56,189,248,0.4)"; ctx.lineWidth = 1.5;
    ctx.beginPath(); ctx.moveTo(0, horizonY); ctx.lineTo(W, horizonY); ctx.stroke();

    // Compass cardinals
    ctx.font = "bold 14px ui-monospace, monospace";
    for (const [deg, lbl] of [[0,"N"],[45,"NE"],[90,"E"],[135,"SE"],[180,"S"],[225,"SW"],[270,"W"],[315,"NW"]]) {
      const dAz = shortestAngle(state.skyAzimuth, deg);
      if (Math.abs(dAz) <= 50) {
        const x = W * (0.5 + dAz / 104);
        ctx.fillStyle = deg === 0 ? "#fcd34d" : "#7dd3fc";
        ctx.fillText(lbl, x - 8, horizonY + 24);
      }
    }

    // Aircraft in sky
    const labels = [];
    for (const ac of state.aircraft) {
      if (ac.elevDeg < 0) continue;
      const dAz = shortestAngle(state.skyAzimuth, ac.brg);
      if (Math.abs(dAz) > 50) continue;
      const x = W * (0.5 + dAz / 104);
      const y = horizonY - (ac.elevDeg / 56) * H;
      if (y < 40 || y > horizonY) continue;
      const isSpot = ac.id === state.spotlightId;
      ctx.fillStyle = isSpot ? "#fcd34d" : "#e0f2fe";
      ctx.beginPath(); ctx.arc(x, y, isSpot ? 5 : 3.5, 0, Math.PI * 2); ctx.fill();
      labels.push(`<div class="ac-label ${isSpot ? "spot" : ""}" data-id="${ac.id}" style="left:${x}px;top:${y - 10}px"><b>${ac.callsign}</b> <span class="sub">${Math.round(ac.altFt).toLocaleString()}ft · EL ${Math.round(ac.elevDeg)}°</span></div>`);
    }
    document.getElementById("labels-sky").innerHTML = labels.slice(0, 14).join("");
  }

  // ---------- Radar Mode ----------
  const RADAR_PALETTES = {
    green: { bg: "#020b06", main: "#22c55e", bright: "#86efac", spot: "#fef08a" },
    amber: { bg: "#0d0802", main: "#f59e0b", bright: "#fde68a", spot: "#ffffff" },
    blue:  { bg: "#030a14", main: "#38bdf8", bright: "#bae6fd", spot: "#fbbf24" },
    mono:  { bg: "#060708", main: "#cbd5e1", bright: "#ffffff", spot: "#38bdf8" }
  };

  function renderRadar(dt) {
    if (state.mode !== "radar") return;
    state.radarSweep = (state.radarSweep + dt * 48) % 360;
    const canvas = document.getElementById("canvas-radar");
    if (canvas.width !== window.innerWidth || canvas.height !== window.innerHeight) {
      canvas.width = window.innerWidth; canvas.height = window.innerHeight;
    }
    const ctx = canvas.getContext("2d");
    const pal = RADAR_PALETTES[state.radarColor] || RADAR_PALETTES.green;
    const W = canvas.width, H = canvas.height, cx = W / 2, cy = H / 2;
    const maxR = Math.min(W, H) * 0.42;

    ctx.fillStyle = pal.bg;
    ctx.fillRect(0, 0, W, H);

    // Rings & crosshairs
    ctx.strokeStyle = pal.main + "44"; ctx.lineWidth = 1.2;
    for (let i = 1; i <= 4; i++) {
      ctx.beginPath(); ctx.arc(cx, cy, maxR * (i / 4), 0, Math.PI * 2); ctx.stroke();
    }
    ctx.beginPath(); ctx.moveTo(cx - maxR, cy); ctx.lineTo(cx + maxR, cy); ctx.moveTo(cx, cy - maxR); ctx.lineTo(cx, cy + maxR); ctx.stroke();

    // Sweep wedge
    const sweepRad = toRad(state.radarSweep - 90);
    for (let s = 0; s < 14; s++) {
      ctx.beginPath(); ctx.moveTo(cx, cy);
      ctx.arc(cx, cy, maxR, sweepRad - (s + 1) * 0.05, sweepRad - s * 0.05);
      ctx.closePath();
      ctx.fillStyle = pal.main + Math.round((1 - s / 14) ** 2 * 48).toString(16).padStart(2, "0");
      ctx.fill();
    }
    ctx.strokeStyle = pal.bright; ctx.lineWidth = 2;
    ctx.beginPath(); ctx.moveTo(cx, cy); ctx.lineTo(cx + Math.cos(sweepRad) * maxR, cy + Math.sin(sweepRad) * maxR); ctx.stroke();

    // Aircraft blips & vectors
    const rangeNm = state.radiusMiles * 0.868976;
    ctx.font = "11px ui-monospace, monospace";
    for (const ac of state.aircraft) {
      if (ac.distNm > rangeNm) continue;
      const enu = toEnu(state.home.lat, state.home.lon, ac.lat, ac.lon, 0);
      const px = cx + (enu.east / METERS_PER_NM / rangeNm) * maxR;
      const py = cy - (enu.north / METERS_PER_NM / rangeNm) * maxR;
      const isSpot = ac.id === state.spotlightId;
      const col = isSpot ? pal.spot : pal.bright;
      ctx.strokeStyle = col; ctx.fillStyle = col; ctx.lineWidth = 1.6;
      ctx.strokeRect(px - 4, py - 4, 8, 8);
      const hr = toRad((ac.heading || 0) - 90);
      ctx.beginPath(); ctx.moveTo(px, py); ctx.lineTo(px + Math.cos(hr) * 18, py + Math.sin(hr) * 18); ctx.stroke();
      ctx.fillText(`${ac.callsign} FL${Math.round((ac.altFt || 0) / 100)}`, px + 10, py + 4);
    }
  }

  // ---------- Live Map (MapLibre GL JS) ----------
  let maplibreMap = null, mapReady = false;
  function initMapIfNeeded() {
    if (maplibreMap) return;
    maplibreMap = new maplibregl.Map({
      container: "map-container",
      style: "https://tiles.openfreemap.org/styles/dark",
      center: [state.home.lon, state.home.lat],
      zoom: 9
    });
    maplibreMap.on("load", () => {
      maplibreMap.addSource("ac", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
      maplibreMap.addSource("trails", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
      maplibreMap.addLayer({
        id: "trails-line", type: "line", source: "trails",
        paint: { "line-color": "#38bdf8", "line-width": 2.4, "line-opacity": 0.75 }
      });
      maplibreMap.addLayer({
        id: "ac-dots", type: "circle", source: "ac",
        paint: { "circle-radius": 5, "circle-color": "#fcd34d", "circle-stroke-color": "#040811", "circle-stroke-width": 1.5 }
      });
      maplibreMap.addLayer({
        id: "ac-labels", type: "symbol", source: "ac",
        layout: { "text-field": ["get", "label"], "text-size": 11, "text-offset": [0, 1.3] },
        paint: { "text-color": "#f1f5f9", "text-halo-color": "#040811", "text-halo-width": 1.4 }
      });
      mapReady = true;
    });
  }

  function updateMapData() {
    if (!mapReady || state.mode !== "map") return;
    const acFeats = state.aircraft.map(ac => ({
      type: "Feature",
      geometry: { type: "Point", coordinates: [ac.lon, ac.lat] },
      properties: { label: `${ac.callsign}\n${Math.round(ac.altFt).toLocaleString()} ft` }
    }));
    const trFeats = state.aircraft.filter(a => a.trail?.length >= 2).map(ac => ({
      type: "Feature",
      geometry: { type: "LineString", coordinates: ac.trail.map(p => [p.lon, p.lat]) },
      properties: {}
    }));
    maplibreMap.getSource("ac")?.setData({ type: "FeatureCollection", features: acFeats });
    maplibreMap.getSource("trails")?.setData({ type: "FeatureCollection", features: trFeats });
  }

  // ---------- HUD & UI Wiring ----------
  function updateHud() {
    const now = new Date();
    document.getElementById("clock-time").textContent = now.toTimeString().slice(0, 5);
    document.getElementById("clock-date").textContent = now.toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric" }).toUpperCase();
    document.getElementById("ac-count").textContent = `${state.aircraft.length} AIRCRAFT`;
    document.getElementById("provider-label").textContent = `· ${state.providerLabel}`;
    document.getElementById("status-dot").className = state.isSimulated ? "dot sim" : "dot";

    const ac = state.aircraft.find(a => a.id === state.spotlightId) || state.aircraft[0];
    if (ac) {
      document.getElementById("spot-callsign").textContent = ac.callsign;
      document.getElementById("spot-category").textContent = ac.category;
      const q = document.getElementById("spot-quality");
      q.textContent = state.isSimulated ? "SIM" : "LIVE";
      q.className = state.isSimulated ? "badge sim" : "badge live";
      document.getElementById("spot-sub").textContent = [ac.airline, ac.model, ac.reg].filter(Boolean).join(" · ") || "Telemetry active";
      document.getElementById("spot-route").textContent = ac.route || "";
      document.getElementById("spot-alt").textContent = `${Math.round(ac.altFt).toLocaleString()} ft`;
      document.getElementById("spot-spd").textContent = `${Math.round(ac.gs)} kt`;
      const vsSym = ac.vs > 200 ? "▲" : ac.vs < -200 ? "▼" : "—";
      document.getElementById("spot-vs").textContent = `${vsSym} ${ac.vs >= 0 ? "+" : ""}${Math.round(ac.vs)} fpm`;
      document.getElementById("spot-dist").textContent = `${(ac.distNm * 1.15078).toFixed(1)} mi ${cardinal(ac.brg)}`;
      document.getElementById("spot-hdg").textContent = `${String(Math.round(ac.heading)).padStart(3, "0")}° / ${String(Math.round(ac.brg)).padStart(3, "0")}°`;
      document.getElementById("spot-eta").textContent = formatEta(ac.cpaSec);
    }
  }

  function switchMode(mode) {
    state.mode = mode;
    document.querySelectorAll(".nav-btn[data-mode]").forEach(b => b.classList.toggle("active", b.dataset.mode === mode));
    document.getElementById("view-3d").classList.toggle("active", mode === "3d" || mode === "overhead");
    document.getElementById("view-sky").classList.toggle("active", mode === "sky");
    document.getElementById("view-radar").classList.toggle("active", mode === "radar");
    document.getElementById("view-map").classList.toggle("active", mode === "map");
    if (mode === "map") {
      initMapIfNeeded();
      setTimeout(() => maplibreMap?.resize(), 60);
    }
  }

  // Event Listeners
  document.querySelectorAll(".nav-btn[data-mode]").forEach(btn => {
    btn.addEventListener("click", () => switchMode(btn.dataset.mode));
  });
  document.getElementById("btn-minimal").addEventListener("click", e => {
    document.body.classList.toggle("minimal");
    e.target.classList.toggle("active");
  });
  document.getElementById("btn-settings").addEventListener("click", () => {
    document.getElementById("settings-modal").classList.remove("hidden");
  });
  document.getElementById("btn-close-settings").addEventListener("click", () => {
    document.getElementById("settings-modal").classList.add("hidden");
  });
  document.getElementById("btn-loc-auto").addEventListener("click", autoDetectLocation);
  document.getElementById("btn-loc-search").addEventListener("click", async () => {
    const q = document.getElementById("loc-search").value.trim();
    if (!q) return;
    const res = await fetch(`https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(q)}&count=5&language=en&format=json`);
    const data = await res.json();
    const box = document.getElementById("loc-results");
    box.innerHTML = (data.results || []).map(r => {
      const lbl = [r.name, r.admin1, r.country].filter(Boolean).join(", ");
      return `<div class="loc-item" data-lat="${r.latitude}" data-lon="${r.longitude}" data-lbl="${lbl}"><span>${lbl}</span><span class="mono cyan">${r.latitude.toFixed(2)}, ${r.longitude.toFixed(2)}</span></div>`;
    }).join("");
    box.querySelectorAll(".loc-item").forEach(el => {
      el.addEventListener("click", () => {
        setHomeLocation(parseFloat(el.dataset.lat), parseFloat(el.dataset.lon), el.dataset.lbl);
        box.innerHTML = "";
      });
    });
  });

  document.getElementById("inp-radius").addEventListener("input", e => {
    state.radiusMiles = parseInt(e.target.value, 10);
    document.getElementById("val-radius").textContent = state.radiusMiles;
    loadRealTerrain();
  });
  document.getElementById("inp-altex").addEventListener("input", e => {
    state.altExaggeration = parseFloat(e.target.value);
    document.getElementById("val-altex").textContent = state.altExaggeration;
  });
  document.getElementById("inp-radar-color").addEventListener("change", e => { state.radarColor = e.target.value; });
  document.getElementById("inp-terrain-tint").addEventListener("change", e => {
    state.terrainTint = e.target.value;
    if (terrainUniforms) terrainUniforms.uBlueMode.value = e.target.value === "blue" ? 1 : 0;
  });
  document.getElementById("inp-data-mode").addEventListener("change", e => {
    state.dataMode = e.target.value;
    pollLiveOrSimulated();
  });

  document.addEventListener("click", e => {
    const lbl = e.target.closest(".ac-label");
    if (lbl && lbl.dataset.id) state.spotlightId = lbl.dataset.id;
  });

  window.addEventListener("resize", () => {
    if (renderer3d && camera3d) {
      camera3d.aspect = window.innerWidth / window.innerHeight;
      camera3d.updateProjectionMatrix();
      renderer3d.setSize(window.innerWidth, window.innerHeight);
    }
  });

  // Boot
  initThree();
  autoDetectLocation();
  setInterval(pollLiveOrSimulated, 8000);
  setInterval(updateMapData, 1000);

  let lastT = performance.now();
  function animate(now) {
    const dt = Math.min(0.1, (now - lastT) / 1000);
    lastT = now;
    if (state.isSimulated) stepSimulatedFlights(dt);
    else stepLiveDeadReckoning(dt);
    render3D(dt);
    renderVirtualSky(dt);
    renderRadar(dt);
    updateHud();
    requestAnimationFrame(animate);
  }
  requestAnimationFrame(animate);
})();
