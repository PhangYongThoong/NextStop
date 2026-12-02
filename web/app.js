/* NextStop website: one website for passengers and drivers (drivers also run the fleet).
   After login the tabs and screens depend on the account's role. */
'use strict';

let me = null;          // logged-in user
let state = null;       // latest /api/state
let liveMap = null;
let currentTab = null;
let pollTimer = null;
let lastKeys = {};      // avoid re-rendering parts that did not change
let mapPath = null, mapColor = null;
let gpsWatch = null, gpsLastSent = 0, wakeLock = null;
let schedRoute = null;
let bkFilter = '';
let adminBookings = [];
let fridayToastShown = false;
let pickupId = 'S01', dropoffId = null;   // chosen stops for a new booking
let lastTicket = null;                    // last booking seen, for arrival alerts
let alerted = {};                         // booking id -> alert already given
let audioCtx = null;
let myBus = null;                         // driver's own bus from the last update
let loginRole = 'PASSENGER';              // chosen with the Passenger / Driver switch on the login page
const DEMO_ACCOUNTS = { PASSENGER: { id: 'P01', pw: 'pass123' }, DRIVER: { id: 'D02', pw: 'drive123' } };

const TABS = {
  PASSENGER: [
    { id: 'ride', key: 'tab_ride', ico: '🚌', map: true },
    { id: 'schedule', key: 'tab_schedule', ico: '🕒' },
    { id: 'ai', key: 'tab_ai', ico: '💬' },
    { id: 'trips', key: 'tab_trips', ico: '🧾' }
  ],
  DRIVER: [
    { id: 'drive', key: 'tab_drive', ico: '🛑', map: true },
    { id: 'dispatch', key: 'tab_dispatch', ico: '📊' },
    { id: 'schedule', key: 'tab_schedule', ico: '🕒' }
  ]
};

// ======================= start-up =======================

document.addEventListener('DOMContentLoaded', async () => {
  removeOldAppInstall();
  applyI18n(document);
  $$('[data-theme-btn]').forEach(b => b.onclick = () => { Theme.toggle(); });
  $$('[data-lang-btn]').forEach(b => b.onclick = () => Lang.toggle());
  Theme.apply(Theme.current());
  wireLogin();
  wirePassenger();
  wireDriver();
  wireFleet();
  $('#logoutBtn').onclick = logout;
  $('#grab').onclick = () => { $('#sheet').classList.toggle('collapsed'); setTimeout(updateMapPadding, 320); };
  window.addEventListener('resize', () => updateMapPadding());

  if (Api.token) {
    try {
      const r = await Api.call('/api/me');
      return enterApp(r.user);
    } catch (e) { Api.token = null; }
  }
  showLogin();
});

/** NextStop is a plain website now. Phones that installed the earlier app version
    still have its offline cache; remove it so they always load the latest pages. */
function removeOldAppInstall() {
  try {
    if ('serviceWorker' in navigator) navigator.serviceWorker.getRegistrations().then(rs => rs.forEach(r => r.unregister())).catch(() => {});
    if (window.caches) caches.keys().then(keys => keys.forEach(k => caches.delete(k))).catch(() => {});
  } catch (e) { /* not supported */ }
}

document.addEventListener('visibilitychange', () => { if (!document.hidden && me) poll(); });

/** Called by Lang.toggle(): redraw everything built in JavaScript. */
function onLangChange() {
  lastKeys = {};
  setLoginRole(loginRole);
  if (!me) return;
  buildTabbar();
  $('#whoRole').textContent = t('role_' + me.role) + (me.plate ? ' · ' + me.plate : '');
  renderStopFields();
  if (liveMap && liveMap.pickerReady) liveMap.renderRoutePicker(liveMap.filter);
  if (currentTab === 'schedule') renderSchedule(true);
  if (me.role === 'DRIVER' && state) renderCharts();
  if (!AICamera.running && $('#camBtn')) $('#camBtn').textContent = t('cam_start');
  if (gpsWatch === null && $('#gpsStatus')) $('#gpsStatus').textContent = t('gps_off');
  poll();
}

function showLogin() {
  $('#appView').classList.add('hidden');
  $('#loginView').classList.remove('hidden');
  // always come back to the normal log-in form (not sign-up or reset)
  $('#signupForm').classList.add('hidden');
  $('#resetForm').classList.add('hidden');
  $('#loginForm').classList.remove('hidden');
}

function onLoggedOut() {
  stopGps();
  clearInterval(pollTimer);
  me = null;
  Api.token = null;
  showLogin();
  toast(t('relogin'));
}

/** Passenger / Driver switch on the login page. Shows the matching demo account. */
function setLoginRole(role) {
  loginRole = role;
  Store.set('st_login_role', role);
  $$('.role-switch button').forEach(b => {
    const on = b.dataset.role === role;
    b.classList.toggle('on', on);
    b.setAttribute('aria-checked', on ? 'true' : 'false');
  });
  $('#signupRow').classList.toggle('hidden', role !== 'PASSENGER');   // only passengers can sign up
  $('#forgotRow').classList.toggle('hidden', role !== 'PASSENGER');   // ...and reset with a recovery code
  const demo = DEMO_ACCOUNTS[role];
  $('#demoFill').innerHTML = `
    <span class="demo-text"><small>${esc(t('demo_account'))}</small>
      <span class="demo-creds"><code>${esc(demo.id)}</code><code>${esc(demo.pw)}</code></span></span>
    <span class="demo-action">${esc(t('demo_tap'))}</span>`;
}

function wireLogin() {
  $$('.role-switch button').forEach(b => b.onclick = () => setLoginRole(b.dataset.role));
  $('#demoFill').onclick = () => {                 // fills in the demo ID and password for the chosen role
    const demo = DEMO_ACCOUNTS[loginRole];
    $('#loginId').value = demo.id;
    $('#loginPw').value = demo.pw;
    $('#loginForm button[type=submit]').focus();
  };
  setLoginRole(Store.get('st_login_role') === 'DRIVER' ? 'DRIVER' : 'PASSENGER');
  $('#toSignup').onclick = () => { $('#loginForm').classList.add('hidden'); $('#signupForm').classList.remove('hidden'); };
  $('#toLogin').onclick = () => { $('#signupForm').classList.add('hidden'); $('#loginForm').classList.remove('hidden'); };
  $('#loginForm').onsubmit = async e => {
    e.preventDefault();
    try {
      const r = await Api.call('/api/login', { id: $('#loginId').value.trim(), password: $('#loginPw').value, role: loginRole });
      Api.token = r.token;
      $('#loginPw').value = '';
      enterApp(r.user);
    } catch (err) { showError(err); }
  };
  $('#signupForm').onsubmit = async e => {
    e.preventDefault();
    try {
      const r = await Api.call('/api/signup', { id: $('#suId').value.trim(), name: $('#suName').value.trim(), matric: $('#suMatric').value.trim(), password: $('#suPw').value });
      Api.token = r.token;
      await showRecoveryCode(r.recoveryCode, t('welcome', { name: r.user.name }));
      enterApp(r.user);
    } catch (err) { showError(err); }
  };

  // ---------- forgot password (recovery code) ----------
  const showForm = id => ['#loginForm', '#signupForm', '#resetForm'].forEach(f => $(f).classList.toggle('hidden', f !== id));
  $('#toReset').onclick = () => { $('#rsId').value = $('#loginId').value; showForm('#resetForm'); };
  $('#resetBack').onclick = () => showForm('#loginForm');
  $('#resetForm').onsubmit = async e => {
    e.preventDefault();
    try {
      const id = $('#rsId').value.trim();
      const r = await Api.call('/api/reset-password', { id, code: $('#rsCode').value, password: $('#rsPw').value });
      $('#rsCode').value = '';
      $('#rsPw').value = '';
      await showRecoveryCode(r.recoveryCode, t('reset_done'));
      setLoginRole('PASSENGER');
      $('#loginId').value = id;
      $('#loginPw').value = '';
      showForm('#loginForm');
      $('#loginPw').focus();
    } catch (err) { showError(err); }
  };
}

