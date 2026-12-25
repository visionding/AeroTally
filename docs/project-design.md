# 航筹 AeroTally · 计算机飞行计划系统 Demo 项目设计文档

| 项 | 内容 |
|---|---|
| 项目中文名 | 航筹计算机飞行计划系统 |
| 项目英文名 | **AeroTally** (Computer Flight Plan System) |
| 仓库 / 工程名 | `AeroTally` / `aero-tally` |
| Java 包名 | `com.aerotally` |
| 文档版本 | v1.3（评审修订：对齐契约、计算规则、读模型与租户表分类） |
| 状态 | 评审修订，作为 Demo 实现依据 |
| 日期 | 2026-12 |
| 命名来源 | 「计算机飞行计划系统起名」会话结论：**航筹 / AeroTally**（候选：北辰 Polaris、扶摇 SoarPlan、翼算 WingCalc…） |

> **一句话定位**：面向航空公司签派与运行控制的计算机飞行计划系统（Computer Flight Plan System）。项目由 **SaaS 云服务** 与 **系统管理后台** 两端组成，后端采用 **Java + Spring Boot 微服务**，并用一套**精简的 AI 原生工程脚手架（Harness Engineering）**支撑快速、高质量的迭代与前后端协作。

---

## 0. 摘要

### 0.1 关键决策一览

| 维度 | 决策 |
|---|---|
| 产品形态 | 双端：SaaS 云服务（租户使用）+ 系统管理后台（平台运营） |
| 业务核心 | 航线规划 → 燃油计算 → 载重/平衡 → 备降场选择 → OFP 结果输出 |
| 后端 | Java 21 + Spring Boot 3.3 + Spring Cloud 2023 微服务；Gateway / IAM / NavData / AeroInfo / FlightPlan 五个服务 |
| 数据 | PostgreSQL 16 + PostGIS、Redis 7、RocketMQ 5（事件与审计） |
| 管理后台前端 | React 18 + TypeScript + Vite + **Semi Design**（抖音/字节系 UI） |
| SaaS 前端 | React 18 + TypeScript + Vite + **shadcn/ui（Radix UI）+ Tailwind CSS + TanStack Table + MapLibre GL + ECharts**（自建品牌设计系统） |
| 协作方式 | Contract-first（OpenAPI 3.1）→ 生成 TS Client → MSW Mock → 契约测试，前端不阻塞后端 |
| AI 工程脚手架 | 精简 `AGENTS.md` + `CLAUDE.md`（@import）+ 少量 Skills + 少量 Hooks + 一条 `verify-fast` 质量门禁 |
| 演示交付 | 一条命令启动（Docker Compose），可完整走通「新建计划 → 计算 → 查看 → 导出」与「管理后台管理租户」 |

### 0.2 需求 → 设计响应对照

| 题目要求 | 本文对应设计 |
|---|---|
| 1. 精简的 skill / hooks / agents.md | §8 Harness Engineering（分层文件、职责边界、内容取舍） |
| 2. 快速高质量迭代 | §8.3 反馈回路与质量门禁；§10 测试策略；§11 里程碑 |
| 3. 快速前后端协作 | §7.4 契约协作流程；§8.4 Contract-first 流水线 |
| 4. 说明如何设计思路与如何使用 | §8.5 设计与演进思路；§8.6 使用方式；§12 运行与演示 |
| 5. Java 项目 | §4 总体架构 + §4.5 技术选型 + §6 核心计算 |
| 交付（zip / GitHub） | §11 里程碑 M5 + §12 部署与交付 |

### 0.3 Demo 成功标准（Acceptance）

1. `make up` 后 5 分钟内，两端页面、网关、各服务健康可访问。
2. 租户用户登录后能创建并计算一份飞行计划，看到航路、分段、燃油分解、重量校验、备降场建议，并导出 OFP。
3. 平台管理员可在管理后台管理租户、套餐/额度、用户角色、AIRAC 数据与审计日志。
4. 多租户隔离可验证：A 租户无法读取 B 租户的计划。
5. 改动一个 OpenAPI 字段后，可一键重新生成 TS Client，Mock 与类型检查随之更新。
6. 修改代码后，hooks 自动完成格式化与快速校验；`make verify` 在 CI 通过。

---

## 1. 项目定位与命名

### 1.1 命名

- **中文名**：航筹 —— 「运筹帷幄」的“筹”，兼具计算、核算、规划之意。
- **英文名**：**AeroTally** —— Aero（航空）+ Tally（核算/合计）。
- **全称**：航筹计算机飞行计划系统（AeroTally Computer Flight Plan System）。
- **工程标识**：仓库 `aero-tally`，包名 `com.aerotally`，简称 `ATFS` / `AeroTally`。

### 1.2 目标与非目标

**目标（Demo 要实现）**

- 真实还原计算机飞行计划系统的核心业务闭环：**输入 → 计算 → 结果 → 导出**。
- 展示企业级微服务骨架：网关、鉴权、多租户、服务间调用、事件、可观测性。
- 展示 AI 原生工程方法：AI 编程代理（Claude Code / Codex）在该仓库中可高效、可控地工作。

**非目标（明确不做）**

- 不做适航级精度：算法为演示级简化模型（轨迹、性能、燃油），不用于真实签派放行。
- 不接入真实商业数据（ARINC 424、真实气象/NOTAM 商业源）；以合规的样例数据 + Provider 适配层替代。
- 不追求覆盖 Lido/Flight 全部能力（如完整 ETOPS、极地运行、动态 CB/火山灰等）。
- 不做真实支付；套餐与用量只做演示级计量（提供演示订阅订单与模拟支付，不接入任何支付渠道）。

---

## 2. 用户与典型场景

### 2.1 角色

| 角色 | 端 | 关键诉求 |
|---|---|---|
| 平台运营 / 系统管理员 | 管理后台 | 租户、套餐、额度、基础数据、系统健康、审计 |
| 租户管理员 | SaaS | 团队、角色、机队与性能配置、订阅用量 |
| 签派员 / 飞行计划员 | SaaS | 快速生成并比较飞行计划，查看航路、燃油、重量、备降、OFP |
| 运行分析 / 只读用户 | SaaS | 查询历史计划、版本对比 |
| 集成方（航司系统） | OpenAPI / Webhook | 通过 API Key 调用计划计算、订阅事件 |

### 2.2 核心用户旅程

1. 签派员登录 SaaS → 进入工作台 → 新建计划。
2. 选择起降机场、机型/机号、起飞时间、业载/零油重量、燃油政策、成本指数。
3. 系统解析航路网 → 附加风温/气象/NOTAM → 生成候选航路 → 计算分段、燃油、重量 → 提示限制项。
4. 选择备降场（系统按规则筛选并评分）→ 生成 OFP 预览 → 保存/版本化/导出 PDF。
5. 租户管理员维护机队与性能档案、查看用量；平台管理员在后台调整该租户套餐与功能开关。

---

## 3. 业务功能设计

### 3.1 业界能力对标

对标 Lido/Flight、Jeppesen JetPlan、Sabre AirCentre Flight Plan Manager、NAVBLUE 等产品：

| 能力域 | 业界常见能力 | Demo 范围 |
|---|---|---|
| 航线规划 | 航路库、直飞、成本指数（CI）优化、受限空域、PBN/NAT 洋区 | **P0** 航路网 + 大圆航线 + 风修正 + CI 简化；P2 空域限制 |
| 燃油计算 | 滑行/航程/备降/应急/最终储备/额外/带油（tankering） | **P0** 完整燃油分解与燃油政策模板 |
| 备降场选择 | 天气/跑道/距离/最低标准筛选与评分 | **P0** 规则筛选 + 评分；P2 双备降 |
| 气象与 NOTAM | METAR/TAF/SIGMET/AIRMET、风温剖面、NOTAM、火山灰 | **P0** Provider 适配 + Mock；P2 真实数据源 |
| 飞机性能 | 起飞/着陆/越障、MTOW/MLW/MZFW 限制、漂降 | **P0** 简化性能档案；P2 详细性能 |
| 载重与平衡 | 业载、ZFW、TOW/LW、CG 包线 | **P0** 重量限制 + 简化 CG 校验 |
| 签派放行与 OFP | 放行单、简报包、PDF/打印、版本对比 | **P0** OFP 预览 + PDF 导出 + 版本对比 |
| 4D 航迹 | 4D Trajectory、运行监控 | P2 |
| 多租户 SaaS | 租户、订阅、额度、API Key、SSO | **P0** 租户/RBAC/额度/API Key；P2 可选 OIDC SSO 与演示级订阅订单/模拟支付（不接真实支付渠道） |
| 系统管理 | 用户权限、AIRAC 周期、基础数据、审计、监控 | **P0** 全量覆盖（Demo 级数据） |

### 3.2 SaaS 云服务功能清单

| 模块 | 功能 | 优先级 |
|---|---|---|
| 认证与租户 | 登录、JWT 刷新、切换租户、租户信息 | P0 |
| 工作台 | 近期计划、待处理、用量概览、快捷入口 | P0 |
| 飞行计划工作台 | 新建计划向导（基本信息 → 机型与载重 → 燃油政策 → 备降设置）；地图与航路预览；重新计算 | P0 |
| 计算结果 | 航路分段表、燃油分解卡、重量校验与限制提示、备降评分、气象/NOTAM 提示 | P0 |
| 计划库 | 列表/筛选/搜索、详情、复制、版本历史、版本对比、删除 | P0 |
| 导出 | OFP HTML/PDF 预览与下载 | P0 |
| 机队与性能 | 机型列表、性能档案（简化参数）、机号（注册号）管理 | P0 |
| 基础数据浏览 | 机场、跑道、航路、航路点、导航台（只读） | P0 |
| 团队与权限 | 成员邀请/禁用、租户级角色（管理员/签派员/只读） | P0 |
| 订阅与用量 | 当前套餐、计算次数/配额、账单周期概览 | P0 |
| 开放能力 | API Key 管理、Webhook 订阅、OpenAPI 文档入口 | P1 |
| 计划对比 | 两个版本在航路/燃油/时间/重量上的差异高亮 | P1 |
| 通知/提醒 | 计算完成、限制项提醒（站内信） | P2 |

### 3.3 系统管理后台功能清单

