"""Synthetic (made-up) data for tests and the offline benchmark. It is NOT real user data and the
numbers it produces describe the pipeline, not how well NOVA will work for any particular person."""

import random
from datetime import date, timedelta

# (title words, priority it tends to get, typical minutes)
_TASK_TEMPLATES = [
    (["pay", "electricity", "bill"], 1, 10), (["file", "income", "tax", "return"], 1, 120),
    (["renew", "passport"], 1, 60), (["submit", "project", "report"], 1, 90),
    (["urgent", "call", "bank"], 1, 15), (["doctor", "appointment", "booking"], 2, 15),
    (["prepare", "presentation", "slides"], 2, 120), (["review", "pull", "request"], 2, 45),
    (["reply", "to", "client", "email"], 2, 20), (["fix", "login", "bug"], 2, 90),
    (["buy", "groceries"], 3, 45), (["clean", "the", "kitchen"], 3, 30),
    (["call", "mum"], 3, 20), (["water", "the", "plants"], 3, 10), (["laundry"], 3, 40),
    (["read", "a", "novel"], 4, 60), (["organise", "photo", "albums"], 4, 90),
    (["watch", "a", "documentary"], 4, 90), (["try", "a", "new", "recipe"], 4, 75),
    (["learn", "guitar", "chords"], 4, 30),
]
_EXTRA_WORDS = ["today", "this", "week", "again", "quickly", "for", "home", "office", "online", "later"]


def tasks(n: int, seed: int = 0, label_noise: float = 0.15, random_labels: bool = False) -> list[dict]:
    rng = random.Random(seed)
    out = []
    for _ in range(n):
        words, true_prio, minutes = rng.choice(_TASK_TEMPLATES)
        title = " ".join(words + rng.sample(_EXTRA_WORDS, rng.randint(0, 2))).capitalize()
        # Due dates follow the task's real urgency, not the label, so random labels carry no signal.
        due = None if rng.random() < 0.3 else round(rng.uniform(-2, 40) / (5 - true_prio), 1)
        prio = true_prio
        if random_labels:
            prio = rng.randint(1, 4)
        elif rng.random() < label_noise:
            prio = min(4, max(1, prio + rng.choice([-1, 1])))
        est = max(5, int(round(minutes * rng.lognormvariate(0, 0.25) / 5) * 5))
        out.append({"title": title, "dueInDays": due, "priority": prio, "estimatedMinutes": est})
    return out


# category: (typical amount in rupees, log-spread, purchases per month)
_CATEGORIES = {
    "Groceries": (600, 0.4, 10), "Dining": (450, 0.5, 6), "Transport": (150, 0.5, 15),
    "Utilities": (1800, 0.2, 2), "Subscriptions": (649, 0.05, 1), "Shopping": (1500, 0.6, 2),
}
RENT_MINOR = 22_000_00


def transactions(months: int, end: date, seed: int = 0, anomalies: int = 0) -> tuple[list[dict], set[str]]:
    """Returns (expenses, ids of injected anomalies). Rent lands on the 1st of each month."""
    rng = random.Random(seed)
    start = date(end.year, end.month, 1)
    for _ in range(months - 1):
        start = (start - timedelta(days=1)).replace(day=1)
    out: list[dict] = []
    i = 0
    d = start
    while d <= end:
        if d.day == 1:
            out.append({"id": f"t{i}", "date": d.isoformat(), "amountMinor": RENT_MINOR, "category": "Rent"}); i += 1
        for cat, (amount, spread, per_month) in _CATEGORIES.items():
            if rng.random() < per_month / 30:
                value = int(amount * rng.lognormvariate(0, spread) * 100)
                out.append({"id": f"t{i}", "date": d.isoformat(), "amountMinor": value, "category": cat}); i += 1
        d += timedelta(days=1)
    injected: set[str] = set()
    candidates = [t for t in out if t["category"] in ("Groceries", "Dining", "Transport")
                  and date.fromisoformat(t["date"]) > end - timedelta(days=60)]
    for t in rng.sample(candidates, min(anomalies, len(candidates))):
        t["amountMinor"] *= rng.choice([6, 8, 10])
        injected.add(t["id"])
    return out, injected


def daily_totals(expenses: list[dict]) -> list[dict]:
    totals: dict[str, int] = {}
    for t in expenses:
        totals[t["date"]] = totals.get(t["date"], 0) + t["amountMinor"]
    return [{"date": k, "amountMinor": v} for k, v in sorted(totals.items())]
