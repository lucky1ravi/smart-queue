const me = SQ.requireRole('ADMIN');
const $ = id => document.getElementById(id);
const E = SQ.esc, api = SQ.api;
let current = 'dashboard', charts = [], refreshTimer = null, cache = {};
let branchList = [];
/** query-string suffix for the selected branch filter ('' = all branches) */
const bq = (sep = '?') => cache.branch ? `${sep}branchId=${cache.branch}` : '';
const branchName = id => (branchList.find(b => b.id == id) || {}).name || '';
function updateBoardLink() { const id = cache.branch || (branchList[0] || {}).id; $('boardLink').href = id ? 'board.html?branch=' + id : '#'; }
async function loadBranches() {
  branchList = await api.get('/api/admin/branches');
  $('branchSel').innerHTML = (branchList.length > 1 ? '<option value="">All branches</option>' : '') + branchList.map(b => `<option value="${b.id}" ${cache.branch == b.id ? 'selected' : ''}>${E(b.name)}${b.active ? '' : ' (inactive)'}</option>`).join('');
  if (branchList.length <= 1) cache.branch = ''; $('branchSel').classList.toggle('d-none', branchList.length <= 1);
  updateBoardLink();
}
$('branchSel').onchange = () => { cache.branch = $('branchSel').value; updateBoardLink(); render().catch(SQ.fail); };

// ------------------------------------------------------------------ small UI toolkit
const modal = new bootstrap.Modal($('formModal'));
/** Opens a modal form. fields: [{k,label,type='text'|'number'|'select'|'checkbox'|'password'|'time',options:[{v,t}],value,required,hint}] */
function form(title, fields, onSubmit) {
  $('mTitle').textContent = title;
  $('mBody').innerHTML = fields.map(f => {
    const id = 'f_' + f.k, val = f.value ?? '';
    if (f.type === 'select') return `<div class="mb-3"><label class="form-label">${E(f.label)}</label><select id="${id}" class="form-select">${f.options.map(o => `<option value="${E(o.v)}" ${String(o.v) === String(val) ? 'selected' : ''}>${E(o.t)}</option>`).join('')}</select></div>`;
    if (f.type === 'checkbox') return `<div class="form-check mb-3"><input class="form-check-input" type="checkbox" id="${id}" ${val ? 'checked' : ''}><label class="form-check-label" for="${id}">${E(f.label)}</label></div>`;
    return `<div class="mb-3"><label class="form-label">${E(f.label)}</label><input id="${id}" class="form-control" type="${f.type || 'text'}" value="${E(val)}" ${f.required ? 'required' : ''} ${f.step ? `step="${f.step}"` : ''} ${f.min !== undefined ? `min="${f.min}"` : ''} ${f.max !== undefined ? `max="${f.max}"` : ''}>${f.hint ? `<div class="form-text">${E(f.hint)}</div>` : ''}</div>`;
  }).join('');
  $('mForm').onsubmit = async e => {
    e.preventDefault();
    const out = {};
    fields.forEach(f => { const el = $('f_' + f.k); out[f.k] = f.type === 'checkbox' ? el.checked : f.type === 'number' ? (el.value === '' ? null : Number(el.value)) : (el.value === '' ? null : el.value); });
    try { await onSubmit(out); modal.hide(); } catch (err) { SQ.fail(err); }
  };
  modal.show();
}
function table(heads, rows, empty = 'Nothing here yet') {
  return `<div class="table-responsive"><table class="table table-sm table-hover align-middle mb-0"><thead><tr>${heads.map(h => `<th>${h}</th>`).join('')}</tr></thead><tbody>${rows.length ? rows.join('') : `<tr><td colspan="${heads.length}" class="text-center text-muted-sq py-4">${empty}</td></tr>`}</tbody></table></div>`;
}
const card = (title, body, right = '') => `<div class="card mb-4"><div class="card-header d-flex justify-content-between align-items-center"><span>${title}</span><span>${right}</span></div><div class="card-body ${body.startsWith('<div class="table') ? 'p-0' : ''}">${body}</div></div>`;
const yes = (b, t = 'Yes', f = 'No') => b ? `<span class="badge text-bg-success">${t}</span>` : `<span class="badge text-bg-secondary">${f}</span>`;
const confirmDo = (msg, fn) => { if (confirm(msg)) fn().catch(SQ.fail); };

// ------------------------------------------------------------------ navigation
document.querySelectorAll('#menu a').forEach(a => a.onclick = () => go(a.dataset.v));
function go(v) {
  current = v; document.querySelectorAll('#menu a').forEach(a => a.classList.toggle('active', a.dataset.v === v));
  charts.forEach(c => c.destroy()); charts = [];
  render().catch(SQ.fail);
}
const views = { dashboard, queues, branches, departments, services, counters, staff, appointments, customers, feedback, settings };
const render = () => views[current]();

