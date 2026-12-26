# 航筹 AeroTally · 功能设计（Functional Design）

| 项 | 内容 |
| --- | --- |
| 对应主设计 | `docs/project-design.md` v1.3 |
| 对应后端设计 | `docs/backend-design.md` v1.2 |
| 版本 | v1.1 |
| 日期 | 2026-12 |
| 读者 | 前端、后端、测试、AI 代理 |

> **定位**：把主设计文档 §3（业务功能）与 §7（前端页面）细化为**可排期的页面功能规格 + 字段 + 交互 + 接口清单 + 权限/校验**，作为前后端并行实现的共同依据。
>
> **如何使用**：前端按 §2–§4 做页面与交互、按 §6 接接口、按 §7 做字段与校验；后端按 §6 逐条写 OpenAPI 契约并实现、按 §7 落实枚举/校验/错误码；测试按 §8 验收。**最终字段类型以 `contracts/openapi/*.yaml` 为准**，本文定义功能所需的接口全集。

---

## 1. 角色与权限

### 1.1 角色

| 角色码 | 端 | 说明 |
| --- | --- | --- |
| `PLATFORM_ADMIN` | 管理后台 | 平台运营：租户/套餐/平台用户/航空基础数据/运行监控/审计 |
| `TENANT_ADMIN` | SaaS | 租户内最高权限：团队、机队、飞行计划、订阅查看与演示套餐切换 |
| `DISPATCHER` | SaaS | 签派员：飞行计划创建/计算/导出，机队与基础数据只读 |
| `VIEWER` | SaaS | 只读：查看计划、机队、基础数据 |
| `API_CLIENT`（P1） | OpenAPI | 集成方 API Key；按 Key 的 scopes 受限 |

### 1.2 权限码清单

| 权限码 | 说明 |
| --- | --- |
| `flightplan:read` | 查看计划、版本、导出预览 |
| `flightplan:create` | 新建计划 / 预览计算 / 复制 |
| `flightplan:update` | 编辑草稿 / 重算 |
| `flightplan:delete` | 归档 / 删除计划 |
| `flightplan:export` | 导出 OFP（HTML/PDF） |
| `fleet:read` | 查看机队与机型性能 |
| `fleet:write` | 新增/编辑/停用机号 |
| `team:read` | 查看团队成员 |
| `team:manage` | 添加/改角色/启停成员 |
| `subscription:read` | 查看订阅、额度、用量与套餐目录 |
| `subscription:manage`（P2） | 创建演示订阅订单并模拟支付（租户管理员） |
| `navdata:read` | 只读浏览机场/航路/航路点/机型/燃油政策 |
| `navdata:write` | 管理航空基础数据、AIRAC、机型与燃油模板 |
| `tenant:manage` | 管理租户、套餐、订阅、平台用户（管理后台） |
| `audit:read` | 查看审计/登录日志 |
| `monitor:read` | 查看运行监控与仪表盘 |
| `developer:manage`（P1） | 管理 API Key / Webhook |
| `setting:manage`（P1） | 管理平台配置/字典 |

### 1.3 权限矩阵

| 权限码 | PLATFORM_ADMIN | TENANT_ADMIN | DISPATCHER | VIEWER |
| --- | --- | --- | --- | --- |
| `flightplan:read` | — | ✓ | ✓ | ✓ |
| `flightplan:create` | — | ✓ | ✓ | — |
| `flightplan:update` | — | ✓ | ✓ | — |
| `flightplan:delete` | — | ✓ | ✓ | — |
| `flightplan:export` | — | ✓ | ✓ | — |
| `fleet:read` | — | ✓ | ✓ | ✓ |
| `fleet:write` | — | ✓ | — | — |
| `team:read` | — | ✓ | — | — |
| `team:manage` | — | ✓ | — | — |
| `subscription:read` | — | ✓ | — | — |
| `subscription:manage` | — | ✓ | — | — |
| `navdata:read` | ✓ | ✓ | ✓ | ✓ |
| `navdata:write` | ✓ | — | — | — |
| `tenant:manage` | ✓ | — | — | — |
| `audit:read` | ✓ | — | — | — |
| `monitor:read` | ✓ | — | — | — |
| `developer:manage` | — | ✓ | — | — |
| `setting:manage` | ✓ | — | — | — |

- 平台管理员不直接进入 SaaS 租户业务（不在矩阵内给 `flightplan:*`）；如后续需要 impersonation，必须单独设计并审计。
- 前端按权限控制菜单与按钮显隐（`usePermission`）；**后端仍独立校验**（`@PreAuthorize` + 租户隔离），不依赖前端隐藏。
- 权限变更默认在 refresh 后生效；如需即时生效由 `ver` 校验实现（后端设计 §2.4）。

---

## 2. 信息架构与路由

### 2.1 SaaS 云服务路由

| 路由 | 页面 | 进入权限 | 优先级 |
| --- | --- | --- | --- |
| `/login` | 登录（含可选企业 SSO） | 公开 | P0 |
| `/sso/callback` | 企业 SSO 回调（换取会话） | 公开 / sso_ticket Cookie | P2 |
| `/select-tenant` | 租户选择（登录流程内） | 公开 / selectionToken | P0 |
| `/workspace` | 工作台 | 登录 | P0 |
| `/plans` | 计划库 | `flightplan:read` | P0 |
| `/plans/new` | 新建计划向导 | `flightplan:create` | P0 |
| `/plans/batch` | 批量计算（异步任务） | `flightplan:create` | P1 |
| `/plans/:id` | 计划详情 | `flightplan:read` | P0 |
| `/plans/:id/edit` | 编辑草稿（复用向导） | `flightplan:update` | P1 |
| `/plans/compare` | 计划/版本对比 | `flightplan:read` | P1 |
| `/fleet` | 机队与性能档案 | `fleet:read` | P0 |
| `/navdata` | 基础数据浏览 | `navdata:read` | P0 |
| `/team` | 团队与权限 | `team:read` | P0 |
| `/subscription` | 订阅与用量 | `subscription:read` | P0 |
| `/developer` | 开发者（API Key/Webhook） | `developer:manage` | P1 |

**外壳（AppShell）**：左侧导航（工作台、计划库、新建计划[主按钮]、机队与性能、基础数据、团队与权限、订阅与用量、开发者[P1]）+ 顶栏（全局搜索[P1，已实现]、时间显示切换 UTC/本地、通知、租户名、用户菜单/退出）+ 内容区。默认落地页 `/workspace`。

### 2.2 系统管理后台路由

| 路由 | 页面 | 进入权限 | 优先级 |
| --- | --- | --- | --- |
| `/login` | 管理员登录 | 公开 | P0 |
| `/dashboard` | 运营概览 | `monitor:read` | P0 |
| `/tenants` | 租户管理 | `tenant:manage` | P0 |
| `/tenants/:id` | 租户详情 | `tenant:manage` | P0 |
| `/subscription-plans` | 套餐与订阅 | `tenant:manage` | P0 |
| `/users` | 平台用户与角色 | `tenant:manage` | P0 |
| `/navdata` | 航空基础数据管理 | `navdata:write` | P0 |
| `/templates` | 机型与燃油模板 | `navdata:write` | P0 |
| `/monitor` | 运行监控 | `monitor:read` | P0 |
| `/audit` | 审计日志 | `audit:read` | P0 |
| `/settings` | 系统配置 | `setting:manage` | P1 |

**外壳**：左侧导航分组 —— 运营（仪表盘、租户管理、套餐与订阅、平台用户）、数据（航空数据、机型与燃油模板）、运行（运行监控、审计日志）、系统（系统配置[P1]）；顶栏为平台管理员用户菜单。

### 2.3 通用页面与交互规范

| 场景 | 规范 |
| --- | --- |
| 列表页 | 筛选区（重置/应用）+ 表格 + 服务端分页（默认 size=20，可选 20/50/100）+ 总数；筛选/分页/排序同步 URL query；加载骨架屏；空态（无数据 → 说明 + 主操作；无匹配 → 说明 + 重置筛选）；错误态可重试；行操作 ≤3 个，超出收进「更多」 |
| 表单/弹窗 | 必填 `*`；即时校验（onBlur）+ 提交校验；服务端 `details[].field` 映射到字段并滚动定位；提交按钮 loading 且防重复提交；成功 toast；关闭弹窗有脏数据时确认 |
| 详情页 | 头部（标题 + 状态 Badge + 主操作）；摘要信息卡；分区/Tabs；只读展示为主，操作按状态 + 权限显隐；不存在的资源统一 404 文案 |
| 状态 Badge | `DRAFT` 灰、`CALCULATED` 绿、`ARCHIVED` 深灰；`ACTIVE` 绿、`SUSPENDED` 红；`QUEUED` 灰、`RUNNING` 蓝、`SUCCEEDED` 绿、`FAILED` 红；`DRAFT/ACTIVE/EXPIRED`（AIRAC） |
| 数值/单位 | 距离 1 位小数 + `NM`；燃油/重量整数 + `kg`；高度 + `ft`；速度 + `kt`；时间（时长）整数 + `min`；时间点默认 `YYYY-MM-DD HH:mm UTC`，顶栏可切换本地时间显示为 `YYYY-MM-DD HH:mm UTC±HH:mm`（偏好持久化 localStorage，输入/筛选控件仍为 UTC；P1，已实现）；坐标 4–6 位小数 |
| 反馈 | 成功 toast；业务失败 error toast / 行内错误；破坏性操作二次确认（归档、停用、吊销、发布 AIRAC） |
| 演示标识 | SaaS 结果与导出件固定展示「演示数据，非签派依据」；结果中带 `warnings[]` 时顶部告警条汇总 |
| 权限 | 菜单/按钮按权限显隐；无权限路由跳 403 或回工作台；接口 403 统一处理 |

---

## 3. SaaS 云服务页面功能设计

### 3.1 登录与租户选择 `/login` `/select-tenant`

- **目标**：完成登录并确定当前租户；静默续期。
- **布局**：左侧品牌/产品介绍（航筹 AeroTally），右侧登录卡片。
- **字段**：`email`（必填，邮箱格式）、`password`（必填，密码框）、`tenantCode`（可选，知道租户代码时直接指定）、记住邮箱（仅存 email）。
- **交互流程**：
  1. 提交 `POST /api/v1/auth/login`（`credentials: include`）。
  2. 单租户成功：access token 存内存 → 跳 `/workspace`。
  3. 成功但 `requiresTenantSelection=true`：此时没有 access，也没有 refresh Cookie。展示租户选择卡片（租户名/代码/角色）→ `POST /api/v1/auth/select-tenant`，`Authorization` 携带 5 分钟、单次使用的 `selectionToken`，body 为 `{membershipId}` → 换取 access → 跳 `/workspace`。
  4. 应用启动调用 `POST /api/v1/auth/refresh`（HttpOnly Refresh Cookie）恢复会话；失败回 `/login`。
  5. 退出：`POST /api/v1/auth/logout`，清理内存 access 并回 `/login`。
