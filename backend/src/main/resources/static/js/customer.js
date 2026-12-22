const me = SQ.requireRole('CUSTOMER');
const $ = id => document.getElementById(id);
let wsKey = '', ws = null, selectedOrg = null, selectedBranch = null, myPos = null, apptService = null, apptSlot = null, fbToken = null;
const ratings = {};

// ------------------------------------------------------------------ my tokens
function ticketHtml(t) {
  const live = t.status === 'CALLED' || t.status === 'SERVING';
  const cancellable = ['WAITING', 'HELD', 'CALLED'].includes(t.status);
  const banner = t.status === 'CALLED' ? `<div class="alert alert-success pulse py-2 mb-3"><i class="bi bi-megaphone-fill"></i> <strong>It's your turn!</strong> Please proceed to <strong>Counter ${SQ.esc(t.counterNumber)}</strong>.</div>`
    : t.status === 'SERVING' ? `<div class="alert alert-success py-2 mb-3">You are being served at Counter ${SQ.esc(t.counterNumber)}.</div>`
    : t.status === 'HELD' ? `<div class="alert alert-warning py-2 mb-3">Your token is on hold. Staff will recall you shortly.</div>`
    : t.status === 'SKIPPED' ? `<div class="alert alert-warning py-2 mb-3">You missed your turn. Please speak to the counter staff.</div>` : '';
  const pred = t.predictionSource ? `<span class="badge text-bg-light border" title="${t.predictionSource === 'ML' ? 'Predicted by the machine-learning model' : 'Formula estimate (ML service offline)'}"><i class="bi bi-cpu"></i> ${t.predictionSource === 'ML' ? 'AI estimate' : 'Estimate'}</span>` : '';
  return `<div class="col-lg-6"><div class="ticket st-${t.status} p-4">
    <div class="d-flex justify-content-between align-items-start mb-2">
      <div><div class="text-muted-sq small">MY TOKEN</div><div class="ticket-code">${SQ.esc(t.code)}</div></div>
      <div class="text-end">${SQ.badge(t.status)}<div class="small text-muted-sq mt-1">${t.type === 'APPOINTMENT' ? '<i class="bi bi-star-fill text-warning"></i> Priority (appointment)' : 'Walk-in'}</div></div>
    </div>
    <div class="mb-3"><strong>${SQ.esc(t.orgName)}</strong>${t.branchName ? ' <span class="badge text-bg-light border"><i class="bi bi-geo-alt"></i> ' + SQ.esc(t.branchName) + '</span>' : ''}<br><span class="text-muted-sq">${SQ.esc(t.departmentName)} &rsaquo; ${SQ.esc(t.serviceName)}</span></div>
    ${banner}
    <div class="row g-2 mb-3">
      <div class="col-6"><div class="stat-box"><div class="v">${SQ.esc(t.nowServing || '-')}</div><div class="l">Currently serving</div></div></div>
      <div class="col-6"><div class="stat-box"><div class="v">${t.status === 'WAITING' ? t.peopleAhead : '-'}</div><div class="l">People ahead</div></div></div>
      <div class="col-6"><div class="stat-box"><div class="v">${t.status === 'WAITING' || t.status === 'HELD' ? t.estimatedWaitMinutes + ' <small class="fs-6">min</small>' : '-'}</div><div class="l">Est. waiting ${pred}</div></div></div>
      <div class="col-6"><div class="stat-box"><div class="v">${t.counterNumber ? String(t.counterNumber).padStart(2, '0') : '-'}</div><div class="l">Counter</div></div></div>
    </div>
    ${t.status === 'WAITING' && t.activeCounters === 0 ? '<div class="small text-danger mb-2"><i class="bi bi-exclamation-triangle"></i> No counter is open right now - waiting time may be longer.</div>' : ''}
    <div class="d-flex justify-content-between align-items-center">
      <span class="small text-muted-sq">Joined ${SQ.ago(t.createdAt)}</span>
      ${cancellable ? `<button class="btn btn-outline-danger btn-sm" data-cancel="${t.id}"><i class="bi bi-x-circle"></i> Cancel token</button>` : ''}
    </div></div></div>`;
}

