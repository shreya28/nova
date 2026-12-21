-- Phase 6: agents, their audit trail, and the approval inbox.
-- Every row belongs to one user and is removed with the account.

create table agent_run (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    goal         text        not null check (length(goal) between 1 and 1000),
    status       text        not null check (status in ('RUNNING', 'COMPLETED', 'WAITING_APPROVAL', 'FAILED')),
    summary      text check (length(summary) <= 8000),
    error        text check (length(error) <= 1000),
    model        text,
    created_at   timestamptz not null,
    finished_at  timestamptz
);
create index agent_run_user_idx on agent_run (user_id, created_at desc);

-- One row per planned tool call: what was asked, which policy applied and what happened (replayable audit).
create table agent_step (
    id          uuid primary key,
    run_id      uuid        not null references agent_run (id) on delete cascade,
    ordinal     int         not null check (ordinal between 0 and 20),
    agent       text        not null,
    tool        text        not null,
    permission  text        not null check (permission in ('READ', 'WRITE', 'UNKNOWN')),
    args        jsonb       not null default '{}'::jsonb,
    why         text check (length(why) <= 500),
    status      text        not null check (status in ('DONE', 'AWAITING_APPROVAL', 'BLOCKED', 'FAILED')),
    result      text check (length(result) <= 4000),
    created_at  timestamptz not null,
    unique (run_id, ordinal)
);

-- A change an agent wants to make. Nothing happens until the user approves; approval runs the stored,
-- already-validated arguments without asking the model again.
create table approval_request (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    run_id       uuid references agent_run (id) on delete set null,
    step_ordinal int,
    agent        text        not null,
    tool         text        not null,
    args         jsonb       not null,
    summary      text        not null check (length(summary) between 1 and 500),
    warnings     jsonb       not null default '[]'::jsonb,
    status       text        not null check (status in ('PENDING', 'EXECUTING', 'EXECUTED', 'REJECTED', 'EXPIRED', 'FAILED')),
    result       text check (length(result) <= 1000),
    created_at   timestamptz not null,
    expires_at   timestamptz not null,
    decided_at   timestamptz
);
create index approval_user_status_idx on approval_request (user_id, status, created_at desc);

-- Users can switch individual agents off (tighten only; nothing can loosen the approval rule).
create table agent_preference (
    user_id  uuid    not null references app_user (id) on delete cascade,
    agent    text    not null,
    enabled  boolean not null,
    primary key (user_id, agent)
);
