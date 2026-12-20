-- Phase 2: identity
create extension if not exists citext;

create table app_user (
    id            uuid primary key,
    email         citext      not null unique,
    password_hash text        not null,
    display_name  text        not null check (length(display_name) between 1 and 80),
    timezone      text        not null default 'Asia/Kolkata',
    locale        text        not null default 'en-IN',
    status        text        not null default 'ACTIVE' check (status in ('ACTIVE', 'DISABLED')),
    created_at    timestamptz not null,
    updated_at    timestamptz not null,
    version       bigint      not null default 0
);

create table refresh_token (
    id          uuid primary key,
    user_id     uuid        not null references app_user (id) on delete cascade,
    token_hash  text        not null unique,
    family_id   uuid        not null,
    expires_at  timestamptz not null,
    revoked_at  timestamptz,
    replaced_by uuid references refresh_token (id) on delete set null,
    created_at  timestamptz not null
);
create index refresh_token_user_idx on refresh_token (user_id);
create index refresh_token_family_idx on refresh_token (family_id);

create table consent_record (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    purpose      text        not null check (purpose in ('CLOUD_AI_TASKS', 'CLOUD_AI_CALENDAR')),
    granted_at   timestamptz not null,
    withdrawn_at timestamptz
);
create index consent_record_user_idx on consent_record (user_id);
