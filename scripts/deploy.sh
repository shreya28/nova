#!/usr/bin/env bash
# Deploy the current commit to the local production-style stack, with a backup first and an automatic health check.
#   scripts/deploy.sh             build images tagged with the commit, back up, start, wait until healthy
#   scripts/deploy.sh rollback    go back to the previously deployed version
# Images are tagged nova-backend:<commit> / nova-web:<commit>; the last two versions are recorded in .deploy-history.
# Database migrations only move forward: rolling back the app across a migration needs the backup taken before the
# deploy (scripts/restore.sh <dir> --apply). The script says so when that is the case.
set -euo pipefail
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/.."
COMPOSE=(docker compose -f infra/compose.prod.yaml --env-file infra/.env.prod)
HISTORY=infra/.deploy-history

wait_healthy() {
  for _ in $(seq 1 60); do
    state=$(docker inspect -f '{{.State.Health.Status}}' "$("${COMPOSE[@]}" ps -q backend)" 2>/dev/null || echo starting)
    web=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:8088/healthz || true)
    api=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:8088/api/v1/tasks || true)
    if [ "$state" = healthy ] && [ "$web" = 200 ] && [ "$api" = 401 ]; then echo "healthy"; return 0; fi
    sleep 5
  done
  echo "not healthy after 5 minutes (backend=$state web=$web api=$api)" >&2; return 1
}

if [ "${1:-}" = rollback ]; then
  # Running version = the backend container's image tag. Target = the newest recorded good version that differs.
  cur=$(docker inspect -f '{{.Config.Image}}' "$("${COMPOSE[@]}" ps -q backend)" 2>/dev/null | sed 's/.*://')
  prev=$(grep -vx -- "$cur" "$HISTORY" 2>/dev/null | tail -n 1 || true)
  [ -n "$prev" ] || { echo "no earlier version recorded (running: ${cur:-none})" >&2; exit 1; }
  echo "Rolling back ${cur:-?} -> $prev"
  NOVA_VERSION=$prev "${COMPOSE[@]}" up -d --no-build backend web
  wait_healthy
  echo "$prev" >> "$HISTORY"
  exit 0
fi

version=$(git rev-parse --short HEAD)
[ -z "$(git status --porcelain -- backend frontend)" ] || version="$version-dirty"
echo "Building $version"
NOVA_VERSION=$version "${COMPOSE[@]}" build backend web
if [ -n "$("${COMPOSE[@]}" ps -q postgres)" ]; then scripts/backup.sh; fi
NOVA_VERSION=$version "${COMPOSE[@]}" up -d
if wait_healthy; then
  echo "$version" >> "$HISTORY"
  echo "Deployed $version"
else
  echo "Deploy of $version failed its health check; run: scripts/deploy.sh rollback" >&2
  exit 1
fi