- **错误**：401 `INVALID_CREDENTIALS`（行内提示）、423 `ACCOUNT_LOCKED`（显示锁定分钟）、403 `TENANT_DISABLED`（提示联系管理员）、429（稍后重试）。
- **状态**：提交中禁用按钮；行内错误；已锁定时倒计时提示。
- **企业 SSO（P2，可选）**：
  - 登录页加载 `GET /api/v1/auth/sso/providers`；仅在配置了可用 OIDC Provider 时显示「或使用企业单点登录」分组与各 Provider 按钮，未配置时完全隐藏。
  - 点击按钮调用 `GET /api/v1/auth/sso/{providerCode}/start`，浏览器跳转到返回的 `authorizationUrl`（授权码 + PKCE S256 + state + nonce）。
  - IdP 回调 `GET /api/v1/auth/sso/{providerCode}/callback` 由 iam 处理：校验 state 并一次性消费 → 用授权码 + code_verifier 换取 token → 通过 Provider JWKS 校验 ID Token 签名、issuer、audience、nonce 与 `email_verified` → 写入短时单次 `sso_ticket` HttpOnly Cookie → 302 到 `/sso/callback`。
  - 回调页调用 `POST /api/v1/auth/sso/exchange` 消费 ticket 换取与密码登录一致的 `LoginResult`（单租户直接进入会话；多租户进入租户选择）；成功跳 `/workspace`，失败展示错误并可返回登录。
  - SSO 不自动开通账号：ID Token 中已验证邮箱必须对应一个启用中的本地用户，否则返回 403（审计 `login.failure` / `SSO_ACCOUNT_UNAVAILABLE`）；登录成功审计含 `authMethod=SSO` 与 `provider`。
  - 回调失败统一 302 到 `/sso/callback?ssoError=<code>`（如 `UNAUTHORIZED`、`FORBIDDEN`、`TENANT_DISABLED`、`SERVICE_UNAVAILABLE`），由登录页映射为行内提示。

### 3.2 工作台 `/workspace`

- **目标**：一屏进入日常工作（看近期、看用量、快速新建）。
- **页面元素**：
  - 欢迎语 + 当前租户名称/代码。
  - 概览卡：本月计算用量（`calcUsed / calcQuota` + 进度条，≥80% 警示色）、草稿数、已计算数。
  - 最近计划（最近 5 条）：计划号、航线（`ZSPD → ZBAA`）、ETD(UTC)、状态 → 点击进详情；空态显示 CTA「新建飞行计划」。
  - 快捷操作：新建飞行计划、计划库。
  - 提示条：演示数据声明；配额接近/已超限提示。
- **接口**：`GET /api/v1/workspace/summary`。
- **响应关键字段**：`usage{period,calcUsed,calcQuota}`、`counts{draft,calculated}`、`recentPlans[]`、`notices[]`。
- **权限**：任意已登录 SaaS 用户。

### 3.3 计划库 `/plans`

- **筛选**：`q`（计划号/起降机场模糊）、`status`（ALL / DRAFT / CALCULATED / ARCHIVED）、`from`/`to`（创建日期）、`sort`（createdAt desc 默认 / etd asc）。
- **表格列**：计划号、航线（起→降）、机型/机号、ETD(UTC)、状态、创建人、创建时间、操作。
- **行操作**：
  - 查看 → `/plans/:id`
  - 重算（CALCULATED）→ `POST /api/v1/flight-plans/{id}/recalculate`（确认后 loading，成功后刷新并进入详情）
  - 复制 → `/plans/new?copyFrom={id}`（取原输入预填，不带旧结果）
  - 导出 → 下拉 HTML / PDF（`GET /api/v1/flight-plans/{id}/ofp`，`format=html` 或 `pdf`）
  - 归档/删除 → `DELETE /api/v1/flight-plans/{id}`（二次确认；CALCULATED 置为 ARCHIVED，DRAFT 逻辑删除）
- **分页**：服务端；`page` 从 1 开始，`size` 20/50/100；显示总数；筛选条件写入 URL。
- **空态/错误**：无任何计划 → 「还没有飞行计划」+ 新建 CTA；筛选无结果 → 「无匹配结果」+ 重置；加载骨架；请求失败重试。
- **接口**：`GET /api/v1/flight-plans`、`POST /api/v1/flight-plans/{id}/recalculate`、`GET /api/v1/flight-plans/{id}/ofp`、`DELETE /api/v1/flight-plans/{id}`。
- **权限**：`flightplan:read`（操作按钮再按对应权限）。

### 3.4 新建计划向导 `/plans/new`

- **布局**：顶部 5 步步骤条（基本信息 → 机型与载重 → 燃油政策 → 备降与航路 → 检查并计算）+ 表单区；Step 5 为只读汇总 + 预览结果面板。
- **支持**：`?copyFrom={id}` 预填；`/plans/:id/edit` 复用本页做 DRAFT 编辑（回填并 PATCH）。
- **步骤与字段**：

| Step | 字段 | 控件 / 数据源 | 校验 |
| --- | --- | --- | --- |
| 1 基本信息 | `origin` | 机场搜索选择（`GET /api/v1/airports?q=`），展示 ICAO + 名称/城市 | 必填、4 位 ICAO、存在 |
| | `destination` | 同上 | 必填、存在、≠ origin |
| | `etdUtc` | 日期 + 时间（明确标注 UTC）；默认下一个整点 | 必填；范围 `now-24h ~ now+10d` |
| | `routeMode` | AIRWAY（航路）/ GREAT_CIRCLE（大圆直飞） | 必填，默认 AIRWAY |
| | `routeText` | 文本，示例 `ZSPD A593 PUD ZBAA` | AIRWAY 时必填，≤1000 字符。文法见主文档 §6.2：以起飞机场开头、降落机场结尾，航路代号形如 `A593`，未知 token 返回 400。GREAT_CIRCLE 可空并被忽略 |
| 2 机型与载重 | `aircraftType` | 下拉（`GET /api/v1/aircraft-types`），显示机型名与摘要（TAS/MTOW） | 必填、存在 |
| | `registration` | 可选下拉（`GET /api/v1/fleet/aircraft?aircraftTypeId=&status=ACTIVE`） | 若填写须属于当前租户且匹配机型 |
| | `payloadKg` | 整数输入 | 必填，0–1,000,000 |
| | `zfwKg` | 只读展示：`DOW + payloadKg`（后端计算） | — |
| | `costIndex` | 数字输入 | 必填，0–999，默认 30。P0 只按主文档修正真空速，不改变油耗常数 |
| | `cruiseAltitudeFt` | 数字/下拉 | 必填，5,000–45,000，步长 1,000 |
| 3 燃油政策 | `fuelPolicyId` | 下拉（`GET /api/v1/fuel-policies`），下方展示策略摘要（应急比例、最终储备分钟、等待流量、滑行油、滑行分钟） | 必填、存在。模板都是平台级；带油开关只展示，P0 计算结果里带油量恒为 0 |
| | `extraFuelKg` | 数字输入 | 可选，0–100,000，默认 0 |
| 4 备降与航路 | `alternateIcao` | 可选机场搜索选择 | 若填写：存在、≠ origin/destination |
| | `alternateRadiusNm` | 数字输入 | 可选，50–500，默认 200；留空 `alternateIcao` 时用于自动推荐 |
| | `etopsMinutes` | 下拉：关闭 / 60 / 90 / 120 / 180 / 240 分钟 | 可选，0（关闭）或 60–370 分钟，默认关闭；演示级 ETOPS 评估，不作为放行依据 |
| 5 检查并计算 | — | 只读汇总（分组）+ 「预览计算」「保存草稿」「保存并生成」 | 汇总显示缺失/错误项并可点击跳回对应步骤 |

- **Step 5 行为**：
  - **预览计算** → `POST /api/v1/flight-plans/calculate`（`persist=false`）+ `Idempotency-Key`；成功后在当前页展示结果摘要面板（距离/时间/燃油/重量限制/备降 Top3/4D 航迹/ETOPS 评估/warnings），提供「保存为计划」。预览不落库、不占版本、不扣配额。重心显示「未计算」。
  - **保存草稿** → `POST /api/v1/flight-plans`（`draft=true`）→ 状态 DRAFT，跳 `/plans/:id`。
  - **保存并生成** → `POST /api/v1/flight-plans`（`draft=false`，`calculate=true` 默认）→ 状态 CALCULATED（version 1），返回 planId + result → 跳 `/plans/:id`。
  - **编辑草稿（复用）**：保存 `PATCH /api/v1/flight-plans/{id}`；计算 `POST /api/v1/flight-plans/{id}/recalculate`（生成版本 v1）。
- **提交与错误**：提交按钮 loading + 禁用重复；`Idempotency-Key` 在同一提交尝试保持不变，成功后重置；服务端 `details[].field` 定位到所属步骤并标红；`QUOTA_EXCEEDED` → 提示升级/联系管理员；`QUOTA_UNAVAILABLE` → 提示稍后重试；`CALC_BUSY` → 按 `Retry-After` 提示稍后重试。重量超限仍是 200，用 warning 展示。
- **接口**：`GET /api/v1/airports`、`GET /api/v1/aircraft-types`、`GET /api/v1/fleet/aircraft`、`GET /api/v1/fuel-policies`、`POST /api/v1/flight-plans/calculate`、`POST /api/v1/flight-plans`、`PATCH /api/v1/flight-plans/{id}`、`POST /api/v1/flight-plans/{id}/recalculate`。
- **权限**：`flightplan:create`（编辑草稿需 `flightplan:update`）。

### 3.5 计划详情 `/plans/:id`

- **头部**：计划号 + 状态 Badge + 版本 `vN` + 航线 + 创建/计算时间 + 操作按钮区（按状态与权限显隐）。
  - DRAFT：编辑、计算/生成、删除
  - CALCULATED：重算、复制、导出 OFP（HTML/PDF）、归档
  - ARCHIVED：复制（只读）
