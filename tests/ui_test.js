const { chromium } = require('playwright');
const B = process.env.BASE_URL || 'http://localhost:8080';
let pass = 0, fail = 0; const fails = [];
const ck = (n, c, x = '') => { if (c) pass++; else { fail++; fails.push(n + ' ' + x); console.log('  FAIL:', n, x); } };
const U = String(Date.now()).slice(-6);
(async () => {
  const br = await chromium.launch();
  const mk = async () => { const ctx = await br.newContext({ viewport: { width: 1400, height: 900 } }); const p = await ctx.newPage(); p.errs = []; p.on('pageerror', e => p.errs.push(e.message)); p.on('dialog', d => d.accept());
    p.on('response', r => { if (r.status() >= 500) p.errs.push('HTTP ' + r.status() + ' ' + r.url()); }); return p; };
  const go = async (p, path) => { await p.goto(B + '/' + path); await p.waitForTimeout(700); };
  const toast = async p => { await p.waitForTimeout(500); return (await p.locator('.toast').allInnerTexts()).join('|'); };

  // ---------- registration through the UI
  let c = await mk(); await go(c, 'index.html');
  await c.click('text=Register'); 
  const tabs = await c.locator('#tabs a, #tabs button').allInnerTexts(); console.log('tabs:', tabs);
  await c.click('#tabs >> text=/customer/i'); 
  await c.fill('#cName', '<img src=x onerror="window.__xss=1">Zed'); await c.fill('#cEmail', `ui${U}@t.com`); await c.fill('#cPhone', '999'); await c.fill('#cPass', 'secret1');
  await c.click('#fCust button'); await c.waitForURL('**/customer.html', { timeout: 8000 }).catch(() => {});
  ck('customer register -> customer.html', c.url().includes('customer.html'), c.url());
  await c.waitForTimeout(800);
  ck('XSS name not executed', !(await c.evaluate(() => window.__xss)));
  // org register in another context
  let a = await mk(); await go(a, 'index.html'); await a.click('#tabs >> text=/organi/i');
  await a.fill('#oName', `UI Clinic ${U} <script>window.__xss=1</script>`); await a.fill('#oAddr', 'Rd'); await a.fill('#oAdmin', 'Boss'); await a.fill('#oPhone', '1'); await a.fill('#oEmail', `uiadmin${U}@t.com`); await a.fill('#oPass', 'secret1');
  await a.click('#fOrg button'); await a.waitForURL('**/admin.html', { timeout: 8000 }).catch(() => {});
  ck('org register -> admin.html', a.url().includes('admin.html'), a.url()); await a.waitForTimeout(800);
  ck('org name XSS not executed', !(await a.evaluate(() => window.__xss)));
  // logout + bad login + login
  await c.click('text=Logout'); await c.waitForURL('**/index.html'); ck('logout', c.url().includes('index.html'));
  await c.fill('#lEmail', `ui${U}@t.com`); await c.fill('#lPass', 'wrongpw'); await c.click('#fLogin button');
  await c.waitForTimeout(600); ck('bad login shows error', (await c.locator('#err').innerText()).length > 0 && c.url().includes('index.html'));
  await c.fill('#lPass', 'secret1'); await c.click('#fLogin button'); await c.waitForURL('**/customer.html'); ck('login again works', (await c.locator('[data-user-name]').innerText()).includes('Zed'));
  await go(c, 'admin.html'); await c.waitForTimeout(800); ck('customer opening admin page is redirected to own home', c.url().includes('customer.html'), c.url());

  // ---------- admin builds the org via the UI
  const modalSubmit = async () => { await a.click('#mForm button[type=submit], #mForm .btn-primary'); await a.waitForTimeout(900); };
  const nav = async v => { await a.click(`#menu a[data-v="${v}"]`); await a.waitForTimeout(900); };
  await nav('branches');
  ck('has Main Branch', (await a.locator('#view').innerText()).includes('Main Branch'));
  await a.click('#add'); await a.fill('#f_name', 'Second Site'); await a.fill('#f_latitude', '13.0'); await a.fill('#f_longitude', '77.6'); await a.fill('#f_openTime', '00:00'); await a.fill('#f_closeTime', '23:30'); await modalSubmit();
  ck('branch added via UI', (await a.locator('#view').innerText()).includes('Second Site'));
  // make main 24h too
  await a.click('[data-e]'); await a.fill('#f_openTime', '00:00'); await a.fill('#f_closeTime', '23:30'); await modalSubmit();
  await nav('departments'); await a.click('#add'); await a.fill('#f_name', 'OPD <b>x</b>'); await modalSubmit();
  ck('dept added; HTML escaped in table', (await a.locator('#view').innerText()).includes('OPD <b>x</b>') && (await a.locator('#view b').count()) === 0);
  await a.click('[data-e]'); await a.fill('#f_name', 'OPD'); await modalSubmit(); ck('dept edited', (await a.locator('#view').innerText()).includes('OPD') && !(await a.locator('#view').innerText()).includes('<b>'));
  await nav('services'); await a.click('#add'); await a.fill('#f_name', 'Consultation'); await a.fill('#f_prefix', 'C'); await a.fill('#f_defaultServiceMinutes', '5'); await a.fill('#f_slotMinutes', '30'); await modalSubmit();
  ck('service added', (await a.locator('#view').innerText()).includes('Consultation'));
  await nav('staff'); for (const n of ['One', 'Two']) { await a.click('#add'); await a.fill('#f_name', 'Staff ' + n); await a.fill('#f_email', `st${n}${U}@t.com`); await a.fill('#f_password', 'staff12'); await modalSubmit(); }
  ck('2 staff added', (await a.locator('#view').innerText()).includes('Staff Two'));
  await nav('counters'); await a.click('#add'); await a.fill('#f_number', '1'); await a.selectOption('#f_staffId', { label: 'Staff One' }); await modalSubmit();
  await a.click('#add'); await a.fill('#f_number', '2'); await a.selectOption('#f_staffId', { label: 'Staff Two' }); await modalSubmit();
  ck('2 counters added & operational', (await a.locator('#view tbody tr').count()) === 2);
  const tg = () => a.locator('[data-t]').first(); await tg().click(); await a.waitForTimeout(700); ck('counter deactivated', (await tg().innerText()) === 'Activate'); await tg().click(); await a.waitForTimeout(700); ck('counter activated again', (await tg().innerText()) === 'Deactivate');
  await nav('settings'); await a.waitForTimeout(500);
  const org = a.locator('#orgForm'); console.log('settings fields:', await org.locator('input,select').evaluateAll(e => e.map(x => x.name || x.id)));
  await a.click('#retrain'); await a.waitForTimeout(2500); ck('retrain button shows result', (await a.locator('#mlOut').innerText()).includes('sentRecords'), await a.locator('#mlOut').innerText());

  // ---------- customer: find org, take token via UI
  await go(c, 'customer.html'); await c.click('#mainTabs a[href="#tGet"]'); await c.waitForTimeout(500);
  await c.fill('#orgSearch', `UI Clinic ${U}`); await c.waitForTimeout(800);
  await c.locator('[data-org]').first().click(); await c.waitForTimeout(800);
  ck('branch cards shown (2 branches)', (await c.locator('[data-branch]').count()) === 2);
  await c.locator('[data-branch]').first().click(); await c.waitForTimeout(800);
  ck('service shown with Get token', (await c.locator('[data-take]').count()) === 1);
  await c.locator('[data-take]').first().click(); await c.waitForTimeout(1200);
  await c.click('#mainTabs a[href="#tMy"]'); await c.waitForTimeout(600);
  ck('ticket C-1 on My Token', (await c.locator('#active').innerText()).includes('C-1'), await c.locator('#active').innerText());
  // cancel via UI
  await c.locator('[data-cancel]').click(); await c.waitForTimeout(1000); ck('customer cancel via UI', (await c.locator('#active').innerText()).includes('No active token'));
  await c.click('#mainTabs a[href="#tHist"]'); await c.waitForTimeout(700); ck('history shows cancelled', (await c.locator('#histRows').innerText()).toUpperCase().includes('CANCELLED'));
  // new token again
  await c.click('#mainTabs a[href="#tGet"]'); await c.waitForTimeout(500); await c.locator('[data-take]').first().click(); await c.waitForTimeout(1000);

  // ---------- appointment via UI
  await c.click('#mainTabs a[href="#tGet"]'); await c.waitForTimeout(800); await c.locator('[data-book]').first().click(); await c.waitForTimeout(800);
  await c.waitForSelector('.slot[data-start]:not([disabled])'); const slot = c.locator('.slot[data-start]:not([disabled])').first(); await slot.click();
  await c.click('#apptConfirm'); await c.waitForTimeout(1200);
  await c.click('#mainTabs a[href="#tAppt"]'); await c.waitForTimeout(800);
  ck('appointment listed BOOKED', (await c.locator('#apptRows').innerText()).toUpperCase().includes('BOOKED'), await c.locator('#apptRows').innerText());
  // check-in blocked by existing active token -> expect error toast (one active token per org)
  if (await c.locator('[data-ci]').count()) { await c.locator('[data-ci]').first().click(); console.log('   check-in w/ active token toast:', await toast(c)); }

  // ---------- staff UI
  let s = await mk(); await go(s, 'index.html'); await s.fill('#lEmail', `stOne${U}@t.com`); await s.fill('#lPass', 'staff12'); await s.click('#fLogin button'); await s.waitForURL('**/staff.html'); await s.waitForTimeout(1000);
  ck('staff sees waiting 1', (await s.locator('#waitCount').innerText()) === '1');
  await s.click('#btnNext'); await s.waitForTimeout(800); ck('call next -> current C-1', (await s.locator('#curCode').innerText()) === 'C-2');
  await c.click('#mainTabs a[href="#tMy"]'); await c.waitForTimeout(1500); ck('customer sees live "your turn" banner', (await c.locator('#active').innerText()).toLowerCase().includes("your turn"));
  await s.click('#btnRecall'); await s.waitForTimeout(600);
  await s.click('#btnHold'); await s.waitForTimeout(800); ck('hold -> shown in held list', (await s.locator('#heldRows').innerText()).includes('C-2'));
  await s.locator('[data-recall]').first().click(); await s.waitForTimeout(800); ck('recall from held -> waiting', (await s.locator('#waitRows').innerText()).includes('C-2'));
  await s.click('#btnNext'); await s.waitForTimeout(600); await s.click('#btnSkip'); await s.waitForTimeout(800); ck('skip -> in held list', (await s.locator('#heldRows').innerText()).includes('C-2'));
  await s.locator('[data-recall]').first().click(); await s.waitForTimeout(800);
  await s.click('#btnNext'); await s.waitForTimeout(600); await s.click('#btnStart'); await s.waitForTimeout(600); ck('start -> status in service', (await s.locator('#curInfo').innerText()).includes('in service'));
  await s.click('#btnComplete'); await s.waitForTimeout(900); ck('complete -> counter free', (await s.locator('#curCode').innerText()) === '-' && (await s.locator('#stServed').innerText()) === '1');
  ck('staff history lists C-1', (await s.locator('#histRows').innerText()).includes('C-2'));
  // transfer: customer 2 takes token, staff calls & transfers (single service -> same service)
  let c2 = await mk(); await go(c2, 'index.html'); await c2.click('#tabs >> text=/customer/i'); await c2.fill('#cName', 'Second'); await c2.fill('#cEmail', `ui2${U}@t.com`); await c2.fill('#cPass', 'secret1'); await c2.click('#fCust button'); await c2.waitForURL('**/customer.html');
  await c2.click('#mainTabs a[href="#tGet"]'); await c2.fill('#orgSearch', `UI Clinic ${U}`); await c2.waitForTimeout(800); await c2.locator('[data-org]').first().click(); await c2.waitForTimeout(700); await c2.locator('[data-branch]').first().click(); await c2.waitForTimeout(700); await c2.locator('[data-take]').first().click(); await c2.waitForTimeout(1000);
  await s.reload(); await s.waitForTimeout(1000); await s.click('#btnNext'); await s.waitForTimeout(700); await s.click('#btnTransfer'); await s.waitForTimeout(900);
  ck('transfer works (token back to waiting)', (await s.locator('#waitRows').innerText()).includes('C-3'), await s.locator('#waitRows').innerText());
  // walk-in without an account
  await s.fill('#walkName', '<b>Mrs. Rao</b>'); await s.click('#walkForm button'); await s.waitForTimeout(1000);
  const tk = await s.locator('#ticketBody').innerText(); ck('walk-in ticket shown', tk.includes('C-4') && tk.includes('ahead'), tk);
  if (process.env.SHOTS) await s.screenshot({ path: process.env.SHOTS + '/walkin.png' });
  await s.evaluate(() => { window.print = () => { window.__printed = document.getElementById('printArea').innerText; }; }); await s.click('#ticketPrint'); ck('ticket goes to the printer', (await s.evaluate(() => window.__printed)).includes('C-4'));
  await s.click('#ticketModal .btn-close'); await s.waitForTimeout(500); ck('walk-in in the waiting list, name escaped', (await s.locator('#waitRows').innerText()).includes('<b>Mrs. Rao</b>'));
  // customer 1 rating via UI
  await go(c, 'customer.html'); await c.waitForTimeout(800);
  ck('rate banner visible for completed token', (await c.locator('#rateBanner [data-rate]').count()) === 1);
  await c.locator('#rateBanner [data-rate]').click(); await c.waitForTimeout(600);
  for (const k of ['serviceQuality', 'waitingExperience', 'staffBehaviour']) await c.locator(`.stars[data-k="${k}"] .star[data-v="4"]`).click();
  await c.fill('#fbComment', '<i>nice</i>'); await c.click('#fbSubmit'); await c.waitForTimeout(1000);
  ck('feedback submitted -> banner gone', (await c.locator('#rateBanner [data-rate]').count()) === 0);
  // notifications bell
  ck('bell has unread count', (await c.locator('#bellCount').innerText()).trim() !== '' );
  await c.click('#bell'); await c.waitForTimeout(800); const nl = await c.locator('#notifList').innerText(); ck('notification list has entries', nl.length > 20, nl.slice(0, 100));
  // ---------- admin remaining screens
  await a.reload(); await a.waitForTimeout(800);
  for (const v of ['dashboard', 'queues', 'branches', 'departments', 'services', 'counters', 'staff', 'appointments', 'customers', 'feedback', 'settings']) { await nav(v); ck('admin view renders: ' + v, (await a.locator('#view').innerText()).length > 20); }
  await nav('feedback'); const ft = await a.locator('#view').innerText(); ck('feedback visible & escaped', ft.includes('<i>nice</i>') && (await a.locator('#view i').count()) === 0, ft.slice(0, 200));
  await nav('customers'); ck('customers lists both customers', (await a.locator('#view').innerText()).includes('Second'));
  await nav('queues'); ck('queues shows C-3 waiting', (await a.locator('#view').innerText()).includes('C-3'));
  await a.locator('[data-cancel]').first().click(); await a.waitForTimeout(1000); await a.locator('[data-cancel]').first().click(); await a.waitForTimeout(1000); ck('admin cancels token via UI', !(await a.locator('#view').innerText()).includes('C-3'));
  await nav('appointments'); ck('admin sees the booked appointment', (await a.locator('[data-c]').count()) === 1); await a.locator('[data-c]').first().click(); await a.waitForTimeout(900); ck('admin cancels appointment via UI', (await a.locator('[data-c]').count()) === 0 && (await a.locator('#view').innerText()).toUpperCase().includes('CANCELLED'));
  await nav('queues'); await a.click('#demoBtn'); await a.waitForTimeout(2500); ck('demo traffic fills the queue', (await a.locator('[data-cancel]').count()) === 10, await a.locator('[data-cancel]').count());
  // ---------- dashboard recommendation: a counter without staff is never "opened" (that used to switch it off)
  const api = (m, p, b) => a.evaluate(async ([m, p, b]) => (await fetch('/api/admin/' + p, { method: m, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + localStorage.getItem('sq_token') }, body: b && JSON.stringify(b) })).json(), [m, p, b]);
  const c2nd = (await api('GET', 'counters')).find(x => x.number === 2), set = x => api('PUT', `counters/${c2nd.id}`, { number: 2, branchId: c2nd.branchId, ...x });
  const isOn = async () => (await api('GET', 'counters')).find(x => x.id === c2nd.id).active, dash = async () => { await nav('dashboard'); await a.waitForTimeout(1200); };
  await set({ active: true }); await dash();                                           // on, but without staff
  ck('counter without staff: no Open button', (await a.locator('[data-open]').count()) === 0 && (await a.locator('#view').innerText()).includes('Assign an active staff member to Counter 2.'));
  const goBtn = a.locator('[data-goto-counters]').first(); if (await goBtn.count()) await goBtn.click(); await a.waitForTimeout(900);
  ck('Go to counters opens the counters screen, counter stays on', (await a.locator('#menu a.active').innerText()).includes('Counters') && await isOn());
  await set({ staffId: c2nd.staffId, active: false }); await dash();                   // staffed and off: ready to open
  await a.evaluate(async id => { const b = document.querySelector(`[data-open="${id}"]`); await fetch(`/api/admin/counters/${id}/toggle`, { method: 'POST', headers: { Authorization: 'Bearer ' + localStorage.getItem('sq_token') } }); await b.onclick(); }, c2nd.id);
  ck('late click on Open counter does not close it', await isOn());                    // somebody else had opened it just before
  await set({ staffId: c2nd.staffId, active: false }); await dash();
  await a.locator(`[data-open="${c2nd.id}"]`).click(); await a.waitForTimeout(900); ck('Open counter opens the staffed counter', await isOn());
  // ---------- branch QR code: poster, then the scan of a customer who is not logged in
  await nav('branches'); await a.locator('[data-qr]').first().click(); await a.waitForTimeout(600);
  const link = await a.locator('.qr-box').getAttribute('data-link'); ck('QR drawn with the branch link', link.startsWith(B + '/customer.html?branch=') && (await a.locator('.qr-box svg').count()) === 1, link);
  ck('warns that localhost does not work on phones', await a.locator('#qrHint').isVisible());
  await a.locator('#qrModal .modal-content').screenshot({ path: process.env.SHOTS ? process.env.SHOTS + '/qr.png' : undefined });
  await a.fill('#qrBase', 'http://192.168.1.20:8080'); ck('QR follows the typed address', (await a.locator('.qr-box').getAttribute('data-link')).startsWith('http://192.168.1.20:8080/customer.html?branch=') && !(await a.locator('#qrHint').isVisible()));
  await a.fill('#qrBase', 'nonsense'); ck('bad address: no poster', await a.locator('#qrPrint').isDisabled()); await a.click('#qrModal .btn-close'); await a.waitForTimeout(500);
  let q = await mk(); await q.goto(link); await q.waitForURL('**/index.html?branch=*'); await q.waitForTimeout(800); ck('scan while logged out: login page names the branch', (await q.locator('#scanNote').innerText()).includes('UI Clinic ' + U));
  await q.click('#tabs >> text=/customer/i'); await q.fill('#cName', 'Scanner'); await q.fill('#cEmail', `scan${U}@t.com`); await q.fill('#cPass', 'secret1'); await q.click('#fCust button'); await q.waitForURL('**/customer.html*'); await q.waitForTimeout(1800);
  ck('after sign-up the scanned branch is open', (await q.locator('#orgTitle').innerText()).includes('UI Clinic ' + U) && await q.locator('[data-take]').first().isVisible());
  await q.goto(B + '/customer.html?branch=99999999'); await q.waitForTimeout(1200); ck('unknown QR code gives a message', (await toast(q)).includes('does not match'));
  await nav('dashboard'); await a.waitForTimeout(1500); ck('dashboard KPIs & charts present', (await a.locator('canvas').count()) >= 3);
  // delete flows
  await nav('services'); await a.locator('[data-d]').first().click(); await a.waitForTimeout(900); console.log('   service delete toast:', await toast(a));
  await nav('staff'); const before = await a.locator('#view tbody tr').count(); await a.locator('[data-d]').last().click(); await a.waitForTimeout(900); ck('staff delete via UI', (await a.locator('#view tbody tr').count()) === before - 1);
  await nav('branches'); await a.locator('[data-d]').last().click(); await a.waitForTimeout(900); console.log('   branch delete toast:', await toast(a));
  // board
  let bd = await mk(); await go(bd, 'board.html?branch=1'); await bd.waitForTimeout(1200); ck('board renders', (await bd.locator('body').innerText()).length > 30);
  // customer session pages
  for (const [n, p] of [['customer', c], ['admin', a], ['staff', s], ['board', bd], ['customer2', c2], ['scanner', q]]) ck(n + ' page: no JS/500 errors', p.errs.length === 0, p.errs.join(' ; '));
  console.log(`\n===== UI TESTS: ${pass} passed, ${fail} failed =====`); fails.forEach(f => console.log(' -', f));
  await br.close(); process.exit(fail ? 1 : 0);
})().catch(e => { console.error('SCRIPT ERROR', e); process.exit(2); });
