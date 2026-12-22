# API reference

Base address: `http://localhost:8080`. Requests and answers are JSON.

## Basics

Log in to get a token, then send it with each request. It is valid for 12 hours.

```bash
curl -s http://localhost:8080/api/auth/login -H 'Content-Type: application/json' -d '{"email":"demo@demo.com","password":"demo123"}'
```

```json
{ "token": "eyJhbGciOi...", "user": { "id": 1, "name": "Demo Customer", "email": "demo@demo.com", "phone": null, "role": "CUSTOMER", "orgId": null, "orgName": null } }
```

```bash
curl -s http://localhost:8080/api/customer/tokens/active -H 'Authorization: Bearer PASTE_TOKEN_HERE'
```

**Errors** from the application look like this: `{"error": "Service not found"}`. A request with the wrong role gets the standard Spring answer, which also has `status` and `path`.

| Code | Meaning |
|---|---|
| 400 | Missing or invalid input |
| 401 | Not logged in, expired, or account deactivated. Usually without a body |
| 403 | Logged in, but not allowed (wrong role or not your data) |
| 404 | Does not exist |
| 409 | Not possible right now, for example queue full or branch closed |
| 500 | Unexpected error, details are in the server log |

Times ending in `Z` are UTC. Appointment times such as `2026-12-23T09:00` are local time.

## Accounts: `/api/auth`

| Method and path | Body | Answer |
|---|---|---|
| `POST /login` | `email`, `password` | `token`, `user` |
| `POST /register` | `name`, `email`, `password` (6+), `phone`? | as login; creates a customer |
| `POST /register-organization` | `organizationName`, `adminName`, `email`, `password`, `type`?, `address`?, `phone`? | as login; creates organization, main branch and admin |
| `GET /me` | | `user` of the current login |

`?` marks optional fields.

## Public: `/api/public` (no login)

| Path | Answer |
|---|---|
| `GET /organizations?q=` | Organizations, optionally filtered |
| `GET /organizations/{id}?lat=&lng=` | Organization with `branchList`; nearest first if a location is given |
| `GET /branches/{id}` | Departments and services with live queue and estimate |
| `GET /branches/{id}/board` | Data of the display board |
| `GET /organizations/{id}/board` | Board of the first branch |
| `GET /services/{id}/slots?date=2026-12-23` | Appointment slots |

One service inside `GET /branches/1`:

```json
{ "id": 1, "name": "Doctor Consultation", "prefix": "A", "waiting": 13, "activeCounters": 2,
  "estimatedWaitMinutes": 44, "predictionSource": "ML", "avgServiceMinutes": 7.6 }
```

`predictionSource` is `ML`, `FORMULA`, or `null` when a counter is free now. Branches also have `active` and `openNow`.

One slot: `{ "start": "2026-12-23T09:00", "time": "09:00", "remaining": 2, "available": true }`

## Customer: `/api/customer`

| Method and path | Body | Notes |
|---|---|---|
| `POST /tokens` | `serviceId` | Take a token |
| `GET /tokens/active` | | Open tokens |
| `GET /tokens/history` | | Last 50 finished, skipped or cancelled |
| `GET /tokens/{id}` | | One own token |
| `POST /tokens/{id}/cancel` | | Not while being served |
| `POST /tokens/{id}/feedback` | `serviceQuality`, `waitingExperience`, `staffBehaviour` (1-5), `comment`? | Once, after completion |
| `POST /appointments` | `serviceId`, `slotStart` | `slotStart` is the `start` of a slot |
| `GET /appointments` | | Last 50 |
| `POST /appointments/{id}/cancel` | | |
| `POST /appointments/{id}/checkin` | | Returns a priority token |
| `GET /notifications` | | `unread` and the last 50 `items` |
| `POST /notifications/read` | | Marks all as read |

A token:

```json
{ "id": 2802, "code": "A-13", "status": "WAITING", "type": "WALK_IN",
  "orgId": 1, "orgName": "ABC Hospital", "branchName": "Main Campus",
  "departmentName": "General Consultation", "serviceName": "Doctor Consultation",
  "position": 2, "peopleAhead": 1, "estimatedWaitMinutes": 2, "predictionSource": "ML",
  "activeCounters": 2, "counterNumber": null, "nowServing": "A-12",
  "createdAt": "2026-12-22T04:56:38Z", "calledAt": null, "completedAt": null, "feedbackGiven": false }
```

## Staff: `/api/staff`

Every action returns the new state of the counter screen: `counter`, `organization`, `branch`, `current`, `next`, `waitingCount`, `waiting`, `held`, `stats`, `history`, `services`.

