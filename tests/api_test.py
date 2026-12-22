import json, urllib.request, urllib.error, datetime, sys, time
import os
B = os.environ.get('BASE_URL', 'http://localhost:8080')
PASS = FAIL = 0; FAILS = []
def call(m, p, body=None, tok=None):
    req = urllib.request.Request(B + p, method=m, data=None if body is None else json.dumps(body).encode(), headers={'Content-Type': 'application/json'})
    if tok: req.add_header('Authorization', 'Bearer ' + tok)
    try:
        r = urllib.request.urlopen(req); t = r.read().decode(); return r.status, (json.loads(t) if t else None)
    except urllib.error.HTTPError as e:
        t = e.read().decode()
        try: return e.code, json.loads(t)
        except Exception: return e.code, t
def ck(name, cond, extra=''):
    global PASS, FAIL
    if cond: PASS += 1
    else: FAIL += 1; FAILS.append(name + ' ' + str(extra)); print('  FAIL:', name, extra)
def sec(t): print('\n==', t)
def login(e, p='x'):
    s, r = call('POST', '/api/auth/login', {'email': e, 'password': p}); return r['token'] if s == 200 else None

U = str(int(time.time()))[-6:]
# ------------------------------------------------------------------ AUTH
sec('AUTH & REGISTRATION')
s, r = call('POST', '/api/auth/register-organization', {'organizationName': 'Test Clinic ' + U, 'type': 'Hospital', 'address': 'Road 1', 'phone': '1', 'adminName': 'Boss', 'email': f'boss{U}@t.com', 'password': 'secret1'})
ck('org register 200', s == 200 and r['user']['role'] == 'ADMIN' and r['user']['orgName'] == 'Test Clinic ' + U, r)
AT = r['token']; ORG = r['user']['orgId']
s, r = call('POST', '/api/auth/register-organization', {'organizationName': 'test clinic ' + U, 'adminName': 'B', 'email': f'b2{U}@t.com', 'password': 'secret1'}); ck('dup org name 409', s == 409)
s, r = call('POST', '/api/auth/register-organization', {'organizationName': 'X', 'adminName': 'B', 'email': f'boss{U}@t.com', 'password': 'secret1'}); ck('dup admin email 409', s == 409)
s, r = call('POST', '/api/auth/register', {'name': 'Cu', 'email': f'cu{U}@t.com', 'password': 'secret1'}); ck('customer register', s == 200 and r['user']['role'] == 'CUSTOMER')
s, r = call('POST', '/api/auth/register', {'name': 'Cu', 'email': f'cu{U}@t.com', 'password': 'secret1'}); ck('dup customer email 409', s == 409)
s, r = call('POST', '/api/auth/register', {'name': 'Cu', 'email': 'bad', 'password': 'secret1'}); ck('bad email 400', s == 400)
s, r = call('POST', '/api/auth/register', {'name': 'Cu', 'email': f'z{U}@t.com', 'password': '123'}); ck('short password 400', s == 400, r)
s, r = call('POST', '/api/auth/register', {'name': '', 'email': f'z{U}@t.com', 'password': 'secret1'}); ck('blank name 400', s == 400)
ck('login ok', login(f'cu{U}@t.com', 'secret1') is not None)
ck('login wrong pw 401', call('POST', '/api/auth/login', {'email': f'cu{U}@t.com', 'password': 'nope'})[0] == 401)
ck('login unknown 401', call('POST', '/api/auth/login', {'email': 'ghost@t.com', 'password': 'nope'})[0] == 401)
ck('login case-insensitive email', login(f'CU{U}@T.COM', 'secret1') is not None)
CT = login(f'cu{U}@t.com', 'secret1')
s, r = call('GET', '/api/auth/me', tok=CT); ck('/me', s == 200 and r['email'] == f'cu{U}@t.com')
ck('/me no token 401', call('GET', '/api/auth/me')[0] == 401)
ck('garbage token 401', call('GET', '/api/auth/me', tok='abc.def.ghi')[0] == 401)

# ------------------------------------------------------------------ ADMIN SETUP (branches, depts, services, counters, staff)
sec('ADMIN: BRANCHES')
s, r = call('GET', '/api/admin/branches', tok=AT); ck('new org starts with 1 Main Branch', s == 200 and len(r) == 1 and r[0]['name'] == 'Main Branch', r)
BR1 = r[0]['id']
s, r = call('PUT', f'/api/admin/branches/{BR1}', {'name': 'Main Branch', 'address': 'Road 1', 'latitude': 12.97, 'longitude': 77.59, 'openTime': '00:00', 'closeTime': '23:30', 'active': True}, AT); ck('edit branch (24h hours so slots exist now)', s == 200 and r['latitude'] == 12.97, r)
ck('lat out of range 400', call('PUT', f'/api/admin/branches/{BR1}', {'name': 'x', 'latitude': 95, 'longitude': 10}, AT)[0] == 400)
ck('lng out of range 400', call('PUT', f'/api/admin/branches/{BR1}', {'name': 'x', 'latitude': 5, 'longitude': 190}, AT)[0] == 400)
ck('only latitude 400', call('PUT', f'/api/admin/branches/{BR1}', {'name': 'x', 'latitude': 5}, AT)[0] == 400)
ck('close before open 400', call('PUT', f'/api/admin/branches/{BR1}', {'name': 'x', 'openTime': '10:00', 'closeTime': '09:00'}, AT)[0] == 400)
ck('delete only branch refused 409', call('DELETE', f'/api/admin/branches/{BR1}', tok=AT)[0] == 409)
s, r = call('POST', '/api/admin/branches', {'name': 'North', 'address': 'N', 'latitude': 13.1, 'longitude': 77.6, 'openTime': '00:00', 'closeTime': '23:30'}, AT); ck('add branch', s == 200, r); BR2 = r['id']
s, r = call('POST', '/api/admin/branches', {'name': 'Tmp'}, AT); TMP = r['id']
ck('delete empty branch', call('DELETE', f'/api/admin/branches/{TMP}', tok=AT)[0] == 200)

