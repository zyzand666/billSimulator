# 场景造票工厂、混沌工程演练台与双模 AI（MCP / Skill）接入详细设计

| 项目 | 内容 |
| --- | --- |
| 文档版本 | V1.2 |
| 编制日期 | 2026-12-07 |
| 适用基线 | CPES 电票（`ME02`），JDK 1.8 / Spring Boot 2.7.18 / React 18 / Vite 5.4 / PostgreSQL 16 & GaussDB & Dameng DM8 |
| 关联设计 | [01_系统架构设计.md](<01_系统架构设计.md>)、[15_异步下行与撤销类业务详细设计.md](<15_异步下行与撤销类业务详细设计.md>)、[19_外部报备渠道下行回调路由详细设计.md](<19_外部报备渠道下行回调路由详细设计.md>)、[24_业务发起页面详细设计.md](<24_业务发起页面详细设计.md>)、[25_票交所业务日期与切日设计.md](<25_票交所业务日期与切日设计.md>) |
| 数据库迁移 | 新增 `V66__scenario_chaos_ai_platform.sql`（5 张新表 + 5 个序列，同步刷新 PG / DM8 / GaussDB 全量 SQL 基线） |
| 实施顺序 | 第一期：场景造票工厂与单票时空机 → 第二期：混沌工程故障注入台 → 第三期：双模 AI 接入层（MCP/OpenAPI + Skill/CLI）与前端「演练靶场」 |

---

## 1. 设计目标与总体架构

### 1.1 建设背景与定位

当前仿真器已具备完整的 CPES 电票业务引擎、血缘染色与本机智能分流（V64/V65）、子票星图、票面仿真预览、追索权连带责任地图、实景因果泳道与再贴现双屏工作台。为进一步解决**复杂前置票造数耗时长、极端金融异常难复现、多人共享环境互相干扰、内网 AI 助手无法直接驱动联调**四大核心痛点，本次建设三位一体的「**自动化演练与 AI 驱动靶场**」：

1. **场景造票工厂 + 单票时空机（Scenario Factory & Time Warp）**
   - 通过真实业务协议引擎自动编排前置流程，3 秒内合成任意复杂状态的合规票据包（拆包、多手背书、质押、买断/回购贴现、拒付待追索等），并彻底解决**外部被测系统尚未实现前置功能时的代签解耦与终态同步问题**；
   - 支持**单票合规时间折叠**，在不改动全局 `sim_business_date` 的前提下对指定票据包平移到期日/回购日，瞬间触发 `T-1` 提示付款、逾期与回购解押演练。
2. **CPES 混沌工程故障注入台（CPES Chaos Studio）**
   - 在入站网关与事务性 Outbox 投递层精准注入延迟、乱序、幂等重复轰炸、丢包抖动、假超时、强制错误码与渠道突袭（`CCM.007`/`CCM.014`）；
   - 依托现有 V64/V65 渠道与工作站智能分流，实施**强制作用域隔离 + 强制 TTL 自动熔断 + 因果泳道红标留痕**，确保共享内网环境零误伤。
3. **双模 AI 接入适配层（面向内网 DeepSeek V4.1 Flash）**
   - 充分适配企业内网约束（**模型仅可通过公司内部 AI 网页或 IDE AI 插件使用，模拟器侧无直接模型 API Key**），采取「**反向暴露标准工具，由公司 AI 操控模拟器**」架构；
   - 同时落地 **第 1 档（原生 Java 8 MCP Server + OpenAPI 3.0 Schema）** 与 **第 2 档（免 MCP 的动态 `SKILL.md` + 零依赖 `curl`/PowerShell CLI 脚本）**，让任何支持 MCP 或支持终端命令的 IDE AI 插件都能直接指挥模拟器完成「一句话造票 → 单票调期 → 混沌演练 → 因果泳道排错」全自动闭环。

### 1.2 总体架构图

```mermaid
flowchart TB
    subgraph AI["内网 AI 客户端（DeepSeek V4.1 Flash）"]
        IDE_MCP["第 1 档：支持 MCP 的 IDE 插件 / 内网智能体平台"]
        IDE_CLI["第 2 档：支持终端/读文件的 IDE AI 插件"]
        WEB_UI["模拟器前端「演练靶场」(#drill-lab)"]
    end

    subgraph ADAPT["双模 AI 接入适配层（零外网依赖 / Java 8 原生）"]
        MCP["McpServerController<br/>POST /mcp & GET /mcp/sse"]
        OAPI["AiOpenApiController<br/>GET /api/ai/openapi.json"]
        SKILL["AiSkillExportController<br/>GET /api/ai/skill.md & /api/ai/cli/*"]
        REG["AiToolRegistry (统一原子工具底座 + 安全护栏 + 审计)"]
    end

    subgraph CORE["演练与混沌核心引擎"]
        SF["ScenarioFactoryService<br/>(多步编排 + 外部代签/交棒策略)"]
        TW["SingleBillTimeWarpService<br/>(单票合规时间折叠)"]
        CE["ChaosEngineService<br/>(规则匹配 + TTL熔断 + 事件留痕)"]
    end

    subgraph EXISTING["既有仿真器业务底座"]
        BI["BusinessInitiationService / InboundMessageService"]
        OB["OutboxDispatcher + DownlinkSmartRoutingService (V64/V65)"]
        EX["ExchangeController (/exchange/inbound)"]
        TR["GraphTraceController (实景因果泳道 / 星图)"]
    end

    IDE_MCP --> MCP --> REG
    IDE_MCP --> OAPI --> REG
    IDE_CLI --> SKILL
    IDE_CLI -->|"CLI / REST"| REG
    WEB_UI --> SF
    WEB_UI --> TW
    WEB_UI --> CE

    REG --> SF
    REG --> TW
    REG --> CE
    REG --> TR

    SF -->|"真实协议入站 + 受控代签上下文"| BI
    SF -->|"自动认领/染色"| OB
    TW -->|"单票日期平移 + 审计"| BI
    CE -.->|"入站拦截: 假超时/强制拒收"| EX
    CE -.->|"出站拦截: 延迟/乱序/重放/抖动/突袭"| OB
```

### 1.3 核心架构不变量

1. **零外网依赖与 JDK 1.8 兼容**：MCP Server 采用纯 Java 8 + Spring MVC `SseEmitter` + Jackson 实现标准 JSON-RPC 2.0，不引入高版本 JDK 或外部 SDK。
2. **真实协议状态机优先**：场景造票工厂所有步骤均组装标准 CPES XML 并走 `InboundMessageService`，禁止直接 `INSERT sim_bill` 绕过状态机，确保生成的票据拥有真实的报文记录、`CIM.025` 历史链、子票星图谱系和业务案例。
3. **全局营业日绝不被污染**：单票时空机只平移目标票据包及其直接关联台账的业务日期，绝不修改 `sim_business_date`。
4. **共享环境安全红线**：混沌规则强制绑定隔离作用域且强制携带 TTL 自动过期；AI 工具默认禁止切全局营业日、禁止修改全局安全门禁、禁止清库。
5. **跨三库严格可移植**：`V66` 新增表统一使用 `sim_sequence` 生成 `BIGINT` 主键，布尔标记统一使用 `INTEGER (0/1)`，严禁使用 PostgreSQL 专属语法（如 `SERIAL`、`JSONB`、`BOOLEAN`），确保 PostgreSQL 16、达梦 DM8、GaussDB 及 H2 测试库零差异通过。

