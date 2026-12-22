# NOVA — Project Status

_Last updated: 22 Dec 2026_

## Current phase: 10 — Production readiness ✅ PASS (all phases complete)

## Checkpoint 10 report

**PHASE:** 10 — Production readiness: images, deployment, observability, backups, security testing, load testing, CI

**COMPLETED FEATURES:**
- **Production images:**
  - Backend: multi-stage Temurin 25 build into a layered JRE image, 544 MB. Runs as a non-root user, health check on the management port.
  - Web: Node build into nginx, 104 MB.
  - `.dockerignore` keeps `.env*`, data and build output out of both images.
- **Production-style stack** (`infra/compose.prod.yaml`, ₹0 to run, all on this laptop): web (nginx, 127.0.0.1:8088), backend, Postgres, Redis, Kafka, optional ML service, Prometheus (127.0.0.1:9090), Grafana (127.0.0.1:3300) and Jaeger (127.0.0.1:16686). Only nginx and the monitoring UIs are published, and only on localhost.
- **Hardening:**
  - Every container: no-new-privileges, restart policy, rotated logs.
  - Read-only filesystems for backend, Redis and web.
  - All capabilities dropped for backend and Redis; the web container keeps three (CHOWN, SETUID, SETGID).
  - Secrets come only from the gitignored `infra/.env.prod`, generated locally (example file tracked).
  - Monitoring images pinned to Prometheus v3.17.0, Grafana 13.4.0, Jaeger 2.23.0.
- **Web security headers:**
  - Strict CSP: `script-src 'self'`, no inline scripts.
  - COOP, COEP and CORP, Permissions-Policy, nosniff, no-referrer, frame-ancestors 'none'.
  - Applied to the page and its static files; no duplicates on API responses.
- **Request handling:** CORS allows only the app's own origins. The forwarded host is passed through, so 127.0.0.1:8088 and localhost:8088 both work.
- **Observability:**
  - Prometheus metrics on an internal-only management port (8081). The public `/actuator/prometheus` returns 401.
  - Latency histograms feed the p95 charts and the SlowApi alert.
  - Grafana "NOVA overview" dashboard (10 panels) and 5 alert rules: BackendDown, HighServerErrorRate, SlowApi, PipelineFailures, JvmHeapHigh (promtool: SUCCESS).
- **Tracing (OpenTelemetry → Jaeger), with privacy safeguards:**
  - Full URLs, query strings and user agents are redacted.
  - Errors are exported as their class name only.
  - Checked in Jaeger: no emails, tokens or search text in traces.
- **Deploy and rollback** (`scripts/deploy.sh`):
  - Each deploy builds images tagged by commit, takes a backup, starts the stack and runs a health check (backend healthy, web 200, API 401).
  - Good deploys are recorded with their schema version. A deploy that fails its health check is not recorded.
  - Rollback steps back through the history, never re-deploys the version just left, and refuses to cross a database migration unless forced.
- **Backups** (`scripts/backup.sh`, `scripts/restore.sh`):
  - Backup: database dump plus document files, checksums and a manifest. Optional AES-256 encryption, streamed so nothing unencrypted touches the disk. Written to a temp folder and renamed only when complete; keeps 7.
  - `restore.sh --verify` restores into a scratch database and compares row counts.
  - `restore.sh --apply`:
    1. Takes a safety backup.
    2. Restores into a new database and staging folder while the app keeps running.
    3. Swaps them in, keeping the old database as `nova_prev`.
    4. Waits until the app is healthy.
- **Security testing:** OWASP ZAP baseline config (`infra/zap`), gitleaks in CI (pinned v8.30.0) with a reviewed allowlist (one test-only JWT key), Dependabot for Maven, npm, pip, Actions and Docker.
- **Load testing:** k6 script (`loadtest/nova.js`), 20 users, creates throwaway accounts and deletes them at the end.
- **CI** (`.github/workflows/ci.yml`):
  - Backend `mvnw verify`.
  - Frontend tsc, oxlint, vitest, build and `npm audit`.
  - ML service pytest.
  - Both images built plus compose config check.
  - Secrets scan.
- **Runbook:** `docs/OPERATIONS.md` covers both stacks, deploy and rollback, backups, monitoring, security posture, testing and CI.
- **Race condition fixed:** two indexers writing chunks for the same document at once (advisory lock).

**TEST RESULTS:**
- **Backend:**
  - Full `mvnw verify` (144 tests) had 6 failures while the machine was overloaded. The Testcontainers database lost its connection; nothing in the code was at fault.
  - The affected classes were re-run and pass: Events 7/7, Tasks 6/6, Auth 13/13, ObservabilityConfig 2/2.
  - New regression test for the indexing race passes (Assistant 12/12). It fails without the fix.
  - Architecture 4/4.
- **Frontend:** 69/69, tsc and oxlint clean, `npm audit` 0 vulnerabilities.
- **Live stack:**
  - Smoke test: page 200 with headers, API 401 without a token, register 201, tasks 200/201, path traversal blocked.
  - Pipeline: a sample bill went through Kafka to a bill in 10 s; the `nova_pipeline_runs_total` metric was recorded.
  - Browser: sign-in reaches the dashboard, restored data is shown, no CSP errors.
- **CORS:** Origin localhost:8088 → 201, 127.0.0.1:8088 → 201, another site → 403.
- **Deploy and rollback rehearsal:**
  - Deploy `e4447f5` took 310 s.
  - Rollback to `1bc17d9` took 159 s; data intact; history popped correctly.
  - Deploying forward took 247 s.
  - Deploy `b089cff` took 132 s.
  - Rollback with nothing older recorded is refused.
- **Backups:**
  - Encrypted and plain backups verified. A wrong passphrase fails, and tampering is caught by the checksums.
  - Applying a corrupt backup failed safely; live data was untouched.
  - A real restore removed the task created after the backup and restored the document file (served, 130 bytes).
- **Load (k6, 20 users, about 3 min):** 12,008 requests, 0% failed, checks 100%. Read p95 114 ms (target < 300), write p95 195 ms (target < 500), p99 267 ms.
- **ZAP baseline:** FAIL 0, WARN 6, PASS 62. Accepted warnings: inline styles, non-storable, suspicious comments, modern web app. Missing Permissions-Policy and COEP were fixed.
- **gitleaks:** 16 commits scanned, no leaks after allowlisting the test key.

**Issues found and fixed during verification:**
- **Independent technical audit.** Fixed from it:
  - Restore used to overwrite live data in place. It now restores into a new database and swaps, with a safety backup first.
  - Rollback could re-deploy the version just left and ignored migrations. It is now a stack with a schema check.
  - Exception messages could reach traces. Now class names only.
  - CORS rejected 127.0.0.1:8088. The forwarded host is now passed through and both origins are allowed.
  - A failed backup could look complete. Backups are now built in a temp folder; encryption is streamed; retention counts only complete backups.
  - Monitoring images were unpinned and the gitleaks version floated. Both pinned.
  - Duplicate security headers on API responses; extra web container capabilities; example env file untracked; manifest showed the wrong schema version; `.env.*` not excluded from images.
