-- Transactional outbox: domain events are written in the same transaction as the change that caused them,
-- then relayed to Kafka. No FK to app_user on purpose: an account-deletion event must outlive the account.
-- Payloads carry identifiers and non-identifying facts only (no titles, descriptions, filenames or amounts).
create table outbox_event (
    id             uuid primary key,
    user_id        uuid,
    aggregate_type text        not null,
    aggregate_id   uuid,
    event_type     text        not null check (event_type ~ '^[a-z]+(\.[a-z_]+)+$'),
    payload        jsonb       not null default '{}'::jsonb,
    occurred_at    timestamptz not null,
    published_at   timestamptz,
    attempts       integer     not null default 0,
    last_error     text
);
create index outbox_event_unpublished_idx on outbox_event (id) where published_at is null;
create index outbox_event_published_idx on outbox_event (published_at) where published_at is not null;

-- Activity feed, projected from the event stream by a Kafka consumer. id = event id, so redelivery is harmless.
create table activity_entry (
    id             uuid primary key,
    user_id        uuid        not null references app_user (id) on delete cascade,
    event_type     text        not null,
    aggregate_type text        not null,
    aggregate_id   uuid,
    occurred_at    timestamptz not null,
    recorded_at    timestamptz not null
);
create index activity_entry_user_time_idx on activity_entry (user_id, occurred_at desc);
