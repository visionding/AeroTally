#!/usr/bin/env bash
# PreToolUse(Bash): block risky commands and append a redacted audit log entry.
# Hook protocol: JSON on stdin; exit 0 = allow, exit 2 = block (stderr shown to agent).
set -eo pipefail

payload="$(cat || true)"
cmd=""
if command -v jq >/dev/null 2>&1; then
  cmd="$(printf '%s' "$payload" | jq -r '.tool_input.command // empty' 2>/dev/null || true)"
else
  cmd="$(printf '%s' "$payload" | python3 -c 'import json,sys
try: print(json.load(sys.stdin).get("tool_input",{}).get("command",""))
except Exception: pass' 2>/dev/null || true)"
fi
[ -z "$cmd" ] && exit 0

root="${CLAUDE_PROJECT_DIR:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"
audit_file="${HARNESS_AUDIT_LOG:-$root/.harness/audit.log}"

redact() {
  python3 -c '
import re, sys
s = sys.stdin.read()
s = re.sub(r"(?i)(authorization\s*[:=]\s*)(bearer\s+)?[^\s,;]+", r"\1\2***REDACTED***", s)
s = re.sub(r"(?i)((?:token|password|passwd|secret|api[_-]?key)[A-Za-z0-9_-]*\s*[:=]\s*)[^\s,;]+", r"\1***REDACTED***", s)
s = re.sub(r"(?i)(bearer\s+)[A-Za-z0-9._-]+", r"\1***REDACTED***", s)
s = re.sub(r"(https?://)[^/@\s]+@", r"\1***@", s)
sys.stdout.write(s)
'
}

audit_block() {
  mkdir -p "$(dirname "$audit_file")" 2>/dev/null || true
  local ts rcmd
  ts="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  rcmd="$(printf '%s' "$cmd" | redact | tr '\n' ' ' | cut -c1-800)"
  printf '%s\tBLOCK\t%s\t%s\n' "$ts" "$1" "$rcmd" >>"$audit_file" 2>/dev/null || true
}

reasons=()
check() {
  if grep -Eqi -- "$1" <<<"$cmd"; then
    reasons+=("$2")
  fi
}

# --- destructive filesystem ---
check '(^|[;&|[:space:]])rm[[:space:]]+-[A-Za-z]*[rR][A-Za-z]*f[A-Za-z]*[[:space:]]+(/|/\*)([[:space:]]|$)' 'recursive delete of root'
check '(^|[;&|[:space:]])rm[[:space:]]+-[A-Za-z]*f[A-Za-z]*[rR][A-Za-z]*[[:space:]]+(/|/\*)([[:space:]]|$)' 'recursive delete of root'
check 'rm[[:space:]]+-[A-Za-z]*[rR][A-Za-z]*f[A-Za-z]*[[:space:]]+\.git([[:space:]/]|$)' 'delete .git directory'
check '(^|[;&|[:space:]])dd[[:space:]].*of=/dev/' 'dd to block device'
check '(^|[;&|[:space:]])mkfs(\.[a-z0-9]+)?([[:space:]]|$)' 'mkfs'
check 'chmod[[:space:]]+-R[[:space:]]+777([[:space:]]|$)' 'chmod -R 777'

# --- destructive git operations ---
check 'git[[:space:]]+push.*(--force|--force-with-lease|[[:space:]]-f([[:space:]]|$))' 'git push --force'
check 'git[[:space:]]+commit.*--no-verify' 'git commit --no-verify'
check 'git[[:space:]]+commit.*[[:space:]]-n([[:space:]]|$)' 'git commit -n (no-verify)'
check 'git[[:space:]]+push.*--no-verify' 'git push --no-verify'
check 'git[[:space:]]+reset[[:space:]]+--hard' 'git reset --hard'
check 'git[[:space:]]+clean[[:space:]].*-[A-Za-z]*f' 'git clean -f'

if grep -Eqi 'git[[:space:]]+push' <<<"$cmd"; then
  if grep -Eqi '(^|[^[:alnum:]_-])(main|master|develop)([^[:alnum:]_-]|$)' <<<"$cmd"; then
    reasons+=('git push to protected branch (main/master/develop)')
  else
    cur="$(git -C "$root" symbolic-ref --short -q HEAD 2>/dev/null || true)"
    if [ "$cur" = "main" ] || [ "$cur" = "master" ] || [ "$cur" = "develop" ]; then
      reasons+=("git push while on protected branch ($cur)")
    fi
  fi
fi

# --- commit message convention ---
if grep -Eq 'git[[:space:]].*commit([[:space:]]|$)' <<<"$cmd"; then
  commit_error=""
  if ! commit_error="$(python3 - "$cmd" <<'PY'
