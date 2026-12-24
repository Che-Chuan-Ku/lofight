#!/bin/sh
# Prepares the environment for the official nginx entrypoint, which renders /etc/nginx/templates/*.template
# with envsubst. Unset or unrelated environment variables are ignored.
set -eu

HTML=/usr/share/nginx/html

export PORT="${PORT:-10000}"

# Upstream of DAYWAR ver.S, e.g. http://daywar-vers-xxxx:10000 (no path). Unset: nginx still boots and the game
# paths answer 503 (connection refused on a closed local port).
if [ -z "${VERS_UPSTREAM:-}" ]; then
  echo "entrypoint: VERS_UPSTREAM is not set; /vers/ and /api/ will answer 503" >&2
  VERS_UPSTREAM="http://127.0.0.1:9"
fi
export VERS_UPSTREAM="${VERS_UPSTREAM%/}"

# Upstream of DAYWAR ver.C (static pages only; its API is ver.S's). Unset: /verc/ answers 503.
if [ -z "${VERC_UPSTREAM:-}" ]; then
  echo "entrypoint: VERC_UPSTREAM is not set; /verc/ will answer 503" >&2
  VERC_UPSTREAM="http://127.0.0.1:9"
fi
export VERC_UPSTREAM="${VERC_UPSTREAM%/}"

# Upstream of the platform account service for /api/acct/. Local compose only: in production the edge gateway routes
# /api/acct/** straight to the account container and this nginx never sees those requests, so leave it unset there.
# Unset: /api/acct/ answers 503.
if [ -z "${ACCOUNT_UPSTREAM:-}" ]; then
  ACCOUNT_UPSTREAM="http://127.0.0.1:9"
fi
export ACCOUNT_UPSTREAM="${ACCOUNT_UPSTREAM%/}"

# nginx needs an explicit resolver for variable proxy_pass. Use the container's own nameserver (Render's private
# network DNS, Docker's 127.0.0.11 in compose); IPv6 addresses need brackets in nginx.
ns="$(awk '/^nameserver[ \t]/ { print $2; exit }' /etc/resolv.conf 2>/dev/null || true)"
[ -n "$ns" ] || ns="127.0.0.11"
case "$ns" in *:*) ns="[$ns]" ;; esac
export RESOLVER="$ns"

# ads.txt at the site root, only when a valid publisher id is set (same rules as games/vers/backend/docker-entrypoint.sh).
# AdSense writes the seller id without the ca- prefix; f08c47fec0942fa0 is Google's certification authority id.
publisher_id="$(printf '%s' "${ADSENSE_PUBLISHER_ID:-}" | tr -d '[:space:]')"
case "$publisher_id" in pub-*) publisher_id="ca-$publisher_id" ;; esac
case "$publisher_id" in
  "") ;;
  ca-pub-*[!0-9]*|ca-pub-)
    echo "entrypoint: ADSENSE_PUBLISHER_ID is not ca-pub-<digits>; ads.txt stays off" >&2
    publisher_id=""
    ;;
  ca-pub-*) ;;
  *)
    echo "entrypoint: ADSENSE_PUBLISHER_ID is not ca-pub-<digits>; ads.txt stays off" >&2
    publisher_id=""
    ;;
esac
if [ -n "$publisher_id" ]; then
  printf 'google.com, %s, DIRECT, f08c47fec0942fa0\n' "${publisher_id#ca-}" > "$HTML/ads.txt"
  echo "entrypoint: ads.txt written"
else
  rm -f "$HTML/ads.txt"
fi

# Login page: render the template with the runtime Google client id (same rules as the game's entrypoint). Empty or
# malformed: content="" and the page hides the Google button.
if [ -f /usr/share/nginx/login.html.template ]; then
  client_id="${GOOGLE_CLIENT_ID:-}"
  case "$client_id" in
    *[!A-Za-z0-9._-]*)
      echo "entrypoint: GOOGLE_CLIENT_ID has unexpected characters; Google sign-in stays hidden" >&2
      client_id=""
      ;;
  esac
  sed 's|<meta name="google-client-id" content="__GOOGLE_CLIENT_ID__">|<meta name="google-client-id" content="'"$client_id"'">|' \
    /usr/share/nginx/login.html.template > "$HTML/login.html"
  if [ -n "$client_id" ]; then
    echo "entrypoint: login.html rendered with GOOGLE_CLIENT_ID"
  else
    echo "entrypoint: login.html rendered without GOOGLE_CLIENT_ID (Google sign-in hidden)"
  fi
fi

echo "entrypoint: port=$PORT upstream=$VERS_UPSTREAM verc=$VERC_UPSTREAM account=$ACCOUNT_UPSTREAM resolver=$RESOLVER"
exec /docker-entrypoint.sh "$@"