| 模块 | 功能 | 优先级 |
|---|---|---|
| 平台登录与安全 | 管理员登录、会话、密码策略、登录日志 | P0 |
| 仪表盘 | 租户数、活跃用户、计划计算量、服务健康概览 | P0 |
| 租户管理 | 列表/详情、新建租户、启停用、开通套餐与额度、功能开关 | P0 |
| 套餐与订阅 | 套餐定义（功能矩阵、计算额度）、订阅记录、调整 | P0 |
| 平台用户与 RBAC | 平台管理员、角色权限、租户归属 | P0 |
| 航空基础数据管理 | AIRAC 周期管理、机场/跑道/航路/航路点/导航台 CRUD、批量导入与版本发布 | P0 |
| 机型与燃油模板 | 平台级机型性能模板、燃油政策模板管理 | P0 |
| 审计日志 | 操作审计、登录日志、按租户/用户/资源检索 | P0 |
| 运行监控 | 服务健康、定时任务（AIRAC 过期提醒）、计算任务量与耗时、API 调用统计 | P0 |
| 系统配置 | 字典、演示公告、系统参数（只做必要项） | P1 |

### 3.4 MVP 边界（Demo 范围）

- **P0**：§3.2 / §3.3 中标记为 P0 的全部功能。
- **P1**：API Key / Webhook、计划对比、系统参数。若时间允许再实现。
- **P2**：可选 OIDC SSO、真实气象/NOTAM 源、ETOPS、4D 航迹、通知中心、演示级订阅订单/模拟支付（真实计费网关仍不做）。
- 演示数据：约 30 个机场（含中国及周边主要机场 + 若干备降场）、80 条航路、300 个航路点、5 种机型模板、3 套燃油政策、2 个演示租户。数据全部为**样例/公开基础信息**，不含受版权保护的商业航行数据。

### 3.5 非功能需求

| 类别 | 指标（Demo 目标） |
|---|---|
| 性能 | 计算单份计划（含远程调用）P95 < 800ms；列表接口 P95 < 200ms |
| 可用性 | 本地 Compose 一键起；服务无状态化，重启不自损数据 |
| 安全 | JWT 短期 + Refresh 轮换；RBAC；租户隔离；审计日志；限流；敏感配置走环境变量 |
| 可观测 | 全服务 Actuator + Micrometer → Prometheus，统一 Trace-Id，结构化日志 |
| 可测试 | 单测覆盖核心算法 > 80%；关键链路有集成测试（Testcontainers） |
| 可维护 | 单服务代码组织一致；契约集中管理；架构约束由 ArchUnit 守护 |

---

## 4. 总体架构

### 4.1 架构原则

1. **契约优先**：API 以 OpenAPI 为中心，前后端围绕同一份契约协作。
2. **按业务能力拆分**：IAM、静态航行数据、动态气象/通告、飞行计划各司其职；演示环境控制在 5 个服务，避免过度拆分。
3. **单向依赖**：`gateway → services`；`flightplan → navdata / aero-info / iam`（只通过 HTTP 接口）；禁止循环依赖与跨库访问。
4. **库表归属明确**：每个服务独占自己的数据库/表，不跨服务直连数据库。跨服务只存对方 ID，不建跨库外键。
5. **渐进式复杂度**：先打通同步 REST 主链路。RocketMQ 只承载审计和异步计算；配额在请求路径上同步扣减，不靠消息对账。
6. **可演示、可裁剪**：所有外部依赖（气象源）都有 Mock Provider，可离线演示。

### 4.2 系统上下文

```mermaid
flowchart LR
    subgraph Users
        A[平台管理员]
        B[租户签派员/管理员]
    end
    subgraph Frontends
        ADMIN[系统管理后台<br/>React + Semi Design]
        SAAS[SaaS 云服务<br/>React + shadcn/ui + Tailwind]
    end
    GW[API Gateway<br/>Spring Cloud Gateway]

    subgraph Services
        IAM[iam-service<br/>认证/用户/租户/套餐]
        NAV[navdata-service<br/>机场/航路/机型性能]
        WX[aero-info-service<br/>气象/NOTAM 适配]
        FP[flightplan-service<br/>飞行计划与计算引擎]
    end

    DB[(PostgreSQL 16 + PostGIS)]
    RD[(Redis 7)]
    MQ[(RocketMQ)]
    EXT[[外部 Provider<br/>气象/NOTAM（Mock/真实）]]

    A --> ADMIN
    B --> SAAS
    ADMIN --> GW
    SAAS --> GW
    GW --> IAM
    GW --> NAV
    GW --> WX
    GW --> FP
    IAM --> DB
    NAV --> DB
    FP --> DB
    FP --> NAV
    FP --> WX
    WX --> EXT
    WX --> RD
    FP --> MQ
    WX --> MQ
```

### 4.3 微服务清单

| 服务 | 本地端口 | 数据库 | 核心职责 | 关键依赖 |
|---|---|---|---|---|
| `gateway-service` | 8080 | — | 路由、JWT 校验与透传、CORS、限流、统一响应头/X-Trace-Id | Spring Cloud Gateway、Redis（限流） |
| `iam-service` | 8081 | `at_iam` | 登录/刷新令牌、用户、角色权限、租户生命周期、套餐/额度、功能开关、API Key（P1）、审计事件发布 | Spring Security、JWT、MyBatis-Plus、RocketMQ |
| `navdata-service` | 8082 | `at_navdata` | Airports/Runways、Airways/Segments、Waypoints/Navaids、机型性能模板、燃油政策模板、AIRAC 周期与导入发布 | PostGIS、Flyway、Redis 缓存 |
| `aero-info-service` | 8083 | `at_aero` | 航行情报与气象聚合（METAR/TAF/风温剖面、SIGMET、NOTAM）；Provider 适配（Mock/真实）；内置 `weather/`、`notam/` 子模块；缓存与限流 | Redis、Resilience4j |
| `flightplan-service` | 8084 | `at_flightplan` | 飞行计划 CRUD、租户机队、计算流水线、燃油/重量/备降/航线计算、版本快照、OFP 导出、异步任务 | navdata / aero-info / iam 的 HTTP Interface 客户端、RocketMQ、Thymeleaf + OpenHTMLtoPDF |

> 说明：审计、用量计量以 **领域事件**（RocketMQ）写入对应服务，不强拆独立服务（Demo 阶段；生产可演进为独立 `audit-service`、`billing-service`）。
> `aero-info-service` 内部按 `weather/`（METAR/TAF/风温/SIGMET）与 `notam/`（NOTAM）两个子模块隔离（包、同步任务、表、缓存 key、MQ 主题各自独立）；后续需要时可将 NOTAM 平滑拆为独立 `notam-service`。
> 共享模块（非服务）：`common-core`（统一错误模型、分页、租户上下文、Trace、工具）、`common-security`（JWT 解析与鉴权注解）、`common-test`（测试基座/Testcontainers 封装）。

### 4.4 容器与调用关系

```mermaid
flowchart TB
    subgraph FE[前端]
        A1[admin-app :5173]
        A2[saas-app :5174]
    end
    A1 --> GW[gateway-service :8080]
    A2 --> GW
    GW --> IAM[iam-service :8081]
    GW --> NAV[navdata-service :8082]
    GW --> WX[aero-info-service :8083]
    GW --> FP[flightplan-service :8084]
    FP -->|HTTP Interface + Resilience4j| NAV
    FP -->|HTTP Interface + Resilience4j| WX
    FP -->|HTTP Interface| IAM
    IAM --> DB1[(at_iam)]
    NAV --> DB2[(at_navdata)]
    WX --> DB3[(at_aero)]
    FP --> DB4[(at_flightplan)]
    IAM --> RD[(Redis)]
    GW --> RD
    WX --> RD
    FP --> K[(RocketMQ)]
    IAM --> K
    WX --> K
```

### 4.5 技术选型（后端）

| 领域 | 选型 | 备选 | 理由 |
|---|---|---|---|
| 语言/运行时 | **Java 21 (LTS)** | Kotlin | 虚拟线程成熟，长期支持 |
| 框架 | **Spring Boot 3.3.x + Spring Cloud 2023.0.x** | Quarkus/Micronaut | 生态、招聘、AI 语料最充分 |
| 构建 | **Maven 3.9 多模块 + mvnw** | Gradle | 企业普及度高，结构直观 |
| 服务发现/配置 | **Nacos 2.x**（Docker 启动） | Consul、Spring Cloud Kubernetes | 国内生态成熟，自带控制台 |
| 网关 | **Spring Cloud Gateway (WebFlux)** | APISIX、Kong | 与 Spring Security 协同简单 |
| 鉴权 | **Spring Security 6 + OAuth2 Resource Server + JWT（Nimbus）** | Sa-Token、Keycloak | 标准、可外接 OIDC |
| 服务调用 | **Spring HTTP Interface（`@HttpExchange`）+ OpenFeign 备选** | RestClient 直连 | 声明式、可配合契约生成 |
| 韧性 | **Resilience4j** | Sentinel | 轻量，与 Spring Boot 集成好 |
| ORM / SQL | **MyBatis-Plus 3.5 + Flyway 迁移** | Spring Data JPA / jOOQ | SQL 可控，国内团队熟悉；复杂查询友好 |
| 数据库 | **PostgreSQL 16 + PostGIS 3.4** | MySQL 8 | JSONB、地理运算、窗口函数 |
| 缓存/锁 | **Redis 7 + Redisson**（按需） | Caffeine 本地缓存 | 会话/限流/缓存 |
| 事件 | **RocketMQ 5.x**（`rocketmq-spring-boot-starter` 2.3.x） | Kafka 4.x、RabbitMQ | 业务消息语义原生（延迟/重试/死信/消息轨迹）；与 Nacos/国内生态契合 |
| 参数校验 | Jakarta Validation + 自定义业务校验 | — | 标准 |
| DTO 映射 | **MapStruct 1.6 + Java record** | 手写转换 | 编译期生成，性能好 |
| API 文档 | **Springdoc OpenAPI 3.1** | — | 产出自描述文档/契约校验 |
| PDF/导出 | **OpenHTMLtoPDF（Thymeleaf 模板）** | Flying Saucer、iText | 轻量、HTML 模板化 |
| 定时任务 | Spring `@Scheduled` + **ShedLock**（多实例安全） | XXL-Job（P1） | 简单够用 |
| 容错/测试 | JUnit 5、AssertJ、Mockito、**Testcontainers**、WireMock | — | 基础设施真实化 |
| 架构守护 | **ArchUnit** | — | 禁止循环依赖、分层违规 |
| 观测 | Micrometer + **OpenTelemetry** + Prometheus + Grafana + Loki/Tempo | Actuator 单独 | 标准三件套 |
| 代码风格 | Spotless（palantir-java-format）+ Checkstyle 精简规则 | — | 自动格式化，减少争论 |