---

## 2. 第一期：场景造票工厂与单票时空机详细设计

### 2.1 场景造票编排架构

场景造票工厂以**声明式编排剧本（`ScenarioRecipe`）**为核心：
- 人类用户在前端勾选预置模板或微调参数，AI 通过 MCP/CLI 传入简化参数；
- `ScenarioFactoryService` 将请求展开为有序步骤列表（`sim_scenario_step`），逐步组装标准 CPES 上行 XML 交付 `InboundMessageService` 执行；
- 每一步记录产出的 `billId`、`packageNo`、`subrange`、`messageId`、`businessCaseId` 和执行耗时，支持前端步骤条实时回显，完成后一键跳转「子票星图」「票面预览」「因果泳道」。

### 2.2 外部渠道协同与“未实现功能”解耦策略（核心重点）

当造票流程涉及**外部报备渠道**（如用户正在对接、且只开发了部分业务功能的被测票据系统 `100001`）时，若按常规联调逻辑一味等待外部系统回传 `CIM.004.002`，会导致前置造票卡死。为此设计 **4 种显式外部协同模式（`externalPolicy`）** 与 **3 种终态同步模式（`externalSyncMode`）**：

#### 2.2.1 四种外部参与方协同模式（`externalPolicy`）

| 模式代码 | 中文名称 | 执行机制 | 适用场景（什么时候选它） |
| --- | --- | --- | --- |
| **`INTERNAL_BUILD_HANDOFF`**（默认推荐） | **内场秒造 → 最后一跳交棒** | 前置全部步骤（出票、承兑、提示收票、拆包、中间多手背书等）自动选用模拟器**内部虚拟渠道/主体（`internal_flag=1`）**在 1~2 秒内全自动闭环；仅在**最后一步**通过合法业务（如背书或收票）将票据交棒给目标外部渠道企业。 | **最干净、最高频**！例如你只开发了「提示付款 / 贴现 / 追索 / 背书签收」，需要一张已承兑、已拆包、经历 3 手背书的票落到你名下，前置过程零干扰你的系统回调日志。 |
| **`PROXY_AUTO_SIGN`** | **模拟器代签加速模式** | 允许外部渠道直接作为出票人、承兑人、收款人或中间背书人参与前置环节。当某步流转进入 `WAIT_EXTERNAL_RESPONSE`（等待外部渠道回 `CIM.004.002`）时，工厂**不死等**，而是立即在受控上下文内替该外部渠道构造标准 `CIM.004.002`（`SU00` 签收同意）并走统一入站推进状态机，业务案例与消息审计打标 `SCENARIO_PROXY`。 | 必须让外部渠道的真实企业出现在票据早期身份（如出票人/承兑人/首手收款人），**但外部票据系统尚未开发该环节的签收功能**（例如还没写承兑签收或收票签收，但急着测后面的贴现/追索）。 |
| **`WAIT_REAL_EXTERNAL`** | **真实外部等待模式（带超时接管）** | 遇到外部渠道应答步骤时，发出真实 `CIM.003 + CIM.025` 下行，并将 `sim_scenario_run` 置为 `WAITING_EXTERNAL` 挂起态，监听外部系统真实回传 `CIM.004.002` 后自动唤醒续跑。若超时未回，绝不死锁，界面与 AI 工具均支持**一键「转为代签继续」**或取消。 | 端到端验证外部系统自身对某环节的真实签收逻辑（如联调三合一出票全链）。 |
| **`INTERNAL_ONLY`** | **纯内场虚拟模式** | 全链路完全使用内部虚拟主体，不产生任何外部 HTTP 下行。 | 演示子票星图、测试单票时空机、培训或纯模拟器内部验证。 |

#### 2.2.2 解决“代签后外部系统本地缺数据”的三档终态同步（`externalSyncMode`）

采用 `INTERNAL_BUILD_HANDOFF` 或 `PROXY_AUTO_SIGN` 跳过前置等待后，外部票据系统本地库可能尚无该票记录。工厂提供三档精细控制：

1. **`STOP_BEFORE_LAST_SIGN`（停在最后一步待外部真签收 —— 推荐给已实现至少一个收票/背书签收接口的系统）**
   - 前置步骤（如出票→承兑→收票→拆包→第 1 手背书）全由内场或代签 2 秒自动走完；
   - 到最后一步（如“第 2 手背书给外部渠道企业”）时，工厂发送真实 `CIM.003.001 + CIM.025.001` 下行给外部系统后**自然停驻**，等待外部系统正常签收并自然落库，彻底符合真实业务数据同步路径。
2. **`SYNC_FINAL_CIM025`（全链完结 + 补推终态全量 `CIM.025.001`）**
   - 当外部系统连最后一步签收都还没开发完、只想测试单向业务（如直接用外部系统对已有持票发起 `NES.011 提示付款`、`NES.007 贴现`、`CIM.024 查票`）时：
   - 工厂代签走完最后一步，使票据在模拟器侧合法归属外部渠道企业名下，并主动向目标外部渠道补发一条标准全量 `CIM.025.001`（携带最新票面与完整 `HistoryInf` 历史链），同时返回结构化票据 JSON（含 30 位票号、子票区间、出票/承兑/持票账号）便于外部系统直接入库或调试。
3. **`SILENT_PROXY`（静默代签，不向外部发中间冗余下行）**
   - 在 `PROXY_AUTO_SIGN` 的中间过渡步骤中，可勾选「抑制中间步骤外发 Outbox」（仅保留数据库完整报文与事件记录，避免把外部系统尚未实现的中间回调报文打过去造成一堆 404/500 噪音），仅在最终目标步骤恢复正常外发。

#### 2.2.3 外部渠道未完成三级准入门禁时的代签合规边界

当前仿真器默认开启三级安全门禁（`CCM.013` 证书绑定、`CCM.005` 渠道登录、`PKM.003` 公钥登记）与营业窗口门禁：
- **严禁为了造票去全局关闭安全门禁**；
- 引入线程级受控上下文 `ScenarioExecutionContext`（仅允许 `ScenarioFactoryService` 内部使用，外部 HTTP 接口绝对不可伪造）：
  - 在 `PROXY_AUTO_SIGN` 代签或内场编排调用 `InboundMessageService` 时，携带 `bypassOnboardingGateForProxy = true`；
  - 仅豁免该条内部代签报文的「渠道会话/证书/公钥/营业时间」入口门禁，**其余全部校验（XSD 强校验、金额精度、子票区间切分、`BusinessEntityEligibilityService` 主体资格、权属锁与状态机流转）100% 强制执行**；
  - 对应 `sim_message` 与 `sim_business_case` 的扩展备注统一记录 `[SCENARIO_PROXY:runId=xxx]`，确保审计可追溯、绝不混淆真实外部上行。

