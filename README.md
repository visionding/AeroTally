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
│   ├── admin/                     # 系统管理后台：React + Semi Design（5173）
│   └── saas/                      # SaaS 云服务：React + shadcn/ui + Tailwind + MapLibre + ECharts（5174）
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

## 快速开始（M1 骨架与契约）

环境要求：JDK 21、Node 20+、pnpm 10。默认本地 `memory` profile 不需要 Docker、PostgreSQL、Redis 或 RocketMQ。

```bash
make bootstrap          # 安装前端依赖，并由 OpenAPI 契约生成 TS Client 与 MSW Mock
make backend-up         # 构建并后台启动 5 个后端服务（8080–8084，H2 内存库 + 内存缓存/MQ）
pnpm dev:admin          # 系统管理后台 http://localhost:5173
pnpm dev:saas           # SaaS 云服务 http://localhost:5174
make verify-fast        # 仓库卫生 + 契约 lint + 变更范围编译/lint/测试
make test-hooks         # hooks 冒烟测试
make verify             # 全量本地校验（等价 CI）
make e2e                # Playwright E2E 冒烟（真实 memory 后端，截图输出到 e2e/artifacts/）
make backend-down       # 停止后端服务
```

需要真实 PostgreSQL / Redis / RocketMQ / Nacos 时：

```bash
make up                                   # 启动 local dependencies（首次初始化 4 个服务库）
SPRING_PROFILES_ACTIVE=demo make backend-up   # 真实依赖 + 演示账号 seed（db/demo-migration）
make down
```

说明：

- 前端默认启用 MSW（`VITE_MOCK=true`），不启动后端也能基于契约 Mock 开发；连接真实后端时设置 `VITE_MOCK=false`（Vite 将 `/api` 代理到 `http://localhost:8080`）。
- `make backend-up` 默认启用 Spring `memory` profile：IAM 使用 H2 内存数据库（`db/migration-h2` schema + `db/demo-migration-h2` demo seed），认证临时状态（吊销集合、租户选择令牌、登录失败计数）使用进程内实现，MQ 使用进程内发布器；无需启动 PostgreSQL / Redis / RocketMQ。
- memory profile 仅适合单实例本地开发：H2 数据与内存状态随重启丢失并重新 seed；网关与 IAM 进程间不共享吊销集合，退出后的 access token 仍会在剩余 TTL（默认 15 分钟）内有效。
- 真实依赖下，`demo` profile 在 PostgreSQL 上追加 `db/demo-migration` 的演示账号与数据；默认 profile（不启用 `demo`）只执行 `db/migration` schema，不写入任何演示凭据，用于生产/联调（PostgreSQL + PostGIS / Redis / RocketMQ，保留 JSONB 语义）。
- 登录限流同时按 email+IP 与账号（email）计数；IAM 仅信任 `aerotally.auth.trusted-proxies`（环境变量 `AUTH_TRUSTED_PROXIES`，默认本机回环地址）转发的 `X-Forwarded-For` 最后一跳，网关也会用实际对端地址覆盖客户端传入的转发头。
- `make backend-up` 默认 `AUTH_COOKIE_SECURE=false` 以便本地 HTTP 调试；非本地环境请使用 HTTPS 并保持 `true`。
- `admin` 与 `saas` 均支持登录、多租户选择（`multi@demo.aero`）、刷新会话与退出登录；健康检查见各服务 `GET /actuator/health`。
- 企业 SSO（OIDC 授权码 + PKCE）为可选能力：在 `aerotally.iam.sso.providers[]` 配置 Provider（`code`/`name`/`issuer`/`authorization-endpoint`/`token-endpoint`/`jwks-uri`/`client-id`/`client-secret` 等），回调地址默认 `SSO_CALLBACK_BASE_URL`（默认 `http://localhost:8080`）+ `/api/v1/auth/sso/{code}/callback`，前端回调页由 `SSO_SUCCESS_URL`/`SSO_FAILURE_URL` 指定；`providers` 为空时登录页不显示 SSO 入口。SSO 不自动开户，已验证邮箱需对应启用中的本地账号。
- 订阅页提供**演示级**套餐目录与订单（创建演示订单 → 模拟支付 → 立即切换租户套餐），不接入任何真实支付渠道；租户管理员需要 `subscription:manage` 权限。
- 默认 profile 下如本机 PostgreSQL/Redis 不在默认端口，可在执行 `make backend-up` 时传入 `POSTGRES_PORT=... REDIS_PORT=...`。
- E2E 首次运行前执行 `pnpm exec playwright install chromium`（Linux 可加 `--with-deps`）；`make e2e` 会自动启动/复用 `memory` 后端与 5173/5174 开发服务器（`VITE_MOCK=false`），如端口已被 Mock 模式 dev server 占用请先停止。

### 演示账号（仅本地 Mock / Demo Seed，非签派依据）

| 账号 | 密码 | 角色 / 租户 |
| --- | --- | --- |
| `admin@aerotally.dev` | `Admin@1234` | 平台管理员 |
| `admin@demo.aero` | `Demo@1234` | 租户管理员 · `demo` |
| `dispatcher@demo.aero` | `Demo@1234` | 签派员 · `demo` |
| `viewer@demo.aero` | `Demo@1234` | 只读成员 · `demo` |
| `multi@demo.aero` | `Demo@1234` | 多租户：`demo`（签派员）/ `north`（只读成员） |

`POST /api/v1/auth/login` 响应、错误模型（`{code, message, details, traceId}`）、刷新 Cookie 与租户选择契约见 `contracts/openapi/iam.yaml`。
