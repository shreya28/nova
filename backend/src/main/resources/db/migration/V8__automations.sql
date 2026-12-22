-- Phase 9: proactive features. Automations react to events or run on a daily schedule. Their actions stay inside
-- NOVA (a task, an in-app notification, a briefing): nothing is sent outside, no money moves. An automation the user
-- creates is their standing permission; one an agent proposes exists only after the user approves it, and any
-- automation can be set to ask before every action.

create table automation (
    id             uuid primary key,
    user_id        uuid        not null references app_user (id) on delete cascade,
    name           text        not null check (length(name) between 1 and 100),
    trigger_type   text        not null check (trigger_type in ('EVENT', 'SCHEDULE')),
    trigger_event  text check (trigger_event in ('finance.bill_created', 'task.created', 'calendar.event_created', 'document.uploaded', 'pipeline.needs_review')),
    schedule_time  time,
    conditions     jsonb       not null default '[]',
    action_type    text        not null check (action_type in ('CREATE_TASK', 'NOTIFY', 'BRIEFING')),
    action_params  jsonb       not null default '{}',
    approval_mode  text        not null default 'AUTO' check (approval_mode in ('AUTO', 'ASK')),
    status         text        not null check (status in ('ACTIVE', 'PAUSED')),
    origin         text        not null check (origin in ('USER', 'AGENT')),
    next_run_at    timestamptz,
    last_run_at    timestamptz,
    created_at     timestamptz not null,
    updated_at     timestamptz not null,
    check ((trigger_type = 'EVENT' and trigger_event is not null and schedule_time is null)
        or (trigger_type = 'SCHEDULE' and schedule_time is not null and trigger_event is null))
);
create index automation_user_idx on automation (user_id, created_at);
create index automation_event_idx on automation (user_id, trigger_event) where status = 'ACTIVE';
create index automation_due_idx on automation (next_run_at) where status = 'ACTIVE' and trigger_type = 'SCHEDULE';

create table automation_execution (
    id            uuid primary key,
    automation_id uuid        not null references automation (id) on delete cascade,
    user_id       uuid        not null references app_user (id) on delete cascade,
    trigger_ref   text        not null check (length(trigger_ref) <= 80),
    status        text        not null check (status in ('SUCCEEDED', 'SKIPPED', 'FAILED', 'AWAITING_APPROVAL', 'REJECTED')),
    planned       jsonb,
    detail        text check (length(detail) <= 300),
    output_ref    text check (length(output_ref) <= 80),
    started_at    timestamptz not null,
    finished_at   timestamptz,
    -- One execution per automation per trigger (event id or schedule slot): redelivered events do nothing.
    unique (automation_id, trigger_ref)
);
create index automation_execution_user_idx on automation_execution (user_id, started_at desc);
create index automation_execution_pending_idx on automation_execution (user_id) where status = 'AWAITING_APPROVAL';

create table notification (
    id            uuid primary key,
    user_id       uuid        not null references app_user (id) on delete cascade,
    kind          text        not null check (kind in ('REMINDER', 'BRIEFING', 'AUTOMATION', 'REVIEW')),
    title         text        not null check (length(title) between 1 and 200),
    body          text check (length(body) <= 1000),
    link          text check (link ~ '^/([a-z0-9_-]+(/[a-z0-9_-]+)*)?$'),
    source_ref    text check (length(source_ref) <= 80),
    -- Quiet hours delay delivery; the notification stays hidden until then.
    deliver_after timestamptz not null,
    created_at    timestamptz not null,
    read_at       timestamptz
);
create index notification_user_idx on notification (user_id, deliver_after desc);
create unique index notification_source_idx on notification (user_id, source_ref) where source_ref is not null;

create table notification_settings (
    user_id          uuid primary key references app_user (id) on delete cascade,
    quiet_start      time,
    quiet_end        time,
    updated_at       timestamptz not null,
    check ((quiet_start is null) = (quiet_end is null))
);

create table briefing (
    user_id    uuid        not null references app_user (id) on delete cascade,
    for_date   date        not null,
    content    jsonb       not null,
    created_at timestamptz not null,
    primary key (user_id, for_date)
);