// ------------------------------------------------------------------ dashboard
const KPI = [['k1', 'customersToday', 'Customers today', 'bi-people'], ['k2', 'currentlyWaiting', 'Currently waiting', 'bi-hourglass-split'], ['k3', 'completed', 'Completed', 'bi-check2-circle'],
  ['k4', 'cancelled', 'Cancelled', 'bi-x-circle'], ['k5', 'activeCounters', 'Active counters', 'bi-person-workspace'], ['k6', 'avgWaitMinutes', 'Avg waiting (min)', 'bi-clock'],
  ['k7', 'avgServiceMinutes', 'Avg service (min)', 'bi-stopwatch'], ['k8', 'peakHour', 'Peak hour', 'bi-graph-up-arrow']];
const PALETTE = ['#4f46e5', '#0ea5e9', '#16a34a', '#f59e0b', '#ef4444', '#8b5cf6'];

async function dashboard() {
  const [s, ch, peak, reco, cmp] = await Promise.all([api.get('/api/admin/analytics/summary' + bq()), api.get('/api/admin/analytics/charts?days=14' + bq('&')), api.get('/api/admin/analytics/peak-hours' + bq()), api.get('/api/admin/analytics/recommendations' + bq()),
    !cache.branch && branchList.length > 1 ? api.get('/api/admin/analytics/branches') : Promise.resolve(null)]);
  if (current !== 'dashboard') return;
  $('view').innerHTML = `
    <div class="row g-3 mb-4">${KPI.map(([c, k, l, i]) => `<div class="col-6 col-md-3"><div class="kpi ${c}"><div class="d-flex justify-content-between"><div class="v">${E(s[k])}</div><i class="bi ${i} fs-3 opacity-75"></i></div><div class="l">${l}</div></div></div>`).join('')}</div>
    ${cmp ? card('<i class="bi bi-geo-alt"></i> Branch comparison', table(['Branch', 'Customers today', 'Waiting now', 'Open counters', 'Avg wait (7d, min)', 'Customers (7d)', 'Rating'], cmp.map(b => `<tr><td><strong>${E(b.name)}</strong> ${b.active ? '' : '<span class="badge text-bg-secondary">inactive</span>'}</td><td>${b.customersToday}</td><td>${b.waitingNow}</td><td>${b.activeCounters}</td><td>${b.avgWait7d}</td><td>${b.customers7d}</td><td>${b.rating ? stars(b.rating) + ' ' + b.rating : '-'}</td></tr>`))) : ''}
    <div class="mb-3 text-muted-sq"><i class="bi bi-exclamation-diamond"></i> Longest queue right now: <strong>${E(s.longestQueue)}</strong></div>
    ${reco.length ? card('<i class="bi bi-lightbulb"></i> Smart counter recommendations', reco.map(r => `<div class="alert alert-${r.severity === 'CRITICAL' ? 'danger' : 'warning'} d-flex justify-content-between align-items-center mb-2">
        <div><strong>${E(r.title)}</strong><br>${E(r.message)} <strong>Recommendation: ${E(r.recommendation)}</strong></div>
        ${r.counterId ? `<button class="btn btn-sm btn-dark" data-open="${r.counterId}">Open counter</button>` : '<button class="btn btn-sm btn-outline-dark" data-goto-counters>Go to counters</button>'}</div>`).join('')) :
      `<div class="alert alert-success"><i class="bi bi-check-circle"></i> Queues are healthy - no counter changes recommended.</div>`}
    <div class="row g-4">
      <div class="col-lg-6">${card('Customers per hour (today)', '<div class="chart-box"><canvas id="c1"></canvas></div>')}</div>
      <div class="col-lg-6">${card('Average waiting time per hour (min)', '<div class="chart-box"><canvas id="c2"></canvas></div>')}</div>
      <div class="col-lg-6">${card('Daily customer traffic (14 days)', '<div class="chart-box"><canvas id="c3"></canvas></div>')}</div>
      <div class="col-lg-6">${card('Current queue length by department', '<div class="chart-box"><canvas id="c4"></canvas></div>')}</div>
      <div class="col-lg-6">${card('Counter utilization today (%)', '<div class="chart-box"><canvas id="c5"></canvas></div>')}</div>
      <div class="col-lg-6">${card('Completed vs cancelled (14 days)', '<div class="chart-box"><canvas id="c6"></canvas></div>')}</div>
      <div class="col-12">${card('<i class="bi bi-cpu"></i> Peak hours (28-day average)', `<div class="row g-2">${peak.map(p => `<div class="col-12 col-md-6"><div class="d-flex align-items-center gap-2"><div style="width:60px">${E(p.label)}</div>
        <div class="peak-bar flex-grow-1"><span class="lvl-${p.level}" style="width:${Math.max(4, p.avgCustomers / Math.max(...peak.map(x => x.avgCustomers), 1) * 100)}%"></span></div>
        <div style="width:130px" class="small">${p.avgCustomers} avg &middot; <strong>${p.level.replace('_', ' ')}</strong></div></div></div>`).join('')}</div>`)}</div>
    </div>`;
  document.querySelectorAll('[data-goto-counters]').forEach(b => b.onclick = () => go('counters'));
  document.querySelectorAll('[data-open]').forEach(b => b.onclick = async () => { try { await api.post(`/api/admin/counters/${b.dataset.open}/toggle?active=true`); SQ.toast('Counter opened', 'success'); dashboard(); } catch (e) { SQ.fail(e); } });
  const mk = (id, type, labels, datasets, opts = {}) => charts.push(new Chart($(id), { type, data: { labels, datasets }, options: { responsive: true, maintainAspectRatio: false, plugins: { legend: { display: datasets.length > 1 || type === 'doughnut' } }, ...opts } }));
  mk('c1', 'bar', ch.customersPerHour.map(x => x.label), [{ label: 'Customers', data: ch.customersPerHour.map(x => x.count), backgroundColor: PALETTE[0], borderRadius: 6 }], { scales: { y: { beginAtZero: true, ticks: { precision: 0 } } } });
  mk('c2', 'line', ch.avgWaitPerHour.map(x => x.label), [{ label: 'Avg wait (min)', data: ch.avgWaitPerHour.map(x => x.avgWait), borderColor: PALETTE[3], backgroundColor: 'rgba(245,158,11,.15)', fill: true, tension: .3 }], { scales: { y: { beginAtZero: true } } });
  mk('c3', 'line', ch.dailyTraffic.map(x => x.date.slice(5)), [{ label: 'Customers', data: ch.dailyTraffic.map(x => x.count), borderColor: PALETTE[1], backgroundColor: 'rgba(14,165,233,.15)', fill: true, tension: .3 }]);
  mk('c4', 'bar', ch.queueLength.map(x => x.department), [{ label: 'Waiting', data: ch.queueLength.map(x => x.waiting), backgroundColor: PALETTE[4], borderRadius: 6 }], { indexAxis: 'y', scales: { x: { beginAtZero: true, ticks: { precision: 0 } } } });
  mk('c5', 'bar', ch.counterUtilization.map(x => x.counter), [{ label: 'Utilization %', data: ch.counterUtilization.map(x => x.utilization), backgroundColor: PALETTE[2], borderRadius: 6 }], { scales: { y: { max: 100, beginAtZero: true } } });
  mk('c6', 'doughnut', ['Completed', 'Cancelled'], [{ data: [ch.completedVsCancelled.completed, ch.completedVsCancelled.cancelled], backgroundColor: [PALETTE[2], PALETTE[4]] }]);
}

