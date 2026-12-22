from datetime import date

from eval.synthetic import RENT_MINOR, daily_totals, transactions

END = date(2026, 12, 20)


def test_anomalies_need_enough_history(client):
    txns, _ = transactions(1, END)
    r = client.post("/v1/detect/spending-anomalies", json={"transactions": txns[:10], "scoreFrom": "2026-12-01"}).json()
    assert r["status"] == "INSUFFICIENT_DATA" and r["anomalies"] == []


def test_injected_anomalies_are_found_and_rent_is_not_flagged(client):
    txns, injected = transactions(6, END, seed=7, anomalies=3)
    r = client.post("/v1/detect/spending-anomalies",
                    json={"transactions": txns, "scoreFrom": "2026-10-20"}).json()
    flagged = {a["id"] for a in r["anomalies"]}
    assert injected <= flagged, (injected, r["anomalies"])
    rent_ids = {t["id"] for t in txns if t["category"] == "Rent"}
    assert not flagged & rent_ids
    for a in r["anomalies"]:
        if a["id"] in injected:
            assert a["reason"] == "UNUSUAL_FOR_CATEGORY" and a["ratio"] >= 2


def test_only_recent_expenses_are_scored(client):
    txns, injected = transactions(6, END, seed=7, anomalies=3)
    r = client.post("/v1/detect/spending-anomalies", json={"transactions": txns, "scoreFrom": "2026-12-21"}).json()
    assert r["anomalies"] == []


def test_large_first_spend_in_a_new_category(client):
    txns, _ = transactions(4, END, seed=8)
    txns.append({"id": "laptop", "date": "2026-12-19", "amountMinor": 95_000_00, "category": "Electronics"})
    r = client.post("/v1/detect/spending-anomalies", json={"transactions": txns, "scoreFrom": "2026-12-01"}).json()
    match = [a for a in r["anomalies"] if a["id"] == "laptop"]
    assert match and match[0]["reason"] == "NEW_CATEGORY_LARGE"


def test_forecast_handles_rent_at_the_start_of_the_month(client):
    txns, _ = transactions(7, date(2026, 12, 2), seed=9)
    r = client.post("/v1/forecast/spending", json={"daily": daily_totals(txns), "asOf": "2026-12-02"}).json()
    assert r["method"] == "SEASONAL_RATIO", r
    # Run-rate would multiply the rent by ~15 on the 2nd; the seasonal forecast stays near a normal month.
    assert r["forecastMinor"] < RENT_MINOR * 3
    assert r["lowMinor"] <= r["forecastMinor"] <= r["highMinor"]
    assert r["forecastMinor"] >= r["spentMinor"]
    assert r["backtest"]["points"] >= 3 and r["backtest"]["mape"] < r["backtest"]["runRateMape"]


def test_forecast_without_history_falls_back_to_run_rate(client):  # noqa: D103
    daily = [{"date": "2026-12-01", "amountMinor": 1000_00}, {"date": "2026-12-10", "amountMinor": 2000_00}]
    r = client.post("/v1/forecast/spending", json={"daily": daily, "asOf": "2026-12-10"}).json()
    assert r["method"] == "RUN_RATE" and r["spentMinor"] == 3000_00
    assert r["forecastMinor"] == 9300_00  # 3,000 over 10 days, 31-day month


def test_forecast_ignores_days_after_as_of_and_empty_input(client):
    daily = [{"date": "2026-12-25", "amountMinor": 5000_00}]
    r = client.post("/v1/forecast/spending", json={"daily": daily, "asOf": "2026-12-10"}).json()
    assert r["spentMinor"] == 0 and r["forecastMinor"] == 0
    r = client.post("/v1/forecast/spending", json={"daily": [], "asOf": "2026-02-28"}).json()
    assert r["month"] == "2026-02" and r["forecastMinor"] == 0


def test_one_big_category_is_fast(client):
    # Audit finding: 20,000 expenses in one category took 90 s (a median per row). Now medians are computed once.
    import time
    txns = [{"id": f"t{i}", "date": f"2026-{1 + i % 12:02d}-{1 + i % 28:02d}", "amountMinor": 10_000 + (i * 37) % 5_000,
             "category": "Groceries"} for i in range(20_000)]
    start = time.perf_counter()
    r = client.post("/v1/detect/spending-anomalies", json={"transactions": txns, "scoreFrom": "2026-11-01"})
    assert r.status_code == 200 and time.perf_counter() - start < 15


def _daily(spec: dict[str, int]) -> list[dict]:
    return [{"date": d, "amountMinor": v} for d, v in spec.items()]


def test_partial_first_month_is_not_mistaken_for_a_quiet_month(client):
    # Audit scenario: the user started late in September. That month must not drive the forecast.
    daily = {"2026-09-09": 50, "2026-09-25": 5_000}
    for month, days in (("2026-10", 31), ("2026-11", 30), ("2026-12", 31), ("2027-01", 31)):
        daily.update({f"{month}-{d:02d}": 1_000 for d in range(1, days + 1)})
    daily.update({f"2027-02-{d:02d}": 1_000 for d in range(1, 11)})
    r = client.post("/v1/forecast/spending", json={"daily": _daily(daily), "asOf": "2027-02-10"}).json()
    assert r["historyMonths"] == 4  # Oct–Jan; September skipped
    assert 25_000 <= r["forecastMinor"] <= 31_000


def test_run_rate_is_never_used_in_the_first_week(client):
    # Spending grows 20% a month, so run-rate wins the back-test; on the 1st it must still not project 0 or ×31.
    daily, level = {}, 1_000.0
    for month, days in (("2026-06", 30), ("2026-07", 31), ("2026-08", 31), ("2026-09", 30), ("2026-10", 31), ("2026-11", 30)):
        daily.update({f"{month}-{d:02d}": int(level) for d in range(1, days + 1)})
        level *= 1.2
    r = client.post("/v1/forecast/spending", json={"daily": _daily(daily), "asOf": "2026-12-01"}).json()
    assert r["method"] == "SEASONAL_RATIO" and r["forecastMinor"] > 0
    daily["2026-12-01"] = 80_000
    r = client.post("/v1/forecast/spending", json={"daily": _daily(daily), "asOf": "2026-12-01"}).json()
    assert r["forecastMinor"] < 500_000


def test_old_months_are_not_used(client):
    daily = {f"2024-0{m}-{d:02d}": 1_000 for m in (3, 4, 5) for d in range(1, 29)}
    daily["2026-12-05"] = 2_000
    r = client.post("/v1/forecast/spending", json={"daily": _daily(daily), "asOf": "2026-12-10"}).json()
    assert r["method"] == "RUN_RATE" and r["historyMonths"] == 0

