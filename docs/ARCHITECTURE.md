# NOVA — Architecture

## 1. Guiding decisions

| Decision | Choice | Why |
|---|---|---|
| Backend shape | **Modular monolith** (one Spring Boot app, strict module boundaries) | One developer, one user base, one database. Microservices would add network failure modes, distributed transactions and deployment cost with no scaling benefit at this size. Modules are packaged so any one can be extracted later. |
| Polyglot split | **Java core + one Python ML service** | ML libraries (scikit-learn, XGBoost, pandas) are Python-native. Everything else stays in Java. This is the only service boundary we start with, and it is justified by the language ecosystem, not by fashion. |
| Database | **PostgreSQL 17 + pgvector** | Relational integrity for tasks/finance, plus vector search in the same transactional store — no separate vector DB to keep in sync. |
| Events | **Kafka with a transactional outbox** | Writes and their events commit atomically in Postgres; a relay publishes the outbox to Kafka. Consumers are idempotent (processed-event table keyed by event id). |
| Cache / rate limits | **Redis** | Read-through caching of dashboards, LLM rate limiting, short-lived workflow locks. |
| Spark / Airflow | **Not planned** | Per-user data volume is small (thousands of rows, not billions). Kafka consumers + scheduled Spring jobs cover ingestion, validation and enrichment. Revisit only if a batch workload provably outgrows a single JVM. |
| Kubernetes | **Not planned** | Docker Compose locally; a managed container service (AWS ECS Fargate) in production. K8s operational cost is not justified for one app + one ML service. |
| Terraform | **Yes, Phase 10** | Reproducible AWS infrastructure (VPC, RDS, ElastiCache, MSK or self-hosted Kafka, ECS). |

## 2. High-level view

```
                    ┌─────────────────────────────┐
  Browser  ───────► │  frontend (React SPA, Vite) │
                    └──────────────┬──────────────┘
                                   │ HTTPS  REST + WebSocket
                    ┌──────────────▼──────────────────────────────────┐
                    │ backend  (Spring Boot modular monolith)         │
                    │                                                 │
                    │  identity  tasks  calendar  finance  documents  │
                    │  memory    insights  automations                │
                    │  intelligence (LLM, RAG)   agents (orchestrator,│
                    │  tool registry, approvals)   eventing (outbox)  │
                    └───┬───────────┬───────────┬──────────────┬──────┘
                        │           │           │              │ HTTP (internal)
                 ┌──────▼───┐ ┌─────▼────┐ ┌────▼────┐   ┌─────▼──────────┐
                 │PostgreSQL│ │  Redis   │ │  Kafka  │   │ ml-service     │
                 │+ pgvector│ │          │ │         │   │ (FastAPI)      │
                 └──────────┘ └──────────┘ └─────────┘   └────────────────┘
                                                │
                                       LLM provider (external, Phase 5,
                                       provider not yet chosen)
```

## 3. Backend module boundaries

Each module is a top-level package under `one.nova` (final package name confirmed in Phase 2) with `api` (controllers, DTOs), `application` (use cases, transactions), `domain` (entities, rules) and `infrastructure` (repositories, clients). Modules talk to each other only through `application` interfaces or domain events — never through another module's repositories. This is enforced with ArchUnit tests.

| Module | Owns |
|---|---|
| `identity` | Users, credentials, refresh tokens, roles, consent records |
| `tasks` | Tasks, subtasks, dependencies, recurrence rules |
| `calendar` | Events, availability, conflict detection, external-calendar connectors (interface first) |
| `finance` | Transactions, budgets, subscriptions, bills, reminders — **read/record only, never moves money** |
| `documents` | Uploads, OCR text, classification, extracted fields, chunks + embeddings |
| `memory` | User-visible memory items with source, category, retention |
| `intelligence` | LLM gateway, prompt templates, RAG retrieval, structured output parsing |
| `agents` | Orchestrator, agent definitions, tool registry, permissions, approvals, run history |
| `automations` | Triggers, conditions, actions, executions |
| `insights` | Aggregations and ML predictions surfaced to the UI |
| `eventing` | Outbox, Kafka publishing, consumer idempotency, dead-letter handling |
| `shared` | Error model, auth principal, clock, pagination |

## 4. Cross-cutting rules

- **User isolation**: every user-owned row carries `user_id`; every repository query is scoped by the authenticated principal. Integration tests attempt cross-user access on every endpoint. PostgreSQL row-level security is added as defence in depth in Phase 3.
- **Approval gates**: any agent or automation action classed as *consequential* (creates/changes data the user did not explicitly request in that turn, sends anything outward, deletes anything) requires a stored approval before execution.
- **No silent data loss**: invalid records go to a quarantine table / dead-letter topic with the reason, never dropped.
- **Lineage**: every derived record (extracted bill, generated reminder, embedding) stores its source id and the pipeline step that produced it.
- **Secrets**: environment variables only; `.env` is git-ignored; `.env.example` documents names.
- **Finance safety**: no payment initiation code paths exist. Bank-account connections are out of scope until the user explicitly authorises a specific provider.

## 5. Runtime versions

See [PROJECT_STATUS.md](../PROJECT_STATUS.md#environment) for what is installed and the verified versions chosen.
