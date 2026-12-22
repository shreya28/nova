-- Phase 7: insights. The ML service stores nothing; these tables keep only what the user needs to see later.

-- The latest evaluation of each model for each user, so the Insights page can show how each one is doing
-- (examples used, held-out metrics, or why it isn't used yet).
create table model_evaluation (
    user_id      uuid        not null references app_user (id) on delete cascade,
    model        text        not null check (model in ('task-priority', 'task-duration', 'spending-anomalies', 'spending-forecast')),
    version      text        not null check (length(version) between 1 and 20),
    status       text        not null check (status in ('TRAINED', 'INSUFFICIENT_DATA', 'BELOW_BASELINE', 'SEASONAL_RATIO', 'RUN_RATE')),
    trained_on   integer     not null check (trained_on >= 0),
    metrics      jsonb,
    reason       text        not null check (length(reason) <= 500),
    evaluated_at timestamptz not null,
    primary key (user_id, model)
);

-- Expenses the user marked as expected, so they stop being flagged as unusual.
create table insight_dismissal (
    user_id        uuid        not null references app_user (id) on delete cascade,
    transaction_id uuid        not null references finance_transaction (id) on delete cascade,
    dismissed_at   timestamptz not null,
    primary key (user_id, transaction_id)
);