sec('ADMIN: DEPARTMENTS / SERVICES / COUNTERS / STAFF')
ck('dept without branch with 2 branches -> 400', call('POST', '/api/admin/departments', {'name': 'D'}, AT)[0] == 400)
s, r = call('POST', '/api/admin/departments', {'name': 'General', 'description': 'gen', 'branchId': BR1}, AT); ck('add dept', s == 200); D1 = r['id']
s, r = call('POST', '/api/admin/departments', {'name': 'General', 'branchId': BR2}, AT); D2 = r['id']
s, r = call('PUT', f'/api/admin/departments/{D1}', {'name': 'General OPD', 'description': 'x'}, AT); ck('edit dept', s == 200 and r['name'] == 'General OPD')
s, r = call('GET', f'/api/admin/departments?branchId={BR2}', tok=AT); ck('dept filter by branch', len(r) == 1 and r[0]['id'] == D2)
ck('blank dept name 400', call('POST', '/api/admin/departments', {'name': '', 'branchId': BR1}, AT)[0] == 400)
s, r = call('POST', '/api/admin/services', {'departmentId': D1, 'name': 'Consult', 'prefix': 'a', 'defaultServiceMinutes': 6, 'slotMinutes': 30, 'slotCapacity': 1, 'active': True}, AT); ck('add service (prefix upper-cased)', s == 200 and r['prefix'] == 'A', r); S1 = r['id']
s, r = call('POST', '/api/admin/services', {'departmentId': D1, 'name': 'Report', 'prefix': 'R', 'defaultServiceMinutes': 4}, AT); S2 = r['id']
s, r = call('POST', '/api/admin/services', {'departmentId': D2, 'name': 'Consult', 'prefix': 'A', 'defaultServiceMinutes': 6, 'slotCapacity': 2}, AT); S3 = r['id']
ck('prefix too long 400', call('POST', '/api/admin/services', {'departmentId': D1, 'name': 'x', 'prefix': 'ABCD'}, AT)[0] == 400)
ck('service minutes 0 -> 400', call('POST', '/api/admin/services', {'departmentId': D1, 'name': 'x', 'prefix': 'Q', 'defaultServiceMinutes': 0}, AT)[0] == 400)
s, r = call('PUT', f'/api/admin/services/{S2}', {'departmentId': D1, 'name': 'Reports', 'prefix': 'R', 'defaultServiceMinutes': 5, 'active': True}, AT); ck('edit service', s == 200 and r['name'] == 'Reports')
s, r = call('GET', f'/api/admin/services?branchId={BR2}', tok=AT); ck('service filter by branch', [x['id'] for x in r] == [S3])
# staff
s, r = call('POST', '/api/admin/staff', {'name': 'Sam', 'email': f'sam{U}@t.com', 'password': 'staff12'}, AT); ck('add staff', s == 200 and r['role'] == 'STAFF', r); ST1 = r['id']
s, r = call('POST', '/api/admin/staff', {'name': 'Sue', 'email': f'sue{U}@t.com', 'password': 'staff12'}, AT); ST2 = r['id']
s, r = call('POST', '/api/admin/staff', {'name': 'Bob', 'email': f'bob{U}@t.com', 'password': 'staff12'}, AT); ST3 = r['id']
ck('staff no password 400', call('POST', '/api/admin/staff', {'name': 'x', 'email': f'x{U}@t.com'}, AT)[0] == 400)
ck('staff dup email 409', call('POST', '/api/admin/staff', {'name': 'x', 'email': f'sam{U}@t.com', 'password': 'staff12'}, AT)[0] == 409)
SAM = login(f'sam{U}@t.com', 'staff12'); ck('staff can login', SAM is not None)
s, r = call('GET', '/api/staff/counter', tok=SAM); ck('staff w/o counter -> 400 with message', s == 400 and 'counter' in r['error'].lower(), r)
# counters
s, r = call('POST', '/api/admin/counters', {'number': 1, 'name': 'Desk A', 'branchId': BR1, 'departmentId': D1, 'staffId': ST1, 'active': True}, AT); ck('add counter + assign staff', s == 200 and r['operational'], r); C1 = r['id']
s, r = call('POST', '/api/admin/counters', {'number': 2, 'branchId': BR1, 'departmentId': D1, 'staffId': ST2, 'active': True}, AT); C2 = r['id']
s, r = call('POST', '/api/admin/counters', {'number': 3, 'branchId': BR1, 'departmentId': D1, 'active': False}, AT); ck('counter without staff not operational', r['operational'] is False); C3 = r['id']
s, r = call('POST', '/api/admin/counters', {'number': 1, 'branchId': BR2, 'departmentId': D2, 'staffId': ST3, 'active': True}, AT); ck('same number in other branch ok', s == 200, r); C4 = r['id']
ck('dup counter number same branch 409', call('POST', '/api/admin/counters', {'number': 1, 'branchId': BR1}, AT)[0] == 409)
ck('dept/branch mismatch 400', call('POST', '/api/admin/counters', {'number': 9, 'branchId': BR1, 'departmentId': D2}, AT)[0] == 400)
ck('staff already at another counter 409', call('POST', '/api/admin/counters', {'number': 8, 'branchId': BR1, 'staffId': ST1}, AT)[0] == 409)
ck('counter number 0 -> 400', call('POST', '/api/admin/counters', {'number': 0, 'branchId': BR1}, AT)[0] == 400)
s, r = call('POST', f'/api/admin/counters/{C3}/toggle', tok=AT); ck('toggle on (still no staff)', s == 200 and r['active'] and not r['operational'])
call('POST', f'/api/admin/counters/{C3}/toggle', tok=AT)
s, r = call('GET', f'/api/admin/counters?branchId={BR1}', tok=AT); ck('counter filter by branch', len(r) == 3)
s, r = call('GET', '/api/admin/staff', tok=AT); ck('staff list shows counter', any(x['counter'] and 'Counter 1' in x['counter'] for x in r))
SUE = login(f'sue{U}@t.com', 'staff12'); BOB = login(f'bob{U}@t.com', 'staff12')