- **摘要卡**：总距离（NM）、空中时间、总时间（block）、起飞重量、着陆重量、起飞油量、告警数。
- **主区域**：
  - **地图卡**（MapLibre）：航路折线、航路点、起降/备降机场标记、图例；点击航段高亮分段表对应行；DRAFT 无结果时显示空态「尚未计算」+ 计算 CTA。WebGL 不可用时地图降级为文字提示，详情页其余区块与分段表仍可用。
  - **Warnings 面板**：渲染 `warnings[]`（code/message/severity）；固定显示 `DEMO_DATA_NOT_FOR_DISPATCH`；`WEATHER_STALE` / `NOTAM_UNAVAILABLE` / `WEIGHT_LIMIT_EXCEEDED` / `ALTERNATE_NONE` 等按严重级别着色。
- **Tabs**：
  1. **航路分段**：seq、from、to、airway、distanceNm、trueCourseDeg、风（dir/kt）、groundSpeedKt、timeMin、fuelKg、altitudeFt；DRAFT 空态。
  2. **4D 航迹**：航迹点表（seq、ident、phase、timeUtc、elapsedMin、altitudeFt、lat/lon）与简化剖面说明；旧快照缺失时显示空态。
  3. **ETOPS**：规则时间、单发改航速度、应急半径、最大改航距离/时间、是否超限、合格机场数、关键点（坐标/累计时间/最近机场/距离/时间）、距航路最近的合格机场表与演示免责说明；未启用时显示「未启用」空态。
  4. **燃油与重量**：燃油分解（taxi/trip/contingency/alternate/finalReserve/extra/tankering，takeoffFuelKg、landingFuelKg）+ 重量校验（dow/zfw/tow/lw 与 mtow/mlw/mzfw、cgPct、limitsOk、limitingFactor、maxPayloadKg）；超限红色高亮并展示建议。
  5. **备降与气象**：备降场表（rank、icao、name、distanceNm、weatherOk、score、reason）+ 气象/NOTAM 摘要（METAR/TAF、SIGMET、NOTAM 列表；展示 source/stale/有效期）。METAR/TAF/NOTAM 来自计算快照，SIGMET 由页面实时调用 `GET /api/v1/weather/sigmets` 获取当前有效通告（演示 Mock 数据，加载/错误/空态齐全）。
  6. **版本历史**：版本列表（version、calculatedAt、触发人、navdataCycle、weatherSnapshotAt）+ 查看指定版本（只读）+ 对比入口（P1）。
- **OFP**：点击导出 → 打开 HTML 预览或下载 PDF（加载态、防重复点击）；内容含免责声明。
- **空态/错误**：DRAFT 无 result → 各区块空态并提示先计算；404 统一为「计划不存在或无权访问」；请求失败重试。
- **接口**：`GET /api/v1/flight-plans/{id}`、`GET /api/v1/flight-plans/{id}/versions`、`GET /api/v1/flight-plans/{id}/versions/{version}`、`POST /api/v1/flight-plans/{id}/recalculate`、`GET /api/v1/flight-plans/{id}/ofp`、`DELETE /api/v1/flight-plans/{id}`。
- **权限**：`flightplan:read`（重算/导出/删除按对应权限）。

### 3.6 计划对比 `/plans/compare`（P1）

- **入口**：计划库/详情选择两份计划（或同一计划的两个版本）→ `/plans/compare?left={planId}@{version}&right={planId}@{version}`。
- **内容**：摘要差异（距离、时间、燃油、重量 delta）；航路分段 diff（新增/删除/变化高亮）；燃油分项 delta；重量限制差异；备降场差异。
- **接口**：`POST /api/v1/flight-plans/compare`，body `{left:{planId,version?}, right:{planId,version?}}`。
- **说明**：未实现时隐藏入口；不阻塞 P0。

### 3.7 机队与性能 `/fleet`

- **Tabs**：机队（默认）/ 机型性能（只读）/ 燃油政策（只读）。
- **机队**：表格（注册号、机型、状态、更新时间、操作）；新增/编辑弹窗字段：`registration`（必填，2–10 位大写字母数字/连字符，如 `B-0001`）、`aircraftTypeId`（必填下拉）、`status`（ACTIVE / INACTIVE）。删除=停用（软）；被计划引用的机号停用后仍可展示历史计划。
- **机型性能（只读）**：表（icaoCode、name、tasKt、fuelFlowKgH、mtow/mlw/mzfw/dow、maxFuelKg）；点击查看详情（含性能参数摘要）。
- **燃油政策（只读）**：表（name、contingencyPct、finalReserveMin、holdingFlowKgH、taxiKg、taxiMin）。全部是平台模板。
- **接口**：机号 `GET/POST/PATCH /api/v1/fleet/aircraft` 由 flightplan-service 提供；机型与燃油政策 `GET /api/v1/aircraft-types`、`GET /api/v1/fuel-policies` 由 navdata-service 提供。
- **权限**：`fleet:read`；管理需 `fleet:write`。
- **状态**：空态（无机号 → CTA 添加）；校验错误行内展示；成功 toast。

### 3.8 基础数据浏览 `/navdata`

- **顶部**：AIRAC 生效周期条（`GET /api/v1/navdata/cycle` → airacCode / effectiveFrom / effectiveTo）。
- **Tabs**：
  - **机场**：搜索（ICAO/IATA/名称/城市）；表（ICAO、IATA、名称、城市、国家、标高 ft）；点击行 → 侧边详情（坐标、时区、跑道表：designator、lengthM、headingDeg、surface、ils）。只读。
  - **航路**：表（designator、type、lowerFt、upperFt、segments 数）；点击 → 详情（segments：seq、from、to、distanceNm、routeType）。
  - **航路点**：表（ident、type、lat、lon）；分页。
- **接口**：`GET /api/v1/airports`、`GET /api/v1/airports/{icao}`、`GET /api/v1/airways`、`GET /api/v1/airways/{id}`、`GET /api/v1/waypoints`、`GET /api/v1/navdata/cycle`。
- **权限**：`navdata:read`。
- **深链**：支持 `?tab=airports|airways|waypoints&q=<关键词>` 直接定位对应 Tab 并预填搜索（全局搜索跳转使用）。
- **状态**：搜索无结果、空库（演示种子数据应避免）、加载/错误。

### 3.9 团队与权限 `/team`

- **成员表**：displayName、email、roleCode、status、joinedAt；操作（改角色、启用/禁用）。
- **添加成员弹窗**：`email`、`displayName`、`roleCode`（TENANT_ADMIN / DISPATCHER / VIEWER）→ `POST /api/v1/team/members` → 返回 `{member, initialPassword}`，一次性弹窗展示并可复制；或通过邮件邀请（`POST /api/v1/team/invitations`，可配置 SMTP 自动发信，未启用时展示一次性邀请链接）。
- **规则**：不能禁用/降级自己；租户至少保留 1 名 `TENANT_ADMIN`（前端禁用 + 后端 409 `LAST_TENANT_ADMIN`）；禁用立即吊销 refresh、`ver` 递增使 access 失效。
- **接口**：`GET/POST /api/v1/team/members`、`PATCH /api/v1/team/members/{id}`、`GET /api/v1/roles`（`scope=tenant`）。
- **权限**：`team:read`；管理需 `team:manage`。

### 3.10 订阅与用量 `/subscription`

- **当前套餐卡**：planName、status、当前周期（start/end）、`calcQuotaMonthly`、`calcUsed`、进度条（≥80% 警告色）、功能 badges。
- **套餐目录（演示支付，P2）**：展示启用中的套餐（名称、价格、月度计算配额、功能标签、当前套餐标记）；`subscription:manage` 可点击「选择并演示支付」→ 二次确认 → 创建演示订单并模拟支付成功，立即切换租户当前套餐（保留本期已用计算次数，新周期为支付时刻起 1 个月）；无权限时仅展示提示。页面明确标注「本系统不接入真实支付渠道」。
- **最近订单**：租户管理员可见最近订单（订单号、套餐、金额、状态、创建时间）。
- **用量明细表**：日期、动作、关联对象（planNo/jobId）、次数、状态；默认本月；日期范围筛选 + 分页。
- **接口**：`GET /api/v1/subscription`、`GET /api/v1/subscription/usage`、`GET /api/v1/subscription-plans`、`GET/POST /api/v1/subscription/orders`、`POST /api/v1/subscription/orders/{orderNo}/pay`。
- **权限**：`subscription:read`；套餐切换与订单管理需 `subscription:manage`。
- **状态**：配额超限提示联系租户管理员升级套餐；无用量记录空态；套餐目录加载/错误/空态；演示支付失败行内提示 + toast。

### 3.11 开发者 `/developer`（P1）

- **API Keys**：列表（name、prefix、scopes、expiresAt、lastUsedAt、status）；创建弹窗（name、scopes 多选、expiresAt）→ 成功展示明文 `secret` 仅一次；吊销二次确认。
- **Webhooks**：列表（url、events、status）；新建/编辑（url、events、secret 生成）；事件名与 Topic 一致：`at-plan-calculated`、`at-calc-finished`；测试发送 P2。
- **文档**：OpenAPI 文档链接（网关 `/api-docs`）。
- **接口**：`GET/POST/DELETE /api/v1/api-keys`、`GET/POST/PATCH/DELETE /api/v1/webhooks`。
- **权限**：`developer:manage`；未实现时菜单隐藏。


### 3.12 顶栏全局搜索与本地时区（P1，已实现）

- **全局搜索**：顶栏「搜索」按钮或 `⌘K` / `Ctrl+K` 打开搜索弹窗，防抖 220ms；按权限并行查询 `GET /api/v1/flight-plans?q=`（`flightplan:read`）、`GET /api/v1/airports|airways|waypoints?q=`（`navdata:read`），每组最多展示 5 条并标注类型/状态/ETD 或名称/城市、航段数、区域。点击计划跳转 `/plans/{id}`，点击机场/航路/航路点跳转 `/navdata?tab=...&q=...` 深链。支持 Esc / 点击遮罩关闭；空查询展示引导，加载/错误/无结果均有明确状态。
- **本地时区**：顶栏时钟按钮在 `UTC` 与 `本地`（`UTC±HH:mm`）间切换，偏好写入 `localStorage`（`aerotally.timezone-mode`）；所有时间点展示与列头标签（ETD、创建/更新/计算时间、发布/发生时间等）实时随之刷新，表单与筛选输入仍按 UTC。

---

## 4. 系统管理后台页面功能设计

### 4.1 管理员登录 `/login`