async function loadActive() {
  try {
    const list = await SQ.api.get('/api/customer/tokens/active');
    $('active').innerHTML = list.length ? list.map(ticketHtml).join('') :
      `<div class="col-12"><div class="card"><div class="card-body text-center py-5">
        <i class="bi bi-ticket-perforated display-3 text-muted-sq"></i><h4 class="mt-3">No active token</h4>
        <p class="text-muted-sq">Pick an organization and service to join the queue from anywhere.</p>
        <button class="btn btn-primary" onclick="showTab('tGet')">Get a digital token</button></div></div></div>`;
    document.querySelectorAll('[data-cancel]').forEach(b => b.onclick = async () => {
      if (!confirm('Cancel this token? You will lose your place in the queue.')) return;
      try { await SQ.api.post(`/api/customer/tokens/${b.dataset.cancel}/cancel`); SQ.toast('Token cancelled', 'secondary'); refreshAll(); } catch (e) { SQ.fail(e); }
    });
    ensureWs([...new Set(list.map(t => t.orgId))]);
  } catch (e) { SQ.fail(e); }
}

async function loadRateBanner() {
  try {
    const h = await SQ.api.get('/api/customer/tokens/history');
    const t = h.find(x => x.status === 'COMPLETED' && !x.feedbackGiven);
    $('rateBanner').innerHTML = t ? `<div class="alert alert-info d-flex justify-content-between align-items-center"><span><i class="bi bi-star"></i> How was your visit to <strong>${SQ.esc(t.orgName)}</strong> (token ${SQ.esc(t.code)})?</span><button class="btn btn-sm btn-primary" data-rate="${t.id}" data-code="${SQ.esc(t.code)}">Rate now</button></div>` : '';
    document.querySelectorAll('[data-rate]').forEach(b => b.onclick = () => openFeedback(b.dataset.rate, b.dataset.code));
    return h;
  } catch (e) { SQ.fail(e); return []; }
}

// ------------------------------------------------------------------ websocket
function ensureWs(orgIds) {
  const key = orgIds.sort().join(',');
  if (ws && key === wsKey) return;
  if (ws) ws.deactivate();
  wsKey = key;
  ws = SQ.connect({
    topics: orgIds.map(id => `/topic/org/${id}/queue`),
    onEvent: () => { loadActive(); },
    onNotification: n => { pushNotif(n); },
    onStatus: ok => { $('wsDot').innerHTML = `<i class="bi bi-circle-fill ${ok ? 'text-success' : 'text-secondary'}"></i> <span class="d-none d-lg-inline">${ok ? 'live' : 'offline'}</span>`; },
  });
}

// ------------------------------------------------------------------ notifications
function notifHtml(n) {
  return `<div class="notif-item ${n.read ? '' : 'unread'}"><div>${SQ.esc(n.message)}</div><div class="text-muted-sq small">${SQ.ago(n.createdAt)}</div></div>`;
}
async function loadNotifs() {
  try {
    const d = await SQ.api.get('/api/customer/notifications');
    $('notifList').innerHTML = d.items.length ? d.items.map(notifHtml).join('') : '<div class="text-muted-sq small p-2">No notifications yet</div>';
    $('bellCount').textContent = d.unread; $('bellCount').classList.toggle('d-none', d.unread === 0);
  } catch (e) { /* ignore */ }
}
function pushNotif(n) {
  const type = ({ CALLED: 'success', APPROACHING: 'warning', DELAYED: 'danger', COMPLETED: 'info' })[n.type] || 'dark';
  SQ.toast(n.message, type, n.type === 'CALLED' ? 12000 : 6000);
  if ('Notification' in window && Notification.permission === 'granted' && document.hidden) new Notification('Smart Queue', { body: n.message });
  loadNotifs(); loadActive(); loadRateBanner();
}
$('bell').addEventListener('shown.bs.dropdown', async () => { try { await SQ.api.post('/api/customer/notifications/read'); setTimeout(loadNotifs, 1500); } catch (e) {} });

