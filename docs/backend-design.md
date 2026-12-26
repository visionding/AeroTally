# 航筹 AeroTally · 后端详细设计（Backend Design）

| 项 | 内容 |
| --- | --- |
| 对应主文档 | `docs/project-design.md` v1.3 |
| 版本 | v1.2 |
| 日期 | 2026-12 |
| 范围 | 后端依赖清单、身份认证、数据同步（NOTAM/气象）、数据存储、高并发计划计算、RocketMQ 落地 |

> **定位**：把主设计文档 §4–§6 的架构决策落成可实施的后端方案。示例版本以 **Spring Boot 3.3.x / Spring Cloud 2023.0.x / Spring Cloud Alibaba 2023.0.x** 为基线；能由 BOM 管理的交给 BOM，不能的显式锁版本，落地前在 M1 验证。

---

## 1. 后端依赖清单

### 1.1 版本基线

- **Java 21 LTS**；Maven 3.9 多模块（`backend/pom.xml` 为 parent）。
- `spring-boot-dependencies` 3.3.x、`spring-cloud-dependencies` 2023.0.3+（该火车从 2023.0.2 起兼容 Boot 3.3）。
- `spring-cloud-alibaba-dependencies` 2023.x 的官方矩阵是 Boot 3.2.x。M1 必须单独验证 Nacos discovery/config。验证失败则把 Boot 降到 3.2.12+，SCA 用 2023.0.1.x，业务代码保持不变。在验证通过前，不把「Boot 3.3 + SCA 2023.0.x」写成已经对齐的 BOM。
- 第三方（MyBatis-Plus、SpringDoc、ShedLock、MapStruct、Resilience4j、RocketMQ starter 等）显式锁版本；禁止 SNAPSHOT。
- CI 增加依赖漏洞扫描（Trivy 或 OWASP Dependency-Check）与依赖更新（Renovate/Dependabot）。

### 1.2 依赖清单（按领域）

| 领域 | 依赖（`groupId:artifactId`） | 用途 / 落点 |
| --- | --- | --- |
| 基础 / 构建 | `org.springframework.boot:spring-boot-starter-parent`、`org.springframework.cloud:spring-cloud-dependencies`、`com.alibaba.cloud:spring-cloud-alibaba-dependencies` | 版本基线（BOM） |
| Web | `spring-boot-starter-web`（业务服务，Servlet/虚拟线程）、`spring-cloud-starter-gateway`（网关，WebFlux） | REST 与路由 |
| 校验 | `spring-boot-starter-validation` | Jakarta Validation，请求体/参数校验 |
| 契约实现 | `org.openapitools:openapi-generator-maven-plugin:7.x` | 由 `contracts/openapi/*.yaml` 生成服务端接口与 DTO（`interfaceOnly` + `delegatePattern`） |
| API 文档 | `org.springdoc:springdoc-openapi-starter-webmvc-ui:2.x`（网关用 `-webflux-ui`） | 聚合 OpenAPI 文档 |
| 安全 | `spring-boot-starter-security`、`spring-boot-starter-oauth2-resource-server`（含 `oauth2-jose` / Nimbus JOSE）、`spring-security-crypto` | 认证/鉴权、JWT 验签、BCrypt/Argon2 |
| 安全（可选） | `spring-boot-starter-oauth2-authorization-server` | 需要标准 OAuth2/OIDC 时替代自签 JWT |
| 持久层 | `org.postgresql:postgresql`（runtime）、`com.baomidou:mybatis-plus-spring-boot3-starter:3.5.x`、`com.baomidou:mybatis-plus-jsqlparser`（3.5.9+ 拆分包） | JDBC、ORM、租户/分页插件 |
| 迁移 | `org.flywaydb:flyway-core` + `org.flywaydb:flyway-database-postgresql` | 每服务独立 Flyway 迁移 |
| Redis | `spring-boot-starter-data-redis` + `org.apache.commons:commons-pool2`（Lettuce）；网关用 `spring-boot-starter-data-redis-reactive`；`org.redisson:redisson-spring-boot-starter:3.x` | 缓存、计数、限流、单飞/分布式锁 |
| 本地缓存 | `spring-boot-starter-cache`、`com.github.ben-manes.caffeine:caffeine` | 导航数据快照、单飞 future |
| 消息 | `org.apache.rocketmq:rocketmq-spring-boot-starter:2.3.6`（可选 `rocketmq-v5-client-spring-boot-starter` + Proxy） | Outbox 中继、异步计算任务、审计/计量事件 |
| 调度 / 锁 | `net.javacrumbs.shedlock:shedlock-spring` + `shedlock-provider-jdbc-template` | 多实例下同步任务、Outbox 中继互斥 |
| 注册 / 配置 | `spring-cloud-starter-alibaba-nacos-discovery`、`spring-cloud-starter-alibaba-nacos-config` | Nacos 注册发现与配置中心 |
| 负载均衡 | `spring-cloud-starter-loadbalancer` | 服务间 `RestClient`/`WebClient` 负载均衡 |
| 服务调用 | Spring Framework 6.1 HTTP Interface（`@HttpExchange`）+ `RestClient` / `WebClient`；备选 `spring-cloud-starter-openfeign` | 声明式服务间客户端 |
| 韧性 | `io.github.resilience4j:resilience4j-spring-boot3`（CB/Retry/RateLimiter/Bulkhead/TimeLimiter），或 `spring-cloud-starter-circuitbreaker-resilience4j` | 容错、隔离、限流 |
| 地理 | PostGIS 3.4（SQL 层）；`org.locationtech.jts:jts-core`（可选，几何运算） | 机场/航路点空间查询 |
| 对象存储 | `io.minio:minio:8.x`（P1） | AIRAC 原始包、OFP PDF 缓存 |
| 导出 | `spring-boot-starter-thymeleaf` + `com.openhtmltopdf:openhtmltopdf-pdfbox` | OFP HTML/PDF 渲染 |
| 映射 | `org.mapstruct:mapstruct` + `org.mapstruct:mapstruct-processor:1.6.x`；`org.projectlombok:lombok` 可选（仅 `@Slf4j`） | DTO/Entity 转换、日志注解 |
| AOP | `spring-boot-starter-aop` | Resilience4j 注解、审计切面 |
| 观测 | `spring-boot-starter-actuator`、`io.micrometer:micrometer-registry-prometheus`、`io.micrometer:micrometer-tracing-bridge-otel`、`io.opentelemetry:opentelemetry-exporter-otlp`、`net.logstash.logback:logstash-logback-encoder` | 指标、链路、JSON 日志 |
| 测试 | `spring-boot-starter-test`、`spring-security-test`、Testcontainers（`junit-jupiter`、`postgresql`；RocketMQ/Redis 用 `GenericContainer`）、`org.wiremock:wiremock-standalone`、`com.tngtech.archunit:archunit-junit5` | 单测/集成/契约/架构守护 |
| 构建质量 | Spotless（palantir-java-format）、Checkstyle（精简）、JaCoCo、Surefire/Failsafe | 格式、质量门禁、覆盖率 |
| 压测（非应用依赖） | k6 或 Gatling | M5 容量与过载压测 |

### 1.3 明确不引入

- Spring Data JPA / Hibernate（与 MyBatis-Plus 二选一，统一 MyBatis-Plus）。
- Hibernate Spatial / 独立 GIS 服务（PostGIS + 原生 SQL 足够）。
- Elasticsearch（审计检索先用 PostgreSQL；P1 视数据量再评估）。
- 服务网格（Istio）、规则引擎（Drools）、Seata（本地事务 + outbox + 幂等替代）。
- 两套消息中间件（只用 RocketMQ，不与 Kafka 并跑）。
- SNAPSHOT 版本、未锁版本的 `latest`。

---

## 2. 身份认证与鉴权（IAM）

### 2.1 Token 模型

- **签名算法 RS256**：`iam-service` 持有私钥，通过 `/.well-known/jwks.json` 暴露公钥（`kid` 标识）；支持当前/下一把 key 双活轮换。
- **Access Token（JWT）**：15 分钟；无状态验签。
- **Refresh Token**：不透明随机串（≥ 256 bit），只在 `at_iam.refresh_token` 存 SHA-256 哈希；7 天；每次刷新**轮换**（旧 token 作废），带 `family_id`；检测到已用旧 token 被复用 → 撤销整个 family。
- **浏览器存储**：access 只在内存（Zustand/Context），refresh 放 `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` Cookie；前端 401 时静默调用 `/api/v1/auth/refresh`。

#### JWT claims

| claim | 说明 |
| --- | --- |
| `iss` | `at-iam`（签发方） |
| `aud` | `at-api`（受众） |
| `sub` | userId |
| `tenantId` / `tenantCode` | 当前租户（平台管理员可无） |
| `roles` | 角色码数组（`PLATFORM_ADMIN`、`TENANT_ADMIN`、`DISPATCHER`、`VIEWER`） |
| `permissions` | 权限码数组（演示阶段内嵌；权限多时改为 `permVer` + 缓存查询） |
| `isPlatformAdmin` | 平台管理员标记 |
| `jti` | 令牌唯一 ID（吊销用） |
| `ver` | 用户令牌版本（禁用/改密后递增） |
| `iat` / `exp` | 签发/过期时间（UTC） |

#### 租户选择凭证

登录命中多个成员且请求没有 `tenantCode` 时，不签发 access，也不写 refresh Cookie。响应为 200：`{ requiresTenantSelection: true, selectionToken, tenants[] }`。

- `selectionToken` 同样是 RS256 JWT，`aud=at-tenant-select`，有效期 5 分钟，claims 只有 `sub` 与可选成员列表，没有 `permissions`。
- `jti` 写入 Redis，TTL 5 分钟。`POST /api/v1/auth/select-tenant` 用 `Authorization: Bearer <selectionToken>` 提交 `membershipId`，成功后删除 `jti`（单次使用），再签发正常 access 与 refresh。
- 该凭证不能访问业务接口。过期或复用返回 401。

演示阶段权限码（完整清单与角色矩阵见 `docs/functional-design.md` §1）：`flightplan:read/create/update/delete/export`、`fleet:read/write`、`team:read/manage`、`subscription:read/manage`、`navdata:read/write`、`tenant:manage`、`audit:read`、`monitor:read`、`developer:manage`、`setting:manage`。平台管理员拥有管理侧全部权限，但不等于可绕过租户隔离（跨租户接口必须显式定义并审计）。

### 2.2 登录 / 刷新时序

