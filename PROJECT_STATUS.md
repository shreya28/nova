# NOVA — Project Status

_Last updated: 20 Dec 2026_

## Current phase: 0 — Project inspection ✅ PASS

## Checkpoint 0 report

**PHASE:** 0 — Project inspection and architecture

**COMPLETED FEATURES:**
- Project home created at `C:\Users\nsudh\ClaudeProjects\NOVA` (outside OneDrive to avoid sync/lock problems with `.git`, `node_modules`, `target/`).
- Git repository initialised; private GitHub remote `https://github.com/shreya28/nova` created and pushed.
- Environment and dependency-compatibility audit (below).
- Architecture, system, database, API, agent and roadmap documents.

**FILES CREATED:** `README.md`, `PROJECT_STATUS.md`, `.gitignore`, `.gitattributes`, `.env.example`, `docs/ARCHITECTURE.md`, `docs/SYSTEM_DESIGN.md`, `docs/DATABASE_DESIGN.md`, `docs/API_DESIGN.md`, `docs/AGENT_ARCHITECTURE.md`, `docs/DEVELOPMENT_ROADMAP.md`, placeholder folders `frontend/ backend/ ml-service/ infra/`. Also `C:\Users\nsudh\ClaudeProjects\README.md` (index of all Claude projects; not in this repo).

**FILES MODIFIED:** none (new repository — no existing implementation to preserve).

**TEST RESULTS:**
- Java compilation: n/a (no code yet)
- Frontend compilation: n/a (no code yet)
- Unit / integration tests: n/a
- Database: n/a
- API: n/a
- Security: `.env` and key files git-ignored; no secrets in repo (checked with a grep for key/token patterns)
- Regression: n/a
- Docs: all relative links between docs resolve (scripted check)
- Repository: `git push` to `origin/main` succeeded; working tree clean

**STATUS:** PASS

**UNRESOLVED ISSUES:** see "Risks" below.

**NEXT STEPS:** Phase 1 — premium UI foundation.

## Environment

Audited 20 Dec 2026 on the development machine (Windows 11).

| Tool | Installed | Notes |
|---|---|---|
| Git | 2.53.0 | ✅ |
| GitHub CLI | 2.106.1, logged in as `shreya28` | ✅ |
| JDK | 26.0.1 | Spring Initializr offers Java 17/21/25/27 for Boot 4.2. **Plan: compile with `--release 25` (LTS) on JDK 26; run on a Java 25 image in Docker.** |
| Maven / Gradle | not installed | Use the Maven Wrapper (`mvnw`) committed to the repo — no global install needed. |
| Spring Boot | latest GA 4.2.1 (start.spring.io) | Target for Phase 2 |
| Node / npm | 24.18.0 / 11.16.0 | ✅ |
| Vite / React / Tailwind / TypeScript (npm latest) | 8.4.4 / 19.3.1 / 4.3.5 / 7.1.2 | Compatibility to be confirmed by an actual build in Phase 1 |
| Python | 3.14.6 | scikit-learn 1.10.0 and XGBoost 3.4.1 publish versions for it — install verified in Phase 7 |
| Docker Desktop | 29.9.2, Compose 5.6.1, running | ~7.6 GB RAM allotted, 18 CPUs — enough for Postgres + Redis + single Kafka broker + app; Spark would not fit comfortably (another reason it's excluded) |
| kubectl | 1.36.1 client | Not needed (no Kubernetes planned) |
| AWS CLI | 2.39.3 | Phase 10 |
| psql, redis-cli, Terraform | not installed | Postgres/Redis are accessed through Docker; Terraform installed in Phase 10 |

## Risks and open points

1. **JDK 26 vs. Java 25 target** — mitigated by `--release 25`; if a library breaks on JDK 26 at build time, install Temurin 25.
2. **TypeScript 7** (native compiler) is new; if tooling (e.g. typescript-eslint) lags, pin TypeScript 5.9.x for Phase 1. Decided at build time with evidence.
3. **Free-only constraint (decided 20 Dec 2026)** — AI runs locally via Ollama; hosting is local Docker, with an optional free-tier VM for a public demo; no AWS by default. Trade-off: a small local model on a 16 GB, CPU-only laptop is slower and less capable than paid models. See ARCHITECTURE §5.
4. **Personal data** — NOVA will hold personal finance and documents. With a local model nothing leaves the machine; any external provider would need in-app disclosure and opt-in (SYSTEM_DESIGN §5).
5. **Repository visibility** — private. Make it public only when you decide, after checking that no personal data or keys have ever been committed.

## Phase history

| Phase | Status | Date |
|---|---|---|
| 0 | PASS | 20 Dec 2026 |