// ------------------------------------------------------------------ get token
let searchTimer;
$('orgSearch').oninput = () => { clearTimeout(searchTimer); searchTimer = setTimeout(loadOrgs, 250); };
async function loadOrgs() {
  try {
    const list = await SQ.api.get('/api/public/organizations?q=' + encodeURIComponent($('orgSearch').value));
    $('orgList').innerHTML = list.length ? list.map(o => `<button class="list-group-item list-group-item-action ${selectedOrg === o.id ? 'active' : ''}" data-org="${o.id}">
        <div class="d-flex justify-content-between"><strong>${SQ.esc(o.name)}</strong><span class="badge text-bg-light text-dark">${o.waiting} waiting</span></div>
        <div class="small opacity-75">${SQ.esc(o.type || '')} &middot; ${o.branches} branch${o.branches === 1 ? '' : 'es'}</div></button>`).join('') : '<div class="text-muted-sq">No organizations found.</div>';
    document.querySelectorAll('[data-org]').forEach(b => b.onclick = () => { selectedOrg = Number(b.dataset.org); selectedBranch = null; loadOrgs(); loadBranches(); });
  } catch (e) { SQ.fail(e); }
}
async function loadBranches() {
  if (!selectedOrg) return;
  try {
    const q = myPos ? `?lat=${myPos.lat}&lng=${myPos.lng}` : '';
    const o = await SQ.api.get('/api/public/organizations/' + selectedOrg + q);
    const list = o.branchList;
    if (!selectedBranch || !list.some(b => b.id === selectedBranch)) selectedBranch = list.length ? list[0].id : null;   // nearest (or first) by default
    $('orgTitle').textContent = o.name;
    $('branches').innerHTML = list.length ? `<div class="d-flex justify-content-between align-items-center mb-2"><div class="fw-semibold">Branch ${list.length > 1 ? '' : '(only one)'}</div>
        <button class="btn btn-outline-secondary btn-sm" id="locBtn"><i class="bi bi-crosshair"></i> ${myPos ? 'Location shared' : 'Find nearest branch'}</button></div>
      <div class="row g-2">${list.map((b, i) => `<div class="col-md-6"><div class="border rounded p-2 branch-card ${b.id === selectedBranch ? 'border-primary bg-primary-subtle' : ''}" role="button" data-branch="${b.id}">
        <div class="d-flex justify-content-between"><strong>${SQ.esc(b.name)}</strong>${b.distanceKm != null ? `<span class="badge text-bg-${i === 0 ? 'success' : 'secondary'}">${b.distanceKm} km${i === 0 ? ' - nearest' : ''}</span>` : ''}</div>
        <div class="small text-muted-sq">${SQ.esc(b.address || '')}</div>
        <div class="small"><i class="bi bi-people"></i> ${b.waiting} waiting &middot; <i class="bi bi-person-workspace"></i> ${b.activeCounters} counter(s) &middot; ${SQ.esc(b.openTime)}-${SQ.esc(b.closeTime)}
          ${b.latitude != null ? `&middot; <a target="_blank" rel="noopener" href="https://www.openstreetmap.org/?mlat=${b.latitude}&mlon=${b.longitude}#map=16/${b.latitude}/${b.longitude}" onclick="event.stopPropagation()">map</a>` : ''}</div></div></div>`).join('')}</div>` : '<div class="text-muted-sq">This organization has no active branches.</div>';
    document.querySelectorAll('[data-branch]').forEach(c => c.onclick = () => { selectedBranch = Number(c.dataset.branch); loadBranches(); });
    const lb = $('locBtn'); if (lb) lb.onclick = locate;
    loadCatalog();
  } catch (e) { SQ.fail(e); }
}
function locate() {
  if (!navigator.geolocation) return SQ.toast('Your browser does not support location', 'warning');
  navigator.geolocation.getCurrentPosition(p => { myPos = { lat: p.coords.latitude, lng: p.coords.longitude }; selectedBranch = null; loadBranches(); },
    () => SQ.toast('Location permission was denied - branches are listed alphabetically', 'warning'), { timeout: 8000 });
}
async function loadCatalog() {
  if (!selectedBranch) { $('catalog').innerHTML = ''; return; }
  try {
    const o = await SQ.api.get('/api/public/branches/' + selectedBranch);
    const closed = !o.active ? 'This branch is not accepting customers.' : !o.openNow ? `Closed now - opening hours are ${o.openTime.slice(0, 5)}-${o.closeTime.slice(0, 5)}. You can still book an appointment.` : '';
    $('catalog').innerHTML = (closed ? `<div class="alert alert-warning py-2" id="closedNote"><i class="bi bi-clock"></i> ${SQ.esc(closed)}</div>` : '') + (o.departments.length ? o.departments.map(d => `
      <div class="mb-4"><div class="d-flex justify-content-between align-items-center"><h6 class="mb-0">${SQ.esc(d.name)}</h6>
        <span class="small text-muted-sq"><i class="bi bi-people"></i> ${d.waiting} waiting &middot; <i class="bi bi-person-workspace"></i> ${d.activeCounters} counter(s) open</span></div>
        <div class="small text-muted-sq mb-1">${SQ.esc(d.description || '')}</div>
        ${d.services.map(s => `<div class="svc-row"><div><strong>${SQ.esc(s.name)}</strong><div class="small text-muted-sq">Token prefix ${SQ.esc(s.prefix)} &middot; avg ${s.avgServiceMinutes} min/customer</div></div>
          <div class="text-end text-nowrap"><div class="small">Est. wait <strong>${s.estimatedWaitMinutes} min</strong> ${s.predictionSource ? `<span class="badge text-bg-light border">${s.predictionSource === 'ML' ? 'AI' : 'est.'}</span>` : ''}</div>
          <button class="btn btn-primary btn-sm mt-1" data-take="${s.id}" ${closed ? 'disabled' : ''}><i class="bi bi-ticket-perforated"></i> Get token</button>
          <button class="btn btn-outline-primary btn-sm mt-1" data-book="${s.id}" ${o.active ? '' : 'disabled'} data-name="${SQ.esc(s.name)}"><i class="bi bi-calendar-plus"></i> Book</button></div></div>`).join('')}
      </div>`).join('') : '<div class="text-muted-sq">This organization has not set up any services yet.</div>');
    document.querySelectorAll('[data-take]').forEach(b => b.onclick = () => takeToken(Number(b.dataset.take), b));
    document.querySelectorAll('[data-book]').forEach(b => b.onclick = () => openAppt(Number(b.dataset.book), b.dataset.name));
  } catch (e) { SQ.fail(e); }
}
async function takeToken(serviceId, btn) {
  btn.disabled = true;
  try {
    const t = await SQ.api.post('/api/customer/tokens', { serviceId });
    SQ.toast(`Token ${t.code} created - ${t.peopleAhead} ahead, about ${t.estimatedWaitMinutes} min`, 'success');
    if ('Notification' in window && Notification.permission === 'default') Notification.requestPermission();
    showTab('tMy'); refreshAll();
  } catch (e) { SQ.fail(e); } finally { btn.disabled = false; }
}