- **布局**：Semi Design 登录卡；仅邮箱 + 密码（无租户号）。
- **交互**：`POST /api/v1/auth/login` → 若 `isPlatformAdmin=false` 或接口 403 `PLATFORM_ADMIN_REQUIRED`，提示「无管理后台权限」且不保存 token；成功跳 `/dashboard`。
- **状态**：提交中、错误行内提示、锁定提示（同 SaaS）。

### 4.2 运营概览 `/dashboard`

- **KPI 卡**：租户总数/活跃数、活跃用户数、本月计算用量（used/quota 与配额利用率）、近 24h 成功/失败数与失败率、P95 耗时。
- **服务健康**：5 个服务（gateway/iam/navdata/aero-info/flightplan）状态（UP/DOWN/DEGRADED + 延迟/详情），来自 Actuator 健康探针。
- **当前 AIRAC 周期**：生效周期的 AIRAC 代码、状态、生效时间与机场/跑道/航路点/航路/机型/燃油政策数量（来自 navdata）。
- **最近同步任务**：dataset/provider/status/拉取与失败计数/耗时/开始时间；aero-info 以最近同步记录提供（持久化于 `sync_run` 表，按开始时间倒序）。
- **最近审计**（5 条）：时间、动作、租户、操作人、结果。
- **快捷入口**：运行监控、租户管理、套餐与订阅、平台用户、审计日志（按权限展示）。
- **降级提示**：计算统计、同步任务或 AIRAC 周期依赖不可用时展示 warning banner 并标记降级区块，页面不整体失败。
- **接口**：`GET /api/v1/admin/dashboard/summary`。
- **权限**：`monitor:read`；手动刷新 + 自动刷新 30s（默认开启，可关闭，偏好保存在本地 localStorage）。

### 4.3 租户管理 `/tenants` `/tenants/:id`

**列表 `/tenants`**

- **筛选**：`q`（名称/代码）、`status`（ALL/ACTIVE/SUSPENDED）、`planCode`（可选）、分页。
- **表格列**：租户代码、名称、状态、当前套餐、额度（used/quota）、创建时间、操作（详情、停用/启用）。
- **新建租户弹窗**：`code`（`^[a-z0-9-]{3,32}$`，唯一）、`name`、`adminEmail`、`adminDisplayName`、`planCode`（默认基础套餐）→ `POST /api/v1/tenants` → 返回 `{tenant, initialPassword}`（首个租户管理员，一次性展示）。
- **启停**：`PATCH /api/v1/tenants/{id} {status}` 二次确认；停用后该租户用户登录被 403 `TENANT_DISABLED`。

**详情 `/tenants/:id`**

- **页面结构**：顶部返回、状态标签与操作（编辑名称、调整订阅、暂停/恢复）；租户与套餐卡片（code、name、status、当前套餐、`calcUsed/calcQuota`、自定义配额标记、周期、成员数、createdAt）；套餐权益卡片（当前套餐描述与 features 只读展示）；租户成员表（displayName、email、roleName、status、joinedAt）。
- **调整订阅弹窗**：`planCode`（仅 ACTIVE 套餐）+ 可选 `quotaOverride`（非负整数；留空清除覆盖，使用套餐默认配额）+ 可选 `endsAt`（ISO 8601 UTC；留空保持原值）→ `PUT /api/v1/tenants/{id}/subscription`。
- **成员**：租户成员只读列表 → `GET /api/v1/tenants/{id}/members`。
- **审计**：平台侧租户/订阅变更写入审计（`tenant.created`、`tenant.updated`、`tenant.subscription.updated`），可在审计日志页按 tenantId 筛选。
- **接口**：`GET/POST /api/v1/tenants`、`GET/PATCH /api/v1/tenants/{id}`、`PUT /api/v1/tenants/{id}/subscription`、`GET /api/v1/tenants/{id}/members`。
- **权限**：`tenant:manage`。

### 4.4 套餐与订阅 `/subscription-plans`

- **套餐表**：code、name、描述、价格（`priceCents` 换算显示元/月）、`calcQuotaMonthly`、features 摘要、status、操作（编辑）。
- **新建/编辑弹窗**：`code`（创建后不可改）、`name`、`description`、`priceCents`（≥0 整数）、`calcQuotaMonthly`（≥1）、`features`（布尔项：`fleet`、`baselineData`、`apiKeys`、`webhooks`、`auditLog`、`prioritySupport`）、`status`（ACTIVE/INACTIVE）。停用套餐不会影响已订阅租户当前周期，但新租户/调整订阅不可选择。
- **订阅记录区**：tenantId/tenantCode/tenantName、planCode/planName、status（ACTIVE/EXPIRED）、`calcUsed/calcQuotaMonthly`、startsAt/endsAt；支持按租户标识/状态筛选与分页。
- **接口**：`GET/POST/PATCH /api/v1/subscription-plans`、`GET /api/v1/subscriptions`。
- **权限**：`tenant:manage`。

### 4.5 平台用户与角色 `/users`

- **平台用户表**：displayName（当前账号标记）、email、roles、status、createdAt、操作（编辑姓名、重置密码、启停）；新建弹窗（email、displayName）→ 返回 `initialPassword` 一次性展示；当前登录账号禁止禁用（409 `CONFLICT`）；禁用后撤销该用户 refresh token 并使旧会话失效。
- **重置密码**：操作列「重置密码」二次确认 → `POST /api/v1/users/{id}/reset-password` → 生成新的一次性密码并撤销该用户全部现有会话（`token_version + 1` 且吊销 refresh token），弹窗一次性展示新密码（不落库明文、不写审计详情）；重置当前登录账号后关闭弹窗即退出登录，需使用新密码重新登录。
- **角色权限查看**：平台用户列表下方展示「平台角色与权限」只读表格（数据来自 `GET /api/v1/roles?scope=platform`，仅平台管理员可访问，其他账号返回 403），列出角色名称/code/范围与权限项（中文说明 + 权限码）；平台用户固定授予 `PLATFORM_ADMIN` 角色。角色编辑仍为后续项。
- **接口**：`GET /api/v1/users`、`POST /api/v1/users`、`PATCH /api/v1/users/{id}`、`POST /api/v1/users/{id}/reset-password`、`GET /api/v1/roles`（`scope=platform`）。
- **权限**：`tenant:manage`（平台管理员）。

### 4.6 航空基础数据管理 `/navdata`

- **Tabs**：机场（含跑道）、航路、航路点、AIRAC 周期与导入。平台管理员同时拥有 `navdata:read` 与 `navdata:write`（`iam-service` V10 迁移补齐）。
- **机场**：列表（同 SaaS）+ 新建/编辑表单：`icao`（4 大写字母）、`iata`（可选 3 字母）、`name`、`city`、`country`、`lat`（-90..90）、`lon`（-180..180）、`elevationFt`（-1000..20000）、`tz`（可选，IANA 时区）、`runways[]`（designator、lengthM 500–6000、headingDeg 0–360、surface、ils）。保存时 runways 全量替换。
- **航路**：列表 + 编辑表单（designator、type、lowerFt、upperFt、segments[]：seq、fromIdent、toIdent、distanceNm、routeType）。保存时 segments 全量替换。
- **航路点**：列表 + 新增/编辑（ident、type、lat、lon、region）。
- **AIRAC**：
  - 周期表：`airacCode`（如 2601）、effectiveFrom/To、status（DRAFT/ACTIVE/EXPIRED）、publishedAt、数据量统计（机场/航路/航路点）。
  - 导入（支持 `.json` 单文件或 `.zip` 压缩包，文件与解压后总大小均 ≤20MB）：下载 JSON 模板 → 上传（`POST /api/v1/airac/imports` multipart：file、airacCode、effectiveFrom、effectiveTo）。`*.json` 顶层为对象，可包含 `airports`、`waypoints`、`airways` 数组（至少一项非空）；`.zip` 可内含 `data.json`（格式同 JSON），或 UTF-8 CSV（首行表头）：`airports.csv`（icao,iata,name,city,country,lat,lon,elevationFt,tz）、`waypoints.csv`（ident,lat,lon,type,region）、`airways.csv`（designator,type,lowerFt,upperFt），以及可选的 `runways.csv`（airportIcao,designator,lengthM,headingDeg,surface,ils）与 `airway_segments.csv`（airwayDesignator,seq,fromIdent,toIdent,distanceNm,routeType）；CSV 可选列留空使用默认值，错误 `field` 形如 `airports.csv[2].icao`。当前导入格式为项目自定义的 JSON/CSV 模板格式，**不是** ARINC 424 定长记录格式；接入真实 ARINC 424 数据需按目标规范版本另做适配器。服务端**同步**解析校验并返回导入任务 `{id, airacCode, status, processed, failed, errors[]（前 20 条）, createdAt}`；校验通过时生成/更新 DRAFT 周期并暂存数据（不修改机场/航路/航路点表），校验失败时记录 FAILED 任务且不生成 DRAFT 周期。`GET /api/v1/airac/imports/{id}` 可查询导入任务结果。
  - JSON 顶层为对象，可包含 `airports`、`waypoints`、`airways` 数组（至少一项非空），字段与上面 CRUD 请求一致（如 `airports[].icao/name/city/country/lat/lon/elevationFt/runways[]`、`waypoints[].ident/lat/lon`、`airways[].designator/segments[]`）。
  - 发布：`POST /api/v1/airac/cycles/{id}/publish`（二次确认；仅 DRAFT 周期可发布，后端校验存在校验通过的暂存数据；单事务内 upsert 机场/航路点/航路并替换跑道/航段、旧 ACTIVE → EXPIRED、新周期 → ACTIVE 并记录全局计数与 publishedAt）。
- **接口**：`GET/POST/PUT /api/v1/airports`、`GET/POST/PUT /api/v1/airways`、`GET/POST/PUT /api/v1/waypoints`、`GET /api/v1/airac/cycles`、`POST /api/v1/airac/imports`、`GET /api/v1/airac/imports/{id}`、`POST /api/v1/airac/cycles/{id}/publish`。
- **权限**：页面与写入 `navdata:write`；只读接口 `navdata:read`。

### 4.7 机型与燃油模板 `/templates`

- **机型 Tab**：表（icaoCode、name、category、tasKt、fuelFlowKgH、mtowKg、mlwKg、mzfwKg、dowKg、maxFuelKg、runwayLenM）；新建/编辑表单：
  - 字段：`icaoCode`（2–8 位大写字母数字，创建后作为稳定 id）、`name`、`category`、`tasKt`、`fuelFlowKgH`、`mtowKg`、`mlwKg`、`mzfwKg`、`dowKg`、`maxFuelKg`、`runwayLenM`（所需跑道长度，m，0–10000）；
  - 校验：需满足 `dowKg ≤ mzfwKg ≤ mlwKg ≤ mtowKg`；`icaoCode` 全局唯一（冲突返回 409）；P0 性能档案参数以结构化字段维护，不提供原始 JSON 编辑（`aircraft_performance_profile` 表保留给后续版本）。
