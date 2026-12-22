# NOVA — Database Design

PostgreSQL 17 with the `pgvector` extension. Migrations with **Flyway** (versioned SQL, `backend/src/main/resources/db/migration`). Hibernate runs with `ddl-auto=validate` — the schema is owned by migrations, never generated.

## Conventions

- Primary keys: `uuid` (generated in the application as UUIDv7 for index locality).
- Every user-owned table: `user_id uuid not null references app_user(id) on delete cascade`, and an index leading with `user_id`.
- Timestamps: `created_at`, `updated_at` as `timestamptz`; all times stored in UTC; the user's IANA timezone lives on `app_user`.
- Money: `amount_minor bigint` + `currency char(3)` — never floating point.
- Enums: `text` + `check` constraint (easier to migrate than Postgres enums).
- Soft delete only where the user may undo (tasks, documents); hard delete on account deletion.
- Optimistic locking: `version bigint` on mutable aggregates.

## Core tables (by phase)

### Phase 2 — identity
| Table | Key columns / constraints |
|---|---|
| `app_user` | `email citext unique`, `password_hash`, `display_name`, `timezone`, `locale`, `status` |
| `refresh_token` | `user_id`, `token_hash unique`, `family_id`, `expires_at`, `revoked_at`, `replaced_by` |
| `consent_record` | `user_id`, `purpose` (e.g. `LLM_PROCESSING`), `granted_at`, `withdrawn_at` |

### Phase 3 — core modules
| Table | Key columns / constraints |
|---|---|
| `task` | `title`, `notes`, `status` check, `priority` check (1–4), `due_at`, `estimated_minutes`, `completed_at`, `recurrence_rule` (RFC 5545 RRULE), `parent_task_id` (subtasks) |
| `task_dependency` | `(task_id, depends_on_task_id)` PK, check `task_id <> depends_on_task_id`; cycle check in application |
| `calendar_event` | `title`, `starts_at`, `ends_at` check `ends_at > starts_at`, `all_day`, `location`, `source` (`NOVA`/external), `external_id`; GiST index on `tstzrange(starts_at, ends_at)` for conflict queries |
| `finance_account` | user-defined labels only (e.g. "Salary account") — **no bank credentials** |
| `transaction` | `account_id`, `occurred_on`, `amount_minor`, `currency`, `direction` (`INCOME`/`EXPENSE`), `category`, `merchant`, `source` (`MANUAL`/`CSV`/`DOCUMENT`), `source_ref` |
| `budget` | `category`, `period` (`MONTHLY`), `limit_minor`, unique `(user_id, category, period)` |
| `subscription` | `name`, `amount_minor`, `cadence`, `next_charge_on`, `status`, `detected_from` |
| `bill` | `provider`, `account_ref_hash`, `amount_minor`, `due_on`, `billing_period`, `status`, `source_document_id`; unique `(user_id, provider, account_ref_hash, billing_period)` |
| `document` | `filename`, `mime_type`, `size_bytes`, `storage_key`, `sha256`, `status`, `document_type`, `type_confidence`, `text`; unique `(user_id, sha256)` |
| `document_field` | extracted key/value, `confidence`, `validated` |
| `document_extraction_issue` | quarantine for invalid extractions, with reason |

### Phase 4 — eventing
| Table | Purpose |
|---|---|
| `outbox_event` | `id`, `aggregate_type`, `aggregate_id`, `type`, `payload jsonb`, `created_at`, `published_at` (partial index where null) |
| `processed_event` | `(consumer, event_id)` PK — idempotency |
| `pipeline_step_run` | lineage: `correlation_id`, `step`, `input_ref`, `output_ref`, `status`, `error`, `duration_ms` |

### Phase 5–6 — intelligence & agents
| Table | Purpose |
|---|---|
| `document_chunk` | `document_id`, `ordinal`, `content`, `embedding vector(N)` (N fixed once the embedding model is chosen), HNSW index, `user_id` filter column |
| `memory_item` | `category`, `content`, `source_type`, `source_ref`, `retention_until`, `pinned`, `embedding vector(N)` |
| `conversation`, `conversation_message` | assistant history, `role`, `content`, `tool_calls jsonb` |
| `agent_definition` | seeded: key, name, responsibilities, enabled |
| `agent_tool_permission` | `(agent_key, tool_key, permission_level)` |
| `agent_run`, `agent_step` | orchestration trace: parent run, delegated agent, tool, input, output, status, error |
| `approval_request` | `agent_run_id`, `action jsonb`, `status` (`PENDING`/`APPROVED`/`REJECTED`/`EXPIRED`), `decided_at` |

### Phase 7–9 — ML, automations
| Table | Purpose |
|---|---|
| `model_evaluation` (built in Phase 7, `V6__insights.sql`; replaces the planned `prediction` table) | per user and model: `status`, `version`, `trained_on`, held-out `metrics jsonb` against a baseline, `reason`, `evaluated_at`. Predictions themselves aren't stored: they're cheap to recompute and storing them would keep personal data longer than needed. |
| `insight_dismissal` (Phase 7) | `user_id`, `transaction_id` (cascade on delete): expenses the user marked "not unusual" |
| `pipeline_run`, `pipeline_step_run` (Phase 8, `V7__pipelines.sql`) | one row per pipeline run (`trigger` EVENT/REPLAY/REVIEW, unique `event_id` so a redelivered event runs once, `outcome`, timings) and one per step (CLASSIFY → EXTRACT → VALIDATE → DEDUPE → PERSIST, or REVIEW) with input/output references. Details name fields and reasons, never the values. |
| `document_extraction_issue` (Phase 8) | the quarantine: a document whose bill couldn't be read fully, with reason codes and what was extracted; `NEEDS_REVIEW` → `RESOLVED` (links the bill) or `DISMISSED`. At most one open item per document. |
| `automation` (Phase 9, `V8__automations.sql`) | `trigger_type` EVENT (one of 5 event types) or SCHEDULE (daily local time), `conditions jsonb` (validated against the trigger's fields), `action_type` CREATE_TASK/NOTIFY/BRIEFING with `action_params jsonb`, `approval_mode` AUTO/ASK, `status`, `origin` USER/AGENT, `next_run_at`, `last_run_at` |
| `automation_execution` (Phase 9) | unique `(automation_id, trigger_ref)`, so each event or day runs an automation at most once; `status` SUCCEEDED/SKIPPED/FAILED/AWAITING_APPROVAL/REJECTED; `planned jsonb` (exactly what will happen, shown before approval); `output_ref` |
| `notification`, `notification_settings`, `briefing` (Phase 9) | in-app notifications only (link must be an internal path; `source_ref` unique per user, so retries don't duplicate), quiet hours, and one stored briefing per user per day |

## Isolation and integrity tests (required at each checkpoint)

- Migrations apply cleanly on an empty database (Testcontainers).
- `ddl-auto=validate` passes against the migrated schema.
- Cross-user read/update/delete attempts return 404 on every resource endpoint.
- Constraint tests: duplicate bill, end-before-start event, self-dependency, negative budget.