> **技术栈取舍**：Demo 不引入服务网格（Istio）、不引入 Elasticsearch（审计先用 PG）、不引入规则引擎（算法用领域模型 + 策略模式），把复杂度花在业务闭环与协作效率上。

### 4.6 技术选型（前端）

| 端 | 选型 | 说明 |
|---|---|---|
| 系统管理后台 | **React 18 + TypeScript 5 + Vite 5 + Semi Design (`@douyinfe/semi-ui`)** | 抖音/字节系设计语言，表格/表单密度适合后台；`@douyinfe/semi-icons`、Semi 主题定制 |
| 后台支撑库 | React Router 6、TanStack Query 5、Zustand、Axios 封装、dayjs、ECharts | 路由/服务端状态/全局状态分层 |
| SaaS 云服务 | **React 18 + TypeScript 5 + Vite 5 + shadcn/ui（Radix UI）+ Tailwind CSS 3** | 组件源码归自有、样式 100% 自定义；无头基元保证可访问性；适配品牌化产品门面 |
| SaaS 专有组件 | **TanStack Table**（计划库/航路分段数据网格）、**MapLibre GL JS**（航路地图）、**ECharts**（图表）、react-hook-form + zod、react-day-picker、sonner、cmdk | 数据密集表格与图表交给专业库，视觉由自有设计系统统一 |
| 备选方案 | SaaS 回退：**Ant Design 5 + Token + Tailwind**（出活快、品牌辨识度受限）；Arco 为中间选项；后台可选 Arco | 记录在附录 B；SaaS 默认已定为 shadcn/ui |

**自定义样式方向（SaaS）**：航空仪表/航图语义 —— 深蓝夜色 + 琥珀高亮（仅用于告警与关键数值），等宽数字展示高度/油量/时间；航路图以航图图例风格呈现（航路点、航路代号、风矢量），轻量微动效（MapLibre 飞行到点、数值滚动），不做花哨装饰；支持亮/暗双主题（Token 化）。

---

## 5. 领域模型与数据设计

### 5.1 约定

- **单位**：距离 NM、燃油/重量 kg、高度 ft、速度 kt、时间 UTC（ISO-8601）、角度（经纬度十进制度）。
- **字段命名**：显式带单位后缀（`distanceNm`、`fuelKg`、`altitudeFt`）。对内主键用 `bigint`；对外 API 用带前缀的字符串 ID（如 `fp_…`），不把自增序列直接暴露给前端。
- **金额/计量**：`BigDecimal`，舍入 `HALF_UP`。中间量保留 6 位小数；对外距离 1 位小数，燃油/重量为整数 kg，分段时间 1 位小数，摘要飞行时间与轮挡时间为整数分钟。
- **多租户**：只有租户业务表带 `tenant_id`。全局参考表（机场、航路、气象、机型、燃油政策模板）不加租户列，也不进租户拦截器。表分类见 §5.4。

### 5.2 核心 ER 模型

```mermaid
erDiagram
    TENANT ||--o{ USER_ACCOUNT : "has"
    TENANT ||--|| TENANT_SUBSCRIPTION : "has"
    SUBSCRIPTION_PLAN ||--o{ TENANT_SUBSCRIPTION : "defines"
    SUBSCRIPTION_PLAN ||--o{ PLAN_ENTITLEMENT : "has"
    TENANT ||--o{ FLIGHT_PLAN : "owns"
    USER_ACCOUNT ||--o{ FLIGHT_PLAN : "creates"
    FLIGHT_PLAN ||--|{ FLIGHT_PLAN_LEG : "contains"
    FLIGHT_PLAN ||--|| FLIGHT_PLAN_FUEL : "has"
    FLIGHT_PLAN ||--|| FLIGHT_PLAN_WEIGHT : "has"
    FLIGHT_PLAN ||--o{ FLIGHT_PLAN_ALT : "has"
    FLIGHT_PLAN ||--|| FLIGHT_PLAN_SNAPSHOT : "versions"
    AIRCRAFT_TYPE ||--o{ AIRCRAFT_PERFORMANCE_PROFILE : "has"
    AIRCRAFT_TYPE ||--o{ AIRCRAFT_REGISTRATION : "typed"
    TENANT ||--o{ AIRCRAFT_REGISTRATION : "owns"
    AIRCRAFT_TYPE ||--o{ FLIGHT_PLAN : "used_by"
    FUEL_POLICY ||--o{ FLIGHT_PLAN : "applied_to"
    AIRPORT ||--o{ RUNWAY : "has"
    AIRWAY ||--o{ AIRWAY_SEGMENT : "has"
```

跨服务引用（`flight_plan.aircraft_type_id`、`flight_plan.fuel_policy_id`、`aircraft_registration.aircraft_type_id`）只保存对方 ID，不建跨库外键。机队在 `at_flightplan`，机型与燃油政策模板在 `at_navdata`。

### 5.3 主要实体（关键字段）

| 域 | 表 | 关键字段 |
|---|---|---|
| 租户/计费 | `tenant` | id, code, name, status, created_at |
| | `subscription_plan` | id, code, name, features(JSONB), calc_quota, price_cents, status |
| | `tenant_subscription` | tenant_id, plan_id, starts_at, ends_at, used_calc_count, status |
| | `subscription_order` | id, order_no, tenant_id, user_id, plan_id, amount_cents, currency, status, payment_provider, created_at, paid_at |
| | `plan_entitlement` | plan_id, feature_code, enabled, limit_value |
| | `api_key` (P1) | id, tenant_id, name, key_hash, scopes, expires_at, last_used_at |
| IAM | `user_account` | id, tenant_id(nullable for platform admin), email, password_hash, display_name, status, is_platform_admin |
| | `role` / `permission` / `user_role` / `role_permission` | RBAC 关系；权限编码如 `flightplan:create`、`tenant:manage` |
| | `audit_log` | id, tenant_id, actor_id, action, resource_type, resource_id, detail(JSONB), trace_id, created_at |
| 航行情报 | `airport` | id, icao, iata, name, city, country, lat, lon, elevation_ft, tz, status |
| | `runway` | id, airport_id, designator, length_m, heading_deg, surface, ils |
| | `waypoint` | id, ident, lat, lon, type, region |
| | `airway` | id, designator, type, lower_ft, upper_ft |
| | `airway_segment` | id, airway_id, seq, from_ident, to_ident, distance_nm, route_type |
| | `navdata_cycle` | id, airac_code, effective_from, effective_to, status, published_at, airport_count, airway_count, waypoint_count |
| | `airac_import_job` | id, airac_code, effective_from, effective_to, status, processed, failed, errors(JSON), payload(暂存 JSON), created_at |
| 飞机/政策（`at_navdata`，全局） | `aircraft_type` | id, icao_code, name, category, tas_kt, fuel_flow_kg_h, mtow_kg, mlw_kg, mzfw_kg, dow_kg, max_fuel_kg, runway_len_m。P0 油耗只用 `fuel_flow_kg_h`，不随重量变化 |
| | `aircraft_performance_profile` | id, aircraft_type_id, version, params(JSONB), status。P0 不参与计算，留给以后换性能模型 |
| | `fuel_policy` | id, name, params(JSONB：contingency_pct、final_reserve_min、holding_flow_kg_h、taxi_kg、taxi_min 默认 15、tankering_enabled)。无 `tenant_id`，P0 只有平台模板；`tankering_enabled` 只存储，P0 带油量固定为 0 |
| 气象缓存 | `weather_snapshot` / `notam` | id, source, station_icao, raw_text, parsed(JSONB), valid_from, valid_to, fetched_at；Redis 做 TTL 缓存 |
| 飞行计划 | `flight_plan` | id, tenant_id, plan_no, status(DRAFT/CALCULATED/ARCHIVED), origin, destination, aircraft_type_id, registration, etd, payload_kg, zfw_kg, fuel_policy_id, cost_index, route_text, cruise_altitude_ft, version, created_by, created_at |
| | `flight_plan_leg` | id, plan_id, seq, from_ident, to_ident, airway, distance_nm, true_course_deg, wind_dir_deg, wind_kt, ground_speed_kt, time_min, fuel_kg, altitude_ft |
| | `flight_plan_fuel` | plan_id, taxi_kg, trip_kg, contingency_kg, alternate_kg, final_reserve_kg, extra_kg, tankering_kg, takeoff_fuel_kg, landing_fuel_kg, total_kg |
| | `aircraft_registration` | id, tenant_id, registration, aircraft_type_id, status, custom_params(JSONB)。租户机号，库在 `at_flightplan` |
| | `flight_plan_weight` | plan_id, dow_kg, zfw_kg, tow_kg, lw_kg, mtow_kg, mlw_kg, mzfw_kg, cg_pct(nullable), cg_status。P0 `cg_status=NOT_COMPUTED`，`cg_pct` 为空 |
| | `flight_plan_alt` | id, plan_id, airport_icao, distance_nm, reason, weather_ok, score, rank |
| | `flight_plan_snapshot` | id, plan_id, version, input_json(JSONB), result_json(JSONB), created_at |
| | `calc_job` | id, tenant_id, plan_id, status, error_code, started_at, finished_at, duration_ms |
| 事件 | `outbox_event` | id, aggregate_type, aggregate_id, event_type, payload(JSONB), status, created_at（事务性发件箱） |

### 5.4 多租户隔离

- **策略**：每个服务自己的库里，租户业务表共用一套表，用 `tenant_id` 做行级隔离。这不是四个服务共用一个库。高隔离租户以后可以演进到独立 schema / 独立库。
- 计划子表（leg、fuel、weight、alt、snapshot）冗余 `tenant_id`，和主表一起进入拦截器。
- iam 消费 `at-audit-event` 时，先用消息里的 `tenantId` 建立 `TenantContext` 再插入 `audit_log`，结束即清理。`tenantId` 为空的平台事件走显式忽略拦截器的写入方法。
- **表分类**（拦截器只覆盖「租户表」）：

