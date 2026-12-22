# NOVA operations runbook

NOVA runs as one Docker Compose stack on your own machine. Running cost: ₹0. Nothing is hosted anywhere else, and
personal data never leaves the machine. The one exception is general (non-personal) questions, which go to the free
cloud AI providers when you've set their keys.

## 1. The two stacks

| Stack | File | Use |
|---|---|---|
| Development | `compose.yaml` (repo root) | Postgres, Redis, Kafka for `mvnw spring-boot:run` + `npm run dev` |
| Production-style | `infra/compose.prod.yaml` | Everything in containers: web (nginx), backend, Postgres, Redis, Kafka, optional ML service, plus Prometheus, Grafana and Jaeger |

They use different project names (`nova` and `nova-prod`) and separate volumes, so they never share data.

### Published ports (production-style, all bound to 127.0.0.1)

| URL | What |
|---|---|
| http://localhost:8088 | NOVA (web app; `/api` is proxied to the backend) |
| http://localhost:3300 | Grafana: "NOVA overview" dashboard (user `admin`, password in `infra/.env.prod`) |
| http://localhost:9090 | Prometheus: metrics and alert rules (`/alerts`) |
| http://localhost:16686 | Jaeger: request traces |

Postgres, Redis, Kafka and the backend aren't published. The backend's metrics port (8081) is reachable only on the
internal Docker network.

## 2. First start

```bash
cp infra/.env.prod.example infra/.env.prod      # then fill in the three secrets (see the file for a generator)
scripts/deploy.sh
```

Local AI: the backend reaches Ollama on the host at `host.docker.internal:11434`. Start Ollama before NOVA.
Optional ML service: add `NOVA_ML_TOKEN` to `infra/.env.prod` and run
`docker compose -f infra/compose.prod.yaml --env-file infra/.env.prod --profile ml up -d`.

## 3. Deploy and roll back

`scripts/deploy.sh` does the following:
1. Builds `nova-backend:<commit>` and `nova-web:<commit>`.
2. Takes a backup (if the stack is running).
3. Starts the new version.
4. Waits until the backend is healthy, the web app serves `/healthz`, and the API answers (401 without a token).
5. Records `<version> <schema version>` in `infra/.deploy-history`.

The history file is a stack of good deploys. A deploy that fails its health check is never recorded.

`scripts/deploy.sh rollback` starts the previous good version, with no rebuild:
- It runs the same health check.
- It removes the newer entry from the history, so running it again goes one step further back. It never re-deploys
  the version you just left.
- After a failed deploy, it returns to the last good version.

**Migrations only move forward.** Rollback refuses when the target version was deployed against an older schema than
the database has now. In that case, restore the backup taken before the newer deploy:
`scripts/restore.sh backups/nova-<time> --apply`. `rollback --force` overrides the check; use it only when you know the
newer migration is backwards compatible.

Rollback needs the old images on this machine. Don't `docker image prune -a` the `nova-*` images you may want to
return to.

## 4. Backups

- `scripts/backup.sh` writes `backups/nova-<UTC time>/`, which contains:
  - `db.dump` (pg_dump, custom format);
  - `documents.tgz`;
  - `SHA256SUMS`;
  - `MANIFEST` (schema version, time, whether encrypted).
- Each backup is built in a hidden `.tmp-*` folder and renamed only when complete. A failed run never looks like a
  backup.
- The newest 7 complete backups are kept (`NOVA_BACKUP_KEEP`).
- Set `NOVA_BACKUP_PASSPHRASE` to encrypt both files (AES-256, PBKDF2) as they are written. Nothing unencrypted
  touches the disk. Without the passphrase an encrypted backup can't be restored.
- `backups/` is git-ignored. Backups contain personal data, so copy them only to storage you control.
- `scripts/restore.sh <dir> --verify`:
  1. checks the checksums;
  2. restores into a scratch database;
  3. compares row counts of the main tables with the live database;
  4. checks the documents archive is readable;
  5. drops the scratch database.
  Run it after making a backup you intend to rely on.
- `scripts/restore.sh <dir> --apply` asks you to type `RESTORE`, then:
  1. takes a safety backup of the current state;
  2. restores into a new database and unpacks documents into a staging folder while the app keeps running. If either
     fails, nothing live has changed;
  3. stops the app and swaps them in. The previous database is kept as `nova_prev` until the next `--apply`;
  4. starts the backend, waits until it's healthy, then starts the web app.
