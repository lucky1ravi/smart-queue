"""Waiting-time model for the Smart Queue system.

Idea
----
The textbook estimate is   base = people_ahead * avg_service_minutes / active_counters.
Real queues deviate from it (rush-hour slow-downs, walk-away customers, weekends, counter breaks ...), so the model
learns a *multiplier*   m = real_wait / base   from  hour, day-of-week, load per counter, ...  and predicts

        wait = base * m(features)

Predicting a ratio (instead of raw minutes) lets a tree model extrapolate to queue lengths it has never seen.
"""
import os
import threading
import joblib
import numpy as np
import pandas as pd
from sklearn.ensemble import GradientBoostingRegressor
from sklearn.metrics import mean_absolute_error
from sklearn.model_selection import train_test_split

MODEL_PATH = os.environ.get("MODEL_PATH", os.path.join(os.path.dirname(__file__), "model.joblib"))
FEATURES = ["hour", "day_of_week", "load", "active_counters", "avg_service_minutes", "is_weekend", "is_lunch"]
_lock = threading.Lock()


def _base(df):
    return df["queue_length"] * df["avg_service_minutes"] / df["active_counters"].clip(lower=1)


def featurize(df: pd.DataFrame) -> pd.DataFrame:
    out = pd.DataFrame(index=df.index)
    out["hour"] = df["hour"]
    out["day_of_week"] = df["day_of_week"]
    out["load"] = df["queue_length"] / df["active_counters"].clip(lower=1)
    out["active_counters"] = df["active_counters"]
    out["avg_service_minutes"] = df["avg_service_minutes"]
    out["is_weekend"] = (df["day_of_week"] >= 5).astype(int)
    out["is_lunch"] = df["hour"].isin([12, 13]).astype(int)
    return out[FEATURES]


def synthetic(n=4000, seed=7) -> pd.DataFrame:
    """Prior knowledge used until enough real history exists: rush hours are slower, weekends are calmer."""
    rng = np.random.default_rng(seed)
    hour = rng.integers(9, 17, n)
    dow = rng.integers(0, 7, n)
    counters = rng.integers(1, 6, n)
    avg = rng.uniform(2, 15, n)
    ql = rng.integers(1, 60, n)
    rush = np.select([hour == 11, np.isin(hour, [10, 12]), hour >= 15], [1.25, 1.12, 0.92], 1.0)
    weekend = np.where(dow >= 5, 0.9, 1.0)
    load_effect = 1 + 0.004 * (ql / counters)           # long queues slow everybody down a bit (fatigue, walk-aways)
    mult = rush * weekend * load_effect * rng.normal(1.0, 0.07, n)
    wait = ql * avg / counters * mult
    return pd.DataFrame({"queue_length": ql, "active_counters": counters, "avg_service_minutes": avg,
                         "hour": hour, "day_of_week": dow, "wait_minutes": wait})


def _fit(df: pd.DataFrame, weights=None):
    base = _base(df).clip(lower=0.5)
    y = (df["wait_minutes"] / base).clip(0.3, 4.0)
    m = GradientBoostingRegressor(n_estimators=150, max_depth=3, learning_rate=0.05, subsample=0.9, random_state=1)
    m.fit(featurize(df), y, sample_weight=weights)
    return m


def _mae(model, df):
    base = _base(df).clip(lower=0.5)
    pred = base * model.predict(featurize(df))
    return float(mean_absolute_error(df["wait_minutes"], pred)), float(mean_absolute_error(df["wait_minutes"], _base(df)))


class WaitModel:
    def __init__(self):
        self.model = None
        self.meta = {}
        self.load_or_bootstrap()

    def load_or_bootstrap(self):
        if os.path.exists(MODEL_PATH):
            try:
                blob = joblib.load(MODEL_PATH)
                self.model, self.meta = blob["model"], blob["meta"]
                return
            except Exception:
                pass
        self.train(pd.DataFrame(columns=["queue_length", "active_counters", "avg_service_minutes", "hour", "day_of_week", "wait_minutes"]))

    def train(self, real: pd.DataFrame) -> dict:
        """Train on synthetic prior + real rows. Real rows get more weight; with lots of real data the prior fades."""
        with _lock:
            real = real.copy()
            if len(real):
                real = real[(real["queue_length"] > 0) & (real["wait_minutes"] >= 0)].dropna()
            prior = synthetic()
            n_real = len(real)
            prior_w = 1.0 if n_real == 0 else max(0.05, min(0.5, 300 / n_real))
            metrics = {}
            if n_real >= 60:
                tr, te = train_test_split(real, test_size=0.2, random_state=3)
                weights = np.concatenate([np.ones(len(tr)), np.full(len(prior), prior_w * len(tr) / len(prior))])
                m = _fit(pd.concat([tr, prior], ignore_index=True), weights)
                mae, base_mae = _mae(m, te)
                metrics = {"holdout_rows": int(len(te)), "mae_minutes": round(mae, 2), "formula_mae_minutes": round(base_mae, 2)}
                # final model on everything
                weights = np.concatenate([np.ones(n_real), np.full(len(prior), prior_w * n_real / len(prior))])
                m = _fit(pd.concat([real, prior], ignore_index=True), weights)
            else:
                m = _fit(prior)
                mae, base_mae = _mae(m, synthetic(800, seed=99))
                metrics = {"holdout_rows": 800, "mae_minutes": round(mae, 2), "formula_mae_minutes": round(base_mae, 2), "note": "synthetic prior only"}
            self.model = m
            self.meta = {"trained_on_real_rows": int(n_real), **metrics}
            joblib.dump({"model": m, "meta": self.meta}, MODEL_PATH)
            return dict(self.meta)

    def predict(self, queue_length, active_counters, avg_service_minutes, hour, day_of_week) -> float:
        df = pd.DataFrame([{"queue_length": queue_length, "active_counters": max(1, active_counters),
                            "avg_service_minutes": avg_service_minutes, "hour": hour, "day_of_week": day_of_week}])
        base = float(_base(df).iloc[0])
        mult = float(np.clip(self.model.predict(featurize(df))[0], 0.5, 3.0))
        return base * mult