```mermaid
sequenceDiagram
    actor U as 用户浏览器 (SPA)
    participant GW as gateway-service
    participant IAM as iam-service
    participant DB as at_iam (PostgreSQL)
    participant R as Redis
    U->>GW: POST /api/v1/auth/login {email, password, tenantCode}
    GW->>IAM: 转发（无鉴权）
    IAM->>R: 检查登录失败计数（email+IP）
    IAM->>DB: 查询用户、租户成员、角色/权限
    IAM->>IAM: BCrypt 校验（DelegatingPasswordEncoder）
    alt 校验成功
        IAM->>DB: 写入 refresh token 哈希（family_id, 7d）
        IAM-->>GW: access JWT (RS256, 15m) + Set-Cookie refresh (HttpOnly)
        GW-->>U: 200 {accessToken, expiresIn, me}
    else 失败
        IAM->>R: INCR 失败计数，超阈值锁定 15min
        IAM-->>U: 401 INVALID_CREDENTIALS
    end
    U->>GW: 后续请求 Authorization: Bearer <access>
    GW->>GW: NimbusJwtDecoder(JWKS) 验签 + iss/aud/exp + 限流 + 注入 X-Trace-Id
    GW->>IAM: 透传 Authorization
    IAM->>IAM: Resource Server 独立验签 + @PreAuthorize
```

### 2.3 网关与服务双重校验

- **网关**（`spring-cloud-starter-gateway` + `spring-boot-starter-oauth2-resource-server`）：统一验签、`iss/aud/exp` 校验、CORS、限流；**剥离客户端伪造的** `X-Tenant-Id` / `X-User-Id` / `X-Roles` 等身份头；注入 `X-Trace-Id`；`/internal/**` 对外一律 404/403。
- **业务服务**（每个都是 Resource Server）：独立校验 JWT（不信任网关转发的身份头）；`JwtAuthenticationConverter` 把 `roles/permissions` 映射为 `GrantedAuthority`；`@PreAuthorize("hasAuthority('flightplan:create')")`。
- **租户上下文**：`TenantContextFilter`（`OncePerRequestFilter`）从已验证 JWT 的 `tenantId` 建立 `TenantContext`（请求结束清理）；MyBatis-Plus `TenantLineInnerInterceptor` 自动给 SQL 追加 `tenant_id` 条件；跨租户访问返回 404，不泄露存在性。
- **JWT 解码配置**：`spring.security.oauth2.resourceserver.jwt.jwk-set-uri` 指向 iam 的 JWKS（内部地址）；Nimbus `RemoteJWKSet` 自动缓存与轮换刷新。

### 2.4 注销、禁用与风控

- **注销 / 吊销**：access 短 TTL 兜底；Redis 吊销集合 `auth:revoked:jti`（TTL = 剩余有效期），注销/强制下线写入 `jti`；用户禁用或改密时 `user_account.token_version++` 且删除全部 refresh，令牌内 `ver` 不符即拒。
- **登录防爆破**：Redis 计数（email+IP 与账号 email 两个维度，5 次失败锁 15 分钟，指数退避）；客户端 IP 只取可信代理转发的 `X-Forwarded-For` 最后一跳，网关以实际对端地址覆盖该头；审计 `login.success` / `login.failure`。
- **密码**：`DelegatingPasswordEncoder`（默认 BCrypt，可升级 Argon2）；注册/修改时做密码策略校验；日志中不打印口令/token。

### 2.5 API Key（P1，集成方调用）

- 头 `X-API-Key`；库中只存 SHA-256（`api_key.key_hash`），带 `tenant_id`、`name`、`scopes`、`expires_at`、`last_used_at`。
- 网关（或 iam 的 WebFilter）认证：Redis 缓存（miss 回源 DB）→ 构造 principal（tenantId + scopes）→ 走同一套 `AuthorizationManager`；仅允许 `/api/v1/**`，不能访问管理接口；按 key 单独限流。

### 2.6 演进路径

- 当前自签 RS256 + JWKS 已满足标准验证（资源服务只认 JWKS）。需要企业 SSO / OIDC 时，替换为 **Spring Authorization Server** 或 **Keycloak**，前端走 OIDC PKCE，资源服务只改 `jwk-set-uri`/`issuer`，业务代码不动。
- 服务间调用：用户请求透传用户 JWT；系统任务使用服务账号（`client_credentials` 或短期内部签名 token）+ 内网隔离；P2 可上 mTLS。

### 2.7 企业 SSO（OIDC Authorization Code + PKCE，P2）

- **配置**：`aerotally.iam.sso`（`SsoProperties`）；`providers[]` 为空时 `/api/v1/auth/sso/providers` 返回空列表，登录页不显示 SSO 入口。每个 Provider 配置 `code`、`name`、`issuer`、`authorization-endpoint`、`token-endpoint`、`jwks-uri`、`client-id`/`client-secret`（可选）、`scopes`、`redirect-uri`（缺省为 `callback-base-url + /api/v1/auth/sso/{code}/callback`）；`enabled=true` 且关键字段齐全才对外可见。
- **授权启动**：iam 生成 32 字节随机 `state` / `nonce` / `code_verifier`，计算 PKCE S256 `code_challenge`，将 `state → {providerCode, nonce, codeVerifier}` 一次性存入 `SsoFlowStore`（memory profile 进程内 TTL，默认 Redis key `iam:sso:state:*` 5 分钟），返回 `authorizationUrl` 交给浏览器跳转。
- **回调**：`GET /api/v1/auth/sso/{code}/callback` 校验并消费 `state`（必须匹配 Provider），用授权码 + `code_verifier` 调用 token endpoint，再以 Provider JWKS 验证 ID Token：签名、`iss`、`aud` 含 `client-id`、`nonce`、过期时间、`email_verified != false`、`email`/`sub` 非空。成功后生成一次性 `sso_ticket`（32 字节随机，单独存哈希/明文仅存于 `iam:sso:ticket:*`，TTL 2 分钟），写入 HttpOnly、SameSite=Lax、Path=`/api/v1/auth/sso` Cookie，302 到 `success-url`。
- **换取会话**：`POST /api/v1/auth/sso/exchange` 读取并消费 ticket Cookie，按已验证邮箱调用 `AuthService.ssoLogin`：仅匹配启用中的本地账号（不自动开户），复用密码登录的租户选择/多租户/refresh 轮换逻辑；登录审计附加 `authMethod=SSO` 与 `provider`，无可用账号记 `SSO_ACCOUNT_UNAVAILABLE` 并返回 403。
- **失败处理**：回调异常不返回 JSON，统一 302 到 `failure-url?ssoError=<code>`（`UNAUTHORIZED` / `FORBIDDEN` / `TENANT_DISABLED` / `SERVICE_UNAVAILABLE`），并清除 ticket Cookie；IAM `BearerTokenResolver` 与网关鉴权跳过 `/api/v1/auth/sso/**`，该组接口公开（由 state/ticket 单次校验保护）。

---

## 3. 数据同步（NOTAM 与气象）

### 3.1 集成边界

- **aero-info-service 是唯一外部数据边界**（防腐层），内部按 `weather/`（METAR/TAF/风温/SIGMET）与 `notam/`（NOTAM）两个子模块隔离（包、同步任务、表、缓存 key、MQ 主题各自独立）。`WeatherProvider` / `SigmetProvider` / `NotamProvider` SPI + 适配器实现（Mock、AWC/NOAA、FAA NOTAM、商业源）；业务服务只调用 aero-info-service 的内部批量接口，不直接触达外网。
- 归一化后的内部模型是唯一被计算引擎消费的形状；换供应商只改适配器。

### 3.2 同步方式与节奏

| 数据集 | 获取方式（主） | 周期 | Redis TTL | 存储 |
| --- | --- | --- | --- | --- |
| METAR | 批量拉取（站点集合/批量接口） | 10 min | 10–15 min | PG `weather_snapshot` + Redis |
| TAF | 批量拉取 | 30–60 min | 45 min | 同上 |
| SIGMET / AIRMET | 批量拉取 | 5 min | 5–10 min | PG `sigmet` + Redis |
| 风温剖面（WAFS/提供商 API） | 按 cycle 拉取（00/06/12/18Z） | 6 h | 对齐周期 | PG/对象存储 + 本地/Redis 网格缓存 |
| NOTAM | 增量游标分页 + 每日全量对账 | 15 min + 每日 | 15 min（且不超过有效期末） | PG `notam` + Redis |
| AIRAC 航行数据 | 管理后台上传/导入并发布 | 28 天 | 版本化（Caffeine L1 长驻） | `at_navdata` + MinIO（原始包） |

- 调度：`@Scheduled` + ShedLock（多 pod 仅一个执行），加随机抖动避免整点惊群。
- 按需补拉（cache miss + 过期）：请求路径触发单飞刷新（Redisson 锁 / 本地 single-flight），避免缓存击穿。
- 流式推送（P2）：若供应商提供 webhook/消息流（如 FAA SWIM MQ），增加推送适配器写入同一归一化表，并投递 RocketMQ `weather.updated` / `notam.updated`。

### 3.3 归一化模型

| 表 | 关键字段 |
| --- | --- |
| `weather_snapshot` | id、station_icao、kind(METAR/TAF/WINDS)、issued_at、valid_from、valid_to、raw、parsed(JSONB)、source、hash、fetched_at；唯一键 `(source, kind, station_icao, issued_at, hash)` |
| `sigmet` | id、source、source_id、phenomenon、valid_from、valid_to、polygon(geography)、alt_from_ft、alt_to_ft、raw、parsed(JSONB) |
| `notam` | id、source、notam_id、fir、airport_icao、classification、valid_from、valid_to、schedule_text、text、parsed(JSONB)、revision、hash、ingested_at；唯一键 `(source, notam_id, revision)` |
| `sync_cursor` | provider、dataset、cursor、last_success_at |
| `sync_run` | id、public_id、provider、dataset、started_at、finished_at、duration_ms、status、fetched、upserted、failed、error_code |

- 解析在适配器内完成（原文也保留）；计算引擎只读 `parsed`/列字段。
- NOTAM 的 `parsed` 至少抽取：机场/FIR、生效窗口、跑道/航路关联、高度影响（能解析则结构化，否则保留原文 + 关键字规则）；`upsert` 幂等。

### 3.4 同步流程

```mermaid
flowchart LR
    P[外部 Provider<br/>AWC/NOAA · FAA NOTAM · 商业源] -->|定时/增量拉取| SYNC[aero-info-service<br/>Provider Adapter + 归一化]
    P -.->|webhook/stream（P2）| SYNC
    SYNC --> DB[(PostgreSQL<br/>weather_snapshot / notam / sigmet<br/>sync_cursor / sync_run)]
    SYNC --> RD[(Redis 热缓存 TTL)]
    SYNC --> MQ[RocketMQ<br/>weather.updated / notam.updated]
    FP[flightplan-service] -->|POST /internal/v1/aero-briefing<br/>站点/航路集合批量| WXAPI[aero-info-service 查询层]
    WXAPI --> RD
    WXAPI --> DB
    MQ --> WXAPI
```

### 3.5 缓存与读取路径

