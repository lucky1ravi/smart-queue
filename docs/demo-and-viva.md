# Demo and viva guide

## Before you start

1. Run the app once the day before, so that all downloads are done.
2. Presenting outside 09:00-17:00? Start with `ENFORCE_OPENING_HOURS=false ./run-local.sh`.
3. Open three windows: a normal one, a private one, and a second browser. Logins are shared between tabs of the same browser.
4. As admin, open *Counters* and switch off **Counter 2** at Main Campus. This makes the recommendation in the demo appear quickly.
5. Go through the [checklist](testing.md#manual-checklist-before-a-presentation).

## Demo script, about 7 minutes

| Min | Window | Do | Say |
|---|---|---|---|
| 0-1 | Admin `admin@abc.com` | *Live queues* → **Simulate 10 walk-ins**, four times, then *Dashboard* | "This is a hospital with two branches. We see today's load and the peak hour" |
| 1-2 | Admin | Show the recommendation for *General Consultation (Main Campus)*, press its **Open counter** button | "The system noticed a long queue and suggests counter 2" |
| 2-3 | Customer `demo@demo.com` | **Get token** → ABC Hospital → Main Campus → Doctor Consultation | "I join from my phone and see how many are ahead and the predicted wait" |
| 3-5 | Staff `staff1@abc.com` | **CALL NEXT**, **Start service**, **Complete** a few times | "Watch the customer's window: it changes without a reload, through WebSocket" |
| 5-6 | Staff | **Add walk-in customer**, show the ticket | "People without a phone are in the same queue" |
| 6-7 | Admin | *Branches* → **QR**, *Settings & AI* → **Re-train model now** | "The poster opens this branch. The model learns from completed visits" |

If the demo customer already has a token, cancel it first or use `customer1@demo.com` … `customer12@demo.com`. Simulated customers choose services at random, so other departments may show recommendations too. If yours is missing, simulate 10 more walk-ins.

**If something fails:** without the ML service the app keeps working and shows `est.`; this is a feature to point out. If the app does not start, use the screenshots in the [user guide](user-guide.md).

## Likely questions

**What problem does it solve?**
People stand in line without knowing how long it takes, and managers do not see where queues build up. Customers get a digital token and an estimate; managers get live numbers and advice.

**Why Spring Boot and Python together?**
Spring Boot is strong for security, transactions and APIs. The common machine-learning libraries are in Python. They talk over HTTP, and the app works without the Python part.

**How is the waiting time calculated?**
A formula simulates when the next counter becomes free, including customers already being served. A gradient-boosting model then multiplies it by a factor learned from past visits. See the [worked example](waiting-time-prediction.md#step-2-the-base).

**Why does the model predict a factor instead of minutes?**
Tree models cannot go beyond the values they were trained on. The formula handles any queue length, and the model only corrects it.

**How accurate is it?**
On simulated data the average error was about 2.1 to 2.5 minutes, against 2.5 to 2.8 for the formula alone. We have no data from real customers, so we make no claim about real use.

**Why not deep learning?**
We have about a thousand rows and seven inputs. Gradient boosting works well on small tables, trains in seconds and needs no special hardware.

**What if two counters press "Call next" together?**
Queue changes run one after the other under a lock, each in a database transaction. A test with two counters and 30 customers confirms that nobody is called twice.

**Would that work with several servers?**
No. The lock is in the memory of one application. We would use database row locks (`SELECT … FOR UPDATE SKIP LOCKED`) and a shared message broker such as RabbitMQ.

**Why WebSocket and not reloading every few seconds?**
Changes arrive at once and there are far fewer needless requests. A slow timer remains as a backup.

**How do you separate organizations?**
Each admin and staff account belongs to one organization, and every request is checked against it on the server. The API test tries to cross that border and expects a 403.

**What is JWT?**
A signed text with the user's ID, role and organization. The server checks the signature instead of storing sessions. We also check on each request that the account is still active.

**How are passwords stored?**
As BCrypt hashes, which are salted and slow to guess.

**Why can appointments go first?**
They reserved a time. At check-in they get a priority token. Among themselves, the earlier check-in goes first.

**What happens to a customer who misses the call?**
Staff press **Skip**. If the customer returns, **Recall** puts them at the end of the queue.

**What are the limitations?**
One server only, no SMS, no holiday calendar, no password reset, accuracy shown only on simulated data. More in [Before using it for real](configuration-and-security.md#before-using-it-for-real).

**What would you add next?**
Voice announcements on the display board, a screen that compares predicted and actual waits, SMS, and more languages.
