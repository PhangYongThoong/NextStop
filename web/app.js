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
let lastQueue = null;                     // driver's last /api/driver/queue reply (for the shortcut preview)
let loginRole = 'PASSENGER';              // chosen with the Passenger / Driver switch on the login page
const DEMO_ACCOUNTS = { PASSENGER: { id: 'P01', pw: 'pass123' }, DRIVER: { id: 'D02', pw: 'drive123' } };

const TABS = {
  PASSENGER: [
    { id: 'ride', key: 'tab_ride', ico: '🚌', map: true },
    { id: 'schedule', key: 'tab_schedule', ico: '🕒' },
    { id: 'ai', key: 'tab_ai', ico: '💬' },
    { id: 'trips', key: 'tab_profile', ico: '👤' }
  ],
  DRIVER: [
    { id: 'drive', key: 'tab_drive', ico: '🛑', map: true },
    { id: 'camera', key: 'tab_camera', ico: '📷' },
    { id: 'dispatch', key: 'tab_dispatch', ico: '📊' },
    { id: 'trips', key: 'tab_profile', ico: '👤' }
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
  Theme.apply('light');                      // the log-in page is always light; the user's choice comes back after log-in
  onboardAsked = false;                      // ask again after the next log-in
  stopWalk();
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
  liveMap.showTripPins(null, null);     // the next user (maybe a driver) must not see this trip's pins
  liveMap.showWalk(null, null);
  showLogin();
}

function buildTabbar() {
  const tabs = TABS[me.role];
  $('#tabbar').innerHTML = tabs.filter(tb => !tb.hidden).map(tb => `<button data-tab="${tb.id}"><span class="ico">${tb.ico}</span>${esc(t(tb.key))}</button>`).join('');
  $$('#tabbar button').forEach(b => b.onclick = () => openTab(b.dataset.tab));
  $$('#tabbar button').forEach(b => b.classList.toggle('on', b.dataset.tab === currentTab));
}

function enterApp(user) {
  if (!TABS[user.role]) { Api.token = null; return showLogin(); }   // e.g. an old admin login
  me = user;
  lastKeys = {};
  Theme.apply(Theme.current());              // the dark / light choice from Profile
  $('#loginView').classList.add('hidden');
  $('#appView').classList.remove('hidden');
  $('#avatar').textContent = user.name.split(' ').map(w => w[0]).join('').slice(0, 2).toUpperCase();
  $('#whoName').textContent = user.name;
  $('#whoRole').textContent = t('role_' + user.role) + (user.plate ? ' · ' + user.plate : '');
  buildTabbar();
  // name, language, dark mode and log out live in the Profile tab (passengers and drivers); passengers keep ❓ at the top
  document.body.classList.add('profile-ui');
  document.body.classList.toggle('is-driver', user.role === 'DRIVER');
  $('#tourBtn').classList.toggle('hidden', user.role !== 'PASSENGER');
  renderProfile();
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
  // passengers always see every loop as a thin line (no route picker); drivers can still filter
  $('#routePicker').style.visibility = tab.map && me.role !== 'PASSENGER' ? '' : 'hidden';
  $('#tourBtn').style.visibility = tab.map ? '' : 'hidden';   // the guide button only over the Ride map
  ['ride', 'drive'].forEach(p => $('#panel-' + p).classList.toggle('hidden', p !== id));
  if (tab.map) { updateMapPadding(); liveMap.resize(); }
  if (id === 'schedule' && state) { loopMapRoute = null; renderSchedule(true); }
  if (id === 'trips') renderProfile();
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
    else { await refreshDriver(); await refreshFleet(); if (currentTab === 'trips') renderProfile(); }
    if (currentTab === 'schedule') renderSchedule(false);
    liveMap.allowFilter = me.role !== 'PASSENGER';
    if (!liveMap.allowFilter && liveMap.filter) liveMap.setRouteFilter(null);
    liveMap.update(state, { myPlate: myPlate() });
    // driver: while a shortcut is offered, show it in green next to the normal route (instead of the usual highlight)
    const offer = me.role === 'DRIVER' && lastQueue && lastQueue.next && myBus && myBus.status === 'ACTIVE' ? lastQueue.next.offer : null;
    liveMap.showRoute(offer ? null : mapPath, mapColor);
    if (me.role === 'PASSENGER') {
      // 📍 pickup and drop-off pins: the booked trip, or the trip being chosen
      const bk = lastActive;
      if (bk && bk.status !== 'WAITING') liveMap.showTripPins(bk.pickupId, bk.dropoffId, routeColor(bk.line));
      else liveMap.showTripPins(pickupId, dropoffId, mapColor);
      liveMap.showWalk(walkHere, walkData);
    } else {
      liveMap.showTripPins(null, null);          // pickup / drop-off pins are for passengers only
      liveMap.showWalk(null, null);
    }
    liveMap.showShortcut(offer ? offer.routePath : null, offer ? offer.shortPath : null);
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
      let msg = bk.beBy ? t('booked_beby', { id: esc(bk.id), plate: esc(bk.plate), line: esc(routeLabel(bk.line)), stop: esc(bk.pickupName), time: esc(bk.beBy) })
        : t('booked_msg', { id: esc(bk.id), plate: esc(bk.plate), line: esc(routeLabel(bk.line)), stop: esc(bk.pickupName), eta: bk.liveEta });
      try { if (window.Notification && Notification.permission === 'default') Notification.requestPermission(); } catch (e) { /* not available */ }
      if (bk.note) msg += '\n\n' + t('booked_reassigned', { note: esc(bk.note) });
      if (bk.next) msg += '\n\n' + t('booked_transfer', { hub: esc(bk.next.pickupName), lines: esc(bk.next.lines), stop: esc(bk.next.dropoffName) });
      await showDialog(t('booked'), msg);
      lastKeys.ticket = '';
      poll();
    } catch (err) { showError(err); }
    btn.disabled = false;
  };
  $('#onboardLink').onclick = () => askOnBoard(true);
  $('#profLogout').onclick = () => $('#logoutBtn').click();
  $$('#langSeg button').forEach(b => b.onclick = () => { if (Lang.current() !== b.dataset.l) Lang.toggle(); renderProfile(); });
  $('#darkSwitch').onchange = () => { Theme.toggle(); renderProfile(); };
  $('#tourBtn').onclick = startTour;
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

/** The A / B lines for the chosen stops. The Java backend works them out (/api/passenger/options,
    TransitSystem.tripOptions); this only shows them and previews the path on the map. */