#### 2.2.4 典型使用决策矩阵

| 你的外部票据系统当前开发进度 | 推荐配置组合 | 实际体验 |
| --- | --- | --- |
| 还没写任何出票/承兑/背书签收，只想测「发起提示付款 / 发起追索 / 查票」 | `INTERNAL_BUILD_HANDOFF` + `SYNC_FINAL_CIM025`（或 `PROXY_AUTO_SIGN` + `SILENT_PROXY`） | 3 秒造出归属你渠道企业的复杂票并推送终态详情，零等待、零外部报错。 |
| 已经写了「背书签收」，想测收到一张经历过拆包+多手背书的票 | `INTERNAL_BUILD_HANDOFF` + `STOP_BEFORE_LAST_SIGN` | 前置步骤内场 2 秒造好，最后一跳背书真实推给你，你系统正常签收即闭环。 |
| 已经写了「承兑签收」，想测全链真实联调 | `WAIT_REAL_EXTERNAL` | 走到承兑步挂起等你系统回 `CIM.004`，超时可一键改为代签继续。 |

### 2.3 预置场景模板清单（8 大高频模板）

| 模板代码 (`presetCode`) | 名称 | 自动编排链路 | 典型用途 |
| --- | --- | --- | --- |
| `READY_SPLITTABLE_BILL` | 已收票可拆分电票 | `NES.001 → NES.002 → NES.003`（支持 `AC01`/`AC02`） | 最基础的流通起步票 |
| `SPLIT_MULTI_ENDORSE` | 拆包 + 多手背书星图票 | 三合一出票 → 按指定比例拆分子票（`NES.006` 拆包背书 2~3 手，可选交棒外部渠道） | 测试拆包、子票星图、复杂历史链 `CIM.025` |
| `PLEDGED_ACTIVE` | 已质押待解押票 | 三合一出票 → `NES.009` 质押签收 | 测试 `NES.010` 解质押与质押到期代理提示付款 |
| `DISCOUNT_BUYOUT_DONE` | 买断式贴现已结清票 | 三合一出票 → `NES.007`（买断）→ DVP 清算完成 | 测试贴现台账、转贴现/再贴现前置票池 |
| `DISCOUNT_REPO_NEAR_DUE` | 回购式贴现临期票 | 三合一出票 → `NES.007`（回购式）→ 单票时空机平移至回购开放/到期日 | 测试 `NES.008` 回购赎回与逾期自动解押 |
| `DUE_TOMORROW_PROMPT` | `T-1` 明日到期可提示付款票 | 三合一出票（可选多手背书）→ 单票时空机平移 `dueDate = 明日` | 测试提示付款（`NES.011`）、主动付款（`NES.016`）与到期清算 |
| `DISHONORED_FOR_RECOURSE` | 已拒付待追索票（带多前手） | 三合一出票 → 2 手背书（可选保证 `NES.004`）→ 单票调期至当日到期 → `NES.011` 模拟拒付（`SU01`） | 直接激活「追索权连带责任地图」与 `NES.012`/`013` 追索清偿 |
| `TRADE_READY_PACKAGE` | 转贴现/再贴现前置合规票 | 商业银行承兑/贴现完成且期限合规（如剩余 90~180 天）的已贴现票据 | 直接进入 `#trade-transfer` / `#rediscount` 交易台报价 |

### 2.4 单票时空机（`SingleBillTimeWarpService`）

- **作用对象**：单个 `billId` 或整个 30 位 `packageNo`（当指定整包时，同包内所有活跃子票保持出票日/到期日严格一致，维护 CPES 票据包日期不变量）。
- **支持快捷模式**：
  - `SHIFT_DAYS`：出票日与到期日整体向前/向后平移 `deltaDays` 天；
  - `SET_DUE_OFFSET`：直接设定目标到期日相对于当前营业日的偏移（如 `T-1` 明日到期、`T` 今日到期、`T+1` 已逾期 1 天、`T+30` 剩余 30 天），自动同步前移 `issue_date` 保证 `issue_date <= currentBusinessDate` 且 `issue_date <= due_date`；
  - `SET_REPO_OFFSET`：若存在有效回购式贴现（`sim_discount`）或回购交易（`sim_trade_deal`），同步平移回购开放日/回购到期日。
- **单票加速触发选项（可选）**：
  - `triggerPromptPayment = true`：若平移后 `dueDate <= currentBusinessDate`，仅对该单票调用 `MaturityPromptPaymentService` 单票入口（不扫全库），立刻生成到期提示付款；
  - `triggerRepoMaturity = true`：仅对该单票关联的回购记录执行到期解押检查。
- **审计留痕**：每次时间折叠向 `sim_bill_state_event` 写入事件类型为 `TIME_WARP` 的审计记录（含原日期、目标日期、操作来源 `UI` / `AI_MCP` / `AI_CLI`）。

### 2.5 与 V64/V65 智能分流自动联动

- 造票请求支持传入 `claimWorkstationId` 或 `claimWorkstationIp`（前端自动带入当前浏览器客户端 IP 匹配的工作站，AI 也可显式指定）：
  - 票据出票生成 30 位 `packageNo` 后，第一时间自动调用 `DownlinkSmartRoutingService` 登记该票据包的 **`BILL_CLAIM`（票据包认领）**；
  - 后续造票过程中或造票完成后产生的所有外部下行回调，全部精准路由到发起者的本机工作站，绝不串台到共享环境其他同事。

---

## 3. 第二期：CPES 混沌工程故障注入台详细设计

### 3.1 拦截架构与数据流

```mermaid
flowchart LR
    subgraph INBOUND["上行入站混沌拦截"]
        EXT_REQ["外部系统 POST /exchange/inbound"] --> EX_C["ExchangeController"]
        EX_C --> IN_HOOK{"ChaosInboundInterceptor<br/>命中上行规则?"}
        IN_HOOK -->|"FORCE_REJECT"| REJ["直接返回指定错误码/拒绝CIM.001"]
        IN_HOOK -->|"GHOST_TIMEOUT"| REAL_RUN["先正常执行 InboundMessageService 落库"] --> HOLD["延迟响应或抛出 504 假超时"]
        IN_HOOK -->|"未命中"| NORM_IN["正常 InboundMessageService"]
    end

    subgraph OUTBOUND["下行投递混沌拦截"]
        OB_TASK["OutboxDispatcher 领取待发任务"] --> ROUTE["DownlinkSmartRoutingService<br/>解析目标通道/工作站/票号"]
        ROUTE --> OUT_HOOK{"ChaosOutboundInterceptor<br/>命中下行规则?"}
        OUT_HOOK -->|"DELAY / REORDER"| DEFER["改写 next_retry_at 延后投递"]
        OUT_HOOK -->|"DUPLICATE"| DUP["首次投递后按间隔连发 N 次同 MsgId"]
        OUT_HOOK -->|"DROP_OR_FAIL"| FAIL["模拟 502/超时失败并进入重试"]
        OUT_HOOK -->|"CHANNEL_STRIKE"| STRIKE["旁路触发 CCM.007 强退 / CCM.014 故障"]
        OUT_HOOK -->|"未命中"| NORM_OUT["正常 HTTP POST 下行"]
    end
```