- 热缓存 Key：`wx:metar:{icao}`、`wx:taf:{icao}`、`wx:sigmet:{fir}`、`notam:airport:{icao}`、`wx:winds:{cycle}:{latKey}:{lonKey}`；统一带版本/租户无关（气象与 NOTAM 非租户数据）。
- 内部批量接口 `POST /internal/v1/aero-briefing`：入参 `{stations[], routeGeometry/bbox, etdUtc, etaUtc}`，一次返回起降/备降/航路附近全部气象 + 有效 NOTAM，减少 RTT（替代每个机场逐次调用）。
- 返回体带 `observedAt/validTo/source/stale` 标志；`stale=true` 会进入计划结果的 warnings。
- 缓存读策略：Redis 命中直接返回；miss 回源 PG 最新有效快照；PG 也没有（且在有效窗口内）则同步触发 Provider 单飞拉取（限时），超时/失败返回 503 或空 + warning。

### 3.6 容错与降级

- `RestClient` 严格超时（connect 1s、read 2s）；Resilience4j Retry（指数退避 + jitter）+ RateLimiter（遵守供应商配额）+ CircuitBreaker。
- Provider 故障：返回 last-known-good（`stale=true`）；关键通告缺失在结果中显式告警，不静默通过。计算主链路不因上游超时而挂起。
- 每次同步写 `sync_run`（计数/耗时/错误），管理后台可观测；连续失败告警。

### 3.7 演示态

- `MockWeatherProvider` / `MockNotamProvider` 读取 `fixtures/`（与前端 MSW 同源），按站点 + 时间确定性生成；支持注入“延迟/失败”场景用于验证熔断与降级。
- 风温以站点/高度层剖面样例代替真实 WAFS GRIB2 网格；真实网格解析（P2）在适配器内完成，对外模型不变。

### 3.8 可选外部 Provider（NOAA AWC / FAA NOTAM）

默认两个子模块都使用 `mock`，离线即可演示。通过环境变量显式开启真实适配器：

| 能力 | 选择配置 | 适配器 | 默认上游 | 说明 |
| --- | --- | --- | --- | --- |
| 气象 METAR/TAF | `aerotally.aero-info.weather.provider=noaa-awc`（`AERO_INFO_WEATHER_PROVIDER`） | `NoaaAwcWeatherProvider` | `https://aviationweather.gov/api/data` | 调用 AWC `metar`/`taf` JSON 接口；`obsTime`/`issueTime`、`validTimeFrom/To` 归一化为 `WeatherObservation`，source=`NOAA_AWC`。无需密钥；建议通过 `NOAA_AWC_USER_AGENT` 带上应用与联系人信息并遵守 AWC 使用条款 |
| NOTAM | `aerotally.aero-info.notam.provider=faa`（`AERO_INFO_NOTAM_PROVIDER`） | `FaaNotamProvider` | `https://external-api.faa.gov/notamapi/v1` | 调用 `GET /notams?icaoLocation=...&pageSize=...&pageNum=...&responseFormat=geoJson`；请求头 `client_id`/`client_secret` 来自 `FAA_NOTAM_CLIENT_ID`/`FAA_NOTAM_CLIENT_SECRET`；映射 `coreNOTAMData.notam`，按 `effectiveStart/effectiveEnd` 与请求时间窗口过滤，按 id 去重，source=`FAA_NOTAM` |

- **降级**：上游超时、非 2xx、空/畸形响应或 missing station 时，默认回退到确定性 Mock，记录 `source=MOCK_FALLBACK` 且 `stale=true`，内部简报顶层 `stale` 随之为 true；设置 `*_FALLBACK_TO_MOCK=false` 时返回 `503 SERVICE_UNAVAILABLE`。FAA NOTAM 返回空列表属于正常“无有效通告”，不回退。
- **启动校验**：启用 `faa` 时缺少客户端凭据会启动失败；未知 provider 取值会启动失败，避免拼写错误静默退回 Mock。
- **超时与限制**：`RestClient` + JDK `HttpClient`，连接/读取超时可通过 `*_CONNECT_TIMEOUT`/`*_READ_TIMEOUT` 配置；禁止重定向；FAA 分页默认最多 2 页、每页最多 50 条（受 `FAA_NOTAM_MAX_PAGES` 约束，硬上限 10 页）。
- **风温限制**：NOAA AWC 的 `windtemp` 仅覆盖美国部分区域且已不提供全球点查询；启用 `noaa-awc` 后 `wind()` 仍委托给确定性 Mock，待后续接入 WAFS/网格 Provider 时替换。内部简报顶层 `source` 会合并展示子模块来源（如 `NOAA_AWC+FAA_NOTAM`）。
- **SIGMET**：`GET /api/v1/weather/sigmets` 支持可选 `fir`（4 位大写字母）与 `validAt`（缺省当前整点），由 `SigmetProvider` 提供；当前仅有确定性 `MockSigmetProvider`（默认 FIR 集合 `ZSHA`/`ZBPE`/`ZGZU`，`validFrom = 整点 - 1h`、`validTo = 整点 + 6h`，source=`MOCK`，文本含 `DEMO SIGMET` 与 `NOT FOR OPERATIONAL USE`）。`noaa-awc` 适配器暂不覆盖 SIGMET，启用后仍返回 Mock 数据；每次查询以 dataset=`WEATHER` 写入 `sync_run`。
- **合规与安全**：FAA 密钥只从环境/密钥管理注入，`FAA_NOTAM_BASE_URL` 必须使用 HTTPS（仅回环地址允许 HTTP 以便本地测试），且禁止重定向；日志只记录 HTTP 状态或异常类型，不记录凭据与请求体；外部数据可能延迟、缺失或受供应商条款约束，仍不得作为放行依据，生产接入前需确认数据许可、配额与告警流程。

---

## 4. 数据存储设计

### 4.1 库归属与连接

- 单 PostgreSQL 16 实例（本地 Compose），四个库：`at_iam`、`at_navdata`、`at_aero`、`at_flightplan`；服务独占自己的库，**禁止跨库 JOIN、跨服务共享实体/表**。`at_aero` 内按子域分表：`weather_snapshot` / `sigmet`（气象）与 `notam`（通告），缓存与清理策略各自独立。
- 连接：HikariCP（默认），每 pod 10–20 连接，总连接 < PG `max_connections`；批量写开 `reWriteBatchedInserts=true`；事务保持短小（建议 `default-timeout=5s`）。
- 迁移：Flyway schema 脚本按服务放在 `backend/services/<svc>/src/main/resources/db/migration`（生产默认只执行此目录，不 seed 演示凭据）；演示 seed 仅放在 `db/demo-migration`（真实依赖的 `demo` profile）与 `db/demo-migration-h2`（memory profile）。CI 校验 migration checksum；禁止运行时手工改表。

### 4.2 PostgreSQL 设计要点

| 主题 | 设计 |
| --- | --- |
| 主键 | 对内 `bigint`（序列/雪花），对外 API 用 UUID 或带前缀 ID（`fp_xxx`）；避免暴露自增数量 |
| 租户字段 | 只给租户表加 `tenant_id`。分类与主文档 §5.4 相同：租户表走 `TenantLineInnerInterceptor`；`at_navdata` 与 `at_aero` 的表、以及 `tenant` / `subscription_plan` / `role` / `permission` 不进入拦截器。平台用户查询和全量审计使用显式忽略，并校验管理端权限 |
| 索引 | `flight_plan(tenant_id, created_at desc)`、`(tenant_id, status)`、`flight_plan_snapshot(plan_id, version)`、`audit_log(tenant_id, created_at desc)`、`notam(airport_icao, valid_to)`、`weather_snapshot(station_icao, kind, valid_to)` |
| JSONB | 计算结果/快照（输入 + 输出整包）、气象解析、NOTAM 解析放 JSONB，保证可审计与回放；需要检索时再加 GIN 索引（默认不滥建） |
| 分区（P1） | `audit_log`、`usage_record`、`flight_plan_snapshot` 按月 RANGE 分区；Demo 先用普通表 + 清理策略 |
| PostGIS | 机场/航路点存 lat/lon + `geography(Point)` 生成列 + GiST 索引；范围/邻近查询用原生 `ST_DWithin`；距离计算仍在 Java（Haversine） |
| 乐观锁 | 计划更新带 `version` 字段（MyBatis-Plus `@Version`），并发编辑冲突返回 409 |
| 保留策略 | 气象快照 30 天、NOTAM 过期后 +7 天删除、`sync_run` 90 天且最多 10,000 行（应用写入时清理）、审计 ≥ 1 年；其余由 DBA 定时清理任务（SQL/调度） |
| 读扩展（P2） | 读多写少后可加只读副本 / PgBouncer；当前不提前做 |

### 4.3 Redis 使用

| 用途 | Key 模式 | TTL | 说明 |
| --- | --- | --- | --- |
| 气象/NOTAM 热缓存 | `wx:*`、`notam:*` | 见 §3.2 | 批量 briefing 查这里 |
| 计算结果缓存 | `calc:result:{tenantId}:{calcKey}` | 5–15 min | 同输入快速命中 |
| 幂等占位 | `idem:{tenantId}:{key}` | 24 h | `SET NX`，记录处理中/已完成 |
| 配额计数 | `quota:{tenantId}:{yyyymm}:calc` | 月底 + 宽限 | Lua 原子 INCR + 超限判断 |
| 限流令牌桶 | `rl:{scope}:{id}` | 按窗口 | 网关 `RequestRateLimiter` 的 Lua 脚本；服务内 Bucket4j 备选 |
| 吊销/失败计数 | `auth:revoked:jti`、`auth:login:fail:{email}:{ip}`、`auth:login:fail:account:{email}` | 到期时间 | 见 §2.4 |
| SSO 流程状态 | `iam:sso:state:*`、`iam:sso:ticket:*` | 5 min / 2 min | 一次性消费（`getAndDelete`），见 §2.7 |
| 单飞锁（跨 pod） | `lock:calc:{calcKey}`、`lock:wx:{key}` | 10–30 s | Redisson |

### 4.4 本地缓存（Caffeine）

- 导航数据快照（机场、航路图、机型性能档案、燃油政策模板）按 `AIRAC` 版本加载，版本变更整体失效重建；每个 pod 独立持有，避免远程调用开销。
- 计算请求内的 single-flight `CompletableFuture` 用 Caffeine `Cache.get(key, loader)`；与 Redis 幂等占位互补（本地合并 + 跨 pod 幂等）。

### 4.5 事务与事件一致性

- **事务性发件箱（outbox）**：业务事务内写 `outbox_event`（`id, aggregate_type, aggregate_id, event_type, payload, status, retry_count, created_at`）；中继任务（`@Scheduled` + ShedLock + `SELECT ... FOR UPDATE SKIP LOCKED` 批量取）→ 发送 RocketMQ → 标记 `SENT`；失败重试与告警。
- **消费端幂等**：`eventId`（即 outbox id）Redis SETNX + DB 唯一约束；重复消息直接 ACK。
- 不用 RocketMQ 事务消息替代 outbox（本地消息表与 MQ 解耦、支持自测、可重放）；若将来简化，可评估事务消息 + 回查。
- 延迟/定时任务（如超时未完成计算任务清理）走 RocketMQ 延迟消息或 DB `next_attempt_at` 索引扫描（ShedLock），避免额外调度中间件。