let hintRequest = 0;
async function renderRouteHint() {
  if (!state || !pickupId || !dropoffId || !me || me.role !== 'PASSENGER') return;
  const p = pickupId, d = dropoffId;
  const my = ++hintRequest;
  let html;
  mapPath = null; mapColor = null;
  if (p === d) html = `<div class="banner">${esc(t('same_stop'))}</div>`;
  else {
    let opts = [], advice = null;
    try { const r = await Api.call('/api/passenger/options', { pickup: p, dropoff: d }); opts = r.options; advice = r.advice; } catch (e) { return; }
    if (my !== hintRequest) return;            // the stops changed while waiting: a newer answer is coming
    if (!opts.length) html = `<div class="banner">${esc(t('no_route'))}</div>`;
    else {
      // each loop: when its bus comes and when you arrive (Java), the recommended one first
      // 2. one recommended bus; the other loop is folded away
      const row = o => `<div class="row opt-row" style="gap:8px;align-items:flex-start">${routeBadge(o.code)}
      <span class="small" style="flex:1"><b>${esc(o.wait < 0 ? t('no_bus_now') : o.wait === 0 ? t('bus_at_stop') : t('next_bus_in', { min: o.wait }))}</b>${o.arrive < 0 ? '' : ' · ' + esc(t('arrive_in', { min: o.arrive }))}${o.wait < 0 ? '' : ' · ' + esc(o.seats > 0 ? t('seats_free', { n: o.seats }) : t('bus_full'))}</span></div>`;
      const best = opts.find(o => o.best) || opts[0];
      const rest = opts.filter(o => o !== best);
      html = `<div class="opt-rec" style="--line:${routeColor(best.code)}">
          <div class="tiny">${esc(t('rec_bus'))}</div>
          <div class="opt-rec-main">${routeBadge(best.code)}<b>${esc(best.arrive < 0 ? t('no_bus_now') : t('rec_arrive', { min: best.arrive }))}</b></div>
          <div class="small muted">${esc(best.wait < 0 ? '' : (best.wait === 0 ? t('bus_at_stop') : t('next_bus_in', { min: best.wait })) + ' · ' + (best.seats > 0 ? t('seats_free', { n: best.seats }) : t('bus_full')))}</div>
        </div>
        ${rest.length ? `<details class="opt-more"><summary>${esc(t('other_options'))}</summary><div class="stack" style="gap:6px;margin-top:8px">${rest.map(row).join('')}
          ${advice ? `<div class="small muted">${esc(t('opt_' + advice.type, advice))}</div>` : ''}</div></details>` : ''}`;
      mapPath = opts[0].path;
      mapColor = routeColor(opts[0].code);
    }
  }
  $('#routeHint').innerHTML = html;
  if (me && me.role === 'PASSENGER' && !me._hasTrip && liveMap) liveMap.showRoute(mapPath, mapColor);
}

let lastActive = null;   // passenger's active booking from the last update
async function refreshPassenger() {
  const r = await Api.call('/api/passenger/booking');
  const bk = r.active;
  lastActive = bk;
  trackWalk(bk);
  // every log-in (and every time the site is opened): no active booking -> ask whether they are already on a bus
  if (!onboardAsked) {
    onboardAsked = true;
    if (!bk) askOnBoard(false);
    else maybeStartTour();
  }
  me._hasTrip = !!bk;
  me._bookingPlate = bk && bk.status !== 'WAITING' ? bk.plate : null;
  if (bk) {
    mapPath = bk.route;
    mapColor = routeColor(bk.line || (bk.lines || '').split(',')[0].trim());
  }
  arrivalAlert(bk);
  earlyAlert(bk);
  if (bk && bk.otherBus && wrongBusBuzzed !== bk.otherBus.plate) { wrongBusBuzzed = bk.otherBus.plate; vibrate(); }
  reportPresence(bk);
  askChecks(bk);

  if (changed('rideBanners', state.service)) $('#rideBanners').innerHTML = serviceBanners(state.service);

  if (changed('ticket', [bk, r.latest && r.latest.id, r.latest && r.latest.status])) {
    const alert = alertHtml(bk);
    $('#ticketArea').innerHTML = bk ? `<div id="alertSlot">${alert}</div><div id="checkinBox"></div>`
        + (alert ? '' : '<div id="walkInfo"></div>') + ticketHtml(bk) : lastTripHtml(r.latest);
    lastKeys.checkin = '';
    $$('#ticketArea [data-switch]').forEach(b => b.onclick = () => switchBusDialog(bk));
    renderWalkInfo();
    $('#bookArea').classList.toggle('hidden', !!bk);
    const cancel = $('#cancelBtn');
    if (cancel) cancel.onclick = cancelBooking;
    const ask = $('#askBtn');
    if (ask) ask.onclick = () => openTab('ai');
    if (!bk) renderRouteHint();
    updateMapPadding();
  }


  renderCheckIn(bk);

  if (changed('trips', r.history)) {
    const row = x => `
      <div class="list-item">
        ${x.line ? routeBadge(x.line) : '<span class="route-badge" style="background:#94a3b8">…</span>'}
        <div style="flex:1"><b>${esc(x.pickupName)}</b> → <b>${esc(x.dropoffName)}</b>
          <div class="muted small">${esc(x.id)} · ${esc(x.plate)} · ${esc(x.createdAt)}</div>
          ${x.note ? `<div class="small" style="color:var(--amber)">${esc(x.note)}</div>` : ''}</div>
        ${chip(x.status)}
      </div>`;
    // Profile page: the 3 latest trips, the rest under "Show all" so the settings stay near the top
    const n = r.history.length, open = tripsOpen && n > 3;
    $('#tripList').innerHTML = !n ? `<div class="muted">${esc(t('no_trips'))}</div>`
      : r.history.slice(0, open ? n : 3).map(row).join('')
        + (n > 3 ? `<button class="link-btn trips-toggle" id="tripMore" type="button">${esc(open ? t('trips_less') : t('trips_all', { n }))}</button>` : '');
    if ($('#tripMore')) $('#tripMore').onclick = () => { tripsOpen = !tripsOpen; lastKeys.trips = ''; refreshPassenger(); };
  }
}

let tripsOpen = false;   // Profile: all trips shown, or only the 3 latest

