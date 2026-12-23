# 航筹 AeroTally

计算机飞行计划系统（Computer Flight Plan System）Demo 项目。

- 中文名：航筹
- 英文名：AeroTally
- 工程名：`aero-tally`

## 文档

- [项目设计文档](docs/project-design.md)（v1.3）
- [功能设计](docs/functional-design.md)（v1.1）
- [后端详细设计](docs/backend-design.md)（v1.2）

## Monorepo 结构

```text
AeroTally/
├── AGENTS.md / CLAUDE.md          # 根级 AI 代理约定
├── backend/                       # Java 21 + Spring Boot 3.3 + Maven 多模块
│   ├── AGENTS.md / README.md
│   ├── .agents/skills/            # Java skills（canonical）
│   ├── .claude/skills/            # 软链 → .agents/skills（Claude Code）
│   ├── skills-lock.json
│   ├── common/{common-core, common-security, common-test}/
│   ├── gateway-service/
│   └── services/{iam-service, navdata-service, aero-info-service, flightplan-service}/
├── frontend/                      # React + TypeScript + Vite
│   ├── AGENTS.md / README.md
│   ├── .agents/skills/            # React/设计 skills（canonical）
│   ├── .claude/skills/            # 软链 → .agents/skills（Claude Code）
│   ├── skills-lock.json
│   ├── admin/                     # 系统管理后台：React + Semi Design
│   └── saas/                      # SaaS 云服务：React + shadcn/ui + Tailwind + MapLibre + ECharts
├── contracts/openapi/             # OpenAPI 契约（契约先行）
├── packages/api-client/           # 由契约生成的 TS Client
├── fixtures/                      # 前后端共享 seed / mock 数据
├── scripts/                       # hooks + verify-fast
├── .claude/                       # settings.json（hooks）+ 项目级 skills/commands
├── docs/
├── docker-compose.yml             # PostgreSQL / Redis / RocketMQ / Nacos
├── Makefile
└── pnpm-workspace.yaml
```

## 已安装 Skills

| 位置 | Skill | 来源 |
| --- | --- | --- |
| `backend/` | `java-spring-boot` | `pluginagentmarketplace/custom-plugin-java` |
| `backend/` | `java-testing` | `pluginagentmarketplace/custom-plugin-java` |
| `backend/` | `java-microservices` | `pluginagentmarketplace/custom-plugin-java` |
| `frontend/` | `vercel-react-best-practices` | `vercel-labs/agent-skills` |
| `frontend/` | `vercel-composition-patterns` | `vercel-labs/agent-skills` |
| `frontend/` | `frontend-design` | `anthropics/skills` |

每个目录下：`.agents/skills/<name>` 为实体（Codex 通用），`.claude/skills/<name>` 为指向它的符号链接（Claude Code），`skills-lock.json` 记录来源与哈希。

## 技术栈

- 后端：Java 21 / Spring Boot 3.3 / Spring Cloud 2023 / Maven；PostgreSQL 16 + PostGIS、Redis 7、RocketMQ 5、Nacos 2
- 系统管理后台：React + Semi Design（抖音/字节系 UI）
- SaaS 云服务：React + shadcn/ui（Radix）+ Tailwind CSS + TanStack Table + MapLibre GL + ECharts
- 工程：pnpm workspace、契约优先（OpenAPI）、Claude Code / Codex hooks + skills

## 快速开始（M0 骨架）

```bash
make up            # 启动 PostgreSQL / Redis / RocketMQ / Nacos
make verify-fast   # 仓库卫生 + 契约 lint + 变更范围检查骨架
make test-hooks    # hooks 冒烟测试（52 条用例）
make help          # 查看全部目标
```