| 分类 | 表 | 拦截器 |
|---|---|---|
| 租户表 | `at_iam`：`user_account`（平台管理员 `tenant_id` 为空，查询平台用户时显式忽略）、`user_role`、`tenant_subscription`、`api_key`、`audit_log`、`refresh_token`；`at_flightplan`：`flight_plan` 及其子表、`aircraft_registration`、`calc_job` | 自动追加 `tenant_id` |
| 全局表 | `at_navdata` 全部（机场、跑道、航路、航路点、AIRAC、机型、燃油政策）；`at_aero` 全部（`weather_snapshot`、`sigmet`、`notam`、`sync_*`）；`tenant`、`subscription_plan`、`role`、`permission` | 不追加。这些表没有 `tenant_id` 列 |
| 平台查询 | 管理后台列出全部租户、全部审计 | 显式 `@TenantIgnore`，接口权限必须是 `tenant:manage` 或 `audit:read`，并写审计 |

- **实现**：
  - JWT 携带 `tenantId`；网关校验签名后转发原始 `Authorization`，剥掉客户端传入的 `X-Tenant-Id` / `X-User-Id`。服务从已验证 JWT 建立 `TenantContext`。
  - 租户表的写操作自动填充 `tenant_id`。跨租户访问返回 404。
  - 缓存键带 `tenantId` 前缀。RocketMQ 消息体带 `tenantId`。全局气象缓存键不带租户。

### 5.5 存储布局（本地 Compose）

单 PostgreSQL 实例，按服务分库：`at_iam`、`at_navdata`、`at_aero`、`at_flightplan`；各服务只迁移自己的库（Flyway 脚本位于服务模块 `src/main/resources/db/migration`）。

### 5.6 跨服务读模型

工作台、运营概览和运行监控的数据不在同一个库。这些接口由 iam-service 做聚合，通过内部 HTTP 拉取，不跨库 join。

| 对外接口 | 聚合方式 |
|---|---|
| `GET /api/v1/workspace/summary` | iam 读本库配额；调用 flightplan `GET /internal/v1/tenant-plan-stats` 拿草稿/已计算计数和最近 5 条计划。对端超时 300ms 时只返回用量，计划列表为空 |
| `GET /api/v1/admin/dashboard/summary`、`GET /api/v1/monitor/**` | iam 读租户与配额；flightplan `GET /internal/v1/ops/calc-stats`；aero-info `GET /internal/v1/ops/sync-runs`；navdata `GET /internal/v1/ops/cycle`；再探测各服务 Actuator。任一依赖超时则该块为降级空值，不让整页 500 |

M3 接入工作台聚合；M4 接入监控聚合：iam 以 `aerotally.monitor.timeout`（默认 500ms）调用三个 ops 接口并探测各服务 `/actuator/health`，任一依赖超时/异常只降级对应区块并在响应中返回 `degradedSections`/`degraded` 标记。aero-info 同步记录持久化于 `sync_run` 表（跨重启保留）；API 调用统计仍以 `audit_log` 事件近似，请求级计数为 P1。

**AIRAC 暂存与发布**：导入同步校验 JSON 或 ZIP（内含 `data.json` 或 CSV 表格），成功时仅把数据暂存于 `airac_import_job.payload` 并生成/更新 DRAFT 周期，不触碰机场/航路/航路点参考表；`publish` 在单事务内应用暂存数据、将旧 ACTIVE 周期置 EXPIRED 并把新周期置 ACTIVE。这样未发布周期不会影响计算上下文，失败导入也不会污染现有数据。异步大文件导入仍为后续项。

---

## 6. 核心计算与接口设计

### 6.1 计算流水线

预览（`POST /api/v1/flight-plans/calculate`，`persist=false`）与保存（`POST /api/v1/flight-plans` 且 `calculate=true`，或重算）共用同一次纯函数。预览不写库、不扣配额、不发事件。

```
[1] 输入校验（机场、机型、燃油政策、航路文法、时间窗口）
  ↓
[2] 批量取数：navdata calc-context + aero-info aero-briefing
  ↓
[3] 解析航路，逐段算距离 / 风修正 / 地速 / 时间
  ↓
[4] 筛选备降场并评分，确定用于备降油的那一个
  ↓
[5] 燃油分解（P0 油耗为常数，不随重量迭代）
  ↓
[6] 重量限制（不含重心）
  ↓
[7] 生成 4D 航迹（ETD + 分段累计时间）与可选 ETOPS 评估
  ↓
[8] 组装 warnings（始终含 DEMO_DATA_NOT_FOR_DISPATCH）
  ↓
[9] 仅持久化路径：iam 同步扣配额 → 写 plan 及子表与 outbox
```

重量超限仍返回 200，并在 `warnings` 里放 `WEIGHT_LIMIT_EXCEEDED`（severity `ERROR`），方便界面展示红字。字段不合法才返回 400。

### 6.2 Demo 级算法（明确为演示简化，不是适航计算）

P0 油耗只用机型上的常数 `fuel_flow_kg_h`，不读取重量，也不做迭代。`aircraft_performance_profile` 不参与本次计算。成本指数只修正真空速，便于单测观察它确实改变结果。

| 步骤 | 公式 / 策略 |
|---|---|
| 成本指数 | `tasUsed = clamp(tasKt × (1 + (costIndex − 30) × 0.001), tasKt × 0.9, tasKt × 1.1)`。CI=30 时真空速不变 |
| 航路文法 | `routeText` 按空白切分。航路代号匹配 `^[A-Z]{1,2}[0-9]{1,3}$`，其余 token 须匹配 `^[A-Z0-9]{2,5}$` 且是已知机场或航路点。序列必须以起飞机场开始、以降落机场结束；两个航路点之间最多一个航路代号。`GREAT_CIRCLE` 忽略 `routeText`，只生成一段起降大圆。未知 token 返回 400，`details.field=routeText` |
| 段距离 | 航路代号能对上 `airway_segment` 时用库内距离；对不上则用大圆，并加 warning `ROUTE_SEGMENT_DIRECT` |
| 大圆距离 | Haversine：`d = 2R·asin(√(sin²(Δφ/2)+cosφ1·cosφ2·sin²(Δλ/2)))`，R=3440.065 NM |
| 风修正 | 风为「来向」WD。`WCA = asin(WS·sin(WD−TC)/tasUsed)`；`GS = tasUsed·cos(WCA) − WS·cos(WD−TC)`；`TH = TC + WCA`。无风、参数绝对值大于 1、或 GS < 50 kt 时，该段改静风（GS=tasUsed）并加 warning `WIND_UNREALISTIC`（仅后两种） |
| 分段时间与耗油 | `timeH = distanceNm / GS`；`fuelLegKg = fuelFlowKgH × timeH`。`tripKg = Σ fuelLegKg` |
| 备降场 | 候选：距目的地 ≤ `alternateRadiusNm`（默认 200，允许 50–500），排除起降机场，最长跑道 ≥ 机型 `runway_len_m`。`score = 0.7 × (1 − dist/radius) + 0.3 × (weatherOk ? 1 : 0)`，取 Top 3。指定 `alternateIcao` 时必须落在候选内，否则 400。无候选则 `alternateKg=0`，warning `ALTERNATE_NONE` |
| 备降油 | 用选中的备降（用户指定，否则 rank 1）到目的地的大圆距离，静风：`alternateKg = fuelFlowKgH × distanceNm / tasUsed` |
| 燃油分解 | `contingency = max(contingencyPct/100 × trip, holdingFlowKgH × 5/60)`；`finalReserve = holdingFlowKgH × finalReserveMin/60`；`tankering = 0`；`takeoffFuel = taxi + trip + contingency + alternate + finalReserve + extra + tankering`；`landingFuel = takeoffFuel − taxi − trip` |
| 跑道 | 起飞限制看起飞机场最长跑道，着陆限制看目的地最长跑道。长度相同则取标识符字典序较小的一条 |
| 重量 | `zfw = dow + payload`；`tow = zfw + takeoffFuel`；`lw = tow − trip`。超限时 `limitsOk=false`，`limitingFactor` 取第一个命中：`ZFW`、`MTOW`、`MLW`、`MAX_FUEL`、`RUNWAY`。`maxPayloadKg` 按该限制回推，不小于 0 |
| 重心 | P0 不计算。`cgPct=null`，`cgStatus=NOT_COMPUTED`。没有站位输入，不编造百分比 |
| 轮挡时间 | `blockTimeMin = flightTimeMin + taxiMin`，`taxiMin` 来自燃油政策，默认 15。滑行油用政策里的 `taxiKg`，不从滑行时间换算 |
| 4D 航迹 | 演示级简化：起点为 ETD，后续每个航路点 `timeUtc = ETD + Σ 前序航段原始时间`（秒级四舍五入），`elapsedMin` 保留 1 位小数；高度剖面起降点 0 ft、航路点取 `cruiseAltitudeFt`；不含爬升/下降、时间约束与风温剖面 |
| ETOPS 评估 | 可选输入 `etopsMinutes`（0 关闭，或 60–370）。演示级：静风单发改航速度 `diversionSpeedKt = 0.85 × tasUsed`，应急半径 `radiusNm = diversionSpeedKt × etopsMinutes / 60`。沿各航段大圆每 50 NM 采样（含端点），对每个采样点找最近合格机场（上下文内所有机场，最长跑道 ≥ 机型 `runway_len_m`，含起降场）；记录最大最近距离与关键点。最大距离 > 半径时 `withinLimit=false` 并加 `ETOPS_LIMIT_EXCEEDED`（ERROR）；无合格机场时 `criticalPoint=null`、`withinLimit=false`。另返回距航路最近的至多 5 个合格机场。不计算 ETOPS 燃油、进入/退出点与等时点 |
| 多航路 | P0 只有用户航路或大圆。P1 再用 Dijkstra 在航路网上出 2–3 条候选 |

> **边界声明**：所有输出都带「演示计算结果，非签派放行依据」标识；数据为样例数据。上述步骤封装为纯函数，单测锁定舍入和 warning。以后替换性能模型时只换这一层。