/** Shows a recovery code once, with a Copy button. Resolves when the user closes it. */
function showRecoveryCode(code, title) {
  return new Promise(resolve => {
    formDialog(title, `
      <div class="muted">${esc(t('code_intro'))}</div>
      <div class="recovery-code" id="rcCode">${esc(code)}</div>
      <div class="banner"><span class="em">⚠</span><div>${esc(t('code_once'))}</div></div>
      <div class="actions"><button class="btn-soft" id="rcCopy">${esc(t('copy'))}</button>
        <button class="btn-primary" id="rcOk">${esc(t('code_saved'))}</button></div>`, (el, close) => {
      $('#rcCopy', el).onclick = async () => {
        try { await navigator.clipboard.writeText(code); toast(t('copied')); }
        catch (e) {                                         // older browsers / http: select the text instead
          const range = document.createRange(); range.selectNodeContents($('#rcCode', el));
          const sel = window.getSelection(); sel.removeAllRanges(); sel.addRange(range);
        }
      };
      $('#rcOk', el).onclick = close;
    }, resolve);
  });
}

async function logout() {
  try { await Api.call('/api/logout', {}); } catch (e) { /* ignore */ }
  stopGps();
  AICamera.stop();
  clearInterval(pollTimer);
  Api.token = null;
  me = null;
  lastKeys = {};
  showLogin();
}

function buildTabbar() {
  const tabs = TABS[me.role];
  $('#tabbar').innerHTML = tabs.map(tb => `<button data-tab="${tb.id}"><span class="ico">${tb.ico}</span>${esc(t(tb.key))}</button>`).join('');
  $$('#tabbar button').forEach(b => b.onclick = () => openTab(b.dataset.tab));
  $$('#tabbar button').forEach(b => b.classList.toggle('on', b.dataset.tab === currentTab));
}

function enterApp(user) {
  if (!TABS[user.role]) { Api.token = null; return showLogin(); }   // e.g. an old admin login
  me = user;
  lastKeys = {};
  $('#loginView').classList.add('hidden');
  $('#appView').classList.remove('hidden');
  $('#avatar').textContent = user.name.split(' ').map(w => w[0]).join('').slice(0, 2).toUpperCase();
  $('#whoName').textContent = user.name;
  $('#whoRole').textContent = t('role_' + user.role) + (user.plate ? ' · ' + user.plate : '');
  buildTabbar();
  if (!liveMap) {
    liveMap = new LiveMap($('#map'));
    liveMap.onStopClick = onMapStopClick;
  }
  openTab(TABS[user.role][0].id);

  clearInterval(pollTimer);
  pollTimer = setInterval(() => { if (!document.hidden) poll(); }, 2000);
  poll();
}

function openTab(id) {
  currentTab = id;
  const tab = TABS[me.role].find(x => x.id === id);
  $$('#tabbar button').forEach(b => b.classList.toggle('on', b.dataset.tab === id));
  $$('.page').forEach(p => p.classList.toggle('hidden', p.id !== 'page-' + id));
  $('#sheet').classList.toggle('hidden', !tab.map);
  $('#routePicker').style.visibility = tab.map ? '' : 'hidden';
  ['ride', 'drive'].forEach(p => $('#panel-' + p).classList.toggle('hidden', p !== id));
  if (tab.map) { updateMapPadding(); liveMap.resize(); }
  if (id === 'schedule' && state) renderSchedule(true);
  if (id === 'dispatch') { loadReport(); if (state) renderCharts(); }
  if (id === 'ai') setTimeout(() => window.scrollTo(0, document.body.scrollHeight), 50);
}

/** Tell the map how much of it is covered by the sheet so routes stay visible. */
function updateMapPadding() {
  if (!liveMap) return;
  const desktop = window.innerWidth >= 900;
  const sheet = $('#sheet');
  if (desktop) liveMap.setPadding(0, sheet.offsetWidth);
  else liveMap.setPadding(sheet.offsetHeight, 0);
}

// ======================= polling =======================

let polling = false;
async function poll() {
  if (polling || !me) return;
  polling = true;
  try {
    state = await Api.call('/api/state');
    if (!dropoffId) initStops();
    if (me.role === 'PASSENGER') await refreshPassenger();
    else { await refreshDriver(); await refreshFleet(); }
    if (currentTab === 'schedule') renderSchedule(false);
    liveMap.update(state, { myPlate: myPlate() });
    liveMap.showRoute(mapPath, mapColor);
    fridayToast();
  } catch (err) {
    if (err.status === 0) toast(t('server_unreachable'));
  } finally {
    polling = false;
  }
}

function myPlate() {
  if (!me) return null;
  return me.role === 'DRIVER' ? me.plate : (me._bookingPlate || null);
}

function changed(key, value) {
  const v = JSON.stringify(value);
  if (lastKeys[key] === v) return false;
  lastKeys[key] = v;
  return true;
}

function fridayToast() {
  if (!fridayToastShown && state.service.friday && state.service.state === 'OPEN') {
    fridayToastShown = true;
    toast('🕌 ' + fridayText(state.service.friday));
  }
}

function stopById(id) { return state.stops.find(x => x.id === id); }
function stopName(id) { const s = stopById(id); return s ? s.name : id; }

/** Stops a route visits going from one stop to another, following its loop. */
function loopStops(route, from, to) {
  const n = route.stops.length, i = route.stops.indexOf(from), j = route.stops.indexOf(to);
  if (i < 0 || j < 0) return null;
  const out = [from];
  for (let k = (i + 1) % n; ; k = (k + 1) % n) { out.push(route.stops[k]); if (k === j) break; }
  return out;
}

/** Same rule as ShuttleRoute.servesTrip in Java: the loop never ends, so a bus on it can take
    a passenger between any two different stops it serves (riding through UM Central is fine). */
function servesTrip(route, a, b) {
  const i = route.stops.indexOf(a), j = route.stops.indexOf(b);
  return i >= 0 && j >= 0 && i !== j;
}

/** Stops passed riding from a to b on a loop (fewer = shorter ride). */
function loopHops(route, a, b) {
  const n = route.stops.length, i = route.stops.indexOf(a), j = route.stops.indexOf(b);
  return (j - i + n) % n;
}

function routesServing(a, b) { return state.routes.filter(r => servesTrip(r, a, b)); }

/** Change stop for a trip that needs two buses (UM Central first), or null. */
function transferStop(a, b) {
  const order = state.stops.slice().sort((x, y) => (y.name === 'UM Central') - (x.name === 'UM Central'));
  const hub = order.find(s => s.id !== a && s.id !== b && routesServing(a, s.id).length && routesServing(s.id, b).length);
  return hub ? hub.id : null;
}

// ======================= passenger: choosing stops =======================

function initStops() {
  if (!stopById(pickupId)) pickupId = state.stops[0].id;
  dropoffId = state.stops.length > 2 ? state.stops[2].id : state.stops[1].id;
  renderStopFields();
}

function renderStopFields() {
  if (!state) return;
  $('#pickupName').textContent = pickupId ? stopName(pickupId) : t('choose_stop');
  $('#dropoffName').textContent = dropoffId ? stopName(dropoffId) : t('choose_stop');
  renderRouteHint();
}

function recentStops() {
  try { return JSON.parse(Store.get('st_recent') || '[]').filter(id => stopById(id)); } catch (e) { return []; }
}

function rememberStops(ids) {
  const list = ids.concat(recentStops().filter(id => !ids.includes(id))).slice(0, 6);
  Store.set('st_recent', JSON.stringify(list));
}

/** Searchable stop list (with recent stops on top). which = 'pickup' | 'dropoff'. */
function openStopPicker(which) {
  formDialog(t(which === 'pickup' ? 'pickup' : 'dropoff'), `
    <input id="stopSearch" placeholder="${esc(t('search_stops'))}" autocomplete="off" style="margin-bottom:10px">
    <div id="stopRecent"></div>
    <div class="tiny" style="margin:8px 0 4px">${esc(t('all_stops'))}</div>
    <div id="stopList" class="stop-list"></div>
    <div class="actions"><button class="btn-soft" id="stopClose">${esc(t('close'))}</button></div>`, (el, close) => {
    const choose = id => {
      if (which === 'pickup') pickupId = id; else dropoffId = id;
      renderStopFields();
      close();
    };
    const row = s => {
      const codes = state.routes.filter(r => r.stops.includes(s.id)).map(r => r.code);
      return `<button class="stop-item" data-id="${esc(s.id)}"><span><b>${esc(s.name)}</b>
        ${s.waiting ? `<small class="muted"> · ${esc(t('waiting_n', { n: s.waiting }))}</small>` : ''}</span>
        <span class="row" style="gap:3px">${codes.map(routeBadge).join('')}</span></button>`;
    };
    const render = () => {
      const q = $('#stopSearch', el).value.trim().toLowerCase().replace(/\s+/g, '');
      const hits = state.stops.filter(s => !q || (s.name + s.id).toLowerCase().replace(/\s+/g, '').includes(q));
      $('#stopList', el).innerHTML = hits.length ? hits.map(row).join('') : `<div class="muted small">${esc(t('no_match'))}</div>`;
      const recent = q ? [] : recentStops();
      $('#stopRecent', el).innerHTML = recent.length
        ? `<div class="tiny" style="margin-bottom:6px">${esc(t('recent'))}</div><div class="row wrap" style="gap:6px">${recent.map(id =>
          `<button class="chip-btn" data-id="${esc(id)}">${esc(stopName(id))}</button>`).join('')}</div>` : '';
      $$('[data-id]', el).forEach(b => b.onclick = e => { if (!e.target.closest('[data-route]')) choose(b.dataset.id); });
    };
    $('#stopSearch', el).oninput = render;
    $('#stopClose', el).onclick = close;
    render();
    setTimeout(() => $('#stopSearch', el).focus(), 50);
  });
}

