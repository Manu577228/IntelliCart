#!/usr/bin/env bash
# Read-only smoke checks for a deployed synthetic IntelliCart preview.
set -euo pipefail
if [[ $# -ne 2 ]]; then
  echo "Usage: bash docs/deployment/hosted-smoke.sh https://APP.vercel.app https://API.onrender.com" >&2
  exit 2
fi
web="${1%/}"
api="${2%/}"
for origin in "$web" "$api"; do
  if [[ ! "$origin" =~ ^https://[A-Za-z0-9.-]+$ ]]; then
    echo "Provide HTTPS origins only (no paths, queries or credentials)." >&2
    exit 2
  fi
done
echo "Checking backend health..."
curl --fail --silent --show-error --retry 2 --max-time 20 "$api/actuator/health" |
  grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"' || { echo "Backend unhealthy" >&2; exit 1; }
echo "Checking Vercel frontend..."
curl --fail --silent --show-error --max-time 20 "$web/" |
  grep -qi '<html' || { echo "Frontend returned non-HTML" >&2; exit 1; }
echo "Checking same-origin API rewrite..."
curl --fail --silent --show-error --max-time 20 "$web/api/demo/dashboard" |
  grep -q '"householdName"' || { echo "API proxy failed" >&2; exit 1; }
echo "Checking SPA deep-link fallback..."
curl --fail --silent --show-error --max-time 20 "$web/app" |
  grep -qi '<html' || { echo "Nested route failed" >&2; exit 1; }
echo "HTTP checks passed. Now verify CSRF, cookies, sessions, responsive UI and simulated cart in a browser."