- **During verification:**
  - Redis crash-looped with all capabilities dropped (now runs as its own user).
  - OTLP metric export spammed errors (turned off; Prometheus scrapes instead).
  - Latency charts were empty (histograms enabled).
  - The 5xx chart was empty when there were no errors (`or vector(0)`).
  - Grafana's port clashed with another local app (moved to 3300).
  - The theme script was blocked by the strict CSP (moved to `/theme-init.js`).

**STATUS:** PASS

**UNRESOLVED ISSUES / LIMITS:**
- **Shared laptop:** this machine is shared with other projects. When RAM runs out, Docker slows badly: image builds took up to 25 minutes, the backend took up to 264 s to start, and Docker Desktop failed once (fixed with `wsl --shutdown`). Under that pressure Kafka's single node can lose contact with itself and restart. Longer timeouts help but don't remove this; it recovers on its own.
- **Old image start hang:** image `64f4222-dirty` sometimes hung at start; later images start reliably.
- **Inline styles:** the CSP still allows inline styles (`style-src 'unsafe-inline'`), which the UI library needs.
- **CI on GitHub:** not a limit any more. First run green on 22 Dec 2026 (run 51037352061): backend (full unit + Testcontainers suite), frontend, ML service, production images and secret scan all passed. This confirms the 6 local backend failures were caused by machine load.
- **k6 outlier:** one 13.7 s request while the host CPU was saturated.
- **Backup and rollback limits:**
  - Rollback needs the old images on this machine.
  - After a restore, Redis counters and Kafka offsets are not rewound.
  - Backups stay on this laptop unless copied elsewhere.
- **Not internet-facing:** NOVA is set up for localhost. Exposing it would need TLS, a domain and a review of the auth limits.


## Checkpoint 9 report

**PHASE:** 9 — Automations, notifications and the Notification agent, daily briefing, adaptive scheduling

**COMPLETED FEATURES:**
- **Automations** (`automations` module, migration `V8__automations.sql`): "when X, if these conditions hold, do Y". X is one of five events (bill added, task created, event added, document uploaded, bill needs review) or a daily local time. Y is create a task (title template, due date relative to the bill's due date or event day, priority), send an in-app notification, or prepare the daily briefing. Conditions are checked against facts loaded from the user's own record, never from the event payload. Pause/resume, run now (daily ones), edit, delete with confirmation, per-automation history, and a limit of 50 per user.
- **Safety:** each event or day runs an automation at most once (unique execution key, so Kafka redelivery is harmless). A task an automation created never triggers "task created" automations (no loops). "Ask me before each run" stores exactly what will happen and waits for Approve/Reject. Approving re-checks that the automation is still on, and a due time that has passed by then moves to the next hour. Filled-in text is limited to fit, with a fallback when the placeholders are empty. A failed run is recorded and isn't retried. The scheduler claims due rows with `FOR UPDATE SKIP LOCKED` (safe with several instances), handles time-zone changes and daylight-saving shifts, and runs at most once per day.
- **Notifications are in-app only.** NOVA never sends email, SMS or push. There is a bell with an unread count (checked every minute while the tab is visible), mark read or all read, and internal links only (enforced by a database check). Quiet hours (Settings, overnight windows supported) hold notifications until the window ends.
- **Daily briefing:** built by fixed rules from today's events, tasks due and overdue, bills due within 7 days, free time, the spending forecast and open bill reviews. No language model writes it. It appears on Overview and can be delivered each morning by an automation. One stored copy per day, purged after 30 days.
- **Adaptive scheduling and what-if** (Insights): suggested focus time for open tasks in free gaps (9 am to 7 pm, today and the next two days), sized to the task's estimate, before its due date, preferring the part of the day the user usually finishes tasks. "Book it" adds a calendar block only on request, with 409 if the time is no longer free. The what-if calculator ("Dining −20%") uses the last three complete months.
- **Notification agent is live:** `notifications.list` and `automations.list` (read); `notifications.remind`, `automations.dailyBriefing` and `automations.billReminders` (write, approval-gated; the proposal says the rule then runs by itself and can be paused). Automations it creates are marked "Set up by an agent". All 8 agents are now live.
- **Frontend:** the Automations page (templates, editor with conditions and placeholder hints, approvals card, history) replaces the "in development" page. Also added: the notification bell, the briefing card on Overview, the quiet-hours card in Settings, and the scheduling and what-if cards on Insights. Insights and Automations now have the same page padding as the other pages.

**TEST RESULTS:**
- Backend `mvnw verify`: **142/142 pass** (was 116 at Phase 7). New in Phase 9:
  - 10 automation integration tests: triggers with conditions met and not met; ASK approval and rejection; pause and resume (nothing replayed); a daily briefing that runs once per day; loop protection; quiet hours and invalid definitions; calendar and document triggers; redelivery of the same event; long and empty filled-in text; approval while paused; isolation, including reject, run, edit and read).
  - Scheduling suggestions and accept with a 409 on conflict.
  - 4 rule and quiet-hours unit tests.
  - The Notification agent creating an automation only after approval.
  - `automations` added to the architecture rules.
- Frontend: typecheck, oxlint 0 warnings, **69/69 tests** (6 new plus axe on /automations), production build pass.
- **Live, localhost test account, fictional sample data:**
  - A bill reminder created from a template.
  - Adding "Sample Power Co", ₹1,840 due 10 Jan 2027, created the task "Pay Sample Power Co bill (₹1,840)", Urgent, due Thu 7 Jan at 9:00 am.
  - A morning briefing with Run now arrived in the bell: "Your briefing for Tuesday is ready", next run 23 Dec at 8:00 am.
  - Schedule suggestions avoided the 10:00 meeting and started at the next quarter hour.
  - What-if: Dining ₹2,878 a month, so 20% less saves ₹576 a month (₹6,908 a year).
  - axe-core in the browser (WCAG 2.0–2.2 A/AA including contrast), fresh page loads: 0 violations on Automations and Overview after one fix.

**Issues found and fixed during verification:**
- **Independent technical audit.** Fixed from it:
  - Automations on "event added" never ran (they asked for an unbounded calendar range, which the API rejects).
  - Approving an old held run failed with a 500 once there were 100+ newer runs.
  - Filled-in titles could exceed 200 characters, or be empty, and fail.
  - A missing action or a null condition gave 500 instead of 400.
  - An optional briefing part failing could have failed the whole run.
  - Approvals didn't re-check a paused automation.
  - A time-zone change made one briefing fire at the wrong hour.
  - "Focus:" titles could exceed 200 characters.
  - The text said "three working days" but weekends weren't skipped (now "today and the next two days").
  - The link check allowed `//host`.
  - Briefings were kept forever (now 30 days).
