#!/usr/bin/env bash
# Stop services started by scripts/backend-up.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="$ROOT/.data/run"

for name in iam gateway navdata aeroinfo flightplan; do
  pidfile="$RUN_DIR/$name.pid"
  if [ ! -f "$pidfile" ]; then
    continue
  fi
  pid="$(cat "$pidfile")"
  if kill -0 "$pid" 2>/dev/null; then
    kill "$pid" 2>/dev/null || true
    for _ in $(seq 1 20); do
      kill -0 "$pid" 2>/dev/null || break
      sleep 0.5
    done
    if kill -0 "$pid" 2>/dev/null; then
      kill -9 "$pid" 2>/dev/null || true
    fi
    echo "backend-down: stopped $name (pid $pid)"
  fi
  rm -f "$pidfile"
done