### 3.2 七大金融级混沌故障原语

| 方向 | 故障类型 (`faultType`) | 中文名 | 核心参数 (`configJson`) | 典型测试目的 |
| --- | --- | --- | --- | --- |
| **下行** | `DELAY` | 下行网络延迟 | `minDelayMs`, `maxDelayMs` | 检验业务系统异步等待、前端轮询与超时补偿 |
| **下行** | `REORDER` | 报文乱序投递 | `holdMessageCodes`（如 `["CIM.004.001"]`）, `holdMs`（如 `3000`） | 故意让 `CAS.001.002`（清算通知）早于 `CIM.004.001`（应答转发）到达，检验业务状态机乱序容错 |
| **下行** | `DUPLICATE` | 幂等重复轰炸 | `repeatCount`（2~5）, `intervalMs`（100~2000） | 同一 `MsgId` 连续投递 N 次，检验业务系统防重复入账与防重复改状态 |
| **下行** | `DROP_OR_FAIL` | 瞬断/抖动重试 | `failTimes`（前 N 次故意按失败记账，第 N+1 次放行）, `httpStatus`（502/504） | 检验 Outbox 重试与业务系统断网恢复后的最终一致性 |
| **下行** | `CHANNEL_STRIKE` | 渠道突袭中断 | `strikeType`（`CCM007_FORCE_LOGOUT` / `CCM014_FAULT`）, `afterHitCount` | 业务中途突发票交所强退或节点故障，检验重登恢复机制 |
| **上行** | `GHOST_TIMEOUT` | 上行假超时（已落库） | `delayMs`（如 `15000`）, `returnHttpStatus`（504 或 200 延迟） | 模拟器**实际已完成业务落库**，但外部系统收到超时，检验业务系统重复提交/查询查复/日终对账补单能力 |
| **上行** | `FORCE_REJECT` | 强制业务/协议拒收 | `errorCode`（如 `PE000010`/`SU01`）, `errorMessage` | 无需改代码即可测冷门异常码分支与失败回滚 |

### 3.3 共享环境五重安全护栏（强制不变量）

1. **强制作用域隔离（禁止无界全局炸弹）**：创建任何混沌规则时，必须至少指定以下维度之一，否则后端直接 `400 CHAOS_SCOPE_REQUIRED` 拒绝：
   - `targetChannelCode`（6 位外部渠道号）；
   - `targetWorkstationId`（V64 本机工作站 ID）；
   - `targetPackageNo`（30 位票据包号）。
2. **强制 TTL 自动熔断**：
   - 每条规则必须设置 `ttlSeconds`（默认 `300` 秒，最小 `30` 秒，硬上限 `1800` 秒 / 30 分钟）；
   - 规则匹配前先检查 `expires_at <= now`，到期自动失效，后台定时清理任务每 30 秒扫描并标记 `EXPIRED`。
3. **命中次数熔断（`maxHits`）**：
   - 支持配置最大命中次数（默认 `20`，最大 `100`），达到后自动切换为 `EXHAUSTED`，防止循环风暴。
4. **全局紧急总熔断（Kill Switch）**：
   - 运行时参数 `chaos.global.enabled`（持久化于 `sim_runtime_parameter`，默认 `true`）；
   - 一旦存在至少 1 条 `ACTIVE` 混沌规则，前端全局顶栏渲染醒目红橙色提示条「⚡ 混沌演练生效中（N 条）」，附带「**一键全部熔断**」按钮（调用 `POST /api/chaos/emergency-stop` 瞬间停用全部活跃规则）。
5. **实景因果泳道可视化留痕**：
   - 每次规则命中落 `sim_chaos_event`（关联 `message_instance_id`、`outbox_task_id`、`package_no`、`rule_id`）；
   - 现有 `GraphTraceController` 泳道组装时附加该报文的混沌命中徽标（如 `🌪️ 混沌注入：幂等轰炸 x3`），排错时一眼识别是否人为注入故障。

---

## 4. 第三期：双模 AI 接入层详细设计（第 1 档 MCP/OpenAPI + 第 2 档 Skill/CLI）

### 4.1 针对内网 DeepSeek V4.1 Flash 的“反向受控接入”模式

鉴于内网 `DeepSeek V4.1 Flash` 仅通过**公司内部网页**与 **IDE AI 插件**使用、模拟器无法直连模型 API，设计**统一原子工具层 `AiToolRegistry`**，一次编写同时驱动两档接入：

- **第 1 档（直连协议层）**：原生 Java 8 **MCP Server**（同时支持 Streamable HTTP `POST /mcp` 与 SSE `GET /mcp/sse` + `POST /mcp/messages`）+ **OpenAPI 3.0 Schema**（`GET /api/ai/openapi.json`）；
- **第 2 档（免 MCP 通用层）**：动态生成的 **`SKILL.md` 操作手册**（`GET /api/ai/skill.md`）+ 零外部依赖的 **Bash/PowerShell CLI 封装脚本**（`GET /api/ai/cli/cpes-ai.sh` & `/cpes-ai.ps1`）+ 简洁语义 REST API（`POST /api/ai/tools/{toolName}`）。

### 4.2 统一原子工具目录（`AiToolRegistry` + `AiExtendedToolRegistrar`，已落地全量 72 个受控工具 + 5 角色 Profile + MCP Resources & Prompts）

为最大化赋能第三方 MCP 客户端、内网智能体平台与 Skill/CLI 助手，完整开放 **72 个统一原子工具**（**51 个纯只读全维度台账/知识库/规则/Schema/图谱/计算/协议/诊断工具** + **21 个受控写演练联调/Playbook 工具**），支持 **5 套角色场景 Profile**（`all` / `dev` / `qa` / `trade` / `readonly`，且 `readonly` 在 `tools/call` 硬拦截写工具），并同时在 MCP Server 完整实现 `resources` 与 `prompts` 能力，按 6 大领域组织：

