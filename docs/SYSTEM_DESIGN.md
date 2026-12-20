# NOVA — System Design

## 1. Request paths

**Synchronous (user-facing CRUD)**: SPA → REST → controller → application service (`@Transactional`) → repository → Postgres. The same transaction writes an `outbox_event` row for anything other modules must react to.

**Asynchronous (reactions, pipelines)**: outbox relay → Kafka topic → idempotent consumer → application service. Failures retry with backoff (3 attempts), then land on `<topic>.dlt` with the error, and are visible in Activity History.

**Real-time updates**: backend pushes "something changed" notifications to the SPA over a WebSocket (STOMP) channel per user; the SPA refetches via REST. The socket never carries data the user could not already fetch.

## 2. Event catalogue (initial)

| Topic | Key | Produced when | Consumed by |
|---|---|---|---|
| `nova.task.v1` | userId | task created/updated/completed | insights, agents |
| `nova.calendar.v1` | userId | event created/changed | agents (conflicts), notifications |
| `nova.document.v1` | userId | document uploaded / processed | document pipeline, finance, agents |
| `nova.finance.v1` | userId | transaction/bill recorded | insights (anomaly), notifications |
| `nova.agent.v1` | userId | agent run started/finished, approval requested | activity history, notifications |
| `nova.automation.v1` | userId | trigger fired, execution finished | activity history |

Envelope (JSON, versioned): `eventId (UUID)`, `type`, `version`, `occurredAt`, `userId`, `correlationId`, `causationId`, `payload`. Keying by `userId` keeps one user's events ordered within a partition.

## 3. Worked example — electricity bill upload

1. `POST /api/v1/documents` stores the file (local volume in dev, S3 in prod), writes `document` row (status `UPLOADED`) + outbox `DocumentUploaded`. Returns 202.
2. Document pipeline consumer: OCR (Tesseract via Tess4J for images/scanned PDFs; PDFBox text for digital PDFs) → `document.text`.
3. Classification (rules first, LLM fallback in Phase 5) → `document_type = UTILITY_BILL`, confidence stored.
4. Field extraction → structured output `{provider, accountRef, amount, currency, dueDate, billingPeriod}`.
5. Validation (amount > 0, currency ISO-4217, due date plausible) — failures go to `document_extraction_issue` with status `NEEDS_REVIEW`, shown to the user; nothing is discarded.
6. Duplicate check on `(user_id, provider, account_ref_hash, billing_period)` unique key.
7. Persist `bill` row with `source_document_id` (lineage) + outbox `BillRecorded`.
8. Finance consumer updates dashboard aggregates (Redis cache evicted).
9. Schedule agent proposes a reminder (e.g. 3 days before due). Creating a reminder the user didn't ask for is consequential → it is created as a *suggestion* awaiting one-click approval unless the user has a standing automation allowing it.
10. Notification agent notifies the user.

Every step writes a `pipeline_step_run` row (step, input ref, output ref, status, duration, error) — this is the lineage and monitoring trail.

## 4. Reliability patterns

| Concern | Mechanism |
|---|---|
| Write + event atomicity | Transactional outbox |
| Duplicate delivery | `processed_event(consumer, event_id)` primary key; consumer work + insert in one transaction |
| Poison messages | Bounded retries → DLT → visible in UI, replayable |
| LLM failures/timeouts | Provider failover chain by data class (ARCHITECTURE §5), per-provider timeouts and circuit breakers (Resilience4j), graceful "AI unavailable" UI; core features never depend on the LLM |
| ML service down | Backend falls back to heuristic scoring and flags the result as non-ML |
| Usage limits | Per-user request/concurrency limit in Redis (protects the local model from being saturated); requests over the limit are rejected with a clear message |

## 5. Security model

- Authentication: email + password (Argon2id hashing), short-lived JWT access token (15 min, held in memory by the SPA) + rotating refresh token in an `HttpOnly; Secure; SameSite=Strict` cookie, stored hashed server-side, with reuse detection.
- Authorisation: per-user ownership on every resource; agent tools run with the *user's* identity and a narrower permission set.
- Input validation at the API boundary (Bean Validation); parameterised queries only (JPA); file uploads type-sniffed and size-limited.
- Prompt-injection defence: document text and retrieved content are passed to the LLM as data, never as instructions; tool calls proposed by the LLM are validated against the tool schema and the permission/approval policy before execution.
- Audit: agent tool calls, approvals and automation executions are append-only records.
- Personal data: minimum fields stored; users can export and delete their data. Documents, finance and memory are processed only by the local model. Cloud providers receive only `GENERAL` requests; sending task or calendar text to them is opt-in per category, disclosed in-app.

## 6. Observability

Structured JSON logs with `correlationId`; Micrometer metrics → Prometheus → Grafana; OpenTelemetry tracing across backend ↔ ml-service ↔ Kafka (Phase 10).