### 6.3 计算时序

```mermaid
sequenceDiagram
    actor D as 签派员
    participant UI as SaaS (React)
    participant GW as gateway-service
    participant FP as flightplan-service
    participant NAV as navdata-service
    participant WX as aero-info-service
    participant IAM as iam-service
    participant DB as at_flightplan
    D->>UI: 预览计算
    UI->>GW: POST /api/v1/flight-plans/calculate persist=false
    GW->>FP: 转发 JWT
    FP->>NAV: POST /internal/v1/calc-context
    NAV-->>FP: 机场/航路/机型/燃油政策
    FP->>WX: POST /internal/v1/aero-briefing
    WX-->>FP: 气象与通告
    FP->>FP: §6.2 纯函数
    FP-->>UI: 200 result，无 planId，不写库，不扣配额
    D->>UI: 保存并生成
    UI->>GW: POST /api/v1/flight-plans calculate=true
    GW->>FP: 转发
    FP->>IAM: POST /internal/v1/quota/try-consume
    alt 超额或配额服务不可用
        IAM-->>FP: 拒绝
        FP-->>UI: 429 QUOTA_EXCEEDED 或 503 QUOTA_UNAVAILABLE
    else 扣减成功
        FP->>DB: 写 plan、legs、fuel、weight、alt、snapshot、outbox
        FP-->>UI: 200 planId + result
        Note over FP,IAM: outbox 投递 at-audit-event（P0）
    end
```

### 6.4 API 契约规范

- 契约集中存放：`contracts/openapi/*.yaml`（按域拆分：`iam.yaml`、`navdata.yaml`、`aero-info.yaml`、`flightplan.yaml`），网关聚合文档：`/api-docs`。接口全集以 [functional-design.md](functional-design.md) §6 为准，本节不再维护第二张完整接口表。`aero-info.yaml` 里对外路径仍是 `/api/v1/weather/*` 与 `/api/v1/notams`。
- 基础规范：前缀 `/api/v1`、JSON、UTC 时间、统一响应包装 `{ code, message, data, traceId }`、分页 `{ items, page, size, total }`。
- 错误模型：`code`（如 `VALIDATION_ERROR`、`QUOTA_EXCEEDED`）+ HTTP 状态码 + `details[]`。重量超限不是错误码，而是 HTTP 200 里的 warning `WEIGHT_LIMIT_EXCEEDED`。错误码全集见功能设计 §7.5。
- 写操作支持 `Idempotency-Key`（计算、创建计划）；计算接口为幂等 POST（相同 key 返回同一结果）。
- 契约变更流程：**改 YAML → Spectral lint → openapi-diff 判定破坏性变更 → 生成 Server 接口骨架/校验 + 生成 TS Client → 前端类型/Mock 同步**。破坏性变更需新增版本或提供兼容字段。
- 版本策略：URL 主版本 `/v1`；兼容性字段只增不改；弃用走 `Deprecation` 头 + 迁移窗口。

**计算请求示例（节选）**

```json
{
  "origin": "ZSPD",
  "destination": "ZBAA",
  "aircraftType": "A320",
  "registration": "B-0001",
  "etdUtc": "2026-12-22T08:00:00Z",
  "payloadKg": 12000,
  "costIndex": 35,
  "cruiseAltitudeFt": 33000,
  "fuelPolicyId": "standard-jet",
  "routeMode": "AIRWAY",
  "routeText": "ZSPD ... ZBAA",
  "alternateIcao": "ZBTJ"
}
```

**计算响应示例（节选）**

```json
{
  "code": "OK",
  "message": "success",
  "traceId": "...",
  "data": {
    "planId": "fp_...",
    "version": 1,
    "summary": {
      "distanceNm": 642.3,
      "flightTimeMin": 95,
      "blockTimeMin": 110,
      "takeoffFuelKg": 8700,
      "tripFuelKg": 6120,
      "landingFuelKg": 2360
    },
    "weight": { "limitsOk": true, "cgPct": null, "cgStatus": "NOT_COMPUTED" },
    "legs": [ { "seq": 1, "from": "ZSPD", "to": "PUD", "airway": "A593", "distanceNm": 48.2, "timeMin": 7.8, "fuelKg": 512 } ],
    "fuel": { "taxiKg": 220, "tripKg": 6120, "contingencyKg": 310, "alternateKg": 1150, "finalReserveKg": 900, "extraKg": 0, "tankeringKg": 0 },
    "alternates": [ { "icao": "ZBTJ", "distanceNm": 66.0, "score": 0.92, "weatherOk": true } ],
    "warnings": [ "DEMO_DATA_NOT_FOR_DISPATCH" ]
  }
}
```

### 6.5 异步与导出

- 计算默认同步。批量与 `async=true` 属 P1：创建 `calc_job`，投递 `at-calc-requested`，返回 `jobId`。
- 持久化成功之后才扣配额。flightplan 调用 iam `POST /internal/v1/quota/try-consume`（Redis Lua 与 `used_calc_count` 同一事务）。预览不调用。Redis 不可用时返回 503 `QUOTA_UNAVAILABLE`，不放行。同一 `Idempotency-Key` 只扣一次。
- OFP 导出：OpenHTMLtoPDF 渲染 Thymeleaf 模板（航路表、燃油、重量、备降、气象摘要、免责声明）；同步返回文件流。
- P0 只投递 `at-audit-event`，由 iam-service 的消费组 `at-iam-audit` 写入 `audit_log`。一个消费组只订阅一个 topic。P1 再增加 `at-plan-calculated`（消费组 `at-iam-webhook`）以及 `at-calc-requested` / `at-calc-finished`。P0 不投递没有消费者的 topic。登录审计由 iam 在登录事务里直接写表。配额不走消息。Outbox 保证投递；消费端默认重试 16 次后进入 `%DLQ%<group>`，按 `eventId` 幂等。

---

## 7. 前端设计

> 页面级功能规格（路由、字段、交互、状态、权限矩阵、接口清单与验收场景）见 [functional-design.md](functional-design.md)；本节只保留技术与视觉选型。

### 7.1 系统管理后台（React + Semi Design）

- **定位**：平台运营的内部管理界面，强调数据密度、表格、表单与效率。
- **UI 映射**：题目中的「抖音 UI 框架」= 字节/抖音前端团队开源的 **Semi Design**（`@douyinfe/semi-ui`）。选它的理由：表格/表单/筛选组件成熟，企业后台风格，主题可定制；备选 Arco Design。
- **技术底座**：Vite + React Router 6 + TanStack Query + Zustand + Axios 封装（统一注入 Token、处理 401 刷新、错误提示）+ ECharts。
- **页面结构**：
  - `/login` 管理员登录
  - `/dashboard` 运营概览（租户数、活跃、计算量、服务健康、告警）
  - `/tenants` 租户列表与详情（套餐、额度、功能开关、启停）
  - `/subscription-plans` 套餐与订阅（功能矩阵、额度）
  - `/users` 平台用户与角色
  - `/navdata` 航空基础数据（Airports / Airways / Waypoints / AIRAC 导入与发布）
  - `/templates` 机型性能模板、燃油政策模板
  - `/monitor` 运行监控（服务健康、任务、计算耗时、API 用量）
  - `/audit` 审计与登录日志
  - `/settings` 字典/参数
- **代码组织**：`src/app`（路由/布局）、`src/pages/<module>`、`src/api`（由契约生成的客户端 + 业务封装）、`src/components`（通用 Pro 风格组件）、`src/stores`、`src/theme`（Semi Token 覆盖）、`src/hooks`。
- **质量**：ESLint + Prettier、TypeScript strict、Vitest + Testing Library（关键组件）；权限路由（按钮级 `permission` 控制）。

### 7.2 SaaS 云服务（React + shadcn/ui（Radix UI）+ Tailwind + 自定义设计系统）

- **定位**：面向租户签派员/管理员的产品门面，强调专业、清晰的数据可视化与完整品牌辨识度。
- **UI 方案（评审修订）**：**shadcn/ui（Radix UI 无头基元 + Tailwind CSS）自建设计系统** —— 组件源码复制进仓库、完全自有，样式/交互/无障碍均可控；Tailwind 配置 + CSS 变量承载设计 Token（色板、圆角、间距、字体、阴影）。
  - **为什么不是 Ant Design**：AntD 的强项是开箱即用的企业级组件，但这也构成约束 —— 即便切换主题 Token，表格/表单/弹窗仍有很强的 AntD 辨识度；深度定制常变成与默认样式对抗，CSS-in-JS 包体也偏重。SaaS 端是产品对外展示面，需要的不是“标准企业后台”，而是**可传播的品牌界面**：shadcn/ui 把样式权完全交还给我们，Radix 负责可访问性与键盘/焦点行为，Tailwind 负责原子样式；纯类名 + 源码内组件的形态，也是 AI 编程代理最擅长读写的 UI 代码（与 Harness 目标一致）。
  - **配套库**：**TanStack Table**（计划库、航路分段等数据网格：列定义/排序/筛选/虚拟滚动）、**react-hook-form + zod**（表单与校验）、**react-day-picker**（起飞时间/日期）、**MapLibre GL JS**（航路地图）、**ECharts**（燃油/重量图表）、**sonner**（通知）、**lucide-react**（线框图标）、**cmdk**（命令面板，P1）。
  - **取舍**：shadcn/ui 不提供成品业务表格与复杂表单，需要组装（TanStack Table + 模式化封装）；换来的是 100% 可控的视觉语言。用 `npx shadcn@latest add` 与自有 `components/ui` 扩展减少重复。
  - **回退**：若排期吃紧，可回退 **Ant Design 5 + Token + Tailwind**（出活最快，但品牌辨识度受限）；Arco 为中间选项。M1 前最终确认（附录 B）。