sec('ORG SETTINGS & QUEUE RULES')
s, r = call('GET', '/api/admin/organization', tok=AT); ck('get org', s == 200)
s, r = call('PUT', '/api/admin/organization', {'name': 'Test Clinic ' + U, 'type': 'Hospital', 'address': 'Road 1', 'phone': '2', 'openTime': '08:00', 'closeTime': '18:00', 'approachingThreshold': 2, 'maxQueueSize': 5, 'maxActiveTokensPerCustomer': 1}, AT); ck('update org rules', s == 200 and r['maxQueueSize'] == 5 and r['approachingThreshold'] == 2, r)
ck('org close<open 400', call('PUT', '/api/admin/organization', {'name': 'x', 'openTime': '10:00', 'closeTime': '09:00'}, AT)[0] == 400)

# ------------------------------------------------------------------ PUBLIC
sec('PUBLIC CATALOG')
s, r = call('GET', '/api/public/organizations?q=' + ('test clinic ' + U).replace(' ', '%20')); ck('search orgs', s == 200 and len(r) == 1 and r[0]['branches'] == 2, r)
s, r = call('GET', f'/api/public/organizations/{ORG}?lat=13.09&lng=77.6'); ck('branches sorted by distance (North first)', [b['name'] for b in r['branchList']] == ['North', 'Main Branch'] and r['branchList'][0]['distanceKm'] < 5, r['branchList'])
s, r = call('GET', f'/api/public/organizations/{ORG}'); ck('no location -> no distance, alphabetical', r['branchList'][0]['distanceKm'] is None)
s, r = call('GET', f'/api/public/branches/{BR1}'); ck('branch catalog', s == 200 and r['departments'][0]['services'][0]['name'] in ('Consult', 'Reports') and r['departments'][0]['activeCounters'] == 2, r)
ck('unknown branch 404', call('GET', '/api/public/branches/999999')[0] == 404)
ck('unknown org 404', call('GET', '/api/public/organizations/999999')[0] == 404)
s, r = call('GET', f'/api/public/branches/{BR1}/board'); ck('board', s == 200 and len(r['counters']) == 3 and r['orgId'] == ORG)
s, r = call('GET', f'/api/public/organizations/{ORG}/board'); ck('org board (compat)', s == 200)

# ------------------------------------------------------------------ TOKENS
sec('CUSTOMER TOKENS, QUEUE ORDER, ESTIMATES')
def newcust(i):
    s, r = call('POST', '/api/auth/register', {'name': f'Cust{i}', 'email': f'c{i}_{U}@t.com', 'password': 'secret1'}); return r['token']
custs = [newcust(i) for i in range(1, 9)]
s, r = call('POST', '/api/customer/tokens', {'serviceId': S1}, custs[0]); ck('take token', s == 200 and r['code'] == 'A-1' and r['status'] == 'WAITING' and r['position'] == 1 and r['branchName'] == 'Main Branch', r); T1 = r['id']
ck('estimate for first = 0', r['estimatedWaitMinutes'] == 0)
ck('2nd token same customer 409', call('POST', '/api/customer/tokens', {'serviceId': S1}, custs[0])[0] == 409)
ck('unknown service 404', call('POST', '/api/customer/tokens', {'serviceId': 999999}, custs[1])[0] == 404)
ck('missing serviceId 400', call('POST', '/api/customer/tokens', {}, custs[1])[0] == 400)
toks = [T1]
for i in range(1, 5):
    s, r = call('POST', '/api/customer/tokens', {'serviceId': S1 if i % 2 else S2}, custs[i]); ck(f'token {i+1} ok', s == 200, r); toks.append(r['id'])
