-- Phase 3: tasks, calendar, finance, documents. Every user-owned table carries user_id with cascade delete.

-- ---------- Tasks ----------
create table task (
    id                uuid primary key,
    user_id           uuid        not null references app_user (id) on delete cascade,
    parent_task_id    uuid references task (id) on delete cascade,
    title             text        not null check (length(title) between 1 and 200),
    notes             text check (length(notes) <= 5000),
    status            text        not null default 'TODO' check (status in ('TODO', 'IN_PROGRESS', 'DONE')),
    priority          smallint    not null default 3 check (priority between 1 and 4),
    due_at            timestamptz,
    estimated_minutes integer check (estimated_minutes between 1 and 10080),
    recurrence_rule   text check (recurrence_rule ~ '^FREQ=(DAILY|WEEKLY|MONTHLY)(;INTERVAL=[1-9][0-9]?)?$'),
    completed_at      timestamptz,
    created_at        timestamptz not null,
    updated_at        timestamptz not null,
    version           bigint      not null default 0,
    check ((status = 'DONE') = (completed_at is not null))
);
create index task_user_status_due_idx on task (user_id, status, due_at);
create index task_parent_idx on task (parent_task_id);

create table task_dependency (
    task_id            uuid not null references task (id) on delete cascade,
    depends_on_task_id uuid not null references task (id) on delete cascade,
    primary key (task_id, depends_on_task_id),
    check (task_id <> depends_on_task_id)
);
create index task_dependency_depends_idx on task_dependency (depends_on_task_id);

-- ---------- Calendar ----------
create extension if not exists btree_gist;

create table calendar_event (
    id          uuid primary key,
    user_id     uuid        not null references app_user (id) on delete cascade,
    title       text        not null check (length(title) between 1 and 200),
    description text check (length(description) <= 5000),
    location    text check (length(location) <= 300),
    starts_at   timestamptz not null,
    ends_at     timestamptz not null,
    all_day     boolean     not null default false,
    source      text        not null default 'NOVA' check (source in ('NOVA', 'EXTERNAL')),
    external_id text,
    created_at  timestamptz not null,
    updated_at  timestamptz not null,
    version     bigint      not null default 0,
    check (ends_at > starts_at)
);
create index calendar_event_user_range_idx on calendar_event using gist (user_id, tstzrange(starts_at, ends_at));

-- ---------- Finance ----------
create table finance_transaction (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    occurred_on  date        not null,
    amount_minor bigint      not null check (amount_minor > 0),
    currency     text        not null default 'INR' check (currency ~ '^[A-Z]{3}$'),
    direction    text        not null check (direction in ('INCOME', 'EXPENSE')),
    category     text        not null check (length(category) between 1 and 40),
    description  text        not null check (length(description) between 1 and 200),
    source       text        not null default 'MANUAL' check (source in ('MANUAL', 'CSV', 'DOCUMENT')),
    source_ref   text,
    created_at   timestamptz not null
);
create index finance_transaction_user_date_idx on finance_transaction (user_id, occurred_on desc);

create table budget (
    id          uuid primary key,
    user_id     uuid    not null references app_user (id) on delete cascade,
    category    text    not null check (length(category) between 1 and 40),
    limit_minor bigint  not null check (limit_minor > 0),
    currency    text    not null default 'INR' check (currency ~ '^[A-Z]{3}$'),
    created_at  timestamptz not null,
    unique (user_id, category)
);

create table subscription (
    id             uuid primary key,
    user_id        uuid        not null references app_user (id) on delete cascade,
    name           text        not null check (length(name) between 1 and 100),
    amount_minor   bigint      not null check (amount_minor > 0),
    currency       text        not null default 'INR' check (currency ~ '^[A-Z]{3}$'),
    cadence        text        not null check (cadence in ('WEEKLY', 'MONTHLY', 'YEARLY')),
    next_charge_on date        not null,
    status         text        not null default 'ACTIVE' check (status in ('ACTIVE', 'CANCELLED')),
    created_at     timestamptz not null
);
create index subscription_user_idx on subscription (user_id, next_charge_on);

create table bill (
    id                 uuid primary key,
    user_id            uuid        not null references app_user (id) on delete cascade,
    provider           text        not null check (length(provider) between 1 and 100),
    account_ref_hash   text,
    amount_minor       bigint      not null check (amount_minor > 0),
    currency           text        not null default 'INR' check (currency ~ '^[A-Z]{3}$'),
    due_on             date        not null,
    billing_period     text,
    status             text        not null default 'DUE' check (status in ('DUE', 'PAID')),
    paid_on            date,
    source_document_id uuid,
    created_at         timestamptz not null
);
create index bill_user_due_idx on bill (user_id, status, due_on);
create unique index bill_dedupe_idx on bill (user_id, provider, account_ref_hash, billing_period)
    where account_ref_hash is not null and billing_period is not null;

-- ---------- Documents ----------
create table document (
    id              uuid primary key,
    user_id         uuid        not null references app_user (id) on delete cascade,
    filename        text        not null check (length(filename) between 1 and 255),
    mime_type       text        not null,
    size_bytes      bigint      not null check (size_bytes > 0),
    storage_key     text        not null unique,
    sha256          text        not null check (sha256 ~ '^[0-9a-f]{64}$'),
    status          text        not null default 'UPLOADED' check (status in ('UPLOADED', 'PROCESSED', 'NEEDS_OCR', 'FAILED')),
    document_type   text,
    type_confidence real,
    text_content    text,
    search_vector   tsvector generated always as (to_tsvector('english', coalesce(filename, '') || ' ' || coalesce(text_content, ''))) stored,
    created_at      timestamptz not null,
    updated_at      timestamptz not null,
    unique (user_id, sha256)
);
create index document_user_created_idx on document (user_id, created_at desc);
create index document_search_idx on document using gin (search_vector);

alter table bill add constraint bill_source_document_fk foreign key (source_document_id) references document (id) on delete set null;