1. **环境、主体、安全与门禁（15 项）**：`cpes_get_environment_overview`、`cpes_check_channel_readiness`、`cpes_query_subjects`（支持结构化字段过滤、分页与 `activeManagementAccounts`/`creditQueries`）、`cpes_query_security_and_public_control`、`cpes_query_response_policies`、`cpes_decide_manual_approval`（受控写）、`cpes_query_channel_sessions`、`cpes_check_entity_eligibility`、`cpes_query_subject_events`、`cpes_query_pkm_key_history`、`cpes_query_public_control_details`、`cpes_query_scenario_rules`、`cpes_query_system_config_and_runtime`、`cpes_channel_security_onboarding`（受控写，单渠道证书绑定/登录退出/PKM 登记/单渠道安全点对点通知）、`cpes_manage_business_subjects`（受控写，`MEM.006`/`007` 报备与 `MEM.001`–`005` 主数据通知）。
2. **票据主档、星图、票面、追索与业务发起（8 项）**：`cpes_query_bills`、`cpes_inspect_bill`（支持 `compact`/`includePackageBills`/`includeConversation`/`includeActionHints`）、`cpes_get_bill_circulation_graph`、`cpes_get_bill_specimen`、`cpes_get_recourse_liability_map`、`cpes_query_recourses`、`cpes_query_business_initiation_candidates`、`cpes_initiate_business`（受控写）。
3. **报文、协议异常、异步下行与因果诊断（11 项）**：`cpes_query_messages`、`cpes_get_message_detail`、`cpes_query_protocol_failures`、`cpes_query_downlinks`、`cpes_resend_failed_downlink`（受控写）、`cpes_diagnose_trace`（含 `pendingApprovals`/`queuedClearings`/`downlinkOutbox`/`channelGateStatus` 四大卡点聚合）、`cpes_query_message_conversation`、`cpes_query_protocol_failure_attempts`、`cpes_query_downlink_endpoints`、`cpes_reprocess_protocol_failure`（受控写）、`cpes_manage_downlink_task`（受控写）。
4. **交易、贴现、再贴现、付款、贸易背景、撤销与日终对账（13 项）**：`cpes_query_trades`（支持 `quoteId`/`dealId`/`status`/`branchCode`/`packageNo` 精准过滤）、`cpes_query_rediscount`（支持 `applyId`/`status`/`branchCode`/`packageNo` 精准过滤）、`cpes_query_discounts`、`cpes_query_payments`（支持 `packageNo`/`status`/`clearingStatus`/`paymentType` 精准过滤）、`cpes_query_trade_info`、`cpes_query_cancellations`、`cpes_query_day_end_and_files`、`cpes_query_trade_eligible_bills`、`cpes_query_rediscount_quota_summary`、`cpes_query_day_end_run_detail`、`cpes_query_reconciliation_and_file_meta`、`cpes_complete_pending_clearing`（受控写）、`cpes_trade_and_rediscount_action`（受控写，覆盖全部 18 项转贴现/回购/再贴现与人行授信/受理关系通知动作）。
5. **场景造票工厂与单票时空机（6 项）**：`cpes_list_scenario_presets`、`cpes_create_scenario_bill`（受控写，支持 `FREEZE` 冻结与 `PLEDGE_RELEASE` 质押解除等可组合步骤）、`cpes_query_scenario_runs`、`cpes_resume_scenario_with_proxy`（受控写）、`cpes_time_warp_bill`（受控写）、`cpes_query_time_warp_eligible_bills`。
6. **混沌工程演练、工作站智能分流、CPES 知识库/协议助手与高 ROI 研发测试工具（19 项）**：`cpes_chaos_list_rules`、`cpes_chaos_inject_rule`（受控写）、`cpes_chaos_clear_rules`（受控写）、`cpes_workstation_claim_bill`（受控写，查看/认领票据包/干跑测算）、`cpes_manage_workstation`（受控写，工作站名片创建/绑定/更新/删除）、`cpes_manage_smart_routing_rules`（受控写，报文/业务分流规则管理、票据包解绑与单条血缘清理）、`cpes_protocol_assistant`（`VALIDATE` / `SCHEMA` 完整 XSD 约束树与原文 / `SAMPLE` / `DICTIONARY`）、`cpes_query_rules_and_flows`（结构化业务规则/状态机/时序/校验公式/27 项 AR&NT 场景/错误码库）、`cpes_kb_search`（内置 311 份官方 V1.4 分册/附录/业务指南/Schema 文档全文检索）、`cpes_kb_read_section`（知识库目录/大纲/章节原文精读）、`cpes_kb_lookup_appendix_code`（《附录2：基础数据清单》全量 570+ 条官方 CDS 码表查询）、`cpes_send_raw_inbound`（受控写，支持 `autoGenerateMsgId` 与 `autoSign`=`NONE`/`PTCPT_NAKED`/`PKCS7`）、`cpes_trigger_sample_downlink`（受控写，真实 SM2 签名合规模拟下行）、`cpes_send_ccm_collab_message`（受控写，`CCM.008`/`009`/`010` 协同通信）、**`cpes_protocol_crypto_helper`**（191B 协议头编解码、33位 MsgId/30位票据包号合规校验与生成、SM2/PKCS#7 验签诊断与离线试签）、**`cpes_diff_xml`**（双报文或对标官方 XSD 样例的语义 Diff 与 `<xs:sequence>` 标签顺序检测）、**`cpes_calculate_cpes_formula`**（贴现/转贴现/质押式回购/买断式回购/子票区间精确 `BigDecimal` 算息与切分）、**`cpes_wait_and_assert`**（1–15s 服务端短轮询状态断言）、**`cpes_run_playbook`**（受控写，支持 20 步 + 5 步 `finallySteps`、`{{var}}` 递归替换、`saveAs` 路径提取、步骤断言、4 套内置模板与 `dryRun`）。

> **AI 明确禁区（Hard Deny）**：严禁注册切全局营业日、触发全库日终、修改全局安全门禁、修改全局默认应答策略、删除主数据等高危运维工具；调用高危禁区名称直接返回 `403 AI_HARD_DENY` 并落 `DENIED` 审计。

### 4.3 第 1 档接入细节：Java 8 原生 MCP Server 与 OpenAPI

1. **协议兼容性**：
   - 完整实现 MCP 规范 `2024-11-05` / `2025-03-26` 三大支柱：
     - `initialize`：返回 `serverInfo = { name: "cpes-bill-simulator", version: "1.2.0", profile }` 与 `capabilities = { tools, resources, prompts }`；
     - `notifications/initialized`：返回 `202 Accepted`；
     - `tools/list`、`tools/call`：按会话绑定或参数指定的 Profile（`all`/`dev`/`qa`/`trade`/`readonly`）返回过滤后的工具定义（含 `destructiveHint`/`idempotentHint` 标注）与同步审计执行，`readonly` 模式硬拦截 `CONTROLLED_WRITE`；
     - `resources/list`、`resources/templates/list`、`resources/read`：暴露 4 项实时状态资源（`cpes://live/environment`、`cpes://live/channels`、`cpes://live/enterprises`、`cpes://live/pending-tasks`）及 4 类动态模板（`cpes://kb/{docId}`、`cpes://schema/{up|down}/{messageCode}`、`cpes://appendix2/{categoryCode}`、`cpes://rules/{topic}`）；
     - `prompts/list`、`prompts/get`：内置 **10 套**票据研发测试专家提示词模板（报文开发、故障诊断、合规代码审查、测试方案设计、新渠道入网与工作站绑定、许愿式造票、下行回调排障、转贴现与再贴现联调、日终对账审计、自动化回归套件编写）；
     - `ping`：心跳保活。
   - **双传输通道同时开放**：
     - **Streamable HTTP**：`POST /mcp?profile=dev` 直接收发 JSON-RPC 2.0，无长连接断线烦恼，适合新版 Cursor / Cline / 各类内网网关；
     - **Legacy HTTP+SSE**：`GET /mcp/sse?profile=dev` 下发 `event: endpoint` + `POST /mcp/messages?sessionId=...`，兼容只支持旧版 SSE 的 IDE 插件与 Dify/FastGPT。
