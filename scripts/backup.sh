#!/usr/bin/env bash
# Back up the production-style stack: the database (pg_dump, custom format) and uploaded documents.
#   scripts/backup.sh                      -> backups/nova-<UTC time>/
# Backups hold personal data. They stay on this machine (backups/ is git-ignored). Set NOVA_BACKUP_PASSPHRASE to
# encrypt them with AES-256 (openssl, PBKDF2); keep that passphrase somewhere safe, or the backup can't be restored.
# Keeps the newest NOVA_BACKUP_KEEP backups (default 7).
set -euo pipefail
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/.."
PROJECT=nova-prod
KEEP=${NOVA_BACKUP_KEEP:-7}
STAMP=$(date -u +%Y%m%dT%H%M%SZ)
OUT=backups/nova-$STAMP
mkdir -p "$OUT"

pg=$(docker compose -p $PROJECT ps -q postgres)
[ -n "$pg" ] || { echo "postgres container of $PROJECT is not running" >&2; exit 1; }

docker exec "$pg" pg_dump -U nova -d nova --format=custom --compress=6 > "$OUT/db.dump"
# Documents volume, read-only through a throwaway container, so the backend keeps running.
docker run --rm -v ${PROJECT}_documents:/data/documents:ro alpine:3 tar -C /data -czf - documents > "$OUT/documents.tgz"

if [ -n "${NOVA_BACKUP_PASSPHRASE:-}" ]; then
  for f in db.dump documents.tgz; do
    openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:NOVA_BACKUP_PASSPHRASE -in "$OUT/$f" -out "$OUT/$f.enc"
    rm "$OUT/$f"
  done
fi
(cd "$OUT" && sha256sum * > SHA256SUMS)
echo "migration=$(docker exec "$pg" psql -U nova -d nova -tAc 'select max(version) from flyway_schema_history where success')" > "$OUT/MANIFEST"
echo "created=$STAMP" >> "$OUT/MANIFEST"

ls -1dt backups/nova-* | tail -n +$((KEEP + 1)) | xargs -r rm -rf
echo "Backup written to $OUT ($(du -sh "$OUT" | cut -f1))"
