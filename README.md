# NOVA

**Your life, intelligently orchestrated.**

NOVA is an agentic personal intelligence platform: tasks, calendar, finance, documents and routines, coordinated by specialised AI agents, ML models and event-driven data pipelines — with every consequential action gated by user approval.

> Status: **Phase 1 complete (UI foundation with sample data).** Nothing in this repository is production-ready yet. See [PROJECT_STATUS.md](PROJECT_STATUS.md) for what is built and verified.

## Repository layout

| Path | What lives there | Tech |
|---|---|---|
| `frontend/` | Web app | React, TypeScript, Tailwind, Vite |
| `backend/` | Core API, auth, agents, event processing | Java, Spring Boot |
| `ml-service/` | Prediction and anomaly-detection models | Python, FastAPI, scikit-learn, XGBoost |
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

Run instructions for the backend and ML service are added as those phases land.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [System design](docs/SYSTEM_DESIGN.md)
- [Database design](docs/DATABASE_DESIGN.md)
- [API design](docs/API_DESIGN.md)
- [Agent architecture](docs/AGENT_ARCHITECTURE.md)
- [Development roadmap](docs/DEVELOPMENT_ROADMAP.md)
- [Project status](PROJECT_STATUS.md)
