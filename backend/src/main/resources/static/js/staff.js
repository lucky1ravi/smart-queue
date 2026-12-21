const me = SQ.requireRole('STAFF');
const $ = id => document.getElementById(id);
let state = null, ws = null, busy = false;

async function load() {
  try {
    state = await SQ.api.get('/api/staff/counter'); render();
    if (!ws && me.orgId) ws = SQ.connect({ topics: [`/topic/org/${me.orgId}/queue`], onEvent: () => { if (!busy) load(); },
      onStatus: ok => { $('wsDot').innerHTML = `<i class="bi bi-circle-fill ${ok ? 'text-success' : 'text-secondary'}"></i> ${ok ? 'live' : 'offline'}`; } });
  } catch (e) { $('noCounter').textContent = e.message; $('noCounter').classList.remove('d-none'); $('app').classList.add('d-none'); }
}

function render() {
  $('noCounter').classList.add('d-none'); $('app').classList.remove('d-none');
  const c = state.counter;
  $('counterTitle').textContent = 'COUNTER ' + String(c.number).padStart(2, '0') + (c.active ? '' : ' (CLOSED)');
  $('deptName').textContent = state.branch + ' · ' + c.department;
  const cur = state.current;
  $('curCode').textContent = cur ? cur.code : '-';
  $('curInfo').textContent = cur ? `${cur.serviceName} - ${cur.customerName} - ${cur.status === 'CALLED' ? 'waiting for customer' : 'in service'}` : 'No customer at the counter';
  $('nextCode').textContent = state.next ? state.next.code : '-';
  $('waitCount').textContent = state.waitingCount;
  $('btnNext').classList.toggle('d-none', !!cur); $('btnNext').disabled = !state.next || !c.active;
  $('curActions').classList.toggle('d-none', !cur);
  if (cur) { $('btnStart').disabled = cur.status !== 'CALLED'; }
  $('xferSvc').innerHTML = state.services.map(s => `<option value="${s.id}">${SQ.esc(s.department)} - ${SQ.esc(s.name)}</option>`).join('');
  $('stServed').textContent = state.stats.servedToday; $('stAvg').textContent = state.stats.avgServiceMinutes;
  $('waitRows').innerHTML = state.waiting.length ? state.waiting.map((t, i) => `<tr><td>${i + 1}</td><td><strong>${SQ.esc(t.code)}</strong> ${t.priority ? '<span class="badge text-bg-warning" title="Appointment">PRIORITY</span>' : ''}</td><td>${SQ.esc(t.serviceName)}</td><td>${SQ.esc(t.customerName)}</td><td>${t.waitedMinutes} min</td></tr>`).join('')
    : '<tr><td colspan="5" class="text-center text-muted-sq py-3">Nobody is waiting</td></tr>';
  $('heldRows').innerHTML = state.held.length ? state.held.map(t => `<tr><td><strong>${SQ.esc(t.code)}</strong></td><td>${SQ.badge(t.status)}</td><td>${SQ.esc(t.customerName)}</td><td class="text-end"><button class="btn btn-sm btn-outline-primary" data-recall="${t.id}">Re-queue</button></td></tr>`).join('')
    : '<tr><td class="text-center text-muted-sq py-3">Nothing on hold</td></tr>';
  $('histRows').innerHTML = state.history.length ? state.history.map(t => `<tr><td>${SQ.hm(t.createdAt)}</td><td><strong>${SQ.esc(t.code)}</strong></td><td>${SQ.esc(t.serviceName)}</td><td>${SQ.esc(t.customerName)}</td><td>${SQ.badge(t.status)}</td></tr>`).join('')
    : '<tr><td class="text-center text-muted-sq py-3">No history yet</td></tr>';
  document.querySelectorAll('[data-recall]').forEach(b => b.onclick = () => act(`/api/staff/tokens/${b.dataset.recall}/recall`, 'Token is back in the queue'));
}

async function act(path, okMsg, body) {
  if (busy) return; busy = true;
  try { state = await SQ.api.post(path, body); render(); if (okMsg) SQ.toast(okMsg, 'success', 2500); } catch (e) { SQ.fail(e); load(); } finally { busy = false; }
}
const cur = () => state.current.id;
$('btnNext').onclick = () => act('/api/staff/counter/call-next', null);
$('btnStart').onclick = () => act(`/api/staff/tokens/${cur()}/start`, 'Service started');
$('btnComplete').onclick = () => act(`/api/staff/tokens/${cur()}/complete`, 'Service completed');
$('btnHold').onclick = () => act(`/api/staff/tokens/${cur()}/hold`, 'Token put on hold');
$('btnSkip').onclick = () => { if (confirm('Skip this token? The customer did not show up.')) act(`/api/staff/tokens/${cur()}/skip`, 'Token skipped'); };
$('btnRecall').onclick = () => act(`/api/staff/tokens/${cur()}/recall`, 'Customer re-notified');
$('btnTransfer').onclick = () => act(`/api/staff/tokens/${cur()}/transfer`, 'Token transferred', { serviceId: Number($('xferSvc').value) });
load(); setInterval(() => { if (!document.hidden && !busy) load(); }, 15000);
