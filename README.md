# Smart Queue Management & Waiting-Time Prediction System

Digital tokens, appointments, live queue tracking and **machine-learning waiting-time prediction** for hospitals,
banks, government/college offices and service centers. One platform, many independent organizations — each with **one or more branches** — and three roles:
**Customer**, **Staff (counter operator)** and **Organization (Admin)** — there is no super admin; an organization
registers itself and becomes its own admin.

```
 Browser (HTML + Bootstrap 5 + JS)                         Python ML service (Flask)
   customer.html  staff.html  admin.html  board.html        pandas · NumPy · scikit-learn
        │  REST (JWT)            ▲ WebSocket (STOMP)                ▲
        ▼                        │                                  │ POST /predict, /train
 ┌──────────────────────────────────────────────────────────────────┴───┐
 │ Spring Boot 3 (Java 21)                                                 │
 │  Spring MVC REST · Spring Security (JWT, roles) · WebSocket/STOMP       │
 │  QueueService · PredictionService · AppointmentService · Analytics      │
 │  Spring Data JPA / Hibernate                                            │
 └─────────────────────────────────┬──────────────────────────────────────┘
                                   ▼
                     PostgreSQL  (H2 file DB for zero-setup dev)
```

## Documentation

Detailed documentation is in [`docs/`](docs/README.md):
[Installation](docs/installation.md) ·
[User guide with screenshots](docs/user-guide.md) ·
[Architecture](docs/architecture.md) ·
[Queue rules](docs/queue-rules.md) ·
[Waiting-time prediction](docs/waiting-time-prediction.md) ·
[Database](docs/database.md) ·
[API reference](docs/api-reference.md) ·
[Configuration and security](docs/configuration-and-security.md) ·
[Testing](docs/testing.md) ·
[Demo and viva guide](docs/demo-and-viva.md)

## Quick start

**Requirements:** Java 21, Maven, Python 3.10+. (PostgreSQL optional.)

```bash
./run-local.sh            # ML service on :5000 + app on :8080, embedded H2 database
```

Open **http://localhost:8080**. The first start seeds two demo organizations with 14 days of simulated queue history,
so the charts, peak hours and the ML model have real data immediately.

| Role | Login | Password |
|---|---|---|
| Customer | `demo@demo.com` | `demo123` |
| Staff (ABC Hospital — Main Campus counters 1–5, City Clinic counter 1 = `staff6`) | `staff1@abc.com` … `staff6@abc.com` | `staff123` |
| Organization admin (ABC Hospital) | `admin@abc.com` | `admin123` |
| Organization admin (XYZ Bank, 2 branches; tellers `teller1..3@xyz.com`) | `admin@xyz.com` | `admin123` |

(The login page has one-click buttons that fill these in.)

### With PostgreSQL

```bash
sudo -u postgres psql -c "CREATE USER smartqueue WITH PASSWORD 'smartqueue';" -c "CREATE DATABASE smartqueue OWNER smartqueue;"
cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=postgres
```
Connection settings are environment variables (`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`) — see
`backend/src/main/resources/application-postgres.yml`. Tables are created automatically by Hibernate.

### Docker
`docker compose up --build` starts PostgreSQL + ML service + app on port 8080. *(The compose file is syntax-checked but I did not build the images in the development sandbox.)*

### Run the parts separately
```bash
cd ml-service && python3 -m venv .venv && .venv/bin/pip install -r requirements.txt && .venv/bin/python app.py
cd backend && mvn spring-boot:run          # tests: mvn test
```
If the ML service is not running the app keeps working and falls back to the classic formula
(`people ahead × avg service time ÷ active counters`, plus the time left for customers being served); the customer UI then shows "Estimate" instead of "AI estimate".

## Suggested demo script (5 minutes)