### 4.7 读模型与配额

- **工作台与监控**不跨库 join。iam-service 聚合对外接口，内部调用见主文档 §5.6：`/internal/v1/tenant-plan-stats`、`/internal/v1/ops/calc-stats`、`/internal/v1/ops/sync-runs`、`/internal/v1/ops/cycle`。单依赖超时返回该块空值。
- **配额真源是 iam**。持久化计算前，flightplan 调用 `POST /internal/v1/quota/try-consume`，body 含 `tenantId`、`units=1`、`idempotencyKey`。iam 用 Redis Lua 判断 `used+1 <= quota`，通过后在同一数据库事务里 `INCR` Redis 并增加 `tenant_subscription.used_calc_count`。预览（`persist=false`）不调用。同一幂等键重试返回第一次的结果，不重复扣减。Redis 不可用返回 503 `QUOTA_UNAVAILABLE`。
- 不再用消息对账配额。P0 的审计事件是 `at-audit-event`。`at-plan-calculated` 留到 P1 的 Webhook，P0 不投递。

### 4.6 对象存储（P1，可选）

- MinIO：AIRAC 原始压缩包、OFP PDF 渲染结果（可按需重新生成，可随时清理）；DB 只存 object key。

### 4.8 演示级订阅订单（P2）

- **表**：`at_iam.subscription_order`（`V8__subscription_orders.sql`）：`order_no` 唯一（`ORD-yyyyMMddHHmmss-XXXXXX`）、`tenant_id`、`user_id`、`plan_id`、`amount_cents`（创建时取套餐 `price_cents` 快照）、`currency=CNY`、`status`（`PENDING`/`PAID`/`CANCELLED`）、`payment_provider=DEMO`、`created_at`/`paid_at`；按 `(tenant_id, created_at DESC)` 建索引，走租户拦截器。
- **下单**：`POST /api/v1/subscription/orders`（`subscription:manage`）校验 `planCode` 格式与 ACTIVE 套餐，写入 PENDING 订单并记审计 `subscription.order.created`。
- **模拟支付**：`POST /api/v1/subscription/orders/{orderNo}/pay` 按租户查单（跨租户 404），`PENDING → PAID`；已 PAID 幂等返回，`CANCELLED` 返回 409；同一事务更新 `tenant_subscription` 的 plan、`starts_at=paidAt`、`ends_at=paidAt+1 个月`、`status=ACTIVE`，**保留** `used_calc_count`（不重置用量）；无订阅记录时插入；记审计 `subscription.order.paid`。
- **边界**：明确标注 DEMO，不接入任何真实支付渠道/回调/退款；`subscription:manage` 仅授予 `TENANT_ADMIN`。
- **演示数据**：`db/demo-migration*/V1_2__seed_billing.sql` 补齐 pro 价格（29900 分）并新增 enterprise 套餐（10000 配额、99900 分），同时 seed 权限 `subscription:manage` 给 `TENANT_ADMIN`。

### 4.9 管理后台 IAM 核心（M4）

- **迁移**：`V9__admin_console.sql`（PG 与 H2 同步）给 `subscription_plan` 增加 `description`，给 `tenant_subscription` 增加 `quota_override`。有效配额统一为 `COALESCE(ts.quota_override, p.calc_quota)`：`QuotaMapper` 的查询与扣减条件、`SubscriptionMapper.findSubscription` 均按此计算；演示支付切换套餐时 `SubscriptionOrderMapper.updateTenantSubscription` 清空 `quota_override`。
- **租户管理**（`AdminTenantService` / `AdminController`，`tenant:manage`）：
  - `GET /api/v1/tenants` 支持 `q`（名称/代码忽略大小写模糊）、`status`（ALL/ACTIVE/SUSPENDED）、`planCode` 与分页；`GET /api/v1/tenants/{id}` 返回套餐、有效配额、用量、成员数与周期。
  - `POST /api/v1/tenants` 在单事务内插入租户、`tenant_subscription`（初始套餐）、首个租户管理员账号（`is_platform_admin=false`）与 `TENANT_ADMIN` 成员关系，返回一次性 `initialPassword`（仅存 BCrypt 哈希，不写审计/日志）；记审计 `tenant.created`；代码或邮箱冲突返回 409。
  - `PATCH /api/v1/tenants/{id}` 改名/启停；暂停租户时吊销该租户全部 refresh token（`RefreshTokenMapper.revokeByTenant`），记审计 `tenant.updated`。
  - `PUT /api/v1/tenants/{id}/subscription` 切换 ACTIVE 套餐、设置 `quotaOverride`（空值清除覆盖）、`endsAt`（省略保持原值），无订阅记录时插入，记审计 `tenant.subscription.updated`。
  - `GET /api/v1/tenants/{id}/members` 返回成员只读列表（`tm_`/`usr_` 公共标识）。
- **平台用户**（`PlatformAdminService` / `AdminController`，`tenant:manage`）：`GET /api/v1/users` 过滤 `is_platform_admin = TRUE`；`POST` 创建平台管理员并返回一次性初始密码；`PATCH` 改名/启停，禁止禁用当前登录账号（409），禁用时 `token_version + 1` 并吊销该用户 refresh token（`RefreshTokenMapper.revokeByUser`）；`POST /api/v1/users/{id}/reset-password` 生成新的一次性密码（BCrypt 落库，明文仅响应返回），同时 `token_version + 1` 并吊销 refresh token（允许重置当前登录账号，重置后需用新密码重新登录）；审计 `platform_user.created` / `platform_user.updated` / `platform_user.password_reset`（审计详情不包含密码）。
- **套餐与订阅**（`SubscriptionService` / `PlatformAdminService` / `SubscriptionController`）：`GET /api/v1/subscription-plans` 对 `tenant:manage` 平台管理员返回全部套餐（含 INACTIVE），对 SaaS 租户仅返回 ACTIVE；`SubscriptionPlan` 增加 `id`（`pl_` 公共标识）与 `description`。`POST/PATCH /api/v1/subscription-plans` 通过 `NamedParameterJdbcTemplate` 写 `features`（PG 使用 `CAST(:features AS jsonb)`，H2 直接写字符串），校验代码/名称/价格/配额/状态并记 `subscription_plan.created` / `subscription_plan.updated`；`SubscriptionPlanMapper` 查询声明 `flushCache=TRUE`，避免同一 MyBatis 会话在 JDBC 写入后读到旧缓存。`GET /api/v1/subscriptions` 支持 `tenantId`/`status` 筛选与分页。
- **测试**：`IamAdminApiTest`（8 个集成测试）覆盖租户筛选/创建/启停与 token 吊销、订阅配额覆盖与周期保留、成员列表、平台用户 CRUD/自禁用保护、套餐 CRUD 与 SaaS/Admin 列表差异、订阅记录筛选及权限拒绝；`IamBillingApiTest`、`H2MigrationTest` 保持一致。

### 4.10 运行监控与仪表盘 BFF（M4）

- **契约**：`contracts/openapi/iam.yaml` 增加 `monitor` tag 与 6 个接口（`/api/v1/admin/dashboard/summary`、`/api/v1/monitor/overview|services|jobs|calc-tasks|api-usage`），统一要求 `monitor:read`；`flightplan.yaml`、`aero-info.yaml`、`navdata.yaml` 分别增加 `/internal/v1/ops/calc-stats`、`/internal/v1/ops/sync-runs`、`/internal/v1/ops/cycle`。
- **flightplan 计算可观测性**：
  - 迁移 `V3__calc_ops_metrics.sql`（PG/H2 同步）给 `flight_plan_snapshot` 增加 `duration_ms`，并新建 `calc_failure`（`tenant_id`、`plan_id`、`plan_no`、`error_code`、`message`、`trace_id`、`occurred_at`）。
  - `FlightPlanService.prepareMeasured` 在预览/创建/重算的准备阶段计时，并将抛出的 `RuntimeException` 记入 `calc_failure`（`ApiException` 取错误码，`RestClientException` 记 `SERVICE_UNAVAILABLE`，其余 `INTERNAL_ERROR`；消息截断 500 字符；写失败只告警不影响主流程）。快照插入时记录 `duration_ms`。
  - `OpsCalcStatsService` 按 from/to（缺省近 24h、最大 366 天、from < to）统计异步任务排队/运行数（该时间范围内创建的 `calc_job` 中状态 `QUEUED`/`RUNNING` 的数量）、成功数（快照）、失败数与失败率（4 位小数）、最近 20 条失败；P95 用最近秩法（`ceil(0.95*n)-1`）从 `duration_ms` 计算；`planId` 对外用 `fp_` 公共标识。`MonitorOpsClient.CalcStatsData` 透传 `queued`/`running`，`MonitorService.calcTasks` 不再写死 0。
- **aero-info 同步记录**：`SyncRunTracker` 为 `@Component`，通过 `JdbcTemplate` 将每次气象 `metar`/`taf` 与 NOTAM 拉取（成功或失败）写入 `sync_run` 表（迁移 `V1__sync_run.sql`，PG/H2 同步）：`public_id` 为 `sr_` + DB id、`dataset`、`provider`、`status`、`started_at`/`finished_at`/`duration_ms`、`fetched`/`upserted`/`failed`、`error_code`（仅稳定错误类别：`UPSTREAM_HTTP_<status>`、`UPSTREAM_TIMEOUT`、`UPSTREAM_IO`、`UPSTREAM_ERROR`、`PROVIDER_ERROR`，不保存原始异常消息/上游响应）；`upserted` 固定为 0（当前为查询缓存型供应，未做持久化写入）。每次写入后按 `started_at` 清理超过 90 天及超出最新 10,000 行的记录。`GET /internal/v1/ops/sync-runs?limit=` 按 `started_at DESC, id DESC` 读取最近记录，`lastSuccessAt` 由同一数据集此前最近成功记录的 `finished_at` 计算（索引 `dataset, status, id`）；记录跨进程重启保留。`application-memory.yml` 使用 H2 内存库执行同一 Flyway 迁移。
- **navdata 周期统计**：`NavdataOpsService` 读取当前 ACTIVE `navdata_cycle`（按 `effective_from DESC` 取第一条）并用各参考数据 mapper 统计机场/跑道/航路点/航路/机型/燃油政策数量；无生效周期时仅返回 `generatedAt` 与计数。
- **iam 聚合**：
  - `MonitorProperties`（前缀 `aerotally.monitor`）配置上游超时（默认 500ms）与健康探针目标列表（gateway/iam/navdata/aero-info/flightplan）；`IamClientConfig` 构造带 Bearer 与 `X-Trace-Id` 透传、短超时的 `RestClient`。
  - `MonitorOpsClient` 调用三个内部 ops 接口，捕获 `RestClientException` 返回不可用标记；`ServiceHealthClient` 用 `HttpClient` 探测 `<baseUrl>/actuator/health`（2xx=UP、5xx=DOWN、其他=DEGRADED、异常=DOWN 并带异常简单类名）。
  - `MonitorService` 提供 dashboard/overview/services/jobs/calcTasks/apiUsage：租户与用户指标来自 IAM 本库（活跃用户为启用账号的活跃租户成员去重数；本月用量为 ACTIVE 订阅 `used_calc_count` 与有效配额 `COALESCE(quota_override, calc_quota)` 之和）；最近审计取 `AuditLogService.recentEntries(5)`。
  - 降级：dashboard 对 CALC_STATS / SYNC_RUNS / AIRAC 分别标记，overview 对 CALC_STATS / AIRAC 标记，jobs/calc-tasks 返回 `degraded` 布尔；不因单个上游失败返回 500。
  - **API 用量**：`groupBy=TENANT|DAY`，from/to 缺省近 7 天、最大 366 天；P0 以 `audit_log` 记录数近似调用量（TENANT 分组按租户名汇总并 limit 100，平台事件 key=`system`；DAY 分组使用 H2 兼容的 `usage_day` 别名），非真实请求级计量。
