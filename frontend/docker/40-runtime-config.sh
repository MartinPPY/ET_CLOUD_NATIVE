#!/bin/sh
# Writes /config.js from environment variables so the same image works in every environment
# (local, Swarm in AWS). Only public, non-secret values belong here: the SPA is a public client.
set -eu

TARGET=/usr/share/nginx/html/config.js

json_escape() {
  printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

{
  echo "window.__APP_CONFIG__ = {"
  for key in VITE_AUTH_MODE VITE_API_MODE VITE_ENTRA_CLIENT_ID VITE_ENTRA_TENANT_ID \
             VITE_ENTRA_REDIRECT_URI VITE_ENTRA_POST_LOGOUT_REDIRECT_URI VITE_API_SCOPES VITE_API_BASE_URL; do
    eval "value=\${$key:-}"
    if [ -n "$value" ]; then
      echo "  \"$key\": \"$(json_escape "$value")\","
    fi
  done
  echo "};"
} > "$TARGET"

echo "runtime-config: wrote $TARGET"
