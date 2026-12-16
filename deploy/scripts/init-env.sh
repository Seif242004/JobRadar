#!/usr/bin/env bash
# Creates .env from .env.example (if it does not exist yet) and fills every empty local secret with a
# fresh random value, so `make up` works with zero manual configuration while no secret is ever
# written into a tracked file. Existing values are never changed, so running it again is safe.
#
#   deploy/scripts/init-env.sh            # .env at the repository root
#   ENV_FILE=/srv/jobradar/.env deploy/scripts/init-env.sh
#
# Third-party credentials (LLM keys, Google OAuth, Telegram, VAPID) are left empty on purpose: the
# system runs without them (mock LLM, Mailpit, no push), and they are yours to paste in.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_FILE="${ENV_FILE:-${ROOT}/.env}"
EXAMPLE="${ROOT}/.env.example"

command -v openssl >/dev/null || { echo "init-env: openssl is required" >&2; exit 1; }

if [[ ! -f "${ENV_FILE}" ]]; then
  cp "${EXAMPLE}" "${ENV_FILE}"
  echo "init-env: created ${ENV_FILE} from .env.example"
fi
chmod 600 "${ENV_FILE}"

# Hex is URL-safe, so these can sit inside connection URLs (DATABASE_URL, REDIS_URL) unescaped.
HEX_SECRETS=(
  POSTGRES_PASSWORD
  IDENTITY_DB_PASSWORD PROFILE_DB_PASSWORD INGESTION_DB_PASSWORD MATCHING_DB_PASSWORD
  TAILORING_DB_PASSWORD APPLICATION_DB_PASSWORD NOTIFICATION_DB_PASSWORD LLM_GATEWAY_DB_PASSWORD
  AGENT_DB_PASSWORD RANKER_DB_PASSWORD
  REDIS_PASSWORD
  S3_ACCESS_KEY S3_SECRET_KEY
  PROFILE_SERVICE_CLIENT_SECRET INGESTION_SERVICE_CLIENT_SECRET MATCHING_SERVICE_CLIENT_SECRET
  TAILORING_SERVICE_CLIENT_SECRET APPLICATION_SERVICE_CLIENT_SECRET NOTIFICATION_SERVICE_CLIENT_SECRET
  LLM_GATEWAY_CLIENT_SECRET AGENT_SERVICE_CLIENT_SECRET RANKER_SERVICE_CLIENT_SECRET
  JOBRADAR_ADMIN_PASSWORD
  GRAFANA_ADMIN_PASSWORD
)
# Keys that encrypt data at rest: 256 bits of entropy, base64 as documented in .env.example.
B64_SECRETS=(
  JOBRADAR_KEY_ENCRYPTION_SECRET
  JOBRADAR_TOKEN_ENCRYPTION_SECRET
)

current_value() {
  # Last assignment wins, as in docker compose; prints nothing when the key is absent.
  awk -v key="$1" -F= '$1 == key { sub(/^[^=]*=/, ""); value = $0 } END { print value }' "${ENV_FILE}"
}

set_value() {
  local key=$1 value=$2 tmp
  tmp="$(mktemp "${ENV_FILE}.XXXXXX")"
  if grep -q "^${key}=" "${ENV_FILE}"; then
    awk -v key="$1" -v value="${value}" -F= '$1 == key { print key "=" value; next } { print }' \
      "${ENV_FILE}" >"${tmp}"
  else
    cp "${ENV_FILE}" "${tmp}"
    printf '%s=%s\n' "${key}" "${value}" >>"${tmp}"
  fi
  chmod 600 "${tmp}"
  mv "${tmp}" "${ENV_FILE}"
}

generated=0
for key in "${HEX_SECRETS[@]}"; do
  if [[ -z "$(current_value "${key}")" ]]; then
    set_value "${key}" "$(openssl rand -hex 24)"
    generated=$((generated + 1))
  fi
done
for key in "${B64_SECRETS[@]}"; do
  if [[ -z "$(current_value "${key}")" ]]; then
    set_value "${key}" "$(openssl rand -base64 32)"
    generated=$((generated + 1))
  fi
done

echo "init-env: ${generated} secret(s) generated, existing values kept (${ENV_FILE}, mode 600)"
echo "init-env: admin login is $(current_value JOBRADAR_ADMIN_EMAIL); its password is JOBRADAR_ADMIN_PASSWORD in .env"
