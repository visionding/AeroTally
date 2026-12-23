# Frontend — AeroTally

React 18 · TypeScript · Vite. Two apps live here, sharing skills and workspace tooling.

| Path | App | UI stack | Dev port |
| --- | --- | --- | --- |
| `admin/` | 系统管理后台 | React + Semi Design (`@douyinfe/semi-ui`) | 5173 |
| `saas/` | SaaS 云服务 | React + shadcn/ui (Radix) + Tailwind CSS + TanStack Table + MapLibre GL + ECharts | 5174 |

## Local dev

```bash
pnpm contract:gen     # required once; also run after contracts/openapi changes
pnpm dev:admin        # http://localhost:5173
pnpm dev:saas         # http://localhost:5174
```

MSW is enabled by default (`VITE_MOCK=true`, handlers generated from the OpenAPI contracts + `fixtures/auth/demo-accounts.json`). Set `VITE_MOCK=false` to use the local gateway at `http://localhost:8080`.

- Workspace packages: `../packages/api-client` (generated from `../contracts/openapi`).
- Page/field/API specs: `../docs/functional-design.md`.
- Agent conventions: `AGENTS.md` (this folder).
- Skills: `.claude/skills/` (+ `.agents/skills/` canonical, `skills-lock.json`).
