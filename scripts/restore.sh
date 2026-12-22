#!/usr/bin/env bash
# Restore a backup made by backup.sh.
#   scripts/restore.sh backups/nova-<time> --verify   restore into a scratch database, compare row counts, drop it
#   scripts/restore.sh backups/nova-<time> --apply    replace the live database and documents (asks for confirmation)
# --apply first takes a safety backup of the current state, restores into a new database and swaps it in only when
# the restore succeeded (the previous database is kept as nova_prev until the next --apply).
set -euo pipefail
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/.."
DIR=${1:?usage: restore.sh <backup dir> --verify|--apply}
MODE=${2:---verify}
PROJECT=nova-prod
pg=$(docker compose -p $PROJECT ps -q postgres)
[ -n "$pg" ] || { echo "postgres container of $PROJECT is not running" >&2; exit 1; }

(cd "$DIR" && sha256sum -c --quiet SHA256SUMS) || { echo "checksum mismatch: backup is damaged" >&2; exit 1; }
mkdir -p backups; TMP=$(mktemp -d backups/.restore.XXXXXX); trap 'rm -rf "$TMP"' EXIT
for f in db.dump documents.tgz; do
  if [ -f "$DIR/$f.enc" ]; then
    openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:NOVA_BACKUP_PASSPHRASE -in "$DIR/$f.enc" -out "$TMP/$f"
  else cp "$DIR/$f" "$TMP/$f"; fi
done
tar -tzf "$TMP/documents.tgz" > /dev/null || { echo "documents archive is unreadable" >&2; exit 1; }

TABLES="app_user task calendar_event finance_transaction bill document memory_item pipeline_run automation notification"
count() { docker exec "$pg" psql -U nova -d "$1" -tAc "select count(*) from $2" 2>/dev/null || echo "-"; }
psql_admin() { docker exec "$pg" psql -U nova -d postgres -v ON_ERROR_STOP=1 -qc "$1"; }

if [ "$MODE" = "--verify" ]; then
  psql_admin "drop database if exists nova_restore_check"
  psql_admin "create database nova_restore_check"
  docker exec -i "$pg" pg_restore -U nova -d nova_restore_check --no-owner --exit-on-error < "$TMP/db.dump"
  status=0
  for t in $TABLES; do
    live=$(count nova "$t"); restored=$(count nova_restore_check "$t")
    printf '%-20s live=%-6s restored=%s\n' "$t" "$live" "$restored"
    [ "$live" = "$restored" ] || status=1
  done
  echo "documents archive: $(tar -tzf "$TMP/documents.tgz" | grep -vc '/$') files, readable"
  psql_admin "drop database nova_restore_check"
  [ $status = 0 ] && echo "VERIFY OK" || echo "VERIFY: counts differ (expected only if data changed since the backup)"
  exit $status
elif [ "$MODE" = "--apply" ]; then
  read -r -p "This replaces the live NOVA database and documents with $DIR. Type RESTORE to continue: " ok
  [ "$ok" = "RESTORE" ] || { echo "cancelled"; exit 1; }
  echo "Safety backup of the current state first:"
  scripts/backup.sh

  # 1. Restore into a new database while the app keeps running. Nothing live has changed if this fails.
  psql_admin "drop database if exists nova_new"
  psql_admin "create database nova_new owner nova"
  docker exec -i "$pg" pg_restore -U nova -d nova_new --no-owner --exit-on-error < "$TMP/db.dump" \
    || { psql_admin "drop database if exists nova_new"; echo "restore failed; live data untouched" >&2; exit 1; }
  # 2. Unpack documents into a staging folder inside the volume. Nothing live has changed if this fails.
  docker run --rm -i -v ${PROJECT}_documents:/vol alpine:3 sh -euc \
    'rm -rf /vol/.incoming && mkdir /vol/.incoming && tar -C /vol/.incoming -xzf -' < "$TMP/documents.tgz"

  # 3. Swap, with the app stopped.
  docker compose -p $PROJECT stop backend web
  psql_admin "drop database if exists nova_prev"
  psql_admin "alter database nova rename to nova_prev" 2>/dev/null \
    || { psql_admin "select pg_terminate_backend(pid) from pg_stat_activity where datname = 'nova'"; psql_admin "alter database nova rename to nova_prev"; }
  psql_admin "alter database nova_new rename to nova"
  docker run --rm -v ${PROJECT}_documents:/vol alpine:3 sh -euc \
    'find /vol -mindepth 1 -maxdepth 1 ! -name .incoming -exec rm -rf {} +
     if [ -d /vol/.incoming/documents ]; then
       for f in /vol/.incoming/documents/* /vol/.incoming/documents/.[!.]*; do [ -e "$f" ] && mv "$f" /vol/; done
     fi
     rm -rf /vol/.incoming'

  # From here on the data is restored; if starting the app fails, say so instead of leaving it unclear.
  trap 'echo "Data restored from $DIR (previous database kept as nova_prev), but the app did not start. Start it with: docker compose -f infra/compose.prod.yaml --env-file infra/.env.prod up -d" >&2' ERR
  docker compose -p $PROJECT start backend
  backend=$(docker compose -p $PROJECT ps -q backend)
  for _ in $(seq 1 60); do
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$backend")" = healthy ] && break
    sleep 5
  done
  if [ "$(docker inspect -f '{{.State.Health.Status}}' "$backend")" != healthy ]; then
    echo "Data restored, but the backend is not healthy after 5 minutes. Try: docker restart $backend" >&2; exit 1
  fi
  docker compose -p $PROJECT start web
  echo "Restored from $DIR (previous database kept as nova_prev)"
else
  echo "unknown mode $MODE" >&2; exit 2
fi