function ticketHtml(bk) {
  if (bk.status === 'WAITING') return waitingTicketHtml(bk);
  const confirmed = bk.status === 'CONFIRMED';
  const color = routeColor(bk.line);
  const eta = bk.liveEta < 0 ? '–' : bk.liveEta;
  // only the first stop is the pickup and the last is the drop-off (a stop the bus passes again is just passed)
  const last = bk.route.length - 1;
  // on board: the stops already passed fold into one line and the list starts where the bus is now
  const at = bk.busAt > 0 ? bk.busAt : 0;
  const passed = at > 0 ? `<li class="passed">✓ ${esc(t('passed_stops', { stops: bk.route.slice(0, at).map(stopName).join(', ') }))}</li>` : '';
  const stops = passed + bk.route.map((id, i) => {
    if (i < at) return '';
    const here = bk.busAt >= 0 && i === bk.busAt && i !== last;
    const end = i === 0 || i === last;
    const label = here ? ' · 🚌 ' + t('bus_here') : i === 0 ? t('pickup_tag') : i === last ? t('dropoff_tag') : '';
    return `<li class="${here ? 'here' : end ? 'end' : 'skip'}">${esc(stopName(id))}<span class="muted">${esc(label)}</span></li>`;
  }).join('');
  const near = confirmed && bk.stopsAway >= 0 && bk.stopsAway <= 1;
  // simple progress: Booked -> Bus coming -> On board -> Arrived
  const step = confirmed ? (near ? 1 : 0) : 2;
  const steps = ['step_booked', 'step_coming', 'step_onboard', 'step_arrived'].map((k, i) =>
    `<div class="tstep ${i < step ? 'done' : i === step ? 'now' : ''}"><i></i><span>${esc(t(k))}</span></div>`).join('');
  // the one line that matters most right now
  const main = confirmed
    ? (bk.beBy ? t('be_at', { stop: esc(bk.pickupName), time: esc(bk.beBy) }) : t('wait_at', { stop: esc(bk.pickupName) }))
    : t('getting_off', { stop: esc(bk.dropoffName) }) + (bk.liveEta >= 0 ? ' ' + esc(t('in_about', { min: bk.liveEta })) : '');
  const sub = confirmed && bk.arriveFrom ? (bk.arriveFrom === bk.arriveTo ? t('bus_about', { from: bk.arriveFrom })
    : t('bus_between', { from: bk.arriveFrom, to: bk.arriveTo })) : '';
  return `
  <div class="stack ticket-simple">
    <div class="row">
      <div style="min-width:0">
        <div class="tiny">${esc(confirmed ? t('bus_coming') : t('on_board'))}</div>
        <div class="plate-big">${esc(bk.plate)}</div>
      </div>
      <div class="spacer"></div>${routeBadge(bk.line)}
    </div>
    <div class="tmain" style="--line:${color}"><div class="tmain-text">${main}</div>${sub ? `<div class="small muted">${esc(sub)}</div>` : ''}</div>
    <div class="tsteps" style="--line:${color}">${steps}</div>
    ${bk.next ? `<div class="small muted">🔁 ${t('transfer_next', { hub: esc(bk.next.pickupName), lines: esc(bk.next.lines), stop: esc(bk.next.dropoffName) })}</div>` : ''}
    <details class="tmore"><summary>${esc(t('details'))}</summary>
      <div class="stack" style="margin-top:10px">
        <div class="row wrap" style="gap:6px">${chip(bk.status)}<span class="muted small">${esc(bk.id)}</span>
          <span class="muted small">· ${esc(t('eta_min', { min: eta }))}</span>
          ${bk.stopsAway >= 0 ? `<span class="muted small">· ${esc(t('stops_away', { n: bk.stopsAway }))}</span>` : ''}</div>
        ${bk.note && bk.note.startsWith('Reassigned') ? `<div class="small" style="color:var(--amber)">⚠ ${esc(t('moved_to', { note: bk.note, plate: bk.plate }))}</div>` : ''}
        <div><div class="tiny" style="margin-bottom:8px">${esc(t('route_line', { line: routeLabel(bk.line), km: bk.routeKm, min: bk.routeMin }))}</div>
          <ul class="timeline" style="--line:${color}">${stops}</ul></div>
        <button id="askBtn" class="btn-soft">${esc(t('ask_assistant'))}</button>
        ${differentBusLinkHtml(bk)}
      </div>
    </details>
    ${confirmed ? `<button class="btn-danger-soft" id="cancelBtn">${esc(t('cancel'))}</button>` : ''}
  </div>`;
}

/** 5. Only the most important alert is shown: wrong bus > bus arriving > walking info (check-in has its own box). */
function alertHtml(bk) {
  if (!bk || bk.status !== 'CONFIRMED') return '';
  if (bk.otherBus) return notYourBusHtml(bk);
  if (bk.stopsAway >= 0 && bk.stopsAway <= 1) return `<div class="banner green arriving"><span class="em">🔔</span><div><b>${esc(t('arriving_title'))}</b><br>${esc(bk.stopsAway === 0
      ? t('arrived_msg', { plate: bk.plate, stop: bk.pickupName })
      : t('arriving_msg', { plate: bk.plate, n: bk.stopsAway, stop: bk.pickupName }))}</div></div>`;
  return '';
}

/** Rule 29: "Be at PASUM by 10:36" (the earliest the bus can come) and the usual arrival range. */
function beAtHtml(bk) {
  if (!bk.beBy) return `<div class="banner info"><span class="em">📍</span><div>${t('wait_at', { stop: esc(bk.pickupName) })}</div></div>`;
  const range = !bk.arriveFrom ? '' : bk.arriveFrom === bk.arriveTo ? t('be_at_one', { from: bk.arriveFrom })
    : t('be_at_range', { from: bk.arriveFrom, to: bk.arriveTo });
  return `<div class="banner info be-at"><span class="em">📍</span><div><div class="be-at-main">${t('be_at', { stop: esc(bk.pickupName), time: esc(bk.beBy) })}</div>
    ${range ? `<div class="small muted">${esc(range)}</div>` : ''}</div></div>`;
}

