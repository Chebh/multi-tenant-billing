#!/bin/sh
set -eu

: "${DATABASE_USER:?DATABASE_USER is required}"
: "${DATABASE_PASSWORD:?DATABASE_PASSWORD is required}"
: "${POSTGRES_USER:?POSTGRES_USER is required}"

if [ "$DATABASE_USER" = "$POSTGRES_USER" ]; then
	echo "DATABASE_USER must be distinct from the PostgreSQL administrator" >&2
	exit 2
fi

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
	--set=ON_ERROR_STOP=1 --set=admin_user="$POSTGRES_USER" \
	--set=app_user="$DATABASE_USER" --set=app_password="$DATABASE_PASSWORD" <<'SQL'
SELECT format(
	'CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD %L',
	:'app_user', :'app_password'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_user') \gexec
SELECT format(
	'ALTER ROLE %I WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD %L',
	:'app_user', :'app_password'
) \gexec
SELECT format('ALTER DATABASE %I OWNER TO %I', current_database(), :'app_user') \gexec
SELECT format('ALTER SCHEMA public OWNER TO %I', :'app_user') \gexec
SELECT format('REASSIGN OWNED BY %I TO %I', :'admin_user', :'app_user') \gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), :'app_user') \gexec
SELECT format('GRANT USAGE, CREATE ON SCHEMA public TO %I', :'app_user') \gexec
SQL