// ------------------------------------------------------------------ appointments
const apptModal = new bootstrap.Modal($('apptModal'));
function openAppt(serviceId, name) {
  apptService = serviceId; apptSlot = null; $('apptSvc').textContent = name; $('apptConfirm').disabled = true; $('apptPick').textContent = '';
  $('apptDate').min = SQ.today(); $('apptDate').value = SQ.today(); loadSlots(); apptModal.show();
}
$('apptDate').onchange = loadSlots;
async function loadSlots() {
  try {
    const s = await SQ.api.get(`/api/public/services/${apptService}/slots?date=${$('apptDate').value}`);
    $('slots').innerHTML = s.length ? s.map(x => `<button class="btn ${x.available ? 'btn-outline-primary' : 'btn-outline-secondary'} slot" ${x.available ? '' : 'disabled'} data-start="${x.start}">${x.time}<div class="small">${x.available ? x.remaining + ' left' : 'full'}</div></button>`).join('') : '<div class="text-muted-sq">No slots on this day.</div>';
    document.querySelectorAll('.slot[data-start]').forEach(b => b.onclick = () => {
      document.querySelectorAll('.slot').forEach(x => x.classList.remove('active')); b.classList.add('active');
      apptSlot = b.dataset.start; $('apptPick').textContent = 'Selected: ' + $('apptDate').value + ' ' + apptSlot.slice(11, 16); $('apptConfirm').disabled = false;
    });
  } catch (e) { SQ.fail(e); }
}
$('apptConfirm').onclick = async () => {
  try { await SQ.api.post('/api/customer/appointments', { serviceId: apptService, slotStart: apptSlot }); apptModal.hide(); SQ.toast('Appointment booked', 'success'); loadAppts(); loadNotifs(); }
  catch (e) { SQ.fail(e); loadSlots(); }
};
async function loadAppts() {
  try {
    const l = await SQ.api.get('/api/customer/appointments');
    $('apptRows').innerHTML = l.length ? l.map(a => `<tr><td>${SQ.fmt(a.slotStart)}</td><td>${SQ.esc(a.orgName)}${a.branchName ? ' - ' + SQ.esc(a.branchName) : ''}</td><td>${SQ.esc(a.serviceName)}</td><td>${SQ.badge(a.status)} ${a.tokenCode ? SQ.esc(a.tokenCode) : ''}</td>
      <td class="text-end">${a.status === 'BOOKED' ? `<button class="btn btn-sm btn-success" data-ci="${a.id}">Check in</button> <button class="btn btn-sm btn-outline-danger" data-ac="${a.id}">Cancel</button>` : ''}</td></tr>`).join('') : '<tr><td colspan="5" class="text-center text-muted-sq py-4">No appointments yet</td></tr>';
    document.querySelectorAll('[data-ci]').forEach(b => b.onclick = async () => { try { const t = await SQ.api.post(`/api/customer/appointments/${b.dataset.ci}/checkin`); SQ.toast(`Checked in - priority token ${t.code}`, 'success'); loadAppts(); showTab('tMy'); refreshAll(); } catch (e) { SQ.fail(e); } });
    document.querySelectorAll('[data-ac]').forEach(b => b.onclick = async () => { if (!confirm('Cancel this appointment?')) return; try { await SQ.api.post(`/api/customer/appointments/${b.dataset.ac}/cancel`); loadAppts(); } catch (e) { SQ.fail(e); } });
  } catch (e) { SQ.fail(e); }
}