// ------------------------------------------------------------------ live queues
async function queues() {
  const q = await api.get('/api/admin/queues' + bq()); if (current !== 'queues') return;
  $('view').innerHTML = `<div class="d-flex justify-content-between align-items-center mb-3"><h4 class="mb-0">Live queues</h4>
      <div><button class="btn btn-outline-primary btn-sm" id="demoBtn"><i class="bi bi-magic"></i> Simulate 10 walk-ins (demo)</button></div></div>` +
    (q.length ? q.map(d => card(`${E(d.department)} <span class="badge text-bg-light text-dark ms-2">${d.activeCounters} counter(s) open</span>`,
      `<div class="row g-3"><div class="col-lg-7"><div class="fw-semibold mb-1">Waiting (${d.waiting.length})</div>${table(['#', 'Token', 'Service', 'Customer', 'Waited', ''], d.waiting.map((t, i) => `<tr><td>${i + 1}</td><td><strong>${E(t.code)}</strong> ${t.priority ? '<span class="badge text-bg-warning">PRIORITY</span>' : ''}</td><td>${E(t.serviceName)}</td><td>${E(t.customerName)}</td><td>${t.waitedMinutes} min</td><td class="text-end"><button class="btn btn-sm btn-outline-danger" data-cancel="${t.id}">Cancel</button></td></tr>`), 'Nobody waiting')}</div>
      <div class="col-lg-5"><div class="fw-semibold mb-1">At counters</div>${table(['Token', 'Counter', 'Status'], d.atCounter.map(t => `<tr><td><strong>${E(t.code)}</strong> ${E(t.customerName)}</td><td>${t.counterNumber}</td><td>${SQ.badge(t.status)}</td></tr>`), 'No one at a counter')}
      <div class="fw-semibold mt-3 mb-1">On hold (${d.held.length})</div>${table(['Token', 'Customer'], d.held.map(t => `<tr><td><strong>${E(t.code)}</strong></td><td>${E(t.customerName)}</td></tr>`), 'None')}</div></div>`)).join('') : '<div class="alert alert-info">Create departments first.</div>');
  document.querySelectorAll('[data-cancel]').forEach(b => b.onclick = () => confirmDo('Cancel this token?', async () => { await api.post(`/api/admin/tokens/${b.dataset.cancel}/cancel`); queues(); }));
  const d = $('demoBtn'); if (d) d.onclick = async () => { try { const r = await api.post('/api/admin/demo/traffic?count=10'); SQ.toast(`${r.created} demo customers joined the queues`, 'success'); queues(); } catch (e) { SQ.fail(e); } };
}

