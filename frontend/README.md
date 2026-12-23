# Frontend — AeroTally

React 18 · TypeScript · Vite. Two apps live here, sharing skills and workspace tooling.

| Path | App | UI stack | Dev port |
| --- | --- | --- | --- |
| `admin/` | 系统管理后台 | React + Semi Design (`@douyinfe/semi-ui`) | 5173 |
| `saas/` | SaaS 云服务 | React + shadcn/ui (Radix) + Tailwind CSS + TanStack Table + MapLibre GL + ECharts | 5174 |

- Workspace packages: `../packages/api-client` (generated from `../contracts/openapi`).
- Page/field/API specs: `../docs/functional-design.md`.
- Agent conventions: `AGENTS.md` (this folder).
- Skills: `.claude/skills/` (+ `.agents/skills/` canonical, `skills-lock.json`).
