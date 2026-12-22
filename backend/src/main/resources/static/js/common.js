/* Shared helpers: API client, auth storage, toasts, WebSocket (STOMP) connection. */
const SQ = (() => {
  const store = { get token() { return localStorage.getItem('sq_token'); }, get user() { try { return JSON.parse(localStorage.getItem('sq_user')); } catch { return null; } } };

  function esc(s) { return String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])); }

  async function req(method, path, body) {
    const headers = { 'Content-Type': 'application/json' };
    if (store.token) headers.Authorization = 'Bearer ' + store.token;
    let res;
    try { res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) }); }
    catch (e) { throw new Error('Cannot reach the server. Is the backend running?'); }
    if (res.status === 401 && store.token) { logout(); throw new Error('Session expired - please log in again'); }
    let data = null; const text = await res.text();
    if (text) { try { data = JSON.parse(text); } catch { data = { error: text }; } }
    if (!res.ok) throw new Error((data && data.error) || ('Request failed (' + res.status + ')'));
    return data;
  }
  const api = { get: p => req('GET', p), post: (p, b) => req('POST', p, b ?? {}), put: (p, b) => req('PUT', p, b), del: p => req('DELETE', p) };

  function saveSession(s) { localStorage.setItem('sq_token', s.token); localStorage.setItem('sq_user', JSON.stringify(s.user)); }
  function logout() { localStorage.removeItem('sq_token'); localStorage.removeItem('sq_user'); location.href = 'index.html'; }
  function home(role) { return { CUSTOMER: 'customer.html', STAFF: 'staff.html', ADMIN: 'admin.html' }[role] || 'index.html'; }
  /** '?branch=5' when the page was opened from a branch QR code, else ''. Kept through login so the customer lands on that branch. */
  function branchQuery() { const b = new URLSearchParams(location.search).get('branch'); return /^\d+$/.test(b || '') ? '?branch=' + b : ''; }
  /** Prints only the given HTML (ticket, QR poster), not the page. */
  function printHtml(html) {
    let box = document.getElementById('printArea');
    if (!box) { box = document.createElement('div'); box.id = 'printArea'; document.body.appendChild(box); }
    box.innerHTML = html; window.print();
  }
  function requireRole(role) {
    const u = store.user;
    if (!u || !store.token || u.role !== role) {
      location.replace(u && store.token ? home(u.role) : 'index.html' + branchQuery());
      return { role, orgId: null, name: '', stub: true };       // page scripts keep running for a moment while the browser navigates
    }
    document.querySelectorAll('[data-user-name]').forEach(e => e.textContent = u.name);
    document.querySelectorAll('[data-org-name]').forEach(e => e.textContent = u.orgName || '');
    return u;
  }

  function toast(msg, type = 'dark', ms = 4500) {
    let box = document.getElementById('toasts');
    if (!box) { box = document.createElement('div'); box.id = 'toasts'; box.className = 'toast-container position-fixed top-0 end-0 p-3'; box.style.zIndex = 2000; document.body.appendChild(box); }
    const el = document.createElement('div');
    el.className = `toast align-items-center text-bg-${type} border-0`; el.setAttribute('role', 'alert');
    el.innerHTML = `<div class="d-flex"><div class="toast-body">${esc(msg)}</div><button class="btn-close btn-close-white me-2 m-auto" data-bs-dismiss="toast"></button></div>`;
    box.appendChild(el); const t = new bootstrap.Toast(el, { delay: ms }); t.show(); el.addEventListener('hidden.bs.toast', () => el.remove());
  }
  const fail = e => toast(e.message || String(e), 'danger');

  /** Live updates. topics: ['/topic/org/1/queue']; handlers get the parsed JSON body. */
  function connect({ topics = [], onEvent, onNotification, onStatus }) {
    if (typeof StompJs === 'undefined') return null;
    const proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
    const client = new StompJs.Client({
      brokerURL: proto + location.host + '/ws', reconnectDelay: 3000,
      connectHeaders: store.token ? { Authorization: 'Bearer ' + store.token } : {},
      onConnect: () => {
        onStatus && onStatus(true);
        topics.forEach(t => client.subscribe(t, m => onEvent && onEvent(JSON.parse(m.body))));
        if (onNotification && store.token) client.subscribe('/user/queue/notifications', m => onNotification(JSON.parse(m.body)));
      },
      onWebSocketClose: () => onStatus && onStatus(false),
    });
    client.activate();
    return client;
  }

  function ago(iso) {
    if (!iso) return '';
    const m = Math.round((Date.now() - new Date(iso)) / 60000);
    return m < 1 ? 'just now' : m < 60 ? m + ' min ago' : m < 1440 ? Math.round(m / 60) + ' h ago' : new Date(iso).toLocaleDateString();
  }
  const fmt = iso => iso ? new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }) : '';
  const hm = iso => iso ? new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
  const statusBadge = s => ({ WAITING: 'primary', CALLED: 'success', SERVING: 'success', HELD: 'warning', SKIPPED: 'warning', COMPLETED: 'info', CANCELLED: 'secondary', BOOKED: 'primary', CHECKED_IN: 'success', MISSED: 'danger' }[s] || 'secondary');
  const badge = s => `<span class="badge text-bg-${statusBadge(s)}">${esc(s.replace('_', ' '))}</span>`;
  const today = () => { const d = new Date(); return new Date(d - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10); };

  return { store, esc, api, saveSession, logout, home, branchQuery, printHtml, requireRole, toast, fail, connect, ago, fmt, hm, badge, today };
})();