2. **可选访问口令**：
   - 运行时参数 `ai.mcp.enabled`（默认 `true`）与 `ai.mcp.token`（默认空，内网免密；若填写则校验 `Authorization: Bearer <token>` 或 `?token=<token>`）。
3. **OpenAPI 3.0.3 导出**：
   - `GET /api/ai/openapi.json?profile=...&accessMode=...` 自动从 `AiToolRegistry` 生成带 `components.schemas` 的 OpenAPI 3.0.3 文档（包含所有工具接口以及 `/api/ai/playbooks/run`、`/api/ai/diagnostic-bundle`），可直接导入企业内部智能体网页平台。

### 4.4 第 2 档接入细节：免 MCP 的 IDE AI Agent 套件（Skill 标准包 + 零依赖 CLI）

针对公司内网 IDE AI 插件**不支持 MCP 但支持读取工程文件与运行终端命令**的场景，提供开箱即用的「第 2 档套件」：

1. **动态 AI Skill 手册（`GET /api/ai/skill.md?profile=...`）与标准 Agent Skill 目录包（`GET /api/ai/skill-bundle.zip?profile=...`）**
   - `SKILL.md` 自动注入意图 → 工具快速路由决策表、当前环境真实内网 `baseUrl` / 营业日 / 渠道与企业及 CPES V1.4 核心枚举速查卡片、多步标准 SOP 实战配方、MCP Profiles/Resources/Prompts 清单以及明确的安全红线；
   - `GET /api/ai/skill-bundle.zip` 一键导出标准 Agent Skill 目录结构（`SKILL.md` + `scripts/cpes-ai.ps1` + `scripts/cpes-ai.sh` + `references/mcp-config.json` + `references/sample-playbook.json`），解压至 `.claude/skills/`、`.cursor/skills/` 或 `.agent/skills/` 即装即用。
2. **零依赖跨平台 CLI 脚本**
   - `GET /api/ai/cli/cpes-ai.sh`（Linux/macOS/Git Bash，仅依赖 `curl`，完整支持 Bearer Token、`@file.json` 参数载入与全部新子命令）
   - `GET /api/ai/cli/cpes-ai.ps1`（Windows PowerShell 5.1，仅依赖原生 `Invoke-RestMethod`，支持 `-BodyFile`/`-XmlFile`/`-File`/`-Profile`/`-Compact` 与全部新子命令）
   - 提供极简子命令（直接转发到 `POST /api/ai/tools/{toolName}`），降低模型拼错复杂 JSON 的概率：
     ```powershell
     # 一句话造拆包两手背书票并认领到本机，前置内场秒造、最后一步等我签收
     ./cpes-ai.ps1 make-bill -Preset SPLIT_MULTI_ENDORSE -Amount 5000000 -Channel 100001 -ExternalPolicy INTERNAL_BUILD_HANDOFF -SyncMode STOP_BEFORE_LAST_SIGN

     # 单票时空机：将票据到期日折叠到明天
     ./cpes-ai.ps1 time-warp -PackageNo 610000012026120600000000000001 -DueOffsetDays 1

     # 混沌演练：对渠道 100001 的 CIM.004 注入幂等轰炸 3 次，5 分钟自动熔断
     ./cpes-ai.ps1 chaos-inject -Channel 100001 -FaultType DUPLICATE -MessagePattern "CIM.004.*" -RepeatCount 3 -Ttl 300

     # 拉取实景因果泳道根因诊断
     ./cpes-ai.ps1 diagnose -Target 100001000000000202612060000000001

     # 演练结束一键清理混沌规则
     ./cpes-ai.ps1 chaos-clear -Channel 100001
     ```
3. **通用 JSON 剧本 & 诊断上下文（顺带覆盖纯聊天型内部网页）**
   - 前端提供「导入/导出 JSON 演练剧本」与「复制 AI 诊断包（Markdown）」按钮，哪怕在完全隔离的纯聊天网页里也能复制粘贴联动 DeepSeek。

---

## 5. 数据库设计（Flyway `V66__scenario_chaos_ai_platform.sql`）

严格遵循 V64 跨库规范（`sim_sequence` 发号、`BIGINT` 主键、`INTEGER` 标志位、`TEXT` 存 JSON，无 PG 专属语法），新增 5 张表：

