# Database

Hibernate creates the tables from the classes in `backend/src/main/java/com/smartqueue/model`. Column names are the field names in snake case, for example `createdAt` → `created_at`.

```mermaid
erDiagram
    ORGANIZATION ||--o{ BRANCH : has
    ORGANIZATION ||--o{ APP_USER : "employs staff and admins"
    BRANCH ||--o{ DEPARTMENT : contains
    BRANCH ||--o{ COUNTER : contains
    DEPARTMENT ||--o{ SERVICE_TYPE : offers
    DEPARTMENT |o--o{ COUNTER : "served by"
    APP_USER |o--o| COUNTER : "staff works at"
    SERVICE_TYPE ||--o{ QUEUE_TOKEN : for
    APP_USER |o--o{ QUEUE_TOKEN : "customer takes"
    COUNTER |o--o{ QUEUE_TOKEN : serves
    SERVICE_TYPE ||--o{ APPOINTMENT : for
    APP_USER ||--o{ APPOINTMENT : books
    APPOINTMENT |o--o| QUEUE_TOKEN : "becomes at check-in"
    QUEUE_TOKEN ||--o| FEEDBACK : receives
    APP_USER ||--o{ NOTIFICATION : gets
```

Every table has a numeric `id`. Links to other tables are named `<table>_id`.

## organization

| Column | Meaning | Default |
|---|---|---|
| `name`, `type`, `address`, `phone`, `contact_email` | Details. `name` is required | |
| `open_time`, `close_time` | Default hours | 09:00, 17:00 |
| `approaching_threshold` | Alert customers when fewer than this many are ahead | 3 |
| `max_queue_size` | Waiting customers per department, 0 = unlimited | 200 |
| `max_active_tokens_per_customer` | | 1 |
| `created_at` | | |

## branch

`organization_id`, `name`, `address`, `phone`, `latitude`, `longitude` (both optional), `open_time`, `close_time`, `active`.

## department and service_type

| Table | Columns |
|---|---|
| `department` | `organization_id`, `branch_id`, `name`, `description` |
| `service_type` | `department_id`, `name`, `prefix` (1-3 letters), `default_service_minutes` (6), `slot_minutes` (30), `slot_capacity` (2), `active` |

## counter

`organization_id`, `branch_id`, `number` (unique in a branch, checked by the application), `name`, `department_id` (empty = all departments), `staff_id`, `active`.

## app_user

One table for all three roles.

| Column | Meaning |
|---|---|
| `name`, `phone` | |
| `email` | Unique, stored in lower case |
| `password_hash` | BCrypt hash. The password itself is never stored |
| `role` | `CUSTOMER`, `STAFF` or `ADMIN` |
| `organization_id` | Empty for customers |
| `active` | `false` blocks login and existing sessions |
| `created_at` | |

## queue_token

The central table. It has indexes on organization + status, department + status, and customer.

| Column | Meaning |
|---|---|
| `organization_id`, `branch_id`, `department_id`, `service_id` | Where it belongs |
| `customer_id` | Empty for a walk-in without an account |
| `guest_name` | Optional name of such a walk-in |
| `seq`, `code` | Daily number and full code, `57` and `A-57` |
| `status` | `WAITING`, `CALLED`, `SERVING`, `HELD`, `SKIPPED`, `COMPLETED`, `CANCELLED` |
| `type`, `priority` | `WALK_IN` or `APPOINTMENT`; appointments have priority |
| `counter_id` | Counter that called it |
| `created_at` | When the customer joined |
| `queued_at` | Used for the order. Reset after a skip or transfer |
| `first_called_at` | First call. The wait ends here |
| `called_at`, `started_at`, `completed_at` | Latest call, service start, and end (also set on cancellation) |
| `ahead_at_join`, `work_ahead_at_join`, `counters_at_join`, `avg_service_at_join`, `estimated_wait_at_join` | Snapshot for training the model |
| `approaching_notified`, `delayed_notified` | Prevent repeated alerts |
| `note` | For example "Transferred from Blood Test" |

## appointment

`organization_id`, `branch_id`, `service_id`, `customer_id`, `slot_start` (local time of the branch), `status` (`BOOKED`, `CHECKED_IN`, `CANCELLED`, `MISSED`), `token_id` (after check-in), `reminder_sent`, `created_at`.

## feedback

`organization_id`, `token_id` (one rating per token), `customer_id`, `service_quality`, `waiting_experience`, `staff_behaviour` (each 1-5), `comment` (up to 1000 characters), `created_at`.

## notification

`user_id`, `type`, `message`, `token_id`, `read`, `created_at`.

## Time zones

Token times are stored as exact moments in UTC. "Today", opening hours and charts use `APP_TIMEZONE`, or the server's zone if it is empty.

## Upgrading an existing database

- Hibernate adds missing tables and columns at start (`ddl-auto: update`). It never removes or renames any.
- `BranchMigration` gives data from before multi-branch support a "Main Branch".
- Tokens from before `first_called_at` existed use `called_at` instead.

The upgrade from the previous version was tested with H2 and PostgreSQL. For a real system, use a migration tool such as Flyway and make a backup first.

## Useful queries

Average wait per service in the last 7 days (PostgreSQL):

```sql
SELECT s.name, count(*) AS customers,
       round(avg(extract(epoch FROM coalesce(t.first_called_at, t.called_at) - t.created_at) / 60)::numeric, 1) AS avg_wait_min
FROM queue_token t JOIN service_type s ON s.id = t.service_id
WHERE t.called_at IS NOT NULL AND t.created_at > now() - interval '7 days'
GROUP BY s.name ORDER BY avg_wait_min DESC;
```

Current queue of a department in calling order:

```sql
SELECT code, priority, queued_at FROM queue_token
WHERE department_id = 1 AND status = 'WAITING'
ORDER BY priority DESC, queued_at, id;
```