- **燃油政策 Tab**：表（name、contingencyPct、finalReserveMin、holdingFlowKgH、taxiKg、taxiMin、tankeringEnabled、是否平台模板）；新建/编辑表单：`name`、`contingencyPct`（0–100）、`finalReserveMin`（15–120）、`holdingFlowKgH`（>0）、`taxiKg`（≥0）、`taxiMin`（0–240，默认 15）、`tankeringEnabled`；新建时由后端生成 `fp_` 前缀 id，更新保留原 id。
- **接口**：`GET/POST/PUT /api/v1/aircraft-types`、`GET/POST/PUT /api/v1/fuel-policies`。
- **权限**：`navdata:write`。

### 4.8 运行监控 `/monitor`

- **概览指标**（`GET /api/v1/monitor/overview`）：近 24h 与本月计算成功/失败数、失败率、P95 耗时；本月计算用量与配额利用率、活跃租户/用户；降级区块 banner。
- **服务健康**：5 个服务名、状态（UP/DEGRADED/DOWN）、延迟、检查时间与详情；`GET /api/v1/monitor/services` 可用于单独刷新/排查。
- **当前 AIRAC 周期**：生效周期元数据与机场/跑道/航路点/航路/机型/燃油政策数量。
- **同步任务**（`GET /api/v1/monitor/jobs`）：dataset、provider、status、lastSuccessAt、耗时、拉取/失败计数；aero-info 不可用时展示降级提示。
- **计算任务**（`GET /api/v1/monitor/calc-tasks`）：支持 from/to（ISO 8601 UTC，缺省近 24h）筛选；展示排队/运行（时间范围内创建的 `calc_job` 当前状态数）、成功/失败统计（失败包含异步任务失败）、失败率、P95 耗时与最近失败列表（错误码、错误信息、planNo/planId、发生时间、traceId）；flightplan 不可用时降级为空。
- **API 用量**（`GET /api/v1/monitor/api-usage`）：支持 from/to（缺省近 7 天）与 `groupBy=TENANT|DAY` 筛选，展示合计与按租户/按日汇总表。**P0 以审计事件（`audit_log`）近似统计 API 调用量，不代表全部请求流量；请求级计数/网关指标接入为 P1。**
- **交互**：手动刷新；自动刷新 30s（默认开启，可关闭，偏好保存在本地 localStorage，Dashboard 与监控页共用）；时间范围筛选；失败列表行内展示错误信息与 traceId。
- **权限**：`monitor:read`。

### 4.9 审计日志 `/audit`

- **筛选**：`tenantId`（下拉）、`action`（可输入前缀）、`resourceType`、`actor`（email）、`from`/`to`、`q`（关键字）、分页。
- **表格列**：时间、租户、操作人、action、资源（type#id）、结果（成功/失败）、traceId、操作（详情）。
- **详情抽屉**：完整 `detail` JSON 格式化 + traceId + 关联资源链接（如计划详情）。
- **登录日志 Tab**：同一接口带 `actionPrefix=login.` 筛选（成功/失败、email、IP、原因）。
- **接口**：`POST /api/v1/audit-logs/search`、`GET /api/v1/audit-logs/{id}`、`POST /api/v1/audit-logs/export`（按当前筛选导出 UTF-8 CSV，最多 10000 条，已做公式注入防护）。
- **权限**：`audit:read`；非平台管理员只能查看自己所属租户的审计日志。

### 4.10 系统配置 `/settings`（P1，已实现）

- **内容**：平台级系统参数与功能默认开关——默认备降半径（50–500 NM）、公告文案（≤500 字符，留空不展示）、演示环境提示横幅开关；`GET/PUT /api/v1/settings` 返回 `SystemSettings` 并展示最近更新人与时间，更新写入审计 `settings.updated`。
- **权限**：`setting:manage`；未实现时菜单隐藏（当前 UI 对无权限账号展示提示 Banner）。

---

## 5. 关键流程与状态机

### 5.1 新建并计算飞行计划（交互式）

1. 用户完成 Step 1–4，前端逐步校验；Step 5 汇总。
2. 点击「预览计算」→ `POST /api/v1/flight-plans/calculate`（`persist=false`，带 `Idempotency-Key`）→ 展示结果摘要与 warnings。
3. 点击「保存并生成」→ `POST /api/v1/flight-plans`（`draft=false`, `calculate=true`）→ 服务端计算并持久化（version 1，状态 CALCULATED）→ 跳 `/plans/:id`。
4. 详情页「重算」→ `POST /api/v1/flight-plans/{id}/recalculate` → version+1，写入新快照。
5. 「导出 OFP」→ `GET /api/v1/flight-plans/{id}/ofp`（HTML 预览 / PDF 下载）。
6. 异常：400 → 字段错误定位步骤；429 `QUOTA_EXCEEDED` / `CALC_BUSY` → 提示；503 `NAVDATA_UNAVAILABLE` → 提示稍后重试。

### 5.2 异步/批量计算（P1，已实现）

1. `POST /api/v1/flight-plans/batch`（items[]，1–20 项，`flightplan:create`）→ 同步校验输入，202 返回 `{jobIds[]}`；字段错误按 `items[i].<field>` 返回 400。
2. 轮询 `GET /api/v1/calc-jobs/{jobId}`（`flightplan:read`，2s 退避；SSE 为后续项）；状态 QUEUED → RUNNING → SUCCEEDED / FAILED，SUCCEEDED 时含 `planId`，FAILED 含 `errorCode`/`errorMessage`。
3. 完成后刷新计划库；失败项提供错误原因与重试入口。每个任务独立扣减配额并在落库后生成计划 version 1。
4. 前端 `/plans/batch`（计划库「批量计算」入口，`flightplan:create`）：粘贴或上传 JSON（≤1 MB，数组或 `{ items: [...] }`，1–20 项）并镜像契约做客户端校验（错误前缀 `items[i].<field>`）；提交后任务列表按租户保存在浏览器 localStorage，对 QUEUED/RUNNING 任务每 2s 轮询，终态刷新计划库；SUCCEEDED 提供计划详情链接，FAILED 展示 errorCode/errorMessage 并可单项重试或批量重试失败项（单次最多 20 项）。

```mermaid
stateDiagram-v2
    [*] --> QUEUED: 提交批量
    QUEUED --> RUNNING: worker 消费
    RUNNING --> SUCCEEDED: 计算并落库
    RUNNING --> FAILED: 重试耗尽或不可恢复错误
    SUCCEEDED --> [*]
    FAILED --> [*]
```

### 5.3 租户开通流程

平台管理员登录后台 → 新建租户（填 code/name/租户管理员 email/套餐）→ 返回 `initialPassword`（一次性展示）→ 租户管理员用初始密码登录 SaaS → 工作台空态 → 机队添加机号 → 团队添加签派员 → 签派员新建并计算计划。演示可用 seed 数据预置部分租户与成员。

### 5.4 AIRAC 导入与发布

管理后台上传 JSON 或 ZIP 文件 → `POST /api/v1/airac/imports`（multipart：file、airacCode、effectiveFrom、effectiveTo）→ 服务端同步解析校验并返回导入任务（`status=COMPLETED|FAILED`、`processed`、`failed`、`errors[]` 前 20 条）→ 校验通过时生成/更新 DRAFT 周期并暂存数据；发布（`POST /api/v1/airac/cycles/{id}/publish`）时单事务应用暂存数据（upsert 机场/航路点/航路，全量替换跑道/航段），旧 ACTIVE 变 EXPIRED，新周期 ACTIVE → 各服务按新 `navdataCycleId` 刷新 Caffeine 快照（计算引擎后续按生效周期取数）。支持 `.json` 单文件与 ZIP（内含 `data.json` 或 CSV 表格：airports/runways/waypoints/airways/airway_segments）；异步大文件导入仍为后续项。

### 5.5 飞行计划状态机

```mermaid
stateDiagram-v2
    [*] --> DRAFT: 保存草稿
    [*] --> CALCULATED: 保存并生成（calculate=true）
    DRAFT --> CALCULATED: 计算成功（version 1）
    DRAFT --> [*]: 逻辑删除
    CALCULATED --> CALCULATED: 重算（version+1）
    CALCULATED --> ARCHIVED: 归档/删除
    ARCHIVED --> [*]: 保留可追溯，不再计算
```

> 预览计算（`calculate` 且 `persist=false`）不改变状态、不写版本；失败不改变原状态（DRAFT 仍可编辑，CALCULATED 保留旧 result/version）。

其他枚举状态见 §7.1。

---

## 6. 接口清单（按页面/服务）

> 约定：所有 `**/api/v1/**` 接口必须登记在 `contracts/openapi/*.yaml`；`/internal/**` 仅服务间使用，网关拒绝外网访问。权限码见 §1.2；未标权限的说明为公开或任意已登录。表格中的 `?format=pdf` 表示 `format` 取 `pdf` 或 `html`。

### 6.1 认证 / 租户 / 团队 / 订阅 / 平台管理（iam-service）

工作台摘要、运营概览和 `/monitor/**` 由 iam 聚合。计划计数、同步任务和 AIRAC 状态来自内部接口（§6.6），不在 iam 的库里查询。

