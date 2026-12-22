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
| Kubernetes | **Not planned** | Docker Compose locally and on any demo VM. K8s operational cost is not justified for one app + one ML service. |
| Cost | **₹0 — free-only constraint** | Every component must be free to run. No paid APIs, no paid managed cloud services. See §5. |
| AI model | **Hybrid: free cloud APIs for general requests, local Ollama for personal data** | Cloud free tiers (Groq → Gemini → OpenRouter, order configurable) give better quality and speed for non-personal requests; personal finance, documents and memory are processed only by the local model. Small hand-written HTTP clients behind one `ChatProvider` interface (Spring AI was not needed for four endpoints and would add a version-coupling risk on Spring Boot 4.2). See §5. |
| Hosting | **Local Docker Compose; optional free-tier VM for a public demo** | AWS is not free long-term (see §5). Terraform is used only if a free-tier VM is adopted. |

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
                                       Ollama on the host (local LLM +
                                       embeddings, Phase 5, free)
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
| `memory` | User-visible memory items with source and category. Implemented inside `intelligence` (Phase 5) to avoid a dependency cycle: the assistant reads memories and memories need the local embedding model. |
| `intelligence` | LLM gateway, prompt templates, RAG retrieval, structured output parsing |
| `agents` | Orchestrator, agent definitions, tool registry, permissions, approvals, run history |
| `pipelines` | Document → bill pipeline: steps, lineage, quarantine and review, replay, monitoring (Phase 8) |
| `automations` | Triggers, conditions, actions, executions, approvals; in-app notifications, quiet hours, daily briefing (Phase 9) |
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

## 5. Free-only constraint (decided 20 Dec 2026)

