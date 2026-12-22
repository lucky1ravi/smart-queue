# Architecture

## The parts

```mermaid
flowchart LR
    subgraph Browser
        C[customer.html]
        S[staff.html]
        A[admin.html]
        B[board.html]
    end
    subgraph App["Spring Boot application, port 8080"]
        W[REST controllers]
        V[Services: queue, prediction, appointments, analytics]
        E[WebSocket broker]
        R[JPA repositories]
    end
    M["Python ML service, port 5000"]
    D[(PostgreSQL or H2)]
    Browser -->|REST + JWT| W
    E -->|live events| Browser
    W --> V
    V --> R --> D
    V -->|after each change| E
    V -->|predict, train| M
```

| Part | Technology | Job |
|---|---|---|
| Web pages | HTML5, Bootstrap 5, plain JavaScript, Chart.js | Screens for each role. Served by the Spring Boot application, so there is no separate frontend server or build step |
| Application | Java 21, Spring Boot 3.3.5 (Web, Security, Data JPA, WebSocket, Validation, Mail) | All rules, security and data access |
| ML service | Python, Flask, pandas, NumPy, scikit-learn | Learns from finished tokens and corrects the waiting-time formula |
| Database | PostgreSQL, or H2 for development | Stores everything except the ML model, which is the file `model.joblib` |

The ML service is optional while running. If it does not answer, the application uses its own formula and tries again after 30 seconds.

## Folders

```
backend/
  src/main/java/com/smartqueue/
    model/      database entities
    repo/       database queries (Spring Data)
    service/    business rules
    web/        REST controllers, request formats, error handling
    security/   login tokens (JWT)
    config/     security rules, WebSocket, demo data, upgrade of old databases
  src/main/resources/
    application.yml, application-postgres.yml
    static/     web pages: *.html, js/, css/, vendor/
  src/test/     Java tests
ml-service/     app.py (HTTP), model.py (the model)
tests/          api_test.py, ui_test.js
docs/           this documentation
```

## Main classes

| Class | Responsibility |
|---|---|
| `QueueService` | Issues tokens and performs every queue action. The only place that changes a token's status |
| `PredictionService` | Calculates the wait, calls the ML service, sends training data |
| `AppointmentService` | Slots, booking, check-in, reminders |
| `AnalyticsService` | Dashboard numbers, peak hours, counter recommendations |
| `CatalogService` | Public lists: organizations, branches by distance, services, display board |
| `NotificationService` | Stores a notification, pushes it live, optionally sends e-mail |
| `EventPublisher` | Sends WebSocket messages, only after the database change is saved |
| `Jobs` | Timed work: delays, expiry, model training |
| `JwtService`, `SecurityConfig` | Login tokens and which role may call what |

## What happens on "Get token"

```mermaid
sequenceDiagram
    actor U as Customer
    participant W as CustomerController
    participant Q as QueueService
    participant P as PredictionService
    participant M as ML service
    participant D as Database
    U->>W: POST /api/customer/tokens
    W->>Q: takeToken
    Q->>Q: branch open now?
    Q->>Q: take the queue lock, check the other rules
    Q->>P: estimate(service, people ahead)
    P->>M: POST /predict
    M-->>P: minutes
    P-->>Q: estimate
    Q->>D: save token and join-time snapshot
    Q->>D: save notification
    Q-->>U: WebSocket: notification and "queue changed"
    W-->>U: token as JSON
```

## What happens on "Call next"

1. `QueueService` takes the lock and finds the staff member's counter.
2. It refuses if the counter is off or already has a customer.
3. It sorts the waiting tokens ([order](queue-rules.md#who-is-next)) and takes the first.
4. The token becomes `CALLED` and gets the counter.
5. Customers whose turn is now near get an `APPROACHING` notification.
6. After the database commit, a "queue changed" event goes to every open screen of the organization, and each screen fetches fresh data.

## Live updates

The server sends only a small "something changed" message on `/topic/org/{id}/queue`, without personal data. Each page then loads the data it is allowed to see through the normal API.
Private notifications go to `/user/queue/notifications` and need a valid login. Pages also refresh on a timer, in case the connection drops.

## Design decisions

| Decision | Reason | Price |
|---|---|---|
| One application serves pages and API | One thing to start, no cross-origin setup | Pages and API are released together |
| Plain JavaScript, no React | No build tools; the size of the project does not need more | Screens are updated by hand-written code |
| ML in a separate Python service | scikit-learn is a Python library; the app survives when it is down | A second process to run |
| ML corrects a formula instead of predicting minutes | Works for queues longer than any seen before, and has a fallback | Accuracy depends on the formula too |
| One in-memory lock for queue changes | Simple and easy to prove correct | Only one copy of the application can run |
| H2 as default database | Starts without installation | Use PostgreSQL for real data |