// ------------------------------------------------------------------ branch QR poster
const qrModal = new bootstrap.Modal($('qrModal'));
let qrBranch = null;
function showQr(b) { qrBranch = b; $('qrBase').value = localStorage.getItem('sq_public_url') || location.origin; drawQr(); qrModal.show(); }
function drawQr() {
  let base; try { base = new URL($('qrBase').value.trim()); } catch { base = null; }
  const ok = base && /^https?:$/.test(base.protocol);
  $('qrPrint').disabled = !ok; $('qrHint').classList.toggle('d-none', !ok || !['localhost', '127.0.0.1', '[::1]'].includes(base.hostname));
  if (!ok) { $('qrPoster').innerHTML = '<div class="text-danger py-4">Enter a full address such as http://192.168.1.20:8080</div>'; return; }
  const link = `${base.origin}/customer.html?branch=${qrBranch.id}`, qr = qrcode(0, 'M'); qr.addData(link); qr.make();
  $('qrPoster').innerHTML = `<h3 class="mb-0">${E(me.orgName)}</h3><div class="mb-2">${E(qrBranch.name)}</div><div class="qr-box" data-link="${E(link)}">${qr.createSvgTag({ cellSize: 6, margin: 24, scalable: true })}</div>
    <div class="fw-semibold">Scan to join the queue</div><div class="small text-break">${E(link)}</div>`;
}
$('qrBase').oninput = drawQr;
$('qrBase').onchange = () => { if (!$('qrPrint').disabled) localStorage.setItem('sq_public_url', $('qrBase').value.trim()); };
$('qrPrint').onclick = () => SQ.printHtml($('qrPoster').innerHTML);

// ------------------------------------------------------------------ branches
async function branches() {
  await loadBranches(); const l = branchList; if (current !== 'branches') return;
  $('view').innerHTML = card('Branches', table(['Branch', 'Address', 'Phone', 'Hours', 'Location', 'Departments', 'Counters', 'Active', ''], l.map(b => `<tr><td><strong>${E(b.name)}</strong></td><td>${E(b.address || '')}</td><td>${E(b.phone || '')}</td><td>${E(b.openTime)}-${E(b.closeTime)}</td>
      <td>${b.latitude != null ? `<a target="_blank" rel="noopener" href="https://www.openstreetmap.org/?mlat=${b.latitude}&mlon=${b.longitude}#map=15/${b.latitude}/${b.longitude}">${b.latitude.toFixed(3)}, ${b.longitude.toFixed(3)}</a>` : '<span class="text-muted-sq">not set</span>'}</td>
      <td>${b.departments}</td><td>${b.counters}</td><td>${yes(b.active)}</td><td class="text-end text-nowrap"><button class="btn btn-sm btn-outline-secondary" data-qr="${b.id}"><i class="bi bi-qr-code"></i> QR</button> <button class="btn btn-sm btn-outline-primary" data-e="${b.id}">Edit</button> <button class="btn btn-sm btn-outline-danger" data-d="${b.id}">Delete</button></td></tr>`)),
    '<button class="btn btn-primary btn-sm" id="add">+ Add branch</button>') +
    '<p class="small text-muted-sq">Each branch has its own departments, counters, staff, queues, opening hours and analytics. Latitude/longitude let customers find the <strong>nearest branch</strong> (no map API key needed - OpenStreetMap links are used for viewing).</p>';
  const f = b => [{ k: 'name', label: 'Branch name', required: true, value: b?.name }, { k: 'address', label: 'Address', value: b?.address }, { k: 'phone', label: 'Phone', value: b?.phone },
    { k: 'latitude', label: 'Latitude (optional)', type: 'number', step: 'any', value: b?.latitude, hint: 'e.g. 12.9716 - right-click a place in Google/OpenStreetMap maps to copy coordinates' }, { k: 'longitude', label: 'Longitude (optional)', type: 'number', step: 'any', value: b?.longitude },
    { k: 'openTime', label: 'Opens', type: 'time', value: b?.openTime ?? '09:00' }, { k: 'closeTime', label: 'Closes', type: 'time', value: b?.closeTime ?? '17:00' }, { k: 'active', label: 'Active (visible to customers)', type: 'checkbox', value: b ? b.active : true }];
  document.querySelectorAll('[data-qr]').forEach(x => x.onclick = () => showQr(l.find(y => y.id == x.dataset.qr)));
  $('add').onclick = () => form('Add branch', f(), async v => { await api.post('/api/admin/branches', v); branches(); });
  document.querySelectorAll('[data-e]').forEach(x => x.onclick = () => { const b = l.find(y => y.id == x.dataset.e); form('Edit branch', f(b), async v => { await api.put('/api/admin/branches/' + b.id, v); branches(); }); });
  document.querySelectorAll('[data-d]').forEach(x => x.onclick = () => confirmDo('Delete this branch?', async () => { await api.del('/api/admin/branches/' + x.dataset.d); cache.branch = ''; branches(); }));
}