0. **Multi-branch**: ABC Hospital has *Main Campus* and *City Clinic*, XYZ Bank has *Mumbai Fort* and *Bandra*. As a customer click **Find nearest branch** (browser location) and note the distance ordering; take a token at City Clinic, then log in as `staff6@abc.com` (City Clinic) vs `staff1@abc.com` (Main Campus) — only City Clinic's counter sees it. In the admin console use the **branch switcher** (top bar) and the **Branch comparison** table.
1. **Admin** (`admin@abc.com`) → *Counters* → switch off Counter 2 at Main Campus → *Live queues* → **Simulate 10 walk-ins** four times → *Dashboard*: KPIs, charts, peak hours (11 AM = very high) and the **smart counter recommendation** (“Long queue detected … Open Counter 2”) → **Open counter**. Full script: [Demo and viva guide](docs/demo-and-viva.md).
2. **Customer** (`demo@demo.com`) → *Get token* → ABC Hospital → Doctor Consultation → **Get token**: token, people ahead, AI-estimated wait.
3. **Staff** (`staff1@abc.com`, second browser window) → **CALL NEXT** … → the customer's screen flips to *“It's your turn! Proceed to Counter 1”* instantly with a toast notification (WebSocket, no refresh). Try **Hold / Skip / Recall / Transfer / Complete**.
4. **Customer** → rate the visit (3 star ratings + comment) → **Admin → Feedback** shows it.
5. **Walk-in without a phone**: Staff → *Add walk-in customer* → choose the service → **Give token** → *Print ticket*.
   **QR code**: Admin → *Branches* → **QR** → type this computer's network address (phones cannot open `localhost`) → print, or scan it with a phone on the same Wi-Fi.
6. **Appointments**: customer → *Get token → Book* → pick a slot → *Appointments → Check in* → gets a **priority token** that jumps the walk-in queue.
7. **Admin → Display board** opens `board.html?org=1`, a TV-style "now serving" screen.
8. **Admin → Settings & AI → Re-train model** shows the model's error vs. the plain formula.

> **Presenting outside 09:00-17:00?** Customers can only take tokens during a branch's opening hours. Change the hours under
> Admin → *Branches*, or start with `ENFORCE_OPENING_HOURS=false ./run-local.sh`.

## Features → requirement checklist

| Requirement | Where |
|---|---|
| Customer: register/login, search organizations, services, live queue, digital token, appointment, people ahead, ETA, real-time tracking, notifications, cancel, history, rating | `customer.html`, `CustomerController`, `PublicController` |
| Staff: counter view, call next, skip, hold, recall, start, complete, transfer, history, avg service time | `staff.html`, `StaffController`, `QueueService` |
| Organization self-registration (creates the admin), departments, services, counters, staff accounts, queue rules, appointments, customers, feedback | `index.html` (Register organization), `AdminController` |
| Analytics: daily customers, avg wait & service time, peak hours, queue length, counter utilization, completed vs cancelled | `AnalyticsService`, Admin → Dashboard (Chart.js) |
| Waiting-time prediction (queue, counters, avg service time, hour, weekday, history) | `PredictionService` + `ml-service/` |
| Peak-hour detection (LOW / MEDIUM / HIGH / VERY HIGH) | `AnalyticsService.peakHours` |
| Smart counter recommendation | `AnalyticsService.recommendations` |
| Appointment + walk-in | `AppointmentService` (slots, booking, check-in → priority token); `QueueService.addWalkIn` (staff give a printed token to people without a phone or account) |
| Branch QR code | Admin → Branches → QR (`vendor/qrcode.js`, drawn in the browser); opens `customer.html?branch=ID` and survives login/sign-up |
| Notifications: token created, approaching, counter assigned/called, delayed, appointment reminder, completed | `NotificationService`, `QueueService`, `Jobs` — in-app + WebSocket push; e-mail optional |
| WebSocket real-time updates | `WebSocketConfig`, `EventPublisher` (STOMP) |
| Multi-branch + location | `Branch` entity; per-branch queues, counters, staff, hours and analytics; nearest-branch by distance (haversine on branch latitude/longitude, no map API key); OpenStreetMap links to view a branch. Embedded interactive maps/Google Maps are not included |

## How the waiting-time prediction works

`ml-service/model.py` does **not** predict minutes directly. It learns a *multiplier* on the textbook formula:

```
base = when the next counter is free for you: customers being served finish first, then the people ahead are
       spread over the counters (≈ people_ahead × avg_service_minutes ÷ active_counters)
wait = base × m(hour, weekday, load per counter, counters, avg service, weekend, lunch)
```
If a counter is free right now the answer is simply 0 and no prediction label is shown.
`m` is learned by a scikit-learn `GradientBoostingRegressor`. Predicting a ratio lets the model handle queue lengths
longer than any it has seen (a tree can't extrapolate raw minutes, but it can extrapolate a base × factor).

* **Training data** — every completed token stores a snapshot taken *when the customer joined* (work ahead including
  customers being served, active counters, avg service time) plus the real wait up to the **first** call, so holds and transfers do not distort it. The backend sends these to `POST /train` at start-up and every night (02:30), and on demand
  from the admin screen.
* **Cold start** — until ~60 real rows exist the model trains on a small synthetic prior (rush hours slower, weekends calmer); as real data grows the prior's weight fades.
* **Seed data result** (14 simulated days, 1040 training rows, 20 % hold-out): mean error **2.5 min vs 2.75 min** for the formula alone. The gap is small because the formula now counts customers being served; numbers change a little with the day you seed.
  Note this data is *simulated by this project*, so treat it as a demonstration that the pipeline works, not as a real-world accuracy claim.
* `avg_service_minutes` per service = last 14 days of real completed tokens, blended with the default you configure (acts like 3 pseudo-observations).

## Queue logic (the rules worth knowing for viva questions)

* Token codes are `<service prefix>-<daily sequence>` (e.g. `A-57`), numbered per service per day.
* **Branches are fully separate queues**: a department, counter, token and appointment belongs to one branch; a counter serves one department of its branch (or all of that branch's departments); only counters of the same branch count in a wait estimate; tokens can only be transferred within a branch. Counter numbers and token numbers are unique per branch/service, not globally. Staff work at the one counter they are assigned to, so they belong to one branch at a time.
* A **department** is the queue; **counters** serve one department (or all). Waiting order = appointment check-ins first, then by arrival time.
* Statuses: `WAITING → CALLED → SERVING → COMPLETED`, plus `HELD`, `SKIPPED`, `CANCELLED`. A held customer keeps their place when recalled; a skipped (no-show) customer goes to the back.
* A counter is *operational* only when switched on **and** staffed; only operational counters count in the estimate.
* All queue mutations run under one lock + one DB transaction, so two counters can never call the same token (covered by a concurrency test).
* Notification triggers: token created · **approaching** (≤ N people ahead, N configurable) · **called** (with counter number) · **delayed** (real wait > promise + 15 min) · appointment reminder (30 min before) · completed (with rating prompt).

* Customers can take a token only during the branch's opening hours; appointments can be booked any time and staff may add walk-ins any time. A deactivated branch accepts nobody.
* Tokens not finished by midnight are closed as `CANCELLED` ("Expired at end of day"), nightly and at start-up.
* Deactivating a staff account ends their open session at once and puts the customer at their counter back in the queue at the same place.

## REST API (all JSON; `Authorization: Bearer <jwt>`)

| Area | Endpoints |
|---|---|
| Auth | `POST /api/auth/register` · `/register-organization` · `/login` · `GET /api/auth/me` |
| Public | `GET /api/public/organizations[?q=]` · `/organizations/{id}[?lat=&lng=]` (branches, nearest first when a location is given) · `/branches/{id}` (services + live queue) · `/branches/{id}/board` · `/services/{id}/slots?date=` |
| Customer | `POST /api/customer/tokens` · `GET /tokens/active` · `/tokens/history` · `/tokens/{id}` · `POST /tokens/{id}/cancel` · `/tokens/{id}/feedback` · `POST/GET /appointments` · `/appointments/{id}/checkin` · `/appointments/{id}/cancel` · `GET /notifications` · `POST /notifications/read` |
| Staff | `GET /api/staff/counter` · `POST /walk-ins` · `POST /counter/call-next` · `/tokens/{id}/start|complete|skip|hold|recall|transfer` |
| Admin | `/api/admin/organization` · `branches` · `departments` · `services` · `counters` (+`/toggle`) · `staff` · `queues` · `appointments` · `customers` · `feedback` · `analytics/summary|charts|peak-hours|recommendations|branches` (all except `branches` accept `?branchId=`; `queues`, `counters`, `departments`, `services` too) · `POST ml/retrain` · `POST demo/traffic` |
| WebSocket | `ws://host/ws` (STOMP). Subscribe `/topic/org/{orgId}/queue` (queue changed) and `/user/queue/notifications` (private; send the JWT in the CONNECT `Authorization` header) |
| ML service | `POST :5000/predict` · `POST :5000/train` · `GET :5000/health` |

## Database (JPA entities)

`Organization` 1─* `Branch` 1─* `Department` 1─* `ServiceType` · `Branch` 1─* `Counter` (─ `AppUser` staff) ·
`QueueToken` (org, department, service, customer, counter, timestamps + join-time snapshot) ·
`Appointment` (→ `QueueToken` after check-in) · `Feedback` 1─1 `QueueToken` · `Notification` ─ `AppUser`.
Roles live on `AppUser.role` (`CUSTOMER`, `STAFF`, `ADMIN`); staff/admin belong to one organization and every admin
query is scoped to it (cross-organization access returns 403 — checked manually against the running app).

## Project layout

```
backend/    Spring Boot app  (src/main/java/com/smartqueue/{model,repo,service,web,security,config})
            static frontend in src/main/resources/static  (vendor/ = Bootstrap, Chart.js, STOMP — works offline)
            tests in src/test  (31 tests: queue rules, estimates, walk-ins, opening hours, priority, concurrency, notifications, multi-branch, migration, security, scheduled jobs)
            tests/api_test.py      end-to-end REST test (189 checks; `BASE_URL` for another address) - run against a running app:  python3 tests/api_test.py
            tests/ui_test.js       browser test (75 checks, Playwright) - run against a running app:  node tests/ui_test.js
ml-service/ Flask API + scikit-learn model
docker-compose.yml · run-local.sh
```

## Configuration (`backend/src/main/resources/application.yml`)

`JWT_SECRET` (**change in production**), `ML_URL`, `APP_TIMEZONE` (e.g. `Asia/Kolkata`; defaults to the server's zone — it decides what "today" and the opening hours mean), `SEED_DEMO=false` to start empty, `ENFORCE_OPENING_HOURS=false` to allow tokens at any time,
`app.mail.enabled=true` + `spring.mail.*` to send e-mails, `app.recommend.*` thresholds.

## Known limitations (be upfront about these in your report)

* **Single server instance**: the queue lock and the STOMP broker are in-process. Scaling to several instances needs a DB row lock / `SELECT … FOR UPDATE SKIP LOCKED` and an external broker (RabbitMQ/Redis).
* JWT is kept in `localStorage` (fine for a college project; use httpOnly cookies for production). There is no password reset or e-mail verification.
* Appointment slots are fixed-length per service within the organization's opening hours; there is no holiday calendar.
* Walk-ins without an account get a printed ticket and watch the display board; they receive no notifications.
* Customer notifications are in-app (+ browser notification when the tab is hidden) and optional e-mail; no SMS/push.
* Appointment reminders, “queue delayed” alerts and missed-appointment handling are unit-tested by calling the job methods directly; the timers themselves (60 s / 02:30 nightly re-train) are not waited for.
* Demo history is simulated; real accuracy of the ML model depends on real data.
* No embedded interactive map: branches have optional coordinates (nearest-branch ordering, OpenStreetMap links) but there is no Google Maps integration, routing or travel-time estimate.
* A customer can hold one active token per organization (default rule), regardless of branch.
* ML training pools all branches' history; a per-branch model is a possible extension.
* Databases created before multi-branch are upgraded automatically at start-up (a "Main Branch" is created and existing data attached; tested on H2 only).
