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
- Project-only skills: `.claude/skills/` (flightplan-domain, new-api-endpoint, … — to be added).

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