s, r = call('GET', f'/api/customer/tokens/{toks[4]}', tok=custs[4]); ck('5th in dept has 4 ahead & est>0', r['peopleAhead'] == 4 and r['estimatedWaitMinutes'] > 0 and r['activeCounters'] == 2, r)
print('   estimate for 4 ahead:', r['estimatedWaitMinutes'], 'min via', r['predictionSource'])
ck('queue full rule (max 5 waiting in dept)', call('POST', '/api/customer/tokens', {'serviceId': S1}, custs[5])[0] == 409)
s, r = call('POST', '/api/customer/tokens', {'serviceId': S3}, custs[6]); ck('other branch has its own queue/numbering (A-1)', s == 200 and r['code'] == 'A-1' and r['peopleAhead'] == 0 and r['branchName'] == 'North', r); TN = r['id']
ck('other customer cannot read my token 403', call('GET', f'/api/customer/tokens/{T1}', tok=custs[1])[0] == 403)
s, r = call('GET', '/api/customer/tokens/active', tok=custs[0]); ck('active list', len(r) == 1 and r[0]['id'] == T1)

sec('STAFF ACTIONS')
ck('staff of branch 2 cannot see branch-1 tokens', call('GET', '/api/staff/counter', tok=BOB)[1]['waitingCount'] == 1)
s, r = call('GET', '/api/staff/counter', tok=SAM); ck('staff state', s == 200 and r['counter']['number'] == 1 and r['branch'] == 'Main Branch' and r['waitingCount'] == 5 and r['next']['code'] == 'A-1', (r['waitingCount'], r['next']))
s, r = call('POST', '/api/staff/counter/call-next', tok=SAM); ck('call next -> A-1 CALLED', s == 200 and r['current']['code'] == 'A-1' and r['current']['status'] == 'CALLED', r['current'])
ck('call next while current exists 409', call('POST', '/api/staff/counter/call-next', tok=SAM)[0] == 409)
s, r = call('GET', f'/api/customer/tokens/{T1}', tok=custs[0]); ck('customer sees CALLED + counter 1', r['status'] == 'CALLED' and r['counterNumber'] == 1 and r['nowServing'] == 'A-1')
ck("other counter cannot act on token (403)", call('POST', f'/api/staff/tokens/{T1}/complete', tok=SUE)[0] == 403)
ck("other branch staff cannot act (403)", call('POST', f'/api/staff/tokens/{T1}/start', tok=BOB)[0] == 403)
ck('customer cannot use staff api 403', call('POST', '/api/staff/counter/call-next', tok=custs[0])[0] == 403)
ck('cannot cancel SERVING after start', (call('POST', f'/api/staff/tokens/{T1}/start', tok=SAM)[0] == 200) and call('POST', f'/api/customer/tokens/{T1}/cancel', tok=custs[0])[0] == 409)
ck('start twice 409', call('POST', f'/api/staff/tokens/{T1}/start', tok=SAM)[0] == 409)
s, r = call('POST', f'/api/staff/tokens/{T1}/complete', tok=SAM); ck('complete', s == 200 and r['current'] is None and r['stats']['servedToday'] == 1)
# hold / recall
s, r = call('POST', '/api/staff/counter/call-next', tok=SAM); T2 = r['current']['id']; ck('next is A-... (FIFO)', r['current']['code'] in ('R-1', 'A-2'), r['current']['code'])
s, r = call('POST', f'/api/staff/tokens/{T2}/hold', tok=SAM); ck('hold', s == 200 and r['current'] is None and any(h['id'] == T2 for h in r['held']))
s, r = call('POST', '/api/staff/counter/call-next', tok=SAM); T3 = r['current']['id']
s, r = call('POST', f'/api/staff/tokens/{T3}/skip', tok=SAM); ck('skip', s == 200 and any(h['id'] == T3 and h['status'] == 'SKIPPED' for h in r['held']))
s, r = call('POST', f'/api/staff/tokens/{T2}/recall', tok=SAM); ck('recall held -> back to WAITING', s == 200 and any(w['id'] == T2 for w in r['waiting']))
s, r = call('POST', f'/api/staff/tokens/{T3}/recall', tok=SAM); ck('recall skipped -> WAITING at the back', s == 200 and r['waiting'][-1]['id'] == T3)
s, r = call('POST', '/api/staff/counter/call-next', tok=SAM); cur = r['current']['id']
s, r = call('POST', f'/api/staff/tokens/{cur}/recall', tok=SAM); ck('recall called token re-notifies', s == 200 and r['current']['id'] == cur)
# transfer
ck('transfer to other branch refused 409', call('POST', f'/api/staff/tokens/{cur}/transfer', {'serviceId': S3}, SAM)[0] == 409)
other = S2 if True else None
s, r = call('POST', f'/api/staff/tokens/{cur}/transfer', {'serviceId': S2}, SAM); ck('transfer within branch', s == 200 and r['current'] is None, r)
s, r = call('GET', f'/api/customer/tokens/{cur}', tok=[c for c in custs if call('GET', f'/api/customer/tokens/{cur}', tok=c)[0] == 200][0]); ck('transferred token WAITING again', r['status'] == 'WAITING', r['status'])
ck('transfer missing body 400', call('POST', f'/api/staff/tokens/{cur}/transfer', {}, SAM)[0] == 400)
# inactive counter cannot call
call('POST', f'/api/admin/counters/{C2}/toggle', tok=AT)
ck('inactive counter call-next 409', call('POST', '/api/staff/counter/call-next', tok=SUE)[0] == 409)
call('POST', f'/api/admin/counters/{C2}/toggle', tok=AT)
# customer cancel + admin cancel
s, r = call('GET', '/api/customer/tokens/active', tok=custs[4]); T5 = r[0]['id']
ck('customer cancels own waiting token', call('POST', f'/api/customer/tokens/{T5}/cancel', tok=custs[4])[1]['status'] == 'CANCELLED')
ck('cancel twice 409', call('POST', f'/api/customer/tokens/{T5}/cancel', tok=custs[4])[0] == 409)
s, r = call('GET', '/api/admin/queues?branchId=' + str(BR1), tok=AT); ck('admin queue monitor', s == 200 and r[0]['waiting'] is not None)
wid = r[0]['waiting'][0]['id']
ck('admin cancels a waiting token', call('POST', f'/api/admin/tokens/{wid}/cancel', tok=AT)[0] == 200)
ck('admin cannot cancel other org token', call('POST', f'/api/admin/tokens/{TN}/cancel', tok=login('admin@xyz.com', 'admin123'))[0] == 403)

