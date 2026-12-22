# NOVA

**Your life, intelligently orchestrated.**

NOVA is an agentic personal intelligence platform: tasks, calendar, finance, documents and routines, coordinated by specialised AI agents, ML models and event-driven data pipelines — with every consequential action gated by user approval.

> Status: **Phase 7 complete (core modules, event backbone, a privacy-first AI assistant, on-device agents that propose changes for your approval, and personal insights from models trained only on your data).** Nothing in this repository is production-ready yet. See [PROJECT_STATUS.md](PROJECT_STATUS.md) for what is built and verified.

## Repository layout

| Path | What lives there | Tech |
|---|---|---|
| `frontend/` | Web app | React, TypeScript, Tailwind, Vite |
| `backend/` | Core API, auth, agents, event processing | Java, Spring Boot |
| `ml-service/` | Per-user prediction, anomaly-detection and forecast models (see `ml-service/README.md`) | Python, FastAPI, scikit-learn |
| `infra/` | Docker Compose, CI, cloud config | Docker, GitHub Actions |
| `docs/` | Architecture and design documents | Markdown |

## Getting started

```powershell
git clone https://github.com/shreya28/nova.git
cd nova
Copy-Item .env.example .env   # then fill in local values
```

### Frontend

```powershell
cd frontend
npm install
npm run dev        # http://localhost:5173
npm test           # unit, route and accessibility tests
npm run build      # type-check + production build
```

The dev server forwards `/api` to the backend on port 8080, so start the backend (below) first, then open http://localhost:5173 and create an account. Uploaded documents are stored on disk under `backend/data/documents` (git-ignored); set `NOVA_DOCUMENTS_DIR` to change it.

### Backend

Needs Docker Desktop running and JDK 25. `JAVA_HOME` must point at the JDK folder (not its `bin`):

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.2"
cd backend
.\mvnw spring-boot:run     # starts Postgres (5442), Redis (6392) and Kafka (9094) via Docker, applies migrations, serves http://localhost:8080
.\mvnw verify              # unit, integration (Testcontainers: Postgres, Redis, Kafka) and architecture tests
```

API docs (dev only): http://localhost:8080/swagger-ui

### Local AI (assistant)

The assistant needs [Ollama](https://ollama.com) running on this computer (free, about 2 GB installer) plus two models (about 2.4 GB):

```powershell
winget install --id Ollama.Ollama -e
```

```powershell
ollama pull granite4.1:3b
```

```powershell
ollama pull nomic-embed-text:v1.5
```

Personal questions (documents, money, tasks, calendar, memory) are only ever answered by this local model. To let general questions use free cloud AI as well, put your own free keys in `.env` (`GROQ_API_KEY`, `GEMINI_API_KEY`, `OPENROUTER_API_KEY`); any provider without a key is skipped. On a laptop CPU a private answer takes roughly 20–60 seconds.

### ML service (insights)

Optional: without it, every insight still works from simple, labelled rules. Needs Python 3.14.

```powershell
cd ml-service
python -m venv .venv
.\.venv\Scripts\pip install -r requirements-dev.txt
```

Put a random token of at least 32 characters in the root `.env` as `NOVA_ML_TOKEN` (the backend and the ML service both read it), then:

```powershell
.\.venv\Scripts\python run.py      # http://127.0.0.1:8090 (local only)
```

```powershell
.\.venv\Scripts\python -m pytest   # tests
```

Models are trained per user, in memory, and used only when they beat a simple rule on that person's held-out data. See `ml-service/README.md`.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [System design](docs/SYSTEM_DESIGN.md)
- [Database design](docs/DATABASE_DESIGN.md)
- [API design](docs/API_DESIGN.md)
- [Agent architecture](docs/AGENT_ARCHITECTURE.md)
- [Development roadmap](docs/DEVELOPMENT_ROADMAP.md)
- [Project status](PROJECT_STATUS.md)
