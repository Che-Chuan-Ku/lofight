#!/bin/sh
# One-shot, idempotent: makes sure the role and database of the account service exist in the shared PostgreSQL.
# Runs as the compose service "account-db-init" (image postgres:16) on every `docker compose up`, so it also works
# on an existing data volume, where /docker-entrypoint-initdb.d never runs again.
#   PGHOST / PGPORT / PGUSER / PGPASSWORD / PGDATABASE  superuser connection (the stack's POSTGRES_* values)
#   ACCOUNT_DB_NAME      database to create (default: account)
#   ACCOUNT_DB_USER      login role owning it (default: account)
#   ACCOUNT_DB_PASSWORD  that role's password; re-applied on every run, so changing it in .env takes effect
# Never prints the password.
set -eu

: "${ACCOUNT_DB_PASSWORD:?ACCOUNT_DB_PASSWORD is required}"
DB_NAME="${ACCOUNT_DB_NAME:-account}"
DB_USER="${ACCOUNT_DB_USER:-account}"

case "$DB_NAME$DB_USER" in
  *[!a-z0-9_]*) echo "account-db-init: ACCOUNT_DB_NAME / ACCOUNT_DB_USER must be lower-case letters, digits, _" >&2; exit 1 ;;
esac

# Wait for the server (depends_on: service_healthy normally covers this; belt and braces for manual runs).
i=0
until pg_isready -q; do
  i=$((i + 1))
  [ "$i" -ge 60 ] && { echo "account-db-init: database not reachable" >&2; exit 1; }
  sleep 1
done

# Variables reach psql through -v and are quoted by psql itself (:'name' literal, :"name" identifier).
psql -v ON_ERROR_STOP=1 -q -X \
  -v db_name="$DB_NAME" -v db_user="$DB_USER" -v db_password="$ACCOUNT_DB_PASSWORD" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN', :'db_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'db_user') \gexec
ALTER ROLE :"db_user" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'db_password';
SELECT format('CREATE DATABASE %I OWNER %I', :'db_name', :'db_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'db_name') \gexec
REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC;
GRANT ALL ON DATABASE :"db_name" TO :"db_user";
SQL

echo "account-db-init: database '$DB_NAME' and role '$DB_USER' ready"
