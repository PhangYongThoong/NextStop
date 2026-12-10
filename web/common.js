/* NextStop - shared helpers: API calls, dialogs, theme toggle and the live map.
   All data comes from the Java WebServer's /api/ endpoints. */
'use strict';

const ROUTE_COLORS = { A: '#2563eb', B: '#eab308' };   // loop A blue / loop B yellow (red is kept for drop-off and full buses)
/** Text colour on a loop's colour: dark on yellow so 'B' stays readable, white otherwise. */
function routeTextColor(code) { return code === 'B' ? '#1f2937' : '#fff'; }
function routeColor(code) { return ROUTE_COLORS[code] || '#475569'; }

/* ---------------- storage that never throws ---------------- */
const Store = {
  get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
  set(k, v) { try { v == null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch (e) { /* private mode */ } }
};

/* ---------------- theme (light / dark toggle) ---------------- */
const Theme = {
  current() {
    const saved = Store.get('st_theme');
    if (saved === 'light' || saved === 'dark') return saved;
    return window.matchMedia && matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  },
  apply(t) {
    document.documentElement.dataset.theme = t;
    const meta = document.querySelector('meta[name=theme-color]');
    if (meta) meta.content = t === 'dark' ? '#0b1120' : '#eef2f7';
    document.querySelectorAll('[data-theme-btn]').forEach(b => b.textContent = t === 'dark' ? '☀️' : '🌙');
  },
  toggle() {
    const t = this.current() === 'dark' ? 'light' : 'dark';
    Store.set('st_theme', t);
    this.apply(t);
  }
};
Theme.apply(Theme.current());

/* ---------------- API ---------------- */
const Api = {
  get token() { return Store.get('st_token'); },
  set token(v) { Store.set('st_token', v); },

  /** GET when params is undefined, otherwise POST form data. Throws {title, message, type, status}. */
  async call(path, params) {
    const opts = { headers: {} };
    if (this.token) opts.headers['X-Token'] = this.token;
    if (params !== undefined) {
      opts.method = 'POST';
      opts.headers['Content-Type'] = 'application/x-www-form-urlencoded';
      opts.body = new URLSearchParams(params).toString();
    }
    let res;
    try {
      res = await fetch(path, opts);
    } catch (e) {
      throw { title: t('offline_title'), message: t('offline_msg'), status: 0 };
    }
    let data = null;
    try { data = await res.json(); } catch (e) { /* not JSON */ }
    if (!res.ok) {
      const err = { title: (data && data.type && I18N.en['err_' + data.type] ? t('err_' + data.type) : (data && data.title)) || t('error'), message: (data && data.error) || ('HTTP ' + res.status), type: data && data.type, status: res.status };
      // a 401 on a logged-in request means the session ended; a wrong password or recovery code does not
      const publicPaths = ['/api/login', '/api/signup', '/api/reset-password'];
      if (res.status === 401 && !publicPaths.includes(path) && typeof onLoggedOut === 'function') onLoggedOut();
      throw err;
    }
    return data;
  }
};

/* ---------------- small helpers ---------------- */
function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}
function $(sel, root) { return (root || document).querySelector(sel); }
function $$(sel, root) { return Array.from((root || document).querySelectorAll(sel)); }

let toastTimer = null;
function toast(msg) {
  const t = $('#toast');
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.remove('show'), 3200);
}

/** Bottom-sheet dialog. Resolves when closed. */
function showDialog(title, html, kind) {
  return new Promise(resolve => {
    const back = document.createElement('div');
    back.className = 'dialog-back';
    back.innerHTML = `<div class="dialog ${kind || ''}" role="alertdialog" aria-modal="true">
      <h2>${esc(title)}</h2><div style="white-space:pre-wrap">${html}</div>
      <div class="actions"><button class="btn-primary">${esc(t('ok'))}</button></div></div>`;
    document.body.appendChild(back);
    const close = () => { back.remove(); resolve(); };
    back.querySelector('.actions button').onclick = close;
    back.addEventListener('click', e => { if (e.target === back) close(); });
  });
}
function showError(err) { return showDialog(err.title || t('error'), esc(err.message || String(err)), 'error'); }

function confirmDialog(title, message, okText) {
  return new Promise(resolve => {
    const back = document.createElement('div');
    back.className = 'dialog-back';
    back.innerHTML = `<div class="dialog" role="alertdialog" aria-modal="true"><h2>${esc(title)}</h2>
      <div>${esc(message)}</div><div class="actions">
      <button class="btn-soft" data-v="0">${esc(t('back'))}</button><button class="btn-danger-soft" data-v="1">${esc(okText || 'OK')}</button></div></div>`;
    document.body.appendChild(back);
    back.querySelectorAll('button').forEach(b => b.onclick = () => { back.remove(); resolve(b.dataset.v === '1'); });
  });
}

