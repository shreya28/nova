# NOVA — Development Roadmap

Each phase ends at a checkpoint. A phase is **done** only when its checkpoint passes with real command output recorded in [PROJECT_STATUS.md](../PROJECT_STATUS.md). No phase starts until the previous checkpoint passes.

| Phase | Scope | Checkpoint evidence |
|---|---|---|
| **0 — Inspection** | Environment audit, architecture docs, repo + GitHub | Docs present, versions verified, repo pushed |
| **1 — UI foundation** | Vite + React + TS + Tailwind; design tokens (light/dark); app shell, collapsible sidebar, top bar, command/search palette; dashboard with clearly labelled sample data; loading/empty/error states; all routes as designed placeholders | `tsc` clean, `vite build`, route smoke tests (Vitest + Testing Library), axe accessibility checks, browser console clean, screenshots at 375/768/1440 px in both themes |
| **2 — Backend foundation** | Spring Boot 4.2, Java 25 target, Maven wrapper; Postgres via Docker Compose; Flyway; Spring Security with JWT + rotating refresh cookies; user registration/profile; Problem Details errors; JSON logging; springdoc | `mvn verify`: unit + Testcontainers integration tests, auth flow tests, migration test, ArchUnit module rules |
| **3 — Core modules** | Tasks, Calendar, Finance (manual + CSV), Documents (upload, text extraction); frontend wired to real APIs; sample data removed from those screens | CRUD + validation + cross-user isolation tests; generated API types compile; E2E (Playwright) happy paths |
| **4 — Event-driven** | Outbox, Kafka (KRaft, single broker locally), idempotent consumers, retries, DLT; Redis caching | Duplicate-delivery test, retry/DLT test, consistency test after broker restart |
| **5 — AI intelligence** | LLM gateway (provider **to be chosen by you**), embeddings + pgvector, RAG over documents, structured outputs, assistant chat with streaming, memory module | Retrieval tests on a fixed corpus, malformed-output handling, timeout/failure tests, usage-limit tests |
| **6 — Multi-agent** | Orchestrator, 7 agents, tool registry, permission policy, approval gates, run history UI | Policy tests (consequential actions blocked without approval), audit-log completeness, failure-recovery tests |
| **7 — ML** | Task priority + duration (XGBoost), spending anomalies (Isolation Forest), training/eval pipeline, FastAPI serving | Held-out metrics recorded, schema-validated inputs, fallback when service is down |
| **8 — Data pipelines** | Document → bill pipeline end-to-end, lineage, quarantine, pipeline monitoring | Pipeline replay test, lineage query test, invalid-data test |
| **9 — Proactive** | Automations engine, proactive briefings, adaptive scheduling suggestions, what-if simulations | Trigger tests, approval-required tests, pause/resume tests |
| **10 — Production** | Production Dockerfiles, GitHub Actions CI/CD, Terraform for AWS, Prometheus/Grafana, OpenTelemetry, backups, k6 load tests, OWASP ZAP baseline | Full regression suite green in CI; deploy + rollback rehearsal |

## Decisions that will need you

| When | Decision |
|---|---|
| Phase 5 | Which LLM / embedding provider, and its API key (paid service). |
| Phase 10 | AWS account, region (e.g. `ap-south-1` Mumbai) and monthly budget ceiling. |
| Any time | Whether the GitHub repo stays private or becomes public for your portfolio. |

## Explicitly out of scope until you decide otherwise

- Connecting real bank accounts or any payment initiation.
- Third-party calendar sync (Google/Outlook) — the connector interface is built in Phase 3; live OAuth integration needs your go-ahead and app registration.
- Spark, Airflow, Kubernetes — see the justification in [ARCHITECTURE.md](ARCHITECTURE.md).