sec('WALK-INS WITHOUT AN ACCOUNT')
call('PUT', '/api/admin/organization', {'name': 'Test Clinic ' + U, 'maxQueueSize': 0, 'maxActiveTokensPerCustomer': 1, 'approachingThreshold': 2}, AT)
s, r = call('POST', '/api/staff/walk-ins', {'serviceId': S1, 'name': 'Mrs. Rao'}, SAM); ck('staff adds a walk-in', s == 200 and r['token']['code'].startswith('A-') and r['token']['branchName'] == 'Main Branch' and r['token']['peopleAhead'] > 0, r); W1 = r['token']['id'] if s == 200 else 0
ck('walk-in is in the waiting list by name', any(w['id'] == W1 and w['customerName'] == 'Mrs. Rao' for w in r['state']['waiting']))
s, r = call('POST', '/api/staff/walk-ins', {'serviceId': S1}, SAM); ck('name is optional', s == 200 and any(w['id'] == r['token']['id'] and w['customerName'] == 'Walk-in' for w in r['state']['waiting'])); W2 = r['token']['id']
ck('walk-in at another branch 403', call('POST', '/api/staff/walk-ins', {'serviceId': S3}, SAM)[0] == 403)
ck('walk-in name too long 400', call('POST', '/api/staff/walk-ins', {'serviceId': S1, 'name': 'x' * 101}, SAM)[0] == 400)
ck('walk-in without service 400', call('POST', '/api/staff/walk-ins', {}, SAM)[0] == 400)
ck('customer cannot add walk-ins 403', call('POST', '/api/staff/walk-ins', {'serviceId': S1}, custs[0])[0] == 403)
ck('customer cannot read a walk-in token 403', call('GET', f'/api/customer/tokens/{W1}', tok=custs[0])[0] == 403)
ck('admin cancels walk-ins', all(call('POST', f'/api/admin/tokens/{w}/cancel', tok=AT)[0] == 200 for w in (W1, W2)))

sec('FEEDBACK')
ck('feedback before completion 409', call('POST', f'/api/customer/tokens/{T2}/feedback', {'serviceQuality': 5, 'waitingExperience': 5, 'staffBehaviour': 5}, custs[1])[0] in (409, 403))
ck('feedback on others token 403', call('POST', f'/api/customer/tokens/{T1}/feedback', {'serviceQuality': 5, 'waitingExperience': 5, 'staffBehaviour': 5}, custs[1])[0] == 403)
ck('rating 6 -> 400', call('POST', f'/api/customer/tokens/{T1}/feedback', {'serviceQuality': 6, 'waitingExperience': 5, 'staffBehaviour': 5}, custs[0])[0] == 400)
ck('rating 0 -> 400', call('POST', f'/api/customer/tokens/{T1}/feedback', {'serviceQuality': 0, 'waitingExperience': 5, 'staffBehaviour': 5}, custs[0])[0] == 400)
s, r = call('POST', f'/api/customer/tokens/{T1}/feedback', {'serviceQuality': 5, 'waitingExperience': 4, 'staffBehaviour': 5, 'comment': '<b>Good</b> service'}, custs[0]); ck('feedback ok', s == 200, r)
ck('feedback twice 409', call('POST', f'/api/customer/tokens/{T1}/feedback', {'serviceQuality': 5, 'waitingExperience': 4, 'staffBehaviour': 5}, custs[0])[0] == 409)
s, r = call('GET', '/api/admin/feedback', tok=AT); ck('admin sees feedback + summary', r['summary']['count'] == 1 and r['summary']['overall'] == 4.7 and r['items'][0]['comment'] == '<b>Good</b> service', r['summary'])
s, r = call('GET', '/api/customer/tokens/history', tok=custs[0]); ck('history shows COMPLETED + feedbackGiven', r[0]['status'] == 'COMPLETED' and r[0]['feedbackGiven'])

