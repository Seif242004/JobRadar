#!/usr/bin/env bash
# Database per service (docs/v2/adr/0004-database-per-service.md): one role and one database for
# each service, owned by that role, closed to everyone else.
#
# Runs once, as the superuser, from /docker-entrypoint-initdb.d when the data volume is empty. It is
# idempotent, so it can also be re-run by hand after adding a service:
#   docker compose -f deploy/compose/compose.infra.yml exec postgres \
#     bash /docker-entrypoint-initdb.d/10-create-service-databases.sh
#
# Each password comes from <NAME>_DB_PASSWORD in the environment (generated into .env by
# deploy/scripts/init-env.sh); nothing secret is written in this file.
set -euo pipefail

# name          -> role and database "jobradar_<name>"; password from ${NAME^^}_DB_PASSWORD
# The services read DB_URL/DB_USER/DB_PASSWORD; compose maps these names onto them.
read -r -a SERVICES <<<"${JOBRADAR_DATABASES:-identity profile ingestion matching tailoring application notification llm_gateway agent ranker}"

# pgvector is not a "trusted" extension, so a service role cannot create it in its own Flyway
# migration; the superuser does it here. matching-service stores posting and bullet embeddings.
read -r -a VECTOR_DATABASES <<<"${JOBRADAR_VECTOR_DATABASES:-matching}"

psql_super() {
  psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER}" --no-password "$@"
}

for name in "${SERVICES[@]}"; do
  role="jobradar_${name}"
  var="${name^^}_DB_PASSWORD"
  password="${!var:-}"
  if [[ -z "${password}" ]]; then
    echo "init-databases: ${var} is empty; refusing to create ${role} without a password" >&2
    exit 1
  fi

  # psql variables (:'name') quote the values, so a password can never break the SQL.
  psql_super --dbname postgres -v role="${role}" -v password="${password}" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'role', :'password')
 WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'role') \gexec
SELECT format('ALTER ROLE %I LOGIN PASSWORD %L', :'role', :'password') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'role', :'role')
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'role') \gexec
SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', :'role') \gexec
SQL

  # Inside the new database: the service owns its public schema, and nobody else can use it.
  psql_super --dbname "${role}" -v role="${role}" <<'SQL'
SELECT format('ALTER SCHEMA public OWNER TO %I', :'role') \gexec
REVOKE ALL ON SCHEMA public FROM PUBLIC;
SQL
  echo "init-databases: ${role} ready"
done

for name in "${VECTOR_DATABASES[@]}"; do
  psql_super --dbname "jobradar_${name}" -c 'CREATE EXTENSION IF NOT EXISTS vector'
  echo "init-databases: pgvector enabled in jobradar_${name}"
done