/** Tapping a stop on the map lets a passenger use it as pickup or drop-off. */
function onMapStopClick(id) {
  if (!me || me.role !== 'PASSENGER' || currentTab !== 'ride' || me._bookingPlate || me._hasTrip) return;
  const s = stopById(id);
  const codes = state.routes.filter(r => r.stops.includes(id)).map(r => r.code);
  formDialog(s.name, `<div class="row wrap" style="gap:6px">${codes.map(routeBadge).join('')}
      ${s.waiting ? `<span class="muted small">${esc(t('waiting_n', { n: s.waiting }))}</span>` : ''}</div>
    <div class="actions"><button class="btn-soft" id="sClose">${esc(t('close'))}</button>
      <button class="btn-primary" id="sPick">${esc(t('pick_here'))}</button><button id="sDrop">${esc(t('drop_here'))}</button></div>`, (el, close) => {
    $('#sClose', el).onclick = close;
    $('#sPick', el).onclick = () => { pickupId = id; renderStopFields(); close(); };
    $('#sDrop', el).onclick = () => { dropoffId = id; renderStopFields(); close(); };
  });
}

// ======================= passenger: booking and ticket =======================

function wirePassenger() {
  $('#pickupBtn').onclick = () => openStopPicker('pickup');
  $('#dropoffBtn').onclick = () => openStopPicker('dropoff');
  $('#swapBtn').onclick = () => { const x = pickupId; pickupId = dropoffId; dropoffId = x; renderStopFields(); };
  $('#newCodeBtn').onclick = async () => {
    if (!(await confirmDialog(t('new_code_q'), t('new_code_msg'), t('new_code_btn')))) return;
    try {
      const r = await Api.call('/api/passenger/recovery-code', {});
      await showRecoveryCode(r.recoveryCode, t('recovery_code'));
    } catch (err) { showError(err); }
  };
  $('#bookBtn').onclick = async () => {
    unlockAudio();
    const btn = $('#bookBtn');
    btn.disabled = true;
    try {
      const r = await Api.call('/api/passenger/book', { pickup: pickupId, dropoff: dropoffId });
      const bk = r.booking;
      rememberStops([pickupId, dropoffId]);
      let msg = t('booked_msg', { id: esc(bk.id), plate: esc(bk.plate), line: esc(routeLabel(bk.line)), stop: esc(bk.pickupName), eta: bk.liveEta });
      if (bk.note) msg += '\n\n' + t('booked_reassigned', { note: esc(bk.note) });
      if (bk.next) msg += '\n\n' + t('booked_transfer', { hub: esc(bk.next.pickupName), lines: esc(bk.next.lines), stop: esc(bk.next.dropoffName) });
      await showDialog(t('booked'), msg);
      lastKeys.ticket = '';
      poll();
    } catch (err) { showError(err); }
    btn.disabled = false;
  };
  $('#compareBtn').onclick = compareDialog;
  $('#nearBtn').onclick = () => {
    if (!navigator.geolocation) return showError({ title: t('no_gps'), message: t('no_gps_msg') });
    if (!window.isSecureContext) return showError({ title: t('loc_https'), message: t('loc_https_msg') });
    toast(t('finding_stop'));
    navigator.geolocation.getCurrentPosition(pos => {
      let best = null, bestM = Infinity;
      state.stops.forEach(s => {
        const m = metresBetween(pos.coords.latitude, pos.coords.longitude, s.lat, s.lon);
        if (m < bestM) { bestM = m; best = s; }
      });
      if (best) {
        pickupId = best.id;
        renderStopFields();
        toast(bestM > 3000 ? t('far_campus', { name: best.name }) : t('nearest_stop', { name: best.name, m: Math.round(bestM) }));
      }
    }, err => showError({ title: t('loc_unavailable'), message: err.message }), { enableHighAccuracy: true, timeout: 10000 });
  };
  $('#chatForm').onsubmit = e => { e.preventDefault(); askAI($('#chatText').value); };
  $$('#suggest button').forEach(b => b.onclick = () => askAI(b.textContent));
}

/** Which routes serve the chosen stops (or where to change), and when the next one leaves. Also previews the path. */
function renderRouteHint() {
  if (!state || !pickupId || !dropoffId) return;
  const p = pickupId, d = dropoffId;
  const serving = routesServing(p, d);
  let html;
  mapPath = null; mapColor = null;
  if (p === d) html = `<div class="banner">${esc(t('same_stop'))}</div>`;
  else if (serving.length) {
    // both loop directions serve every stop: show each with its ride length and next bus, shortest ride first
    const opts = serving.map(r => ({ r, hops: loopHops(r, p, d), wait: r.nextBus[r.stops.indexOf(p)], seats: r.nextBusSeats[r.stops.indexOf(p)] }))
      .sort((x, y) => x.hops - y.hops);
    html = `<div class="stack" style="gap:6px">${opts.map((o, i) => `<div class="row" style="gap:8px;align-items:flex-start">${routeBadge(o.r.code)}
      <span class="small" style="flex:1"><b>${esc(o.wait < 0 ? t('no_bus_now') : o.wait === 0 ? t('bus_at_stop') : t('next_bus_in', { min: o.wait }))}</b>${o.wait < 0 ? '' : ' · ' + esc(o.seats > 0 ? t('seats_free', { n: o.seats }) : t('bus_full'))}
      · ${esc(t('n_stops_ride', { n: o.hops }))}${i === 0 && opts.length > 1 ? ' · ' + esc(t('shorter_ride')) : ''}</span></div>`).join('')}
</div>`;
    mapPath = loopStops(opts[0].r, p, d);
    mapColor = routeColor(opts[0].r.code);
  } else {
    const hub = transferStop(p, d);
    if (!hub) html = `<div class="banner">${esc(t('no_route'))}</div>`;
    else {
      const a = routesServing(p, hub), b = routesServing(hub, d);
      html = `<div class="row wrap" style="gap:6px">${a.map(r => routeBadge(r.code)).join('')}
        <span class="small">→ ${esc(t('change_at', { hub: stopName(hub) }))} →</span>${b.map(r => routeBadge(r.code)).join('')}</div>`;
      mapPath = loopStops(a[0], p, hub).concat(loopStops(b[0], hub, d).slice(1));
      mapColor = routeColor(a[0].code);
    }
  }
  $('#routeHint').innerHTML = html;
  if (me && me.role === 'PASSENGER' && !me._hasTrip && liveMap) liveMap.showRoute(mapPath, mapColor);
}

async function refreshPassenger() {
  const r = await Api.call('/api/passenger/booking');
  const bk = r.active;
  me._hasTrip = !!bk;
  me._bookingPlate = bk && bk.status !== 'WAITING' ? bk.plate : null;
  if (bk) {
    mapPath = bk.route;
    mapColor = routeColor(bk.line || (bk.lines || '').split(',')[0].trim());
  }
  arrivalAlert(bk);

  if (changed('rideBanners', state.service)) $('#rideBanners').innerHTML = serviceBanners(state.service);

  if (changed('ticket', [bk, r.latest && r.latest.id, r.latest && r.latest.status])) {
    $('#ticketArea').innerHTML = bk ? ticketHtml(bk) : lastTripHtml(r.latest);
    $('#bookArea').classList.toggle('hidden', !!bk);
    const cancel = $('#cancelBtn');
    if (cancel) cancel.onclick = cancelBooking;
    const ask = $('#askBtn');
    if (ask) ask.onclick = () => openTab('ai');
    if (!bk) renderRouteHint();
    updateMapPadding();
  }


  if (changed('trips', r.history)) {
    $('#tripList').innerHTML = r.history.length ? r.history.map(x => `
      <div class="list-item">
        ${x.line ? routeBadge(x.line) : '<span class="route-badge" style="background:#94a3b8">…</span>'}
        <div style="flex:1"><b>${esc(x.pickupName)}</b> → <b>${esc(x.dropoffName)}</b>
          <div class="muted small">${esc(x.id)} · ${esc(x.plate)} · ${esc(x.createdAt)}</div>
          ${x.note ? `<div class="small" style="color:var(--amber)">${esc(x.note)}</div>` : ''}</div>
        ${chip(x.status)}
      </div>`).join('') : `<div class="muted">${esc(t('no_trips'))}</div>`;
  }
}