- **Admin 前端**：`DashboardPage` 接入 `GET /api/v1/admin/dashboard/summary`；新增 `/monitor` 页面与导航项（`monitor:read`），展示概览 KPI、服务健康、AIRAC 周期与计数、同步任务、计算任务筛选与失败列表、API 用量筛选，以及降级提示；MSW 提供对应 mock。
- **测试**：`IamMonitorApiTest`（6 个集成测试）覆盖仪表盘聚合与 KPI、降级区块、401/403 与 `monitor:read` 权限、overview/services/jobs/calc-tasks/api-usage（含参数校验）、jobs/calc-tasks 降级；`FlightplanInternalApiTest` 覆盖快照/失败/P95 聚合与 traceId；`NavdataApiTest` 覆盖 ops cycle 鉴权与计数；`AeroInfoApiTest` 覆盖 sync-runs 鉴权、气象/NOTAM 拉取记录持久化与 limit、SIGMET 列表鉴权/FIR 过滤/时间窗口与参数校验；`MockProvidersTest` 覆盖天气/NOTAM/SIGMET 的确定性输出；`SyncRunTrackerTest` 覆盖成功/失败写入、稳定错误码映射、保留期/行数上限清理与跨实例读取；`AeroInfoMigrationTest` 覆盖 H2 迁移建表。

### 4.11 航空基础数据管理与 AIRAC 导入发布（M4）

- **契约**：`contracts/openapi/navdata.yaml` 新增 `airac` tag 与 10 个操作：机场/航路/航路点 CRUD（`POST /api/v1/airports`、`PUT /api/v1/airports/{icao}`、`POST /api/v1/airways`、`PUT /api/v1/airways/{id}`、`POST /api/v1/waypoints`、`PUT /api/v1/waypoints/{ident}`）及 `GET /api/v1/airac/cycles`、`POST /api/v1/airac/imports`、`GET /api/v1/airac/imports/{id}`、`POST /api/v1/airac/cycles/{id}/publish`；新增 `AirportUpsertRequest`、`WaypointUpsertRequest`、`WaypointResult`、`AirwayUpsertRequest`、`AiracCycleSummary/List/ListResult/Result`、`AiracImportError/Job/Result` 等 schema。公共 ID 使用 `cy_{id}`、`imp_{id}`、`aw_{id}`。
- **迁移**：`V2__navdata_admin.sql`（PG 与 H2 同步）给 `navdata_cycle` 增加 `airport_count`/`airway_count`/`waypoint_count`（默认 0，回填当前 ACTIVE 周期）；新建 `airac_import_job`（`airac_code`、`effective_from/to`、`status`、`processed`、`failed`、`errors` JSON、`payload` 暂存内容、`created_at`）及 `(airac_code, created_at)` 索引。
- **IAM 权限**：`V10__platform_admin_navdata_read.sql`（PG/H2 同步）为 `PLATFORM_ADMIN` 补齐 `navdata:read`（幂等 `NOT EXISTS`），使平台管理员在具备 `navdata:write` 的同时可调用只读列表/详情接口；`H2MigrationTest` 校验迁移数与授权。
- **参考数据 CRUD**（`NavdataAdminService`）：全局表无 `tenant_id`，写接口 `@PreAuthorize("hasAuthority('navdata:write')")`。机场校验 ICAO/IATA/名称/城市/国家/坐标/标高/时区及跑道（编号格式与唯一性、长度 500–6000m、航向 0–360、最多 20 条），冲突 409；更新用 `LambdaUpdateWrapper` 清空可空列并全量替换跑道，状态置 ACTIVE。航路点校验标识 `^[A-Z0-9]{1,5}$` 与坐标，region 可清空。航路校验代号/高度上下限（lower ≤ upper）/航段（1–500 条、seq 唯一、距离 > 0），更新全量替换航段。写操作后通过 `NavdataQueryService` 返回标准详情结果。
- **AIRAC 导入**（`AiracService.importFile`，`@Transactional`）：校验 `airacCode` 4 位数字、effectiveFrom < effectiveTo、文件非空且 ≤20MB、扩展名 `.json` 或 `.zip`；已发布（非 DRAFT）周期同代码返回 409。`.json` 由 `ObjectMapper.readTree` 解析顶层 `airports`/`waypoints`/`airways`；`.zip` 按条目读取（最多 64 条、拒绝绝对路径与 `..`、忽略 `__MACOSX`/`.DS_Store` 与未知文件、解压后总大小 ≤20MB，防 zip bomb），内含 `data.json` 时按 JSON 解析（不可与 CSV 混用），否则解析 UTF-8 RFC 4180 CSV（`airports.csv`、`waypoints.csv`、`airways.csv` 及可选 `runways.csv`、`airway_segments.csv`，首行表头匹配列名、缺列/未知列/重复列记文件级错误，空单元格视为缺省，行号按逻辑行计算）。两类格式共用行校验规则（CSV 以文本节点进入 `RowValidator` 并解析数值/布尔）并收集最多 20 条 `{row, field, message}` 错误（JSON field 形如 `airports[1].icao`，CSV 形如 `airports.csv[2].icao`）；`processed` 为总条目/数据行数，`failed` 为无效条目/行数；空数据记录 1 条文件级错误。全部通过时把规范化 `StoredPayload` 序列化写入 `airac_import_job.payload`，并创建或更新 DRAFT 周期（仅更新该周期计数，不改参考数据表）；失败时仅记录 FAILED 任务。返回同步导入任务；`GET /api/v1/airac/imports/{id}` 读取任务与错误。
- **AIRAC 发布**（`AiracService.publish`，`@Transactional`）：校验 `cy_` 存在（404）且为 DRAFT、存在该 `airacCode` 最近一条 COMPLETED 且带 payload 的导入任务（否则 409）；反序列化后 upsert 机场并全量替换跑道、upsert 航路点、按代号 upsert 航路并全量替换航段；将其他 ACTIVE 周期置 EXPIRED，目标周期置 ACTIVE、写入 `published_at` 与当前全局机场/航路/航路点数量，返回周期摘要。
- **控制器与异常映射**：`AirportController`/`AirwayController`/`WaypointController` 实现新增写操作；`AiracController` 实现 `AiracApi`，读写权限分别要求 `navdata:read` / `navdata:write`。`GlobalExceptionHandler` 将缺失 multipart part、参数类型不匹配映射为 400，`MaxUploadSizeExceededException` 映射为 400「上传文件过大」；`application.yml` 设置 multipart 上限 20MB/22MB。
- **Admin 前端**：新增 `/navdata` 页面（`NavdataPage.tsx`）与导航项（`navdata:read` 或 `navdata:write` 可见），Tabs 为机场（含跑道编辑）、航路（含航段编辑）、航路点、AIRAC 周期与导入（JSON 模板下载、支持 `.json`/`.zip` 上传与导入错误明细、DRAFT 发布二次确认）；写入按钮按 `navdata:write` 控制；发布/导入后刷新全部 navdata 查询。
- **MSW**：`packages/api-client/src/mocks/handlers.ts` 增加可变演示状态与 10 个新接口 mock，校验权限/字段/冲突并模拟 DRAFT 暂存与发布切换；`fixtures/auth/demo-accounts.json` 与平台管理员角色 mock 补齐 `navdata:read`。`packages/api-client/src/index.ts` 导出生成的 `airac` 客户端。
- **测试**：`NavdataAdminApiTest`（当前累计 14 个集成测试）覆盖机场/航路点/航路/机型/燃油政策创建、更新、校验与冲突、未认证/只读权限 403、AIRAC 导入校验失败不生成 DRAFT、导入成功→发布切换 ACTIVE 与暂存数据生效、非法参数/文件/超限拒绝，以及 ZIP+CSV（含引号/BOM/目录前缀/跑道与航段关联）导入发布、CSV 行级错误定位、ZIP 内 data.json、JSON/CSV 混用与非法 ZIP/路径穿越/解压超限拒绝；`NavdataMigrationTest` 更新迁移数与 ACTIVE 周期计数回填；`NavdataApiTest` 保持只读接口与 ops 覆盖。

### 4.12 机型与燃油模板管理（M4）

