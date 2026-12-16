#!/usr/bin/env bash
# Keeps the VM on the newest build that passed CI. Run every 5 minutes by jobradar-update.timer,
# and once by bootstrap.sh with --force.
#
# It asks GitHub for the last successful "Images" run on the deployed branch, checks out exactly
# that commit and runs the images tagged with its short SHA, so a push that is still building (or
# failed) is never half-deployed. Docker Compose only recreates containers whose image changed.
set -euo pipefail

APP=/opt/jobradar
# shellcheck source=/dev/null
. /etc/jobradar/settings.env
REPO="${REPO:-Seif242004/JobRadar}"
BRANCH="${BRANCH:-main}"
STATE=/var/lib/jobradar/deployed-sha
mkdir -p /var/lib/jobradar
cd "$APP"

# If the configured branch was deleted (for example a merged feature branch), follow main instead.
# Git runs as the owner of the checkout (root would refuse it as "dubious ownership").
git_() { sudo -u ubuntu git -C "$APP" "$@"; }

if ! git_ ls-remote --exit-code --heads origin "$BRANCH" >/dev/null 2>&1; then
  BRANCH=main
fi

api="https://api.github.com/repos/$REPO/actions/workflows/images.yml/runs?branch=$BRANCH&status=success&per_page=1"
sha="$(curl -fsS --max-time 20 -H 'Accept: application/vnd.github+json' "$api" | jq -r '.workflow_runs[0].head_sha // empty')"
if [[ -z "$sha" ]]; then
  echo "update: no successful image build found for $BRANCH yet"
  exit 0
fi

if [[ "${1:-}" != "--force" && -f "$STATE" && "$(cat "$STATE")" == "$sha" ]]; then
  exit 0
fi

echo "update: deploying $BRANCH at ${sha::7}"
git_ fetch --quiet --depth 20 origin "$BRANCH"
git_ checkout --quiet --force "$sha"
# New variables added to .env.example get their generated secrets; existing values are kept.
sudo -u ubuntu bash deploy/scripts/init-env.sh >/dev/null

compose=(docker compose --env-file .env -f deploy/compose/compose.yml --profile edge)
export TAG="${sha::7}"
"${compose[@]}" pull --quiet
"${compose[@]}" up -d --no-build --remove-orphans
docker image prune -f >/dev/null

echo "$sha" > "$STATE"
echo "update: running ${sha::7}"
