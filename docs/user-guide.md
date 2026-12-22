# User guide

There are three roles. **Customers** join queues, **staff** serve them at a counter, and an **organization admin** sets everything up.
Everyone logs in on the same page and is sent to the right screen.

![Login page](images/login.png)

## Customer

### Join a queue

1. Open **Get token** and choose an organization. You can search by name.
2. Choose a branch. **Find nearest branch** sorts them by distance if you share your location.
3. Compare the services. Each shows how many people wait, how many counters are open and the estimated wait.
4. Press **Get token**.

![Choosing a service](images/customer-get-token.png)

`AI` next to an estimate means the machine-learning model made it, `est.` means the formula did. No label means a counter is free now.
If the branch is closed, **Get token** is switched off and the opening hours are shown. You can still book an appointment.

**With a QR code:** scan the poster at the entrance. It opens that branch directly. New users sign up first and then land on the same branch.

### Follow your token

![My token](images/customer-my-token.png)

**My tokens** shows the token being served, the people ahead of you, the estimated wait and your counter. It updates by itself.

| Status | Meaning |
|---|---|
| WAITING | You are in the queue |
| CALLED | It is your turn. Go to the counter shown |
| SERVING | You are being served |
| HELD | Staff paused your token. You keep your place |
| SKIPPED | You missed your turn. Speak to the staff to be put back at the end of the queue |
| COMPLETED | Finished. You can rate the visit |
| CANCELLED | Cancelled by you or the organization, or it expired at the end of the day |

Press **Cancel token** if you cannot come. The bell lists your notifications. If you allow browser notifications, you are also alerted while the tab is in the background.

### Appointments

1. In **Get token**, press **Book** next to a service, then choose a day and a free time.
2. When you arrive, open **Appointments** and press **Check in**. This is possible from 60 minutes before your time.
3. You get a **priority token**, which is called before walk-in tokens.

You get a reminder 30 minutes before. An appointment without check-in becomes `MISSED` 90 minutes after its start time.

### History and rating

**History** lists past visits. For completed ones press **Rate** and give 1-5 stars for service quality, waiting experience and staff behaviour, with an optional comment. A visit can be rated once.

## Staff

![Counter screen](images/staff-counter.png)

The screen belongs to the counter that the admin assigned to you.

| Button | Use it when | What happens |
|---|---|---|
| **CALL NEXT** | You are free | The next customer is called to your counter |
| **Start service** | The customer has arrived | Service time starts counting |
| **Complete** | You are finished | The token closes and the customer is asked for a rating |
| **HOLD** | The customer must fetch something | The token waits under *On hold / skipped* and keeps its place |
| **SKIP** | Nobody came | The token waits under *On hold / skipped* |
| **RECALL** | The customer has not reacted, or a held/skipped one is back | Calls again, or returns the token to the queue: held tokens to their old place, skipped ones to the end |
| **Transfer** | Another service is needed | The token joins the end of that service's queue, in the same branch |

### Add a customer without a phone

1. Under **Add walk-in customer** choose the service. The name is optional.
2. Press **Give token**, then **Print ticket**.

![Walk-in ticket](images/staff-walk-in.png)

The customer waits for the number on the display board. Staff may add walk-ins outside opening hours too.

## Organization admin

### Set up a new organization

Choose **Register organization** on the login page. You become its admin and get one branch called *Main Branch*. Then work in this order:

1. **Branches**: check address and opening hours. Add coordinates if customers should find the nearest branch.
2. **Departments**: each department is one queue.
3. **Services**: name, token letters (`A` gives A-1, A-2 …), typical minutes, and appointment slots.
4. **Staff**: create a login for each person.
5. **Counters**: give each a number, a department (or *All departments*) and a staff member. A counter counts as open only when it is active **and** has an active staff member.

### Dashboard

![Dashboard](images/admin-dashboard.png)

It shows today's numbers, a comparison of branches, six charts, peak hours and recommendations. Use the branch menu at the top to see one branch.
A recommendation appears when 8 or more people wait per open counter, and turns critical at 15 or when no counter is open. **Open counter** switches on the suggested one. If a counter has no active staff member, you see **Go to counters** instead, to assign one first.

### Daily work

| Menu | What you can do |
|---|---|
| Live queues | See every queue and cancel tokens. *Simulate 10 walk-ins* adds demo customers |
| Branches | Add, edit, deactivate, and print the QR poster |
| Appointments | See bookings by date and cancel them |
| Customers | Visits per customer. Walk-ins without an account are not listed |
| Feedback | Ratings and comments |
| Settings & AI | Queue rules, and *Re-train model now* |

![Live queues](images/admin-queues.png)

**Deleting:** services and counters that were already used are deactivated instead, so that history stays correct. Departments and branches must be emptied first.

**Deactivating a staff member** ends their session at once. A customer at their counter goes back to the same place in the queue.

### QR poster

In **Branches** press **QR**. Enter the address that phones can reach, not `localhost`, then **Print poster**. See [Opening the app from a phone](installation.md#opening-the-app-from-a-phone-for-the-qr-code).

![QR poster](images/admin-qr.png)

### Display board

Press **Display board** in the top bar and show it on a TV. It needs no login and updates live.

![Display board](images/board.png)
