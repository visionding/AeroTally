# Backend (Java 21 · Spring Boot 3.3 · Maven multi-module)

## Layout
```
backend/
├── common/{common-core,common-security,common-test}
├── gateway-service/         # Spring Cloud Gateway (WebFlux)
└── services/{iam-service,navdata-service,aero-info-service,flightplan-service}
```

## Conventions
- Package root `com.aerotally`; modules map to services and databases (`at_*`).
- DTOs: Java records + Jakarta Validation; MapStruct for entity mapping.
- Persistence: MyBatis-Plus + Flyway; one database per service; `tenant_id` on all tenant tables.
- Events: transactional outbox → RocketMQ (`rocketmq-spring-boot-starter`); idempotent consumers (`eventId`).
- `aero-info-service` aggregates weather + NOTAM but keeps `weather/` and `notam/` submodules isolated (tables, cache keys, sync jobs, MQ topics).
- Error model: `{code, message, details, traceId}`; error codes from `docs/functional-design.md` §7.5.
- Tests: JUnit 5 + AssertJ + Testcontainers; ArchUnit for boundaries; no cross-service DB access.
- Contracts: implement generated server interfaces from `contracts/openapi/*.yaml`; do not hand-write conflicting DTOs.

## Skills
Installed in `backend/.claude/skills/` (canonical copies in `.agents/skills/`):
- `java-spring-boot` — REST, Security, Data, Actuator
- `java-testing` — JUnit 5, Mockito, Testcontainers, TDD
- `java-microservices` — service boundaries, resilience, messaging