| Method and path | Body | Token must be |
|---|---|---|
| `GET /counter` | | |
| `POST /counter/call-next` | | |
| `POST /tokens/{id}/start` | | `CALLED` |
| `POST /tokens/{id}/complete` | | `CALLED` or `SERVING` |
| `POST /tokens/{id}/skip` | | `CALLED` |
| `POST /tokens/{id}/hold` | | `CALLED` or `SERVING` |
| `POST /tokens/{id}/recall` | | at your counter, or `HELD` / `SKIPPED` |
| `POST /tokens/{id}/transfer` | `serviceId` | `CALLED` or `SERVING` |
| `POST /walk-ins` | `serviceId`, `name`? | Returns `token` and `state` |

## Admin: `/api/admin`

An admin only reaches data of their own organization. `[b]` means `?branchId=` is accepted.

| Method and path | Body or parameters |
|---|---|
| `GET`, `PUT /organization` | `name`, `type`?, `address`?, `phone`?, `openTime`?, `closeTime`?, `approachingThreshold`? (0-50), `maxQueueSize`?, `maxActiveTokensPerCustomer`? (1-10) |
| `GET`, `POST /branches` · `PUT`, `DELETE /branches/{id}` | `name`, `address`?, `phone`?, `latitude`?, `longitude`?, `openTime`?, `closeTime`?, `active`? |
| `GET` [b], `POST /departments` · `PUT`, `DELETE /departments/{id}` | `name`, `description`?, `branchId` (optional with one branch) |
| `GET` [b], `POST /services` · `PUT`, `DELETE /services/{id}` | `departmentId`, `name`, `prefix` (1-3), `defaultServiceMinutes`? (1-240), `slotMinutes`? (5-240), `slotCapacity`? (1-100), `active`? |
| `PUT /services/{id}/slots` | `?slotMinutes=&slotCapacity=` |
| `GET` [b], `POST /counters` · `PUT`, `DELETE /counters/{id}` | `number`, `name`?, `branchId`?, `departmentId`?, `staffId`?, `active`? |
| `POST /counters/{id}/toggle` | Switches on or off. `?active=true` or `false` sets the state directly |
| `GET`, `POST /staff` · `PUT`, `DELETE /staff/{id}` | `name`, `email`, `phone`?, `password` (required when creating), `active`? |
| `GET /queues` [b] | Live queues per department |
| `POST /tokens/{id}/cancel` | |
| `GET /appointments` | `?date=2026-12-23` |
| `POST /appointments/{id}/cancel` | |
| `GET /customers`, `GET /feedback` | |
| `GET /analytics/summary` [b] | Today's numbers |
| `GET /analytics/charts` [b] | `?days=14` (1-90) |
| `GET /analytics/peak-hours` [b] | Average per hour over 28 days, level `LOW` to `VERY_HIGH` |
| `GET /analytics/recommendations` [b] | Counters to open. `counterId` is `null` if staff must be assigned first |
| `GET /analytics/branches` | Comparison of branches |
| `POST /ml/retrain` | Trains now and returns the errors |
| `POST /demo/traffic` | `?count=10` (up to 60), adds demo customers |

`PUT` replaces the entry, so send all fields: leaving out `staffId` on a counter removes the staff member.

## WebSocket (STOMP)

Connect to `ws://localhost:8080/ws`.

| Subscribe to | Login | Message |
|---|---|---|
| `/topic/org/{orgId}/queue` | no | `{"type":"QUEUE_UPDATED","departmentId":1,"reason":"CALLED"}` |
| `/user/queue/notifications` | header `Authorization: Bearer …` in the CONNECT frame | `id`, `type`, `message`, `tokenId`, `read`, `createdAt` |

## ML service: `http://localhost:5000`

Used only by the application. It has no login, so do not open this port to others.

| Method and path | Body | Answer |
|---|---|---|
| `GET /health` | | Status and accuracy of the current model |
| `POST /predict` | `queue_length`, `active_counters`, `avg_service_minutes`, `hour`, `day_of_week` (0 = Monday) | `predicted_wait_minutes`, `formula_minutes`, `model` (real rows it was trained on) |
| `POST /train` | `records`: list of the fields above plus `wait_minutes` | Accuracy. **Replaces the model** |

```bash
curl -s http://localhost:5000/predict -H 'Content-Type: application/json' -d '{"queue_length":12,"active_counters":2,"avg_service_minutes":8,"hour":11,"day_of_week":0}'
```

```json
{ "predicted_wait_minutes": 45.2, "formula_minutes": 48.0, "model": 1050 }
```