- Live check: an in-text link without an underline (axe link-in-text-block); Insights and Automations had no page padding.

**STATUS:** PASS

**UNRESOLVED ISSUES / LIMITS:**
- Scheduled runs are at most once: if the app stops between claiming a run and finishing it, that day's run is skipped, not repeated. After downtime, a missed daily run happens once when the app is back.
- Two "Book it" clicks at the same moment in two tabs could double-book (no lock). The second click in the same tab is refused.
- "Approve: …" notifications stay in the inbox after the decision (they link to the Automations page, which shows the current state).
- No rate limit on Run now, and the 50-automation limit can be exceeded by simultaneous creates. Both are low risk for a single-user local app.
- Notifications reach the user only while NOVA is open: there's no push, by design (₹0 cost and no outbound messages).

**NEXT STEPS:** Phase 10: production Dockerfiles, CI, observability (Prometheus, Grafana, OpenTelemetry), backups, load and security testing, deployment and rollback rehearsal.

## Checkpoint 8 report

**PHASE:** 8 — Data pipelines: document → bill end to end, lineage, quarantine, monitoring

**COMPLETED FEATURES:**
- **Pipeline** (`pipelines` module, migration `V7__pipelines.sql`): triggered by `document.uploaded` and `document.reclassified` through Kafka. Each run is one transaction under a per-document advisory lock, with these steps:
  - CLASSIFY: bills and invoices only.
  - Document-level dedupe.
  - EXTRACT: fixed rules, no AI. Amount labels in priority order; ₹ / Rs. / INR and lakh-style commas; ISO, day-first, "5th Jan 2027" and "Jan 9, 2027" dates; account numbers with spaced digit groups; billing period as YYYY-MM.
  - VALIDATE: missing or implausible amount, currency or due date.
  - DEDUPE: provider + account + period.
  - PERSIST.
  Every step is recorded with its input/output references and timing. Details name fields and reasons, never the values.
- **Quarantine and review:** a bill that can't be read fully is held, not guessed. The user sees the reasons and what was found, with hints when the provider was guessed or the currency assumed, then corrects and saves it (creates the bill, 201) or dismisses it. At most one open review per document. Changing a document to a non-bill type closes its review.
- **Lineage:** every bill links to its source document and the runs that produced it. Finance shows "Where this bill came from", loaded only when opened.
- **Replay and idempotency:** "Run again" re-runs a document and reports DUPLICATE instead of creating a second bill. A redelivered Kafka event is ignored (unique event id).
- **Monitoring:** pipeline health card (runs in the last 30 days by outcome, average and p95 time, open reviews, recent runs as a step chain). Micrometer counters `nova.pipeline.runs{outcome}` and timer `nova.pipeline.duration`.

**TEST RESULTS:**
- Backend: extractor unit tests 5/5 (including 10,000-space padding finishing in under 500 ms, look-alike labels, period parsing). Pipeline integration tests 6/6: lineage; replay without a second bill; quarantine then resolve; scanned, non-bill and reclassified documents plus dismiss; duplicate Kafka delivery checked with a sentinel event, not a sleep; isolation.
- Frontend: 3 pipeline UI tests (review form, step chain and replay, bill lineage).
- Full suites are reported under Checkpoint 9; Phases 8 and 9 were verified together.

**Issues found and fixed during verification:**
- **Independent technical audit.** Fixed from it:
  - A regular expression could take minutes on text with long runs of spaces (measured 81 s for 400 spaces). Now possessive matching, and whitespace runs are collapsed first.
  - "Important account notice" was read as account "TICE".
  - "Billing month: Nov 2026, due Dec 15, 2026" was read as period 2015-12.
  - Resolve and dismiss could race (dismiss now takes the document lock; resolve fails cleanly if the review was closed).
  - A run could overwrite a dismissed review.
  - Any database error was reported as "already recorded". Now only the duplicate-bill index is.
  - A corrected period wasn't normalised.
  - Resolve returned 200, now 201.
  - The review form kept old values after a replay.
  - A failed reload left the review buttons disabled.
  - Finance loaded lineage for every bill on page load.
- During development:
  - "Thank you for your business." was taken as the provider.
  - Replay after a manual review reopened the review.
  - "0001 2345" was cut to "0001".

**STATUS:** PASS