// ------------------------------------------------------------------ departments
async function departments() {
  const l = await api.get('/api/admin/departments' + bq()); if (current !== 'departments') return;
  $('view').innerHTML = card('Departments', table(['Name', 'Branch', 'Description', ''], l.map(d => `<tr><td><strong>${E(d.name)}</strong></td><td>${E(d.branchName)}</td><td>${E(d.description)}</td><td class="text-end"><button class="btn btn-sm btn-outline-primary" data-e="${d.id}">Edit</button> <button class="btn btn-sm btn-outline-danger" data-d="${d.id}">Delete</button></td></tr>`), 'No departments yet - add your first one'), '<button class="btn btn-primary btn-sm" id="add">+ Add department</button>');
  const f = d => [...(d ? [] : [{ k: 'branchId', label: 'Branch', type: 'select', value: cache.branch || branchList[0]?.id, options: branchList.map(b => ({ v: b.id, t: b.name })) }]), { k: 'name', label: 'Name', required: true, value: d?.name }, { k: 'description', label: 'Description', value: d?.description }];
  $('add').onclick = () => form('Add department', f(), async v => { await api.post('/api/admin/departments', { ...v, branchId: v.branchId ? Number(v.branchId) : null }); departments(); });
  document.querySelectorAll('[data-e]').forEach(b => b.onclick = () => { const d = l.find(x => x.id == b.dataset.e); form('Edit department', f(d), async v => { await api.put('/api/admin/departments/' + d.id, { ...v, branchId: d.branchId }); departments(); }); });
  document.querySelectorAll('[data-d]').forEach(b => b.onclick = () => confirmDo('Delete this department?', async () => { await api.del('/api/admin/departments/' + b.dataset.d); departments(); }));
}

// ------------------------------------------------------------------ services
async function services() {
  const [l, d] = await Promise.all([api.get('/api/admin/services' + bq()), api.get('/api/admin/departments')]); if (current !== 'services') return;
  $('view').innerHTML = card('Services', table(['Service', 'Branch / department', 'Token prefix', 'Avg min', 'Appointment slots', 'Active', ''], l.map(s => `<tr><td><strong>${E(s.name)}</strong></td><td>${E(s.branchName)} / ${E(s.departmentName)}</td><td>${E(s.prefix)}</td><td>${s.defaultServiceMinutes}</td><td>${s.slotMinutes} min x ${s.slotCapacity}</td><td>${yes(s.active)}</td>
      <td class="text-end"><button class="btn btn-sm btn-outline-primary" data-e="${s.id}">Edit</button> <button class="btn btn-sm btn-outline-danger" data-d="${s.id}">Delete</button></td></tr>`), 'No services yet'),
    d.length ? '<button class="btn btn-primary btn-sm" id="add">+ Add service</button>' : '<span class="text-danger small">Add a department first</span>');
  const f = s => [{ k: 'departmentId', label: 'Department', type: 'select', value: s?.departmentId, options: d.filter(x => !cache.branch || x.branchId == cache.branch || x.id === s?.departmentId).map(x => ({ v: x.id, t: x.name + ' - ' + x.branchName })) },
    { k: 'name', label: 'Service name', required: true, value: s?.name }, { k: 'prefix', label: 'Token prefix (1-3 letters)', required: true, value: s?.prefix ?? 'A', hint: 'Tokens look like A-57' },
    { k: 'defaultServiceMinutes', label: 'Typical service time (minutes)', type: 'number', min: 1, value: s?.defaultServiceMinutes ?? 6, hint: 'Used until real history is available' },
    { k: 'slotMinutes', label: 'Appointment slot length (minutes)', type: 'number', min: 5, value: s?.slotMinutes ?? 30 }, { k: 'slotCapacity', label: 'Appointments per slot', type: 'number', min: 1, value: s?.slotCapacity ?? 2 },
    { k: 'active', label: 'Active (customers can take tokens)', type: 'checkbox', value: s ? s.active : true }];
  const fix = v => ({ ...v, departmentId: Number(v.departmentId) });
  if ($('add')) $('add').onclick = () => form('Add service', f(), async v => { await api.post('/api/admin/services', fix(v)); services(); });
  document.querySelectorAll('[data-e]').forEach(b => b.onclick = () => { const s = l.find(x => x.id == b.dataset.e); form('Edit service', f(s), async v => { await api.put('/api/admin/services/' + s.id, fix(v)); services(); }); });
  document.querySelectorAll('[data-d]').forEach(b => b.onclick = () => confirmDo('Delete this service?', async () => { const r = await api.del('/api/admin/services/' + b.dataset.d); if (r.message) SQ.toast(r.message, 'warning'); services(); }));
}

