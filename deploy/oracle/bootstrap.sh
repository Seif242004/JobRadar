#!/usr/bin/env bash
# First boot of the Always Free VM, run once by cloud-init.yaml as root. Safe to run again.
# Installs Docker, opens 80/443, writes .env from /etc/jobradar/settings.env plus generated secrets,
# installs the auto-update timer and starts the stack. Log: /var/log/jobradar-bootstrap.log
set -euo pipefail

APP=/opt/jobradar
SETTINGS=/etc/jobradar/settings.env
# shellcheck source=/dev/null
. "$SETTINGS"
BRANCH="${BRANCH:-main}"

echo "== $(date -Is) bootstrap start"

# --- Packages ------------------------------------------------------------------------------------
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y docker.io docker-compose-v2 git jq curl openssl fail2ban unattended-upgrades \
  iptables-persistent
systemctl enable --now docker

# Small rotating container logs, so the boot volume never fills up.
mkdir -p /etc/docker
cat > /etc/docker/daemon.json <<'JSON'
{ "log-driver": "json-file", "log-opts": { "max-size": "20m", "max-file": "5" }, "live-restore": true }
JSON
systemctl restart docker

# 4 GB of swap absorbs start-up spikes when all services boot at once on 12 GB.
if ! grep -q /swapfile /proc/swaps; then
  fallocate -l 4G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# --- Firewall ------------------------------------------------------------------------------------
# Oracle's Ubuntu images reject everything but SSH in iptables; open 80 and 443 (once).
for port in 80 443; do
  iptables -C INPUT -p tcp -m state --state NEW --dport "$port" -j ACCEPT 2>/dev/null \
    || iptables -I INPUT 6 -p tcp -m state --state NEW --dport "$port" -j ACCEPT
done
netfilter-persistent save

# --- Public name ---------------------------------------------------------------------------------
if [[ -z "${DOMAIN:-}" ]]; then
  ip=""
  for url in https://checkip.amazonaws.com https://api.ipify.org https://ifconfig.me/ip; do
    ip="$(curl -fsS --max-time 10 "$url" | tr -d '[:space:]')" && [[ "$ip" =~ ^[0-9.]+$ ]] && break
    ip=""
  done
  [[ -n "$ip" ]] || { echo "bootstrap: could not find the public IP" >&2; exit 1; }
  # sslip.io answers <a-b-c-d>.sslip.io with a.b.c.d, so Caddy can get a real certificate for it.
  DOMAIN="${ip//./-}.sslip.io"
fi
echo "bootstrap: public name is https://$DOMAIN"
echo "$DOMAIN" > /etc/jobradar/domain

# --- .env ----------------------------------------------------------------------------------------
chown -R ubuntu:ubuntu "$APP"
sudo -u ubuntu bash "$APP/deploy/scripts/init-env.sh"
{
  echo ""
  echo "# Set by deploy/oracle/bootstrap.sh (later lines win)"
  echo "SPRING_PROFILES_ACTIVE=prod"
  echo "JOBRADAR_DOMAIN=$DOMAIN"
  echo "FRONTEND_URL=https://$DOMAIN"
  echo "GOOGLE_REDIRECT_URI=https://$DOMAIN/api/applications/gmail/callback"
  # Caddy needs a contact address for Let's Encrypt; fall back to the admin email.
  acme="${ACME_EMAIL:-}"
  [[ "$acme" == "you@example.com" || -z "$acme" ]] && acme="${ADMIN_EMAIL:-}"
  [[ "$acme" == "you@example.com" || -z "$acme" ]] && acme="admin@$DOMAIN"
  echo "ACME_EMAIL=$acme"
  echo "INGESTION_SCHEDULING_ENABLED=true"
  [[ "${ADMIN_EMAIL:-}" != "you@example.com" && -n "${ADMIN_EMAIL:-}" ]] && echo "JOBRADAR_ADMIN_EMAIL=$ADMIN_EMAIL"
  [[ "${ADMIN_PASSWORD:-}" != change-me* && -n "${ADMIN_PASSWORD:-}" ]] && echo "JOBRADAR_ADMIN_PASSWORD=$ADMIN_PASSWORD"
  for key in GEMINI_API_KEY GROQ_API_KEY JSEARCH_API_KEY; do
    [[ -n "${!key:-}" ]] && echo "$key=${!key}"
  done
  true
} >> "$APP/.env"
chmod 600 "$APP/.env"
chown ubuntu:ubuntu "$APP/.env"

# --- Auto-update timer ---------------------------------------------------------------------------
install -m 0644 "$APP/deploy/oracle/jobradar-update.service" /etc/systemd/system/
install -m 0644 "$APP/deploy/oracle/jobradar-update.timer" /etc/systemd/system/
systemctl daemon-reload
systemctl enable jobradar-update.timer

# Nightly database dump, 7 days kept on the VM.
cat > /etc/cron.d/jobradar-backup <<'CRON'
30 3 * * * root mkdir -p /var/backups/jobradar && docker exec jobradar-postgres-1 pg_dumpall -U postgres | gzip > /var/backups/jobradar/pg-$(date +\%F).sql.gz && find /var/backups/jobradar -name 'pg-*.sql.gz' -mtime +7 -delete
CRON

# --- First start ---------------------------------------------------------------------------------
bash "$APP/deploy/oracle/update.sh" --force
systemctl start jobradar-update.timer
echo "== $(date -Is) bootstrap done: https://$DOMAIN"
