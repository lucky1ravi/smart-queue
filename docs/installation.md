# Installation

## What you need

| Software | Version | Check with | Needed for |
|---|---|---|---|
| Java (JDK) | 21 | `java -version` | The main application |
| Maven | 3.9 or newer | `mvn -version` | Building and starting it |
| Python | 3.10 or newer | `python3 --version` | The waiting-time prediction service |
| PostgreSQL | 16 (tested) | `psql --version` | Optional. Without it, a built-in H2 database is used |
| Node.js + Playwright | any recent | `node --version` | Optional. Only for the browser test |

The first start needs internet to download Java and Python packages. After that the app works offline: Bootstrap,
Chart.js and the other browser libraries are included in the project.

## Get the code

```bash
git clone https://github.com/lucky1ravi/smart-queue
cd smart-queue
```

## Linux, macOS, or Windows with WSL: one command

```bash
./run-local.sh
```

The script creates a Python environment (first time only), starts the prediction service on port 5000 and the
application on port 8080. When the log says `Demo data ready.`, open <http://localhost:8080>. Stop with `Ctrl+C`.

## Windows without WSL: two windows

`run-local.sh` expects the Linux/macOS layout of a Python environment, so it does not work in Git Bash or PowerShell.
Start the two parts yourself. These steps were not tried on a Windows machine during development.

Window 1, prediction service:

```powershell
cd ml-service
py -m venv .venv
.venv\Scripts\python -m pip install -r requirements.txt
.venv\Scripts\python app.py
```

Window 2, application:

```powershell
cd backend
mvn spring-boot:run
```

Window 1 is optional. Without it the app uses the formula instead of the ML model.

## Demo accounts

The first start creates two organizations with 14 days of simulated history. The login page has buttons that fill in the first three.

| Role | E-mail | Password |
|---|---|---|
| Customer | `demo@demo.com` (also `customer1@demo.com` … `customer12@demo.com`) | `demo123` |
| Staff, ABC Hospital Main Campus, counters 1-5 | `staff1@abc.com` … `staff5@abc.com` | `staff123` |
| Admin, ABC Hospital | `admin@abc.com` | `admin123` |
| Staff, ABC Hospital City Clinic, counter 1 | `staff6@abc.com` | `staff123` |
| Admin, XYZ Bank | `admin@xyz.com` | `admin123` |
| Tellers, XYZ Bank | `teller1@xyz.com` … `teller3@xyz.com` | `staff123` |

Counter 3 at Main Campus starts switched off, as a spare counter that the system can recommend.

## Using PostgreSQL

Create the database once:

```bash
sudo -u postgres psql -c "CREATE USER smartqueue WITH PASSWORD 'smartqueue';" -c "CREATE DATABASE smartqueue OWNER smartqueue;"
```

Start the application with the `postgres` profile:

```bash
cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=postgres
```

Tables are created automatically. For another host, name or password set `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`
([all settings](configuration-and-security.md)).

## Using Docker

```bash
docker compose up --build
```

This is meant to start PostgreSQL, the prediction service and the app on port 8080. **The images were never built during
development**, so treat this as a starting point and use one of the ways above for a demo.

## Opening the app from a phone (for the QR code)

A phone cannot open `localhost`, because that means the phone itself.

1. Connect the phone and the computer to the same Wi-Fi.
2. Find the computer's address: `ipconfig` on Windows, `ip addr` on Linux, `ipconfig getifaddr en0` on macOS. It looks like `192.168.1.20`.
3. On the phone open `http://192.168.1.20:8080` with your own address.
4. In **Admin → Branches → QR**, enter the same address before printing or scanning.

If it does not load, the computer's firewall is probably blocking port 8080, or the Wi-Fi keeps devices apart (common on
college networks; a phone hotspot usually works). "Find nearest branch" needs `https` or `localhost`, so browsers refuse it over a plain `http://192.168…` address.

## Start again with fresh data

Stop the app and delete the folder `backend/data`. The next start creates the demo data again. **This deletes everything stored in the app.**

## Problems and solutions

| What you see | Cause and solution |
|---|---|
| `Port 8080 was already in use` | Another program uses it. Stop it, or set `SERVER_PORT=8090` before starting |
| Prediction service fails with "address already in use" on macOS | AirPlay Receiver uses port 5000. Turn it off, or start the service with `PORT=5001` and the app with `ML_URL=http://localhost:5001` |
| `release version 21 not supported` | Maven uses an older Java. Point `JAVA_HOME` to JDK 21 |
| "… is closed now. Opening hours: 09:00-17:00" | Correct behaviour outside opening hours. Change the hours in **Admin → Branches**, or start with `ENFORCE_OPENING_HOURS=false` |
| Dashboard for today is almost empty | Demo data for today only exists from 09:00 until now. Use **Admin → Live queues → Simulate 10 walk-ins** |
| Estimates say "Estimate" or "est." instead of "AI" | The prediction service is not running. The app checks again after 30 seconds |
| Times or "today" are off by some hours | Set `APP_TIMEZONE`, for example `APP_TIMEZONE=Asia/Kolkata` |
| `Session expired - please log in again` | Logins last 12 hours, or an admin deactivated the account |
| `Database may be already in use` | A second copy of the app is running on the same H2 file. Stop one |