- **页面结构**：
  - `/login` 登录 / 租户选择（配置 OIDC Provider 时显示企业单点登录入口）
  - `/sso/callback` 企业 SSO 回调（换取会话 / 租户选择）
  - `/workspace` 工作台（最近计划、用量、快捷新建）
  - `/plans` 计划库（筛选、状态、搜索）
  - `/plans/new` 新建计划（分步：基本信息 → 机型与载重 → 燃油政策 → 备降/航路 → 计算）
  - `/plans/:id` 计划详情：地图 + 航路分段表 + 燃油分解 + 重量校验 + 备降评分 + 气象/NOTAM + 版本对比 + 导出
  - `/fleet` 机队与性能档案
  - `/navdata` 基础数据只读浏览
  - `/team` 团队与角色
  - `/subscription` 订阅与用量（当前套餐、用量、套餐目录、演示订单/模拟支付）
  - `/developer` API Key / Webhook / 文档入口（P1）
- **视觉与交互**：
  - 主题：航图/仪表语义；色板 `ink #0B1220 / slate #111A2C / sky #38BDF8 / amber #F59E0B / mint #34D399`；数字使用等宽字体（tabular-nums）；亮/暗双主题由 Token 驱动。
  - 布局：左侧导航 + 顶部租户上下文 + 内容区；计算页「左参数、右结果」在宽屏并排，窄屏切 Tab。
  - 地图：航路折线（按高度/风着色）、航路点标签、起降/备降机场图标、风矢量可选；加载时平滑 flyTo。
  - 动效克制：数值滚动、骨架屏、200ms 内过渡；减少无意义动画。
  - 空态/错误态/加载态覆盖；所有计算输出显著展示「演示数据，非签派依据」。
- **代码组织**：`src/app`、`src/pages`、`src/features/flightplan`（表单、地图、结果面板）、`src/api`（生成客户端）、`src/components/ui`（品牌基础组件）、`src/styles`（Tailwind + tokens）、`src/stores`。

### 7.3 前端工程规范

- TypeScript `strict`；路径别名 `@/`；ESLint（含 import 排序、no-floating-promises）+ Prettier。
- 数据请求统一走生成客户端类型；禁止页面内手写 any；服务端状态用 TanStack Query（缓存/重试/失效），UI 状态用 Zustand。
- 环境变量：`VITE_API_BASE_URL`、`VITE_MOCK`（MSW 开关）。
- 主题 Token：`src/styles/tokens.css`（CSS 变量）+ `tailwind.config.ts` 映射；用 `cn()`（clsx + tailwind-merge）与 CVA 管理组件变体；禁止页面写魔法色值，亮/暗主题仅切换 Token。
- 构建产物：静态资源，Docker 多阶段构建 + Nginx（本地 Compose 提供）。

### 7.4 前后端协作流程（快速协作）

```mermaid
flowchart LR
    A[需求/字段变更] --> B[修改 contracts/openapi/*.yaml]
    B --> C[Spectral Lint + openapi-diff]
    C --> D[生成 TS Client 到 packages/api-client]
    D --> E[前端立即使用新类型 + MSW Mock]
    B --> F[后端实现接口 / 契约测试]
    E --> G[联调: 真实网关]
    F --> G
    G --> H[契约测试 + E2E 冒烟]
```

1. **契约先行**：任何 API 变化先改 YAML（评审 DB 方案由后端负责，字段与结构双方确认）。
2. **自动生成**：`pnpm contract:gen` 生成 `packages/api-client`（类型 + 请求函数）与 Mock 处理器（`openapi-msw`）；前端在 Mock 模式下即可开发完整交互。
3. **契约守护**：CI 里 `openapi-diff` 检测破坏性变更；`Spectral` 保证风格一致；后端集成测试校验响应符合契约（`springdoc` 输出 vs 契约或直接契约测试）。
4. **共享词汇**：枚举（状态、错误码、单位）来自契约生成，避免前后端各写一份。
5. **Preview 环境**（P2）：每个 PR 可部署一套临时环境，联调环境自动就绪。
6. **Mock 数据**：MSW 采用接近真实的样例数据（与后端 seed 一致），减少「Mock 通、联调不通」。

---

## 8. Harness Engineering（AI 原生工程脚手架）

> 目标：让 Claude Code / Codex 在这个仓库里「**上手快、改得对、改得快、不越界**」。核心方法论：**规则能自动化就不写文档；写进上下文的只保留高信号、非显而易见的信息；每个产物都必须可执行、可验证、尽量精简。**

### 8.1 设计原则

| 原则 | 落地 |
|---|---|
| 精简优先 | 根 `AGENTS.md` ≤ 80 行；`CLAUDE.md` 只做 `@AGENTS.md` 导入；模块级 `AGENTS.md` ≤ 40 行 |
| 可执行优于描述 | 能做成脚本/hook 的，不写成规则文字；能由工具生成的（Client、Mock），不手写 |
| 一次只给必要上下文 | 领域知识放 Skills，按需加载；模块差异放模块级 `AGENTS.md`，不堆进根文件 |
| 失败早暴露 | 编辑即格式化、停止即快速校验、提交即全量校验；hooks 失败给可读修复提示 |
| 可验证 | 每个规则对应一个检查命令或测试；CI 与本地命令一致 |
| 可演进 | 定期删除过期规则；AGENTS.md 变更走 PR 评审，防止膨胀 |

### 8.2 文件分层与职责

```
AGENTS.md                         # 全仓库唯一的「事实来源」：结构、命令、约定、边界（≤ 80 行）
CLAUDE.md                         # 仅 @AGENTS.md 导入 + Claude Code 特有说明（≤ 10 行）
backend/AGENTS.md                 # Java 约定：分层、命名、迁移、测试、禁止跨库访问
frontend/AGENTS.md                # React 通用约定：admin（Semi）+ saas（shadcn/ui + Tailwind）、权限、生成客户端
backend/.claude/skills/           # 已安装 Java skills：java-spring-boot / java-testing / java-microservices
frontend/.claude/skills/          # 已安装 React/设计 skills：vercel-react-best-practices / vercel-composition-patterns / frontend-design
.claude/
  settings.json                   # hooks 与权限配置（团队共享）
  skills/                         # 项目级 skills（后续补充）；分领域 skills 见 backend/、frontend/
    flightplan-domain/SKILL.md    # 业务领域规则：单位、燃油政策、限制判定（含样例）
    new-api-endpoint/SKILL.md     # 契约→生成→后端实现→测试→客户端 的固定流程
    new-saas-page/SKILL.md        # 新页面脚手架流程（路由/查询/权限/加载态）
    db-migration/SKILL.md         # Flyway 迁移规范 + 回滚注意事项
    harness-maintain/SKILL.md     # 何时/如何增删规则与 hook，防膨胀
  commands/                       # 斜杠命令（可选）：/new-api、/new-page、/verify
  agents/                         # 可选子代理：contract-reviewer、migration-reviewer（P1）
scripts/hooks/
  session-start.sh                # SessionStart：打印分支/工具链/skills 上下文（不阻断）
  after-edit.sh                   # PostToolUse：按文件类型格式化 + 轻量检查（< 2s）
  contract-check.sh               # PostToolUse：契约 YAML 编辑后跑 contract-lint（离线校验 + 破坏性检查）
  guard-bash.sh                   # PreToolUse(Bash)：拦截危险命令 + 脱敏审计日志
  guard-edit.sh                   # PreToolUse(Edit/Write)：保护密钥/生成物/lock/prod 配置 + 审计日志
  verify-fast.sh                  # Stop：委托 scripts/verify-fast.sh
  test-hooks.sh                   # hooks 冒烟测试（make test-hooks / CI）
scripts/contract-lint.py          # 离线 OpenAPI 结构校验 + 破坏性变更检查（PyYAML）
scripts/verify-fast.sh            # 本地/CI 共用：仓库卫生 + 变更范围检查 + 契约 lint
```

**根 `AGENTS.md` 内容骨架（示意，最终 ≤ 80 行）**

```markdown
# AeroTally — Agent Guide

Monorepo: backend/(Java 21 Maven) · frontend/admin/(React+Semi) · frontend/saas/(React+shadcn/ui+Tailwind) · contracts/(OpenAPI)

## Commands
- make up / down           启动/停止本地依赖（Compose）
- make verify-fast         变更范围快速校验（提交前）
- make verify              全量校验（CI 等价）
- pnpm contract:gen        由 OpenAPI 重新生成 TS Client + Mock
- ./mvnw -pl <module> test 单模块测试

## Must-know
- API 变更先改 contracts/openapi/*.yaml，再 `make contract-gen`；禁止手改生成物。
- 单位：NM / kg / ft / kt / UTC；金额与计算用 BigDecimal。
- 多租户：业务表必须有 tenant_id，查询必须经租户拦截器；禁止跨服务直连数据库。
- 新增接口必须带：鉴权、校验、错误码、集成测试、契约更新。
- 演示数据 ≠ 适航数据；输出带 DEMO 标识。

## Do not
- 不要在 service 之间共享数据库或实体类。
- 不要绕过 hooks 提交（`--no-verify` 仅限紧急并说明原因）。
- 不要改动 .claude/ 与 AGENTS.md 之外的冗余说明文档。

## Where to look
- 领域规则 → .claude/skills/flightplan-domain/
- API 流程 → .claude/skills/new-api-endpoint/
- 迁移 → backend/AGENTS.md
```

**`CLAUDE.md`（仅几行）**

```markdown
@AGENTS.md

Claude Code only: hooks are configured in .claude/settings.json.
Scoped skills: backend/.claude/skills/ (Java) and frontend/.claude/skills/ (React). Use project skills in .claude/skills/ for domain and workflows.
```

**Skills（精简、单一职责、带触发词）**

| Skill | 触发场景 | 核心内容 | 资产 |
|---|---|---|---|
| `flightplan-domain` | 涉及航路/燃油/重量/备降/单位 | 单位约定、燃油政策公式、限制判定、输出免责、常见错误 | 领域术语表、示例 JSON |
| `new-api-endpoint` | 新增/修改接口 | 契约→生成→Controller/Service/测试→客户端 的 checklist | 脚本 `scripts/gen-contract.sh` |
| `new-saas-page` | 新增 SaaS 页面 | 路由/查询/权限/加载/空态/错误态模板 | 页面模板 snippet |
| `db-migration` | 改表结构 | Flyway 命名、租户字段、索引、回滚说明 | 迁移模板 |
| `harness-maintain` | 调整 AGENTS/hooks/skills | 何时升级为脚本、如何裁剪、如何验证规则有效 | 检查清单 |

> Skill 保持短小：`SKILL.md` 只放「何时用、步骤、硬约束、指向脚本/参考」；详细资料放同目录 `references/`，按需读取（渐进披露）。