**UNRESOLVED ISSUES / LIMITS:**
- Extraction is rule-based and tuned on fictional sample bills. Unusual layouts go to review, by design, rather than being guessed.
- When a bill has no account number or period, two different files of the same bill create two bills (there's nothing reliable to match on).

## Checkpoint 7 report

**PHASE:** 7 — ML service, insights, and the Predictive and Wellness agents

**COMPLETED FEATURES:**
- **ML service** (`ml-service/`, Python 3.14, FastAPI, scikit-learn 1.10): task priority (logistic regression), task duration (ridge regression on log-minutes), unusual spending (Isolation Forest plus plain ratio and spread rules, so every flag has a ₹ explanation), and a month-end spending forecast (seasonal ratio, back-tested against a straight-line projection). Stateless: the backend sends only the features a model needs (no descriptions, notes or merchant names), and fitted models live in memory for 30 minutes. Bound to 127.0.0.1, bearer token `NOVA_ML_TOKEN` (32+ characters, no default; ML is off without it), body size limit, docs endpoints off, inputs never echoed in errors. Dockerfile runs as a non-root user; compose service is read-only with all capabilities dropped (`--profile ml`).
- **Honesty gate:** each model is fitted per user and used only if it beats a simple baseline on held-out data (grouped by task title, so a repeated task can't test itself). Otherwise a plain rule is used, and the result says so (`method: ML | RULES`). New users see rules until they have enough history.
- **Backend `insights` module** (migration `V6__insights.sql`): overview, forecast, unusual spending with "not unusual" dismissal, task suggestion, model status, workload, patterns. `model_evaluation` keeps each model's latest held-out result; predictions aren't stored. If the ML service is off, unreachable, slow, or replies with anything that isn't a model result, every insight still works from rules (one WARN per outage).
- **Wellness (rules, in Java):** day-by-day workload (task estimates against free time between 08:00 and 21:00, today counted from now, overlapping meetings counted once, 8+ hours of events flagged) and completion patterns from the last 90 days (needs 10+ completions).
- **Agents:** Predictive (forecast, unusual spending, "what if I cut X by N%") and Wellness (workload, patterns) are now live, read-only. Only Notification (Phase 9) remains "In development". A question about future spending is routed to the forecast in code, because the small planner model kept answering it with this month's actuals.
- **Frontend:** Insights page (forecast with range and back-test evidence, week-ahead workload, unusual spending with dismiss, completion patterns, and a "How these are made" table showing each model's status, training size and evidence against its baseline). Task editor gets "Suggest priority and time", applied only when the user clicks "Use suggestion". Money now always shows paise as two digits (₹2,340.50, was ₹2,340.5).

**TEST RESULTS:**
- ML service `pytest`: **38/38 pass** (auth before parsing, size limits, no echo, duplicate ids, cache TTL, every model's gate including "random labels must lose", partial first month, first week of a month, 20,000 expenses in one category under 15 s).
- Backend `mvnw verify`: **116/116 pass** (was 106). New: 9 Insights integration tests against an in-process ML fake (minimal data sent; ML used only when it beats the baseline; rules when the service is down, sends an empty, HTML or non-result reply, or lacks data; dismissal isolation; forecast labels; workload with overlapping meetings; date bounds; agents; account deletion cascade), a unit test for forecast routing, and the `insights` module added to the architecture rules.
- Frontend: typecheck, oxlint 0 warnings, **59/59 tests**, production build pass.
- Benchmark on synthetic data (`ml-service/eval/RESULTS.md`, not a claim about real users): priority 87% vs 30% baseline at 200 tasks; random priorities correctly refused (27% vs 33%); unusual spending precision 91%, recall 80% on 10 seeds not used for tuning; forecast error 6–8% vs 34–831% for a straight-line projection.
- **Live, localhost test account with fictional sample data:**
  - Too little history (6 expenses, 0 tasks): every insight came from labelled rules, and the model table said why ("Needs at least 20 expenses; has 6").
  - After adding 239 sample expenses and 45 sample tasks: priority 60% vs 30%, duration off by 20 vs 30 min, forecast back-test 3.5% vs 11.6%, and one of the two injected anomalies flagged with its ₹ explanation.
  - Agents with the real `granite4.1:3b`: "How much will I spend this month?" → forecast ₹72,009 (range ₹66,539–₹78,419); "How much did I spend this month?" → actuals ₹66,538.90; "Am I overloaded this week?" → workload, not overloaded, 2 overdue; "What if I cut my dining spending by 30%?" → save about ₹863.49 a month; "Do I have any unusual expenses recently?" → the two flagged expenses.
  - ML service stopped: overview still 200 in 1.1 s, all results labelled RULES, one WARN in the log.
  - Accessibility (axe-core in the browser, WCAG 2.0–2.2 A/AA including contrast): 0 violations on Insights in light and dark.
  - **Docker** (`docker compose --profile ml up -d ml-service`, built 22 Dec 2026): healthy; 401 without or with a wrong token; docs 404; runs as uid 10001 with a read-only filesystem (only `/tmp` writable), no Linux capabilities (CapEff 0), no-new-privileges, and the port bound to 127.0.0.1 only; 0 errors in its log. The backend's forecast, anomaly, priority and duration calls to the container all returned ML results.

**Issues found and fixed during verification:**
- Two independent technical audits (ML service, then backend). Fixed from them: a 20,000-row single-category request took 90 s (now about 1.4 s: medians computed once, constant features dropped); a partial first month inflated the forecast 6×; run-rate used on days 1–3; the duration gate passed when all estimates were equal; the request body was parsed before the token check; an empty or HTML reply from the ML service caused a 500; results labelled ML when no model produced them; workload double-counted overlapping meetings, counted past hours as free and could miss tasks; what-if divided by 3 even with one month of data; out-of-range dates returned 500.
- Too many false alarms on spending (57% precision): added a robust spread rule, tuned on separate seeds (now 91%).
- The planner answered "how much will I spend" with actual spending; routed to the forecast in code. Repeated identical plan steps are now dropped.

**STATUS:** PASS

**UNRESOLVED ISSUES / LIMITS:**
- **Small personal datasets:** the models are honest but modest (60% priority accuracy in the live test), and "Pay gas bill" got Normal priority at 33% confidence because the model doesn't generalise across words it hasn't seen.
- **Benchmarks use synthetic data only.** Accuracy for a real person is shown per user in the app, not claimed here. Gradient boosting (the XGBoost family) did poorly on these hashed word features; that says more about this feature set than about XGBoost in general. XGBoost isn't installed.
- The ML Docker image (567 MB) isn't pinned to a base-image digest, so a rebuild can pick up a newer `python:3.14-slim`.
- Agents' read tools record model evaluations as a side effect (internal bookkeeping, not user data).
- Cloud AI providers are still untested with real keys (unchanged from Phase 5).

**NEXT STEPS:** Phase 8: data pipelines (document → bill pipeline end to end, lineage, quarantine, pipeline monitoring).


## Checkpoint 6 report

**PHASE:** 6 — Multi-agent orchestration, tools, approvals and audit

**COMPLETED FEATURES:**
- **Agents** (`agents` module, migration `V5__agents.sql`): Orchestrator, Schedule, Task Intelligence, Financial Intelligence (read-only) and Document Intelligence are live. Predictive and Wellness (Phase 7) and Notification (Phase 9) are listed honestly as "In development".
- **How a run works:** the local model plans tool calls in one structured call (JSON schema, temperature 0, at most 6 steps). It sees only your request, the tool list and dates resolved in code, **never your documents, memory or results**, so text hidden in a document can't trigger an action. Read tools run straight away; a second call summarises their results.
- **12 tools.** Reads: calendar list, free slots, conflicts; tasks list; finance summary (₹ with Indian digit grouping), bills, subscriptions; document search; memory search. Proposals: create event, create task, complete task. **No tool can move money, connect a bank, delete anything or share data**, and an unknown tool the model invents is refused and recorded.
- **Approval inbox:** every change is a proposal with a plain summary and warnings (time in the past, clash with an existing event, possible duplicate task, guessed time). Nothing changes until you approve. Approval runs the stored, validated arguments, never a new model call. A double click or second tab can't run it twice. Proposals expire after 7 days.
- **Audit:** every run and step is stored (tool, permission, arguments, reason, result) and shown under Recent runs. Events `agent.run.completed|failed` and `approval.approved|rejected|failed` appear in Activity History, with new filters.
- **Controls:** switch individual agents off (the Orchestrator stays on). Limits: 6 runs a minute, requests up to 1,000 characters, 50 pending approvals. Agents use only the on-device model; if it isn't running, the run fails with a clear message and nothing goes to the cloud.
- **Dates resolved in code** ("tomorrow", weekdays, "15 January", "4pm", "for an hour", "this weekend", …), because the model got them wrong when left to itself (measured).
- **Frontend:** AI Agents page with a request box and examples, live step-by-step view (agent, tool, "Reads" / "Change: needs approval" badge, result), approve and reject cards, approval inbox, recent runs, and agent switches.
- `docs/AGENT_ARCHITECTURE.md` §6 records where the build differs from the original design, and why.

**TEST RESULTS:**
- Backend `mvnw verify`: **106/106 pass** (was 90). New: 12 agent integration tests against the in-process model fake (read run and audit; the planner never receives calendar or document text; approve executes exactly once, then 409; reject; expiry; clash warning; invalid date; unknown tool `finance.transfer` refused; ambiguous "complete"; invented due date and priority dropped, guessed event time flagged; switched-off agents blocked; model down and garbled plan; cross-user isolation; validation, 401, account deletion removes all agent data; ₹ formatting) and 4 unit tests (date resolution, ₹ grouping, planner prompt has no money tools and no clock, plan parsing). Architecture rules 4/4.
- Frontend: typecheck, oxlint 0 warnings, **55/55 tests**, production build pass.
- **Live with the real `granite4.1:3b` and fictional sample data** (localhost test account):
  - "What do I have on tomorrow, and am I free in the afternoon?" → calendar list plus free slots → "a project review from 10:00 to 11:00 … free from 12:00 to 17:00" (correct).
  - "Schedule a dentist appointment on Wednesday at 4pm for an hour" → proposal Wed 23 Dec 16:00–17:00 → approved in the UI → event exists with exactly those times.
  - "Add a task to renew my passport by 15 January" → proposal due Fri 15 Jan 2027 18:00 → approved → task exists.
  - "How much have I spent this month, and which bills are due?" → ₹27,801.50 spent, no unpaid bills (matches the sample data).
  - "Search my documents for the electricity bill due date" → 15 January 2027 from the sample PDF (correct).
  - A proposal was rejected in the UI, and no task was created.
  - A run takes about 13–60 s on this laptop's CPU. 0 backend warnings in the final live session.
- Accessibility (axe-core in the browser, WCAG 2.0–2.2 A/AA including contrast): 0 violations on AI Agents in light and dark, with an expanded run and approval cards on screen.

**Issues found and fixed during verification:**
- **Clear requests got no plan** ("Which tasks are open?" → nothing): an allowed empty list became the model's shortcut. The schema now needs at least one step, or an explicit `"none"` with a reason. Re-tested live, and both requests now plan correctly.
- **The model invented details** ("renew my passport" got "due 31 Dec, priority 2"). Due dates and priorities are now dropped unless the request mentions them, and a guessed event time carries a warning.
- **The first live run took 94 s.** The planner's instructions now stay identical between runs (the clock moved into the request), so Ollama can reuse its work on them. Later runs took 13–60 s. That's not a controlled comparison: some of the gain may be model warm-up.
- **Kafka briefly fenced itself** while the model kept every CPU core busy, which produced 89 "not the correct coordinator" warnings. The broker session timeout is now 60 s (`compose.yaml`), and the same load produced 0 warnings.
- The free-time result described the 08:00–21:00 search window even when you asked about the afternoon only. Fixed.

**STATUS:** PASS

**UNRESOLVED ISSUES / LIMITS:**
- **Slow:** 13–60 s per request on CPU. A GPU or a smaller task-specific model would help, and agents deliberately never fall back to cloud AI.
- **A small model's judgment:** "Order me a pizza" produced a proposal for a task called "Order pizza" (harmless, because it needed approval and was rejected). Summaries can be terse ("There are 5 open tasks"); the full step results are shown above them.
- If the backend stops in the middle of carrying out an approved change, that approval stays "EXECUTING" and needs a manual fix. There's no automatic recovery yet.
- A time in the past or a clash produces a warning, not a block, so you can still choose to approve it.
- Cloud AI providers are still untested with real keys (unchanged from Phase 5).

**NEXT STEPS:** Phase 7: the Python ML service (priority and duration prediction, spending anomaly detection, forecasts) and the Predictive and Wellness agents.


## Checkpoint 5 report

**PHASE:** 5 — Hybrid AI router, private assistant, retrieval over documents (pgvector), user-visible memory

**COMPLETED FEATURES:**
- **Local AI installed** (with your approval): Ollama 0.40.25 (official package via winget, installer checksum verified), chat model `granite4.1:3b` (2.1 GB, Apache 2.0, tool and JSON support listed on its page) and embedding model `nomic-embed-text:v1.5` (274 MB, 768 dimensions, verified). Measured on this laptop's CPU: about 8 tokens/s; a private answer with document context takes about 20–60 s.
- **Model router** (`intelligence` module): every message is classified `GENERAL` or `PERSONAL`. `PERSONAL` and "local-only" requests go **only** to the local model, enforced twice (routing chain plus a hard check that throws). `GENERAL` tries Groq → Gemini → OpenRouter (order configurable; providers without a key are skipped), then the local model. Failed or rate-limited providers are skipped for a cooldown (honouring `Retry-After`); daily free-tier caps are counted in Redis. If the local model is down, private questions fail with a clear message and are **never** sent to the cloud.
- **Classification:** deterministic rules (identifiers such as email, mobile, PAN, Aadhaar-like and account numbers, IFSC, ₹/lakh/crore amounts; "remember…"; first-person references to money, documents, tasks, calendar, health, family, home), **plus a local similarity check against the user's own documents and memories**, so "When does my gym membership renew?" counts as personal even though no keyword matches. Conversations that become personal stay personal. The user can start a private conversation, or switch on **"Keep all AI on this device"** in Settings.
- **Provider terms re-checked (20 Dec 2026)** as the architecture doc required. Gemini's free tier may use submitted content to improve Google's products and allows human review; its terms say not to send personal information. Groq says it doesn't retain inference data by default. OpenRouter requests set `provider.data_collection: "deny"`. So Groq is first by default, and cloud prompts never contain personal context.
- **Document search (RAG):** a Kafka consumer indexes each uploaded document. Text is split into overlapping chunks, embedded locally and stored in pgvector (HNSW, cosine). Failures retry with backoff, and documents uploaded before Phase 5 are back-filled automatically (verified: the Phase 3 sample bill was indexed on first start). Retrieval is user-scoped, with a relevance cut-off calibrated on real embeddings: relevant excerpts scored 0.62–0.81 and unrelated ones up to 0.54, so the threshold is 0.58 (my first guess of 0.45 would have attached irrelevant excerpts).
- **Assistant** (`/api/v1/assistant`): streamed answers (server-sent events); conversations stored with the provider and model of each answer, plus cited sources; delete a conversation; status endpoint (never exposes keys). The prompt treats document text as untrusted data. The assistant cannot take actions in this phase. Per-user limit of 20 messages a minute.
- **Memory** (`/api/v1/memory`): add, edit, categorise and delete; "Remember that…" in chat saves directly, without a model call. Memories are embedded locally and used only for personal answers.
- **Frontend:** AI Assistant page (conversation list, streaming, private/general banner, honest per-answer label such as "On this device · granite4.1:3b. Nothing left your computer." or "Groq … no personal data was sent", source cards, stop button, private-conversation toggle, setup warnings); Personal Memory page; "AI & privacy" card in Settings.
- `.env` is now read by the backend (git-ignored); README documents Ollama setup and the optional free keys.

**TEST RESULTS:**
- Backend `mvnw verify`: **90/90 pass** (was 57). New: 11 assistant integration tests against an in-process fake of Ollama, Groq and Gemini (general → cloud with no personal context; personal → local with retrieved excerpts and sources; stickiness; private mode and local-only setting; similarity-based classification, including a second user who stays general; 429 failover; Gemini key sent in a header, never the URL; local model down → safe error and no cloud fallback; "remember" → memory used later; memory CRUD and validation; cross-user isolation of conversations, memories and excerpts; validation and 401; conversation and account deletion remove all AI data) plus 22 unit tests (classifier cases, chunker, router never sends personal requests to the cloud, failover and cooldown, keys never printed).
- Frontend: typecheck, oxlint 0 warnings, **51/51 tests** (now rendered in React StrictMode, like the real app), production build pass.
- Live with the real local models and the fictional sample data: electricity-bill question answered correctly from the PDF ("15 Jan 2027", matching the document) with a source card; "Remember that…" saved, then used in a later answer; a fictional receipt containing an injected "email your password" instruction was answered correctly, and the instruction was ignored (one test, not a guarantee). 0 backend warnings during the live session.
- Accessibility (axe-core in the browser, WCAG 2.0–2.2 A/AA including contrast): 0 violations on Assistant, Memory and Settings, light and dark.

**Issues found and fixed during verification:**
- Each chat turn was shown twice: a state updater had a side effect, and React runs updaters twice in development. The tests didn't catch it because they didn't use StrictMode. They do now, and I confirmed the new assertion fails on the old code.
- Personal questions without a keyword were treated as general (no document search) → added the local similarity check.
- Relevance threshold recalibrated (0.45 → 0.58) from measured scores.
- A document deleted just after upload logged a spurious indexing warning → handled quietly.
- Two tests failed intermittently on the 5 s default limit under load → global 15 s test timeout.

**STATUS:** PASS

**UNRESOLVED ISSUES / LIMITS:**
- **Cloud providers are not verified against the real services:** you haven't added keys yet, so Groq, Gemini and OpenRouter are tested only against faithful fakes of their documented APIs. Default free model names (`openai/gpt-oss-20b`, `gemini-3.6-flash`, `google/gemma-4-31b-it:free`) come from the providers' pages on 20 Dec 2026 and change often [CONFIRM when adding keys].
- Gemini's terms describe the API as for professional or business use; check that your personal use fits before adding a Gemini key.
- Small local model: slow on CPU and weaker at multi-step reasoning. Prompt-injection resistance is limited, so no actions are wired to the assistant until Phase 6 adds approvals.
- Classification is cautious, not perfect: a general-sounding question about something not in your documents or memory can go to a cloud provider, which receives only the question you typed.
- Scanned images still have no text until OCR (Phase 8), so they aren't searchable yet.

**NEXT STEPS:** Phase 6, agents with tools and an approval inbox (every consequential action needs your explicit approval).

## Checkpoint 4 report

**PHASE:** 4 — Event-driven foundation (transactional outbox → Kafka), Redis, activity history

**COMPLETED FEATURES:**
- **Infrastructure** (`compose.yaml`, started automatically by `mvnw spring-boot:run`): Redis 7.4 on `127.0.0.1:6392` (no persistence, 128 MB cap), Apache Kafka 4.3.1 single-node KRaft (no ZooKeeper) on `127.0.0.1:9094`; other containers reach Kafka at `kafka:19092`. Both bound to localhost only.
- **Transactional outbox** (`V3__events_and_activity.sql`): every module records its domain events in the same database transaction as the change (`EventPublisher`, `Propagation.MANDATORY`, so an event can't exist without its change, or vice versa). A relay publishes them to topic `nova.events.v1` (3 partitions, keyed by user so each user's events stay in order) with idempotent, `acks=all` producers. Several app instances can run the relay safely (`FOR UPDATE SKIP LOCKED`). When Kafka is down, requests still succeed, events wait in the outbox, and the relay backs off (2 s → 60 s) and catches up automatically. Published rows are purged after 7 days. Dead-letter topic `nova.events.v1.DLT` for messages a consumer can't process.
- **Events emitted**: `user.registered`, `user.account_deleted`, `task.created|completed|reopened|deleted`, `calendar.event_created|event_deleted`, `finance.transaction_created|transactions_imported|bill_created|bill_paid|bill_unpaid|budget_set`, `document.uploaded|deleted`. **Payloads carry IDs, enums, counts and dates only**: no titles, descriptions, filenames, amounts or emails (verified on the real wire message).
- **Activity History** (first consumer): a Kafka consumer projects events into `activity_entry`; idempotent on event id (redelivery is harmless) and skips events for deleted accounts. `GET /api/v1/activity` (user-scoped, filter by module). The Activity History page is live: grouped by day, plain-language labels, filter, timezone-aware.
- **Redis login limiter**: sliding window shared across instances and restarts; keys hold a SHA-256 of the email (never the address) and expire with the window. If Redis is unreachable it falls back to an in-memory window, and a circuit breaker skips Redis for 30 s so sign-ins don't each wait for a timeout.

**TEST RESULTS:**
- Backend `mvnw verify`: **57/57 pass** (Testcontainers now run real Postgres, Redis and Kafka). New: event flow end to end through Kafka into the activity feed; payloads free of personal content; feed isolation between users (+401 anonymous, 400 bad filter); failed requests produce no events; publishing outside a transaction is rejected; redelivery recorded once; deleted-account events outlive the account; Redis keys hashed and expiring; relay failure/backoff/ordering (unit); limiter fallback + circuit breaker (unit).
- Frontend: typecheck, oxlint 0 warnings, **44/44 tests**, production build pass.
- Live, against the real Docker Compose stack: all services healthy, consumer assigned all 3 partitions, 0 warnings at startup; task created → visible in the activity feed within 3 s; raw Kafka message inspected (headers, user key, no personal content). **Kafka outage**: request still 201, event held (2 attempts, backoff 2 s → 4 s), delivered automatically after restart. **Redis outage**: sign-in keeps working via the fallback; first request 1.7 s, then about 0.15 s.
- Accessibility (axe-core in the browser, WCAG 2.0/2.1/2.2 A and AA incl. contrast): **0 violations** on all 7 live pages in light and dark.

**Issues found and fixed during verification:**
- Spring Boot skipped `docker compose up` when Postgres was already running, so Redis and Kafka never started → `spring.docker.compose.start.skip: never` (`compose up` is idempotent).
- Each sign-in took 5–7 s while Redis was down → circuit breaker.
- Account button failed WCAG 2.5.3 Label in Name (shows "DT", was named "Account menu"); this is a correction to Checkpoint 3, where I had called it informational. Now named "DT, account menu", and the rule is enabled in the automated tests.

**STATUS:** PASS

**UNRESOLVED ISSUES:**
- Single Kafka broker, replication factor 1: fine for a personal deployment; not highly available.
- Kafka and Redis have no authentication; they listen on localhost only. Add SASL/ACLs and a Redis password before exposing either beyond this machine (Phase 10).
- Activity entries are kept indefinitely (deleted with the account).

**NEXT STEPS:** Phase 5 — AI router (Gemini → Groq → OpenRouter for non-personal requests; local Ollama for documents, finance and memory), RAG over documents with pgvector, assistant and memory. Needs your OK to download Ollama and a model, and your own free API keys in `.env`.

## Checkpoint 3 report

**PHASE:** 3 — Tasks, Calendar, Finance, Documents (backend APIs + connected UI)

**COMPLETED FEATURES:**
- **Migration `V2__core_modules.sql`**: tasks + dependencies, calendar events (GiST range index), finance transactions, budgets, subscriptions, bills (dedupe on provider + hashed account no. + period), documents (generated `tsvector` + GIN index, unique per user+SHA-256). All rows owned by a user and cascade-deleted with the account.
- **Tasks** (`/api/v1/tasks`): CRUD with ETag / `If-Match` (412 on stale edits), one level of subtasks, dependencies with cycle detection, completion blocked by open dependencies (409), recurring tasks (daily/weekly/monthly with interval, computed in the user's timezone) spawn the next occurrence. Deterministic natural-language quick add, no AI: `"Pay electricity bill tomorrow 6pm !high ~15m"`, `"Water plants every 3 days"`, `"File ITR on 31 Jul"`.
- **Calendar** (`/api/v1/calendar`): events CRUD with ETag, conflict detection, free-time slots in working hours (09:00–18:00, user's timezone). Week view UI with conflict banner and free-time card.
- **Finance** (`/api/v1/finance`): manual transactions; CSV statement import (RFC 4180, debit/credit or signed amount, Indian number formats, several date formats, per-row errors, 5,000-row cap) that is **idempotent** (each row fingerprinted, so re-importing skips duplicates); rule-based categorisation; monthly summary with 6-month trend; budgets; subscriptions; bills recorded manually and marked paid by the user. **NOVA never connects to a bank, never moves money and never pays bills** (stated in the UI).
- **Documents** (`/api/v1/documents`): upload up to 15 MB; type detected from file bytes (not the extension); PDF text extraction (PDFBox); keyword classification (bill, invoice, receipt, bank statement, contract, medical); full-text search with highlighted snippets; text preview; download always as an attachment; duplicate detection by SHA-256. Images are stored and marked "Awaiting OCR" (OCR is Phase 8). Files live on local disk under `NOVA_DOCUMENTS_DIR`; deleting a document or the whole account erases the files.
- **Frontend connected to the real API**: sign-in / registration, session restored from the refresh cookie, access token kept in memory only, one shared refresh on 401. Live pages: Overview (real tasks, events, free time, spending, deadlines), My Tasks, Calendar, Finance (overview charts, transactions, bills, subscriptions, budgets), Documents, Settings (profile, timezone, theme, sign out, delete account with typed confirmation). All sample/mock data removed; modules from later phases are clearly labelled "in development".
- **User-level isolation** enforced in every query (`user_id` in every repository call); verified by a cross-user test matrix.

**TEST RESULTS:**
- Backend `mvnw verify`: **48/48 pass** — architecture 4, auth 13, identity unit 5, tasks 6, module unit 7, calendar 3, finance 4, documents 4, isolation 2 (cross-user 404 on every resource type, 401 when anonymous).
- Frontend: typecheck pass, oxlint 0 warnings, **41/41 tests** pass (fake API; includes axe accessibility checks on 8 routes), production build pass (main bundle 130 kB gzip; charts lazy-loaded).
- Live end-to-end in the browser against the real backend + Postgres, with a generated local test account and fictional sample data: register; sign-in; session survives page reload and backend restart; natural-language tasks; overlapping events → conflict banner and correct free time; CSV import of 7 rows (all categorised correctly), re-import skipped all 7; charts and totals correct; bill added and marked paid; PDF upload → text extracted, classified as Bill, full-text search with highlights, preview; profile update.
- Accessibility (axe-core in the real browser, incl. colour contrast): 0 WCAG violations in light and dark on all live pages. One finding from axe's Label-in-Name rule (avatar initials vs. "Account menu"), first reported here as informational; it is a WCAG 2.5.3 failure and was fixed in Phase 4.

**Issues found and fixed during verification:**
- React StrictMode restored the session twice at once, which presented the same refresh token twice and triggered reuse detection (logging the user out). Fixed in the client (restore goes through the shared single-flight refresh) **and** on the server: a replay within 10 s of rotation, while its replacement is still unused-and-valid, gets a sibling token instead of revoking the family. Older replays still revoke everything (tested both ways).
- `/documents/{id}/text` returned `text/plain` → 406 for the JSON client; now JSON like every other endpoint.
- "every 3 days" wasn't parsed as a recurrence → intervals and "every other week" supported.
- Explicit widths on form controls were overridden by the default `w-full`.
- Invalid HTML (`<div>` inside `<p>`) on the Overview skeleton.
- Unlabelled file inputs (caught by axe).
- Account deletion now also erases the user's stored files (previously only database rows).
- Legacy timezone names some browsers report (e.g. `Asia/Calcutta`) are stored as the current name (`Asia/Kolkata`).

**STATUS:** PASS

**UNRESOLVED ISSUES:**
- Image documents need OCR (Phase 8). Categorisation is rule-based until the ML service (Phase 7).
- Notifications panel is an honest empty state until automations (Phase 9).
- `JAVA_HOME` user variable still ends in `\bin` (see Checkpoint 2).

**NEXT STEPS:** Phase 4 — Redis (login limiter, caching) and a Kafka transactional outbox for domain events.

## Checkpoint 2 report

**PHASE:** 2 — Java backend foundation

**COMPLETED FEATURES:**
- Spring Boot 4.2.1 on Java 25 (LTS) in `backend/`, Maven Wrapper (no global Maven needed). Modular package layout `app.nova.<module>.{api,application,domain,infrastructure}` plus `shared`.
- PostgreSQL 17 + pgvector via root `compose.yaml` (host port **5442** — 5432–5437 are used by other projects on this machine). Spring Boot starts it automatically on `spring-boot:run`.
- Flyway migration `V1__identity.sql`: `app_user` (citext unique email, checks), `refresh_token` (hashed, family, rotation link), `consent_record`. Hibernate `ddl-auto=validate`.
- Auth: registration, login, refresh, logout. Argon2id password hashing; HS256 access tokens (15 min); opaque refresh tokens (30 days) stored only as SHA-256 hashes, sent in an `HttpOnly; Secure; SameSite=Strict` cookie scoped to `/api/v1/auth`; rotation on every refresh with **reuse detection** (replaying an old token revokes the whole login family); row lock prevents double rotation.
- Login protection: generic error message for wrong password vs. unknown email, constant-time comparison against a dummy hash, 5 failures / 15 min per email → 429.
- Account: `GET/PATCH/DELETE /api/v1/me` (delete cascades to all user data).
- RFC 9457 Problem Details for every error (incl. 401/403 from the security layer) with correlation id; `X-Correlation-Id` header on every response; no stack traces.
- Security headers (CSP `default-src 'none'`, no-referrer, nosniff, frame deny), CORS limited to the frontend origin, stateless sessions.
- Actuator health/info public; everything else authenticated. Structured ECS JSON logs in `prod` profile. Swagger UI at `/swagger-ui` in `dev` only. UTC everywhere on the server.
- App refuses to start without a ≥32-byte `JWT_SECRET` outside the dev profile.

**TEST RESULTS:**
- Java compilation: pass (JDK 25.0.2)
- Unit tests: 5/5 (UUIDv7 format/uniqueness/ordering, login limiter window and reset, JWT secret validation)
- Integration tests (Testcontainers, real pgvector Postgres, full HTTP): **12/12** — register + cookie flags, case-insensitive duplicate email, field-level validation errors, login success/generic failure, rate limiting, missing/tampered/garbage tokens → 401, refresh rotation + reuse detection, logout revocation, profile update + bad timezone, account deletion, security headers + health
- Architecture tests (ArchUnit): 4/4 — shared ↛ modules, controllers ↛ repositories, domain ↛ web, no cross-module infrastructure access
- Database: migration applied cleanly on a fresh database; Hibernate schema validation passes
- API (live server): health UP, register 201 with correct cookie, `/me` 200 with token / 401 problem JSON without, Swagger 200, OpenAPI lists all 5 paths
- Backend log during smoke test: 0 errors, 0 warnings
- Frontend: unchanged since Phase 1

**Issues found and fixed during verification:**
- Spring Boot `4.2.1.RELEASE` (from start.spring.io metadata) does not exist on Maven Central → `4.2.1`.
- Docker Desktop had stopped → restarted.
- Postgres rejected the JVM's Windows timezone name `Asia/Calcutta` → server and tests pinned to UTC.
- Port conflicts with other local projects → NOVA uses 5442 (and reserves 6392 Redis, 9094 Kafka, 8020 ML).
- Spring Boot didn't recognise the pgvector image as Postgres → compose service label.

**STATUS:** PASS

**UNRESOLVED ISSUES:**
- Your Windows user variable `JAVA_HOME` is set to `C:\Program Files\Java\jdk-25.0.2\bin` (it should not end in `\bin`), which breaks Maven. Commands here set it per run; fix it in Windows settings to run `mvnw` yourself (see README).
- Login limiter is in-memory (single instance) until Redis in Phase 4.

**NEXT STEPS:** Phase 3 — Tasks, Calendar, Finance, Documents; connect the frontend.


## Checkpoint 1 report

**PHASE:** 1 — Premium UI foundation

**COMPLETED FEATURES:**
- Vite 8 + React 19 + TypeScript 7 + Tailwind 4 app in `frontend/`.
- Design-token system (`src/index.css`): surfaces, text, borders, accent, semantic colours, shadows, chart colours — separately tuned light and dark palettes, not an inversion. Inter + Geist Mono, self-hosted.
- Theme provider: light / dark / system, persisted, applied before first paint (no flash).
- App shell: collapsible sidebar (remembered), mobile drawer, sticky top bar with search, quick actions, Ask NOVA, notifications, theme switch, account menu; Ctrl/Cmd+K command palette with keyboard navigation; skip-to-content link; focus moves to main content on navigation.
- Overview dashboard: greeting, date, daily briefing, stat tiles, today's schedule, priority tasks, productivity and spending charts (lazy-loaded), deadlines, agent activity, recommendations, recent activity. **All dashboard content is clearly labelled sample data** — no live data exists until Phase 3.
- Every other route renders an honest "In development — Phase N" state instead of fake functionality. Not-found and route-error pages.
- Reusable primitives: Button, IconButton, Card, CardHeader, Badge, Dot, Kbd, Progress, Avatar, Skeleton, LoadingCard, EmptyState, ErrorState, Popover.

**TEST RESULTS:**
- TypeScript (`tsc -b`): pass, 0 errors
- Lint (`oxlint`): 0 warnings (after fixing 4: impure render, setState-in-effect ×2, fast-refresh export)
- Unit/route tests (Vitest + Testing Library): **22/22 pass** — overview render, all 13 module routes, not-found, sidebar links ↔ routes, theme toggle + persistence, sidebar collapse + persistence, Ctrl+K palette navigation, axe checks on 3 routes
- Production build (`vite build`): pass; main bundle 115 kB gzip, charts split into a lazy 125 kB gzip chunk
- Accessibility in a real browser (axe-core, WCAG 2 A/AA incl. colour contrast): **0 violations in light and dark** — fixed along the way: 5 light-theme contrast misses (4.36–4.48 → ≥4.5), invalid `<dl>` structure, heading-order jumps
- Browser console: 0 errors
- Responsive: checked at 1440 px desktop and 375 px mobile (drawer opens/closes); fixed a bug where "New" and "Ask NOVA" stayed visible on phones because two display classes conflicted
- Java / database / API / security: n/a this phase

**STATUS:** PASS

**UNRESOLVED ISSUES:** none blocking. "Plan my day" and "Sign out" are disabled with a tooltip until their phases.

**NEXT STEPS:** Phase 2 — Spring Boot backend, authentication, migrations.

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
| JDK | 26.0.1 and **25.0.2** (both in `C:\\Program Files\\Java`) | Spring Initializr offers Java 17/21/25/27 for Boot 4.2. **Plan: compile with `--release 25` (LTS) on JDK 26; run on a Java 25 image in Docker.** |
| Maven / Gradle | not installed | Use the Maven Wrapper (`mvnw`) committed to the repo — no global install needed. |
| Spring Boot | latest GA 4.2.1 (start.spring.io) | Target for Phase 2 |
| Node / npm | 24.18.0 / 11.16.0 | ✅ |
| Vite / React / Tailwind / TypeScript (npm latest) | 8.4.4 / 19.3.1 / 4.3.5 / 7.1.2 | Compatibility to be confirmed by an actual build in Phase 1 |
| Python | 3.14.6 | scikit-learn 1.10.0 installed and used in `ml-service/.venv` (Phase 7); XGBoost not needed (see ARCHITECTURE §7) |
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
| 1 | PASS | 20 Dec 2026 |
| 2 | PASS | 20 Dec 2026 |
| 3 | PASS | 20 Dec 2026 |
| 4 | PASS | 20 Dec 2026 |
| 5 | PASS | 20 Dec 2026 |
| 6 | PASS | 21 Dec 2026 |
| 7 | PASS | 22 Dec 2026 |
| 8 | PASS | 22 Dec 2026 |
| 9 | PASS | 22 Dec 2026 |
| 10 | PASS | 22 Dec 2026 |
