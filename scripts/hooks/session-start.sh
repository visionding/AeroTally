#!/usr/bin/env bash
# SessionStart: print compact project/toolchain context. Never blocks (always exit 0).
set -u

cat >/dev/null 2>&1 || true
root="${CLAUDE_PROJECT_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
cd "$root" 2>/dev/null || true

java_line="$(java -version 2>&1 | head -1 || true)"
node_v="$(node -v 2>/dev/null || true)"
pnpm_v="$(pnpm -v 2>/dev/null | tail -1 || true)"
docker_v="$(docker --version 2>/dev/null | head -1 || true)"
branch="$(git rev-parse --abbrev-ref HEAD 2>/dev/null || true)"
changed="$(git status --porcelain 2>/dev/null | wc -l | tr -d ' ' || true)"

skills_project="$(find .claude/skills -mindepth 1 -maxdepth 1 -type d -exec basename {} \; 2>/dev/null | sort | tr '\n' ' ' | sed 's/ $//' || true)"
skills_backend="$(find backend/.agents/skills -mindepth 1 -maxdepth 1 -type d -exec basename {} \; 2>/dev/null | sort | tr '\n' ' ' | sed 's/ $//' || true)"
skills_frontend="$(find frontend/.agents/skills -mindepth 1 -maxdepth 1 -type d -exec basename {} \; 2>/dev/null | sort | tr '\n' ' ' | sed 's/ $//' || true)"

echo "[AeroTally] session context"
echo "- root: $root"
echo "- git: branch=${branch:-no-git}, changed=${changed:-0}"
echo "- java: ${java_line:-missing}"
echo "- node: ${node_v:-missing} | pnpm: ${pnpm_v:-missing} | docker: ${docker_v:-missing}"
echo "- skills/project: ${skills_project:-none}"
echo "- workflow skills: review=code-review | bug=diagnosing-bugs | pr=pr | refactor=improve-codebase-architecture | tdd=tdd"
echo "- skills/backend: ${skills_backend:-none}"
echo "- skills/frontend: ${skills_frontend:-none}"
if [ -f .env.local ]; then
  echo "- env: .env.local present"
else
  echo "- env: .env.local missing (cp .env.example .env.local)"
fi
echo "- commands: make up | make verify-fast | make test-hooks | make contract-check"
exit 0
