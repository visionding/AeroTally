#!/usr/bin/env bash
# PostToolUse(Edit|Write|MultiEdit): lint OpenAPI contracts after edits.
# Silent no-op for non-contract files so it can be attached to the generic edit matcher.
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

script_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
project_root="${CLAUDE_PROJECT_DIR:-$script_root}"

case "$path" in
*.yaml | *.yml) ;;
*) exit 0 ;;
esac

# Normalize to an absolute path under the project root.
case "$path" in
"$project_root"/*) ;;
contracts/openapi/*) path="$project_root/$path" ;;
*) exit 0 ;;
esac
case "$path" in
"$project_root"/contracts/openapi/*) ;;
*) exit 0 ;;
esac
[ -f "$path" ] || exit 0

if ! command -v python3 >/dev/null 2>&1; then
  printf 'contract-check: python3 not found; skipped\n' >&2
  exit 0
fi

exec python3 "$script_root/scripts/contract-lint.py" "$path"
