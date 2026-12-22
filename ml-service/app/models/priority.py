"""Suggests a priority (1 = highest … 4 = lowest) for new tasks, learned from the user's own tasks.

The model is a class-balanced logistic regression on hashed title words plus due-date distance. It is
only used when, on the user's own held-out tasks, it beats always guessing their most common priority."""

from collections import Counter
from dataclasses import dataclass

import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import accuracy_score, f1_score
from sklearn.model_selection import StratifiedGroupKFold

from ..schemas import PriorityMetrics, PriorityPrediction, PriorityResponse, TaskPredictionRequest
from .cache import CACHE
from .features import task_features

NAME = "task-priority"
VERSION = "1"
MIN_EXAMPLES = 30
MIN_PER_CLASS = 5
MIN_DISTINCT_TITLES = 10
MIN_GAIN = 0.03  # must beat the baseline's accuracy by at least 3 points


@dataclass(frozen=True)
class _Fitted:
    status: str
    reason: str
    trained_on: int
    metrics: PriorityMetrics | None
    model: LogisticRegression | None


def _new_model() -> LogisticRegression:
    return LogisticRegression(alpha=1.0, max_iter=2000, class_weight="balanced")


def _fit(titles: list[str], due: list[float | None], labels: list[int]) -> _Fitted:
    counts = Counter(labels)
    kept = {c for c, n in counts.items() if n >= MIN_PER_CLASS}
    rows = [i for i, y in enumerate(labels) if y in kept]
    n = len(rows)
    if n < MIN_EXAMPLES or len(kept) < 2:
        return _Fitted(
            "INSUFFICIENT_DATA",
            f"Needs at least {MIN_EXAMPLES} tasks using at least two different priorities "
            f"(each used {MIN_PER_CLASS}+ times); has {n} usable.",
            n, None, None,
        )

    x = task_features([titles[i] for i in rows], [due[i] for i in rows])
    y = np.array([labels[i] for i in rows])
    # Identical titles (repeated chores) share a group, so the same title never sits in both the training and
    # the test folds; otherwise held-out scores would look better than real use.
    groups = np.array([" ".join(titles[i].lower().split()) for i in rows])
    distinct = len(set(groups.tolist()))
    folds = min(5, min(counts[c] for c in kept), distinct)
    if distinct < MIN_DISTINCT_TITLES or folds < 2:
        return _Fitted("INSUFFICIENT_DATA", f"Needs at least {MIN_DISTINCT_TITLES} different task titles to test itself fairly; "
                       f"has {distinct}.", n, None, None)
    accs, f1s, base_accs = [], [], []
    for train, test in StratifiedGroupKFold(n_splits=folds, shuffle=True, random_state=0).split(x, y, groups):
        if len(set(y[train].tolist())) < 2 or len(test) == 0:
            continue  # a fold this lopsided can't train or test anything
        model = _new_model().fit(x[train], y[train])
        pred = model.predict(x[test])
        majority = Counter(y[train].tolist()).most_common(1)[0][0]
        accs.append(accuracy_score(y[test], pred))
        f1s.append(f1_score(y[test], pred, average="macro", zero_division=0))
        base_accs.append(float(np.mean(y[test] == majority)))

    if len(accs) < 2:
        return _Fitted("INSUFFICIENT_DATA", "Your tasks are too similar to test a model fairly yet.", n, None, None)
    metrics = PriorityMetrics(
        accuracy=round(float(np.mean(accs)), 4),
        macro_f1=round(float(np.mean(f1s)), 4),
        baseline_accuracy=round(float(np.mean(base_accs)), 4),
        folds=folds,
    )
    if metrics.accuracy < metrics.baseline_accuracy + MIN_GAIN:
        return _Fitted(
            "BELOW_BASELINE",
            "On your own held-out tasks it didn't beat always guessing your most common priority.",
            n, metrics, None,
        )
    return _Fitted("TRAINED", "Beats the baseline on your held-out tasks.", n, metrics, _new_model().fit(x, y))


def predict(req: TaskPredictionRequest) -> PriorityResponse:
    labelled = [t for t in req.history if t.priority is not None]
    titles = [t.title for t in labelled]
    due = [t.due_in_days for t in labelled]
    labels = [t.priority for t in labelled]
    key = CACHE.key(NAME, VERSION, [titles, due, labels])
    fitted: _Fitted = CACHE.get_or_fit(key, lambda: _fit(titles, due, labels))

    predictions: list[PriorityPrediction] = []
    if fitted.model is not None:
        xq = task_features([q.title for q in req.items], [q.due_in_days for q in req.items])
        proba = fitted.model.predict_proba(xq)
        classes = fitted.model.classes_
        for row in proba:
            best = int(np.argmax(row))
            predictions.append(PriorityPrediction(priority=int(classes[best]), confidence=round(float(row[best]), 4)))
    return PriorityResponse(
        model=NAME, version=VERSION, status=fitted.status, trained_on=fitted.trained_on,
        reason=fitted.reason, metrics=fitted.metrics, predictions=predictions,
    )