- After `--apply`, the in-memory Redis state (sign-in failure counters) and Kafka's already-delivered events are not
  rewound. Events created after the backup are not replayed, because consumers have already acknowledged them.

Scheduling (optional): Windows Task Scheduler, daily, running
`"C:\Program Files\Git\bin\bash.exe" -lc "cd /c/Users/<you>/ClaudeProjects/NOVA && scripts/backup.sh"`.

## 5. Monitoring

- **Metrics:** Spring Boot Actuator with Micrometer, scraped every 15 s. The Grafana dashboard shows:
  - requests by status;
  - p50/p95/p99 latency (AI answers excluded, because they depend on the local model);
  - the slowest routes;
  - pipeline outcomes;
  - JVM heap and threads;
  - the DB connection pool.
- **Alerts** (`infra/prometheus/alerts.yml`, visible in Prometheus; nothing is sent anywhere):
  - backend down;
  - more than 5% server errors;
  - p95 above 1 s;
  - failed pipeline runs;
  - heap above 90%.
- **Traces:** OpenTelemetry (OTLP over HTTP) to Jaeger, sampling 20% by default (`NOVA_TRACING_SAMPLING`).
  - Spans carry the route template.
  - Full URLs, query strings and user agents are redacted before export (`ObservabilityConfig`).
  - Errors are exported as their class name only. Exception messages can quote submitted values, so messages and
    stack traces are dropped.
  - Request bodies are never recorded.
- **Logs:** JSON (ECS format) on stdout, read with `docker compose -p nova-prod logs backend`. Rotated at 10 MB × 3 per
  container.

## 6. Security posture

- Every container drops privileges (`no-new-privileges`).
- Capabilities: all are dropped for backend, Redis and the ML service; the web container keeps only CHOWN, SETUID and
  SETGID (nginx's master drops its workers to the nginx user). Postgres, Kafka and the monitoring images keep their
  defaults.
- Images are pinned: Prometheus v3.17.0, Grafana 13.4.0, Jaeger 2.23.0, gitleaks v8.30.0. Dependabot proposes updates.
- Backend, web and Redis run with read-only root filesystems.
- Backend and ML service run as non-root users, with all Linux capabilities dropped.
- Secrets come only from `infra/.env.prod` (git-ignored). Nothing secret is in an image or in git. CI runs gitleaks on
  every push.
- nginx sends a strict Content-Security-Policy, `X-Frame-Options: DENY`, `nosniff`, `no-referrer`, a
  Permissions-Policy, and no server version.
- The API sets its own `default-src 'none'` CSP.
- `/actuator/prometheus` needs no sign-in only on the internal management port. On the public port it requires
  authentication like everything else.

## 7. Load and security testing

- **Load:** see `loadtest/nova.js`.
  - Runs 20 virtual users for 2 minutes against the everyday API.
  - Thresholds: under 1% errors, p95 reads under 300 ms, p95 writes under 500 ms.
  - Creates 20 throwaway accounts and deletes them (with their data) at the end.
- **Security:** OWASP ZAP baseline scan (passive) against http://localhost:8088.

```bash
docker run --rm -i --add-host=host.docker.internal:host-gateway -e BASE=http://host.docker.internal:8088 grafana/k6 run - < loadtest/nova.js
docker run --rm --add-host=host.docker.internal:host-gateway -v "$PWD/infra/zap:/zap/wrk" zaproxy/zap-stable zap-baseline.py -t http://host.docker.internal:8088 -c zap-rules.conf -r zap-report.html
```

Results from the Phase 10 runs are recorded in `PROJECT_STATUS.md` (Checkpoint 10).

## 8. CI

`.github/workflows/ci.yml` runs on every push and pull request to `main`, on free GitHub-hosted runners:
- backend `mvnw verify`, including Testcontainers integration tests;
- frontend typecheck, lint, tests, build and `npm audit`;
- ML service pytest;
- a production image build with compose validation;
- a gitleaks secret scan.

Nothing is deployed from CI. Dependabot opens weekly update pull requests; none merge on their own.
