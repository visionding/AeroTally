#!/usr/bin/env bash
# Fast, change-scoped verification (Stop hook / pre-commit / CI).
# Budget: < 60s, deterministic, offline.
# M0: repo hygiene + contract lint. M1+ checks activate once backend/frontend code exists.
set -eo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# The project targets Java 21; on macOS the default JDK may be newer.
if [ -z "${JAVA_HOME:-}" ] && [ "$(uname -s)" = "Darwin" ] && [ -x /usr/libexec/java_home ]; then
  if jdk21="$(/usr/libexec/java_home -v 21 2>/dev/null)"; then
    export JAVA_HOME="$jdk21"
  fi
fi

fail=0
note() { printf 'verify-fast: %s\n' "$*"; }
bad() {
  printf 'verify-fast: FAIL: %s\n' "$*" >&2
  fail=1
}

# --- 1) repo hygiene (always) --------------------------------------------
for s in scripts/*.sh scripts/hooks/*.sh; do
  [ -f "$s" ] || continue
  if ! bash -n "$s" 2>/dev/null; then bad "shell syntax: $s"; fi
done

if ! python3 - "$ROOT" <<'PY'
import json, sys
from pathlib import Path
import yaml

root = Path(sys.argv[1])
problems = []
for rel in (".claude/settings.json", "package.json"):
    p = root / rel
    if p.exists():
        try:
            json.loads(p.read_text(encoding="utf-8"))
        except Exception as e:
            problems.append(f"invalid JSON {rel}: {e}")
for rel in ("docker-compose.yml", ".github/workflows/ci.yml", "pnpm-workspace.yaml"):
    p = root / rel
    if p.exists():
        try:
            yaml.safe_load(p.read_text(encoding="utf-8"))
        except Exception as e:
            problems.append(f"invalid YAML {rel}: {e}")
for rel in ("backend/skills-lock.json", "frontend/skills-lock.json"):
    p = root / rel
    if p.exists():
        try:
            d = json.loads(p.read_text(encoding="utf-8"))
            if not d.get("skills"):
                problems.append(f"{rel}: no skills recorded")
        except Exception as e:
            problems.append(f"invalid {rel}: {e}")
for problem in problems:
    print(f"verify-fast: FAIL: {problem}", file=sys.stderr)
sys.exit(1 if problems else 0)
PY
then
  fail=1
fi

for d in backend frontend; do
  [ -d "$d/.claude/skills" ] || continue
  for link in "$d"/.claude/skills/*; do
    [ -L "$link" ] || continue
    if [ ! -e "$link" ]; then bad "broken skill symlink: $link"; fi
  done
done

# --- 2) OpenAPI contracts (when present) --------------------------------
contract_count=0
for f in contracts/openapi/*.yaml contracts/openapi/*.yml; do
  [ -f "$f" ] || continue
  contract_count=$((contract_count + 1))
done
if [ "$contract_count" -gt 0 ]; then
  if ! python3 scripts/contract-lint.py; then bad "contract lint"; fi
else
  note "contract-lint skipped (no contracts yet)"
fi

# --- 3) changed files (empty when not a git repo) -----------------------
changed=()
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  while IFS= read -r f; do
    [ -n "$f" ] && changed+=("$f")
  done < <(
    {
      git diff --name-only HEAD 2>/dev/null || git diff --name-only
      git ls-files --others --exclude-standard 2>/dev/null
    } | sort -u
  )
fi

# --- 4) backend: affected Maven modules (M1+) ----------------------------
if [ -x backend/mvnw ] && [ -f backend/pom.xml ] && [ ${#changed[@]} -gt 0 ]; then
  be_changed=""
  for f in "${changed[@]}"; do
    case "$f" in backend/*) be_changed="$be_changed"$'\n'"$f" ;; esac
  done
  if [ -n "$be_changed" ]; then
    modules="$(printf '%s\n' "$be_changed" | awk -F/ '
      $1 == "backend" && ($2 == "common" || $2 == "services") && NF >= 4 { print $1"/"$2"/"$3 }
      $1 == "backend" && $2 == "gateway-service" && NF >= 3 { print "backend/gateway-service" }
    ' | sort -u || true)"
    if [ -n "$modules" ]; then
      pl="$(printf '%s\n' "$modules" | sed 's#^backend/##' | paste -sd, -)"
      note "backend compile: -pl $pl"
      if ! (cd backend && ./mvnw -q -pl "$pl" -am -DskipTests compile); then bad "backend compile ($pl)"; fi
      run_tests=0
      if [ "${VERIFY_FAST_TEST:-0}" = "1" ]; then run_tests=1; fi
      if grep -Eq '(Test|IT)\.java$' <<<"$be_changed"; then run_tests=1; fi
      if [ "$run_tests" = "1" ]; then
        note "backend tests: -pl $pl"
        if ! (cd backend && ./mvnw -q -pl "$pl" -am test); then bad "backend tests ($pl)"; fi
      fi
    fi
  fi
fi

# --- 5) frontend: affected apps (M1+) ------------------------------------
if [ -d frontend ] && [ ${#changed[@]} -gt 0 ]; then
  if [ ! -d packages/api-client/src/generated ] && [ -x node_modules/.bin/orval ]; then
    note "api-client generated code missing; running contract:gen"
    if ! pnpm --filter @aerotally/api-client generate >/dev/null; then bad "contract:gen"; fi
  fi
  for app in admin saas; do
    appdir="frontend/$app"
    [ -f "$appdir/package.json" ] || continue
    app_changed=""
    for f in "${changed[@]}"; do
      case "$f" in "frontend/$app"/*) app_changed="$app_changed"$'\n'"$f" ;; esac
    done
    [ -n "$app_changed" ] || continue
    if [ -x "$ROOT/node_modules/.bin/eslint" ]; then
      lint_files="$(grep -E '\.(ts|tsx|js|jsx)$' <<<"$app_changed" | grep -v '/public/mockServiceWorker\.js$' || true)"
      if [ -n "$lint_files" ]; then
        note "eslint: $app"
        # shellcheck disable=SC2086
        if ! "$ROOT/node_modules/.bin/eslint" $lint_files; then bad "eslint ($app)"; fi
      fi
    fi
    if [ -x "$ROOT/node_modules/.bin/tsc" ] && [ -f "$appdir/tsconfig.json" ]; then
      note "tsc: $app"
      if ! (cd "$appdir" && "$ROOT/node_modules/.bin/tsc" --noEmit -p tsconfig.json); then bad "tsc ($app)"; fi
    fi
    if [ -x "$ROOT/node_modules/.bin/vitest" ] && grep -Eq '\.(test|spec)\.(ts|tsx)$' <<<"$app_changed"; then
      note "vitest: $app"
      if ! (cd "$appdir" && "$ROOT/node_modules/.bin/vitest" run); then bad "vitest ($app)"; fi
    fi
  done
fi

# --- 6) summary ----------------------------------------------------------
if [ "$fail" -ne 0 ]; then
  printf 'verify-fast: FAILED (see errors above)\n' >&2
  exit 1
fi
note "OK"
