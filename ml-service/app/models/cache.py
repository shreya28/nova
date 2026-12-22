"""A small in-memory cache of fitted models, keyed by a hash of the exact training data.

Nothing is written to disk: when the process stops, every fitted model and its data are gone."""

import hashlib
import json
import threading
import time
from collections import OrderedDict
from typing import Any, Callable

_MAX_ENTRIES = 64
_TTL_SECONDS = 30 * 60  # fitted models (derived from personal data) don't linger


class FitCache:
    def __init__(self, max_entries: int = _MAX_ENTRIES, ttl_seconds: float = _TTL_SECONDS):
        self._items: OrderedDict[str, tuple[float, Any]] = OrderedDict()
        self._ttl = ttl_seconds
        self._lock = threading.Lock()
        self._max = max_entries
        self.hits = 0
        self.misses = 0

    @staticmethod
    def key(model: str, version: str, payload: Any) -> str:
        raw = json.dumps(payload, sort_keys=True, default=str, separators=(",", ":"))
        return hashlib.sha256(f"{model}:{version}:{raw}".encode()).hexdigest()

    def get_or_fit(self, key: str, fit: Callable[[], Any]) -> Any:
        with self._lock:
            entry = self._items.get(key)
            if entry is not None and time.monotonic() - entry[0] < self._ttl:
                self._items.move_to_end(key)
                self.hits += 1
                return entry[1]
            self._items.pop(key, None)
        value = fit()  # outside the lock: fitting can take a moment
        with self._lock:
            self.misses += 1
            self._items[key] = (time.monotonic(), value)
            self._items.move_to_end(key)
            while len(self._items) > self._max:
                self._items.popitem(last=False)
        return value

    def clear(self) -> None:
        with self._lock:
            self._items.clear()
            self.hits = self.misses = 0


CACHE = FitCache()
