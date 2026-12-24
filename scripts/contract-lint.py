#!/usr/bin/env python3
"""Offline OpenAPI contract lint + breaking-change check.

Usage:
  python3 scripts/contract-lint.py [contract.yaml ...]
  (no args -> lint all contracts/openapi/*.yaml|yml)

Exit codes: 0 = OK, 2 = violations (usable directly as a blocking hook).
Requires PyYAML (available on the dev machine and CI via pip).
"""
from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

try:
    import yaml
except ImportError:
    print("contract-lint: PyYAML is required (python3 -m pip install pyyaml)", file=sys.stderr)
    sys.exit(2)

ROOT = Path(__file__).resolve().parent.parent
METHODS = ("get", "put", "post", "delete", "options", "head", "patch", "trace")
STATUS_RE = re.compile(r"^(default|[1-5](\d\d|XX))$")


def is_success(code) -> bool:
    # 2xx responses carry the result; 3xx is valid for redirect-only operations (e.g. OIDC callbacks).
    return str(code).startswith(("2", "3"))


def collect_ops(doc: dict):
    ops = {}
    paths = doc.get("paths") if isinstance(doc, dict) else None
    if not isinstance(paths, dict):
        return ops
    for p, item in paths.items():
        if not isinstance(item, dict):
            continue
        for method in METHODS:
            op = item.get(method)
            if isinstance(op, dict):
                ops[(method.upper(), str(p))] = op
    return ops


def display_path(path: Path) -> str:
    try:
        return str(path.resolve().relative_to(ROOT))
    except Exception:
        return str(path)


def validate_doc(path: Path, doc, op_ids: dict, errors: list):
    rel = display_path(path)
    if not isinstance(doc, dict):
        errors.append(f"{rel}: root must be a mapping")
        return
    api = doc.get("openapi")
    if not (isinstance(api, str) and api.startswith("3.")):
        errors.append(f"{rel}: missing/invalid 'openapi' (expect 3.x)")
    info = doc.get("info")
    if not isinstance(info, dict) or not info.get("title") or not info.get("version"):
        errors.append(f"{rel}: 'info.title' and 'info.version' are required")
    paths = doc.get("paths")
    if not isinstance(paths, dict):
        errors.append(f"{rel}: 'paths' mapping is required")
        return
    for p, item in paths.items():
        if not str(p).startswith("/"):
            errors.append(f"{rel}: path '{p}' must start with '/'")
        if not isinstance(item, dict):
            errors.append(f"{rel}: path '{p}' item must be a mapping")
            continue
        for method in METHODS:
            op = item.get(method)
            if not isinstance(op, dict):
                continue
            where = f"{method.upper()} {p}"
            oid = op.get("operationId")
            if not isinstance(oid, str) or not oid.strip():
                errors.append(f"{rel}: {where}: missing operationId")
            elif oid in op_ids:
                errors.append(f"{rel}: {where}: duplicate operationId '{oid}' (also in {op_ids[oid]})")
            else:
                op_ids[oid] = rel
            responses = op.get("responses")
            if not isinstance(responses, dict) or not responses:
                errors.append(f"{rel}: {where}: 'responses' is required")
                continue
            for code in responses:
                if not STATUS_RE.match(str(code)):
                    errors.append(f"{rel}: {where}: invalid response code '{code}'")
            if not any(is_success(c) for c in responses):
                errors.append(f"{rel}: {where}: at least one 2xx response is required")


def git_head_doc(path: Path):
    """Return the parsed HEAD version if path is tracked in this repository."""
    try:
        rel = path.resolve().relative_to(ROOT)
    except Exception:
        return None
    try:
        r = subprocess.run(
            ["git", "-C", str(ROOT), "show", f"HEAD:{rel.as_posix()}"],
            capture_output=True, text=True, timeout=5,
        )
    except Exception:
        return None
    if r.returncode != 0 or not r.stdout.strip():
        return None
    try:
        return yaml.safe_load(r.stdout)
    except Exception:
        return None


def check_breaking(path: Path, doc, errors: list):
    old = git_head_doc(path)
    if not isinstance(old, dict) or not isinstance(doc, dict):
        return
    rel = display_path(path)
    old_ops, new_ops = collect_ops(old), collect_ops(doc)
    for key in sorted(set(old_ops) - set(new_ops)):
        errors.append(f"{rel}: BREAKING: removed operation {key[0]} {key[1]}")
    for key in sorted(set(old_ops) & set(new_ops)):
        old_resp = old_ops[key].get("responses") or {}
        new_resp = new_ops[key].get("responses") or {}
        for code in sorted(set(old_resp) - set(new_resp)):
            if is_success(code):
                errors.append(f"{rel}: BREAKING: removed response {code} from {key[0]} {key[1]}")


def main(argv):
    if len(argv) > 1:
        files = [Path(a) for a in argv[1:]]
    else:
        base = ROOT / "contracts" / "openapi"
        files = sorted(
            p for p in base.glob("*")
            if p.suffix in (".yaml", ".yml") and p.is_file()
        ) if base.is_dir() else []
    if not files:
        print("contract-lint: no OpenAPI contract files yet")
        return 0

    errors = []
    op_ids = {}
    ok_files = 0
    for path in files:
        if not path.is_file():
            errors.append(f"{path}: file not found")
            continue
        try:
            doc = yaml.safe_load(path.read_text(encoding="utf-8"))
        except yaml.YAMLError as e:
            mark = getattr(e, "problem_mark", None)
            loc = f" (line {mark.line + 1}, col {mark.column + 1})" if mark else ""
            errors.append(f"{display_path(path)}: YAML parse error{loc}: {getattr(e, 'problem', e)}")
            continue
        before = len(errors)
        validate_doc(path, doc, op_ids, errors)
        check_breaking(path, doc, errors)
        if len(errors) == before:
            ok_files += 1
            ops = len(collect_ops(doc)) if isinstance(doc, dict) else 0
            print(f"contract-lint: OK {display_path(path)} ({ops} operation(s))")

    if errors:
        for err in errors:
            print(f"contract-lint: ERROR {err}", file=sys.stderr)
        print(f"contract-lint: FAILED ({len(errors)} error(s))", file=sys.stderr)
        return 2
    print(f"contract-lint: OK ({ok_files} file(s))")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
