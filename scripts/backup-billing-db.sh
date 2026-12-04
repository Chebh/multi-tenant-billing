#!/usr/bin/env bash
set -Eeuo pipefail

: "${POSTGRES_PASSWORD:?Set POSTGRES_PASSWORD to the running Compose database password}"

backup_dir="${BILLING_BACKUP_DIR:-./backups}"
retention_days="${BILLING_BACKUP_RETENTION_DAYS:-30}"
database="${POSTGRES_DB:-billing}"
user="${POSTGRES_USER:-billing}"
timestamp=$(date -u +%Y%m%dT%H%M%SZ)

if [[ ! "$retention_days" =~ ^[1-9][0-9]*$ ]]; then
  echo "BILLING_BACKUP_RETENTION_DAYS must be a positive integer" >&2
  exit 2
fi

mkdir -p "$backup_dir"
chmod 700 "$backup_dir"
umask 077

backup_file="$backup_dir/billing-$timestamp.dump"
manifest_file="$backup_file.restore"
dump_tmp=$(mktemp "$backup_dir/.billing-dump.XXXXXX")
manifest_tmp=$(mktemp "$backup_dir/.billing-manifest.XXXXXX")
cleanup() {
  rm -f "$dump_tmp" "$manifest_tmp"
}
trap cleanup EXIT

compose=(docker compose)
if [[ -n "${BILLING_COMPOSE_PROJECT_NAME:-}" ]]; then
  compose+=(-p "$BILLING_COMPOSE_PROJECT_NAME")
fi

"${compose[@]}" exec -T postgres pg_dump \
  --username "$user" --format=custom "$database" > "$dump_tmp"
"${compose[@]}" exec -T postgres psql \
  --username "$user" --dbname "$database" --no-align --tuples-only \
  --command "SELECT tenant_id::text || ' ' || id::text FROM invoices WHERE deleted = false ORDER BY created_at LIMIT 1" \
  > "$manifest_tmp"

if [[ ! -s "$dump_tmp" ]]; then
  echo "pg_dump produced an empty backup" >&2
  exit 1
fi

mv "$dump_tmp" "$backup_file"
mv "$manifest_tmp" "$manifest_file"
find "$backup_dir" -type f -name 'billing-*.dump' -mtime "+$retention_days" -delete
find "$backup_dir" -type f -name 'billing-*.dump.restore' -mtime "+$retention_days" -delete
printf 'Created %s\n' "$backup_file"
