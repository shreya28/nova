"""Turns a task (title plus how far away its due date is) into a sparse feature vector.

Words are hashed rather than stored in a vocabulary, so nothing from the titles is kept in the model
beyond hashed counts, and the same text always maps to the same features."""

import numpy as np
from scipy import sparse
from sklearn.feature_extraction.text import HashingVectorizer

_VECTORIZER = HashingVectorizer(
    n_features=2**12,
    ngram_range=(1, 2),
    token_pattern=r"(?u)\b\w+\b",
    alternate_sign=False,
    norm="l2",
)

# none, overdue, today/tomorrow, within 3 days, within a week, within a month, later
_DUE_BUCKETS = 7


def _due_bucket(days: float | None) -> int:
    if days is None:
        return 0
    if days < 0:
        return 1
    if days <= 1:
        return 2
    if days <= 3:
        return 3
    if days <= 7:
        return 4
    if days <= 31:
        return 5
    return 6


def task_features(titles: list[str], due_in_days: list[float | None]) -> sparse.csr_matrix:
    text = _VECTORIZER.transform([t.lower() for t in titles])
    due = np.zeros((len(titles), _DUE_BUCKETS))
    for i, d in enumerate(due_in_days):
        due[i, _due_bucket(d)] = 1.0
    return sparse.hstack([text, sparse.csr_matrix(due)], format="csr")