// ------------------------------------------------------------------ history & feedback
async function loadHistory() {
  const h = await loadRateBanner();
  $('histRows').innerHTML = h.length ? h.map(t => `<tr><td>${SQ.fmt(t.createdAt)}</td><td><strong>${SQ.esc(t.code)}</strong></td><td>${SQ.esc(t.orgName)}${t.branchName ? ' - ' + SQ.esc(t.branchName) : ''}</td><td>${SQ.esc(t.serviceName)}</td><td>${SQ.badge(t.status)}</td>
    <td class="text-end">${t.status === 'COMPLETED' ? (t.feedbackGiven ? '<span class="text-muted-sq small">Rated</span>' : `<button class="btn btn-sm btn-outline-primary" data-rate="${t.id}" data-code="${SQ.esc(t.code)}">Rate</button>`) : ''}</td></tr>`).join('') : '<tr><td colspan="6" class="text-center text-muted-sq py-4">No past tokens</td></tr>';
  document.querySelectorAll('#histRows [data-rate]').forEach(b => b.onclick = () => openFeedback(b.dataset.rate, b.dataset.code));
}
const fbModal = new bootstrap.Modal($('fbModal'));
document.querySelectorAll('.stars').forEach(box => {
  box.innerHTML = [1, 2, 3, 4, 5].map(i => `<i class="bi bi-star-fill star" data-v="${i}"></i>`).join(' ');
  box.querySelectorAll('.star').forEach(s => s.onclick = () => { ratings[box.dataset.k] = Number(s.dataset.v); box.querySelectorAll('.star').forEach(x => x.classList.toggle('on', Number(x.dataset.v) <= ratings[box.dataset.k])); });
});
function openFeedback(id, code) {
  fbToken = id; $('fbCode').textContent = code; $('fbComment').value = '';
  ['serviceQuality', 'waitingExperience', 'staffBehaviour'].forEach(k => ratings[k] = 0);
  document.querySelectorAll('.star').forEach(x => x.classList.remove('on')); fbModal.show();
}
$('fbSubmit').onclick = async () => {
  if (!ratings.serviceQuality || !ratings.waitingExperience || !ratings.staffBehaviour) return SQ.toast('Please give all three ratings', 'warning');
  try { await SQ.api.post(`/api/customer/tokens/${fbToken}/feedback`, { ...ratings, comment: $('fbComment').value }); fbModal.hide(); SQ.toast('Thank you for your feedback!', 'success'); loadHistory(); } catch (e) { SQ.fail(e); }
};

// ------------------------------------------------------------------ boot
function showTab(id) { new bootstrap.Tab(document.querySelector(`#mainTabs a[href="#${id}"]`)).show(); }
document.querySelectorAll('#mainTabs a').forEach(a => a.addEventListener('shown.bs.tab', () => {
  const id = a.getAttribute('href'); if (id === '#tGet') loadOrgs().then(loadBranches); if (id === '#tAppt') loadAppts(); if (id === '#tHist') loadHistory(); if (id === '#tMy') { loadActive(); loadRateBanner(); }
}));
function refreshAll() { loadActive(); loadRateBanner(); loadNotifs(); if (selectedBranch) loadCatalog(); }
refreshAll();
/** Opened from a branch QR code: go straight to that branch's services. */
async function openScannedBranch() {
  const q = me.stub ? '' : SQ.branchQuery(); if (!q) return loadOrgs();
  history.replaceState(null, '', location.pathname);
  try {
    const b = await SQ.api.get('/api/public/branches/' + q.split('=')[1]);
    selectedOrg = b.orgId; selectedBranch = b.id;
    if (!b.active) SQ.toast(`${b.name} is not accepting customers`, 'warning');
    showTab('tGet');
  } catch (e) { SQ.toast('This QR code does not match any branch', 'warning'); loadOrgs(); }
}
openScannedBranch();
setInterval(() => { if (!document.hidden) { loadActive(); } }, 15000);   // safety net if the WebSocket drops