- **契约**：`contracts/openapi/navdata.yaml` 在 `aircraft-types` 与 `fuel-policies` tag 下补充 4 个写操作：`POST /api/v1/aircraft-types`（201）、`PUT /api/v1/aircraft-types/{id}`（200，id `^[A-Za-z0-9_-]{1,16}$`）、`POST /api/v1/fuel-policies`（201）、`PUT /api/v1/fuel-policies/{id}`（200，id `^[A-Za-z0-9_-]{1,32}$`）；新增 `AircraftTypeUpsertRequest`、`AircraftTypeResult`、`FuelPolicyUpsertRequest`、`FuelPolicyResult`。列表/详情仍由 `GET /api/v1/aircraft-types`、`GET /api/v1/fuel-policies` 提供（`navdata:read`）。
- **权限**：写接口 `@PreAuthorize("hasAuthority('navdata:write')")`；`PLATFORM_ADMIN` 同时持有 `navdata:read` 与 `navdata:write`。
- **机型模板**（`NavdataAdminService`）：全局表无 `tenant_id`，创建时 id 取规范化后的 `icaoCode`（大写，`^[A-Z0-9]{2,8}$`），更新保留原 id；`icaoCode` 重复（或与已有 id 冲突）返回 409「机型代码已存在」，不存在返回 404。校验名称/类别（类别大写）、`tasKt` 1–2000、`fuelFlowKgH` 1–100000、各重量字段 ≥1 且 ≤ 9,999,999,999 kg（`maxFuelKg` ≥0）、`runwayLenM` 0–10000，并校验 `dowKg ≤ mzfwKg ≤ mlwKg ≤ mtowKg`（字段级 400）。更新使用 `LambdaUpdateWrapper` 全量写入字段，返回 `NavdataQueryService.getAircraftType(id)`。
- **燃油政策模板**：`name` 1–128，`contingencyPct` 0–100，`finalReserveMin` 15–120，`holdingFlowKgH` >0 且 ≤100000，`taxiKg` ≥0 且 ≤100000，`taxiMin` 默认 15 且 0–240，`tankeringEnabled` 缺省 false（P0 仅存储）。新建生成 `fp_` + 12 位十六进制 id（UUID 截取，循环确认不冲突）并写入 `fuel_policy.params` JSON（`FuelPolicyParams` 序列化）；更新保留原 id，不存在返回 404；返回 `NavdataQueryService.getFuelPolicy(id)`。
- **Admin 前端**：新增 `/templates` 页面（`TemplatesPage.tsx`），导航项「机型与模板」仅对 `navdata:write` 可见；机型模板 Tab 表格展示 11 个性能字段并支持新建/编辑弹窗，燃油政策 Tab 展示滑行时间/Tankering/平台模板标记并支持新建/编辑弹窗；保存成功后失效 `['navdata','aircraft-types'|'fuel-policies']` 与 `['navdata','cycles']` 查询；无写权限时展示提示 Banner。
- **MSW**：`packages/api-client/src/mocks/handlers.ts` 增加 4 个写操作 mock，复用与后端一致的校验/排序/冲突规则并原地更新 `MOCK_AIRCRAFT_TYPES` / `MOCK_FUEL_POLICIES`；同时将 `GET /api/v1/aircraft-types`、`GET /api/v1/fuel-policies` 改为 `authenticateNavdata`，允许无租户上下文的平台管理员读取列表。
- **测试**：`NavdataAdminApiTest` 新增 `aircraftTypesCanBeCreatedUpdatedAndValidated` 与 `fuelPoliciesCanBeCreatedUpdatedAndValidated`，覆盖创建 201、重复 409、重量顺序 400、更新保留 id、改码冲突 409、404、`taxiMin` 缺省回落 15 及字段范围校验，并扩展 `writeEndpointsRequireNavdataWriteAuthority` 覆盖新增写接口的 403。

### 4.13 RocketMQ 事务性 Outbox 与审计事件消费（M4）

- **发件箱表**：flightplan-service `V4__outbox_event.sql`（PG/H2 同步）新增 `outbox_event(id, event_id UNIQUE, tenant_id, aggregate_type, aggregate_id, event_type, topic, payload, status, retry_count, next_attempt_at, locked_at, created_at, sent_at)` 与 `(status, next_attempt_at)` 索引；PG `payload` 为 `JSONB`，H2 为 `TEXT`。
- **生产端**（`OutboxService`）：与业务状态变更处于同一本地事务，写入 `at-audit-event` 信封 `{eventId, event, occurredAt, tenantId, actorId, data:{action, resourceType, resourceId, result, detail, traceId}}`（ID 使用 `tn_` / `usr_` 公共标识）。`FlightPlanService` 在创建（草稿/计算）、编辑草稿、重算、导出 OFP、删除草稿与归档计划成功时入队 `flightplan.created|updated|calculated|recalculated|exported|deleted|archived`。`at-plan-calculated` Webhook 事件仍沿用已有直发通道。
- **中继**（`OutboxRelay`，`@Scheduled` 默认 2s 轮询，`aerotally.outbox.*` 可配 batch-size=50、max-attempts=5、base-backoff-seconds=5、stale-lock-seconds=300）：批量读取到期 `PENDING` 行，逐条以 `UPDATE ... WHERE status='PENDING'` 原子认领为 `SENDING` 后发布，成功置 `SENT` 并记录 `sent_at`；失败按指数退避（上限 300s）回到 `PENDING`，达到最大次数置 `FAILED`；启动/轮询时回收超时 `SENDING` 锁。投递语义为至少一次，消费端按 `eventId` 幂等。
- **消费端**（`AuditEventHandler` + `AuditEventConsumer`）：`@Profile("!memory")` 的 RocketMQ 监听 `at-audit-event`，消费组 `${aerotally.audit.consumer-group:at-iam-audit}`；解析信封并调用 `AuditLogService.recordEvent` 写入 `audit_log`，`V11__audit_event_id.sql`（PG/H2 同步）增加 `event_id` 与唯一索引 `uq_audit_log_event_id` 实现数据库级幂等（重复消息忽略，非法 JSON/标识告警后确认，数据库异常上抛触发 RocketMQ 重试）。登录与 IAM 自身审计仍直接落库（`event_id` 为空）。
- **测试**：`OutboxRelayTest` 覆盖发布并置 `SENT`、发布失败退避重试直至 `FAILED`、超时 `SENDING` 锁回收；`FlightPlanApiTest` 校验计算计划会写入 `flightplan.calculated` 审计 outbox 信封；`IamAuditApiTest` 校验审计事件幂等落库与非法消息忽略；`H2MigrationTest` 迁移数更新为 12/14。

### 4.14 计算 Bulkhead 与本地单飞（M5）

- **错误码**：`common-core` `ErrorCode` 新增 `CALC_BUSY`（429）并登记到业务错误表；`GlobalExceptionHandler` 对 `CALC_BUSY` 统一附加 `Retry-After: 2` 响应头，保持统一错误信封。
- **Bulkhead**：`CalculationService` 内公平 `Semaphore`，配置项 `aerotally.calculation.bulkhead-permits`（默认 0 表示 `max(2, availableProcessors × 2)`）与 `aerotally.calculation.bulkhead-wait-ms`（默认 0）；获取失败抛出 `ApiException(ErrorCode.CALC_BUSY, "计算服务繁忙，请稍后重试")`；处理完成/异常均在 finally 释放 permit。
- **单飞**：`prepare` 完成输入规范化与机号校验后按 `tenantId` + 规范化输入计算 SHA-256 key；首个请求执行计算并完成 `CompletableFuture`（正常/异常/Error 均完成 future，结束时移除占位键），同 key 并发请求在 `single-flight-timeout-ms`（默认 8000ms）内等待同一 future，超时或中断返回 429 `CALC_BUSY` 并清理未完成占位；跟随请求获得输入与结果的独立深拷贝（Jackson 转换），`withVersion` 返回副本而非原地修改共享结果，异常原样传播且不重复调用 navdata/aero-info。
- **上游超时**：`FlightplanClientConfig` 为 navdata/aero-info/iam RestClient 配置 `SimpleClientHttpRequestFactory` 连接/读取超时（`aerotally.clients.connect-timeout-ms` 默认 2000、`read-timeout-ms` 默认 5000，环境变量 `CLIENT_CONNECT_TIMEOUT_MS` / `CLIENT_READ_TIMEOUT_MS`），防止上游挂起长期占用 permit 或阻塞跟随请求。
- **配置**：flightplan-service `application.yml` 增加 `aerotally.calculation.*`（含 `single-flight-timeout-ms`，环境变量 `CALC_SINGLE_FLIGHT_TIMEOUT_MS`）与 `aerotally.clients.*-timeout-ms`。
- **测试**：`CalculationServiceTest` 覆盖并发相同输入仅调用一次 `fetchContext` 且各请求获得独立结果副本、permit 用尽返回 429 `CALC_BUSY`、跟随等待超时返回 `CALC_BUSY`、`withVersion` 不修改原结果、失败后占位清理可重试、`CALC_BUSY` 映射为 429 并带 `Retry-After: 2` 响应头。

### 4.15 异步批量计算任务（M5）

- **表结构**：flightplan-service `V5__calc_job.sql`（PG/H2 同步）新增 `calc_job(id, public_id UNIQUE, tenant_id, status, plan_id, plan_public_id, error_code, error_message, request_json, requested_by, created_at, started_at, finished_at, duration_ms)` 与 `(tenant_id, created_at DESC)`、`(status)` 索引；状态 `QUEUED` / `RUNNING` / `SUCCEEDED` / `FAILED`，公共标识 `cj_` + 数据库 ID。
- **提交**（`POST /api/v1/flight-plans/batch`，`flightplan:create`，同步返回 202）：`CalcJobService` 在受理时同步校验 1–20 条 `FlightPlanInput`（复用 `CalculationService.normalizeAndValidateDraftInput`，字段错误以 `items[i].<field>` 前缀聚合返回 400），通过后在同一事务内逐条写入 `calc_job`（`QUEUED`）与 `outbox_event`（topic `at-calc-requested`，事件 `calc.requested`，信封 `{eventId, event, occurredAt, tenantId, actorId, data:{jobId}}`），返回 `{jobIds[]}`。
- **查询**（`GET /api/v1/calc-jobs/{jobId}`，`flightplan:read`）：按租户查询任务；不存在或跨租户返回 404，非法 `jobId` 返回 400；返回状态、`planId`（成功时）、`errorCode`/`errorMessage`（失败时）及时间字段。
- **执行**（`CalcJobWorker`）：消费 `at-calc-requested`（RocketMQ 消费组 `${aerotally.calc-job.consumer-group:at-flightplan-calc}`；memory profile 由 `InMemoryCalcJobListener` 订阅进程内总线并以 `${aerotally.calc-job.worker-threads:4}` 有界线程池异步执行）。worker 解析 `jobId`，以 `UPDATE ... WHERE id=? AND status='QUEUED'` 原子认领为 `RUNNING`，重复投递/已完成任务直接忽略；解析 `request_json` 后调用 `FlightPlanService.createAsyncPlan`（复用创建事务、配额 `try-consume`、版本快照、审计 outbox 与 `at-plan-calculated` 事件）；成功写回 `plan_id`/`plan_public_id`、`finished_at`、`duration_ms` 为 `SUCCEEDED`；捕获 `ApiException` 记录业务错误码（如 `QUOTA_EXCEEDED`、`VALIDATION_ERROR`）与截断后的错误消息为 `FAILED`，其他异常记录 `INTERNAL_ERROR`；失败时先写入 `calc_failure` 失败账本再将 `calc_job` 置为 `FAILED`（保证轮询看到 `FAILED` 时失败记录已可见，避免测试/监控竞态；异步路径跳过共享准备阶段的重复记录，保证每个失败任务恰好一条，供监控失败数与失败列表统计）。配额在落库前按任务逐条扣减，失败自动释放。
- **配置**：flightplan-service `application.yml` 增加 `aerotally.calc-job.worker-threads` / `consumer-group`（环境变量 `CALC_JOB_WORKER_THREADS` / `CALC_JOB_CONSUMER_GROUP`）。
- **测试**：`FlightplanBatchApiTest` 覆盖批量提交 202 与 outbox 信封、任务 QUEUED→RUNNING→SUCCEEDED 并生成计划与版本 1、配额按任务扣减、重复投递不重复计算、跨租户 404、批量校验字段前缀与空列表 400、配额失败记录 `FAILED`/`QUOTA_EXCEEDED`，以及认证/权限/404 校验。
### 4.16 系统配置（P1）

