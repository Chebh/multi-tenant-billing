# Database backups and restore drills

The Compose database stores data in a Docker-managed volume. Backups are custom-format
`pg_dump` archives written to a separate host directory, never into that volume. The backup
also writes a small sidecar containing the tenant and invoice IDs of an existing invoice. The
restore drill uses that record to verify the invoice remains readable after restore.

## Local commands

From the repository root, with the Compose PostgreSQL service running and `POSTGRES_PASSWORD`
set:

```bash
export BILLING_BACKUP_DIR=/var/backups/multi-tenant-billing
bash scripts/backup-billing-db.sh
```

By default, backups older than 30 days are removed. Set
`BILLING_BACKUP_RETENTION_DAYS` to change this. The backup directory is created with owner-only
permissions; choose a protected host path with enough free space.

To run a restore drill against the newest archive:

```bash
backup_file=$(find "$BILLING_BACKUP_DIR" -type f -name 'billing-*.dump' -printf '%T@ %p\n' |
  sort -nr | head -n 1 | cut -d' ' -f2-)
BACKUP_FILE="$backup_file" bash scripts/restore-drill.sh
```

The script creates a fresh, empty database in the running PostgreSQL 16 Compose service, restores
the archive, lets Spring Boot/Flyway verify and migrate the restored schema, then runs the PostgreSQL
integration suite against that restored database. The suite also calls
`GET /api/v1/invoices/{id}` using the pre-dump tenant and invoice IDs recorded in the sidecar. The
temporary database is dropped when the drill finishes.

The Compose superuser (`POSTGRES_USER`) is used only for backup and restore administration. The
application connects as the separate non-superuser `DATABASE_USER` role, created on first database
initialization with `DATABASE_PASSWORD`. The restore drill creates its temporary database owned by
that application role so the restored schema is exercised under the same row-security permissions.
For an existing volume, recreate the PostgreSQL container without deleting its volume, then run
the mounted bootstrap script once to create the role and transfer existing object ownership:

```bash
docker compose up -d
docker compose exec -T postgres sh /docker-entrypoint-initdb.d/10-init-app-role.sh
```

The bootstrap script is safe to rerun. RLS is enabled and forced for tenant-owned business tables;
the platform-wide tenant registry, scheduler locks, and actor-keyed tenant-provisioning idempotency
table are not tenant-owned and remain outside those policies. The transaction manager sets
`app.tenant_id` transaction-locally from `TenantContext`; when it is absent, tenant-table queries
return no rows.

## Scheduled runner

`.github/workflows/database-backup.yml` runs nightly backups and a weekly restore drill. It
requires a Linux GitHub Actions self-hosted runner on the host that owns the Compose database
volume, with Docker, Compose, Java 25, and outbound access for Gradle dependencies. Configure
the `BILLING_POSTGRES_PASSWORD` and `BILLING_DATABASE_PASSWORD` repository secrets and the
`BILLING_POSTGRES_DB`, `BILLING_POSTGRES_USER`, `BILLING_DATABASE_USER`, and
`BILLING_COMPOSE_PROJECT_NAME` repository variables to match the Compose service. Set
`BILLING_POSTGRES_PORT` if the host port is not 5432. The runner account must be able to write
`/var/backups/multi-tenant-billing`; backups remain on that host and are not uploaded to GitHub.
