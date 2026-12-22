# NOVA ML service

A small FastAPI service that the NOVA backend calls for predictions. It is **stateless**: each request
carries only the features a model needs, models are fitted on the user's own data (or reused from an
in-memory cache keyed by that exact data), and nothing is written to disk.

| Endpoint | What it does | Model |
|---|---|---|
| `POST /v1/predict/task-priority` | Suggests a priority for new tasks | Class-balanced logistic regression on hashed title words + due-date distance |
| `POST /v1/predict/task-duration` | Suggests a time estimate | Ridge regression on the same features (log-minutes) |
| `POST /v1/detect/spending-anomalies` | Flags unusual expenses, with the reason | Isolation Forest + "at least 2× the category's usual amount" |
| `POST /v1/forecast/spending` | Month-end spending forecast with a range | Seasonal ratio, back-tested against run-rate on the user's past months |
| `GET /v1/models` | Model list and cache counters | |
| `GET /health` | Liveness (no token needed) | |

## Honesty rules built into the models

- A task model is used only if, on the person's **own held-out tasks** (cross-validation), it beats a
  simple baseline: always their most common priority, or always their median estimate. Otherwise the
  response says `BELOW_BASELINE` or `INSUFFICIENT_DATA`, and the backend uses labelled rules instead.
- Every anomaly carries a plain reason (for example "5.1× your usual Dining amount").
- The forecast is back-tested on the person's past months. If a plain run-rate was more accurate for
  them, run-rate is used, and the response says so.
- Inputs are minimal: titles and due-date distances for tasks; amounts, categories and dates for
  spending. Never descriptions, merchant names or account details.

## Security

- Every endpoint except `/health` needs `Authorization: Bearer $NOVA_ML_TOKEN`. The service refuses to
  start without a token of at least 32 characters. It reads `NOVA_ML_*` keys from the repository's
  git-ignored `.env` (and nothing else from it).
- Binds to `127.0.0.1` by default. Request bodies over 5 MB are rejected, unknown fields are rejected,
  and validation errors never echo submitted values. API docs are switched off.

## Run locally

```powershell
cd ml-service
python -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements-dev.txt
.\.venv\Scripts\python run.py        # http://127.0.0.1:8090
```

Put a token in the repository's `.env` first (`NOVA_ML_TOKEN=...`; see `.env.example`). The backend
reads the same file.

Or with Docker: `docker compose --profile ml up -d --build ml-service`.

## Test and benchmark

```powershell
.\.venv\Scripts\python -m pytest
.\.venv\Scripts\python -m eval.benchmark   # synthetic data only; writes eval/RESULTS.md
```

The benchmark uses made-up data. It checks the pipeline and compares design choices (for example
logistic regression against gradient-boosted trees). It is not a claim about accuracy for real people.
