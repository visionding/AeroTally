# Backend — AeroTally

Java 21 · Spring Boot 3.3 · Maven multi-module · RocketMQ + PostgreSQL/PostGIS + Redis + Nacos.

## Modules

| Path | Service | Port | DB |
| --- | --- | --- | --- |
| `gateway-service/` | Spring Cloud Gateway | 8080 | — |
| `services/iam-service/` | IAM / tenants / subscriptions | 8081 | `at_iam` |
| `services/navdata-service/` | Airports / airways / aircraft types / fuel policies / AIRAC | 8082 | `at_navdata` |
| `services/aero-info-service/` | 航行情报与气象聚合（weather/ + notam/ 子模块） | 8083 | `at_aero` |
| `services/flightplan-service/` | Flight plan engine | 8084 | `at_flightplan` |
| `common/common-core/` | Shared error model, tenant context, utils | — | — |
| `common/common-security/` | JWT resource-server helpers | — | — |
| `common/common-test/` | Testcontainers / fixtures base | — | — |

- Architecture & APIs: `../docs/project-design.md`, `../docs/functional-design.md`, `../docs/backend-design.md`
- Agent conventions: `AGENTS.md` (this folder)
- Skills: `.claude/skills/` (+ `.agents/skills/` canonical, `skills-lock.json`)
