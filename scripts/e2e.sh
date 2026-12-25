#!/usr/bin/env bash
# Run the Playwright E2E smoke flow (docs/functional-design.md §8 items 1–5) against the real
# memory-profile backend. Starts the backend and both Vite dev servers when they are not already
# reachable; stops only what it started. Screenshots are written to e2e/artifacts/.
#
# Prerequisites: `pnpm install`, `pnpm exec playwright install chromium` (use `--with-deps` on Linux).
# Defaults to the ports whitelisted by gateway CORS (5173/5174); if you already run dev servers on
# those ports, stop them first (mock-mode servers would intercept API calls).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

SAAS_PORT="${E2E_SAAS_PORT:-5174}"
ADMIN_PORT="${E2E_ADMIN_PORT:-5173}"
SAAS_URL="${E2E_SAAS_URL:-http://localhost:${SAAS_PORT}}"
ADMIN_URL="${E2E_ADMIN_URL:-http://localhost:${ADMIN_PORT}}"
LOG_DIR="$ROOT/.data/logs"
mkdir -p "$LOG_DIR" "$ROOT/e2e/artifacts"

started_backend=0
pids=()

cleanup() {
  for pid in "${pids[@]:-}"; do
    if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
      wait "$pid" 2>/dev/null || true
    fi
  done
  if [ "$started_backend" = "1" ]; then
    "$ROOT/scripts/backend-down.sh" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

wait_for() { # name url
  local name="$1" url="$2"
  for _ in $(seq 1 60); do
    if curl -fsS -o /dev/null "$url" 2>/dev/null; then
      return 0
    fi
    sleep 1
  done
  echo "e2e: $name did not become ready at $url" >&2
  return 1
}

if ! curl -fsS -o /dev/null "http://localhost:8080/actuator/health" 2>/dev/null; then
  echo "e2e: starting backend services (memory profile)..."
  "$ROOT/scripts/backend-up.sh"
  started_backend=1
fi

if ! curl -fsS -o /dev/null "$SAAS_URL" 2>/dev/null; then
  echo "e2e: starting SaaS dev server on :$SAAS_PORT..."
  VITE_MOCK=false pnpm --filter saas exec vite --port "$SAAS_PORT" --strictPort \
    >"$LOG_DIR/e2e-saas.log" 2>&1 &
  pids+=("$!")
fi

if ! curl -fsS -o /dev/null "$ADMIN_URL" 2>/dev/null; then
  echo "e2e: starting admin dev server on :$ADMIN_PORT..."
  VITE_MOCK=false pnpm --filter admin exec vite --port "$ADMIN_PORT" --strictPort \
    >"$LOG_DIR/e2e-admin.log" 2>&1 &
  pids+=("$!")
fi

wait_for "SaaS dev server" "$SAAS_URL"
wait_for "admin dev server" "$ADMIN_URL"

E2E_SAAS_URL="$SAAS_URL" E2E_ADMIN_URL="$ADMIN_URL" \
  pnpm exec playwright test --config e2e/playwright.config.ts "$@"
