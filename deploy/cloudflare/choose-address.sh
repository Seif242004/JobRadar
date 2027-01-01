#!/usr/bin/env bash
# Prints address=<the API address the website is built with>. Used by .github/workflows/pages.yml.
#   $1  the backend's own address (API_BASE_URL)
#   $2  the Cloudflare Worker's address (API_PROXY_URL), or nothing
# A Worker address is only used once it answers, so the live site is never pointed at one that does not exist.
set -euo pipefail

direct="${1:-}"
proxy="$(tr -d '[:space:]' <<<"${2:-}")"
if [ -z "$proxy" ]; then
  echo "address=$direct"
  exit 0
fi

# What a browser's address bar or a dashboard gives: with or without https://, a slash or /api at the end.
proxy="https://${proxy#*://}"
proxy="${proxy%/}"
proxy="${proxy%/api}"
if ! [[ "$proxy" =~ ^https://[A-Za-z0-9.-]+$ ]]; then
  echo "::error::API_PROXY_URL is not an address like https://jobradar.example.workers.dev. The site stays as it is." >&2
  exit 1
fi

tries="${CHOOSE_TRIES:-10}"
for ((i = 1; i <= tries; i++)); do
  # The server may be starting (503); that still shows the Worker is there and reaches it.
  answer="$("${CURL:-curl}" -s -o /dev/null -D - -w 'code=%{http_code}' --max-time 30 "$proxy/actuator/health" || true)"
  if grep -qi '^x-jobradar-route: cloudflare' <<<"$answer" && grep -qE '^code=(200|503)$' <<<"$answer"; then
    echo "The Worker answers and reaches the server; the site uses it." >&2
    echo "address=$proxy/api"
    exit 0
  fi
  if ((i < tries)); then sleep "${CHOOSE_WAIT:-15}"; fi
done
echo "::error::The address in API_PROXY_URL does not answer as JobRadar's Worker. The site stays as it is." >&2
exit 1
