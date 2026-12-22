-- Phase 8: data pipelines. Every run of the document → bill pipeline and every step in it is recorded, so the user
-- can see where a bill came from (lineage) and what went wrong (monitoring). Invalid extractions are kept for review
-- (quarantine), never dropped. Rows hold identifiers, step names and short reasons; the extracted fields of a
-- quarantined document stay in the user's own row so they can correct them.

create table pipeline_run (
    id          uuid primary key,
    user_id     uuid        not null references app_user (id) on delete cascade,
    pipeline    text        not null check (pipeline in ('document-bill')),
    trigger     text        not null check (trigger in ('EVENT', 'REPLAY', 'REVIEW')),
    event_id    uuid unique,
    input_ref   text        not null check (length(input_ref) <= 80),
    output_ref  text check (length(output_ref) <= 80),
    outcome     text        not null check (outcome in ('RUNNING', 'BILL_CREATED', 'NEEDS_REVIEW', 'DUPLICATE', 'SKIPPED', 'FAILED')),
    detail      text check (length(detail) <= 300),
    started_at  timestamptz not null,
    finished_at timestamptz,
    duration_ms integer check (duration_ms >= 0)
);
create index pipeline_run_user_started_idx on pipeline_run (user_id, started_at desc);
create index pipeline_run_user_input_idx on pipeline_run (user_id, input_ref);
create index pipeline_run_user_output_idx on pipeline_run (user_id, output_ref);

create table pipeline_step_run (
    id          uuid primary key,
    run_id      uuid        not null references pipeline_run (id) on delete cascade,
    seq         smallint    not null check (seq between 1 and 20),
    step        text        not null check (step in ('CLASSIFY', 'EXTRACT', 'VALIDATE', 'DEDUPE', 'PERSIST', 'REVIEW')),
    status      text        not null check (status in ('OK', 'SKIPPED', 'QUARANTINED', 'FAILED')),
    input_ref   text        not null check (length(input_ref) <= 80),
    output_ref  text check (length(output_ref) <= 80),
    detail      text check (length(detail) <= 300),
    duration_ms integer     not null check (duration_ms >= 0),
    started_at  timestamptz not null,
    unique (run_id, seq)
);

create table document_extraction_issue (
    id               uuid primary key,
    user_id          uuid        not null references app_user (id) on delete cascade,
    document_id      uuid        not null references document (id) on delete cascade,
    run_id           uuid        not null references pipeline_run (id) on delete cascade,
    reasons          jsonb       not null,
    extracted        jsonb       not null,
    status           text        not null check (status in ('NEEDS_REVIEW', 'RESOLVED', 'DISMISSED')),
    resolved_bill_id uuid references bill (id) on delete set null,
    created_at       timestamptz not null,
    updated_at       timestamptz not null
);
create index document_extraction_issue_user_idx on document_extraction_issue (user_id, status, created_at desc);
-- At most one open review per document: replays update it instead of piling up duplicates.
create unique index document_extraction_issue_open_idx on document_extraction_issue (document_id) where status = 'NEEDS_REVIEW';

create index bill_source_document_idx on bill (user_id, source_document_id) where source_document_id is not null;