| 方法与路径 | 权限 | 使用页面 | 说明 |
| --- | --- | --- | --- |
| `POST /api/v1/auth/login` | 公开 | 两端登录 | 校验凭证；多租户且未指定时返回 `requiresTenantSelection=true` + `tenants[]` |
| `POST /api/v1/auth/select-tenant` | selectionToken | 租户选择 | 用租户选择凭证换取正式 access（轮换 refresh） |
| `POST /api/v1/auth/refresh` | Refresh Cookie | 全局 | 旋转 refresh、返回新 access |
| `POST /api/v1/auth/logout` | 已登录 | 顶栏退出 | 吊销当前 jti、清除 refresh cookie |
| `GET /api/v1/auth/sso/providers` | 公开 | SaaS 登录 | 已启用 SSO Provider 公开元数据（code/name），未配置返回空列表 |
| `GET /api/v1/auth/sso/{providerCode}/start` | 公开 | SaaS 登录 | 生成 state/nonce/PKCE，返回 `authorizationUrl` |
| `GET /api/v1/auth/sso/{providerCode}/callback` | 公开 | IdP 回调 | 校验 state、换取并验证 ID Token，写单次 `sso_ticket` Cookie，302 到前端 `/sso/callback`；失败 302 带 `ssoError` |
| `POST /api/v1/auth/sso/exchange` | `sso_ticket` Cookie | SaaS 登录回调页 | 消费 ticket 换取正式会话或租户选择（与密码登录返回结构一致） |
| `GET /api/v1/me` | 已登录 | 全局 | 用户、租户、角色、权限、功能开关 |
| `GET /api/v1/workspace/summary` | 已登录 | SaaS 工作台 | 最近计划、用量、计数、通知 |
| `GET /api/v1/roles` | 已登录（`scope=platform` 仅平台管理员，否则 403） | 团队/用户页 | 角色与权限列表（可选 `scope`） |
| `GET /api/v1/users` | `tenant:manage` | Admin 平台用户 | 平台用户分页（`q`/`status`） |
| `POST /api/v1/users` | `tenant:manage` | Admin 平台用户 | 新建平台管理员，返回 `initialPassword` |
| `PATCH /api/v1/users/{id}` | `tenant:manage` | Admin 平台用户 | 启停 / 改名 |
| `GET /api/v1/team/members` | `team:read` | SaaS 团队 | 成员列表 |
| `POST /api/v1/team/members` | `team:manage` | SaaS 团队 | 添加成员，返回 `initialPassword` |
| `PATCH /api/v1/team/members/{id}` | `team:manage` | SaaS 团队 | 改角色 / 启停（保留至少一名 TENANT_ADMIN） |
| `GET /api/v1/subscription` | `subscription:read` | SaaS 订阅 | 当前套餐、额度、周期、features |
| `GET /api/v1/subscription/usage` | `subscription:read` | SaaS 订阅 | 用量明细（from/to/page/size） |
| `GET /api/v1/subscription-plans` | `subscription:read` 或 `tenant:manage` | SaaS 订阅 / Admin 套餐 | 套餐列表（SaaS 目录仅返回 ACTIVE；平台管理员返回全部） |
| `GET /api/v1/subscription/orders` | `subscription:read` | SaaS 订阅 | 当前租户最近 20 条订阅订单 |
| `POST /api/v1/subscription/orders` | `subscription:manage` | SaaS 订阅 | 创建演示订单（PENDING，DEMO，金额取套餐价） |
| `POST /api/v1/subscription/orders/{orderNo}/pay` | `subscription:manage` | SaaS 订阅 | 演示支付：幂等标记 PAID 并切换租户订阅 |
| `POST /api/v1/subscription-plans` | `tenant:manage` | Admin 套餐 | 新建套餐 |
| `PATCH /api/v1/subscription-plans/{id}` | `tenant:manage` | Admin 套餐 | 编辑套餐 |
| `GET /api/v1/subscriptions` | `tenant:manage` | Admin 订阅记录 | 订阅记录分页（tenantId/status） |
| `GET /api/v1/tenants` | `tenant:manage` | Admin 租户 | 列表筛选（q/status/planCode） |
| `POST /api/v1/tenants` | `tenant:manage` | Admin 租户 | 新建租户 + 首个租户管理员，返回 `initialPassword` |
| `GET /api/v1/tenants/{id}` | `tenant:manage` | Admin 租户详情 | 详情（含订阅/成员摘要） |
| `PATCH /api/v1/tenants/{id}` | `tenant:manage` | Admin 租户 | 改名 / 启停 |
| `PUT /api/v1/tenants/{id}/subscription` | `tenant:manage` | Admin 租户详情 | 设套餐 / 额度覆盖 / 周期 |
| `GET /api/v1/tenants/{id}/members` | `tenant:manage` | Admin 租户详情 | 成员只读列表 |
| `GET /api/v1/admin/dashboard/summary` | `monitor:read` | Admin 仪表盘 | 运营 KPI + 服务/同步/审计摘要 |
| `GET /api/v1/monitor/overview` | `monitor:read` | Admin 监控 | 计算/用量/健康概览 |
| `GET /api/v1/monitor/services` | `monitor:read` | Admin 监控 | 服务健康列表 |
| `GET /api/v1/monitor/jobs` | `monitor:read` | Admin 监控 | 同步/定时任务记录 |
| `GET /api/v1/monitor/calc-tasks` | `monitor:read` | Admin 监控 | 计算任务统计/失败列表 |
| `GET /api/v1/monitor/api-usage` | `monitor:read` | Admin 监控 | API 用量（租户/日；P0 以审计事件近似统计） |
| `POST /api/v1/audit-logs/search` | `audit:read` | Admin 审计 | 审计/登录日志检索（多条件 + 分页） |
| `GET /api/v1/audit-logs/{id}` | `audit:read` | Admin 审计 | 单条详情 |
| `GET /api/v1/settings` | `setting:manage` | Admin 配置（P1） | 读取系统参数/字典 |
| `PUT /api/v1/settings` | `setting:manage` | Admin 配置（P1） | 更新系统参数/字典 |

### 6.2 航行情报 / 模板（navdata-service）

机号不在本服务。本服务的表都是全局数据，没有 `tenant_id`。

| 方法与路径 | 权限 | 使用页面 | 说明 |
| --- | --- | --- | --- |
| `GET /api/v1/navdata/cycle` | `navdata:read` | 两端基础数据 | 当前生效 AIRAC 周期 |
| `GET /api/v1/airports` | `navdata:read` | 两端机场 / 向导 | 列表搜索（q/page/size） |
| `GET /api/v1/airports/{icao}` | `navdata:read` | 两端机场 | 详情（含跑道） |
| `POST /api/v1/airports` | `navdata:write` | Admin 机场 | 新建（可含 runways） |
| `PUT /api/v1/airports/{icao}` | `navdata:write` | Admin 机场 | 更新（runways 全量替换） |
| `GET /api/v1/airways` | `navdata:read` | 两端航路 | 列表（q/page/size） |
| `GET /api/v1/airways/{id}` | `navdata:read` | 两端航路 | 详情（含 segments） |
| `POST /api/v1/airways` | `navdata:write` | Admin 航路 | 新建（含 segments） |
| `PUT /api/v1/airways/{id}` | `navdata:write` | Admin 航路 | 更新（含 segments） |
| `GET /api/v1/waypoints` | `navdata:read` | 两端航路点 | 列表（q/page/size） |
| `POST /api/v1/waypoints` | `navdata:write` | Admin 航路点 | 新建 |
| `PUT /api/v1/waypoints/{id}` | `navdata:write` | Admin 航路点 | 更新 |
| `GET /api/v1/airac/cycles` | `navdata:read` | Admin AIRAC | 周期列表与状态 |
| `POST /api/v1/airac/imports` | `navdata:write` | Admin AIRAC | 上传 JSON 或 ZIP（内含 data.json / CSV）（multipart），同步校验并返回导入任务 |
| `GET /api/v1/airac/imports/{id}` | `navdata:write` | Admin AIRAC | 查询导入任务状态与错误 |
| `POST /api/v1/airac/cycles/{id}/publish` | `navdata:write` | Admin AIRAC | 应用暂存数据并发布为 ACTIVE（旧 ACTIVE → EXPIRED） |
| `GET /api/v1/aircraft-types` | `navdata:read` | SaaS 机队/向导、Admin 模板 | 机型模板列表 |
| `POST /api/v1/aircraft-types` | `navdata:write` | Admin 模板 | 新建机型 |
| `PUT /api/v1/aircraft-types/{id}` | `navdata:write` | Admin 模板 | 编辑机型/性能参数 |
| `GET /api/v1/fuel-policies` | `navdata:read` | 向导/机队、Admin 模板 | 燃油政策列表 |
| `POST /api/v1/fuel-policies` | `navdata:write` | Admin 模板 | 新建模板 |
| `PUT /api/v1/fuel-policies/{id}` | `navdata:write` | Admin 模板 | 编辑模板。P0 无租户自定义政策 |

### 6.3 气象 / NOTAM（aero-info-service）

> 气象与 NOTAM 由 `aero-info-service` 统一提供；内部按 `weather/` 与 `notam/` 子模块隔离，对外 API 路径保持 `/api/v1/weather/*` 与 `/api/v1/notams`。
> 默认使用确定性 Mock（`source=MOCK`）；可通过 `AERO_INFO_WEATHER_PROVIDER=noaa-awc` 与 `AERO_INFO_NOTAM_PROVIDER=faa` 启用可选真实 Provider。上游失败回退时返回 `source=MOCK_FALLBACK`、`stale=true`，前端按 `stale` 展示告警。NOAA AWC 仅提供 METAR/TAF，风温剖面暂仍为 Mock。

| 方法与路径 | 权限 | 使用页面 | 说明 |
| --- | --- | --- | --- |
| `GET /api/v1/weather/metar/{icao}` | `navdata:read` | 详情/调试 | 最新 METAR（raw + parsed + stale 标记） |
| `GET /api/v1/weather/taf/{icao}` | `navdata:read` | 详情/调试 | 最新 TAF |
| `GET /api/v1/weather/winds` | `navdata:read` | 详情/调试 | 风温剖面（lat/lon/levels） |
| `GET /api/v1/weather/sigmets` | `navdata:read` | 详情（P1，已实现） | 有效 SIGMET 列表（可选 fir/validAt；演示 Mock 数据） |
| `GET /api/v1/notams` | `navdata:read` | 详情 | NOTAM 列表（airport/fir/from/to/page） |

### 6.4 飞行计划与机队（flightplan-service）

租户机号存在 `at_flightplan.aircraft_registration`。`aircraft_type_id`、`fuel_policy_id` 只存 navdata 的 ID。