```sql
-- V66: 场景造票工厂 + 单票时空机 + 混沌工程故障注入台 + AI 工具调用审计
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本

INSERT INTO sim_sequence (sequence_name, sequence_value) VALUES ('SCENARIO_RUN_ID', 0);
INSERT INTO sim_sequence (sequence_name, sequence_value) VALUES ('SCENARIO_STEP_ID', 0);
INSERT INTO sim_sequence (sequence_name, sequence_value) VALUES ('CHAOS_RULE_ID', 0);
INSERT INTO sim_sequence (sequence_name, sequence_value) VALUES ('CHAOS_EVENT_ID', 0);
INSERT INTO sim_sequence (sequence_name, sequence_value) VALUES ('AI_TOOL_AUDIT_ID', 0);

-- 1. 场景造票编排运行记录
CREATE TABLE sim_scenario_run (
    id BIGINT NOT NULL PRIMARY KEY,
    preset_code VARCHAR(64) NOT NULL,
    run_name VARCHAR(120) NOT NULL,
    run_status VARCHAR(32) NOT NULL,           -- RUNNING / WAITING_EXTERNAL / COMPLETED / FAILED / CANCELED
    external_policy VARCHAR(32) NOT NULL,      -- INTERNAL_BUILD_HANDOFF / PROXY_AUTO_SIGN / WAIT_REAL_EXTERNAL / INTERNAL_ONLY
    external_sync_mode VARCHAR(32) NOT NULL,   -- STOP_BEFORE_LAST_SIGN / SYNC_FINAL_CIM025 / SILENT_PROXY
    target_channel_code VARCHAR(16),
    claim_workstation_id BIGINT,
    package_no VARCHAR(40),
    root_bill_id BIGINT,
    request_json TEXT,
    summary_json TEXT,
    error_message VARCHAR(500),
    trigger_source VARCHAR(32) NOT NULL DEFAULT 'WEB_UI', -- WEB_UI / AI_MCP / AI_CLI / AI_API
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_scenario_run_status ON sim_scenario_run (run_status, created_at);
CREATE INDEX idx_sim_scenario_run_pkg ON sim_scenario_run (package_no);

-- 2. 场景造票步骤明细
CREATE TABLE sim_scenario_step (
    id BIGINT NOT NULL PRIMARY KEY,
    run_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    step_code VARCHAR(48) NOT NULL,            -- ISSUE / ACCEPTANCE / COLLECTION / ENDORSE / SPLIT_ENDORSE / PLEDGE / DISCOUNT / TIME_WARP / SYNC_CIM025
    step_name VARCHAR(100) NOT NULL,
    step_status VARCHAR(32) NOT NULL,          -- PENDING / COMPLETED / WAITING_EXTERNAL / PROXY_SIGNED / FAILED / SKIPPED
    proxy_signed INTEGER NOT NULL DEFAULT 0,
    target_bill_id BIGINT,
    subrange_text VARCHAR(64),
    message_instance_id BIGINT,
    business_case_id BIGINT,
    detail_message VARCHAR(500),
    elapsed_ms BIGINT DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_scenario_step_run ON sim_scenario_step (run_id, step_order);
CREATE INDEX idx_sim_scenario_step_case ON sim_scenario_step (business_case_id);

-- 3. 混沌工程故障注入规则
CREATE TABLE sim_chaos_rule (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_name VARCHAR(120) NOT NULL,
    direction VARCHAR(16) NOT NULL,            -- OUTBOUND / INBOUND
    fault_type VARCHAR(32) NOT NULL,           -- DELAY / REORDER / DUPLICATE / DROP_OR_FAIL / CHANNEL_STRIKE / GHOST_TIMEOUT / FORCE_REJECT
    rule_status VARCHAR(24) NOT NULL,          -- ACTIVE / DISABLED / EXPIRED / EXHAUSTED
    target_channel_code VARCHAR(16),
    target_workstation_id BIGINT,
    target_package_no VARCHAR(40),
    message_code_pattern VARCHAR(120),         -- 通配符，如 CIM.004.* / CAS.001.002 / *
    config_json TEXT,
    ttl_seconds INTEGER NOT NULL DEFAULT 300,
    max_hits INTEGER NOT NULL DEFAULT 20,
    hit_count INTEGER NOT NULL DEFAULT 0,
    expires_at TIMESTAMP NOT NULL,
    trigger_source VARCHAR(32) NOT NULL DEFAULT 'WEB_UI',
    remark VARCHAR(300),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_chaos_rule_active ON sim_chaos_rule (rule_status, direction, expires_at);
CREATE INDEX idx_sim_chaos_rule_channel ON sim_chaos_rule (target_channel_code, rule_status);

-- 4. 混沌故障命中事件（联动因果泳道）
CREATE TABLE sim_chaos_event (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_id BIGINT NOT NULL,
    rule_name VARCHAR(120) NOT NULL,
    direction VARCHAR(16) NOT NULL,
    fault_type VARCHAR(32) NOT NULL,
    channel_code VARCHAR(16),
    workstation_id BIGINT,
    package_no VARCHAR(40),
    message_code VARCHAR(32),
    message_instance_id BIGINT,
    outbox_task_id BIGINT,
    action_summary VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_chaos_event_rule ON sim_chaos_event (rule_id, created_at);
CREATE INDEX idx_sim_chaos_event_msg ON sim_chaos_event (message_instance_id);
CREATE INDEX idx_sim_chaos_event_pkg ON sim_chaos_event (package_no);

-- 5. AI 工具调用审计日志
CREATE TABLE sim_ai_tool_audit (
    id BIGINT NOT NULL PRIMARY KEY,
    channel_type VARCHAR(24) NOT NULL,         -- MCP_HTTP / MCP_SSE / AI_CLI / AI_REST
    tool_name VARCHAR(64) NOT NULL,
    client_ip VARCHAR(64),
    arguments_json TEXT,
    result_status VARCHAR(24) NOT NULL,        -- SUCCESS / ERROR / DENIED
    result_summary VARCHAR(500),
    elapsed_ms BIGINT DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_ai_audit_time ON sim_ai_tool_audit (created_at);
CREATE INDEX idx_sim_ai_audit_tool ON sim_ai_tool_audit (tool_name, result_status);
```

> 落地 `V66` 后，同步使用仓库既有脚本重生成 `postgresql_16_bill_simulator.sql`、`dameng_8_bill_simulator.sql` 及 GaussDB 基线，并补齐 DM8 测试兼容性验证。

---

## 6. REST / MCP API 契约汇总

### 6.1 场景造票工厂与单票时空机 API

| 方法与路径 | 说明 |
| --- | --- |
| `GET /api/test-tools/scenario-factory/presets` | 获取 8 大预置造票模板与外部渠道协同模式说明 |
| `POST /api/test-tools/scenario-factory/runs` | 启动一次场景造票任务（支持模板或自定义步骤 DSL） |
| `GET /api/test-tools/scenario-factory/runs` | 分页查询造票运行历史与状态 |
| `GET /api/test-tools/scenario-factory/runs/{id}` | 查询单次造票运行及各步骤明细（含生成票号、子票列表、关联报文 ID） |
| `POST /api/test-tools/scenario-factory/runs/{id}/proxy-continue` | 当任务停在 `WAITING_EXTERNAL` 时，一键转为模拟器代签并继续执行后续步骤 |
| `POST /api/test-tools/time-warp/bill` | 单票时空机：平移指定 `billId` / `packageNo` 日期并可选触发单票到期提示付款/回购解押 |

### 6.2 混沌工程故障注入台 API

| 方法与路径 | 说明 |
| --- | --- |
| `GET /api/chaos/overview` | 混沌总控概览（全局开关、活跃规则数、近期命中数、可一键熔断状态） |
| `GET /api/chaos/rules` | 查询混沌规则列表（支持按状态/方向/渠道筛选） |
| `POST /api/chaos/rules` | 创建混沌故障规则（强制作用域 + TTL 校验） |
| `POST /api/chaos/rules/{id}/disable` | 手动停用指定规则 |
| `POST /api/chaos/emergency-stop` | **一键全局紧急熔断**（立即停用全部 `ACTIVE` 混沌规则） |
| `GET /api/chaos/events` | 分页查询混沌命中审计事件（可按规则、票号、报文 ID 检索） |

### 6.3 双模 AI 接入 API