// ------------------------------------------------------------------ counters
async function counters() {
  const [l, d, st] = await Promise.all([api.get('/api/admin/counters' + bq()), api.get('/api/admin/departments'), api.get('/api/admin/staff')]); if (current !== 'counters') return;
  $('view').innerHTML = card('Counters', table(['Counter', 'Branch', 'Department', 'Staff', 'Status', ''], l.map(c => `<tr><td><strong>Counter ${c.number}</strong> ${E(c.name && c.name !== 'Counter ' + c.number ? c.name : '')}</td><td>${E(c.branchName)}</td><td>${E(c.departmentName)}</td><td>${E(c.staffName || '-')}</td>
      <td>${c.operational ? '<span class="badge text-bg-success">Open</span>' : c.active ? '<span class="badge text-bg-warning">No staff</span>' : '<span class="badge text-bg-secondary">Closed</span>'}</td>
      <td class="text-end"><button class="btn btn-sm btn-outline-${c.active ? 'warning' : 'success'}" data-t="${c.id}">${c.active ? 'Deactivate' : 'Activate'}</button> <button class="btn btn-sm btn-outline-primary" data-e="${c.id}">Edit / assign</button> <button class="btn btn-sm btn-outline-danger" data-d="${c.id}">Delete</button></td></tr>`), 'No counters yet'), '<button class="btn btn-primary btn-sm" id="add">+ Add counter</button>');
  const f = c => [{ k: 'branchId', label: 'Branch', type: 'select', value: c?.branchId ?? (cache.branch || branchList[0]?.id), options: branchList.map(b => ({ v: b.id, t: b.name })) },
    { k: 'number', label: 'Counter number (unique within the branch)', type: 'number', min: 1, required: true, value: c?.number ?? (Math.max(0, ...l.map(x => x.number)) + 1) }, { k: 'name', label: 'Name (optional)', value: c?.name },
    { k: 'departmentId', label: 'Serves department (must be in the same branch)', type: 'select', value: c?.departmentId ?? '', options: [{ v: '', t: 'All departments of the branch' }, ...d.map(x => ({ v: x.id, t: x.name + ' - ' + x.branchName }))] },
    { k: 'staffId', label: 'Assigned staff', type: 'select', value: c?.staffId ?? '', options: [{ v: '', t: '- none -' }, ...st.map(x => ({ v: x.id, t: x.name + (x.counter && x.id !== c?.staffId ? ` (at ${x.counter})` : '') }))] },
    { k: 'active', label: 'Active', type: 'checkbox', value: c ? c.active : true }];
  const fix = v => ({ ...v, branchId: Number(v.branchId), departmentId: v.departmentId ? Number(v.departmentId) : null, staffId: v.staffId ? Number(v.staffId) : null });
  $('add').onclick = () => form('Add counter', f(), async v => { await api.post('/api/admin/counters', fix(v)); counters(); });
  document.querySelectorAll('[data-e]').forEach(b => b.onclick = () => { const c = l.find(x => x.id == b.dataset.e); form('Edit counter', f(c), async v => { await api.put('/api/admin/counters/' + c.id, fix(v)); counters(); }); });
  document.querySelectorAll('[data-t]').forEach(b => b.onclick = async () => { try { await api.post(`/api/admin/counters/${b.dataset.t}/toggle`); counters(); } catch (e) { SQ.fail(e); } });
  document.querySelectorAll('[data-d]').forEach(b => b.onclick = () => confirmDo('Delete this counter?', async () => { const r = await api.del('/api/admin/counters/' + b.dataset.d); if (r.message) SQ.toast(r.message, 'warning'); counters(); }));
}