- **契约**：`contracts/openapi/iam.yaml` 新增 `settings` tag 与 `GET/PUT /api/v1/settings`（`setting:manage`），返回 `SystemSettings { defaultAlternateRadiusNm, announcement, demoBannerEnabled, updatedBy, updatedAt }`；PUT 请求体 `UpdateSettingsRequest` 全量更新，`defaultAlternateRadiusNm` 50–500、`announcement` ≤500 字符。
- **存储与迁移**：`V12__system_settings.sql`（PG/H2 同步）新建单行表 `system_setting`（`id=1` 约束、默认备降半径 CHECK 50–500），迁移预置默认值 `200 / '' / true`；H2 迁移数更新为 12（含 demo 为 14）。
- **服务与控制器**（`SystemSettingService` / `SettingsController`）：GET 读取单行配置缺失时回退默认值；PUT 在事务内规范化公告文案（trim）并更新单行，写入 `audit_log`（action `settings.updated`、resource `system_setting#system`，detail 含新半径、横幅开关与公告是否变更）；控制器类级 `@PreAuthorize("hasAuthority('setting:manage')")`，参数校验失败返回 400 `VALIDATION_ERROR`。
- **Admin 前端**：新增 `/settings` 页面（`SettingsPage.tsx`）与导航项「系统配置」（仅 `setting:manage` 可见），支持编辑默认备降半径、公告文案（字数计数）与演示环境横幅开关并展示最近更新时间/操作人；保存后失效 `['settings']` 查询；无权限时展示提示 Banner。
- **MSW**：`packages/api-client/src/mocks/handlers.ts` 增加内存 `mockSystemSettings` 与 GET/PUT mock，校验 `setting:manage` 权限与字段范围；`packages/api-client/src/index.ts` 导出生成的 `settings` 客户端。
- **测试**：`IamSettingsApiTest` 覆盖未认证 401、缺少权限 403、默认值读取、更新后持久化与 `usr_` 更新人、`settings.updated` 审计记录、非法半径/超长公告/缺少横幅开关 400 且不落库。



### 4.17 角色权限边界与批量体验增强（P1）

- **角色列表鉴权**：`RolesController.listRoles` 在 `scope=platform` 时校验当前 JWT 的 `isPlatformAdmin=true`，非平台管理员返回 403 `FORBIDDEN`（仅平台管理员可见平台角色定义）；`scope=tenant` 保持所有已登录用户可读。IAM 契约补充 403 响应，`IamTeamSubscriptionApiTest` 新增 `platformRolesRequirePlatformAdminAndTenantRolesStayReadable`；Admin 前端卡片与 MSW 同步以 `user.platformAdmin` 门控。
- **异步失败账本顺序**：`CalcJobWorker` 失败路径先写 `calc_failure` 再 `markFailed`，消除 `FlightplanBatchApiTest.failedJobRecordsErrorCodeAndMessage` 的偶发竞态。
- **SaaS 全局搜索**：`GlobalSearch` 顶栏弹窗（`⌘K` / `Ctrl+K`），按 `flightplan:read` / `navdata:read` 权限并行查询计划与 navdata 列表（每组 limit 5，220ms 防抖），跳转计划详情或 `/navdata?tab=<tab>&q=<query>` 深链；`NavdataPage` 解析 `tab`/`q` 查询参数并支持机场搜索预填与航路/航路点面板 `initialQuery`。工具函数 `lib/search.ts` 单测覆盖规范化与深链编码。
- **SaaS 本地时区**：`store/timezone.ts`（zustand + localStorage `aerotally.timezone-mode`）保存 `UTC|LOCAL`；`lib/format.ts` 新增 `formatTimestamp(value, mode)` 与响应式 `useFormatUtc()` hook，各页面/面板改用 hook 订阅偏好，顶栏时钟按钮切换，列头标签同步显示当前时区；`format.test.ts` 覆盖 UTC、本地偏移格式与持久化切换。

---

## 5. 高并发计划计算

### 5.1 负载特征与目标

- 计算为 **CPU 轻量 + 上下文/气象读取 I/O**：单次（Demo 数据规模）纯计算 CPU 约 10–30 ms，远程调用（navdata / aero-info）走缓存后毫秒级。公式以主文档 §6.2 为准：P0 油耗为常数，不按重量迭代，不计算重心。
- 目标：交互式单计划计算 **P95 < 800 ms**；批量可异步；突发流量下不拖垮在线请求。

### 5.2 交互式 vs 异步批量

| 模式 | 入口 | 路径 | 目标延迟 | 说明 |
| --- | --- | --- | --- | --- |
| 交互式（同步） | `POST /api/v1/flight-plans/calculate` | 网关 → flightplan → 计算 → 返回 | P95 < 800 ms | 支持幂等键、结果缓存、single-flight |
| 持久化创建 | `POST /api/v1/flight-plans` | 计算 + 写库（计划/腿/燃油/重量/备降/快照） | P95 < 1 s | 默认持久化；预览计算 `persist=false` 不落库 |
| 批量/异步 | `POST /api/v1/flight-plans/batch` | 写 `calc_job` + outbox `at-calc-requested` → worker 消费 | 最终一致 | 202 + jobIds（1–20 项），轮询 `GET /api/v1/calc-jobs/{jobId}`；见 §4.15 |
| 重算 | `POST /api/v1/flight-plans/{id}/recalculate` | 读原计划输入重新计算 | 同步/异步 | 成功落库前同样 `try-consume`，并写入新版本 |

同步路径已包含单飞、Bulkhead 与配额扣减（§4.14）；异步批量任务（`calc_job` + outbox + worker）已在 M5 实现（§4.15），并复用同步创建与持久化逻辑。公式见主文档 §6.2。

### 5.3 请求处理流程（交互式）

```mermaid
sequenceDiagram
    participant C as SaaS (React)
    participant GW as gateway
    participant FP as flightplan-service
    participant RD as Redis
    participant NAV as navdata-service
    participant WX as aero-info-service
    participant IAM as iam-service
    participant DB as at_flightplan
    C->>GW: POST /calculate + Idempotency-Key + JWT
    GW->>GW: 鉴权 + 租户限流 + trace
    GW->>FP: 转发
    FP->>RD: 幂等占位 SETNX / 结果缓存 GET calcKey
    alt 命中缓存
        FP-->>C: 返回缓存结果
    else 未命中
        FP->>FP: single-flight（Caffeine + Redisson 锁）
        FP->>NAV: POST /internal/v1/calc-context（批量，一次取齐）
        FP->>WX: POST /internal/v1/aero-briefing（批量站点/航路）
        FP->>FP: 按主文档 §6.2 计算
        alt persist=false
            FP-->>C: 200 result，不写库，不扣配额
        else 保存或重算
            FP->>IAM: POST /internal/v1/quota/try-consume
            FP->>DB: 扣减成功后写 plan 与 outbox（at-audit-event）
            FP-->>C: 200 planId + result
        end
    end
```

### 5.4 并发与隔离机制

- **无状态水平扩展**：`flightplan-service` 无本地会话；网关 + Nacos 负载均衡；HPA 按 CPU/RPS/队列深度扩缩。
- **线程模型**：I/O 段启用 Java 21 虚拟线程（`spring.threads.virtual.enabled=true`）避免阻塞浪费；**计算段用进程内公平信号量 Bulkhead 隔离**（`CalculationService`，`aerotally.calculation.bulkhead-permits`，默认 `max(2, 核数 × 2)`；`aerotally.calculation.bulkhead-wait-ms` 默认 0 立即拒绝），获取失败返回 429 `CALC_BUSY` 且响应头 `Retry-After: 2`，不占满 Tomcat/Web 线程；校验在获取 permit 之前完成。Resilience4j/独立线程池为后续可选演进。
- **幂等**：`Idempotency-Key` + Redis `SET NX`（value = 处理中/结果摘要，TTL 24 h）；重复请求返回同一结果或 409（处理中）；key 按租户隔离。
- **结果缓存与单飞**：本地 single-flight（`CalculationService.prepare`，`ConcurrentHashMap<String, CompletableFuture<PreparedCalculation>>`），key 为租户 ID + 规范化输入的 SHA-256，同 key 并发请求合并为一次 navdata/气象读取与计算；跟随请求等待受 `single-flight-timeout-ms`（默认 8000ms）限制，超时/中断返回 429 `CALC_BUSY` 并清理未完成占位；每个跟随请求获得结果与输入的独立深拷贝，`withVersion` 也返回副本，避免共享可变对象；上游 RestClient 配置连接/读取超时（默认 2s/5s）。跨 pod 的 Redis 结果缓存（`calcKey` 含 AIRAC/气象/政策版本）与 Redisson 分布式锁为后续优化项（P1）。
- **上下文批取**：navdata `calc-context`（机场 + 航路 + 机型 + 燃油政策）一次返回；aero-info `aero-briefing`（气象 + NOTAM）一次返回。navdata 快照可在 M4 之后按 AIRAC 版本放进 Caffeine。
- **持久化优化**：`reWriteBatchedInserts=true`；腿/备降批量 insert；单事务短写；预览计算 `persist=false` 只写缓存，避免高频写放大；快照 JSONB 一次写入。
- **计算纯函数化**：输入 → 输出无共享可变状态；策略模式替换算法实现（性能/燃油/备降）；便于单测与并行。
- **批量任务消费者**：RocketMQ `at-calc-requested` 独立消费组 `at-flightplan-calc`（`aerotally.calc-job.consumer-group`），worker 与交互式使用不同线程池/队列；worker 通过 `QUEUED → RUNNING` 条件更新按 jobId 幂等；业务失败写入 `calc_job.error_code/error_message` 后确认，系统异常可由 RocketMQ 重投与 DLQ 兜底（见 §6）。memory profile 使用有界线程池异步消费进程内总线。

### 5.5 限流、配额与背压

- **网关限流**：按租户/用户/接口的 Redis 令牌桶（Spring Cloud Gateway `RequestRateLimiter` + Lua 脚本），维度 `tenantId + route`；超限 429 + `Retry-After`。
- **计算配额**：见 §4.7。只有保存、重算和异步任务成功落库前调用 `try-consume`。超额返回 429 `QUOTA_EXCEEDED` 与 `Retry-After`。预览不扣次。
- **服务级背压**：Bulkhead 满 → 429 `CALC_BUSY`（或可选有界排队）；队列深度、拒绝计数做指标与告警。
- **租户公平**：限流 + 配额 + 异步队列权重（P1）；防止单一租户批量任务挤占交互式。

### 5.6 降级策略

| 依赖异常 | 行为 |
| --- | --- |
| navdata 不可用 | 有本地 AIRAC 快照 → 继续；无快照 → 503 `NAVDATA_UNAVAILABLE` |
| weather 不可用/超时 | 使用缓存 last-known-good 并标注 `stale=true` + warning 继续计算；无任何缓存 → 按缺失气象处理并显式告警 |
| DB 写入慢/失败 | 预览不落库直接返回；持久化失败返回错误（outbox 未生成），保证一致性 |
| 计算过载 | Bulkhead 满 → 429 `CALC_BUSY`；批量任务转异步队列 |

