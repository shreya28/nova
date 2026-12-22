"""Request and response shapes. Inputs are validated strictly: unknown fields, oversized lists and
out-of-range values are rejected before any model code runs."""

from datetime import date
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator
from pydantic.alias_generators import to_camel


class Model(BaseModel):
    model_config = ConfigDict(extra="forbid", alias_generator=to_camel, populate_by_name=True, frozen=True)


Title = Field(min_length=1, max_length=200)
DueInDays = Field(default=None, ge=-3650, le=3650, description="Due date minus the reference time, in days")


# ---------- tasks ----------

class TaskExample(Model):
    title: str = Title
    due_in_days: float | None = DueInDays
    priority: int | None = Field(default=None, ge=1, le=4)
    estimated_minutes: int | None = Field(default=None, ge=1, le=10080)


class TaskQuery(Model):
    title: str = Title
    due_in_days: float | None = DueInDays


class TaskPredictionRequest(Model):
    history: list[TaskExample] = Field(max_length=5000)
    items: list[TaskQuery] = Field(min_length=1, max_length=200)


Status = Literal["TRAINED", "INSUFFICIENT_DATA", "BELOW_BASELINE"]


class PriorityMetrics(Model):
    accuracy: float
    macro_f1: float
    baseline_accuracy: float
    folds: int


class PriorityPrediction(Model):
    priority: int
    confidence: float


class PriorityResponse(Model):
    model: str
    version: str
    status: Status
    trained_on: int
    reason: str
    metrics: PriorityMetrics | None = None
    predictions: list[PriorityPrediction] = []


class DurationMetrics(Model):
    mae_minutes: float
    baseline_mae_minutes: float
    folds: int


class DurationPrediction(Model):
    minutes: int


class DurationResponse(Model):
    model: str
    version: str
    status: Status
    trained_on: int
    reason: str
    metrics: DurationMetrics | None = None
    predictions: list[DurationPrediction] = []


# ---------- spending ----------

class Transaction(Model):
    id: str = Field(min_length=1, max_length=64)
    date: date
    amount_minor: int = Field(gt=0, le=10**13)
    category: str = Field(min_length=1, max_length=40)


class AnomalyRequest(Model):
    transactions: list[Transaction] = Field(max_length=20000)
    score_from: date

    @model_validator(mode="after")
    def unique_ids(self):
        if len({t.id for t in self.transactions}) != len(self.transactions):
            raise ValueError("transaction ids must be unique")
        return self


class Anomaly(Model):
    id: str
    reason: Literal["UNUSUAL_FOR_CATEGORY", "NEW_CATEGORY_LARGE"]
    score: float
    ratio: float = Field(description="Amount divided by the typical (median) amount in its category")
    category_median_minor: int
    category_count: int


class AnomalyResponse(Model):
    model: str
    version: str
    status: Literal["TRAINED", "INSUFFICIENT_DATA"]
    trained_on: int
    reason: str
    anomalies: list[Anomaly] = []


class DailyTotal(Model):
    date: date
    amount_minor: int = Field(ge=0, le=10**13)


class ForecastRequest(Model):
    daily: list[DailyTotal] = Field(max_length=1200)
    as_of: date


class ForecastBacktest(Model):
    points: int
    mape: float
    run_rate_mape: float


class ForecastResponse(Model):
    model: str
    version: str
    method: Literal["SEASONAL_RATIO", "RUN_RATE"]
    reason: str
    month: str
    spent_minor: int
    forecast_minor: int
    low_minor: int
    high_minor: int
    history_months: int
    backtest: ForecastBacktest | None = None