function ticketHtml(bk) {
  if (bk.status === 'WAITING') return waitingTicketHtml(bk);
  const confirmed = bk.status === 'CONFIRMED';
  const color = routeColor(bk.line);
  const eta = bk.liveEta < 0 ? '–' : bk.liveEta;
  const total = Math.max(bk.eta, bk.liveEta, 1);
  const progress = confirmed ? Math.max(0.06, 1 - bk.liveEta / total) : 0.5;
  const C = 2 * Math.PI * 34;
  const stops = bk.route.map(id => {
    const end = id === bk.pickupId || id === bk.dropoffId;
    const label = id === bk.pickupId ? t('pickup_tag') : id === bk.dropoffId ? t('dropoff_tag') : '';
    return `<li class="${end ? 'end' : 'skip'}">${esc(stopName(id))}<span class="muted">${esc(label)}</span></li>`;
  }).join('');
  const near = confirmed && bk.stopsAway >= 0 && bk.stopsAway <= 1;
  return `
  <div class="stack">
    <div class="row">
      <div style="min-width:0">
        <div class="tiny">${esc(confirmed ? t('bus_coming') : t('on_board'))}</div>
        <div class="plate-big">${esc(bk.plate)}</div>
        <div class="row wrap" style="gap:6px">${routeBadge(bk.line)}${chip(bk.status)}<span class="muted small">${esc(bk.id)}</span>
          ${bk.stopsAway >= 0 ? `<span class="muted small">· ${esc(t('stops_away', { n: bk.stopsAway }))}</span>` : ''}</div>
      </div>
      <div class="spacer"></div>
      <div class="eta-ring ${near ? 'pulse' : ''}">
        <svg width="80" height="80"><circle cx="40" cy="40" r="34" fill="none" stroke="var(--soft)" stroke-width="7"/>
          <circle cx="40" cy="40" r="34" fill="none" stroke="${color}" stroke-width="7" stroke-linecap="round"
            stroke-dasharray="${C}" stroke-dashoffset="${C * (1 - progress)}"/></svg>
        <div class="num"><div><b>${eta}</b><span>${esc(t('min'))}</span></div></div>
      </div>
    </div>
    ${near ? `<div class="banner green arriving"><span class="em">🔔</span><div><b>${esc(t('arriving_title'))}</b><br>${esc(bk.stopsAway === 0
      ? t('arrived_msg', { plate: bk.plate, stop: bk.pickupName })
      : t('arriving_msg', { plate: bk.plate, n: bk.stopsAway, stop: bk.pickupName }))}</div></div>` : ''}
    ${bk.note && bk.note.startsWith('Reassigned') ? `<div class="banner"><span class="em">⚠</span><div>${esc(t('moved_to', { note: bk.note, plate: bk.plate }))}</div></div>` : ''}
    ${confirmed ? `<div class="banner info"><span class="em">📍</span><div>${t('wait_at', { stop: esc(bk.pickupName) })}</div></div>`
                : `<div class="banner green"><span class="em">🚌</span><div>${t('getting_off', { stop: esc(bk.dropoffName) })}</div></div>`}
    ${bk.next ? `<div class="banner info"><span class="em">🔁</span><div>${t('transfer_next', { hub: esc(bk.next.pickupName), lines: esc(bk.next.lines), stop: esc(bk.next.dropoffName) })}</div></div>` : ''}
    <div><div class="tiny" style="margin-bottom:8px">${esc(t('route_line', { line: routeLabel(bk.line), km: bk.routeKm, min: bk.routeMin }))}</div>
      <ul class="timeline" style="--line:${color}">${stops}</ul></div>
    <div class="row">
      ${confirmed ? `<button class="btn-danger-soft" id="cancelBtn" style="flex:1">${esc(t('cancel'))}</button>` : ''}
      <button id="askBtn" style="flex:2">${esc(t('ask_assistant'))}</button>
    </div>
  </div>`;
}

/** Second leg of a trip with a change of bus, before a bus is assigned. */
function waitingTicketHtml(bk) {
  const code = (bk.lines || '').split(',')[0].trim();
  return `
  <div class="stack">
    <div><div class="tiny">${esc(t('waiting_connection'))}</div>
      <div class="row wrap" style="gap:6px;margin-top:4px">${code ? routeBadge(code) : ''}${chip(bk.status)}<span class="muted small">${esc(bk.id)}</span></div></div>
    <div class="banner info"><span class="em">🔁</span><div>${t('waiting_conn_msg', { hub: esc(bk.pickupName), lines: esc(bk.lines), stop: esc(bk.dropoffName) })}</div></div>
    ${bk.note && !bk.note.startsWith('Connecting trip') ? `<div class="banner"><span class="em">⏳</span><div>${esc(bk.note)}</div></div>` : ''}
    <div class="row"><button class="btn-danger-soft" id="cancelBtn" style="flex:1">${esc(t('cancel'))}</button>
      <button id="askBtn" style="flex:2">${esc(t('ask_assistant'))}</button></div>
  </div>`;
}

function lastTripHtml(latest) {
  if (!latest) return '';
  if (latest.status === 'COMPLETED') return `<div class="banner green"><span class="em">✅</span><div>${esc(t('trip_done', { id: latest.id, stop: latest.dropoffName }))}</div></div>`;
  if (latest.status === 'CANCELLED') return `<div class="banner"><span class="em">↩</span><div>${esc(t('trip_cancelled', { id: latest.id }))}</div></div>`;
  if (latest.status === 'NO_SHOW') return `<div class="banner red"><span class="em">⏱</span><div>${esc(t('noshow_ticket', { id: latest.id, plate: latest.plate, stop: latest.pickupName }))}</div></div>`;
  return '';
}

// ---------- "your bus is arriving" alert ----------

/** Browsers only allow sound after the user has tapped something, so prepare it on a tap. */
function unlockAudio() {
  try {
    if (!audioCtx) audioCtx = new (window.AudioContext || window.webkitAudioContext)();
    if (audioCtx.state === 'suspended') audioCtx.resume();
  } catch (e) { /* no audio */ }
}

function chime() {
  try {
    if (!audioCtx) return;
    [880, 1175].forEach((f, i) => {
      const o = audioCtx.createOscillator(), g = audioCtx.createGain();
      o.frequency.value = f;
      o.connect(g); g.connect(audioCtx.destination);
      const t0 = audioCtx.currentTime + i * 0.22;
      g.gain.setValueAtTime(0.0001, t0);
      g.gain.exponentialRampToValueAtTime(0.25, t0 + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, t0 + 0.35);
      o.start(t0); o.stop(t0 + 0.4);
    });
  } catch (e) { /* no audio */ }
}

/** Vibrate + chime + toast once when the bus is 1 stop away (or already there), and once on boarding. */
function arrivalAlert(bk) {
  if (bk && bk.status === 'CONFIRMED' && bk.stopsAway >= 0 && bk.stopsAway <= 1 && !alerted[bk.id]) {
    alerted[bk.id] = true;
    if (navigator.vibrate) navigator.vibrate([200, 100, 200]);
    chime();
    toast('🔔 ' + (bk.stopsAway === 0 ? t('arrived_msg', { plate: bk.plate, stop: bk.pickupName })
      : t('arriving_msg', { plate: bk.plate, n: bk.stopsAway, stop: bk.pickupName })));
  }
  if (bk && lastTicket && lastTicket.id === bk.id && lastTicket.status === 'CONFIRMED' && bk.status === 'BOARDED') {
    if (navigator.vibrate) navigator.vibrate(150);
    toast('🚌 ' + t('boarded_toast', { plate: bk.plate }));
  }
  lastTicket = bk ? { id: bk.id, status: bk.status } : null;
}