**Hooks（少而有效）**

| Hook 事件 | Matcher | 动作 | 失败行为 |
|---|---|---|---|
| `SessionStart` | — | `session-start.sh`：打印分支/变更数、Java/Node/pnpm/Docker、已装 skills、`.env.local` 状态与常用命令 | 不阻断（exit 0） |
| `PreToolUse` | `Bash` | `guard-bash.sh`：拦截 `rm -rf /`、`git push --force`、push main/master、`--no-verify`、`git reset --hard`、`mvn deploy`、`docker/prod` 推送、`kubectl`/`terraform`、`curl\|sh`、`sudo` 等；写 `.harness/audit.log`（脱敏） | exit 2 block + 原因 |
| `PreToolUse` | `Edit\|Write\|MultiEdit` | `guard-edit.sh`：保护 `.env*`（除 `.env.example`）、`secrets/`、`*.pem`/`*.key`、lockfile、`packages/api-client/src/generated/**`、`application-prod.*`、`.harness/**`；写审计日志 | exit 2 block + 提示 |
| `PostToolUse` | `Edit\|Write\|MultiEdit` | `after-edit.sh`：按扩展名格式化（Java→Spotless，TS→Prettier+ESLint --fix，M1 接线后生效）；`contract-check.sh`：`contracts/openapi/*.yaml` 改动后跑 `contract-lint.py`（结构校验 + 对 HEAD 的破坏性变更检测） | 非零退出反馈给模型自修 |
| `Stop` | — | `verify-fast.sh` → `scripts/verify-fast.sh`：仓库卫生（shell 语法/JSON/YAML/skills 链接）+ 契约 lint + 变更范围编译/lint/测试（M1 起自动生效） | 阻断结束并输出修复命令（< 60s） |

`.claude/settings.json` 示例：

```json
{
  "hooks": {
    "SessionStart": [
      { "hooks": [{ "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/scripts/hooks/session-start.sh" }] }
    ],
    "PreToolUse": [
      { "matcher": "Bash", "hooks": [{ "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/scripts/hooks/guard-bash.sh" }] },
      { "matcher": "Edit|Write|MultiEdit", "hooks": [{ "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/scripts/hooks/guard-edit.sh" }] }
    ],
    "PostToolUse": [
      {
        "matcher": "Edit|Write|MultiEdit",
        "hooks": [
          { "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/scripts/hooks/after-edit.sh" },
          { "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/scripts/hooks/contract-check.sh" }
        ]
      }
    ],
    "Stop": [
      { "hooks": [{ "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/scripts/hooks/verify-fast.sh" }] }
    ]
  }
}
```

> Codex 共用根 `AGENTS.md` 与模块 `AGENTS.md`；`.codex/` 仅放 Codex 特有配置（如需）。同一套脚本被两端复用，避免「一套规则维护两份」。

**关键实现约束（Hooks 工程细节）**

- Hooks 读取 stdin JSON（含 `tool_input.file_path` / `tool_input.command`），必须用 `jq` 安全解析；脚本用 `set -euo pipefail`，输出清晰可操作的错误信息（≤ 10 行）。
- 时间预算：`after-edit.sh` < 2s；`verify-fast.sh` < 60s（仅变更模块/文件范围，缓存 + 并行）。超时自动降级为提示并给出完整命令。
- Hooks 幂等、无副作用、可在本地被 `--no-verify` 绕过（但 CI 仍会拦）。
- 所有 hook 脚本自身有 smoke 测试（`scripts/hooks/test-hooks.sh`，`make test-hooks` / CI 运行），避免脚手架本身成为事故源。

### 8.3 快速高质量迭代

| 手段 | 设计 |
|---|---|
| 一键环境 | `make up` 启动 Postgres/Redis/RocketMQ/Nacos + 服务 + 前端；`make dev` 只起热重载进程 |
| 热重载 | Vite HMR；Spring Boot DevTools（后端改动秒级重启本地进程）；Docker Compose `watch` 可选 |
| 分层验证 | 编辑（格式/静态）→ Stop（定向快速校验 <60s）→ `make verify`（全量 lint/单测/集成/契约/架构）→ CI |
| 定向执行 | `verify-fast.sh` 通过 `git diff --name-only` 映射到模块，只跑受影响模块测试；Maven `-pl module -am` |
| 测试底座 | 单测秒级；集成测试用 Testcontainers（Postgres/Redis，RocketMQ 用 GenericContainer，容器复用）；外部 Provider 用 WireMock |
| 质量护栏 | Spotless、Checkstyle 精简规则、ESLint/Prettier、tsc strict、JaCoCo 核心算法 ≥ 80%、ArchUnit 分层守护、Spectral + openapi-diff |
| 反馈指标 | 单次快速校验 P90 < 60s；全量 `make verify` < 5min；CI 绿色率与失败定位时间纳入回顾 |
| 低摩擦开发 | `make new-endpoint NAME=...`、`make new-page APP=saas NAME=...` 脚手架；种子数据脚本 `make seed` |

### 8.4 快速前后端协作（Contract-first 流水线）

- **单一事实源**：`contracts/openapi/` 是接口唯一权威；后端 Controller 由契约生成/校验（`openapi-generator` 或 springdoc 对照测试），前端 Client/Mock 由同一契约生成。
- **命令**：`make contract-check`（Spectral + openapi-diff）、`make contract-gen`（TS Client 到 `packages/api-client`，MSW handlers 到 `frontend/saas/src/mocks` 与 `frontend/admin/src/mocks`）。
- **工作流**：字段变更 → 改 YAML → 自动生成 → 前端立即有类型与 Mock → 后端实现并跑契约测试 → Preview/联调 → CI 校验。
- **协作约定**：错误码、分页、时间格式、枚举由契约统一；前后端共享 `packages/api-client` 版本；MSW Mock 数据与后端 seed 保持一致（同一份 JSON fixtures）。
- **收益**：前端不被后端阻塞；接口漂移在 CI 暴露；「Mock 通过、联调不通」显著减少；AI 代理改接口时也被同一套契约约束。

### 8.5 Harness 的设计思路与演进

**思路**

1. **先定义「对」**：把必须遵守的硬约束（租户隔离、契约先行、演示数据边界、单位）压缩成 ≤ 80 行的 `AGENTS.md`；其他都给命令而非文字。
2. **把检查左移**：机器能判断的（格式、类型、契约、测试）不靠提醒；能 `hook` 就不放文档；能 `Stop` 时发现就不等 CI。
3. **上下文按需**：领域知识放 Skill、模块约定放模块级 `AGENTS.md`、脚本负责执行；AI 代理无需一次读完整仓库。
4. **最小资产组合**：1 份根 AGENTS.md + 3 份模块 AGENTS.md + 5 个 Skill + 4 个 Hook + 1 个 verify 脚本。每新增一条规则先问：能否变成检查？是否只对某模块？是否可被删除？
5. **正向引导 + 反向护栏**：AGENTS 说明推荐路径与「去哪找」；hooks 负责拦住危险与漂移；两者不重复。

**演进规则**

- 每次回顾：删除 3 个月内未触发的规则；合并重复 Skill；将高频文字规则升级为脚本。
- 若某类错误重复出现 ≥ 2 次 → 增加测试或 hook，而不是加长 AGENTS.md。
- 规则变更走 PR，Reviewer 检查：是否精简、是否可验证、是否与现有检查重复。

**反模式（明确避免）**

- 巨型 `AGENTS.md`/`CLAUDE.md`（数百行、泛泛而谈）；— 与工具机制重复的文档；— 无人执行的规则；— hook 里跑全量慢构建；— 前后端各自维护接口类型；— 生成物被手改。

### 8.6 如何使用（新同学 / AI 代理 Onboarding）

**人**

```bash
# 1. 环境：JDK 21、Maven 3.9、Node 20、pnpm 9、Docker
make bootstrap        # 安装依赖、生成客户端、种子数据准备
make up               # 启动依赖与全部服务
# 管理后台: http://localhost:5173   SaaS: http://localhost:5174
# API 网关: http://localhost:8080   API 文档: http://localhost:8080/api-docs
make verify-fast      # 提交前快速校验
make verify           # 全量校验
```

演示账号（仅本地）：平台管理员 `admin@aerotally.local`；租户管理员 `dispatcher@demo-air.local`；密码由 `make seed` 随机生成并打印（或 `.env.local` 指定），不硬编码、不进 Git。

**AI 代理（Claude Code / Codex）**

1. 在仓库根目录启动即可：自动读取 `AGENTS.md`（Codex）或 `CLAUDE.md` → `@AGENTS.md`（Claude Code），加载 `.claude/settings.json` 的 hooks。
2. 常见任务示例（自然语言即可）：
   - 「按 `new-api-endpoint` 为 flight-plans 增加 `PATCH` 更新航路接口」→ 代理读 Skill → 改契约 → 生成 → 实现 → 测试 → 校验。
   - 「在 SaaS 加一个计划对比页」→ 代理读 `new-saas-page` → 按约定建路由/查询/空态/权限。
   - 「修改燃油计算逻辑」→ 代理读 `flightplan-domain` → 改 Service → 跑相关单测（hooks 自动校验）。
3. 交互原则：先看 `AGENTS.md` 的 Where to look，再按 Skill 执行；不直接手改生成物与关键配置（hooks 会拦）。

---

## 9. 工程结构

