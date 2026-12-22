"""Forecasts how much the user will spend by the end of the current month.

"Seasonal ratio": in each recent complete month, what share of that month's spending had happened by
today's point in the month? Dividing this month's spending so far by that share gives one estimate per
past month (this copes with rent or fees that land early in the month). Early in the month these
estimates are blended with typical month totals. The median is the forecast; the spread gives a range.

Every forecast is also back-tested on the user's own past months (forecasting around today's day of the month,
using only earlier months) and compared with a plain run-rate. If run-rate did better, run-rate is used, but
never in the first week of a month, when a few days say little about the whole month.

Only the last 12 complete months are used, and the earliest month in the data is skipped: it is usually
partial (the user started mid-month, or the data window starts mid-month), and a partial month would be
mistaken for a quiet one."""

import calendar
from collections import defaultdict
from datetime import date

import numpy as np

from ..schemas import ForecastBacktest, ForecastRequest, ForecastResponse

NAME = "spending-forecast"
VERSION = "1"
MAX_HISTORY_MONTHS = 6
MIN_HISTORY_MONTHS = 3
LOOKBACK_MONTHS = 12
MIN_DAY_FOR_RUN_RATE = 7
MIN_BACKTEST_POINTS = 3

Month = tuple[int, int]


def _days_in(m: Month) -> int:
    return calendar.monthrange(m[0], m[1])[1]


def _prev(m: Month) -> Month:
    return (m[0] - 1, 12) if m[1] == 1 else (m[0], m[1] - 1)


def _cumulative(daily: dict[int, int], days: int) -> np.ndarray:
    return np.cumsum([daily.get(d, 0) for d in range(1, days + 1)], dtype=float)


def _run_rate(spent: float, day: int, days: int) -> float:
    return spent / day * days


def _seasonal(spent: float, day: int, days: int, past: list[np.ndarray]) -> tuple[float, float, float]:
    """past: cumulative curves of earlier complete months. Returns (forecast, low, high)."""
    weight = day / days
    estimates = []
    for curve in past:
        total = curve[-1]
        if total <= 0:
            continue
        # The same relative point in that month (months differ in length).
        idx = min(len(curve), max(1, round(day / days * len(curve)))) - 1
        share = curve[idx] / total
        ratio_estimate = spent / share if share > 0 else total
        estimates.append(weight * ratio_estimate + (1 - weight) * total)
    if not estimates:
        rr = _run_rate(spent, day, days)
        return rr, rr, rr
    est = np.array(estimates)
    return (max(spent, float(np.median(est))), max(spent, float(est.min())), max(spent, float(est.max())))


def forecast(req: ForecastRequest) -> ForecastResponse:
    by_month: dict[Month, dict[int, int]] = defaultdict(lambda: defaultdict(int))
    for d in req.daily:
        if d.date <= req.as_of:
            by_month[(d.date.year, d.date.month)][d.date.day] += d.amount_minor

    current: Month = (req.as_of.year, req.as_of.month)
    day, days = req.as_of.day, _days_in(current)
    spent = float(sum(by_month[current].values()))

    # Complete months before the current one with any spending, most recent first: at most the last 12, and
    # never the earliest month in the data (usually partial, see above).
    earliest = min((mm for mm in by_month if sum(by_month[mm].values()) > 0), default=current)
    history: list[Month] = []
    m = _prev(current)
    for _ in range(LOOKBACK_MONTHS):
        if m <= earliest:
            break
        if sum(by_month[m].values()) > 0:
            history.append(m)
        m = _prev(m)

    curves = {mm: _cumulative(by_month[mm], _days_in(mm)) for mm in history}
    label = f"{current[0]:04d}-{current[1]:02d}"
    recent = [curves[mm] for mm in history[:MAX_HISTORY_MONTHS]]

    if len(recent) < MIN_HISTORY_MONTHS:
        rr = _run_rate(spent, day, days)
        return ForecastResponse(model=NAME, version=VERSION, method="RUN_RATE",
                                reason=f"Needs {MIN_HISTORY_MONTHS} complete earlier months of spending (in the last year) to "
                                       "learn your monthly pattern; projecting this month's daily rate instead.",
                                month=label, spent_minor=int(spent), forecast_minor=int(round(rr)),
                                low_minor=int(spent), high_minor=int(round(max(rr, spent))),
                                history_months=len(recent))

    # Back-test on the user's own months, around today's point in the month, using only earlier months.
    anchor = min(max(day, 3), 27)
    checkpoints = sorted({max(2, anchor - 3), anchor, min(28, anchor + 3)})
    seasonal_err, run_err = [], []
    for i, target in enumerate(history):
        earlier = [curves[mm] for mm in history[i + 1:i + 1 + MAX_HISTORY_MONTHS]]
        if len(earlier) < MIN_HISTORY_MONTHS:
            break
        curve, total = curves[target], curves[target][-1]
        tdays = len(curve)
        for checkpoint in checkpoints:
            so_far = curve[checkpoint - 1]
            if so_far <= 0:
                continue
            seasonal_err.append(abs(_seasonal(so_far, checkpoint, tdays, earlier)[0] - total) / total)
            run_err.append(abs(_run_rate(so_far, checkpoint, tdays) - total) / total)

    backtest = None
    use_run_rate = False
    if len(seasonal_err) >= MIN_BACKTEST_POINTS:
        backtest = ForecastBacktest(points=len(seasonal_err), mape=round(float(np.mean(seasonal_err)), 4),
                                    run_rate_mape=round(float(np.mean(run_err)), 4))
        use_run_rate = backtest.run_rate_mape < backtest.mape and day >= MIN_DAY_FOR_RUN_RATE

    if use_run_rate:
        rr = _run_rate(spent, day, days)
        point, low, high = rr, spent, rr
    else:
        point, low, high = _seasonal(spent, day, days, recent)

    if use_run_rate:
        reason = "On your past months, projecting the daily rate was more accurate than your monthly pattern."
    elif backtest:
        reason = "Based on how your spending usually builds up through a month, checked against your past months."
    else:
        reason = "Based on how your spending usually builds up through a month (not enough months yet to back-test)."
    return ForecastResponse(model=NAME, version=VERSION, method="RUN_RATE" if use_run_rate else "SEASONAL_RATIO",
                            reason=reason, month=label, spent_minor=int(spent), forecast_minor=int(round(point)),
                            low_minor=int(round(low)), high_minor=int(round(high)),
                            history_months=len(recent), backtest=backtest)