/** A dialog holding a custom form. build(el) wires it up; return a close function.
    onClose (optional) runs however the dialog is closed, including a tap outside it. */
function formDialog(title, html, build, onClose) {
  const back = document.createElement('div');
  back.className = 'dialog-back';
  back.innerHTML = `<div class="dialog" role="dialog" aria-modal="true"><h2>${esc(title)}</h2>${html}</div>`;
  document.body.appendChild(back);
  const close = () => { if (!back.isConnected) return; back.remove(); if (onClose) onClose(); };
  back.addEventListener('click', e => { if (e.target === back) close(); });
  build(back.querySelector('.dialog'), close);
  return close;
}

function loadClass(pct) { return pct >= 90 ? 'high' : pct >= 70 ? 'mid' : ''; }
function loadBar(pct) { return `<div class="loadbar ${loadClass(pct)}"><div style="width:${Math.min(100, pct)}%"></div></div>`; }
function chip(status, text, cls) {
  const label = text || (I18N.en['st_' + status] ? t('st_' + status) : String(status).replace(/_/g, ' '));
  return `<span class="chip ${esc(cls || status)}">${esc(label)}</span>`;
}

/** Server-written times such as "Tomorrow 7:30 AM from UM Central" in the current language. */
function trNext(s) {
  return String(s || '').replace(' from ', ' ' + t('w_from') + ' ').replace(/^Tomorrow/, t('w_tomorrow')).replace(/^Monday/, t('w_monday'));
}
/** "Clockwise loop" / "Counter-clockwise loop" in the current language. */
function routeLabel(code) { return I18N.en['loop_' + code] ? t('loop_' + code) : t('route_name', { code: code }); }
/** Which way a loop goes, by stop name instead of "clockwise": "towards KK3 / KK4 / KK7" (its first stop after UM Central). */
function loopVia(code) {
  const r = state && state.routes.find(x => x.code === code);
  return r ? t('towards', { stop: stopNameOf(r.stops[1]) }) : '';
}
function stopNameOf(id) { const s = state && state.stops.find(x => x.id === id); return s ? s.name : id; }
/** The next stop a bus on this loop drives to after `stopId`: "towards APM". */
function towardsFrom(code, stopId) {
  const r = state && state.routes.find(x => x.code === code);
  if (!r) return '';
  const i = r.stops.indexOf(stopId);
  return i < 0 ? '' : t('towards', { stop: stopNameOf(r.stops[(i + 1) % r.stops.length]) });
}
function routeBadge(code) { return `<span class="route-badge" data-route="${esc(code)}" title="${esc(t('filter_badge_title', { code: code }))}" style="background:${routeColor(code)};color:${routeTextColor(code)};cursor:pointer">${esc(code)}</span>`; }

/** Clicking any route badge filters the live map to that route only (click again to clear). */
document.addEventListener('click', e => {
  const badge = e.target.closest && e.target.closest('[data-route]');
  // liveMap is declared with `let` in app.js, so it is a global but NOT window.liveMap
  if (!badge || typeof liveMap === 'undefined' || !liveMap) return;
  const code = badge.getAttribute('data-route');
  liveMap.setRouteFilter(liveMap.filter === code ? null : code);
});