```
AeroTally/
├── AGENTS.md
├── CLAUDE.md
├── README.md
├── Makefile
├── docker-compose.yml
├── .env.example
├── .claude/
│   ├── settings.json
│   ├── skills/ {flightplan-domain, new-api-endpoint, new-saas-page, db-migration, harness-maintain}/
│   ├── commands/
│   └── agents/                      # P1
├── scripts/
│   ├── hooks/ {session-start.sh, guard-bash.sh, guard-edit.sh, after-edit.sh, contract-check.sh, verify-fast.sh, test-hooks.sh}
│   ├── contract-lint.py
│   ├── gen-contract.sh
│   ├── seed-data.sh
│   └── verify-fast.sh
├── contracts/
│   ├── openapi/{iam,navdata,weather,flightplan}.yaml
│   └── spectral.yaml
├── packages/
│   └── api-client/                  # 生成物（TS 类型 + 请求函数）
├── backend/
│   ├── pom.xml                      # parent (M1)
│   ├── AGENTS.md
│   ├── .agents/skills/              # Java skills（canonical）
│   ├── .claude/skills/              # 软链 → .agents/skills（Claude Code）
│   ├── skills-lock.json
│   ├── common/{common-core, common-security, common-test}/
│   ├── gateway-service/
│   └── services/
│       ├── iam-service/
│       ├── navdata-service/
│       ├── aero-info-service/
│       └── flightplan-service/
├── frontend/
│   ├── AGENTS.md
│   ├── .agents/skills/              # React/设计 skills（canonical）
│   ├── .claude/skills/              # 软链 → .agents/skills（Claude Code）
│   ├── skills-lock.json
│   ├── admin/                       # React + Semi Design
│   └── saas/                        # React + shadcn/ui (Radix) + Tailwind + TanStack Table + MapLibre + ECharts
├── fixtures/                        # 共享 seed / mock JSON（前后端一致）
├── docs/
│   └── project-design.md            # 本文档
└── .github/workflows/ci.yml
```

---

## 10. 测试策略

| 层级 | 范围 | 工具 | 目标 |
|---|---|---|---|
| 单元测试 | 燃油/重量/航路/备降计算、校验器、映射 | JUnit 5 + AssertJ + Mockito | 核心算法逻辑覆盖 ≥ 80%；边界用例（超重、缺数据、异常天气） |
| 切片测试 | Controller 参数校验/鉴权、Mapper、租户拦截器 | `@WebMvcTest` / `@MybatisTest` | 接口行为与安全约束 |
| 集成测试 | 服务 + PG/Redis/RocketMQ；服务间调用 | Testcontainers + `@SpringBootTest` + WireMock（navdata / aero-info / iam） | 关键链路真实依赖可运行 |
| 契约测试 | 实现响应符合 OpenAPI | openapi-diff + 响应校验（或契约测试库） | 前后端契约漂移在 CI 暴露 |
| 架构测试 | 分层、依赖方向、禁止跨库、包结构 | ArchUnit | 守住架构原则 |
| 前端测试 | 组件/表单校验/关键交互 | Vitest + Testing Library；MSW 驱动 | 关键路径可用 |
| E2E 冒烟 | 登录 → 新建计划 → 计算 → 查看 → 导出（含管理后台建租户/成员/机队） | Playwright（`e2e/`，`scripts/e2e.sh`） | Demo 成功标准自动化；截图输出到 `e2e/artifacts/` |

CI 流程（`.github/workflows/ci.yml`）：`contract:check` → 后端 `mvn verify`（含测试与 ArchUnit）→ 前端 `pnpm lint && pnpm test && pnpm build` → E2E 冒烟 → 产物镜像/报告；带依赖缓存以控制时长。

---

## 11. 迭代计划（里程碑）

| 里程碑 | 交付物 | 完成标准 |
|---|---|---|
| **M0 脚手架** | 仓库结构、AGENTS.md、CLAUDE.md、hooks、Makefile、Compose 基础、CI 骨架 | `make verify-fast` 可跑；AI 代理能按 AGENTS.md 正确工作 |
| **M1 骨架与契约** | 5 个服务空骨架、健康检查、网关静态路由、IAM 登录、OpenAPI 与生成客户端、Mock。先验证 Boot 与 Spring Cloud Alibaba 的版本组合 | 本地一键起；登录打通；前端可基于 Mock 开发 |
| **M2 计算主路径** | 种子航行数据、aero-info Mock、§6.2 纯函数与单测、预览/保存、配额同步扣减、OFP | 计算 API 与燃油公式单测通过。不依赖异步队列、单飞锁和监控聚合 |
| **M3 SaaS 工作台** | 登录、工作台、新建计划、结果页、计划库、机队、导出 | 可完成 Demo 成功标准第 2 条 |
| **M4 管理后台与旁路** | 租户/套餐、审计消费、监控 BFF、AIRAC 导入发布；RocketMQ outbox 中继 | 可完成 Demo 成功标准第 3、4 条 |
| **M5 打磨与交付** | 异步批量、Bulkhead/单飞、E2E、CI、演示脚本 | Demo 成功标准 1–6 全部满足 |

---

## 12. 部署、运行与交付

### 12.1 本地 Compose 拓扑

| 组件 | 端口 | 说明 |
|---|---|---|
| gateway-service | 8080（对宿主机发布） | 唯一业务入口 |
| iam / navdata / aero-info / flightplan | 8081–8084（仅 Compose 网络） | 不对宿主机映射，避免绕过网关 |
| frontend/admin | 5173 | 管理后台 |
| frontend/saas | 5174 | SaaS |
| PostgreSQL 16 + PostGIS | 5432 | 4 个库 |
| Redis 7 | 6379 | 缓存/限流 |
| RocketMQ 5 (Namesrv + Broker) | 9876 / 10911 | 事件（remoting 接入） |
| RocketMQ Dashboard | 8088 | 消息查询/堆积/重试/轨迹（建议开启） |
| Nacos | 8848 | 注册与配置（本地可简化） |
| Prometheus / Grafana | 9090 / 3000 | 观测（可选 profile） |
| Mock Provider（aero-info-service 内置） | — | 离线可用 |

### 12.2 配置与安全

- 所有密钥/连接串通过环境变量（`.env.local` 不入库；`.env.example` 给默认值）；演示账号密码由 seed 生成并输出。
- JWT：access 15min、refresh 7d 轮换；多租户选择用 5 分钟 `selectionToken`（`aud=at-tenant-select`），用过即废，不能当 access。密码 BCrypt；登录失败限流。
- CORS：只允许 `http://localhost:5173` 与 `http://localhost:5174`，`Allow-Credentials: true`。Refresh Cookie 为 `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`。演示必须用 localhost 打开页面；用局域网 IP 的 HTTP 时浏览器不会保存 `Secure` Cookie。
- 网关与各服务都验签。服务端口不映射到宿主机。
- 审计：登录、租户/订阅变更、数据导入、计划计算与导出、权限变更。

### 12.3 交付方式

- GitHub 仓库（main 分支保护 + PR + CI）或打包 zip（含 `README.md`、`docs/`、`AGENTS.md`、源码、Compose 与启动脚本）。交付前执行 `make verify` 与 E2E 冒烟，确认全新环境可复现启动。

---

## 13. 风险、合规与取舍

| 风险/约束 | 应对 |
|---|---|
| 算法精度非适航级 | 明确声明仅 Demo；算法接口化，可替换真实引擎；输出带免责标识 |
| 商业航行数据版权（ARINC 424 等） | 仅使用公开/样例数据；不包含任何受版权保护的商业数据库 |
| 气象/NOTAM 真实源接入成本与合规 | 内置 Mock Provider + 适配接口；真实源作为配置项按需接入 |
| 开放范围导致过度设计 | P0/P1/P2 分级；里程碑强制验收；不引入服务网格/ES/规则引擎 |
| 多租户隔离缺陷 | 网关 + 租户上下文 + 拦截器 + 测试用例「A 租户访问 B 租户数据」回归 |
| Harness 自身膨胀 | §8.5 演进规则 + M5 前专项裁剪；hooks 有测试与时间预算 |
| AI 代理改动风险 | 契约与 hooks 约束 + 关键路径保护 + 测试/CI 兜底 |

---

## 14. 术语表

| 术语 | 含义 |
|---|---|
| OFP | Operational Flight Plan，运行飞行计划（签派放行依据的飞行计划文件） |
| AIRAC | Aeronautical Information Regulation and Control，航行情报定期制（28 天周期） |
| METAR / TAF | 机场实况 / 机场预报 |
| NOTAM | 航行通告 |
| SIGMET | 重要气象情报 |
| MTOW / MLW / MZFW | 最大起飞重量 / 最大着陆重量 / 最大零油重量 |
| ZFW / TOW / LW / DOW | 零油重量 / 起飞重量 / 着陆重量 / 基本使用空重 |
| CI | Cost Index，成本指数 |
| ETOPS | 双发延程运行 |
| WCA / TAS / GS | 风修正角 / 真空速 / 地速 |
| OFP PDF | 计划导出件 |
| PBN | 基于性能的导航 |
| Harness Engineering | 为 AI 编程代理搭建可复用、可验证的工程上下文与自动化反馈回路的实践 |

---

## 附录 A：参考对标

- Lido/Flight（Lufthansa Systems）—— 航线优化、燃油与性能、4D 航迹、OFP
- Jeppesen JetPlan（Boeing）—— 飞行计划与燃油、载重与平衡、气象集成
- Sabre AirCentre Flight Plan Manager —— 航路、燃油、ETA、签派集成
- NAVBLUE（Airbus）—— 飞行计划与性能数据服务

## 附录 B：待评审项（Open Questions）

1. SaaS 前端 UI 方案：shadcn/ui + Radix + Tailwind（默认已定）vs Ant Design 5 + Token（回退，出活快）vs Arco；M1 前最终确认。
2. 地图底图来源与离线瓦片方案（MapLibre 底图样式/瓦片托管）。
3. 真实气象/NOTAM 源是否接入（以及接口预算/合规）。
4. 是否在 P1 引入 RocketMQ 之外的工作流/任务编排（Demo 默认不引入）。
5. 多租户隔离是否需要升级到 schema-per-tenant 演示。
6. M1 验证 `rocketmq-spring-boot-starter` 2.3.6 与 Spring Boot 3.3.x 的兼容性；P2 再评估 5.x gRPC 客户端 + Proxy。
7. Spring Cloud 2023.0.3 起兼容 Boot 3.3，Spring Cloud Alibaba 2023.x 官方矩阵仍是 Boot 3.2.x。M1 先跑通 Nacos discovery/config。不兼容则把 Boot 降到 3.2.12+，与 SCA 2023.0.1.x 对齐，业务代码不变。

本轮已关闭，不再作为开放问题：预览计算不落库；机队表在 `at_flightplan`；燃油政策是全局模板；配额由 iam 同步扣减；事件名使用 `at-*`；服务调用用 HTTP Interface；PDF 用 Thymeleaf + OpenHTMLtoPDF；P0 不计算重心；管理后台套餐路由是 `/subscription-plans`。
