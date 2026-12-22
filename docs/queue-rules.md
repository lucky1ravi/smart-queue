# Queue rules

The rules live in `QueueService`. This page describes what the code does.

## One queue per department

A **department** is one queue. Its services share that queue but have their own token letters. **Counters** serve one department, or every department of their branch.
Branches are separate: a counter never calls a token from another branch.

## Life of a token

```mermaid
stateDiagram-v2
    [*] --> WAITING: token issued
    WAITING --> CALLED: call next
    CALLED --> SERVING: start
    SERVING --> COMPLETED: complete
    CALLED --> COMPLETED: complete
    CALLED --> HELD: hold
    SERVING --> HELD: hold
    CALLED --> SKIPPED: skip
    HELD --> WAITING: recall (same place)
    SKIPPED --> WAITING: recall (end of queue)
    CALLED --> WAITING: transfer / staff deactivated
    SERVING --> WAITING: transfer / staff deactivated
    WAITING --> CANCELLED: cancel
    CALLED --> CANCELLED: cancel
    HELD --> CANCELLED: cancel
    SKIPPED --> CANCELLED: cancel
    COMPLETED --> [*]
    CANCELLED --> [*]
```

Any token still open from an earlier day also becomes `CANCELLED`, including one left in `SERVING`. A token in `SERVING` cannot be cancelled by hand.

## Who is next

1. Priority tokens (appointment check-ins) first.
2. Then by the time the token joined the queue.
3. If equal, the lower ID.

A skipped or transferred token gets a new joining time, so it goes behind the others of its kind. A held token keeps its time.

## When a token is refused

| Rule | Customer in the app | Appointment check-in | Walk-in added by staff |
|---|---|---|---|
| Service must be active | yes | yes | yes |
| Branch must be active | yes | yes | yes |
| Branch must be open now | yes | no (own time window) | no |
| Queue must not be full (default 200 waiting per department, 0 = no limit) | yes | yes | yes |
| Active tokens per customer in the organization (default 1) | yes | yes | not applicable |
| Service must belong to the staff member's branch | - | - | yes |

Skipped tokens do not count as active, so a customer who missed their turn can take a new one.

## Token numbers

`<letters>-<number>`, for example `A-57`. Numbers start at 1 every day for each service. Two branches can both have an `A-1` on the same day.

## Appointments

- Slots run from the branch's opening to closing time. Length (default 30 minutes) and places per slot (default 2) are set per service.
- Check-in opens 60 minutes before the slot and closes 30 minutes after the slot ends.
- Status: `BOOKED` → `CHECKED_IN`, `CANCELLED` or `MISSED` (no check-in 90 minutes after the start).

## Notifications

| Type | Sent when |
|---|---|
| `TOKEN_CREATED` | A token is issued |
| `APPROACHING` | Fewer people are ahead than the alert setting (default 3, so 2 or fewer) |
| `CALLED` | The token is called or called again |
| `DELAYED` | The wait is 15 minutes longer than the estimate given at the start (sent once) |
| `HELD`, `SKIPPED`, `RECALLED`, `TRANSFERRED` | Staff took that action |
| `COMPLETED` | Service is finished |
| `CANCELLED` | The organization cancelled the token, or it expired |
| `APPOINTMENT` | Booked, 30 minutes before, or cancelled by the organization |

They are stored, pushed live to the browser and, if e-mail is configured, mailed. Walk-ins without an account get none.

## Timed jobs

| Job | When |
|---|---|
| Delay alerts | every 60 seconds |
| Appointment reminders and missed appointments | every 60 seconds |
| Expire tokens of earlier days | 00:05 and at every start |
| Re-train the ML model | 02:30 and at every start |

## Why two counters never call the same person

All changes to a queue run one at a time under a single lock, each in one database transaction. A test lets two counters empty a queue of 30 at the same time and checks that nobody is called twice.
The lock lives inside the application, so only **one copy** of the application may run on a database.