| 方法与路径 | 档位 | 说明 |
| --- | --- | --- |
| `POST /mcp` | 第 1 档 | MCP Streamable HTTP（JSON-RPC 2.0：`initialize` / `tools/list` / `tools/call` / `ping`） |
| `GET /mcp/sse` + `POST /mcp/messages` | 第 1 档 | MCP 传统 HTTP+SSE 传输端点 |
| `GET /api/ai/openapi.json` | 第 1 档 | 自动生成的 OpenAPI 3.0 Schema（适配企业 AI 网页/智能体平台导入） |
| `GET /api/ai/tools` | 第 1/2 档 | 列出已注册工具清单及 JSON Schema |
| `POST /api/ai/tools/{toolName}` | 第 1/2 档 | 语义化统一工具执行入口（供 CLI 与 REST 直接调用） |
| `GET /api/ai/skill.md` | 第 2 档 | 动态生成的 AI 操作手册（含实时环境地址、渠道/主体摘要、防呆守则） |
| `GET /api/ai/cli/cpes-ai.sh` / `.ps1` | 第 2 档 | 零依赖 Bash / PowerShell CLI 封装脚本下载 |
| `GET /api/ai/audit` | 通用 | 分页查询 AI 工具实时调用审计流 |

---

## 7. 前端页面与交互设计

### 7.1 导航入口与全局告警
- 在侧边栏「**票据交易**」分组下方新增独立菜单分组：**「测试工具」**（位于「票据交易」与「日终与系统」之间），下设三个独立页面：
  1. **⚡ 场景造票与时空机**（路由 `#scenario-factory`，第一期交付）
     - 顶部为 8 张语义模板卡片（支持一键快速填充）；
     - 左侧配置区清晰展示「**外部渠道协同模式**（推荐：`内场秒造 → 最后一跳交棒` / `模拟器代签加速` / `真实等待外部`）」与「**终态同步方式**」，并自动联动 V64 本机工作站认领；
     - 右侧实时展示编排步骤条（含“模拟器代签”紫色微标、待外部签收时的「**一键改为模拟器代签继续**」按钮），造完后直接给出「打开子票星图」「查看仿真票面」「追索权责任地图」「送入单票时空机」「跳转票据查询」五个高频联动入口；
     - 页内提供「**单票时空机**」与「**造票运行台账**」页签，所有时间列统一使用 `TimeCell`，状态统一使用 `StatusPill`。
  2. **🌪️ 混沌故障注入台**（路由 `#chaos-studio`，第二期交付）
     - 顶部预设快捷演练剧本（如「乱序清算冲击」「幂等轰炸 3 连击」「上行假超时演练」），一键填入表单；
     - 规则列表清晰显示作用域胶囊、剩余 TTL 倒计时、命中进度条（`hitCount / maxHits`）与停用按钮；
     - 底部实时展示混沌命中事件流，点击任意行可直接弹出 `MessageDetailDrawer` 或 `MessageTraceSwimlaneModal`（泳道中带混沌命中红标）。
  3. **🤖 AI 接入中心（第 1 档 MCP + 第 2 档 Skill/CLI）**（路由 `#ai-hub`，第三期交付）
     - 左卡（第 1 档）：一键复制 MCP JSON 配置（含 Streamable HTTP 与 SSE 两种片段）及 OpenAPI 3.0 地址、口令开关；
     - 右卡（第 2 档）：一键下载/复制 `SKILL.md`、`cpes-ai.ps1`（Windows）、`cpes-ai.sh`（Mac/Linux），附带面向 `DeepSeek V4.1 Flash` 的 3 条实测 Prompt 示例；
     - 下方为实时 **AI 工具调用审计流**（使用统一 `TimeCell` 与 `StatusPill`），演示时 AI 每执行一步立刻高亮滚动。
- **前端表单控件强制基线（全三期通用）**：所有下拉选择强制使用 `frontend/src/components/FilterCombobox.jsx`（云隙 Glass 两行式 Portal 下拉，表单区用 `variant="dialog"`、台账筛选条用 `variant="filter"`），**严禁使用原生 `<select>`**；所有日期选择强制使用 `frontend/src/components/DatePicker.jsx`，**严禁使用原生 `<input type="date">`**；所有表格时间列强制使用 `TimeCell`。
- **全局混沌红条**（第二期）：在 `AppLayout` 顶栏下方，仅当存在活跃混沌规则时自动浮现极简告警条，提示当前生效规则数与**一键紧急熔断**按钮，防止同事忘记关闭故障规则。

---

## 8. 分期实施计划与验收标准

| 阶段 | 交付范围 | 核心验证标准 |
| --- | --- | --- |
| **第一期：场景造票工厂 + 单票时空机** | `V66` 迁移与三库基线；`ScenarioExecutionContext`、`ScenarioFactoryService`（4 种外部协同策略 + 8 大模板）、`SingleBillTimeWarpService`；对应 Controller 与 `#drill-lab` 页签 1 | 1. 内场与外部渠道代签造票均走真实 XSD 与状态机，生成的票据能正常打开子票星图与 `CIM.025` 历史链；<br/>2. 外部渠道未登录/未实现前置签收时，`PROXY_AUTO_SIGN` 与 `INTERNAL_BUILD_HANDOFF` 均可在 3 秒内成功造票并可选停在最后一步或补推 `CIM.025`；<br/>3. 单票调期不修改 `sim_business_date` 且可成功触发单票提示付款；<br/>4. 新增集成测试覆盖全部 4 种外部协同策略与单票调期。 |
| **第二期：混沌工程故障注入台** | `ChaosEngineService`、`ChaosInboundInterceptor`、`OutboxDispatcher` 混沌切面、TTL 定时熔断器、因果泳道混沌徽标、`#drill-lab` 页签 2 与全局混沌红条 | 1. 未填作用域或 TTL 超限的规则创建返回明确 `400` 校验错；<br/>2. 实测验证 `DELAY`、`REORDER`、`DUPLICATE`、`DROP_OR_FAIL`、`GHOST_TIMEOUT`、`FORCE_REJECT`、`CHANNEL_STRIKE` 均准确生效且只命中目标作用域；<br/>3. TTL 到期自动停用，`emergency-stop` 毫秒级熔断全部规则；<br/>4. 因果泳道能准确关联并标注 `sim_chaos_event`。 |
| **第三期：双模 AI 接入层（第 1+2 档）** | `AiToolRegistry`（12 工具）、`McpServerController`（HTTP + SSE）、`AiOpenApiController`、`AiSkillExportController`（`skill.md` + `.sh` + `.ps1`）、`#drill-lab` 页签 3 与 AI 审计流 | 1. 标准 MCP 客户端（Streamable HTTP & SSE）可完成 `initialize → tools/list → tools/call` 全流程闭环；<br/>2. PowerShell/Bash CLI 脚本零额外依赖直接调通造票、调期、混沌注入与泳道诊断；<br/>3. `GET /api/ai/openapi.json` 为合法 OpenAPI 3.0 文档；<br/>4. 全部调用写入 `sim_ai_tool_audit`，高危全局操作无暴露入口；<br/>5. 全量后端单测/集成测试 + 前端构建 + DM8/GaussDB 基线验证通过。 |