sec('NOTIFICATIONS')
s, r = call('GET', '/api/customer/notifications', tok=custs[0]); types = {n['type'] for n in r['items']}
ck('customer1 got TOKEN_CREATED, CALLED, COMPLETED', {'TOKEN_CREATED', 'CALLED', 'COMPLETED'} <= types, types); ck('unread count', r['unread'] == len(r['items']))
ck('mark read', call('POST', '/api/customer/notifications/read', tok=custs[0])[1]['marked'] >= 3 and call('GET', '/api/customer/notifications', tok=custs[0])[1]['unread'] == 0)
all_types = set()
for c in custs: all_types |= {n['type'] for n in call('GET', '/api/customer/notifications', tok=c)[1]['items']}
print('   notification types seen across customers:', sorted(all_types))
ck('HELD/SKIPPED/RECALLED/TRANSFERRED/CANCELLED/APPROACHING all fired', {'HELD', 'SKIPPED', 'RECALLED', 'TRANSFERRED', 'CANCELLED', 'APPROACHING'} <= all_types, all_types)

# ------------------------------------------------------------------ APPOINTMENTS
sec('APPOINTMENTS')
now = datetime.datetime.now(); today = now.date().isoformat(); tomorrow = (now.date() + datetime.timedelta(days=1)).isoformat()
s, slots = call('GET', f'/api/public/services/{S1}/slots?date={today}'); ck('slots exist', s == 200 and len(slots) > 20)
future = [x for x in slots if x['available']]
ck('past slots are unavailable', any(not x['available'] for x in slots) and all(x['start'] > (now - datetime.timedelta(minutes=30)).strftime('%Y-%m-%dT%H:%M') for x in future))
ck('bad date 400', call('GET', f'/api/public/services/{S1}/slots?date=garbage')[0] == 400)
cur_slot = next(x for x in future)   # earliest bookable = the current / next slot
ac = newcust(20)
s, r = call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': cur_slot['start']}, ac); ck('book appointment', s == 200 and r['status'] == 'BOOKED', r); AP1 = r['id']
ck('double-book same slot 409', call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': cur_slot['start']}, ac)[0] == 409)
ac2 = newcust(21)
ck('slot full (capacity 1) 409', call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': cur_slot['start']}, ac2)[0] == 409)
ck('past slot 409', call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': slots[0]['start']}, ac2)[0] in (409, 400))
ck('invalid (unaligned) slot 400', call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': today + 'T10:07'}, ac2)[0] == 400)
ck('garbage slot 400', call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': 'tomorrow'}, ac2)[0] == 400)
s, r = call('GET', f'/api/public/services/{S1}/slots?date={today}'); ck('slot shows full', [x for x in r if x['start'] == cur_slot['start']][0]['remaining'] == 0)
s, r = call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': tomorrow + 'T10:00'}, ac2); ck('book tomorrow', s == 200, r); APF = r['id']
ck('check-in too early (tomorrow) 409', call('POST', f'/api/customer/appointments/{APF}/checkin', tok=ac2)[0] == 409)
ck('cancel own appointment', call('POST', f'/api/customer/appointments/{APF}/cancel', tok=ac2)[1]['status'] == 'CANCELLED')
ck('cancel twice 409', call('POST', f'/api/customer/appointments/{APF}/cancel', tok=ac2)[0] == 409)
ck("can't check in someone else's appointment 403", call('POST', f'/api/customer/appointments/{AP1}/checkin', tok=ac2)[0] == 403)
s, r = call('POST', f'/api/customer/appointments/{AP1}/checkin', tok=ac); ck('check-in -> APPOINTMENT priority token', s == 200 and r['type'] == 'APPOINTMENT', r); APT = r['id']
s, st = call('GET', '/api/staff/counter', tok=SUE); ck('priority token is first in queue', st['next']['id'] == APT and st['waiting'][0]['priority'], st['next'])
s, r = call('GET', '/api/customer/appointments', tok=ac); ck('appointment shows CHECKED_IN + token code', r[0]['status'] == 'CHECKED_IN' and r[0]['tokenCode'], r)
ck('check-in twice 409', call('POST', f'/api/customer/appointments/{AP1}/checkin', tok=ac)[0] == 409)
s, r = call('GET', f'/api/admin/appointments?date={today}', tok=AT); ck('admin appointments by date', s == 200 and len(r) >= 1)
ac3 = newcust(22); nxt = future[1]
s, r = call('POST', '/api/customer/appointments', {'serviceId': S1, 'slotStart': nxt['start']}, ac3); AP3 = r['id']
ck('admin cancels customer appointment', call('POST', f'/api/admin/appointments/{AP3}/cancel', tok=AT)[0] == 200)
ck('customer notified of admin cancel', any(n['type'] == 'APPOINTMENT' and 'cancelled' in n['message'] for n in call('GET', '/api/customer/notifications', tok=ac3)[1]['items']))

# ------------------------------------------------------------------ ANALYTICS
sec('ANALYTICS / AI')
s, r = call('GET', '/api/admin/analytics/summary', tok=AT); ck('summary all', s == 200 and r['customersToday'] >= 5, r)
s, r2 = call('GET', f'/api/admin/analytics/summary?branchId={BR2}', tok=AT); ck('summary per branch differs', r2['customersToday'] == 1, r2)
s, r = call('GET', '/api/admin/analytics/charts?days=7', tok=AT); ck('charts', s == 200 and len(r['dailyTraffic']) == 7 and 'counterUtilization' in r and len(r['customersPerHour']) > 0)
ck('charts days clamp', call('GET', '/api/admin/analytics/charts?days=9999', tok=AT)[0] == 200)
ck('peak hours', call('GET', '/api/admin/analytics/peak-hours', tok=AT)[0] == 200)
s, r = call('GET', '/api/admin/analytics/branches', tok=AT); ck('branch comparison', s == 200 and {b['name'] for b in r} == {'Main Branch', 'North'})
ck('customers list', any(c['visits'] >= 1 for c in call('GET', '/api/admin/customers', tok=AT)[1]))
# recommendation: fill queue with 1 operational counter
call('POST', f'/api/admin/counters/{C2}/toggle', tok=AT)       # deactivate counter 2
call('PUT', '/api/admin/organization', {'name': 'Test Clinic ' + U, 'maxQueueSize': 0, 'maxActiveTokensPerCustomer': 1, 'approachingThreshold': 2}, AT)
s, r = call('POST', '/api/admin/demo/traffic?count=12', tok=AT); ck('demo traffic created guests', s == 200 and r['created'] == 12, r)
s, r = call('GET', f'/api/admin/analytics/recommendations?branchId={BR1}', tok=AT); ck('recommendation: Open Counter 2', len(r) >= 1 and 'Open Counter 2' in r[0]['recommendation'] and r[0]['severity'] in ('WARNING', 'CRITICAL'), r)
ck('recommendation names a counter that can be opened', r[0]['counterId'] == C2, r)
on = [call('POST', f'/api/admin/counters/{C2}/toggle?active=true', tok=AT) for _ in range(2)]; ck('"open" clicked twice keeps the counter open', all(s == 200 and x['active'] for s, x in on), on)
call('POST', f'/api/admin/counters/{C2}/toggle?active=false', tok=AT)
s, r = call('POST', '/api/admin/ml/retrain', tok=AT); ck('retrain endpoint', s == 200 and 'sentRecords' in r, r)
ck('customer cannot call admin 403', call('GET', '/api/admin/analytics/summary', tok=custs[0])[0] == 403)
ck('staff cannot call admin 403', call('GET', '/api/admin/staff', tok=SAM)[0] == 403)

sec('MULTI-TENANT ISOLATION')
XT = login('admin@xyz.com', 'admin123')
for name, (m, p, b) in {'read branch': ('GET', f'/api/admin/queues?branchId={BR1}', None), 'edit branch': ('PUT', f'/api/admin/branches/{BR1}', {'name': 'h'}), 'del branch': ('DELETE', f'/api/admin/branches/{BR1}', None),
        'edit dept': ('PUT', f'/api/admin/departments/{D1}', {'name': 'h'}), 'del dept': ('DELETE', f'/api/admin/departments/{D1}', None), 'edit service': ('PUT', f'/api/admin/services/{S1}', {'departmentId': D1, 'name': 'h', 'prefix': 'H'}),
        'edit counter': ('PUT', f'/api/admin/counters/{C1}', {'number': 1, 'branchId': BR1}), 'toggle counter': ('POST', f'/api/admin/counters/{C1}/toggle', None), 'edit staff': ('PUT', f'/api/admin/staff/{ST1}', {'name': 'h', 'email': 'h@h.com'}),
        'del staff': ('DELETE', f'/api/admin/staff/{ST1}', None), 'cancel appt': ('POST', f'/api/admin/appointments/{AP3}/cancel', None), 'analytics': ('GET', f'/api/admin/analytics/charts?branchId={BR1}', None)}.items():
    ck('XYZ admin blocked: ' + name, call(m, p, b, XT)[0] == 403)
ck('XYZ admin sees none of our staff', all(not x['email'].endswith(f'{U}@t.com') for x in call('GET', '/api/admin/staff', tok=XT)[1]))

sec('STAFF / SERVICE / BRANCH DELETE RULES')
s, r = call('PUT', f'/api/admin/staff/{ST3}', {'name': 'Bob2', 'email': f'bob{U}@t.com', 'password': 'newpass1', 'active': False}, AT); ck('edit staff (deactivate + new pw)', s == 200)
ck('deactivated staff cannot login', login(f'bob{U}@t.com', 'newpass1') is None)
s, r = call('PUT', f'/api/admin/staff/{ST3}', {'name': 'Bob2', 'email': f'bob{U}@t.com', 'active': True}, AT); ck('reactivate', login(f'bob{U}@t.com', 'newpass1') is not None)
ck('delete branch with depts refused 409', call('DELETE', f'/api/admin/branches/{BR2}', tok=AT)[0] == 409)
ck('delete dept with services refused 409', call('DELETE', f'/api/admin/departments/{D2}', tok=AT)[0] == 409)
s, r = call('DELETE', f'/api/admin/services/{S3}', tok=AT); ck('service with history -> deactivated not deleted', s == 200 and r.get('deleted') is False, r)
ck('inactive service cannot be taken 400', call('POST', '/api/customer/tokens', {'serviceId': S3}, newcust(30))[0] == 400)
s, r = call('DELETE', f'/api/admin/counters/{C1}', tok=AT); ck('counter with history -> deactivated', s == 200 and r.get('deleted') is False, r)
s, r = call('DELETE', f'/api/admin/staff/{ST2}', tok=AT); ck('delete staff (unassigns counter)', s == 200)
s, r = call('POST', '/api/admin/counters', {'number': 50, 'branchId': BR1, 'active': False}, AT); ck('new counter deletable', call('DELETE', f'/api/admin/counters/{r["id"]}', tok=AT)[1]['deleted'] is True)


sec('CLOSED BRANCH, LOST ACCESS, NEXT-IN-LINE ESTIMATE')
s, r = call('POST', '/api/auth/register-organization', {'organizationName': 'Rules ' + U, 'adminName': 'R', 'email': f'rules{U}@t.com', 'password': 'secret1'}); RT = r['token']
RB = call('GET', '/api/admin/branches', tok=RT)[1][0]['id']
def hours(o, c, active=True): return call('PUT', f'/api/admin/branches/{RB}', {'name': 'Main Branch', 'openTime': o, 'closeTime': c, 'active': active}, RT)[0]
RD = call('POST', '/api/admin/departments', {'name': 'D', 'branchId': RB}, RT)[1]['id']
RS = call('POST', '/api/admin/services', {'departmentId': RD, 'name': 'S', 'prefix': 'S', 'defaultServiceMinutes': 10}, RT)[1]['id']
RU = call('POST', '/api/admin/staff', {'name': 'Rita', 'email': f'rita{U}@t.com', 'password': 'staff12'}, RT)[1]['id']
call('POST', '/api/admin/counters', {'number': 1, 'branchId': RB, 'departmentId': RD, 'staffId': RU, 'active': True}, RT)
RITA = login(f'rita{U}@t.com', 'staff12'); rc = [newcust(40 + i) for i in range(3)]
hours('13:00', '14:00') if now.hour < 12 else hours('01:00', '02:00')
s, r = call('POST', '/api/customer/tokens', {'serviceId': RS}, rc[0]); ck('closed branch refuses tokens, says why', s == 409 and 'closed' in r['error'], r)
ck('catalog says closed', call('GET', f'/api/public/branches/{RB}')[1]['openNow'] is False)
hours('00:00', '23:59'); ck('catalog says open', call('GET', f'/api/public/branches/{RB}')[1]['openNow'] is True)
s, r = call('POST', '/api/customer/tokens', {'serviceId': RS}, rc[0]); ck('free counter: 0 min and no prediction label', s == 200 and r['estimatedWaitMinutes'] == 0 and r['predictionSource'] is None, r); R1 = r['id']
call('POST', '/api/staff/counter/call-next', tok=RITA); call('POST', f'/api/staff/tokens/{R1}/start', tok=RITA)
s, r = call('POST', '/api/customer/tokens', {'serviceId': RS}, rc[1]); ck('next in line waits for the customer being served', r['peopleAhead'] == 0 and 5 <= r['estimatedWaitMinutes'] <= 20 and r['predictionSource'] in ('ML', 'FORMULA'), r); R2 = r['id']
print('   next in line, 10-min service just started:', r['estimatedWaitMinutes'], 'min via', r['predictionSource'])
call('PUT', f'/api/admin/staff/{RU}', {'name': 'Rita', 'email': f'rita{U}@t.com', 'active': False}, RT)
ck('deactivated staff: open session stops at once', call('POST', '/api/staff/counter/call-next', tok=RITA)[0] == 401)
s, r = call('GET', f'/api/customer/tokens/{R1}', tok=rc[0]); ck('their customer is back in the queue, first', r['status'] == 'WAITING' and r['peopleAhead'] == 0, r)
call('POST', '/api/admin/branches', {'name': 'Other'}, RT)
ck('branch deactivated', hours('00:00', '23:59', False) == 200)
ck('deactivated branch refuses tokens', call('POST', '/api/customer/tokens', {'serviceId': RS}, rc[2])[0] == 409)
ck('deactivated branch refuses appointments', call('POST', '/api/customer/appointments', {'serviceId': RS, 'slotStart': tomorrow + 'T10:00'}, rc[2])[0] == 409)

print(f'\n===== API TESTS: {PASS} passed, {FAIL} failed =====')
for f in FAILS: print(' -', f)
sys.exit(1 if FAIL else 0)
