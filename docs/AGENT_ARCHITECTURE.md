# NOVA — Agent Architecture

Agents are **not chatbot personas**. Each agent is a Java component with a declared responsibility, a fixed set of tools, and a permission profile. The LLM decides *which* tool to call with *what* arguments; Java code validates, authorises and executes.

## 1. Execution model

```
User message
   │
   ▼
Orchestrator ── plans steps (structured output: [{agent, goal, inputs}])
   │
   ├─► Schedule Agent ──► tools: calendar.listEvents, calendar.findFreeSlots, calendar.createEvent*
   ├─► Task Agent ──────► tools: tasks.list, tasks.create*, tasks.breakdown, ml.predictPriority
   ├─► Finance Agent ───► tools: finance.summary, finance.listBills, ml.detectAnomalies   (read-only)
   ├─► Document Agent ──► tools: documents.search (RAG), documents.getFields
   └─► ...
   │
   ▼
Policy check per tool call ──► READ: run │ WRITE (user asked this turn): run │ CONSEQUENTIAL: approval_request
   │
   ▼
agent_run / agent_step rows (audit) ──► SSE events to the UI (transparent delegation view)
```
`*` = write tool, subject to the policy check.

## 2. Permission levels

| Level | Examples | Rule |
|---|---|---|
| `READ` | list tasks, search documents, summarise spending | Always allowed for the user's own data |
| `WRITE` | create a task the user just asked for | Allowed when it directly fulfils the current request; shown in the UI |
| `CONSEQUENTIAL` | create items the user didn't ask for, reschedule events, delete anything, send any notification outside the app | Requires an `approval_request` the user approves |
| `FORBIDDEN` | move money, connect bank accounts, share data externally | No tool exists; cannot be granted |

Users can tighten (never loosen beyond `CONSEQUENTIAL`) per agent in Agent settings.

## 3. Agents

| Agent | Responsibility | Tools (initial) | Writes? |
|---|---|---|---|
| Orchestrator | Decompose request, delegate, merge results, ask clarifying questions | `delegate`, `memory.search` | No |
| Schedule | Events, conflicts, free slots, scheduling proposals | calendar.* | Yes (gated) |
| Task Intelligence | Task creation/breakdown, prioritisation, duration estimates | tasks.*, ml.predictPriority, ml.predictDuration | Yes (gated) |
| Financial Intelligence | Summaries, budgets, bills, anomalies | finance.* (read), ml.detectAnomalies | Reminders only (gated) |
| Document Intelligence | Classification, extraction, RAG answers | documents.*, rag.retrieve | Extracted fields (pipeline) |
| Predictive Intelligence | Forecasts and what-if analyses | ml.*, insights.* | No |
| Wellness & Routine | Routine patterns, workload balance suggestions | tasks.list, calendar.list, insights.* | No (suggestions only) |
| Notification | Compose and deliver in-app notifications; quiet hours | notifications.create | In-app only |

## 4. Safety rules

- Tool arguments are validated against JSON Schema generated from Java records before execution.
- Tools always run as the requesting user; there is no cross-user tool.
- Content from documents, memory and web-like sources is wrapped as data; instructions inside it are never executed.
- Max steps per run (default 8) and per-run token budget prevent runaway loops.
- Every run is replayable from `agent_step` for debugging and shown in Activity History.
- Agent failures surface to the user with the failing step and reason; partial results are labelled as partial.

## 5. Implementation notes (Phase 6)

- Framework: **Spring AI** tool-calling abstractions (provider-agnostic). LangChain4j only if Spring AI lacks a needed capability — not both by default.
- Orchestrator plans with structured output, then executes steps itself; agents are plain Spring beans implementing `Agent { AgentResult handle(AgentTask) }`.
- Approvals resume a run from its stored state, so a run can wait hours for approval without holding a thread.
