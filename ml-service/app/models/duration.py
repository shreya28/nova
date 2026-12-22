"""Suggests a time estimate for new tasks, learned from the estimates the user gave earlier tasks.

Ridge regression on hashed title words and due-date distance, predicting log-minutes. It is used only
when its held-out error is at least 5% lower than always suggesting the user's median estimate."""

from dataclasses import dataclass

import numpy as np
from sklearn.linear_model import Ridge
from sklearn.model_selection import KFold

from ..schemas import DurationMetrics, DurationPrediction, DurationResponse, TaskPredictionRequest
from .cache import CACHE
from .features import task_features

NAME = "task-duration"
VERSION = "1"
MIN_EXAMPLES = 20
MAX_RATIO_TO_BASELINE = 0.95
_NICE = [5, 10, 15, 20, 25, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300, 360, 480, 600, 720, 960, 1440]


def nice_minutes(minutes: float, low: int, high: int) -> int:
    """Rounds to a friendly value, but never outside the range of estimates the user has actually used."""
    value = min(max(minutes, low), high)
    nice = min(_NICE, key=lambda m: abs(m - value)) if value <= _NICE[-1] else int(round(value / 60) * 60)
    return int(nice) if low <= nice <= high else int(round(value))


@dataclass(frozen=True)
class _Fitted:
    status: str
    reason: str
    trained_on: int
    metrics: DurationMetrics | None
    model: Ridge | None
    low: int
    high: int


def _fit(titles: list[str], due: list[float | None], minutes: list[int]) -> _Fitted:
    n = len(titles)
    if n < MIN_EXAMPLES:
        return _Fitted("INSUFFICIENT_DATA", f"Needs at least {MIN_EXAMPLES} tasks with a time estimate; has {n}.",
                       n, None, None, 0, 0)
    x = task_features(titles, due)
    y = np.log1p(np.array(minutes, dtype=float))
    folds = min(5, n // 4)
    errs, base = [], []
    for train, test in KFold(n_splits=folds, shuffle=True, random_state=0).split(x):
        model = Ridge(alpha=1.0).fit(x[train], y[train])
        pred = np.expm1(model.predict(x[test]))
        actual = np.expm1(y[test])
        errs.append(float(np.mean(np.abs(pred - actual))))
        base.append(float(np.mean(np.abs(np.median(np.expm1(y[train])) - actual))))
    metrics = DurationMetrics(mae_minutes=round(float(np.mean(errs)), 2),
                              baseline_mae_minutes=round(float(np.mean(base)), 2), folds=folds)
    low, high = int(min(minutes)), int(max(minutes))
    # Strictly better than the baseline, and a baseline that isn't already perfect (all estimates equal).
    if metrics.baseline_mae_minutes <= 0 or metrics.mae_minutes >= metrics.baseline_mae_minutes * MAX_RATIO_TO_BASELINE:
        return _Fitted("BELOW_BASELINE",
                       "On your own held-out tasks it wasn't clearly better than suggesting your usual estimate.",
                       n, metrics, None, low, high)
    return _Fitted("TRAINED", "Beats the baseline on your held-out tasks.", n, metrics,
                   Ridge(alpha=1.0).fit(x, y), low, high)


def predict(req: TaskPredictionRequest) -> DurationResponse:
    examples = [t for t in req.history if t.estimated_minutes is not None]
    titles = [t.title for t in examples]
    due = [t.due_in_days for t in examples]
    minutes = [t.estimated_minutes for t in examples]
    key = CACHE.key(NAME, VERSION, [titles, due, minutes])
    fitted: _Fitted = CACHE.get_or_fit(key, lambda: _fit(titles, due, minutes))

    predictions: list[DurationPrediction] = []
    if fitted.model is not None:
        xq = task_features([q.title for q in req.items], [q.due_in_days for q in req.items])
        for value in np.expm1(fitted.model.predict(xq)):
            predictions.append(DurationPrediction(minutes=nice_minutes(float(value), fitted.low, fitted.high)))
    return DurationResponse(model=NAME, version=VERSION, status=fitted.status, trained_on=fitted.trained_on,
                            reason=fitted.reason, metrics=fitted.metrics, predictions=predictions)
