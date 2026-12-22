# Waiting-time prediction

The estimate is made in two steps: a **formula** calculates a base, then a **machine-learning model** corrects it.

```mermaid
flowchart LR
    I[People ahead, open counters, customers being served] --> F[Formula: base minutes]
    F --> Z{base = 0?}
    Z -->|yes| N[Show 0 min, no label]
    Z -->|no| M{ML service answers?}
    M -->|yes| A["base x learned factor, label AI"]
    M -->|no| E["base rounded up, label est."]
```

## Step 1: average service time

For each service the application takes up to 200 completed tokens from the last 14 days and mixes in the typical minutes set by the admin, which count as 3 extra customers:

```
average = (typical x 3 + sum of real service times) / (3 + number of real tokens)
```

A new service starts at the admin's value and moves to the measured one as customers are served. Times below 0.2 or from 180 minutes up are ignored as mistakes.

## Step 2: the base

The application simulates the counters:

1. For each open counter, work out when it becomes free. An idle counter is free now. A busy one needs `average - time already spent`, but at least 20 % of the average, because a service that overruns is not finished yet.
2. Give the people ahead, one by one, to whichever counter is free first. Each keeps it busy for one average service.
3. The base is the moment the next counter is free after that.

**Example.** Average 8 minutes, two counters, 3 people ahead. Counter 1 started 3 minutes ago (5 left). Counter 2 has just called someone (8 left).

| Step | Counter 1 free in | Counter 2 free in |
|---|---|---|
| Start | 5 | 8 |
| Person 1 goes to counter 1 | 13 | 8 |
| Person 2 goes to counter 2 | 13 | 16 |
| Person 3 goes to counter 1 | 21 | 16 |

The next counter is free in **16 minutes**. The simple formula `3 x 8 / 2` gives 12, because it forgets the two customers being served.

If no counter is open, the calculation assumes one, and the screen shows that 0 counters are open.

## Step 3: the ML correction

Real queues differ from the formula, for example at rush hour. The model learns the **factor** between reality and formula:

```
factor = real wait / base          (learned from finished tokens)
prediction = base x factor         (factor limited to 0.5 ... 3.0)
```

| | |
|---|---|
| Algorithm | `GradientBoostingRegressor` (scikit-learn), 150 trees, depth 3, learning rate 0.05 |
| Inputs | hour, weekday, load per counter, number of counters, average service time, weekend yes/no, lunch time yes/no |
| Output | the factor |

**Why a factor and not minutes?** A tree model can never predict a value beyond those it was trained on. If the longest queue so far was 20 people, it could not handle 50. The formula scales to any length, and the factor stays in a normal range.

**Example from the running system:** 12 ahead, 2 counters, 8 minutes, Monday 11:00 → formula 48.0, model 45.2 minutes.

## Training

- **Data:** when a customer joins, the token stores a snapshot (work ahead, open counters, average time). When it is completed, the real wait up to the **first** call is known. Holds and transfers after that do not change it.
- **Not used:** appointments (they jump the queue) and tokens that had no wait to predict.
- **When:** about 4 seconds after the application starts, every night at 02:30 server time, and with **Re-train model now**. Up to 5000 tokens from the last 60 days are used.
- **Too little data:** below 60 usable rows the model trains only on generated example data (busier around 11:00, calmer at weekends). With more real rows, the weight of the examples falls to 5 %.
- **Restarts:** restarting only the ML service loads the saved model. Calling its `/train` address with no records replaces the model with the example-only one, so do not expose port 5000 to others.

## Accuracy

For training, 20 % of the rows are kept aside and used only to measure the error. The measure is the mean absolute error: on average, how many minutes the estimate is off.

| Database | Test rows | Formula alone | With ML |
|---|---|---|---|
| Fresh demo data, run 1 | 208 | 2.75 min | 2.50 min |
| Fresh demo data, run 2 | 210 | 2.45 min | 2.14 min |

What to say about these numbers:

- The history is **simulated by this project**. The numbers show that the method works, not how good it would be in a real hospital.
- The simulation contains the same kind of rush-hour effect that the example data contains, which helps the model.
- The gain over the formula is small, because the formula already counts the customers being served.
- Rows are split at random, not by date. For real data, train on older days and test on newer ones.

The current numbers appear under **Admin → Settings & AI → Re-train model now** and at `GET http://localhost:5000/health`.

## Limits

- The average is per service, but a department's queue can mix services. The estimate uses the average of the service you joined for everyone ahead.
- It does not know about priority tokens that arrive later, breaks, or customers who leave.
- The model is shared by all organizations.