### 5.7 容量估算（M5 用压测校准）

- 假设单次计算 CPU ≈ 20 ms；4 核 pod、70% 利用率：`4 × 0.7 / 0.02 ≈ 140 次/秒` 理论上限；保守设计 **50–80 次/秒/pod**（留出 I/O、GC、序列化）。
- 2 pod 交互式池 ≈ **100–160 次/秒**。
- 批量 10k 条：按 2 pod × 50 条/秒 ≈ 100 秒 + 持久化时间；worker 线性扩展。
- 以上为目标值，M5 用 k6/Gatling 实测（P95、错误率、饱和点、恢复时间）。

### 5.8 观测与压测

- **指标**：`calc_latency_seconds`（histogram）、`calc_inflight`、`calc_cache_hits_total`、`calc_rejected_total{reason}`、`calc_queue_depth`、navdata / aero-info 客户端耗时、DB pool active/pending、RocketMQ 消费堆积/重试/DLQ。
- **链路**：W3C `traceparent` 贯穿网关 → 服务 → RocketMQ（消息属性）→ 消费端，接入 Tempo/Jaeger。
- **日志**：JSON（`traceId`、`tenantId`、`planId`、`durationMs`），Loki 聚合。
- **压测**：M5 跑交互式峰值 + 批量混合场景，验证 429/降级/恢复；结果回填本估算表。

---

## 6. RocketMQ 落地（消息中间件）

### 6.1 选型结论与边界

- **结论**：本项目消息均为业务消息（领域事件、审计/计量、异步计算任务），无 CDC/流式数仓/日志管道需求；RocketMQ 的延迟消息、消费重试与 DLQ、事务消息、消息轨迹、Dashboard 贴合度高于 Kafka，与 Nacos/Spring Cloud Alibaba 技术栈一致，**选 RocketMQ 5.x**。
- **边界**：若后续要做 Debezium CDC 入仓、Flink 实时计算，再为数据平面独立评估 Kafka；Demo 不并跑两套 MQ。

#### 对比摘要

| 关注点 | RocketMQ 5.x | Kafka 4.x（KRaft only） |
| --- | --- | --- |
| 定位 | 业务消息/交易消息 | 事件流/日志管道 |
| 延迟/定时消息 | 原生（5.x 任意定时） | 无原生，需自建 |
| 重试/DLQ | 默认重试 16 次 → `%DLQ%` | 无原生，自建 retry topic + DLT |
| 事务消息 | 半消息 + 回查 | Kafka 事务（不桥接 DB） |
| 观测 | Dashboard + 消息轨迹；指标需 exporter | Micrometer 生态好 / Confluent UI |
| Spring 集成 | `rocketmq-spring-boot-starter`（社区维护，2.3.6） | `spring-kafka` 第一方 |
| 生态 | 国内强，中文资料多 | 全球最大，Connect/Debezium/Streams |

### 6.2 依赖与客户端

```xml
<dependency>
  <groupId>org.apache.rocketmq</groupId>
  <artifactId>rocketmq-spring-boot-starter</artifactId>
  <version>2.3.6</version>
</dependency>
```

- Demo 选 `rocketmq-spring-boot-starter`（remoting 客户端，配置简单，兼容 5.x broker）。
- 可选：`rocketmq-v5-client-spring-boot-starter`（gRPC + Proxy，5.x 原生，需额外部署 Proxy）——P2 再评估；M1 验证 2.3.6 与 Spring Boot 3.3.x 的兼容性。
- 移除 `spring-kafka` / `spring-kafka-test`。

### 6.3 Topic 与消费组规划

| Topic | 生产者 | 消费组 | 消费模式 | 用途 |
| --- | --- | --- | --- | --- |
| `at-audit-event` | 各业务服务（outbox） | `at-iam-audit` | 并发 | P0 审计。iam-service 写入 `audit_log`。登录审计在登录事务内直接落库 |
| `at-plan-calculated` | flightplan-service | `at-iam-webhook` | 并发 | P1。Webhook 使用。P0 不投递，避免没有消费者时堆积。不负责扣配额 |
| `at-calc-requested` | flightplan-service | `at-flightplan-calc` | 并发 | 异步/批量计算任务 |
| `at-calc-finished` | flightplan worker | `at-notify`（P1） | 并发 | 任务完成通知/SSE 推送兜底 |

- 命名规范：`at-<domain>-<event>`；消费组 `at-<svc>-<purpose>`；租户信息只放在消息体/属性，不放 topic 名。
- 顺序需求：P0 审计保持并发，靠 `eventId` 幂等。若以后要按租户有序，再用 `syncSendOrderly` 与 `ConsumeMode.ORDERLY`。一个消费组只订阅一个 topic。计算任务保持并发。

### 6.4 重试、死信、延迟与顺序

- 并发消费失败 → RocketMQ 自动重投（默认最多 16 次，逐级延迟），最终进入 `%DLQ%<consumerGroup>`；**DLQ 必须监控告警**，P1 在管理后台提供重放。
- 延迟/定时：4.x 延迟级别或 5.x 定时消息（TimerWheel）；用于退避重算、超时任务清理；不引入额外工作流引擎。
- 事务消息：本项目坚持 outbox（DB 事务 + 可重放 + 可测试），不直接依赖 `@RocketMQTransactionListener`；若后续简化可评估事务消息 + 回查。
- 顺序消息会降低吞吐。P0 不开启。
- 消息大小默认上限 4 MB：只发 ID/指针/摘要（`eventId`、`tenantId`、`planId`、`occurredAt`、`traceparent`、少量关键指标），不塞完整结果；大对象在 PostgreSQL + 快照。

### 6.5 可观测与链路

- 消息属性携带 `traceparent`（W3C）、`eventId`；消费端日志带 `msgId`；RocketMQ Dashboard 查看堆积、重试、DLQ、消息轨迹（`traceTopicEnable`）。
- 指标：生产者发送耗时/TPS/失败数、消费堆积/延迟、重试数、DLQ 数；通过 `rocketmq-exporter` 或 OTel Collector 接 Prometheus/Grafana（需单独部署 exporter，区别于 Kafka 的 Micrometer 原生绑定）。

### 6.6 测试与本地运行

- 集成测试：Testcontainers `GenericContainer` 起 namesrv + broker（无官方 RocketMQ 模块），封装在 `common-test`；单测 mock `RocketMQTemplate`；验证消费幂等、重试、DLQ 路由。
- 本地 Compose：`namesrv`（9876）+ `broker`（10911）+ `rocketmq-dashboard`（8088）；单 broker 仅 Demo，生产需 2 主 2 从 / Controller Mode + ACL + 关闭 VIP channel（P2）。
- 端到端断言：outbox → MQ → consumer 的链路测试（eventId 幂等）。

### 6.7 注意事项（坑清单）

1. 默认重试有限（16 次）→ DLQ 必须有告警与重放，别假设无限重试。
2. `rocketmq-spring-boot-starter` 是社区维护非 Spring 第一方；版本需锁定并在 M1 验证 Boot 3.3。
3. 5.x 原生 gRPC 客户端依赖 Proxy 组件；Demo 用 starter remoting 更简单。
4. 事务消息不能替代 outbox 的“DB 已提交、消息必发”保障。
5. 消息体精简（目标 < 4 KB），不要传整份计算结果。
6. 生产 broker 需 HA / ACL；Demo 单 broker 可接受。

---

## 7. 决策记录（ADR 摘要）

| # | 决策 | 结论 | 理由 | 备选 / 风险 |
| --- | --- | --- | --- | --- |
| ADR-01 | 认证方案 | iam 自签 RS256 JWT + JWKS + refresh 轮换；资源服务标准验签 | 无额外组件、标准协议、可演进取 OIDC | 备选 Spring Authorization Server / Keycloak；风险：自研签发逻辑需严格测试 |
| ADR-02 | 多租户隔离 | 服务内租户表行级隔离；全局表不进拦截器 | 机场、气象没有租户列，全局拦截器会拼出错误 SQL | 备选 schema-per-tenant；风险：漏登记租户表 → 用「表分类清单 + 跨租户 404 测试」兜底 |
| ADR-08 | 机队归属 | `aircraft_registration` 在 `at_flightplan`；机型与燃油政策模板在 `at_navdata` 且无 `tenant_id` | 机号是租户运行数据，航行数据是全局参考数据 | 备选全部放 navdata；风险：跨库只存 ID，删除机型前要约定停用而不是物理删除 |
| ADR-09 | 配额 | 持久化前同步调用 `POST /internal/v1/quota/try-consume`；预览不扣 | 请求路径上就能返回 429，不依赖消息到达 | 备选异步对账；风险：iam 不可用时计算保存失败（503），演示可接受 |
| ADR-03 | 消息中间件 | RocketMQ 5.x（`rocketmq-spring-boot-starter` 2.3.6） | 业务消息语义原生（延迟/重试/DLQ/轨迹）、与 Nacos 生态一致 | 备选 Kafka 4.x（流生态强）；风险：社区 starter 兼容性 M1 验证 |
| ADR-04 | 事件一致性 | 保留 outbox + RocketMQ 中继；消费端 `eventId` 幂等 | DB 与消息解耦、可重放、可测试 | 备选 RocketMQ 事务消息；风险：中继积压需监控 |
| ADR-05 | 数据同步 | aero-info-service 防腐层 + Provider SPI + 定时/增量同步 + 热缓存 + stale 降级；内部 weather/notam 子模块隔离 | 外部源不侵入计算；失败可降级；子域边界清晰 | 真实供应商接入与合规待定（主文档附录 B）；后续可拆 notam-service |
| ADR-06 | 计算并发 | 无状态节点 + 结果缓存/single-flight + CPU bulkhead + 异步批量队列 | 交互与批量隔离、过载快速失败 | 压测校准容量；P1 可考虑租户权重队列 |
| ADR-07 | 持久化 | PostgreSQL 分库 + JSONB 快照 + 批量写 + Flyway | 可审计回放、SQL 可控 | P1 分区/读副本；风险：JSONB 检索需规划 GIN |

---

## 8. M1 验证清单

- [ ] Nacos discovery/config 在选定的 Boot + SCA 组合上启动。失败则按 §1.1 降到 Boot 3.2。
- [ ] `rocketmq-spring-boot-starter` 2.3.6 在最终选定的 Boot 版本上完成发送、消费、重试与 DLQ。
- [ ] iam 登录、多租户 `selectionToken` 单次使用、刷新轮换、复用检测、注销与登录锁定有自动化测试。
- [ ] 租户拦截器覆盖租户表，且对机场/气象查询不追加 `tenant_id`；跨租户访问计划返回 404。
- [ ] `try-consume`：预览不扣次，保存扣一次，重复幂等键不双扣，超额 429，Redis 故障 503。
- [ ] aero-info Mock 的 `aero-briefing` 返回气象与 NOTAM，并带 stale 标记。
- [ ] Compose 一键启动基础设施；业务端口不对宿主机发布。`make verify-fast` 通过。
