#!/usr/bin/env bash
# Deploy the current commit to the local production-style stack, with a backup first and an automatic health check.
#   scripts/deploy.sh                    build images tagged with the commit, back up, start, wait until healthy
#   scripts/deploy.sh rollback           go back to the previous good version (repeat to go further back)
#   scripts/deploy.sh rollback --force   roll back even though the database schema has moved on since that version
# infra/.deploy-history is a stack of good deploys, one "<version> <schema version>" per line; the last line is live.
# Rollback removes the live line and starts the one below it. A deploy that fails its health check is never recorded,
# so rollback after a failed deploy returns to the last good version.
# Database migrations only move forward. If the target version was deployed against an older schema, rollback stops
# (unless --force): restore the backup taken before the newer deploy instead (scripts/restore.sh <dir> --apply).
# Rollback needs the old images (nova-backend:<version>, nova-web:<version>) still on this machine.
set -euo pipefail
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/.."
COMPOSE=(docker compose -f infra/compose.prod.yaml --env-file infra/.env.prod)
HISTORY=infra/.deploy-history
touch "$HISTORY"

schema_version() {
  docker exec "$("${COMPOSE[@]}" ps -q postgres)" psql -U nova -d nova -tAc \
    "select version from flyway_schema_history where success order by installed_rank desc limit 1" 2>/dev/null || echo "?"
}

wait_healthy() {
  local state web api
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
  lines=$(grep -c . "$HISTORY" || true)
  running=$(docker inspect -f '{{.Config.Image}}' "$("${COMPOSE[@]}" ps -q backend)" 2>/dev/null | sed 's/.*://')
  top=$(tail -n 1 "$HISTORY" | cut -d' ' -f1)
  # After a failed deploy the running version isn't in the history: go back to the top (last good) one.
  if [ -n "$top" ] && [ "$running" != "$top" ]; then target_line=$lines; else target_line=$((lines - 1)); fi
  [ "$target_line" -ge 1 ] || { echo "no earlier good version recorded (running: ${running:-none})" >&2; exit 1; }
  read -r target target_schema < <(sed -n "${target_line}p" "$HISTORY")
  current_schema=$(schema_version)
  if [ "${2:-}" != --force ] && [ "${target_schema:-?}" != "$current_schema" ]; then
    echo "Refusing: $target was deployed with schema $target_schema, the database is now at $current_schema." >&2
    echo "Restore the backup taken before the newer deploy (scripts/restore.sh <dir> --apply), or pass --force." >&2
    exit 1
  fi
  for img in nova-backend nova-web; do
    docker image inspect "$img:$target" > /dev/null 2>&1 || { echo "image $img:$target is no longer on this machine" >&2; exit 1; }
  done
  echo "Rolling back ${running:-?} -> $target"
  NOVA_VERSION=$target "${COMPOSE[@]}" up -d --no-build backend web
  wait_healthy
  head -n "$target_line" "$HISTORY" > "$HISTORY.tmp" && mv "$HISTORY.tmp" "$HISTORY"
  echo "Rolled back to $target"
  exit 0
fi

version=$(git rev-parse --short HEAD)
[ -z "$(git status --porcelain -- backend frontend)" ] || version="$version-dirty"
echo "Building $version"
NOVA_VERSION=$version "${COMPOSE[@]}" build backend web
if [ -n "$("${COMPOSE[@]}" ps -q postgres)" ]; then scripts/backup.sh; fi
NOVA_VERSION=$version "${COMPOSE[@]}" up -d
if wait_healthy; then
  echo "$version $(schema_version)" >> "$HISTORY"
  echo "Deployed $version"
else
  echo "Deploy of $version failed its health check; run: scripts/deploy.sh rollback" >&2
  exit 1
fi
