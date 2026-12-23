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

## Local run

```bash
# from repo root (memory profile: H2 in-memory DB + in-process cache/MQ, no external deps)
make backend-up              # services on 8080-8084
make backend-down

# with real PostgreSQL/Redis/RocketMQ (after `make up`), including demo seed
SPRING_PROFILES_ACTIVE=demo make backend-up
# production-like schema only (no demo credentials): base profile / SPRING_PROFILES_ACTIVE=default
```

Health: `GET http://localhost:808{0..4}/actuator/health`. Demo accounts are documented in the root `README.md`.

- Architecture & APIs: `../docs/project-design.md`, `../docs/functional-design.md`, `../docs/backend-design.md`
- Agent conventions: `AGENTS.md` (this folder)
- Skills: `.claude/skills/` (+ `.agents/skills/` canonical, `skills-lock.json`)