async function cancelBooking() {
  if (!(await confirmDialog(t('cancel_q'), t('cancel_msg'), t('cancel_btn')))) return;
  try {
    const r = await Api.call('/api/passenger/cancel', {});
    toast(t('cancelled_toast', { id: r.booking.id }));
    lastKeys.ticket = '';
    mapPath = null;
    poll();
  } catch (err) { showError(err); }
}

async function askAI(text) {
  text = (text || '').trim();
  if (!text) return;
  $('#chatText').value = '';
  const log = $('#chatLog');
  log.insertAdjacentHTML('beforeend', `<div class="msg me">${esc(text)}</div><div class="msg bot typing" id="typing">${esc(t('thinking'))}</div>`);
  const page = $('#page-ai');
  page.scrollTop = page.scrollHeight;
  $('#chatSend').disabled = true;
  try {
    const r = await Api.call('/api/ai/commuter', { question: text });
    $('#typing').outerHTML = `<div class="msg bot ${r.offline ? 'offline' : ''}">${esc(r.reply)}</div>`;
  } catch (err) {
    $('#typing').outerHTML = `<div class="msg bot offline">${esc(err.message)}</div>`;
  }
  $('#chatSend').disabled = false;
  page.scrollTop = page.scrollHeight;
}

// ======================= Compare Nearby Stops =======================

/** A student between two stops enters the walking time to each; the server works out which stop
    gets them to their drop-off soonest with a free seat (TransitSystem.compareStops). */
function compareDialog() {
  const opts = sel => state.stops.map(s => `<option value="${esc(s.id)}" ${s.id === sel ? 'selected' : ''}>${esc(s.name)}</option>`).join('');
  const other = (state.stops.find(s => s.id !== pickupId && s.id !== dropoffId) || state.stops[0]).id;
  formDialog(t('compare_title'), `
    <div class="small muted" style="margin-bottom:8px">${esc(t('compare_intro'))}</div>
    <label>${esc(t('stop_a'))}</label><div class="row" style="gap:8px"><select id="cA" style="flex:1">${opts(pickupId)}</select>
      <input id="cWA" type="number" min="0" max="60" value="3" style="width:70px" aria-label="${esc(t('walk_min'))}"><span class="small">${esc(t('min_walk'))}</span></div>
    <label>${esc(t('stop_b'))}</label><div class="row" style="gap:8px"><select id="cB" style="flex:1">${opts(other)}</select>
      <input id="cWB" type="number" min="0" max="60" value="3" style="width:70px" aria-label="${esc(t('walk_min'))}"><span class="small">${esc(t('min_walk'))}</span></div>
    <label>${esc(t('going_to'))}</label><select id="cD">${opts(dropoffId)}</select>
    <div id="cResult" class="stack" style="margin-top:12px"></div>
    <div class="actions"><button class="btn-soft" id="cClose">${esc(t('close'))}</button><button class="btn-primary" id="cGo">${esc(t('compare_go'))}</button></div>`,
  (el, close) => {
    $('#cClose', el).onclick = close;
    $('#cGo', el).onclick = async () => {
      const box = $('#cResult', el);
      try {
        const r = await Api.call('/api/passenger/compare', { a: $('#cA', el).value, walkA: $('#cWA', el).value,
          b: $('#cB', el).value, walkB: $('#cWB', el).value, dropoff: $('#cD', el).value });
        const card = o => {
          const best = r.best === o.stopId;
          const body = o.plate
            ? `${routeBadge(o.line)} <b>${esc(o.plate)}</b> · ${esc(t('cmp_line', { walk: o.walk, wait: o.wait, ride: o.ride }))}<br>
               <b>${esc(t('cmp_arrive', { min: o.arrive }))}</b> · ${esc(t('cmp_seats', { n: o.freeSeats }))}`
            : esc(t('cmp_none'));
          return `<div class="card" style="padding:12px;${best ? 'border:2px solid var(--green)' : ''}">
            <div class="row"><b>${esc(o.name)}</b><div class="spacer"></div>${best ? `<span class="chip green">${esc(t('cmp_best'))}</span>` : ''}</div>
            <div class="small" style="margin-top:4px">${body}</div>
            ${best ? `<button class="btn-sm btn-green" style="margin-top:8px" data-use="${esc(o.stopId)}">${esc(t('cmp_use'))}</button>` : ''}</div>`;
        };
        box.innerHTML = card(r.a) + card(r.b) + (r.best ? '' : `<div class="banner">${esc(t('cmp_no_bus'))}</div>`);
        const use = box.querySelector('[data-use]');
        if (use) use.onclick = () => {
          pickupId = use.dataset.use; dropoffId = $('#cD', el).value;
          renderStopFields(); close();
          toast(t('cmp_set', { stop: stopName(pickupId) }));
        };
      } catch (err) { box.innerHTML = `<div class="banner">${esc(err.message)}</div>`; }
    };
  });
}

// ======================= schedule (everyone) =======================

function renderSchedule(force) {
  if (!state.routes.length) return;
  if (!schedRoute || !state.routes.find(r => r.code === schedRoute)) schedRoute = state.routes[0].code;
  if (force || changed('schedBanners', state.service)) {
    const s = state.service;
    $('#schedBanners').innerHTML = (s.state === 'OPEN' ? `<div class="banner green"><span class="em">🟢</span><div>${esc(serviceText(s))}</div></div>` : '') + serviceBanners(s);
  }
  const r = state.routes.find(x => x.code === schedRoute);
  const here = {};   // stop -> plates of this loop's buses there now
  state.buses.filter(b => b.route === r.code && b.status === 'ACTIVE').forEach(b => (here[b.stopId] = here[b.stopId] || []).push(b.plate));
  if (!force && !changed('sched', [schedRoute, r, here, state.buses.filter(b => b.route === r.code)])) return;
  $('#routeTabs').innerHTML = state.routes.map(x =>
    `<button data-r="${esc(x.code)}" class="${x.code === schedRoute ? 'on' : ''}" style="${x.code === schedRoute ? 'background:' + routeColor(x.code) : ''}">${esc(routeLabel(x.code))}</button>`).join('');
  $$('#routeTabs button').forEach(b => b.onclick = () => { schedRoute = b.dataset.r; renderSchedule(true); });

  const color = routeColor(r.code);
  const meta = r.buses ? t('loop_meta', { km: r.lapKm, n: r.buses, every: r.headway }) : t('loop_meta_none', { km: r.lapKm });
  $('#routeCard').innerHTML = `
    <div class="row"><span class="route-badge" style="background:${color};font-size:15px;height:28px;min-width:40px">${esc(r.code)}</span>
      <div><h2>${esc(routeLabel(r.code) + ' · ' + loopVia(r.code))}</h2><div class="small muted">${esc(meta)}</div></div></div>
    <div class="tiny" style="margin:16px 0 8px">${esc(t('loop_stops'))}</div>
    <ul class="timeline" style="--line:${color}">${r.stops.concat([r.stops[0]]).map((id, i, a) => {
      const last = i === a.length - 1;
      const eta = last ? null : r.nextBus[i];
      const buses = !last && here[id] ? `<span class="chip green" style="margin-left:6px">🚌 ${esc(here[id].join(', '))}</span>` : '';
      const when = eta === null ? '' : `<span class="small muted" style="float:right">${esc(eta < 0 ? '–' : eta === 0 ? t('bus_here') : t('in_min', { min: eta }))}</span>`;
      return `<li class="${i === 0 || last ? 'end' : ''}">${esc(stopName(id))}${buses}${when}</li>`;
    }).join('')}</ul>
    <div class="tiny muted" style="margin-top:8px">${esc(t('loop_eta_note'))}</div>
    <div class="tiny" style="margin:16px 0 2px">${esc(t('buses_on', { code: routeLabel(r.code) }))}</div>
    ${state.buses.filter(b => b.route === r.code).map(shuttleRow).join('') || `<div class="muted small">${esc(t('no_bus_now'))}</div>`}`;
}

/** One bus with its stop, free seats and load bar (Loop page). */
function shuttleRow(b) {
  return `<div class="shuttle">
    ${routeBadge(b.route)}
    <div><b>${esc(b.plate)}</b> <span class="muted small">${esc(t('at'))} ${esc(b.stopName)}</span></div>
    <div>${b.status !== 'ACTIVE' ? chip('OFF', t('off_duty')) : b.full ? chip('FULL') : `<b>${b.free}</b> <span class="muted small">${esc(t('free'))}</span>`}</div>
    ${loadBar(b.load)}
  </div>`;
}

// ======================= driver =======================