| 方法与路径 | 权限 | 使用页面 | 说明 |
| --- | --- | --- | --- |
| `POST /api/v1/flight-plans/calculate` | `flightplan:create` | 向导 Step5 | 预览计算，`persist=false`，不扣配额。保存走下一行 |
| `POST /api/v1/flight-plans` | `flightplan:create` | 向导保存 | `draft=true` 保存草稿；否则计算并创建（CALCULATED，version 1） |
| `GET /api/v1/flight-plans` | `flightplan:read` | 计划库 | 列表（q/status/from/to/sort/page/size） |
| `GET /api/v1/flight-plans/{id}` | `flightplan:read` | 详情 / 编辑回填 | 计划详情 + 当前结果（含 legs/fuel/weight/alternates/weather/warnings/meta） |
| `PATCH /api/v1/flight-plans/{id}` | `flightplan:update` | 编辑草稿 | 仅 DRAFT 可改输入 |
| `DELETE /api/v1/flight-plans/{id}` | `flightplan:delete` | 计划库 / 详情 | 删除/归档（CALCULATED → ARCHIVED） |
| `POST /api/v1/flight-plans/{id}/recalculate` | `flightplan:update` | 计划库 / 详情 | 重算：version+1，写新快照 |
| `GET /api/v1/flight-plans/{id}/versions` | `flightplan:read` | 详情-版本历史 | 版本列表 |
| `GET /api/v1/flight-plans/{id}/versions/{version}` | `flightplan:read` | 详情-查看版本 | 指定版本快照 |
| `POST /api/v1/flight-plans/compare` | `flightplan:read` | 计划对比（P1） | 对比两份计划/版本 |
| `GET /api/v1/flight-plans/{id}/ofp` | `flightplan:export` | 详情 / 计划库 | 导出 OFP（`format` 取 `pdf` 或 `html` 文件流） |
| `POST /api/v1/flight-plans/batch` | `flightplan:create` | 批量（P1） | 异步批量创建/计算，返回 jobIds（202） |
| `GET /api/v1/calc-jobs/{jobId}` | `flightplan:read` | 批量（P1） | 异步任务状态与结果引用 |
| `GET /api/v1/fleet/aircraft` | `fleet:read` | SaaS 机队 / 向导 | 当前租户机号列表（可按机型/状态过滤） |
| `POST /api/v1/fleet/aircraft` | `fleet:write` | SaaS 机队 | 新增机号。机型 ID 必须在 navdata 中存在 |
| `PATCH /api/v1/fleet/aircraft/{id}` | `fleet:write` | SaaS 机队 | 编辑 / 启停 |
| `DELETE /api/v1/fleet/aircraft/{id}` | `fleet:write` | SaaS 机队 | 停用（软删除）。历史计划仍显示原注册号 |

### 6.5 开发者（P1，iam-service）

| 方法与路径 | 权限 | 使用页面 | 说明 |
| --- | --- | --- | --- |
| `GET /api/v1/api-keys` | `developer:manage` | 开发者 | 列表（prefix、scopes、lastUsedAt） |
| `POST /api/v1/api-keys` | `developer:manage` | 开发者 | 创建，返回明文 secret 仅一次 |
| `DELETE /api/v1/api-keys/{id}` | `developer:manage` | 开发者 | 吊销 |
| `GET /api/v1/webhooks` | `developer:manage` | 开发者 | 列表 |
| `POST /api/v1/webhooks` | `developer:manage` | 开发者 | 新建 |
| `PATCH /api/v1/webhooks/{id}` | `developer:manage` | 开发者 | 编辑 / 启停 |
| `DELETE /api/v1/webhooks/{id}` | `developer:manage` | 开发者 | 删除 |

### 6.6 内部接口（仅服务间，网关禁止外网）

| 方法与路径 | 调用方 | 说明 |
| --- | --- | --- |
| `POST /internal/v1/calc-context` | flightplan → navdata | 一次返回机场、航路、机型、燃油政策 |
| `POST /internal/v1/aero-briefing` | flightplan → aero-info | 一次返回气象 + 有效 NOTAM，带 stale |
| `POST /internal/v1/quota/try-consume` | flightplan → iam | 持久化前扣 1 次。预览不调用。幂等键去重 |
| `GET /internal/v1/tenant-plan-stats` | iam → flightplan | 工作台：草稿/已计算计数、最近 5 条计划 |
| `GET /internal/v1/ops/calc-stats` | iam → flightplan | 监控：成功/失败数、失败率、P95 耗时、最近失败列表（from/to 可选，缺省近 24h，最大 366 天） |
| `GET /internal/v1/ops/sync-runs` | iam → aero-info | 监控：最近气象与 NOTAM 同步记录（持久化 `sync_run` 表，`upserted=0`，按 `startedAt` 倒序） |
| `GET /internal/v1/ops/cycle` | iam → navdata | 监控：当前 ACTIVE AIRAC 周期及机场/跑道/航路点/航路/机型/燃油政策数量 |

---

## 7. 字段、枚举与校验

### 7.1 枚举

| 枚举 | 值 | 使用方 |
| --- | --- | --- |
| FlightPlanStatus | `DRAFT` / `CALCULATED` / `ARCHIVED` | 计划库、详情、状态机 |
| CalcJobStatus | `QUEUED` / `RUNNING` / `SUCCEEDED` / `FAILED` | 异步任务（P1） |
| TenantStatus | `ACTIVE` / `SUSPENDED` | 租户管理、登录校验 |
| UserStatus | `ACTIVE` / `INVITED` / `DISABLED` | 用户/成员 |
| RoleCode | `PLATFORM_ADMIN` / `TENANT_ADMIN` / `DISPATCHER` / `VIEWER` | IAM |
| SubscriptionStatus | `ACTIVE` / `EXPIRED` | 订阅记录 |
| AiracCycleStatus | `DRAFT` / `ACTIVE` / `EXPIRED` | AIRAC 管理 |
| SyncRunStatus | `RUNNING` / `SUCCESS` / `FAILED` / `PARTIAL` | 同步任务监控 |
| WeatherKind | `METAR` / `TAF` / `WINDS` | 气象 |
| RouteMode | `AIRWAY` / `GREAT_CIRCLE` | 新建向导 |
| AircraftRegistrationStatus | `ACTIVE` / `INACTIVE` | 机队 |

### 7.2 计算输入字段与校验

| 字段 | 类型 / 单位 | 必填 | 规则 | 步骤 |
| --- | --- | --- | --- | --- |
| `origin` | string (ICAO) | 是 | 4 位大写字母；存在；≠ destination | Step 1 |
| `destination` | string (ICAO) | 是 | 4 位大写字母；存在；≠ origin | Step 1 |
| `etdUtc` | string ISO-8601 (UTC) | 是 | 范围 `now-24h ~ now+10d` | Step 1 |
| `routeMode` | enum | 是 | 默认 `AIRWAY` | Step 1 |
| `routeText` | string | 条件 | `AIRWAY` 时必填、≤1000 字符，文法见主文档 §6.2；`GREAT_CIRCLE` 可空且忽略 | Step 1 |
| `aircraftType` | string | 是 | 机型代码存在且启用 | Step 2 |
| `registration` | string | 否 | 存在、属于当前租户、与机型匹配 | Step 2 |
| `payloadKg` | integer (kg) | 是 | 0–1,000,000 | Step 2 |
| `zfwKg` | integer (kg) | — | 只读派生：`DOW + payloadKg` | Step 2 |
| `costIndex` | integer | 是 | 0–999，默认 30。P0 只修正 TAS，见主文档 §6.2 | Step 2 |
| `cruiseAltitudeFt` | integer (ft) | 是 | 5,000–45,000，步长 1,000 | Step 2 |
| `fuelPolicyId` | string | 是 | 存在于平台模板 | Step 3 |
| `extraFuelKg` | integer (kg) | 否 | 0–100,000，默认 0 | Step 3 |
| `alternateIcao` | string (ICAO) | 否 | 4 位 ICAO；存在；≠ origin/destination；空则自动推荐 | Step 4 |
| `alternateRadiusNm` | integer (NM) | 否 | 50–500，默认 200 | Step 4 |
| `etopsMinutes` | integer (min) | 否 | 0（关闭）或 60–370，默认 0；演示级 ETOPS 评估 | Step 4 |
| `Idempotency-Key` | header | 写操作建议 | UUID；同一提交尝试保持，成功/失败后重置 | — |

### 7.3 管理与表单字段规则

| 对象 | 字段 | 规则 |
| --- | --- | --- |
| 租户 | `code` | `^[a-z0-9-]{3,32}$`，唯一 |
| 租户 | `name` | 1–100 字符 |
| 租户 | `adminEmail` | 邮箱格式；创建时生成首个 `TENANT_ADMIN` |
| 套餐 | `code` / `name` | code `^[a-z0-9-]{2,32}$`；name 1–60 字符 |
| 套餐 | `priceCents` / `calcQuotaMonthly` | 整数 ≥0 / 整数 ≥1 |
| 用户/成员 | `email` | 邮箱格式；同一租户内唯一（平台侧全局唯一） |
| 用户/成员 | `displayName` | 1–50 字符 |
| 用户/成员 | `roleCode` | 合法角色码；租户成员仅 TENANT_ADMIN/DISPATCHER/VIEWER |
| 初始密码 | — | 12 位随机（大小写字母+数字+符号），仅创建响应返回一次 |
| 机场 | `icaoCode` | 4 位大写字母 |
| 机场 | `iataCode` | 可选，3 位大写字母 |
| 机场 | `latitude` / `longitude` | -90..90 / -180..180，6 位小数 |
| 机场 | `elevationFt` | -1000..20000 |
| 跑道 | `lengthM` / `headingDeg` | 500..6000 / 0..360 |
| 机型 | `icaoCode` | 2–8 位大写字母数字 |
| 机型 | 重量约束 | `0 < dowKg ≤ mzfwKg ≤ mlwKg ≤ mtowKg`，`maxFuelKg > 0`，各值 > 0 |
| 机型 | `tasKt` / `fuelFlowKgH` | `tasKt` 100–1000；`fuelFlowKgH` > 0 |
| 燃油政策 | `contingencyPct` / `finalReserveMin` | 0..100 / 15..120 |
| 燃油政策 | `holdingFlowKgH` / `taxiKg` / `taxiMin` | > 0 / ≥ 0 / 0..60，默认 15。P0 忽略 `tankeringEnabled`，结果带油量为 0 |
| AIRAC | `airacCode` | 4 位数字（如 `2601`） |
| AIRAC | 周期 | `effectiveFrom < effectiveTo`；同一时刻仅一个 ACTIVE |
| AIRAC | 上传文件 | ≤ 20MB，CSV/JSON/ZIP，字段模板校验；错误最多返回前 20 条 |
| AIRAC | 发布 | 校验通过且周期为 DRAFT；发布二次确认 |
| API Key（P1） | `name` / `scopes` | 1–50 字符 / 非空；`expiresAt` 为未来时间 |
| Webhook（P1） | `url` / `events` | http(s) URL / 非空事件列表；P2 增加签名校验与测试发送 |

### 7.4 计算结果字段（前端渲染 / 后端返回）

