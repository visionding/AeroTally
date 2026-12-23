# AeroTally — Agent Guide

Monorepo: `backend/` (Java 21 + Maven) · `frontend/admin` (React + Semi Design) · `frontend/saas` (React + shadcn/ui + Radix + Tailwind) · `contracts/` (OpenAPI) · `packages/api-client` · `docs/`

## Commands
- `make up` / `make down` — real local deps for default profile (PostgreSQL, Redis, RocketMQ, Nacos); memory profile needs none
- `make bootstrap` — install JS deps + `pnpm contract:gen`
- `make backend-up` / `make backend-down` — build/run/stop all 5 services (default `memory`: H2 + in-process cache/MQ)
- `make verify-fast` — quick checks on changed files
- `make test-hooks` — smoke-test all project hooks
- `make verify` — full checks (CI equivalent)
- `pnpm contract:gen` — regenerate TS client + MSW from `contracts/openapi`
- `./mvnw -pl <module> test` — single-module backend tests (after backend scaffold)
- `pnpm --filter <app> dev` — run admin or saas dev server

## Must-know
- API changes start in `contracts/openapi/*.yaml`; never hand-edit generated code.
- Units: NM / kg / ft / kt / min / UTC. Calculations use `BigDecimal`.
- Multi-tenant: every business table has `tenant_id`; queries go through tenant interceptor. No cross-service DB access.
- New API: auth + validation + error code + integration test + contract update.
- Demo data is NOT airworthiness data; result payloads carry `DEMO_DATA_NOT_FOR_DISPATCH`.
- Hook blocks/audit: `.harness/audit.log` (redacted, gitignored); hooks run only in Claude Code sessions started at this repo root.
- Java skills: `backend/.claude/skills/` (java-spring-boot, java-testing, java-microservices).
- React skills: `frontend/.claude/skills/` (vercel-react-best-practices, vercel-composition-patterns, frontend-design).
- Project workflow skills: `.claude/skills/` (Matt Pocock engineering skills; see `skills-lock.json`).

## Workflow skills
- 代码/分支/PR 审查 → `code-review`
- 定位 bug / 性能回归 → `diagnosing-bugs`
- 编写 PR 说明 → `pr`
- 架构重构 / 模块深化 → `improve-codebase-architecture`（搭配 `codebase-design` 词汇）
- 测试先行 / bug 回归 → `tdd`
- 术语表与 ADR → `domain-modeling`
- 首次使用前可运行 `setup-matt-pocock-skills` 配置 issue tracker 与领域文档约定。

## Commit conventions
- 格式：`<type>(<scope>): <subject>`，祈使句、英文小写开头、结尾不加句号；破坏性变更在 type/scope 后加 `!` 并在正文说明。
- 允许的 type：`feat`、`fix`、`docs`、`refactor`、`test`、`perf`、`build`、`ci`、`chore`、`revert`。
- `feat` / `fix` 必须填写 scope，且只能使用下表 scope；禁止省略、自造或在同一提交混用多个 scope。其他 type 如填写 scope 也必须来自下表。
- 一次提交聚焦一个 scope；跨模块改动按模块拆分为多个提交。共享后端改动用 `common`，仓库级脚本/配置用 `infra`，文档用 `docs`。

| scope | 对应模块 / 范围 |
| --- | --- |
| `gateway` | `backend/gateway-service`：路由、鉴权入口、CORS、限流 |
| `iam` | `backend/services/iam-service`：认证、租户、角色权限、订阅 |
| `navdata` | `backend/services/navdata-service`：机场/航路/机型/燃油政策/AIRAC |
| `aero-info` | `backend/services/aero-info-service`：气象与 NOTAM |
| `flightplan` | `backend/services/flightplan-service`：飞行计划、计算、机队、OFP |
| `common` | `backend/common/*`：公共库、安全、测试基座 |
| `admin` | `frontend/admin`：系统管理后台 |
| `saas` | `frontend/saas`：SaaS 云服务前端 |
| `contracts` | `contracts/openapi`、`packages/api-client`：契约及生成客户端/Mock |
| `infra` | 构建/运行/CI/hooks/脚本/根配置（`scripts/`、`.github/`、`Makefile`、`docker-compose.yml` 等） |
| `docs` | `docs/`、`README.md`、`AGENTS.md` 及设计说明 |

## Git workflow
- 采用 Git Flow：`develop` 为默认集成分支；`main` 仅保存最新已发布的生产代码，只接受 `release/*`、`hotfix/*` 合并并打版本 tag。
- 分支流转：
  - `feature/<topic>`、`fix/<topic>`、`chore/<topic>`：从 `develop` 拉出，PR 合回 `develop`。
  - `release/<version>`：从 `develop` 拉出，验收通过后同时合并到 `main` 与 `develop`，并在 `main` 打 tag。
  - `hotfix/<topic>`：从 `main` 拉出，修复后同时合并到 `main` 与 `develop`。
- 禁止直接 push `main` / `develop`，必须通过 PR 合并；合并前通过 `make verify-fast` 与 CI。
- PR 合并统一使用 **Rebase and merge**（`gh pr merge --rebase`），本地维护可用 `git merge --ff-only`；禁止创建 merge commit 或使用 squash merge，保持 `develop` 线性历史。
- 新功能分支以 `develop` 为基线；仓库尚未创建 `develop` 时，先由维护者创建并设为 GitHub 默认分支。

## Do not
- Do not share databases or entities across services.
- Do not bypass hooks (`--no-verify`) without stating why.
- Do not add long-form docs that restate these rules; update `docs/` instead.

## Where to look
- Architecture: `docs/project-design.md`
- Feature/page/API specs: `docs/functional-design.md`
- Backend implementation: `docs/backend-design.md`
- Backend conventions: `backend/AGENTS.md`
- Frontend conventions: `frontend/AGENTS.md`
