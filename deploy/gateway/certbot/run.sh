#!/bin/sh
# Certificate sidecar. Every minute: read the host list the gateway publishes (/state/domains.txt) and request a
# certificate (HTTP-01 through the gateway's /.well-known/acme-challenge/) for each host that has none. Twice a day:
# renew. Certificates are copied to /certs/<host>/ readable by the gateway's non-root user.
# A failed host is retried only after RETRY_SECONDS, so a host whose DNS is not ready cannot burn the Let's Encrypt
# rate limit (5 failed validations per host per hour).
set -u
RETRY_SECONDS="${RETRY_SECONDS:-1800}"
GATEWAY_UID="${GATEWAY_UID:-1654}"
EMAIL_ARGS="--register-unsafely-without-email"
[ -n "${ACME_EMAIL:-}" ] && EMAIL_ARGS="-m ${ACME_EMAIL} --no-eff-email"
STAGING=""
[ "${ACME_STAGING:-false}" = "true" ] && STAGING="--staging"

publish() {
  for live in /etc/letsencrypt/live/*/; do
    [ -f "${live}fullchain.pem" ] || continue
    host="$(basename "$live")"
    mkdir -p "/certs/$host"
    if ! cmp -s "${live}fullchain.pem" "/certs/$host/fullchain.pem" 2>/dev/null; then
      cp -L "${live}privkey.pem" "/certs/$host/privkey.pem.tmp" && chmod 600 "/certs/$host/privkey.pem.tmp" \
        && chown "$GATEWAY_UID" "/certs/$host/privkey.pem.tmp" && mv "/certs/$host/privkey.pem.tmp" "/certs/$host/privkey.pem"
      cp -L "${live}fullchain.pem" "/certs/$host/fullchain.pem.tmp" && chmod 644 "/certs/$host/fullchain.pem.tmp" \
        && mv "/certs/$host/fullchain.pem.tmp" "/certs/$host/fullchain.pem"
      echo "certbot-sidecar: published certificate for $host"
    fi
  done
}

mkdir -p /state/retry
last_renew=0
while true; do
  now="$(date +%s)"
  if [ -f /state/domains.txt ]; then
    while IFS= read -r host; do
      [ -n "$host" ] || continue
      [ -f "/etc/letsencrypt/live/$host/fullchain.pem" ] && continue
      stamp="/state/retry/$host"
      if [ -f "$stamp" ] && [ $((now - $(cat "$stamp"))) -lt "$RETRY_SECONDS" ]; then continue; fi
      echo "certbot-sidecar: requesting certificate for $host"
      # shellcheck disable=SC2086
      if certbot certonly --webroot -w /acme -d "$host" --cert-name "$host" --non-interactive --agree-tos \
           $EMAIL_ARGS $STAGING --keep-until-expiring; then
        rm -f "$stamp"
      else
        echo "$now" > "$stamp"
        echo "certbot-sidecar: FAILED for $host; next try in ${RETRY_SECONDS}s" >&2
      fi
    done < /state/domains.txt
  fi
  if [ $((now - last_renew)) -ge 43200 ]; then
    certbot renew --non-interactive --quiet || echo "certbot-sidecar: renew reported errors" >&2
    last_renew="$now"
  fi
  publish
  sleep 60
done
