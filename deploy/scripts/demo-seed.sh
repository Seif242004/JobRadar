#!/usr/bin/env bash
# Seeds a running stack (make up) with a demo profile and real postings:
#   1. logs in as the bootstrap admin (JOBRADAR_ADMIN_EMAIL / JOBRADAR_ADMIN_PASSWORD from .env),
#   2. imports legacy/v1/seed/profile.example.json (or DEMO_PROFILE_FILE) as that user's profile,
#   3. triggers one ingestion source run (DEMO_SOURCE_KEY, default greenhouse:gitlab, a public board),
#   4. prints where to look.
# Everything goes through the public gateway, exactly as the web app does. Idempotent: importing the
# same file twice is a no-op, and a second source run only refreshes postings.
#
#   make demo-seed
#   GATEWAY_URL=http://localhost:8080 deploy/scripts/demo-seed.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_FILE="${ENV_FILE:-${ROOT}/.env}"

env_value() {
  # Last assignment wins, as in docker compose; surrounding quotes are removed.
  [[ -f "${ENV_FILE}" ]] || return 0
  awk -v key="$1" -F= '$1 == key { sub(/^[^=]*=/, ""); value = $0 } END { print value }' "${ENV_FILE}" \
    | sed -E 's/^"(.*)"$/\1/'
}

GATEWAY_URL="${GATEWAY_URL:-http://localhost:$(env_value GATEWAY_PORT | grep . || echo 8080)}"
WEB_URL="${WEB_URL:-http://localhost:$(env_value WEB_PORT | grep . || echo 3000)}"
ADMIN_EMAIL="${JOBRADAR_ADMIN_EMAIL:-$(env_value JOBRADAR_ADMIN_EMAIL)}"
ADMIN_PASSWORD="${JOBRADAR_ADMIN_PASSWORD:-$(env_value JOBRADAR_ADMIN_PASSWORD)}"
PROFILE_FILE="${DEMO_PROFILE_FILE:-$(env_value DEMO_PROFILE_FILE)}"
PROFILE_FILE="${PROFILE_FILE:-legacy/v1/seed/profile.example.json}"
[[ "${PROFILE_FILE}" = /* ]] || PROFILE_FILE="${ROOT}/${PROFILE_FILE}"
SOURCE_KEY="${DEMO_SOURCE_KEY:-$(env_value DEMO_SOURCE_KEY)}"
SOURCE_KEY="${SOURCE_KEY:-greenhouse:gitlab}"

say() { printf '\033[1;36mdemo-seed:\033[0m %s\n' "$*"; }
die() { printf '\033[1;31mdemo-seed:\033[0m %s\n' "$*" >&2; exit 1; }

command -v curl >/dev/null || die "curl is required"
command -v jq >/dev/null || die "jq is required (apt install jq / brew install jq)"
[[ -n "${ADMIN_EMAIL}" && -n "${ADMIN_PASSWORD}" ]] \
  || die "JOBRADAR_ADMIN_EMAIL and JOBRADAR_ADMIN_PASSWORD must be set in ${ENV_FILE} (run make env)"
[[ -f "${PROFILE_FILE}" ]] || die "profile file not found: ${PROFILE_FILE}"

# Wait for the gateway and identity-service (the stack may still be starting).
say "waiting for ${GATEWAY_URL}"
for i in $(seq 1 60); do
  if curl -fsS -o /dev/null "${GATEWAY_URL}/actuator/health/readiness" 2>/dev/null; then break; fi
  [[ $i -eq 60 ]] && die "the gateway did not become ready; check: docker compose ps"
  sleep 5
done

# 1. Log in. The password goes in on stdin, so it never appears in the process list.
say "logging in as ${ADMIN_EMAIL}"
token="$(jq -n --arg email "${ADMIN_EMAIL}" --arg password "${ADMIN_PASSWORD}" '{email: $email, password: $password}' \
  | curl -fsS -X POST "${GATEWAY_URL}/api/auth/login" -H 'Content-Type: application/json' --data-binary @- \
  | jq -r '.accessToken')" || die "login failed (is the admin bootstrapped? see identity-service logs)"
[[ -n "${token}" && "${token}" != "null" ]] || die "login returned no access token"
auth=(-H "Authorization: Bearer ${token}")

# 2. Import the profile seed (bullets, CV header, preferences, base CV).
say "importing $(basename "${PROFILE_FILE}")"
curl -fsS -X POST "${GATEWAY_URL}/api/profile/me/import" "${auth[@]}" \
  -H 'Content-Type: application/json' --data-binary "@${PROFILE_FILE}" | jq -c . \
  || die "profile import failed"

# 3. Trigger one source run (needs the ADMIN role, which the bootstrap admin has).
say "starting a run of source ${SOURCE_KEY}"
curl -fsS -X POST "${GATEWAY_URL}/api/sources/${SOURCE_KEY}/run" "${auth[@]}" | jq -c . \
  || die "could not start ${SOURCE_KEY} (list sources with GET ${GATEWAY_URL}/api/sources)"

cat <<MSG

  JobRadar is seeded.
    Web app : ${WEB_URL}        (log in as ${ADMIN_EMAIL}; the password is JOBRADAR_ADMIN_PASSWORD in .env)
    Mailpit : http://localhost:$(env_value MAILPIT_UI_PORT | grep . || echo 8025)   (every e-mail the system sends)
  Matches appear on the radar within a minute, once the postings are ingested and scored.
MSG
