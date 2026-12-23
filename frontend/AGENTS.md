# Frontend (React 18 · TypeScript · Vite)

## Layout
```
frontend/
├── admin/   # 系统管理后台：React + Semi Design (@douyinfe/semi-ui)
└── saas/    # SaaS 云服务：React + shadcn/ui (Radix) + Tailwind + TanStack Table + MapLibre GL + ECharts
```

## Conventions
- TypeScript strict; path alias `@/`; ESLint + Prettier.
- API calls only via `packages/api-client` (generated from `contracts/openapi`); never hand-write fetch DTOs.
- Server state: TanStack Query; UI state: Zustand. Forms: react-hook-form + zod.
- Units: display NM / kg / ft / kt / min with suffix; time in UTC (`YYYY-MM-DD HH:mm UTC`).
- Permissions: hide menus/buttons per matrix in `docs/functional-design.md` §1.3; backend still enforces.
- Design tokens: `saas` uses `src/styles/tokens.css`; `admin` uses Semi theme tokens. No magic colors.
- Tests: Vitest + Testing Library (critical flows); Playwright E2E for demo acceptance.
- Imports between `admin` and `saas` are forbidden — shared code goes to `packages/`.

## Skills
Installed in `frontend/.claude/skills/` (canonical copies in `.agents/skills/`):
- `vercel-react-best-practices` — React performance patterns
- `vercel-composition-patterns` — compound components / composition
- `frontend-design` — distinctive visual design guidance
