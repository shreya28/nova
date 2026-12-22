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

## 6. As built in Phase 6 (where it differs from the plan above)

The design above was written before Phase 6. What was built is stricter in places, and these are the differences:

- **Every change needs approval.** There is no `WRITE`-without-approval level: creating a task or an event, even one the user just asked for, becomes an `approval_request`. The small local model misreads requests often enough (measured: wrong dates, invented details) that "the user asked for it" can't be trusted to mean "the user wants exactly this".
- **Plan, then execute; the planner never sees data.** One structured call (Ollama JSON-schema output, temperature 0, at most 6 steps) sees only the request, the tool list and dates resolved in code. It never sees document, memory or tool-result text, so instructions hidden in a document cannot cause an action. Read tools run immediately; a second call summarises their results and is told to ignore instructions inside them. When a run produced only proposals or failures, the summary is written by code, with no model call.
- **No Spring AI.** Tools are a small hand-written registry (`agents/application/Tools.java`) with Java validation of every argument. The structured-output call is a few lines against the Ollama API already used in Phase 5, which was simpler than adding a framework.
- **Dates are resolved in code** (`DateHints`): "tomorrow", "Wednesday", "15 January", "4pm", "for an hour" and similar become exact values given to the planner. Without this the model got "tomorrow" and weekdays wrong by a day and put "15 January" in the past.
- **Approvals execute the stored, validated arguments**, never a new model call. An atomic claim (`PENDING → EXECUTING`) means a double click or two tabs can't run a change twice. Approvals expire after 7 days.
- **Runs don't resume.** A run finishes with status `WAITING_APPROVAL`, and each approval is executed on its own. That needs no saved model state, and nothing waits on a thread.
- **Steps are addressed by `(run_id, ordinal)`**, not a separate step id.
- **Agents use only the local model.** `LocalModel` has no cloud path, because a plan's arguments can contain personal details.
- **Agents can be switched off** (tighten only). The Orchestrator can't be switched off. Predictive and Wellness went live in Phase 7 and Notification in Phase 9. Notification's tools: `notifications.list` and `automations.list` (READ); `notifications.remind`, `automations.dailyBriefing` and `automations.billReminders` (WRITE, so each needs the user's approval; automations it creates are marked as set up by an agent and can be paused or deleted like any other). It never sends anything outside NOVA.
- **Limits:** 6 runs a minute per user, requests up to 1,000 characters, at most 50 pending approvals.
- **Guarding against invented details:** a task's due date or priority is dropped unless the request mentions a date or words such as "urgent". An event proposed from a request with no date or time carries a warning that the time was guessed.
- **The model must plan at least one step.** An optional empty list became a shortcut: clear requests got no plan. The schema now needs one step or an explicit `"none"` with a reason.
