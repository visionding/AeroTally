#!/usr/bin/env bash
# Stop hook entry: delegate to the shared verify-fast script.
exec "$(cd "$(dirname "$0")/.." && pwd)/verify-fast.sh"