// ------------------------------------------------------------------ staff
async function staff() {
  const l = await api.get('/api/admin/staff'); if (current !== 'staff') return;
  $('view').innerHTML = card('Staff accounts', table(['Name', 'E-mail', 'Phone', 'Counter', 'Active', ''], l.map(s => `<tr><td><strong>${E(s.name)}</strong></td><td>${E(s.email)}</td><td>${E(s.phone || '')}</td><td>${E(s.counter || '-')}</td><td>${yes(s.active)}</td>
      <td class="text-end"><button class="btn btn-sm btn-outline-primary" data-e="${s.id}">Edit</button> <button class="btn btn-sm btn-outline-danger" data-d="${s.id}">Remove</button></td></tr>`), 'No staff yet'), '<button class="btn btn-primary btn-sm" id="add">+ Add staff</button>');
  const f = s => [{ k: 'name', label: 'Full name', required: true, value: s?.name }, { k: 'email', label: 'E-mail (login)', type: 'email', required: true, value: s?.email }, { k: 'phone', label: 'Phone', value: s?.phone },
    { k: 'password', label: s ? 'New password (leave empty to keep)' : 'Password', type: 'password', required: !s, hint: 'At least 6 characters' }, ...(s ? [{ k: 'active', label: 'Account active', type: 'checkbox', value: s.active }] : [])];
  $('add').onclick = () => form('Add staff member', f(), async v => { await api.post('/api/admin/staff', v); SQ.toast('Staff created. Assign them to a counter under Counters.', 'success'); staff(); });
  document.querySelectorAll('[data-e]').forEach(b => b.onclick = () => { const s = l.find(x => x.id == b.dataset.e); form('Edit staff', f(s), async v => { await api.put('/api/admin/staff/' + s.id, v); staff(); }); });
  document.querySelectorAll('[data-d]').forEach(b => b.onclick = () => confirmDo('Remove this staff member?', async () => { await api.del('/api/admin/staff/' + b.dataset.d); staff(); }));
}

// ------------------------------------------------------------------ appointments
async function appointments() {
  const date = cache.apptDate ?? '';
  const l = await api.get('/api/admin/appointments' + (date ? '?date=' + date : '')); if (current !== 'appointments') return;
  $('view').innerHTML = card('Appointments', table(['When', 'Customer', 'Service', 'Status', ''], l.map(a => `<tr><td>${SQ.fmt(a.slotStart)}</td><td>${E(a.customerName)}</td><td>${E(a.serviceName)}${a.branchName ? ' <span class="text-muted-sq small">@ ' + E(a.branchName) + '</span>' : ''}</td><td>${SQ.badge(a.status)} ${E(a.tokenCode || '')}</td>
      <td class="text-end">${a.status === 'BOOKED' ? `<button class="btn btn-sm btn-outline-danger" data-c="${a.id}">Cancel</button>` : ''}</td></tr>`), 'No appointments'),
    `<input type="date" id="ad" class="form-control form-control-sm d-inline-block" style="width:160px" value="${date}"> <button class="btn btn-sm btn-light" id="all">All</button>`);
  $('ad').onchange = () => { cache.apptDate = $('ad').value; appointments(); }; $('all').onclick = () => { cache.apptDate = ''; appointments(); };
  document.querySelectorAll('[data-c]').forEach(b => b.onclick = () => confirmDo('Cancel this appointment? The customer is notified.', async () => { await api.post(`/api/admin/appointments/${b.dataset.c}/cancel`); appointments(); }));
}

// ------------------------------------------------------------------ customers & feedback
async function customers() {
  const l = await api.get('/api/admin/customers'); if (current !== 'customers') return;
  $('view').innerHTML = card('Customers who used your queues', table(['Name', 'E-mail', 'Phone', 'Visits', 'Completed', 'Cancelled', 'Last visit'], l.map(c => `<tr><td><strong>${E(c.name)}</strong></td><td>${E(c.email)}</td><td>${E(c.phone || '')}</td><td>${c.visits}</td><td>${c.completed}</td><td>${c.cancelled}</td><td>${SQ.fmt(c.lastVisit)}</td></tr>`), 'No customers yet'));
}
const stars = n => `<span class="text-warning">${'&#9733;'.repeat(Math.round(n))}</span><span class="text-secondary opacity-50">${'&#9733;'.repeat(5 - Math.round(n))}</span>`;
async function feedback() {
  const d = await api.get('/api/admin/feedback'); if (current !== 'feedback') return; const s = d.summary;
  $('view').innerHTML = `<div class="row g-3 mb-4">${[['Overall', s.overall], ['Service quality', s.serviceQuality], ['Waiting experience', s.waitingExperience], ['Staff behaviour', s.staffBehaviour]].map(([l, v]) =>
    `<div class="col-6 col-md-3"><div class="card"><div class="card-body text-center"><div class="display-6 fw-bold">${v || '-'}</div>${stars(v)}<div class="small text-muted-sq">${l}</div></div></div></div>`).join('')}</div>` +
    card(`Reviews (${s.count})`, table(['Date', 'Token', 'Service', 'Customer', 'Service', 'Waiting', 'Staff', 'Comment'], d.items.map(f => `<tr><td>${SQ.fmt(f.createdAt)}</td><td>${E(f.tokenCode)}</td><td>${E(f.service)}</td><td>${E(f.customer)}</td><td>${stars(f.serviceQuality)}</td><td>${stars(f.waitingExperience)}</td><td>${stars(f.staffBehaviour)}</td><td>${E(f.comment)}</td></tr>`), 'No feedback yet'));
}

