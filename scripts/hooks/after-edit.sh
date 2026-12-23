#!/usr/bin/env bash
# PostToolUse(Edit|Write): best-effort formatter for the edited file.
# Silent no-op until the corresponding toolchain is wired (M1).
set -euo pipefail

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
[ -f "$path" ] || exit 0

root="${CLAUDE_PROJECT_DIR:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"

case "$path" in
*.java)
  if [ -x "$root/backend/mvnw" ] && [ -f "$root/backend/pom.xml" ]; then
    (cd "$root/backend" && ./mvnw -q spotless:apply >/dev/null 2>&1) || true
  fi
  ;;
*.ts | *.tsx | *.js | *.jsx | *.json | *.css | *.md)
  if [ -x "$root/node_modules/.bin/prettier" ]; then
    "$root/node_modules/.bin/prettier" --write "$path" >/dev/null 2>&1 || true
  elif command -v pnpm >/dev/null 2>&1 && [ -f "$root/package.json" ]; then
    (cd "$root" && pnpm exec prettier --write "$path" >/dev/null 2>&1) || true
  fi
  ;;
esac
exit 0
