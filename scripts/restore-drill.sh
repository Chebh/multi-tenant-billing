#!/usr/bin/env bash
set -Eeuo pipefail

: "${BACKUP_FILE:?Set BACKUP_FILE to a custom-format pg_dump archive}"
manifest_file="${BACKUP_MANIFEST:-$BACKUP_FILE.restore}"

if [[ ! -r "$BACKUP_FILE" || ! -s "$BACKUP_FILE" ]]; then
  echo "Backup archive is missing or empty: $BACKUP_FILE" >&2
  exit 2
fi
if [[ ! -r "$manifest_file" ]]; then
  echo "Restore manifest is missing: $manifest_file" >&2
  exit 2
fi

read -r tenant_id invoice_id < "$manifest_file" || true
if [[ ! "${tenant_id:-}" =~ ^[0-9a-fA-F-]{36}$ || ! "${invoice_id:-}" =~ ^[0-9a-fA-F-]{36}$ ]]; then
  echo "Backup must include an invoice and tenant ID for the restore acceptance check" >&2
  exit 2
fi

database="${POSTGRES_DB:-billing}"
admin_user="${POSTGRES_USER:-billing}"
app_user="${DATABASE_USER:-billing_app}"
database_port="${POSTGRES_PORT:-5432}"
restore_database="billing_restore_$$"
compose=(docker compose)
if [[ -n "${BILLING_COMPOSE_PROJECT_NAME:-}" ]]; then
  compose+=(-p "$BILLING_COMPOSE_PROJECT_NAME")
fi

: "${POSTGRES_PASSWORD:?Set POSTGRES_PASSWORD to the running Compose database password}"
: "${DATABASE_PASSWORD:?Set DATABASE_PASSWORD to the application database password}"

cleanup() {
  "${compose[@]}" exec -T postgres dropdb --if-exists --username "$admin_user" "$restore_database" \
    >/dev/null 2>&1 || true
}
trap cleanup EXIT

"${compose[@]}" exec -T postgres createdb --username "$admin_user" --owner "$app_user" "$restore_database"
"${compose[@]}" exec -T postgres pg_restore \
  --username "$admin_user" --role "$app_user" --no-owner --no-acl \
  --dbname "$restore_database" --exit-on-error < "$BACKUP_FILE"

./gradlew \
  -Dbilling.integration=true \
  -Dbilling.integration.database-url="jdbc:postgresql://127.0.0.1:$database_port/$restore_database" \
  "-Dbilling.integration.database-username=$app_user" \
  -Dbilling.restore.invoice-id="$invoice_id" \
  -Dbilling.restore.tenant-id="$tenant_id" \
  test --no-daemon --max-workers=1 \
  '-Dorg.gradle.jvmargs=-Xmx384m -XX:MaxMetaspaceSize=256m'

printf 'Restore drill passed for invoice %s and tenant %s\n' "$invoice_id" "$tenant_id"
