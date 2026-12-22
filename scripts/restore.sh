#!/usr/bin/env bash
# Restore a backup made by backup.sh.
#   scripts/restore.sh backups/nova-<time> --verify   restore into a scratch database, compare row counts, drop it
#   scripts/restore.sh backups/nova-<time> --apply    REPLACE the live database and documents (asks for confirmation)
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

TABLES="app_user task calendar_event finance_transaction bill document memory_item pipeline_run automation notification"
count() { docker exec "$pg" psql -U nova -d "$1" -tAc "select count(*) from $2" 2>/dev/null || echo "-"; }

if [ "$MODE" = "--verify" ]; then
  docker exec "$pg" psql -U nova -d postgres -qc "drop database if exists nova_restore_check" -c "create database nova_restore_check"
  docker exec -i "$pg" pg_restore -U nova -d nova_restore_check --no-owner --exit-on-error < "$TMP/db.dump"
  status=0
  for t in $TABLES; do
    live=$(count nova "$t"); restored=$(count nova_restore_check "$t")
    printf '%-16s live=%-6s restored=%s\n' "$t" "$live" "$restored"
    [ "$live" = "$restored" ] || status=1
  done
  tar -tzf "$TMP/documents.tgz" > /dev/null && echo "documents archive: $(tar -tzf "$TMP/documents.tgz" | grep -vc '/$') files, readable"
  docker exec "$pg" psql -U nova -d postgres -qc "drop database nova_restore_check"
  [ $status = 0 ] && echo "VERIFY OK" || echo "VERIFY: counts differ (expected only if data changed since the backup)"
  exit $status
elif [ "$MODE" = "--apply" ]; then
  read -r -p "This replaces the live NOVA database and documents with $DIR. Type RESTORE to continue: " ok
  [ "$ok" = "RESTORE" ] || { echo "cancelled"; exit 1; }
  docker compose -p $PROJECT stop backend web
  docker exec "$pg" psql -U nova -d postgres -qc "drop database nova with (force)" -c "create database nova owner nova"
  docker exec -i "$pg" pg_restore -U nova -d nova --no-owner --exit-on-error < "$TMP/db.dump"
  docker run --rm -i -v ${PROJECT}_documents:/data/documents alpine:3 sh -c 'rm -rf /data/documents/* && tar -C /data -xzf -' < "$TMP/documents.tgz"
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
  echo "Restored from $DIR"
else
  echo "unknown mode $MODE" >&2; exit 2
fi