function wireDriver() {
  $('#nextBtn').onclick = async () => {
    const btn = $('#nextBtn');
    btn.disabled = true;
    try {
      const r = await Api.call('/api/driver/next', {});
      toast(r.message);
      lastKeys.queue = '';
      await poll();
    } catch (err) { showError(err); btn.disabled = false; }
  };
  const answerShortcut = async take => {
    $('#takeShortcutBtn').disabled = $('#stayRouteBtn').disabled = true;
    try {
      await Api.call('/api/driver/shortcut', { take: take ? '1' : '0' });
      toast(take ? t('shortcut_taken') : t('shortcut_stayed'));
      lastKeys.queue = '';
      await poll();
    } catch (err) { showError(err); }
    $('#takeShortcutBtn').disabled = $('#stayRouteBtn').disabled = false;
  };
  $('#takeShortcutBtn').onclick = () => answerShortcut(true);
  $('#stayRouteBtn').onclick = () => answerShortcut(false);
  $('#gpsSwitch').onchange = e => (e.target.checked ? startGps() : stopGps());
  // voice announcements: a small 🔇 / 🔊 button in the Next stop card
  const showVoice = on => {
    const btn = $('#voiceBtn');
    btn.textContent = on ? '🔊' : '🔇';
    btn.classList.toggle('on', on);
    btn.setAttribute('aria-pressed', on ? 'true' : 'false');
    btn.title = t(on ? 'voice_on_title' : 'voice_off_title');
  };
  showVoice(Store.get('st_voice') === '1');
  $('#voiceBtn').onclick = () => {
    const on = Store.get('st_voice') !== '1';
    Store.set('st_voice', on ? '1' : '0');
    showVoice(on);
    toast(t(on ? 'voice_on_title' : 'voice_off_title'));
    lastSpoken = '';
    if (on) {
      speak(t('voice_on'));                                    // also unlocks speech on iPhone (needs a tap)
      lastKeys.nextCard = '';                                  // then read out the current next stop
      poll();
    }
    else if (window.speechSynthesis) speechSynthesis.cancel();
  };
  $('#hereList').onclick = async e => {
    const btn = e.target.closest('button[data-noshow]');
    if (!btn) return;
    if (!(await confirmDialog(t('noshow_q', { name: btn.dataset.name }), t('noshow_msg'), t('noshow_btn')))) return;
    try {
      await Api.call('/api/driver/noshow', { id: btn.dataset.noshow });
      toast(t('noshow_done', { name: btn.dataset.name }));
      lastKeys.here = '';
      poll();
    } catch (err) { showError(err); }
  };
  AICamera.getBus = () => myBus;
  AICamera.onCount = () => { lastKeys.busHead = ''; poll(); };
  $('#camBtn').onclick = () => AICamera.toggle();
  $('#camPhoto').onchange = e => { AICamera.photo(e.target.files[0]); e.target.value = ''; };
  $('#shiftBtn').onclick = async () => {
    try {
      const r = await Api.call('/api/fleet/bus/toggle', { plate: me.plate });
      toast(r.status === 'ACTIVE' ? t('shift_started') : t('shift_ended'));
      lastKeys.busHead = '';
      poll();
    } catch (err) { showError(err); }
  };
}

async function refreshDriver() {
  const r = await Api.call('/api/driver/queue');
  const b = r.bus;
  myBus = b;
  $('#shiftBtn').classList.toggle('hidden', !b);
  if (b) $('#shiftBtn').textContent = b.status === 'ACTIVE' ? t('shift_end') : t('shift_start');
  if (changed('driveBanners', state.service)) $('#driveBanners').innerHTML = serviceBanners(state.service);
  if (!b) {
    $('#busHead').innerHTML = `<div class="banner red">${esc(t('not_in_fleet', { plate: r.plate }))}</div>`;
    $('#queueList').innerHTML = '';
    return;
  }
  if (changed('busHead', b)) {
    $('#busHead').innerHTML = `
      <div class="row"><div><div class="tiny">${esc(t('route_at', { route: routeLabel(b.route) + ' · ' + towardsFrom(b.route, b.stopId) + (b.type === 'EXPRESS' ? ' · ' + t('express') : ''), stop: b.stopName }))}</div><div class="plate-big">${esc(b.plate)}</div></div>
        <div class="spacer"></div>${routeBadge(b.route)}</div>
      <div class="row wrap" style="gap:6px;margin:6px 0 10px">${chip(b.status)}${b.full ? chip('FULL') : ''}${b.gpsLive ? chip('green', t('gps_live_chip')) : ''}</div>
      <div class="stats3"><div><b>${b.onboard}</b><span class="muted small">${esc(t('on_board_n'))}</span></div>
        <div><b>${b.reserved}</b><span class="muted small">${esc(t('reserved'))}</span></div>
        <div><b>${b.capacity}</b><span class="muted small">${esc(t('capacity'))}</span></div></div>
      <div style="margin-top:10px">${loadBar(b.load)}</div>`;
  }
  // 1. Next stop card
  if (changed('nextCard', [r.next, b.status])) {
    const n = r.next;
    $('#nextName').textContent = n ? n.name : t('no_required_short');
    $('#nextMeta').textContent = !n ? t('no_required') : n.km === 0 ? t('next_here') : t('next_meta', { km: n.km, min: n.min });
    const via = $('#nextVia');
    if (n && n.shortcut) {
      via.textContent = t('shortcut_line', { km: n.km, route: n.routeKm })
        + (n.via.length ? ' · ' + t('shortcut_via', { stops: n.via.join(', ') }) : '');
      via.classList.remove('hidden');
    } else via.classList.add('hidden');
    const o = n && b.status === 'ACTIVE' ? n.offer : null;     // shortcut advisory
    $('#shortcutAdvice').classList.toggle('hidden', !o);
    if (o) {
      $('#adviceTitle').textContent = t('advice_title', { km: o.savedKm, min: o.savedMin });
      $('#adviceText').textContent = t('advice_text', { short: o.shortKm, route: o.routeKm, n: o.skips })
        + (o.via.length ? ' ' + t('shortcut_via', { stops: o.via.join(', ') }) + '.' : '');
    }
    const names = list => list.map(x => esc(x.name)).join(', ');
    $('#nextPeople').innerHTML = n ? `
      <div class="np board"><b>▲ ${n.boarding.length}</b> ${esc(t('boarding'))}${n.boarding.length ? ' · ' + names(n.boarding) : ''}</div>
      <div class="np leave"><b>▼ ${n.leaving.length}</b> ${esc(t('getting_off_n'))}${n.leaving.length ? ' · ' + names(n.leaving) : ''}</div>` : '';
    $('#nextCard').classList.toggle('idle', !n);
    $('#nextBtn').disabled = !n || b.status !== 'ACTIVE';
    announce(r);
  }
  // 2. Boarded at this stop: no-show buttons
  if (changed('here', [r.boardedHere, r.stopName])) {
    $('#hereCard').classList.toggle('hidden', !r.boardedHere.length);
    $('#hereTitle').textContent = t('boarded_here', { stop: r.stopName, n: r.boardedHere.length });
    $('#hereList').innerHTML = r.boardedHere.map(x => `
      <div class="list-item"><span class="here-name">✓ <b>${esc(x.name)}</b> <span class="muted small">${esc(x.id)}</span></span>
        <div class="spacer"></div>
        <button class="btn-sm btn-danger-soft" data-noshow="${esc(x.id)}" data-name="${esc(x.name)}">${esc(t('noshow_btn'))}</button></div>`).join('');
  }
  if (changed('queue', r.queue)) {
    $('#queueCount').textContent = '(' + r.queue.length + ')';
    $('#queueList').innerHTML = r.queue.length ? r.queue.map((q, i) => `
      <div class="q-item ${q.action}">
        <div class="q-num">${i + 1}</div>
        <div class="q-name">${esc(q.name)}<div>${chip(q.action)}</div></div>
        <div class="q-counts">${q.action === 'SKIP' ? `<span class="muted">${esc(t('no_demand'))}</span>`
          : q.action === 'SKIP_FULL' ? t('waiting_full', { n: q.pickups })
          : t('pick_drop', { p: q.pickups, d: q.dropoffs })}</div>
      </div>`).join('') : `<div class="muted small">${esc(t('no_required'))}</div>`;
    mapPath = [b.stopId].concat(r.queue.map(q => q.stopId));
    mapColor = routeColor(b.route);
  }
  $('#tripLog').textContent = r.log.join('\n') || t('no_trips');
}

// ---------- 3. voice announcements (browser speech, English or Bahasa Melayu) ----------
let lastSpoken = '';

