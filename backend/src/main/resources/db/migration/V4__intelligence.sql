-- Phase 5: AI assistant, retrieval (RAG) over documents, and user-visible memory.
-- Embeddings come from the local model only (nomic-embed-text v1.5 → 768 dimensions).
create extension if not exists vector;

-- Per-user AI privacy preference: when true, nothing is ever sent to a cloud provider.
alter table app_user add column ai_local_only boolean not null default false;

-- Indexing state per document, so failed or pending embeddings are retried.
create table document_index (
    document_id  uuid primary key references document (id) on delete cascade,
    user_id      uuid        not null references app_user (id) on delete cascade,
    status       text        not null check (status in ('PENDING', 'INDEXED', 'NO_TEXT', 'FAILED')),
    chunk_count  int         not null default 0,
    attempts     int         not null default 0,
    last_error   text check (length(last_error) <= 300),
    next_attempt_at timestamptz,
    updated_at   timestamptz not null
);
create index document_index_retry_idx on document_index (next_attempt_at) where status in ('PENDING', 'FAILED');

create table document_chunk (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    document_id  uuid        not null references document (id) on delete cascade,
    ordinal      int         not null check (ordinal >= 0),
    content      text        not null check (length(content) between 1 and 4000),
    embedding    vector(768) not null,
    created_at   timestamptz not null,
    unique (document_id, ordinal)
);
create index document_chunk_user_idx on document_chunk (user_id);
create index document_chunk_embedding_idx on document_chunk using hnsw (embedding vector_cosine_ops);

create table memory_item (
    id          uuid primary key,
    user_id     uuid        not null references app_user (id) on delete cascade,
    content     text        not null check (length(content) between 1 and 500),
    category    text        not null default 'GENERAL' check (category in ('GENERAL', 'PREFERENCE', 'PERSON', 'GOAL', 'ROUTINE')),
    source      text        not null check (source in ('USER', 'CHAT')),
    embedding   vector(768),
    created_at  timestamptz not null,
    updated_at  timestamptz not null
);
create index memory_item_user_idx on memory_item (user_id, created_at desc);

create table conversation (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    title        text        not null check (length(title) between 1 and 120),
    -- Sticky: once a conversation touches personal data it stays PERSONAL (local model only).
    data_class   text        not null check (data_class in ('GENERAL', 'PERSONAL')),
    created_at   timestamptz not null,
    updated_at   timestamptz not null
);
create index conversation_user_idx on conversation (user_id, updated_at desc);

create table conversation_message (
    id               uuid primary key,
    conversation_id  uuid        not null references conversation (id) on delete cascade,
    role             text        not null check (role in ('USER', 'ASSISTANT')),
    content          text        not null check (length(content) between 1 and 20000),
    data_class       text check (data_class in ('GENERAL', 'PERSONAL')),
    provider         text,
    model            text,
    sources          jsonb       not null default '[]'::jsonb,
    created_at       timestamptz not null
);
create index conversation_message_conv_idx on conversation_message (conversation_id, created_at);
