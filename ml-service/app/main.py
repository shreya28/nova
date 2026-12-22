"""NOVA ML service: stateless prediction endpoints called only by the NOVA backend.

Each request carries the minimum features needed. Models are fitted per request (or reused from an
in-memory cache keyed by the exact data) and nothing is stored. Every endpoint except /health needs the
shared service token."""

import logging
import secrets

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from threadpoolctl import threadpool_limits

from . import config
from .models import anomalies, duration, forecast, priority
from .schemas import (AnomalyRequest, AnomalyResponse, DurationResponse, ForecastRequest, ForecastResponse,
                      PriorityResponse, TaskPredictionRequest)

log = logging.getLogger("nova.ml")


def create_app(token: str | None = None) -> FastAPI:
    expected = token if token is not None else config.service_token()
    # Requests are tiny per-user fits. Many maths threads only add overhead (measured: one thread was
    # 2-4x faster on an 18-core laptop) and would compete with the local language model for the CPU.
    threadpool_limits(limits=1)
    app = FastAPI(title="NOVA ML service", docs_url=None, redoc_url=None, openapi_url=None)

    @app.middleware("http")
    async def guard(request: Request, call_next):
        # The token is checked here, before any body is read or parsed, so anonymous callers cost nothing.
        if request.url.path != "/health" and not _authorised(request.headers.get("authorization")):
            return JSONResponse({"error": "Missing or invalid service token."}, status_code=401)
        if request.method in ("POST", "PUT", "PATCH"):
            length = request.headers.get("content-length")
            if length is None:
                return JSONResponse({"error": "Content-Length is required."}, status_code=411)
            if not length.isdigit() or int(length) > config.MAX_BODY_BYTES:
                return JSONResponse({"error": "Request body is too large."}, status_code=413)
        return await call_next(request)

    @app.exception_handler(RequestValidationError)
    async def validation_error(_: Request, exc: RequestValidationError):
        # Report where and what was wrong, never the submitted values (they can be personal).
        problems = []
        for e in exc.errors()[:20]:
            loc = list(e.get("loc", ()))
            if e.get("type") == "extra_forbidden" and loc:
                loc = loc[:-1]  # the unknown key itself is submitted data
            problems.append({"field": ".".join(str(p) for p in loc), "message": e.get("msg", "")})
        return JSONResponse({"error": "Invalid request.", "problems": problems}, status_code=422)

    def _authorised(authorization: str | None) -> bool:
        supplied = authorization[7:] if authorization and authorization.startswith("Bearer ") else ""
        return secrets.compare_digest(supplied.encode(), expected.encode())


    @app.get("/health")
    def health() -> dict:
        return {"status": "ok"}

    @app.get("/v1/models")
    def models() -> dict:
        return {"models": [
            {"name": priority.NAME, "version": priority.VERSION, "kind": "logistic regression on hashed title words",
             "minExamples": priority.MIN_EXAMPLES},
            {"name": duration.NAME, "version": duration.VERSION, "kind": "ridge regression on hashed title words",
             "minExamples": duration.MIN_EXAMPLES},
            {"name": anomalies.NAME, "version": anomalies.VERSION, "kind": "isolation forest with category ratios",
             "minExamples": anomalies.MIN_TRANSACTIONS},
            {"name": forecast.NAME, "version": forecast.VERSION, "kind": "seasonal ratio with back-testing",
             "minExamples": forecast.MIN_HISTORY_MONTHS},
        ]}

    @app.post("/v1/predict/task-priority")
    def predict_priority(req: TaskPredictionRequest) -> PriorityResponse:
        return priority.predict(req)

    @app.post("/v1/predict/task-duration")
    def predict_duration(req: TaskPredictionRequest) -> DurationResponse:
        return duration.predict(req)

    @app.post("/v1/detect/spending-anomalies")
    def detect_anomalies(req: AnomalyRequest) -> AnomalyResponse:
        return anomalies.detect(req)

    @app.post("/v1/forecast/spending")
    def forecast_spending(req: ForecastRequest) -> ForecastResponse:
        return forecast.forecast(req)

    return app