function metresBetween(lat1, lon1, lat2, lon2) {
  const r = 6371000, toRad = d => d * Math.PI / 180;
  const dLat = toRad(lat2 - lat1), dLon = toRad(lon2 - lon1);
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2;
  return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

/** The server's service message in the current language (the server always sends English). */
function serviceText(service) {
  if (service.state === 'PRAYER') return t('svc_prayer');
  if (service.state === 'CLOSED') return /weekend/i.test(service.message) ? t('svc_weekend') : t('svc_hours');
  return t('svc_open');
}

function fridayText(text) {
  if (!text) return '';
  if (/^Today is Friday/.test(text)) return t('fri_morning');
  if (/starts at 12:30/.test(text)) return t('fri_soon');
  if (/break now/.test(text)) return t('fri_now');
  return text;
}

/** Service banner (weekend, Friday prayer, outside hours). Hidden while demo mode is on, so demo screens stay clean. */
function serviceBanners(service) {
  if (service.demoMode) return '';
  let html = '';
  if (service.state === 'PRAYER') html += `<div class="banner red"><span class="em">🕌</span><div>${esc(serviceText(service))}</div></div>`;
  else if (service.state === 'CLOSED') html += `<div class="banner red"><span class="em">⏸</span><div>${esc(serviceText(service))}</div></div>`;
  else if (service.friday) html += `<div class="banner"><span class="em">🕌</span><div>${esc(fridayText(service.friday))}</div></div>`;
  return html;
}

/* ---------------- Live campus map (Leaflet + OpenStreetMap) ---------------- */

/** Real road shapes generated by tools/RoadGeometryTool.java from OpenStreetMap.
    Maps "fromId|toId" to a list of [lat,lon] points, stored for BOTH directions
    because one-way streets can differ. Empty = straight lines. */
let ROAD_GEOMETRY = {};
console.log('[NextStop] common.js v3 - geometry fetch cache-busted');
let ROAD_GEOMETRY_READY = fetch('road-geometry.json?v=' + Date.now())
  .then(r => { console.log('[NextStop] geometry HTTP', r.status, r.url); return r.json(); })
  .then(g => { ROAD_GEOMETRY = g; console.log('[NextStop] geometry keys:', Object.keys(g).length, 'S13|S12 pts:', (g['S13|S12']||[]).length); })
  .catch(() => {});

/** Which stops have a direct road between them (from the server), used to know which legs have a road shape. */
let ROAD_ADJ = null;
function setRoads(roads) {
  ROAD_ADJ = {};
  (roads || []).forEach(([a, b, km]) => {
    (ROAD_ADJ[a] = ROAD_ADJ[a] || []).push([b, km]);
    (ROAD_ADJ[b] = ROAD_ADJ[b] || []).push([a, km]);
  });
}

/** Points for the road between two neighbouring stops: the saved road shape, or a straight line.
    Paths always come from the Java backend with every stop on the way, so each leg is one road. */
function roadPoints(fromId, toId, byId) {
  const g = ROAD_GEOMETRY[fromId + '|' + toId] || ROAD_GEOMETRY[toId + '|' + fromId];
  if (g && g.length > 1) return g.slice();   // a copy: callers may drop its first point
  const a = byId[fromId], b = byId[toId];
  return a && b ? [[a.lat, a.lon], [b.lat, b.lon]] : [];
}

/** Points for a bus's move from prevStop to stopId. Java sends the stops of the road it drove (b.leg): one road
    on the normal route, several on a shortcut, so the bus follows the streets instead of flying straight. */
function legPoints(leg, prevStop, stopId, byId) {
  leg = leg && leg.length >= 2 && leg[leg.length - 1] === stopId ? leg : [];
  if (leg[0] !== prevStop) {
    // the map missed a move (phone screen off, app in the background, a failed poll), so the bus is further on
    // than the last stop drawn: join the gap by road too, never by a straight line across campus
    const k = leg.indexOf(prevStop);
    if (k > 0) leg = leg.slice(k);
    else {
      const gap = roadPath(prevStop, leg.length ? leg[0] : stopId);
      leg = gap ? gap.concat(leg.slice(1)) : [prevStop, stopId];
    }
  }
  let pts = [];
  for (let i = 0; i + 1 < leg.length; i++) {
    const p = roadPoints(leg[i], leg[i + 1], byId);
    if (pts.length && p.length && p[0][0] === pts[pts.length - 1][0] && p[0][1] === pts[pts.length - 1][1]) p.shift();
    pts = pts.concat(p);
  }
  return pts;
}

/** Shortest road path (stop ids, by km) between two stops over the road network, or null if there is none. */
function roadPath(fromId, toId) {
  if (fromId === toId) return [fromId];
  if (!ROAD_ADJ || !ROAD_ADJ[fromId]) return null;
  const dist = { [fromId]: 0 }, prev = {}, done = {};
  for (;;) {
    let u = null;
    Object.keys(dist).forEach(v => { if (!done[v] && (u === null || dist[v] < dist[u])) u = v; });
    if (u === null) return null;
    if (u === toId) break;
    done[u] = true;
    (ROAD_ADJ[u] || []).forEach(([v, km]) => {
      if (!done[v] && (dist[v] === undefined || dist[u] + km < dist[v])) { dist[v] = dist[u] + km; prev[v] = u; }
    });
  }
  const path = [toId];
  while (path[0] !== fromId) path.unshift(prev[path[0]]);
  return path;
}

/** True when the leg from->to has no saved road shape, i.e. roadPoints would draw a straight line. */
function legNeedsGeometry(fromId, toId) {
  return !((ROAD_GEOMETRY[fromId + '|' + toId] || ROAD_GEOMETRY[toId + '|' + fromId] || []).length > 1)
    && ROAD_ADJ && (ROAD_ADJ[fromId] || []).some(([v]) => v === toId);
}

/** Ask OSRM for the real road shape of one leg, save it, and report success.
    Keeps the map following streets even for legs missing from road-geometry.json. */
async function fetchLegGeometry(fromId, toId, byId) {
  const a = byId[fromId], b = byId[toId];
  if (!a || !b) return false;
  try {
    const url = 'https://router.project-osrm.org/route/v1/driving/'
      + a.lon + ',' + a.lat + ';' + b.lon + ',' + b.lat + '?overview=full&geometries=geojson';
    const res = await fetch(url);
    const j = await res.json();
    if (!j.routes || !j.routes[0] || !j.routes[0].geometry) return false;
    const pts = j.routes[0].geometry.coordinates.map(([lon, lat]) => [lat, lon]);
    if (pts.length < 2) return false;
    ROAD_GEOMETRY[fromId + '|' + toId] = pts;
    console.log('[NextStop] fetched road shape for', fromId + '|' + toId, '(' + pts.length + ' pts)');
    return true;
  } catch (e) {
    console.log('[NextStop] OSRM fetch failed for', fromId + '|' + toId, e);
    return false;
  }
}

/** Small white bus drawn inside each bus marker, so buses look different from the round stop points. */
const BUS_ICON = '<svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true"><path fill="#fff" d="M5 3h14a2 2 0 0 1 2 2v11a2 2 0 0 1-1 1.73V20a1 1 0 0 1-1 1h-1a1 1 0 0 1-1-1v-1H7v1a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-2.27A2 2 0 0 1 3 16V5a2 2 0 0 1 2-2zm1 3v5h12V6H6zm1.5 7.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zm9 0a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3z"/></svg>';

class LiveMap {
  constructor(el) {
    this.busMarkers = {};
    this.groupMarkers = {};   // stop ID -> one "N buses" marker for buses waiting together
    this.lastStop = {};       // plate -> stop the bus was at in the previous update (for animation)
    this.onStopClick = null;  // set by app.js: tap a stop to choose it
    this.stopMarkers = {};
    this.filter = null;
    this.drawn = false;
    this.highlight = null;
    this.highlightKey = '';
    this.padBottom = 0;
    this.map = L.map(el, { zoomControl: false, attributionControl: true, zoomSnap: 0.25 }).setView([3.1215, 101.6550], 15);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(this.map);
  }

  /** Space covered by the bottom sheet (or side panel) so the route is not hidden under it. */
  setPadding(bottom, left) { this.padBottom = bottom || 0; this.padLeft = left || 0; }
  fitOpts() { return { paddingTopLeft: [30 + (this.padLeft || 0), 80], paddingBottomRight: [30, 30 + this.padBottom], maxZoom: 17 }; }

  resize() {
    setTimeout(() => {
      this.map.invalidateSize();
      if (this.highlight) this.map.fitBounds(this.highlight.getBounds(), this.fitOpts());
      else if (this.campus) this.map.fitBounds(this.campus, this.fitOpts());
    }, 80);
  }

  update(state, opts) {
    opts = opts || {};
    if (!this.drawn) {
      // wait for the road geometry so route lines follow real streets on first draw
      ROAD_GEOMETRY_READY.then(() => { this.drawStatic(state); this.updateLive(state, opts); });
      return;
    }
    this.updateLive(state, opts);
  }

  /** One-time drawing: route lines and the default campus view. */
  drawStatic(state) {
    if (this.drawn) return;
    const byId = {};
    state.stops.forEach(s => byId[s.id] = s);
    this.byId = byId;
    setRoads(state.roads);
    this.routeLines = {};   // route code -> its polyline layers
    this.stopMarkersByRoute = {}; // route code -> the stops it serves
    // each official route as a thin coloured line, following real road shapes
    state.routes.forEach((r, ri) => {
      const ids = r.drawPath;            // the whole lap along real roads, worked out in Java
      let pts = [];
      for (let i = 0; i + 1 < ids.length; i++) {
        const leg = roadPoints(ids[i], ids[i + 1], byId);
        // drop the first point when it repeats the last one so the legs join up
        if (pts.length && leg.length && leg[0][0] === pts[pts.length - 1][0] && leg[0][1] === pts[pts.length - 1][1]) leg.shift();
        pts = pts.concat(leg);
      }
      if (pts.length > 1) {
        const line = L.polyline(pts, { color: routeColor(r.code), weight: 4, opacity: .55 }).addTo(this.map);
        line.on('click', () => { if (this.allowFilter) this.setRouteFilter(this.filter === r.code ? null : r.code); });
        line.bindTooltip(() => this.allowFilter ? t('route_click', { code: r.code }) : routeLabel(r.code) + ' · ' + loopVia(r.code));
        this.routeLines[r.code] = (this.routeLines[r.code] || []).concat(line);
      }
      r.stops.forEach(id => {
        this.stopMarkersByRoute[id] = (this.stopMarkersByRoute[id] || []).concat(r.code);
      });
    });
    // campus view = stops inside UM (exclude far-away PJ / Bangsar stops for the default zoom)
    const core = state.stops.filter(s => metresBetween(s.lat, s.lon, 3.1215, 101.6560) < 1400).map(s => [s.lat, s.lon]);
    this.campus = L.latLngBounds(core.length ? core : state.stops.map(s => [s.lat, s.lon]));
    this.map.fitBounds(this.campus, this.fitOpts());
    this.drawn = true;
    this.initRoutePicker();
    this.renderRoutePicker(null);
  }

  /** Show only one route's line (null = all routes). Highlights it and zooms to it. */
  setRouteFilter(code) {
    this.filter = code || null;
    if (!this.routeLines) return;
    Object.keys(this.routeLines).forEach(rc => {
      const active = !this.filter || rc === this.filter;
      this.routeLines[rc].forEach(line => {
        line.setStyle({ opacity: active ? .9 : .12, weight: active ? 5 : 3 });
        if (active) line.bringToFront();
      });
    });
    if (this.filter && this.routeLines[this.filter] && this.routeLines[this.filter].length) {
      this.map.fitBounds(this.routeLines[this.filter][0].getBounds(), this.fitOpts());
    } else if (this.campus) {
      this.map.fitBounds(this.campus, this.fitOpts());
    }
    document.dispatchEvent(new CustomEvent('routefilter', { detail: this.filter }));
    if (this.pickerReady) this.renderRoutePicker(this.filter);
  }

  /** Build/refresh the mini route dropdown (top right). Called once after drawStatic. */
  initRoutePicker() {
    if (this.pickerReady) return;
    const wrap = document.getElementById('routePicker');
    const btn = document.getElementById('routePickerBtn');
    const menu = document.getElementById('routePickerMenu');
    if (!wrap || !btn || !menu) return;
    wrap.classList.remove('hidden');
    this.pickerReady = true;

    const toggle = () => {
      menu.classList.toggle('hidden');
      btn.setAttribute('aria-expanded', menu.classList.contains('hidden') ? 'false' : 'true');
    };
    btn.addEventListener('click', e => { e.stopPropagation(); toggle(); });
    document.addEventListener('click', e => {
      if (!wrap.contains(e.target)) { menu.classList.add('hidden'); btn.setAttribute('aria-expanded', 'false'); }
    });
    document.addEventListener('routefilter', e => this.renderRoutePicker(e.detail));
  }

  /** Re-render the dropdown items and button label for the current filter. */
  renderRoutePicker(active) {
    const menu = document.getElementById('routePickerMenu');
    const label = document.getElementById('routePickerLabel');
    const dot = document.querySelector('#routePickerBtn .rp-dot');
    if (!menu || !this.routeLines) return;
    const codes = Object.keys(this.routeLines);
    menu.innerHTML = '';
    const all = document.createElement('button');
    all.className = 'rp-item' + (!active ? ' active' : '');
    all.innerHTML = '<span class="rp-dot" style="background:#475569"></span>' + esc(t('all_routes'));
    all.addEventListener('click', () => this.setRouteFilter(null));
    menu.appendChild(all);
    codes.forEach(code => {
      const item = document.createElement('button');
      item.className = 'rp-item' + (active === code ? ' active' : '');
      item.innerHTML = `<span class="rp-dot" style="background:${routeColor(code)}"></span><b>${esc(routeLabel(code))}</b>&nbsp;<span class="small muted">${esc(loopVia(code))}</span>`;
      item.addEventListener('click', () => { this.setRouteFilter(code); });
      menu.appendChild(item);
    });
    if (label) label.textContent = active ? routeLabel(active) : t('all_routes');
    if (dot) dot.style.background = active ? routeColor(active) : '#475569';
  }

  /** Marker updates on every poll. Buses waiting together at a stop are shown as one "N buses" bubble. */
  updateLive(state, opts) {
    opts = opts || {};
    this.lastState = state; this.lastOpts = opts;     // to redraw when a bus point is tapped
    if (!this.tapWired) {                               // tapping the map (not a bus) closes an open bus label
      this.tapWired = true;
      this.map.on('click', () => { if (this.expandedBus) { this.expandedBus = null; this.updateLive(this.lastState, this.lastOpts); } });
    }
    const byId = this.byId || {};
    state.stops.forEach(s => {
      const waiting = s.waiting > 0;
      const style = { radius: waiting ? 8 : 6, color: '#fff', weight: 2, fillColor: waiting ? '#f59e0b' : '#334155', fillOpacity: 1 };
      let m = this.stopMarkers[s.id];
      if (!m) {
        m = L.circleMarker([s.lat, s.lon], style).addTo(this.map);
        m.on('click', () => { if (this.onStopClick) this.onStopClick(s.id); });
        this.stopMarkers[s.id] = m;
      } else m.setStyle(style);
      m.bindTooltip(`${s.name}${waiting ? ' · ' + t('waiting_n', { n: s.waiting }) : ''}`);
    });

    // which buses share a stop (not live GPS, and never the user's own bus)
    const groups = {};
    state.buses.forEach(b => {
      if (b.gpsLive || b.plate === opts.myPlate) return;
      (groups[b.stopId] = groups[b.stopId] || []).push(b);
    });
    const inGroup = {};
    Object.keys(groups).forEach(id => { if (groups[id].length > 1) groups[id].forEach(b => { inGroup[b.plate] = true; }); });

    // the user's own bus is always drawn on top; another single bus at the same stop moves down a little
    const mine = state.buses.find(b => b.plate === opts.myPlate && !b.gpsLive);
    const seen = {};
    state.buses.forEach(b => {
      const prevStop = this.lastStop[b.plate];
      this.lastStop[b.plate] = b.stopId;
      if (inGroup[b.plate]) {                       // shown inside the group bubble instead
        const gm = this.busMarkers[b.plate];
        const arrived = gm && prevStop && prevStop !== b.stopId && !b.gpsLive;
        if (arrived) {
          // it just drove here: let it follow the road first, then hide it in the "N buses" bubble
          seen[b.plate] = true;
          this.animate(gm, legPoints(b.leg, prevStop, b.stopId, byId), [b.lat, b.lon], () => {
            if (this.busMarkers[b.plate] === gm) { this.map.removeLayer(gm); delete this.busMarkers[b.plate]; }
          });
        } else if (gm && gm._anim) {
          seen[b.plate] = true;                     // still driving in: the animation removes it when done
        } else if (gm) { this.map.removeLayer(gm); delete this.busMarkers[b.plate]; }
        return;
      }
      seen[b.plate] = true;
      const dim = this.filter && b.route !== this.filter ? 'dimmed' : '';
      const isMine = opts.myPlate === b.plate;
      const nudge = !isMine && mine && !b.gpsLive && b.stopId === mine.stopId ? 'nudge' : '';
      // each bus is a small point; tap it to open its label ("B · WQE 2026"), tap again or the map to close
      const open = this.expandedBus === b.plate;
      const state2 = b.status !== 'ACTIVE' ? 'off' : b.full ? 'full' : '';
      const cls = [open ? 'bus-marker' : 'bus-dot', dim, state2, b.gpsLive ? 'live' : '', isMine ? 'mine' : '', nudge].join(' ');
      const html = open
        ? `<span class="${cls}" style="background:${routeColor(b.route)};color:${routeTextColor(b.route)}">${esc(b.route)} · ${esc(b.plate)}</span>`
        : `<span class="${cls}" style="background:${routeColor(b.route)}">${BUS_ICON}</span>`;
      let m = this.busMarkers[b.plate];
      const moved = prevStop && prevStop !== b.stopId && !b.gpsLive;
      if (!m) {
        const from = moved && byId[prevStop] ? [byId[prevStop].lat, byId[prevStop].lon] : [b.lat, b.lon];
        m = L.marker(from, { icon: L.divIcon({ html, className: '', iconSize: null }), zIndexOffset: 1000 }).addTo(this.map);
        m._html = html;
        m.on('click', e => {
          L.DomEvent.stopPropagation(e);
          this.expandedBus = this.expandedBus === m._plate ? null : m._plate;
          this.updateLive(this.lastState, this.lastOpts);
        });
        this.busMarkers[b.plate] = m;
      } else if (m._html !== html) {
        m.setIcon(L.divIcon({ html, className: '', iconSize: null }));
        m._html = html;
      }
      m._route = b.route;
      m._plate = b.plate;
      m.setZIndexOffset(open ? 3000 : isMine ? 2000 : 1000);
      if (moved) this.animate(m, legPoints(b.leg, prevStop, b.stopId, byId), [b.lat, b.lon]);
      else if (!m._anim) m.setLatLng([b.lat, b.lon]);
      m.bindTooltip(`${b.plate} · ${routeLabel(b.route)} · ${b.status === 'ACTIVE'
        ? t('bus_tip_on', { onboard: b.onboard, free: b.free }) : t('out_of_service_lc')} · ${t('at')} ${b.stopName}`);
    });
    Object.keys(this.busMarkers).forEach(p => { if (!seen[p]) { this.map.removeLayer(this.busMarkers[p]); delete this.busMarkers[p]; } });

    // one bubble per stop with several buses
    const seenGroup = {};
    Object.keys(groups).forEach(id => {
      const list = groups[id];
      const stop = byId[id];
      if (list.length < 2 || !stop) return;
      seenGroup[id] = true;
      const dim = this.filter && !list.some(b => b.route === this.filter) ? 'dimmed' : '';
      const dots = list.map(b => `<i style="background:${routeColor(b.route)}"></i>`).join('');
      const html = `<span class="bus-group ${dim}">${dots}<b>${esc(t('buses_n', { n: list.length }))}</b></span>`;
      let g = this.groupMarkers[id];
      if (!g) {
        g = L.marker([stop.lat, stop.lon], { icon: L.divIcon({ html, className: '', iconSize: null }), zIndexOffset: 900 }).addTo(this.map);
        g._html = html;
        this.groupMarkers[id] = g;
      } else if (g._html !== html) {
        g.setIcon(L.divIcon({ html, className: '', iconSize: null }));
        g._html = html;
      }
      g.bindPopup(`<b>${esc(stop.name)}</b><br>` + list.map(b => `${routeBadge(b.route)} <b>${esc(b.plate)}</b> · ${b.status === 'ACTIVE'
        ? esc(t('bus_tip_on', { onboard: b.onboard, free: b.free })) : esc(t('out_of_service_lc'))}`).join('<br>'));
    });
    Object.keys(this.groupMarkers).forEach(id => { if (!seenGroup[id]) { this.map.removeLayer(this.groupMarkers[id]); delete this.groupMarkers[id]; } });
  }

  /** Moves a marker smoothly along a list of [lat,lon] points (the real road) in about 2 seconds. */
  animate(marker, pts, end, done) {
    if (!pts || pts.length < 2) { marker.setLatLng(end); if (done) done(); return; }
    if (marker._anim) {
      // still driving the last move: finish that road first, then go on, instead of jumping to the new start
      cancelAnimationFrame(marker._anim);
      const rest = marker._rest ? marker._rest() : [];
      if (rest.length) {
        const last = rest[rest.length - 1];
        if (pts[0][0] === last[0] && pts[0][1] === last[1]) pts = pts.slice(1);
        pts = rest.concat(pts);
      }
    }
    const lens = [0];
    for (let i = 1; i < pts.length; i++) lens.push(lens[i - 1] + metresBetween(pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1]));
    const total = lens[lens.length - 1] || 1;
    const start = performance.now();
    // one steady pace for every move, 8 ms per metre (1 km takes 8 s): a long shortcut takes longer, it does not race
    const duration = Math.min(90000, Math.max(3000, total * 8));
    const step = now => {
      const f = Math.min(1, (now - start) / duration);
      // gentle start and stop, steady speed in between
      const a = .1, k = 2 * a * (1 - a);
      const eased = f < a ? f * f / k : f > 1 - a ? 1 - (1 - f) * (1 - f) / k : (f - a / 2) / (1 - a);
      const d = eased * total;
      let i = 1;
      while (i < lens.length - 1 && lens[i] < d) i++;
      const segF = (d - lens[i - 1]) / ((lens[i] - lens[i - 1]) || 1);
      const here = [pts[i - 1][0] + (pts[i][0] - pts[i - 1][0]) * segF, pts[i - 1][1] + (pts[i][1] - pts[i - 1][1]) * segF];
      marker.setLatLng(here);
      marker._rest = () => [here].concat(pts.slice(i));
      if (f < 1) marker._anim = requestAnimationFrame(step);
      else { marker._anim = null; marker._rest = null; marker.setLatLng(end); if (done) done(); }
    };
    marker._anim = requestAnimationFrame(step);
  }

  /** 📍 pins for the trip's pickup (route colour) and drop-off (red). Pass nulls to remove them. */
  showTripPins(pickupId, dropoffId, color) {
    if (!this.byId) return;
    const key = [pickupId, dropoffId, color].join('|');
    if (key === this.pinKey) return;
    this.pinKey = key;
    (this.pinLayers || []).forEach(l => this.map.removeLayer(l));
    this.pinLayers = [];
    const pin = (id, fill, label) => {
      const s = this.byId[id];
      if (!s) return;
      const html = `<div class="trip-pin"><svg viewBox="0 0 24 32" width="30" height="40"><path d="M12 0C5.4 0 0 5.2 0 11.7 0 20.5 12 32 12 32s12-11.5 12-20.3C24 5.2 18.6 0 12 0z" fill="${fill}" stroke="#fff" stroke-width="2"/><circle cx="12" cy="11.5" r="4.5" fill="#fff"/></svg></div>`;
      const m = L.marker([s.lat, s.lon], { icon: L.divIcon({ html, className: '', iconSize: [30, 40], iconAnchor: [15, 40] }), zIndexOffset: 2500 }).addTo(this.map);
      m.bindTooltip(`${label} · ${s.name}`, { direction: 'top', offset: [0, -38] });
      this.pinLayers.push(m);
    };
    if (pickupId && dropoffId && pickupId !== dropoffId) {
      pin(pickupId, color || '#2563eb', t('pickup'));
      pin(dropoffId, '#dc2626', t('dropoff'));
    }
  }

  /** "You are here" dot and a dotted walking line to the pickup with "🚶 4 min · 290 m" (the route comes from Java). */
  showWalk(here, walk) {
    (this.walkLayers || []).forEach(l => this.map.removeLayer(l));
    this.walkLayers = [];
    if (!here) return;
    const dot = L.circleMarker([here.lat, here.lon], { radius: 8, color: '#fff', weight: 3, fillColor: '#ec4899', fillOpacity: 1 }).addTo(this.map);   // you are here: pink
    dot.bindTooltip(t('you_are_here'));
    this.walkLayers.push(dot);
    if (here.accuracy && here.accuracy < 300) {
      this.walkLayers.push(L.circle([here.lat, here.lon], { radius: here.accuracy, color: '#ec4899', weight: 0, fillOpacity: .12, interactive: false }).addTo(this.map));
    }
    if (!walk || walk.atStop || !walk.points) return;
    const line = L.polyline(walk.points, { color: '#1a73e8', weight: 6, opacity: .95, dashArray: '1 11', lineCap: 'round' }).addTo(this.map);
    // the walking time sits above the "you are here" dot, so it never covers the pickup pin
    dot.unbindTooltip();
    dot.bindTooltip(`🚶 ${t('walk_label', { min: walk.minutes, m: walk.metres })}`, { permanent: true, direction: 'top', offset: [0, -10], className: 'walk-label' });
    this.walkLayers.push(line);
    if (!this.walkFitted) {                         // show the whole walk once, not on every update
      this.walkFitted = true;
      this.map.fitBounds(line.getBounds().extend([here.lat, here.lon]), this.fitOpts());
    }
  }

  /** Shortcut advisory preview: the normal route as a grey dashed line and the shortcut in green
      (both paths come from Java). Pass nulls to remove it. */
  showShortcut(routeIds, shortIds) {
    if (!this.byId) return;                     // map not drawn yet: try again on the next update
    const key = (routeIds || []).join(',') + '|' + (shortIds || []).join(',');
    if (key === this.shortcutKey) return;
    this.shortcutKey = key;
    (this.shortcutLayers || []).forEach(l => this.map.removeLayer(l));
    this.shortcutLayers = [];
    if (!routeIds || !shortIds) return;
    const pts = ids => {
      let out = [];
      for (let i = 0; i + 1 < ids.length; i++) {
        const leg = roadPoints(ids[i], ids[i + 1], this.byId);
        if (out.length && leg.length && leg[0][0] === out[out.length - 1][0] && leg[0][1] === out[out.length - 1][1]) leg.shift();
        out = out.concat(leg);
      }
      return out;
    };
    const route = L.polyline(pts(routeIds), { color: '#64748b', weight: 6, opacity: .85, dashArray: '2 10', lineCap: 'round' }).addTo(this.map);
    const shortcut = L.polyline(pts(shortIds), { color: '#16a34a', weight: 8, opacity: .95, lineCap: 'round', lineJoin: 'round' }).addTo(this.map);
    route.bindTooltip(t('route_way'));
    shortcut.bindTooltip(t('shortcut_way'));
    this.shortcutLayers = [route, shortcut];
    this.map.fitBounds(route.getBounds().extend(shortcut.getBounds()), this.fitOpts());
  }

  /** Highlight a path (array of stop IDs) in the given colour, following real road shapes. */
  showRoute(stopIds, color) {
    // wait for the road geometry too, or early calls draw straight fallbacks
    // and highlightKey would then cache the wrong straight line forever
    ROAD_GEOMETRY_READY.then(() => this.drawHighlight(stopIds, color));
  }

  drawHighlight(stopIds, color) {
    const key = (stopIds || []).join(',') + color;
    if (key === this.highlightKey) return;
    this.highlightKey = key;
    if (this.highlight) { this.map.removeLayer(this.highlight); this.highlight = null; }
    if (!stopIds || stopIds.length < 2 || !this.byId) { if (this.campus) this.map.fitBounds(this.campus, this.fitOpts()); return; }
    let pts = [];
    const missingLegs = [];
    for (let i = 0; i + 1 < stopIds.length; i++) {
      if (legNeedsGeometry(stopIds[i], stopIds[i + 1])) missingLegs.push([stopIds[i], stopIds[i + 1]]);
      const leg = roadPoints(stopIds[i], stopIds[i + 1], this.byId);
      if (pts.length && leg.length && leg[0][0] === pts[pts.length - 1][0] && leg[0][1] === pts[pts.length - 1][1]) leg.shift();
      pts = pts.concat(leg);
    }
    if (pts.length < 2) return;
    this.highlight = L.polyline(pts, { color: color || '#2563eb', weight: 8, opacity: .95, lineCap: 'round', lineJoin: 'round' }).addTo(this.map);
    this.map.fitBounds(this.highlight.getBounds(), this.fitOpts());
    // any leg that would be a straight line: get the real road shape, then redraw
    if (missingLegs.length) {
      const byId = this.byId;
      Promise.all(missingLegs.map(([a, b]) => fetchLegGeometry(a, b, byId)))
        .then(results => {
          if (results.some(Boolean)) {
            this.highlightKey = '';   // force redraw with the fetched shapes
            this.drawHighlight(stopIds, color);
          }
        });
    }
  }
}