// ------------------------------------------------------------------ settings & AI
async function settings() {
  const o = await api.get('/api/admin/organization'); if (current !== 'settings') return;
  $('view').innerHTML = `<div class="row g-4"><div class="col-lg-7">${card('Organization profile &amp; queue rules', `<form id="orgForm"><div class="row g-3">
      <div class="col-md-8"><label class="form-label">Name</label><input class="form-control" id="s_name" value="${E(o.name)}" required></div>
      <div class="col-md-4"><label class="form-label">Type</label><input class="form-control" id="s_type" value="${E(o.type || '')}"></div>
      <div class="col-md-8"><label class="form-label">Address</label><input class="form-control" id="s_addr" value="${E(o.address || '')}"></div>
      <div class="col-md-4"><label class="form-label">Phone</label><input class="form-control" id="s_phone" value="${E(o.phone || '')}"></div>
      <div class="col-md-6"><label class="form-label">Default opening time <span class="text-muted-sq small">(for new branches)</span></label><input type="time" class="form-control" id="s_open" value="${E(o.openTime)}"></div>
      <div class="col-md-6"><label class="form-label">Default closing time</label><input type="time" class="form-control" id="s_close" value="${E(o.closeTime)}"></div>
      <div class="col-12"><hr class="my-1"><div class="fw-semibold">Queue rules</div></div>
      <div class="col-md-4"><label class="form-label">"Approaching" alert at</label><input type="number" min="0" class="form-control" id="s_thr" value="${o.approachingThreshold}"><div class="form-text">people ahead</div></div>
      <div class="col-md-4"><label class="form-label">Max queue size</label><input type="number" min="0" class="form-control" id="s_max" value="${o.maxQueueSize}"><div class="form-text">per department (0 = unlimited)</div></div>
      <div class="col-md-4"><label class="form-label">Active tokens / customer</label><input type="number" min="1" max="10" class="form-control" id="s_act" value="${o.maxActiveTokensPerCustomer}"></div>
      </div><button class="btn btn-primary mt-3">Save settings</button></form>`)}</div>
    <div class="col-lg-5">${card('<i class="bi bi-cpu"></i> AI waiting-time model', `<p class="text-muted-sq">The Python ML service predicts waiting time from queue length, active counters, average service time, hour and weekday. It re-trains nightly on your completed tokens.</p>
      <button class="btn btn-outline-primary" id="retrain"><i class="bi bi-arrow-repeat"></i> Re-train model now</button><pre class="mt-3 small bg-light p-2 rounded d-none" id="mlOut"></pre>`)}
      ${card('Display board', `<p class="text-muted-sq mb-2">Show this on a TV in your waiting room (live "now serving").</p><a class="btn btn-outline-secondary" target="_blank" href="board.html?org=${me.orgId}"><i class="bi bi-tv"></i> Open display board</a>`)}</div></div>`;
  $('orgForm').onsubmit = async e => { e.preventDefault(); try { await api.put('/api/admin/organization', { name: $('s_name').value, type: $('s_type').value, address: $('s_addr').value, phone: $('s_phone').value, openTime: $('s_open').value, closeTime: $('s_close').value, approachingThreshold: Number($('s_thr').value), maxQueueSize: Number($('s_max').value), maxActiveTokensPerCustomer: Number($('s_act').value) }); SQ.toast('Settings saved', 'success'); } catch (er) { SQ.fail(er); } };
  $('retrain').onclick = async () => { $('retrain').disabled = true; try { const r = await api.post('/api/admin/ml/retrain'); $('mlOut').textContent = JSON.stringify(r, null, 2); $('mlOut').classList.remove('d-none'); if (r.error) SQ.toast(r.error, 'danger'); else SQ.toast('Model re-trained', 'success'); } catch (e) { SQ.fail(e); } finally { $('retrain').disabled = false; } };
}

// ------------------------------------------------------------------ live refresh
SQ.connect({ topics: [`/topic/org/${me.orgId}/queue`], onEvent: () => { clearTimeout(refreshTimer); refreshTimer = setTimeout(() => { if (['dashboard', 'queues'].includes(current) && !$('formModal').classList.contains('show')) render().catch(() => {}); }, 400); },
  onStatus: ok => { $('wsDot').innerHTML = `<i class="bi bi-circle-fill ${ok ? 'text-success' : 'text-secondary'}"></i> ${ok ? 'live' : 'offline'}`; } });
setInterval(() => { if (!document.hidden && ['dashboard', 'queues'].includes(current)) render().catch(() => {}); }, 30000);
loadBranches().then(() => go('dashboard')).catch(SQ.fail);