**AI.** Development machine: Intel Core Ultra 5 125H, 15.6 GB RAM, integrated Intel Arc GPU (no NVIDIA). That runs small quantised models on CPU:
- Chat / tool calling: a ~3–4B-parameter instruct model (exact model picked in Phase 5 by testing tool-calling accuracy on NOVA's own tool set).
- Embeddings: a small local embedding model (e.g. `nomic-embed-text`); the pgvector dimension is fixed once it is chosen.
- Expect a few seconds per answer and weaker multi-step planning than large hosted models. The design compensates: deterministic Java handles validation, scheduling maths, conflict detection and permissions; the model only chooses tools and writes text.
- Memory budget: Docker stack (~4–5 GB) + model (~3 GB) fits in 16 GB, but not alongside heavy browser/IDE use. Ollama runs on the host, not in Docker, to keep the Docker allotment unchanged.

**Hybrid AI routing (decided 20 Dec 2026).** Every AI request is tagged with a data class before it is sent anywhere. A `ModelRouter` in the `intelligence` module picks the provider chain from that class:

| Data class | Examples | Provider chain (first available wins) |
|---|---|---|
| `GENERAL` | General chat with no personal context, "how should I plan a study week?" | Groq → Gemini → OpenRouter (`:free` models, `data_collection: deny`) → local Ollama → "AI unavailable" |
| `PERSONAL` | Anything touching documents, finance, memory, or retrieved (RAG) personal context | Local Ollama only → no-AI fallback |

How a message is classified (Phase 5, `DataClassifier` + `AssistantService`):
1. Deterministic rules: identifiers (email, Indian mobile, PAN, Aadhaar-like and account/card numbers, IFSC, ₹/lakh/crore amounts), "remember…/about me", or a first-person reference to a personal topic (money, documents, tasks, calendar, health, family, home…) → `PERSONAL`.
2. Otherwise the question is embedded **with the local model** and compared with the user's own document chunks and memories; a match at or above the calibrated threshold (0.58 cosine for nomic-embed-text v1.5) → `PERSONAL` ("relates to your documents/memory").
3. Sticky: once a conversation is `PERSONAL` it stays `PERSONAL`. The user can also start a private conversation, or switch on "Keep all AI on this device" in Settings.
4. `GENERAL` prompts carry no personal context at all (no memories, no excerpts, no name). The `ModelRouter` additionally refuses in code to send a `PERSONAL` or local-only request to any non-local provider.

Provider terms checked 20 Dec 2026: Gemini's free tier may use submitted content to improve Google's products and allows human review, and its terms say not to submit personal information; Groq states it does not retain inference data by default; OpenRouter `:free` models vary by provider, so requests set `provider.data_collection = "deny"`. This is why Groq is first in the default order.

Rules:
- **RAG is not a fallback provider.** RAG is how relevant context (document chunks, memories) is retrieved and attached to a prompt. Any prompt that carries retrieved personal context is automatically `PERSONAL`, so it never goes to a cloud provider.
- **Tasks and calendar items are personal-ish.** A task title like "Pay electricity bill" or an event with a person's name is still personal. Sending task and calendar text to cloud providers is **off by default**; the user can allow it per category in Settings. Documents, finance and memory can never be routed to the cloud.
- **Minimum data:** cloud prompts include only the fields the request needs (e.g. a task title, not the whole task list).
- **Failover:** a provider is skipped on timeout, rate-limit (HTTP 429) or error; a circuit breaker per provider avoids hammering one that is down. Free-tier limits are tracked in Redis so NOVA stops calling a provider before its daily cap.
- **No-AI fallback:** if every model is unavailable, core features still work (deterministic conflict detection, free-slot search, heuristic prioritisation) and the UI says AI is unavailable.
- **Transparency:** every answer records and shows which provider and model produced it.
- **OpenRouter:** configured to use only providers whose data policy excludes training/logging where OpenRouter offers that setting.
- **Keys:** each user creates their own free keys and puts them in their local `.env` (never committed). Any provider without a key is simply left out of the chain.
- Provider terms and free limits change often — re-check each provider's current terms at the start of Phase 5 before enabling it.

**Hosting.**
- Default: everything runs locally with Docker Compose — ₹0.
- CI: GitHub Actions free minutes for private repositories.
- Public demo (optional, Phase 10): a free-tier VM (Oracle Cloud Always Free ARM is the leading candidate because its RAM can hold Postgres + Redis + Kafka + app). Free-tier terms and capacity must be re-checked at Phase 10 — they change, and sign-up usually needs a card for identity verification.
- AWS: new-account free usage is credit-based and time-limited, and managed Kafka/RDS/ECS bill after that — so AWS is **not** the target. AWS deployment docs may be written as an optional path, never as the default.

## 6. Runtime versions

See [PROJECT_STATUS.md](../PROJECT_STATUS.md#environment) for what is installed and the verified versions chosen.

## 7. As built in Phase 7: the ML service

- **Linear models instead of XGBoost.** On synthetic data, logistic regression beat gradient-boosted trees (the XGBoost family) for task priority at every size tried, and fitted 100× faster (`ml-service/eval/RESULTS.md`). A personal dataset is small, so a simple model is the better default. XGBoost isn't installed.
- **Honesty gate.** Each model is fitted per user and used only if it beats a simple baseline on held-out data (grouped by task title, so a repeated task can't leak into its own test). Otherwise the backend uses a plain, labelled rule. New users therefore see rules until they have enough history.
- **Stateless and minimal.** The backend sends only the features a model needs; nothing is persisted in the service. The backend keeps only each model's latest evaluation.
- **Fallback.** If the service is off (no token), unreachable, slow or replies with anything that isn't a model result, every insight still works from rules and says so.

## 8. As built in Phases 8 and 9: pipelines and automations

- **Document → bill pipeline** (`pipelines` module). A Kafka consumer reacts to `document.uploaded` and `document.reclassified`. Each run is one transaction under a per-document advisory lock: CLASSIFY (bills and invoices only) → document-level dedupe → EXTRACT (fixed rules, no AI: amount labels, Indian number formats, several date styles) → VALIDATE (missing or implausible values) → DEDUPE (provider + account + period) → PERSIST. A run that fails validation is quarantined for the user to correct or dismiss; nothing is guessed. Every bill links back to its document and the runs that produced it (lineage). Runs are idempotent per event id, can be replayed, and report counts and timings (`nova.pipeline.runs`, `nova.pipeline.duration`).
- **Automations** (`automations` module). Rules are "when X (an event or a daily time), if these conditions hold, do Y" where Y is create a task, send an in-app notification, or prepare the daily briefing. Facts for conditions and `{placeholders}` are loaded from the user's own record, never from the event payload. Each trigger runs an automation at most once (unique execution key); a task created by an automation never triggers "task created" automations (no loops). ASK mode stores the planned action and waits for approval. The scheduler claims due rows with `FOR UPDATE SKIP LOCKED`, so several instances are safe. NOVA never sends email, SMS or push: everything stays in the in-app inbox, and quiet hours delay delivery.
- **Briefing** is built by fixed rules from tasks, calendar, bills, workload, forecast and open reviews; no language model writes it.