/** Rule 30: Java moved the promised time earlier. Tell the passenger once per change (not when the page is reopened). */
const earlySeen = {};
function earlyAlert(bk) {
  if (!bk || bk.status !== 'CONFIRMED') return;
  if (!(bk.id in earlySeen)) { earlySeen[bk.id] = bk.early; return; }
  if (bk.early <= earlySeen[bk.id]) return;
  earlySeen[bk.id] = bk.early;
  vibrate();
  chime();
  const walk = walkData && !walkData.atStop ? ' ' + t('early_walk', { min: walkData.minutes }) : '';
  const text = t('early_text', { stop: bk.pickupName, time: bk.beBy }) + walk;
  try {
    if (window.Notification && Notification.permission === 'granted') new Notification('🚌 ' + t('early_title'), { body: text });
  } catch (e) { /* notifications not available */ }
  showDialog('🚌 ' + t('early_title'), `<p style="font-size:18px;margin:0">${esc(text)}</p>`);
  lastKeys.ticket = '';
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
  // only today's last trip (older trips, e.g. the demo history, are in the Trips tab)
  if (state && latest.createdAt && latest.createdAt.slice(0, 10) !== state.service.clock.slice(0, 10)) return '';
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

// ======================= Boarding check (driver) =======================

/** The camera check at this stop, as Java reports it: MATCH, ASK (30 s), READY (one tap), UNCONFIRMED, DONE. */
function checkBoxHtml(c) {
  if (!c || !c.phase) return '';
  if (c.phase === 'MATCH') return c.missing > 0
    ? `<div class="check-box grey">📷 ${esc(t('check_camera_error', { n: c.missing }))}</div>`
    : `<div class="check-box green">📷 ${esc(t('check_match'))}</div>`;
  if (c.phase === 'ASK') return `<div class="check-box amber">⏳ ${esc(t('check_ask', { n: c.missing, k: c.count, s: c.secondsLeft }))}</div>`;
  if (c.phase === 'READY') return `<div class="check-box red"><div>❗ ${esc(t('check_ready', { n: c.missing, k: c.count }))}</div>
      <button class="btn-block btn-danger-soft" id="noshowAllBtn" style="margin-top:8px">${esc(t('noshow_all_btn', { k: c.count }))}</button></div>`;
  if (c.phase === 'UNCONFIRMED') return `<div class="check-box grey">❔ ${esc(t('check_unconfirmed', { n: c.missing, k: c.count }))}</div>`;
  if (c.phase === 'DONE') return `<div class="check-box grey">✔ ${esc(t('noshow_all_done', { n: c.count }))}</div>`;
  return '';
}

// ======================= Check-in (passenger) =======================

let presenceAt = 0, boardAsked = '', dropAsked = '', askOpen = null;   // askOpen = {type, close} of the open question

/** Check-in box under the ticket while the bus is at the pickup: ✓ checked in, or "I'm on the bus". */
function renderCheckIn(bk) {
  const box = $('#checkinBox');
  if (!box) return;
  if (!changed('checkin', [bk && bk.id, bk && bk.canCheckIn, bk && bk.checkIn, bk && bk.unconfirmed])) return;
  if (!bk || bk.status !== 'BOARDED') { box.innerHTML = ''; return; }
  if (bk.checkIn) { box.innerHTML = `<div class="banner green"><span class="em">✓</span><div>${esc(t('checked_in'))}</div></div>`; return; }
  if (!bk.canCheckIn) { box.innerHTML = ''; return; }
  box.innerHTML = `<div class="banner amber"><span class="em">🚌</span><div>${esc(t('checkin_prompt', { stop: bk.pickupName }))}</div></div>
    <button class="btn-block btn-xl btn-green" id="checkinBtn" style="margin-top:8px">${esc(t('checkin_btn'))}</button>`;
  $('#checkinBtn').onclick = () => checkInNow();
}

/** "I'm on the bus": with location Java checks the distance; without it the passenger types the bus code. */
function checkInNow() {
  const byCode = () => formDialog(t('code_title'), `
      <p class="muted" style="margin:0 0 10px">${esc(t('code_why'))}</p>
      <input id="codeIn" inputmode="numeric" maxlength="4" placeholder="1234" style="font-size:28px;text-align:center;letter-spacing:8px">
      <div id="codeMsg"></div>
      <div class="actions"><button class="btn-green" id="codeGo">${esc(t('checkin_btn'))}</button></div>`, (el, close) => {
    $('#codeGo', el).onclick = async () => {
      try {
        const code = $('#codeIn', el).value;
        const r = await Api.call('/api/passenger/checkin', { code });
        close();
        if (r.wrongBus) { wrongCodeDialog(r.wrongBus, code); return; }
        toast(t('checked_in')); lastKeys = {}; poll();
      } catch (err) { $('#codeMsg', el).innerHTML = `<div class="banner red">${esc(err.message)}</div>`; }
    };
  });
  if (!navigator.geolocation || !window.isSecureContext) { byCode(); return; }
  navigator.geolocation.getCurrentPosition(async pos => {
    try {
      await Api.call('/api/passenger/checkin', { lat: pos.coords.latitude, lon: pos.coords.longitude });
      toast(t('checked_in')); lastKeys = {}; poll();
    } catch (err) { showError(err); }             // "You seem to be 600 m from KK9": stays ⚠
  }, () => byCode(), { enableHighAccuracy: true, timeout: 8000, maximumAge: 10000 });
}

/** While the bus is at the pickup, the phone's location is sent so Java can check in automatically (50 m). */
function reportPresence(bk) {
  if (!bk || !bk.canCheckIn || !navigator.geolocation || !window.isSecureContext) return;
  if (Date.now() - presenceAt < 8000) return;
  presenceAt = Date.now();
  navigator.geolocation.getCurrentPosition(pos => {
    Api.call('/api/passenger/presence', { lat: pos.coords.latitude, lon: pos.coords.longitude }).catch(() => {});
  }, () => {}, { enableHighAccuracy: true, timeout: 8000, maximumAge: 5000 });
}

/** The 30-second questions from Java: BOARD (camera counted fewer) and DROP (unconfirmed rider). */
function askChecks(bk) {
  // the question ended (answered, timed out or no booking any more): close it
  if (askOpen && (!bk || bk.ask !== askOpen.type || (askOpen.type === 'BOARD' && bk.checkIn))) { askOpen.close(); askOpen = null; }
  if (!bk) return;
  const key = bk.id + bk.ask;
  if (bk.ask === 'BOARD' && !bk.checkIn && boardAsked !== key) {
    boardAsked = key;
    vibrate();
    formDialog(t('ask_board_title'), `
      <div class="onb-icon">🚌</div>
      <p style="text-align:center;margin:0 0 12px">${esc(t('ask_board_text', { stop: bk.pickupName, s: bk.askLeft }))}</p>
      <button class="btn-block btn-xl btn-green" id="askBoardYes">${esc(t('checkin_btn'))}</button>`, (el, close) => {
      askOpen = { type: 'BOARD', close };
      $('#askBoardYes', el).onclick = () => { close(); askOpen = null; checkInNow(); };
    });
  }
  if (bk.ask === 'DROP' && dropAsked !== key) {
    dropAsked = key;
    vibrate();
    formDialog(t('ask_drop_title'), `
      <div class="onb-icon">🛑</div>
      <p style="text-align:center;margin:0 0 12px">${esc(t('ask_drop_text', { stop: bk.dropoffName, s: bk.askLeft }))}</p>
      <button class="btn-block btn-xl btn-green" id="askDropYes">${esc(t('ask_drop_yes', { stop: bk.dropoffName }))}</button>`, (el, close) => {
      askOpen = { type: 'DROP', close };
      $('#askDropYes', el).onclick = async () => {
        try { await Api.call('/api/passenger/confirm-drop'); close(); askOpen = null; toast(t('drop_confirmed', { stop: bk.dropoffName })); lastKeys = {}; poll(); }
        catch (err) { close(); showError(err); }
      };
    });
  }
}

function vibrate() { try { if (navigator.vibrate) navigator.vibrate([200, 100, 200]); } catch (e) { /* not supported */ } }

// ======================= Wrong bus (passenger) =======================

let wrongBusBuzzed = '';

/** Red warning while another bus is at the pickup and the passenger's own bus is not (Java decides). */
function notYourBusHtml(bk) {
  const o = bk.otherBus;
  if (!o) return '';
  const eta = bk.liveEta >= 0 ? t('wb_eta', { min: bk.liveEta }) : '';
  return `<div class="banner red wrong-bus"><span class="em">🚫</span><div>
      <div class="wb-title">${esc(t('wb_title', { plate: o.plate, stop: bk.pickupName }))}</div>
      <div>${esc(t('wb_yours', { plate: bk.plate }))} ${routeBadge(bk.line)}${eta ? ', ' + esc(eta) : ''}. ${esc(t('wb_wait'))}</div>
      <div class="wb-hint">${esc(t('wb_check_plate'))}</div>
      <button class="btn-sm btn-soft" data-switch style="margin-top:8px">${esc(t('wb_got_on', { plate: o.plate }))}</button></div></div>`;
}

/** "🔄 I got on a different bus" under the ticket, while waiting or not yet checked in. */
function differentBusLinkHtml(bk) {
  const show = bk.status === 'CONFIRMED' || (bk.status === 'BOARDED' && !bk.checkIn);
  return show ? `<button class="link-btn" data-switch type="button" style="margin-top:8px">${esc(t('wb_link'))}</button>` : '';
}

/** The code typed at check-in belongs to another bus. */
function wrongCodeDialog(bus, code) {
  formDialog(t('wb_code_title'), `
    <div class="onb-icon">⚠️</div>
    <p style="text-align:center;margin:0 0 12px">${esc(t('wb_code_text', { plate: bus.plate, mine: lastActive ? lastActive.plate : '' }))}</p>
    <div class="stack" style="gap:8px">
      <button class="btn-block btn-xl btn-green" id="wcYes">${esc(t('wb_yes_switch', { plate: bus.plate }))}</button>
      <button class="btn-block btn-soft" id="wcNo">${esc(t('wb_no_wait'))}</button></div>`, (el, close) => {
    $('#wcYes', el).onclick = () => { close(); doSwitch({ code }); };
    $('#wcNo', el).onclick = close;
  });
}

/** "Got on a different bus?": the bus code (proves which bus) or, if the screen cannot be seen, the plate. */
function switchBusDialog(bk) {
  const buses = state.buses.filter(b => b.status === 'ACTIVE' && b.plate !== bk.plate);
  const first = bk.otherBus ? bk.otherBus.plate : '';
  formDialog(t('wb_dlg_title'), `
    <p class="muted" style="margin:0 0 10px">${esc(t('wb_dlg_text', { stop: bk.dropoffName }))}</p>
    <label>${esc(t('wb_code_label'))}</label>
    <input id="wbCode" inputmode="numeric" maxlength="4" placeholder="1234" style="font-size:28px;text-align:center;letter-spacing:8px">
    <div class="muted small" style="text-align:center;margin:8px 0">${esc(t('or'))}</div>
    <label>${esc(t('wb_choose'))}</label>
    <select id="wbPlate"><option value="">${esc(t('onb_pick_bus'))}</option>${buses.map(b =>
      `<option value="${esc(b.plate)}"${b.plate === first ? ' selected' : ''}>${esc(b.plate)} · ${esc(routeLabel(b.route))} · ${esc(t('at'))} ${esc(b.stopName)}</option>`).join('')}</select>
    <div class="tiny muted" style="margin-top:4px">${esc(t('wb_plate_hint'))}</div>
    <div id="wbMsg"></div>
    <div class="actions"><button class="btn-soft" id="wbBack">${esc(t('back'))}</button><button class="btn-green" id="wbGo">${esc(t('wb_switch'))}</button></div>`, (el, close) => {
    $('#wbBack', el).onclick = close;
    $('#wbGo', el).onclick = async () => {
      const code = $('#wbCode', el).value.trim(), plate = $('#wbPlate', el).value;
      if (!code && !plate) { $('#wbMsg', el).innerHTML = `<div class="banner red">${esc(t('wb_need'))}</div>`; return; }
      try { await doSwitch(code ? { code } : { plate }, true); close(); }
      catch (err) { $('#wbMsg', el).innerHTML = `<div class="banner red">${esc(err.message)}</div>`; }
    };
  });
}

/** Java moves the booking to the bus they are on; then shows whether changing at the next stop is faster. */
async function doSwitch(args, inDialog) {
  let r;
  try { r = await Api.call('/api/passenger/switch-bus', args); }
  catch (err) { if (inDialog) throw err; showError(err); return; }
  const nb = r.booking, a = r.advice;
  lastKeys = {}; poll();
  formDialog(t('wb_done_title', { plate: nb.plate }), `
    <div class="onb-icon">✅</div>
    <p style="text-align:center;margin:0 0 10px">${esc(t('wb_done_text', { plate: nb.plate, stop: nb.dropoffName }))} ${routeBadge(nb.line)}</p>
    ${a.stopId ? `<div class="banner"><span class="em">⏱</span><div>${esc(t('wb_long', { min: a.stay, stop: nb.dropoffName }))}<br>${esc(t('wb_faster', { next: a.stop, line: routeLabel(a.line), min: a.via }))}</div></div>
      <div class="stack" style="gap:8px;margin-top:12px">
        <button class="btn-block btn-green" id="wdStay">${esc(t('wb_stay'))}</button>
        <button class="btn-block btn-soft" id="wdOff">${esc(t('wb_get_off', { stop: a.stop }))}</button></div>`
      : `<div class="banner green"><span class="em">🚌</span><div>${esc(t('wb_stay_eta', { min: a.stay, stop: nb.dropoffName }))}</div></div>
      <div class="actions"><button class="btn-green" id="wdStay">${esc(t('ok'))}</button></div>`}`, (el, close) => {
    $('#wdStay', el).onclick = close;
    const off = $('#wdOff', el);
    if (off) off.onclick = async () => {
      try { await Api.call('/api/passenger/get-off', { stop: a.stopId }); close(); toast(t('wb_off_done', { stop: a.stop, line: routeLabel(a.line) })); lastKeys = {}; poll(); }
      catch (err) { close(); showError(err); }
    };
  });
}

// ======================= Walking to the pickup =======================

let walkWatch = null, walkHere = null, walkData = null, walkAsked = 0, walkAskedAt = null;

/** Passengers always see a "you are here" dot (when the phone shares its location). While a booking is
    CONFIRMED, Java also works out the walking route to the pickup (every 20 s or after moving 15 m). */
function trackWalk(bk) {
  if (!navigator.geolocation || !window.isSecureContext) return;
  const confirmed = bk && bk.status === 'CONFIRMED';
  if (!confirmed && walkData) { walkData = null; renderWalkInfo(); if (liveMap) liveMap.walkFitted = false; }
  if (confirmed) requestWalk();               // e.g. just booked: show the route without waiting for a move
  if (walkWatch !== null) return;
  walkWatch = navigator.geolocation.watchPosition(pos => {
    walkHere = { lat: pos.coords.latitude, lon: pos.coords.longitude, accuracy: pos.coords.accuracy };
    requestWalk();
    if (liveMap) liveMap.showWalk(walkHere, walkData);
  }, () => { walkWatch = null; }, { enableHighAccuracy: true, maximumAge: 5000, timeout: 20000 });
}

/** Ask Java for the walking route when there is a confirmed booking (every 20 s or after moving 15 m). */
async function requestWalk() {
  if (!walkHere || !lastActive || lastActive.status !== 'CONFIRMED') { walkData = null; return; }
  const moved = walkAskedAt ? metresBetween(walkHere.lat, walkHere.lon, walkAskedAt.lat, walkAskedAt.lon) : Infinity;
  if (walkData && moved <= 15 && Date.now() - walkAsked <= 20000) return;
  walkAsked = Date.now(); walkAskedAt = walkHere;
  try { walkData = (await Api.call('/api/passenger/walk', { lat: walkHere.lat, lon: walkHere.lon })).walk; } catch (e) { /* keep the last route */ }
  renderWalkInfo();
  if (liveMap) liveMap.showWalk(walkHere, walkData);
}

/** Stop following the location (log-out). */
function stopWalk() {
  if (walkWatch !== null && navigator.geolocation) navigator.geolocation.clearWatch(walkWatch);
  walkWatch = null; walkHere = null; walkData = null; walkAsked = 0; walkAskedAt = null;
  if (liveMap) { liveMap.showWalk(null); liveMap.walkFitted = false; }
}

/** The walking line on the ticket: "🚶 4 min walk to PASUM (290 m)". */
function renderWalkInfo() {
  const box = $('#walkInfo');
  if (!box) return;
  if (!walkData) { box.innerHTML = ''; return; }
  box.innerHTML = walkData.atStop
    ? `<div class="banner green"><span class="em">📍</span><div>${esc(t('walk_at_stop', { stop: walkData.stop }))}</div></div>`
    : `<div class="banner"><span class="em">🚶</span><div>${esc(t('walk_info', { min: walkData.minutes, stop: walkData.stop, m: walkData.metres }))}${walkData.onRoads ? '' : ' ' + esc(t('walk_estimate'))}</div></div>`;
}

// ======================= Profile (passengers) =======================

/** Name, ID and matric number, and the language and dark-mode settings (they used to be at the top). */
function renderProfile() {
  if (!me) return;
  $('#profAvatar').textContent = me.name.split(' ').map(w => w[0]).join('').slice(0, 2).toUpperCase();
  $('#profName').textContent = me.name;
  $('#profSub').textContent = me.role === 'DRIVER'
    ? me.id + ' · ' + t('role_DRIVER') + (me.plate ? ' · ' + me.plate : '')
    : me.id + (me.matric ? ' · ' + me.matric : '');
  if (me.role === 'DRIVER') {
    // driver: their own bus (plate, loop, kind of bus, seats)
    const b = state && state.buses ? state.buses.find(x => x.plate === me.plate) : null;
    const key = b ? [b.plate, b.route, b.type, b.capacity, b.status, Lang.current()].join('|') : 'none' + Lang.current();
    if ($('#myBusCard').dataset.k !== key) {
      $('#myBusCard').dataset.k = key;
      $('#myBusCard').innerHTML = `<h3 data-i18n="my_bus">${esc(t('my_bus'))}</h3>` + (b ? `
        <div class="row" style="gap:12px">${routeBadge(b.route)}
          <div><div class="plate-big" style="font-size:24px">${esc(b.plate)}</div>
            <div class="muted small">${esc(routeLabel(b.route) + ' · ' + loopVia(b.route))}</div></div></div>
        <div class="set-row"><span class="em">🚌</span><b>${esc(t('bus_kind'))}</b><div class="spacer"></div><span>${esc(t(b.type === 'EXPRESS' ? 'bus_express' : 'bus_standard'))}</span></div>
        <div class="set-row"><span class="em">💺</span><b>${esc(t('seats_total'))}</b><div class="spacer"></div><span>${b.capacity}</span></div>`
        : `<div class="muted small">${esc(t('no_bus_now'))}</div>`);
    }
  }
  $$('#langSeg button').forEach(b => b.classList.toggle('on', b.dataset.l === Lang.current()));
  $('#darkSwitch').checked = Theme.current() === 'dark';
}

// ======================= First-time guide (passengers) =======================

/** A short tour that points at the real buttons one at a time (the rest of the page is dimmed).
    Shown once per account on this browser; the ❓ button at the top plays it again. */
const TOUR_STEPS = [
  { el: null, title: 'tour1_t', text: 'tour1_x' },
  { el: '.stop-fields', title: 'tour2_t', text: 'tour2_x' },
  { el: '#routeHint', title: 'tour3_t', text: 'tour3_x' },
  { el: '#bookBtn', title: 'tour4_t', text: 'tour4_x' },
  { el: '#tabbar button[data-tab="schedule"]', title: 'tour5_t', text: 'tour5_x' },
  { el: '#tabbar button[data-tab="trips"]', title: 'tour7_t', text: 'tour7_x' },
  { el: '#tourBtn', title: 'tour6_t', text: 'tour6_x' },
];

function maybeStartTour() {
  if (!me || me.role !== 'PASSENGER' || Store.get('st_tour_' + me.id)) return;
  setTimeout(startTour, 400);
}

function startTour() {
  if (!me || me.role !== 'PASSENGER' || $('#tourBack')) return;
  Store.set('st_tour_' + me.id, '1');
  if (currentTab !== 'ride') openTab('ride');
  const visible = s => { if (!s.el) return true; const e = $(s.el); return e && e.offsetParent !== null && e.getBoundingClientRect().height > 0; };
  // a step whose button is not on screen (e.g. Book while a ticket is shown) is left out
  const steps = TOUR_STEPS.filter(visible);
  document.body.insertAdjacentHTML('beforeend',
    '<div id="tourBack" class="tour-back"></div><div id="tourHole" class="tour-hole"></div><div id="tourTip" class="tour-tip" role="dialog" aria-live="polite"></div>');
  let i = 0;
  const end = () => { ['#tourBack', '#tourHole', '#tourTip'].forEach(s => $(s) && $(s).remove()); window.removeEventListener('resize', place); };
  function place() {
    const s = steps[i], tip = $('#tourTip'), hole = $('#tourHole');
    if (!tip) return;
    const e = s.el ? $(s.el) : null;
    const vw = window.innerWidth, vh = window.innerHeight;
    if (e) {
      e.scrollIntoView({ block: 'nearest' });
      const r = e.getBoundingClientRect(), pad = 6;
      Object.assign(hole.style, { display: '', left: (r.left - pad) + 'px', top: (r.top - pad) + 'px', width: (r.width + pad * 2) + 'px', height: (r.height + pad * 2) + 'px' });
      const tw = Math.min(330, vw - 24), th = tip.offsetHeight;
      let left = Math.min(Math.max(12, r.left + r.width / 2 - tw / 2), vw - tw - 12);
      // beside the button when it is on the left edge (laptop side bar), otherwise below it, or above when there is no room
      let top = r.bottom + 14;
      if (r.right + tw + 24 < vw && r.width < 120) { left = r.right + 16; top = Math.max(12, r.top + r.height / 2 - th / 2); }
      else if (top + th > vh - 12) top = Math.max(12, r.top - th - 14);
      Object.assign(tip.style, { width: tw + 'px', left: left + 'px', top: top + 'px', transform: '' });
    } else {
      Object.assign(hole.style, { display: '', left: '50%', top: '50%', width: '0px', height: '0px' });
      Object.assign(tip.style, { width: Math.min(360, vw - 24) + 'px', left: '50%', top: '50%', transform: 'translate(-50%,-50%)' });
    }
  }
  function show() {
    const s = steps[i], tip = $('#tourTip');
    tip.innerHTML = `
      <div class="tour-count">${i + 1} / ${steps.length}</div>
      <div class="tour-title">${esc(t(s.title))}</div>
      <div class="tour-text">${t(s.text)}</div>
      <div class="tour-actions">
        <button class="link-btn" id="tourSkip">${esc(t('tour_skip'))}</button><div class="spacer"></div>
        ${i > 0 ? `<button class="btn-soft btn-sm" id="tourPrev">${esc(t('tour_back'))}</button>` : ''}
        <button class="btn-primary btn-sm" id="tourNext">${esc(i === steps.length - 1 ? t('tour_done') : t('tour_next'))}</button>
      </div>`;
    $('#tourSkip').onclick = end;
    if ($('#tourPrev')) $('#tourPrev').onclick = () => { i--; show(); };
    $('#tourNext').onclick = () => { if (i === steps.length - 1) end(); else { i++; show(); } };
    place();
    $('#tourNext').focus();
  }
  window.addEventListener('resize', place);
  show();
}

// ======================= On board without a booking =======================

let onboardAsked = false;   // the question is shown once each time the site is opened

/** "Are you on a bus right now?" Yes: choose the bus and where you get off, so the bus does not
    skip your stop or take a shortcut past it. Java checks everything (TransitSystem.registerOnBoard). */
function askOnBoard(straightToForm) {
  formDialog(t('onb_title'), `<div id="onbBody"></div>`, (el, close) => {
    const body = $('#onbBody', el);
    const question = () => {
      body.innerHTML = `
        <div class="onb-icon">🚌</div>
        <p class="muted" style="text-align:center;margin:0 0 14px">${esc(t('onb_why'))}</p>
        <div class="stack" style="gap:8px">
          <button class="btn-block btn-xl btn-green" id="onbYes">${esc(t('onb_yes'))}</button>
          <button class="btn-block btn-soft" id="onbNo">${esc(t('onb_no'))}</button>
        </div>`;
      $('#onbYes', el).onclick = form;
      $('#onbNo', el).onclick = () => { close(); maybeStartTour(); };
    };
    const form = async () => {
      const buses = state.buses.filter(b => b.status === 'ACTIVE');
      body.innerHTML = `
        <label>${esc(t('onb_bus'))}</label>
        <select id="onbBus"><option value="">${esc(t('onb_pick_bus'))}</option>${buses.map(b =>
          `<option value="${esc(b.plate)}">${esc(b.plate)} · ${esc(routeLabel(b.route))} · ${esc(t('at'))} ${esc(b.stopName)}</option>`).join('')}</select>
        <div class="tiny muted" style="margin-top:4px">${esc(t('onb_plate_hint'))}</div>
        <label>${esc(t('onb_drop'))}</label>
        <select id="onbDrop" disabled><option value="">${esc(t('onb_pick_bus_first'))}</option></select>
        <div id="onbMsg"></div>
        <div class="actions"><button class="btn-soft" id="onbBack">${esc(t('back'))}</button><button class="btn-green" id="onbGo" disabled>${esc(t('onb_confirm'))}</button></div>`;
      $('#onbBack', el).onclick = straightToForm ? close : question;
      $('#onbBus', el).onchange = async e => {
        const drop = $('#onbDrop', el), go = $('#onbGo', el);
        go.disabled = true; drop.disabled = true;
        if (!e.target.value) { drop.innerHTML = `<option value="">${esc(t('onb_pick_bus_first'))}</option>`; return; }
        try {
          const r = await Api.call('/api/passenger/onboard-stops', { plate: e.target.value });   // stops ahead, from Java
          drop.innerHTML = `<option value="">${esc(t('onb_pick_drop'))}</option>` + r.stops.map(s => `<option value="${esc(s.id)}">${esc(s.name)}</option>`).join('');
          drop.disabled = false;
        } catch (err) { $('#onbMsg', el).innerHTML = `<div class="banner">${esc(err.message)}</div>`; }
      };
      $('#onbDrop', el).onchange = e => { $('#onbGo', el).disabled = !e.target.value; };
      $('#onbGo', el).onclick = async () => {
        try {
          const r = await Api.call('/api/passenger/onboard', { plate: $('#onbBus', el).value, dropoff: $('#onbDrop', el).value });
          close();
          toast(t('onb_done', { stop: r.booking.dropoffName }));
          lastKeys = {};
          poll();
        } catch (err) { $('#onbMsg', el).innerHTML = `<div class="banner">${esc(err.message)}</div>`; }
      };
    };
    if (straightToForm) form(); else question();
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
  $('#routeHead').innerHTML = `
    <div class="row"><span class="route-badge" style="background:${color};color:${routeTextColor(r.code)};font-size:15px;height:28px;min-width:40px">${esc(r.code)}</span>
      <div><h2>${esc(routeLabel(r.code) + ' · ' + loopVia(r.code))}</h2><div class="small muted">${esc(meta)}</div></div></div>`;
  drawLoopMap(r);
  $('#routeCard').innerHTML = `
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

/** Loop page: a small map of the chosen loop only (A or B): its line along the roads, its stops (the first one
    bigger) and the buses running on it now. Redrawn when the loop changes or a bus moves. */
let loopMap = null, loopMapRoute = null, loopMapLayers = [];
function drawLoopMap(r) {
  if (typeof L === 'undefined') return;
  if (!loopMap) {
    loopMap = L.map($('#loopMap'), { zoomControl: true, attributionControl: true, scrollWheelZoom: false, zoomSnap: 0.25 });
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(loopMap);
  }
  ROAD_GEOMETRY_READY.then(() => {
    const byId = {};
    state.stops.forEach(s => byId[s.id] = s);
    loopMapLayers.forEach(l => loopMap.removeLayer(l));
    loopMapLayers = [];
    const color = routeColor(r.code);
    let pts = [];
    for (let i = 0; i + 1 < r.drawPath.length; i++) {
      const leg = roadPoints(r.drawPath[i], r.drawPath[i + 1], byId);
      if (pts.length && leg.length && leg[0][0] === pts[pts.length - 1][0] && leg[0][1] === pts[pts.length - 1][1]) leg.shift();
      pts = pts.concat(leg);
    }
    const line = L.polyline(pts, { color, weight: 5, opacity: .9 }).addTo(loopMap);
    loopMapLayers.push(line);
    r.stops.forEach((id, i) => {
      const s = byId[id];
      if (!s) return;
      const m = L.circleMarker([s.lat, s.lon], { radius: i === 0 ? 8 : 5, color: '#fff', weight: 2, fillColor: i === 0 ? color : '#334155', fillOpacity: 1 })
        .bindTooltip(`${i + 1}. ${s.name}`).addTo(loopMap);
      loopMapLayers.push(m);
    });
    state.buses.filter(b => b.route === r.code && b.status === 'ACTIVE').forEach(b => {
      const html = `<span class="bus-dot" style="background:${color}">${BUS_ICON}</span>`;
      loopMapLayers.push(L.marker([b.lat, b.lon], { icon: L.divIcon({ html, className: '', iconSize: null }), zIndexOffset: 1000 })
        .bindTooltip(`${b.plate} · ${b.stopName}`).addTo(loopMap));
    });
    loopMap.invalidateSize();
    if (loopMapRoute !== r.code && pts.length > 1) loopMap.fitBounds(line.getBounds(), { padding: [20, 20] });  // zoom only when A/B changes
    loopMapRoute = r.code;
  });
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
  $('#checkBox').onclick = async e => {
    if (!e.target.closest('#noshowAllBtn')) return;
    try {
      const r = await Api.call('/api/driver/noshow-all');
      toast(t('noshow_all_done', { n: r.count }));
      lastKeys.here = '';
      poll();
    } catch (err) { showError(err); }
  };
  AICamera.getBus = () => myBus;
  AICamera.onCount = () => { lastKeys.busHead = ''; poll(); };
  $('#camBtn').onclick = () => AICamera.toggle();
  $('#camPhoto').onchange = e => { AICamera.photo(e.target.files[0]); e.target.value = ''; };
  $('#startShiftBtn').onclick = () => $('#shiftBtn').click();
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
  lastQueue = r;
  const b = r.bus;
  myBus = b;
  // CCTV cross-check: last camera count against the boarding tally
  const cc = b && b.cctv, box = $('#cctvCheck');
  if (box) {
    box.classList.toggle('hidden', !cc);
    if (cc) {
      box.className = 'cctv-check ' + (cc.mismatch ? 'warn' : 'ok');
      box.textContent = cc.mismatch
        ? t(cc.diff > 0 ? 'cctv_more' : 'cctv_fewer', { cam: cc.camera, tally: cc.tally, n: Math.abs(cc.diff), time: cc.time })
        : t('cctv_ok', { cam: cc.camera, tally: cc.tally, time: cc.time });
    }
  }
  $('#shiftBtn').classList.toggle('hidden', !b);
  $('#startShiftBtn').classList.toggle('hidden', !b || b.status === 'ACTIVE');   // off duty: start from the Drive card
  if (b) $('#shiftBtn').textContent = b.status === 'ACTIVE' ? t('shift_end') : t('shift_start');
  if (changed('driveBanners', state.service)) $('#driveBanners').innerHTML = serviceBanners(state.service);
  if (!b) {
    $('#busHead').innerHTML = `<div class="banner red">${esc(t('not_in_fleet', { plate: r.plate }))}</div>`;
    $('#queueList').innerHTML = '';
    return;
  }
  // F: a full bus only lets booked passengers on (the driver keeps the door closed for anyone else)
  const fullSign = $('#fullSign');
  fullSign.classList.toggle('hidden', !(b.full && b.status === 'ACTIVE'));
  fullSign.innerHTML = `<b>${esc(t('full_sign_title'))}</b><span>${esc(t('full_sign_text', { onboard: b.onboard, reserved: b.reserved, cap: b.capacity }))}</span>`;
  if (changed('busHead', b)) {
    // one line: who is on the bus (plate, loop and bus type are in Profile -> My bus)
    $('#busHead').innerHTML = `
      <div class="load-line"><span>👥 ${t('load_line', { n: b.onboard, cap: b.capacity, r: b.reserved })}</span>
        <div class="spacer"></div>${b.status !== 'ACTIVE' ? chip(b.status) : b.full ? chip('FULL') : ''}</div>
      ${loadBar(b.load)}`;
  }
  // 1. Next stop card
  if (changed('nextCard', [r.next, b.status])) {
    const n = r.next;
    $('#nextName').textContent = n ? n.name : t('no_required_short');
    $('#nextMeta').textContent = !n ? t('wait_bookings') : n.km === 0 ? t('next_here') : t('next_meta', { km: n.km, min: n.min });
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
        + (o.via.length ? ' ' + t('shortcut_via', { stops: o.via.join(', ') }) + '.' : '') + ' ' + t('advice_map');
    }
    const names = list => list.map(x => esc(x.name)).join(', ');
    $('#nextPeople').innerHTML = n ? `
      <div class="np board"><b>▲ ${n.boarding.length}</b> ${esc(t('boarding'))}${n.boarding.length ? ' · ' + names(n.boarding) : ''}</div>
      <div class="np leave"><b>▼ ${n.leaving.length}</b> ${esc(t('getting_off_n'))}${n.leaving.length ? ' · ' + names(n.leaving) : ''}</div>` : '';
    $('#checkingNote').classList.toggle('hidden', !(n && n.checking));
    if (n && n.checking) $('#checkingNote').textContent = t('checking_drop', { stop: n.name });
    $('#nextCard').classList.toggle('idle', !n);
    announce(r);
  }
  renderMoveHint(r, b);
  // E1: unconfirmed riders (Java decides who and what happened)
  if (changed('unconf', r.unconfirmed)) {
    const u = r.unconfirmed || [];
    $('#unconfCard').classList.toggle('hidden', !u.length);
    const open = u.filter(x => x.state === 'WAIT' || x.state === 'ASK').length;
    $('#unconfTitle').textContent = open ? t('unconf_title', { n: open }) : t('unconf_done');
    $('#unconfList').innerHTML = u.map(x => {
      const icon = { WAIT: '❔', ASK: '⏳', OK: '✓', NOSHOW: '✗' }[x.state];
      const cls = { WAIT: 'warn', ASK: 'warn', OK: 'ok', NOSHOW: 'bad' }[x.state];
      const what = x.state === 'ASK' ? t('unconf_ask', { stop: x.drop, s: x.secondsLeft })
        : x.state === 'OK' ? t('unconf_ok', { stop: x.drop })
        : x.state === 'NOSHOW' ? t('unconf_noshow', { stop: x.drop })
        : t('unconf_wait', { stop: x.drop });
      return `<div class="list-item"><span class="here-name ${cls}">${icon} <b>${esc(x.name)}</b> <span class="muted small">${esc(x.id)} · ${esc(t('unconf_from', { stop: x.from }))}</span></span>
        <div class="spacer"></div><span class="small unconf-${cls}">${esc(what)}</span></div>`;
    }).join('');
  }
  // 2. Boarded at this stop: ✓ checked in / ⚠ not yet, the bus code and the camera check (Java decides)
  if (changed('here', [r.boardedHere, r.stopName, r.busCode, r.check])) {
    $('#hereCard').classList.toggle('hidden', !r.boardedHere.length && !(r.check && r.check.phase === 'DONE'));
    $('#hereTitle').textContent = t('boarded_here', { stop: r.stopName, n: r.boardedHere.length });
    $('#busCode').textContent = r.busCode || '----';
    $('#hereList').innerHTML = r.boardedHere.map(x => {
      const ok = !!x.checkIn;
      const how = ok ? t('checkin_' + x.checkIn.toLowerCase()) : x.metres >= 0 ? t('checkin_far', { m: x.metres }) : t('checkin_waiting');
      return `<div class="list-item"><span class="here-name ${ok ? 'ok' : 'warn'}">${ok ? '✓' : '⚠'} <b>${esc(x.name)}</b> <span class="muted small">${esc(x.id)}</span></span>
        <div class="spacer"></div><span class="small ${ok ? 'muted' : 'warn-text'}">${esc(how)}</span></div>`;
    }).join('');
    $('#checkBox').innerHTML = checkBoxHtml(r.check);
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
    mapPath = r.drivePath;                   // worked out in Java (WebServer: roadPathThrough)
    mapColor = routeColor(b.route);
  }
  $('#tripLog').textContent = r.log.join('\n') || t('no_trips');
}

/** No button: the bus moves by itself (simulation mode) or by live GPS (within 50 m of the stop). Java moves it. */
let lastBusStop = null;
function renderMoveHint(r, b) {
  const sim = state && state.service && state.service.simulation;
  const key = sim ? 'move_sim' : b.gpsLive ? 'move_gps' : 'move_none';
  const hint = $('#moveHint');
  hint.textContent = b.status === 'ACTIVE' ? t(key) : '';
  hint.className = 'move-hint';
  if (lastBusStop && lastBusStop !== r.stopName) toast('🚏 ' + t('arrived_at', { stop: r.stopName }));
  lastBusStop = r.stopName;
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
    $('#liveBanners').innerHTML = serviceBanners(state.service) || (state.service.state === 'OPEN' ? `<div class="banner green"><span class="em">🟢</span><div>${esc(serviceText(state.service))}</div></div>` : '');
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
  if (changed('forecast', state.forecast)) {
    $('#forecast').innerHTML = state.forecast.map(l => {
      const cls = /^PEAK SOON|^CROWDED/.test(l) ? 'banner' : 'list-item';
      return `<div class="${cls}" style="margin:0">${esc(l)}</div>`;
    }).join('');
  }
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
        <div class="spacer"></div>${b.cctv && b.cctv.mismatch ? chip('FULL', t('cctv_chip', { d: (b.cctv.diff > 0 ? '+' : '') + b.cctv.diff })) : ''}${b.type === 'EXPRESS' ? chip('green', t('express')) : ''}${chip(b.status)}${b.full && b.status === 'ACTIVE' ? chip('FULL') : ''}</div>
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
