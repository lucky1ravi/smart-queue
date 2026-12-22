# Testing

There are three sets of tests. The last full run was on 22 December 2026, and all of them passed.

| Set | Count | Checks | Needs a running app |
|---|---|---|---|
| Java tests | 32 | Queue rules, prediction, timed jobs, security, upgrade | No |
| API test | 191 checks | Every role's functions over HTTP, live events, refused actions | Yes |
| Browser test | 79 checks | Real clicks in Chromium on all pages | Yes |

## Java tests

```bash
cd backend && mvn test
```

They use a temporary in-memory database.

| Class | Tests | Examples |
|---|---|---|
| `QueueFlowTest` | 23 | Order of tokens; appointments first; hold, skip, recall, transfer; two counters never call the same token; opening hours; walk-ins; estimates with busy counters; separate branches |
| `ScheduledJobsTest` | 5 | Reminder sent once, missed appointments, delay alerts, expiry of yesterday's tokens |
| `SecurityTest` | 3 | Roles, wrong login, organization registration |
| `BranchMigrationTest` | 1 | Upgrade of data from before multi-branch support |

## API test

Start the app with demo data and the ML service, then:

```bash
python3 tests/api_test.py
```

For another address set `BASE_URL`, for example `BASE_URL=http://localhost:8081`. It was run on H2 and PostgreSQL 16, on fresh databases and on databases from the previous version.

## Browser test

```bash
npm install playwright && npx playwright install chromium
```

```bash
SHOTS=/tmp node tests/ui_test.js
```

`SHOTS` is the folder for screenshots. The test checks among other things that the customer's page changes when staff call the token, that tickets and posters print, that a scanned link survives sign-up, and that names containing HTML are shown as text.

**Run these two only on a test database:** they create organizations, customers and tokens.

## Not tested

- Scanning the QR code with a real phone. The printed picture was decoded correctly by software
- A real printer
- Docker images
- E-mail through a real provider. Sending to a local test receiver worked
- Windows and macOS
- Browsers other than Chromium
- Many users at the same time. The concurrency test covers two counters and 30 customers
- Prediction accuracy with real customers

## Manual checklist before a presentation

1. The login page opens and all three demo accounts work.
2. A customer can take a token, so the branch is open.
3. **CALL NEXT** changes the customer's screen without a reload.
4. An estimate shows `AI`, so the ML service runs.
5. The dashboard charts have data.
