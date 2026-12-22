# Configuration and security

## Settings

Set these as environment variables before starting. Defaults are in `backend/src/main/resources/application.yml`.

| Variable | Default | Purpose |
|---|---|---|
| `JWT_SECRET` | a development value | Signs logins. **Must be changed for real use**, at least 32 characters |
| `APP_TIMEZONE` | server's zone | For example `Asia/Kolkata`. Decides "today" and opening hours |
| `ENFORCE_OPENING_HOURS` | `true` | `false` lets customers take tokens at any time |
| `SEED_DEMO` | `true` | `false` starts without demo organizations and accounts |
| `SERVER_PORT` | `8080` | Port of the application |
| `ML_URL` | `http://localhost:5000` | Address of the ML service |
| `APP_ML_ENABLED` | `true` | `false` uses only the formula |
| `SPRING_PROFILES_ACTIVE` | none | `postgres` for PostgreSQL |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | `localhost`, `5432`, then `smartqueue` for the rest | Used by the `postgres` profile |
| `APP_JWT_EXPIRY_HOURS` | `12` | How long a login lasts |
| `APP_APPOINTMENTS_CHECKIN_BEFORE_MINUTES` | `60` | How early check-in opens |
| `APP_RECOMMEND_WARN_PER_COUNTER`, `APP_RECOMMEND_CRITICAL_PER_COUNTER` | `8`, `15` | Waiting customers per counter that trigger a recommendation |

For the ML service: `PORT` (default 5000) and `MODEL_PATH` (default `ml-service/model.joblib`).

Example:

```bash
APP_TIMEZONE=Asia/Kolkata ENFORCE_OPENING_HOURS=false ./run-local.sh
```

## Sending e-mail

E-mail is off by default. To switch it on, set these with the values of your mail provider:

```bash
export APP_MAIL_ENABLED=true
export APP_MAIL_FROM=you@example.com
export SPRING_MAIL_HOST=smtp.example.com
export SPRING_MAIL_PORT=587
export SPRING_MAIL_USERNAME=you@example.com
export SPRING_MAIL_PASSWORD=your-app-password
export SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=true
export SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=true
```

These settings were tested with a local test receiver, not with a real provider, login or encryption. With demo data, switch it off: the demo addresses are not real.

## How access is protected

| Protection | How |
|---|---|
| Passwords | Stored only as BCrypt hashes |
| Login | Signed token (JWT), sent in the `Authorization` header, valid 12 hours |
| Roles | `/api/customer`, `/api/staff` and `/api/admin` each accept only their role |
| Separate organizations | Every admin request is checked against the admin's organization, otherwise 403 |
| Own data | Customers reach only their tokens and appointments. Staff can act only on tokens at their counter, and recall held or skipped ones of their organization |
| Deactivated accounts | Checked on every request, so access ends at once |
| Script injection | Names and comments are escaped before they are shown; the browser test tries it |
| SQL injection | Queries use parameters (Spring Data JPA) |
| Input | Lengths and ranges are checked on the server |

## Before using it for real

These are known gaps, acceptable for a college project:

1. Set `JWT_SECRET` and `SEED_DEMO=false`. Otherwise the signing key and the demo passwords are public. `SEED_DEMO=false` does not remove demo accounts that already exist, so start with an empty database.
2. Use HTTPS, for example behind Nginx. Location and notifications in the browser need it as well.
3. Limit failed logins. At the moment passwords can be guessed without a limit.
4. Add password reset and e-mail confirmation.
5. Logins are kept in the browser's `localStorage`. An `HttpOnly` cookie is safer.
6. A changed password does not end sessions that are already open.
7. Anyone can register an organization. Add an approval step if that is not wanted.
8. Keep port 5000 and the database reachable only by the application.
9. Use PostgreSQL with backups, and run one copy of the application.
