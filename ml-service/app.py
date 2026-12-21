"""Smart Queue - waiting-time prediction micro-service (Flask).

POST /predict  {queue_length, active_counters, avg_service_minutes, hour, day_of_week}  -> {predicted_wait_minutes}
POST /train    {records: [{queue_length, active_counters, avg_service_minutes, hour, day_of_week, wait_minutes}, ...]}
GET  /health
"""
import os
import pandas as pd
from flask import Flask, jsonify, request
from model import WaitModel

app = Flask(__name__)
wait_model = WaitModel()
REQUIRED = ["queue_length", "active_counters", "avg_service_minutes", "hour", "day_of_week"]


@app.get("/health")
def health():
    return jsonify(status="ok", model=wait_model.meta)


@app.post("/predict")
def predict():
    body = request.get_json(silent=True) or {}
    missing = [k for k in REQUIRED if k not in body]
    if missing:
        return jsonify(error=f"missing fields: {missing}"), 400
    try:
        q, c, a, h, d = (float(body[k]) for k in REQUIRED)
        if q < 0 or a <= 0:
            return jsonify(error="queue_length must be >= 0 and avg_service_minutes > 0"), 400
        minutes = 0.0 if q == 0 else wait_model.predict(q, c, a, int(h), int(d))
    except (TypeError, ValueError):
        return jsonify(error="numeric fields expected"), 400
    return jsonify(predicted_wait_minutes=round(minutes, 1),
                   formula_minutes=round(q * a / max(1.0, c), 1), model=wait_model.meta.get("trained_on_real_rows", 0))


@app.post("/train")
def train():
    body = request.get_json(silent=True) or {}
    rows = body.get("records", [])
    cols = REQUIRED + ["wait_minutes"]
    df = pd.DataFrame(rows, columns=cols) if rows else pd.DataFrame(columns=cols)
    df = df.apply(pd.to_numeric, errors="coerce").dropna() if len(df) else df
    meta = wait_model.train(df)
    return jsonify(meta)


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=int(os.environ.get("PORT", 5000)))