function speak(text) {
  try {
    if (!window.speechSynthesis) return;
    const u = new SpeechSynthesisUtterance(text);
    u.lang = Lang.current() === 'ms' ? 'ms-MY' : 'en-GB';
    u.rate = 0.95;
    speechSynthesis.speak(u);                      // queued, so announcements are not cut off
  } catch (e) { /* speech not available */ }
}

/** Speaks the next stop whenever it (or who boards / gets off there) changes. */
function announce(r) {
  if (Store.get('st_voice') !== '1') return;
  const n = r.next;
  const key = n ? n.stopId + '|' + n.boarding.length + '|' + n.leaving.length : 'none';
  if (key === lastSpoken) return;
  const first = lastSpoken === '';
  lastSpoken = key;
  if (first && !n) return;                      // nothing to say yet
  if (n && n.km === 0) return speak(t('voice_here', { stop: n.name, b: n.boarding.length, d: n.leaving.length }));
  speak((n ? t('voice_next', { stop: n.name, b: n.boarding.length, d: n.leaving.length }) : t('no_required'))
    + (n && n.offer ? ' ' + t('voice_shortcut', { km: n.offer.savedKm }) : ''));
}

function startGps() {
  if (!navigator.geolocation || !window.isSecureContext) {
    $('#gpsSwitch').checked = false;
    return showError({ title: t('gps_https'), message: t('gps_https_msg') });
  }
  $('#gpsStatus').textContent = t('gps_wait');
  gpsWatch = navigator.geolocation.watchPosition(onGps, err => { $('#gpsStatus').textContent = t('gps_error', { msg: err.message }); },
    { enableHighAccuracy: true, maximumAge: 2000, timeout: 20000 });
  if ('wakeLock' in navigator) navigator.wakeLock.request('screen').then(l => wakeLock = l).catch(() => {});
}

function stopGps() {
  if (gpsWatch !== null && navigator.geolocation) navigator.geolocation.clearWatch(gpsWatch);
  gpsWatch = null;
  if (wakeLock) { wakeLock.release().catch(() => {}); wakeLock = null; }
  const s = $('#gpsStatus');
  if (s) s.textContent = t('gps_off');
  const sw = $('#gpsSwitch');
  if (sw) sw.checked = false;
}

async function onGps(pos) {
  const c = pos.coords;
  $('#gpsStatus').textContent = t('gps_live', { m: Math.round(c.accuracy) });
  const now = Date.now();
  if (now - gpsLastSent < 3000) return;
  gpsLastSent = now;
  try {
    const r = await Api.call('/api/driver/gps', { lat: c.latitude.toFixed(6), lon: c.longitude.toFixed(6) });
    if (r.arrived) { toast(r.arrived); lastKeys.queue = ''; poll(); }
  } catch (err) { $('#gpsStatus').textContent = t('gps_send_fail', { msg: err.message }); }
}

// ======================= fleet tools (every driver) =======================

function wireFleet() {
  $('#demoSwitch').onchange = async e => {
    try {
      const r = await Api.call('/api/fleet/demo', { on: e.target.checked ? '1' : '0' });
      toast(r.demoMode ? t('demo_on_toast') : t('demo_off_toast'));
      poll();
    } catch (err) { showError(err); }
  };
  $('#simSwitch').onchange = async e => {
    try {
      const r = await Api.call('/api/fleet/simulation', { on: e.target.checked ? '1' : '0' });
      toast(r.simulation ? t('sim_on') : t('sim_off'));
      poll();
    } catch (err) { showError(err); }
  };
  $('#shortcutSwitch').onchange = async e => {
    try {
      const r = await Api.call('/api/fleet/shortcuts', { on: e.target.checked ? '1' : '0' });
      toast(r.shortcuts ? t('shortcut_on') : t('shortcut_off'));
      lastKeys.queue = '';
      poll();
    } catch (err) { showError(err); }
  };
  $('#addBusBtn').onclick = addBusDialog;
  $('#fleetList').onclick = async e => {
    const btn = e.target.closest('button[data-act]');
    if (!btn) return;
    const plate = btn.dataset.plate;
    try {
      if (btn.dataset.act === 'toggle') {
        const r = await Api.call('/api/fleet/bus/toggle', { plate });
        toast(t('now_status', { plate, status: t('st_' + r.status).toLowerCase() }));
      } else if (btn.dataset.act === 'remove') {
        if (!(await confirmDialog(t('remove_q'), t('remove_msg', { plate }), t('remove')))) return;
        await Api.call('/api/fleet/bus/remove', { plate });
        toast(t('removed', { plate }));
      }
      poll();
    } catch (err) { showError(err); }
  };
  $$('#bkFilter button').forEach(b => b.onclick = () => {
    bkFilter = b.dataset.f;
    $$('#bkFilter button').forEach(x => { const on = x === b; x.classList.toggle('on', on); x.style.background = on ? 'var(--ink)' : ''; x.style.color = on ? 'var(--ink-text)' : ''; });
    renderBookings();
  });
  $('#saveReport').onclick = async () => {
    try {
      const r = await Api.call('/api/fleet/report/save', {});
      $('#reportText').textContent = r.report;
      toast(t('report_saved', { file: r.file }));
    } catch (err) { showError(err); }
  };
  $('#askAdvisor').onclick = async () => {
    const btn = $('#askAdvisor');
    btn.disabled = true;
    $('#advisorText').className = 'muted';
    $('#advisorText').removeAttribute('data-i18n');
    $('#advisorText').textContent = t('thinking');
    try {
      const r = await Api.call('/api/ai/dispatch', {});
      $('#advisorText').className = r.offline ? 'muted' : '';
      $('#advisorText').textContent = r.reply;
    } catch (err) { $('#advisorText').textContent = err.message; }
    btn.disabled = false;
  };
}

async function refreshFleet() {
  const s = state.stats;
  if (changed('liveBanners', state.service)) {
    $('#liveBanners').innerHTML = serviceBanners(state.service) || `<div class="banner green"><span class="em">🟢</span><div>${esc(serviceText(state.service))}</div></div>`;
    $('#demoSwitch').checked = state.service.demoMode;
    $('#simSwitch').checked = state.service.simulation;
    $('#shortcutSwitch').checked = state.service.shortcuts;
  }
  const active = state.buses.filter(b => b.status === 'ACTIVE');
  $('#kpis').innerHTML = [
    ['kpi_active', active.length + '/' + state.buses.length], ['kpi_free', active.reduce((n, b) => n + b.free, 0)],
    ['kpi_waiting', s.confirmed]
  ].map(k => `<div class="kpi"><b>${esc(k[1])}</b><span>${esc(t(k[0]))}</span></div>`).join('');
  if (changed('waitCard', [s.avgWait, s.avgRide, s.fixedRide, s.waitCount])) renderWaitCard(s);
  if (changed('fleet', [state.buses, me.plate])) renderFleet();
  const waiting = state.stops.filter(x => x.waiting > 0).sort((a, b) => b.waiting - a.waiting);
  $('#waiting').innerHTML = waiting.length ? waiting.map(x => `<div class="list-item"><span>${esc(x.name)}</span><div class="spacer"></div><b>${x.waiting}</b></div>`).join('')
    : `<div class="muted small">${esc(t('nobody_waiting'))}</div>`;
  const [bk, log] = await Promise.all([Api.call('/api/fleet/bookings'), Api.call('/api/fleet/log')]);
  adminBookings = bk.bookings;
  if (changed('bookings', adminBookings)) {
    if (currentTab === 'dispatch') renderCharts();
  }
  $('#activity').textContent = log.log.join('\n') || t('no_activity');
}

/** Average wait and ride time measured on the buses, against a fixed 30-minute timetable. */
function renderWaitCard(s) {
  const bar = (label, value, max, color) => `<div class="cmp-row"><span class="small">${esc(label)}</span>
    <div class="cmp-bar"><div style="width:${Math.min(100, value / max * 100)}%;background:${color}"></div></div><b>${esc(t('in_min', { min: value }))}</b></div>`;
  if (s.waitCount === 0 || s.avgWait < 0) {
    $('#waitCard').innerHTML = `<h2>${esc(t('wait_title'))}</h2><div class="muted small">${esc(t('wait_none'))}</div>`;
    return;
  }
  const maxWait = Math.max(s.avgWait, s.fixedWait);
  let html = `<h2>${esc(t('wait_title'))}</h2>
    <div class="tiny">${esc(t('wait_label'))}</div>
    ${bar(t('nextstop'), s.avgWait, maxWait, 'var(--green)')}${bar(t('fixed_30'), s.fixedWait, maxWait, '#94a3b8')}`;
  if (s.avgRide >= 0) {
    const maxRide = Math.max(s.avgRide, s.fixedRide);
    html += `<div class="tiny" style="margin-top:6px">${esc(t('ride_label'))}</div>
      ${bar(t('nextstop'), s.avgRide, maxRide, 'var(--green)')}${bar(t('every_stop'), s.fixedRide, maxRide, '#94a3b8')}`;
  }
  html += `<div class="muted small">${esc(t('wait_note', { n: s.waitCount }))}</div>`;
  $('#waitCard').innerHTML = html;
}