| 区块 | 字段 | 单位 | 说明 |
| --- | --- | --- | --- |
| summary | `distanceNm` | NM（1 位小数） | 总距离 |
| | `flightTimeMin` / `blockTimeMin` | min | 空中时间 / 总时间 |
| | `takeoffFuelKg` / `tripFuelKg` / `landingFuelKg` | kg | 起飞油 / 航程油 / 着陆剩余油 |
| legs[] | `seq`、`fromIdent`、`toIdent`、`airway` | — | 航段 |
| | `distanceNm`、`trueCourseDeg`、`windDirDeg`、`windKt`、`groundSpeedKt`、`timeMin`、`fuelKg`、`altitudeFt` | NM / ° / kt / min / kg / ft | 分段计算值 |
| fuel | `taxiKg`、`tripKg`、`contingencyKg`、`alternateKg`、`finalReserveKg`、`extraKg`、`tankeringKg`、`takeoffFuelKg`、`landingFuelKg` | kg | 燃油分解 |
| weight | `dowKg`、`zfwKg`、`towKg`、`lwKg`、`mtowKg`、`mlwKg`、`mzfwKg`、`cgPct`、`cgStatus`、`limitsOk`、`limitingFactor`、`maxPayloadKg` | kg / % / bool | P0 `cgPct` 为 null，`cgStatus=NOT_COMPUTED`。`limitingFactor`：`ZFW` / `MTOW` / `MLW` / `MAX_FUEL` / `RUNWAY` |
| alternates[] | `rank`、`icao`、`name`、`distanceNm`、`weatherOk`、`score`、`reason` | — / NM / 0–1 | Top 备降场 |
| weather | METAR/TAF 摘要、NOTAM 列表、`observedAt`、`stale` | — | 来自计算快照；SIGMET 由详情页实时调用 `GET /api/v1/weather/sigmets` 获取 |
| warnings[] | `code`、`message`、`severity` | — | severity：`INFO` / `WARN` / `ERROR`；常含 `DEMO_DATA_NOT_FOR_DISPATCH` |
| meta | `version`、`calculatedAt`、`navdataCycle`、`weatherSnapshotAt`、`stale` | — | 结果元信息 |

> 字段命名与单位后缀遵循主设计文档 §5.1（显式单位、UTC、BigDecimal）；最终名称以 OpenAPI 契约为准。

### 7.5 错误码与提示码

| code | HTTP | 场景 | 前端处理 |
| --- | --- | --- | --- |
| `VALIDATION_ERROR` | 400 | 字段校验失败，`details[].field` 指明字段 | 字段标红 + 定位到对应步骤/表单 |
| `INVALID_CREDENTIALS` | 401 | 登录失败 | 行内提示 |
| `UNAUTHORIZED` | 401 | access 过期/无效 | 尝试 refresh，失败回登录 |
| `FORBIDDEN` | 403 | 权限不足 | toast / 403 页 |
| `PLATFORM_ADMIN_REQUIRED` | 403 | 非平台管理员登录管理后台 | 清除 token，提示无权限 |
| `ACCOUNT_LOCKED` | 423 | 登录失败次数超限 | 显示锁定剩余分钟 |
| `TENANT_DISABLED` | 403 | 租户被停用 | 提示联系平台管理员 |
| `SSO_ACCOUNT_UNAVAILABLE`（审计动作） | 403 | SSO 已验证邮箱无启用中的本地账号 | 登录页提示联系管理员开通账号 |
| `ssoError`（回调查询参数） | 302 | SSO 回调失败，值为 `UNAUTHORIZED` / `FORBIDDEN` / `TENANT_DISABLED` / `SERVICE_UNAVAILABLE` | 登录页按 code 映射为行内提示 |
| `TENANT_SELECTION_REQUIRED` | 200 data 标志 | 登录命中多租户且未指定 | 跳租户选择 |
| `NOT_FOUND` | 404 | 资源不存在或跨租户访问 | 统一「不存在或无权访问」 |
| `CONFLICT` | 409 | 唯一冲突/乐观锁版本不匹配 | 刷新后重试 |
| `LAST_TENANT_ADMIN` | 409 | 移除/禁用最后一名租户管理员 | 禁止操作并提示 |
| `QUOTA_EXCEEDED` | 429 | 套餐计算额度用尽 | 提示升级/联系管理员 |
| `CALC_BUSY` | 429 | 计算 Bulkhead 满 | 按 `Retry-After` 提示稍后重试 |
| `NAVDATA_UNAVAILABLE` | 503 | navdata 与本地快照均不可用 | 提示稍后重试 |
| `QUOTA_UNAVAILABLE` | 503 | 配额服务或 Redis 不可用，拒绝放行 | 提示稍后重试 |
| `INTERNAL_ERROR` | 500 | 未预期错误（含 traceId） | 通用错误 + traceId 便于排查 |

**结果内警告码（HTTP 200，`warnings[]`）**：`DEMO_DATA_NOT_FOR_DISPATCH`、`WEATHER_STALE`、`NOTAM_UNAVAILABLE`、`WEIGHT_LIMIT_EXCEEDED`、`ALTERNATE_NONE`、`ROUTE_SEGMENT_DIRECT`、`WIND_UNREALISTIC`。

---

## 8. 验收场景与演示脚本

| # | 操作 | 预期结果 |
| --- | --- | --- |
| 1 | 平台管理员打开管理后台登录 → 进入仪表盘 → 新建租户「demo-air」并选择套餐 | 仪表盘展示 KPI/健康；租户创建成功，一次性弹窗展示初始密码；租户列表可见 |
| 2 | 租户管理员用初始密码登录 SaaS → 工作台 → 团队添加签派员 → 机队添加机号 | 工作台空态正确；成员列表/机队列表更新；初始密码仅展示一次 |
| 3 | 签派员登录 → 新建计划（ZSPD→ZBAA、机型、payload、燃油政策、航路）→ 预览计算 | 表单校验与步骤正确；结果摘要展示距离/时间/燃油/重量/备降/warnings，含演示免责标识 |
| 4 | 点击「保存并生成」 | 状态 CALCULATED、version 1；计划库出现；详情地图/分段/燃油/重量/备降/气象正常渲染 |
| 5 | 详情点击「重算」→ 查看版本历史 → 导出 OFP（HTML/PDF） | version+1 且版本列表可见；OFP 可预览/下载且含免责声明 |
| 6 | 计划库筛选/搜索/归档；租户管理员查看订阅用量 | 筛选与分页正确；归档状态变为 ARCHIVED；订阅页用量与进度更新 |
| 7 | 管理后台查看审计日志/运行监控；另一租户用户访问该计划；普通租户用户访问后台 | 审计可检索登录/计算/导出动作；监控有计算量；跨租户返回 404；非平台管理员被拒 403 |
| 8 | 管理后台导入 AIRAC 样例并发布（P1/P0 按实现） | 导入进度/错误可见；发布后新周期 ACTIVE、旧周期 EXPIRED |

**自动化对应**：Playwright E2E（`make e2e` / `scripts/e2e.sh`）覆盖 1–5，针对真实 `memory` profile 后端执行并将截图写入 `e2e/artifacts/`，CI 上传为 artifact；契约测试覆盖 §6 接口清单；单测覆盖 §7 校验与错误码映射。

---

## 9. 前后端协作与使用方式

### 9.1 前端

1. 按 §2 建路由 + AppShell + 权限守卫；菜单/按钮按 §1.3 权限矩阵控制。
2. 按 §3/§4 页面规格实现；接口类型由 `packages/api-client` 生成（契约优先），后端未就绪时用 MSW Mock（`fixtures/` 与后端 seed 同源）。
3. 通用状态、空态、错误处理按 §2.3 与 §7.5；提交前按 §7.2/§7.3 校验。
4. 对照 §8 自查，再提测。

### 9.2 后端

1. 以 §6 接口清单为最小交付范围，逐条写入 `contracts/openapi/*.yaml`（字段/枚举/错误码按 §7）。
2. 实现接口时落实认证/权限（`docs/backend-design.md` §2）与租户隔离；分页/筛选/排序按 §2.3。
3. Seed 数据覆盖 §8 演示脚本（租户、成员、机队、机型、燃油政策、机场/航路、样例气象）。
4. 每个接口完成后补集成测试 + 契约测试；异步任务按 §5.2 状态机。

### 9.3 契约优先规则

- 本文 = 功能与接口需求；**OpenAPI 契约 = 字段类型/示例的唯一权威**。
- 新增/变更功能：先更新本文 §6 对应条目与契约 → 生成前后端代码 → 更新 MSW fixtures → 契约测试/CI 校验。
- 破坏性变更按主文档 §6.4 处理（兼容字段或 `/v2`）。

### 9.4 页面完成定义（DoD）

- 路由可进入、权限正确（菜单/按钮/接口三层一致）；
- 加载、空态、错误态齐全；表单校验与错误码映射正确；
- 接口按契约、无控制台错误；关键交互有手测记录或 E2E；
- 涉及计算/导出的页面显示演示免责标识。

---

## 10. 范围与待确认

### 10.1 优先级范围

| 优先级 | 内容 |
| --- | --- |
| **P0** | 两端登录/权限、工作台、计划库、新建向导、计划详情（地图/分段/燃油/重量/备降/气象/版本历史/OFP）、机队、基础数据浏览、团队、订阅用量；管理后台仪表盘、租户、套餐、平台用户、航空数据（含 AIRAC 导入发布）、机型/燃油模板、运行监控、审计日志 |
| **P1** | 计划对比、编辑草稿、异步批量计算与任务状态、API Key/Webhook、系统配置、监控自动刷新、API 用量分时、版本查看快照（如 P0 未含） |
| **P2** | SSO/OIDC（可选 OIDC Provider）、演示级支付（订阅订单 + 模拟支付）、邮件邀请、真实气象/NOTAM 供应商接入、ETOPS/4D 航迹、通知中心、Webhook 测试发送、审计导出 |

### 10.2 待确认

1. 租户开通成员当前默认一次性展示初始密码；已支持邮件邀请（SMTP 未启用时展示一次性邀请链接）。
2. 计划对比是否本期做（默认 P1）。P0 航路不自动寻路，文法已写入主文档 §6.2。
3. 天气/NOTAM 真实源与数据合规（见主文档附录 B）。
4. 权限变更默认在 refresh 后生效；禁用用户已经会递增 `ver` 使旧 access 失效。

已关闭：机号归 flightplan-service，且填写时必须匹配机型；燃油政策 P0 只有平台模板；预览不扣配额；P0 不计算重心。