import re
import sys

cmd = sys.argv[1]
if re.search(r'(^|\s)--no-edit(\s|$)', cmd):
    sys.exit(0)

message = None
heredoc = re.search(r"<<-?\s*'?\"?([A-Za-z0-9_]+)'?\"?\s*\n(.*?)\n\1(?:\s|\)|$)", cmd, re.S)
if heredoc:
    message = heredoc.group(2)
else:
    parts = re.findall(
        r"(?:^|\s)(?:-[A-Za-z]*m|--message)(?:=|\s+)(?:\"((?:[^\"\\]|\\.)*)\"|'((?:[^'\\]|\\.)*)'|([^\s]+))",
        cmd,
    )
    for quoted, single, bare in parts:
        value = quoted or single or bare
        value = value.replace("\\n", "\n").replace('\\"', '"').replace("\\'", "'")
        if value:
            message = value if message is None else message + "\n" + value

if not message:
    sys.exit(0)

subject = next((line.strip() for line in message.splitlines() if line.strip()), "")
allowed_scopes = {
    "gateway", "iam", "navdata", "aero-info", "flightplan", "common",
    "admin", "saas", "contracts", "infra", "docs",
}
allowed_types = {
    "feat", "fix", "docs", "refactor", "test", "perf", "build", "ci", "chore", "revert",
}
match = re.match(r"^([a-z]+)(?:\(([a-z0-9-]+)\))?(!)?: (.+)$", subject)
if not match:
    print("commit message must match '<type>(<scope>): <subject>' (e.g. 'feat(iam): add login')")
    sys.exit(1)
commit_type, scope = match.group(1), match.group(2)
if commit_type not in allowed_types:
    print(f"commit type '{commit_type}' is not allowed; use one of: {', '.join(sorted(allowed_types))}")
    sys.exit(1)
if scope and scope not in allowed_scopes:
    print(f"commit scope '{scope}' is not allowed; use one of: {', '.join(sorted(allowed_scopes))}")
    sys.exit(1)
if commit_type in {"feat", "fix"} and not scope:
    print(f"commit type '{commit_type}' requires a scope from: {', '.join(sorted(allowed_scopes))}")
    sys.exit(1)
PY
)"; then
    reasons+=("${commit_error:-invalid commit message}")
  fi
fi

# --- build / release / deploy ---
check '(^|[;&|[:space:]])(\./)?mvnw?[[:space:]].*(deploy|release:perform|release:prepare)' 'maven deploy/release'
check '(^|[;&|[:space:]])(docker|podman)[[:space:]]+push([[:space:]]|$)' 'image push'
check '(^|[;&|[:space:]])(npm|pnpm|yarn)[[:space:]]+publish([[:space:]]|$)' 'package publish'
check '(^|[;&|[:space:]])helm[[:space:]]+(install|upgrade|uninstall|rollback|delete|push)([[:space:]]|$)' 'helm deploy'
check '(^|[;&|[:space:]])kubectl[[:space:]]+(apply|create|delete|patch|replace|edit|scale|rollout|drain|cordon)([[:space:]]|$)' 'kubectl mutating command'
check '(^|[;&|[:space:]])terraform[[:space:]]+(apply|destroy)([[:space:]]|$)' 'terraform apply/destroy'

# --- remote code execution / DB destruction / privilege escalation ---
check '(^|[;&|[:space:]])(curl|wget|fetch)[^|]*\|[[:space:]]*(sudo[[:space:]]+)?(sh|bash|zsh|fish|python[0-9.]*)([[:space:]]|$)' 'pipe download to shell'
check '(^|[;&|[:space:]])(psql|mysql|mariadb|sqlite3|clickhouse-client|mongosh|mongo)[[:space:]].*(drop|truncate)[[:space:]]+(database|schema|table|collection)' 'destructive SQL via client'
check '(^|[;&|[:space:]])flyway[[:space:]]+clean([[:space:]]|$)' 'flyway clean'
check '(^|[;&|[:space:]])sudo[[:space:]]' 'sudo'

if [ ${#reasons[@]} -eq 0 ]; then
  exit 0
fi

reason="$(printf '%s; ' "${reasons[@]}")"
reason="${reason%; }"
audit_block "$reason"

printf 'Blocked by guard-bash: %s\n' "$reason" >&2
printf 'Command: %s\n' "$(printf '%s' "$cmd" | tr '\n' ' ' | cut -c1-300)" >&2
printf 'Run it manually outside the agent if intentionally needed.\n' >&2
exit 2