function renderFleet() {
  $('#fleetList').innerHTML = state.buses.map(b => {
    const mine = b.plate === me.plate;
    return `
    <div class="card ${mine ? 'mine-card' : ''}">
      <div class="row">${routeBadge(b.route)}<div style="min-width:0"><b style="font-size:17px">${esc(b.plate)}</b>
        ${mine ? `<span class="chip blue">${esc(t('my_bus'))}</span>` : ''}
        <div class="muted small">${esc(b.id)} · ${esc(t('at'))} ${esc(b.stopName)}</div></div>
        <div class="spacer"></div>${b.type === 'EXPRESS' ? chip('green', t('express')) : ''}${chip(b.status)}${b.full && b.status === 'ACTIVE' ? chip('FULL') : ''}</div>
      <div class="stats3" style="margin:12px 0 8px"><div><b>${b.onboard}</b><span class="muted small">${esc(t('on_board_cam'))}</span></div>
        <div><b>${b.reserved}</b><span class="muted small">${esc(t('reserved'))}</span></div><div><b>${b.capacity}</b><span class="muted small">${esc(t('capacity'))}</span></div></div>
      ${loadBar(b.load)}
      ${mine ? `<div class="row wrap" style="margin-top:12px;gap:8px">
        <button class="btn-sm btn-soft" data-act="toggle" data-plate="${esc(b.plate)}">${esc(b.status === 'ACTIVE' ? t('shift_end') : t('shift_start'))}</button>
        <button class="btn-sm btn-danger-soft" data-act="remove" data-plate="${esc(b.plate)}">${esc(t('remove_mine'))}</button>
      </div>` : ''}
    </div>`;
  }).join('');
}

function addBusDialog() {
  formDialog(t('add_bus_title'), `
    <label>${esc(t('plate_no'))}</label><input id="nPlate" placeholder="e.g. WQX 7788">
    <label>${esc(t('capacity_lbl'))}</label><input id="nCap" type="number" min="1" max="100" value="30">
    <label>${esc(t('route_lbl'))}</label><select id="nRoute">${state.routes.map(r => `<option value="${esc(r.code)}">${esc(routeLabel(r.code) + ' · ' + loopVia(r.code))}</option>`).join('')}</select>
    <label>${esc(t('bus_type'))}</label><select id="nType"><option value="STANDARD">${esc(t('type_STANDARD'))}</option><option value="EXPRESS">${esc(t('type_EXPRESS'))}</option></select>
    <div class="actions"><button class="btn-soft" id="nCancel">${esc(t('close'))}</button><button class="btn-green" id="nAdd">${esc(t('add_bus_btn'))}</button></div>`, (el, close) => {
    $('#nCancel', el).onclick = close;
    $('#nAdd', el).onclick = async () => {
      try {
        const r = await Api.call('/api/fleet/bus/add', { plate: $('#nPlate', el).value, capacity: $('#nCap', el).value, route: $('#nRoute', el).value, type: $('#nType', el).value });
        close();
        toast(t('bus_added', { plate: r.bus.plate, route: routeLabel(r.bus.route) }));
        if (r.myPlate && r.myPlate !== me.plate) {         // the new bus became this driver's bus
          me.plate = r.myPlate;
          $('#whoRole').textContent = t('role_' + me.role) + ' · ' + me.plate;
          toast(t('now_your_bus', { plate: me.plate }));
          lastKeys = {};
        }
        poll();
      } catch (err) { showError(err); }
    };
  });
}

function renderBookings() {
  if (!$('#bookingList')) return;          // the Bookings tab was removed in 4.1 (drivers only see their own bus)
  const rows = adminBookings.filter(b => !bkFilter || b.status === bkFilter);
  $('#bookingList').innerHTML = rows.length ? rows.map(b => `
    <div class="list-item">
      ${b.line ? routeBadge(b.line) : '<span class="route-badge" style="background:#94a3b8">…</span>'}
      <div style="flex:1;min-width:0"><b>${esc(b.pickupName)}</b> → <b>${esc(b.dropoffName)}</b>
        <div class="muted small">${esc(b.id)} · ${esc(b.passengerName)} (${esc(b.passengerId)}) · ${esc(b.plate)} · ${esc(b.createdAt)}</div>
        ${b.note ? `<div class="small" style="color:var(--amber)">${esc(b.note)}</div>` : ''}</div>
      <div style="text-align:right">${chip(b.status)}${b.status === 'CONFIRMED' || b.status === 'BOARDED' ? `<div class="small muted">${b.liveEta} ${esc(t('min'))}</div>` : ''}</div>
    </div>`).join('') : `<div class="muted">${esc(t('no_bookings'))}</div>`;
}

// ---------- insights charts (single series each, one hue, values on hover) ----------

function barRows(items, labelHtml) {
  const max = Math.max(1, ...items.map(x => x.n));
  return items.map(x => `
    <div class="hbar" tabindex="0" title="${esc(x.label)}: ${x.n}" aria-label="${esc(x.label)}: ${x.n}">
      <div class="hbar-label">${labelHtml(x)}</div>
      <div class="hbar-track"><div class="hbar-fill" style="width:${x.n ? Math.max(2, x.n / max * 100) : 0}%"></div></div>
      <div class="hbar-val">${x.n}</div>
    </div>`).join('');
}

function renderCharts() {
  const el = $('#charts');
  if (!el) return;
  const list = adminBookings || [];
  if (!list.length) { el.innerHTML = `<div class="muted small">${esc(t('ch_empty'))}</div>`; return; }

  // 1. bookings per route (fixed route order, so a route never changes position)
  const perRoute = state.routes.map(r => ({ label: routeLabel(r.code), code: r.code, n: list.filter(b => b.line === r.code).length }));
  // 2. busiest pickup stops (top 5)
  const counts = {};
  list.forEach(b => { counts[b.pickupName] = (counts[b.pickupName] || 0) + 1; });
  const stops = Object.keys(counts).map(k => ({ label: k, n: counts[k] })).sort((a, b) => b.n - a.n).slice(0, 5);
  // 3. bookings by hour of the day (all 24 hours, so tests at night also show)
  const hours = [];
  for (let h = 0; h <= 23; h++) hours.push({ h, n: 0 });
  list.forEach(b => {
    const h = parseInt(String(b.createdAt).slice(11, 13), 10);
    const slot = hours.find(x => x.h === h);
    if (slot) slot.n++;
  });
  const maxH = Math.max(1, ...hours.map(x => x.n));
  const hourLabel = h => (h % 12 || 12) + (h < 12 ? 'a' : 'p');

  el.innerHTML = `
    <div class="chart">
      <h3>${esc(t('ch_route'))} <span class="muted small">· ${esc(t('bookings_n', { n: list.length }))}</span></h3>
      ${barRows(perRoute, x => routeBadge(x.code))}
    </div>
    <div class="chart">
      <h3>${esc(t('ch_stops'))}</h3>
      ${barRows(stops, x => `<span class="hbar-text">${esc(x.label)}</span>`)}
    </div>
    <div class="chart">
      <h3>${esc(t('ch_hour'))}</h3>
      <div class="cols">${hours.map(x => `
        <div class="col" tabindex="0" data-tip="${esc(t('hour_tip', { h: hourLabel(x.h), n: x.n }))}" aria-label="${esc(t('hour_tip', { h: hourLabel(x.h), n: x.n }))}">
          <div class="col-fill" style="height:${x.n ? Math.max(4, x.n / maxH * 100) : 0}%"></div>
          <span>${x.h % 3 === 0 ? hourLabel(x.h) : ''}</span></div>`).join('')}</div>
    </div>`;
}

async function loadReport() {
  try {
    const r = await Api.call('/api/fleet/report');
    $('#reportText').textContent = r.report;
  } catch (err) { /* shown on next action */ }
}
