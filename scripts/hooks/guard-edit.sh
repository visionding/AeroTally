#!/usr/bin/env bash
# PreToolUse(Edit|Write|MultiEdit): protect secrets, generated files, lockfiles, prod configs.
set -eo pipefail

payload="$(cat || true)"
path=""
if command -v jq >/dev/null 2>&1; then
  path="$(printf '%s' "$payload" | jq -r '.tool_input.file_path // empty' 2>/dev/null || true)"
else
  path="$(printf '%s' "$payload" | python3 -c 'import json,sys
try: print(json.load(sys.stdin).get("tool_input",{}).get("file_path",""))
except Exception: pass' 2>/dev/null || true)"
fi
[ -z "$path" ] && exit 0

root="${CLAUDE_PROJECT_DIR:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"
audit_file="${HARNESS_AUDIT_LOG:-$root/.harness/audit.log}"
audit_block() {
  mkdir -p "$(dirname "$audit_file")" 2>/dev/null || true
  printf '%s\tBLOCK_EDIT\t%s\t%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$1" "$path" >>"$audit_file" 2>/dev/null || true
}

base="$(basename "$path")"
reason=""

case "$base" in
.env | .env.local | *.local.env | *.pem | *.key | *.p12 | *.pfx | id_rsa | id_ed25519)
  reason="protected secret/key file"
  ;;
esac
case "$path" in
*/secrets/* | secrets/*)
  reason="secrets/ directory"
  ;;
*/packages/api-client/src/generated/* | packages/api-client/src/generated/*)
  reason="generated API client (run: pnpm contract:gen)"
  ;;
*/.harness/* | .harness/*)
  reason="harness audit/runtime data"
  ;;
*application-prod.yml | *application-prod.yaml | *application-prod.properties | *application-production.yml | *application-production.yaml | *application-production.properties)
  reason="production application config"
  ;;
esac
case "$base" in
pnpm-lock.yaml | package-lock.json | yarn.lock)
  reason="lockfile (edit package.json and run package manager instead)"
  ;;
.env.example)
  : # explicitly allowed
  ;;
.env.*)
  [ -z "$reason" ] && reason="protected env file"
  ;;
esac

if [ -z "$reason" ]; then
  exit 0
fi

audit_block "$reason"
printf 'Blocked edit of protected file: %s (%s)\n' "$path" "$reason" >&2
printf 'Edit the source of truth (e.g. .env.example, package.json, contracts/openapi) and regenerate instead.\n' >&2
exit 2
