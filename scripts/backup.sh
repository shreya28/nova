#!/usr/bin/env bash
# Back up the production-style stack: the database (pg_dump, custom format) and uploaded documents.
#   scripts/backup.sh                      -> backups/nova-<UTC time>/
# Backups hold personal data. They stay on this machine (backups/ is git-ignored). Set NOVA_BACKUP_PASSPHRASE to
# encrypt them with AES-256 (openssl, PBKDF2) as they are written; nothing unencrypted touches the disk then. Keep the
# passphrase somewhere safe, or the backup can't be restored.
# A backup is built in a hidden .tmp folder and renamed only when complete, so a failed run never looks like a backup.
# Keeps the newest NOVA_BACKUP_KEEP complete backups (default 7).
set -euo pipefail
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/.."
PROJECT=nova-prod
KEEP=${NOVA_BACKUP_KEEP:-7}
STAMP=$(date -u +%Y%m%dT%H%M%SZ)

pg=$(docker compose -p $PROJECT ps -q postgres)
[ -n "$pg" ] || { echo "postgres container of $PROJECT is not running" >&2; exit 1; }

mkdir -p backups
WORK=backups/.tmp-$STAMP
OUT=backups/nova-$STAMP
trap 'rm -rf "$WORK"' EXIT
mkdir "$WORK"

encrypt() {  # stdin -> file; encrypts when a passphrase is set
  if [ -n "${NOVA_BACKUP_PASSPHRASE:-}" ]; then
    openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:NOVA_BACKUP_PASSPHRASE -out "$1.enc"
  else cat > "$1"; fi
}

docker exec "$pg" pg_dump -U nova -d nova --format=custom --compress=6 | encrypt "$WORK/db.dump"
# Documents volume, read-only through a throwaway container, so the backend keeps running.
docker run --rm -v ${PROJECT}_documents:/data/documents:ro alpine:3 tar -C /data -czf - documents | encrypt "$WORK/documents.tgz"

{
  echo "migration=$(docker exec "$pg" psql -U nova -d nova -tAc 'select version from flyway_schema_history where success order by installed_rank desc limit 1')"
  echo "created=$STAMP"
  echo "encrypted=$([ -n "${NOVA_BACKUP_PASSPHRASE:-}" ] && echo yes || echo no)"
} > "$WORK/MANIFEST"
(cd "$WORK" && sha256sum db.dump* documents.tgz* MANIFEST > SHA256SUMS)
mv "$WORK" "$OUT"
trap - EXIT

# Retention: count only complete backups (they have SHA256SUMS); leave anything else alone.
complete=$(for d in backups/nova-*/; do [ -f "$d/SHA256SUMS" ] && echo "${d%/}"; done | sort -r)
echo "$complete" | tail -n +$((KEEP + 1)) | while read -r old; do [ -n "$old" ] && rm -rf -- "$old"; done
echo "Backup written to $OUT ($(du -sh "$OUT" | cut -f1))"
