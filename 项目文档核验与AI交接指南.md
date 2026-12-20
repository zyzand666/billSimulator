# 项目文档核验与 AI 交接指南

| 项目 | 内容 |
| --- | --- |
| 文档版本 | V2.18 |
| 核验日期 | 2026-11-29 |
| 适用需求基线 | `票据业务仿真模拟器需求规格说明书.md` V2.56 |
| 适用开发基线 | `项目开发进度与后续路线.md` V5.20 |
| 目标读者 | 内网 AI、后端开发、前端开发、测试、实施和后续维护人员 |
| 项目状态 | 阶段 1-13 当前约定范围已交付；2026-11-29 完成异步下行渠道热配置、票据业务发起四色象限重构、三级安全准入门禁与日终开关默认开启、达梦/GaussDB 全量包刷新及全量文档同步，工作日全量后端测试 440/440（79 个套件） |

## 0. 2026-11-29 最新核验

| 核验项 | 结果 |
| --- | --- |
| 后端测试 | 工作日 `440/440` 通过，79 个测试套件（周六、周日执行时 21 个 DVP/节假日敏感用例会以 `DVP_ON_HOLIDAY` 拒绝，见下方测试口径）；2026-11-29 专项回归：异步下行/路由 79/79 通过、安全门禁与日终默认参数 61/61 通过 |
| 数据库迁移 | V1-V56，共 56 个；PostgreSQL / DM8 / GaussDB 全量基线均为 85 张表（V56 规范默认内部渠道与直连金融机构商业银行命名） |
| 入站处理器 | `MessageHandlerRegistry` 注册 52 个报文编号 |
| 前端构建 | Vite 生产构建通过，111 个模块，`index-h6qnUvXp.js`（994.82 kB） / `index-DJGukU4S.css`（326.60 kB） |
| 本机运行包 | `项目调试产物/其他/dameng-run/bill-simulator-0.1.0-SNAPSHOT-dameng.jar` 35,275,816 字节，SHA-256 `c6f620469b55c852952a4e79a03549274515ed20a148f55e2d13a1ccb199541f`；与 `内网达梦部署/` 同包，内含上述前端资源 |
| 内网达梦包 | `内网达梦部署/bill-simulator-0.1.0-SNAPSHOT-dameng.jar` 35,275,816 字节，SHA-256 `c6f620469b55c852952a4e79a03549274515ed20a148f55e2d13a1ccb199541f`；已与本机运行包同步刷新，含 V1–V56 全量 SQL（UTF-8/GBK）、V56 增量 SQL、默认开启门禁的配置、`部署说明.md` 与 `SHA256SUMS` |
| GaussDB 包 | `内网gaussdb部署/bill-simulator-0.1.0-SNAPSHOT-gaussdb.jar` 34,512,541 字节，SHA-256 `af2bcfd64c0cd16668600a3004eab9605e82db6f1496ce26d9afa3c8804d1526`；`org.opengauss.Driver` + `jdbc:opengauss://`，已按内网 `tmsdb` 同步刷新 V1–V56 全量 SQL、默认开启门禁的配置、`部署说明.md` 与 `SHA256SUMS` |
| 8080 | 达梦模式运行中；首页引用 `index-h6qnUvXp.js` / `index-DJGukU4S.css`；`/api/system/business-date` 返回业务日期 `2026-11-30`、状态 `SS00`；异步下行按渠道热配置、票据业务发起四色象限、参数配置全部默认开启及页顶非默认状态条逻辑均已浏览器实测通过 |
| 本轮范围 | 1) 异步下行按渠道热配置实测并修复 4 项缺陷（独立按渠道参数键、DM8 空值删除兼容、5 个外部通知服务与切日通知前置校验对齐、`OutboxDispatcher` 优先 191 字节报头接收渠道且无旧地址回退、任务详情与错误摘要展示 `endpointUrl`）；2) 票据业务发起页按方案 A 升级为四色语义象限 + 阶段筛选胶囊 + 常用收藏托盘 + 搜索 + 仅看当前可办；3) 三级安全准入门禁（CCM.013 证书绑定 / CCM.005 登录 / PKM.003 公钥登记）与日终自动批处理开关全部默认开启；4) 重建 V1–V56 全量 SQL 基线、达梦/GaussDB 离线交付包并同步全项目文档 |

### 0.1 测试日期口径

业务日期首次从 `sim_business_date` 初始化时取服务器自然日；`BusinessCalendarService` 固定把周六、周日视为非营业日，`BusinessWindowService` 对 `NES.007/008/011/013/016` 的 DVP 报文在非营业日返回 `DVP_ON_HOLIDAY`。

因此：

- 周一至周五执行 `mvn test` 的基线是 440/440（79 个套件）、0 失败。
- 周六、周日执行时会出现 21 个失败，固定分布为 `PaymentFlowIntegrationTest` 9 个、`RecourseFlowIntegrationTest` 5 个、`CimNotificationScenarioIntegrationTest` 4 个、`DiscountFlowIntegrationTest` 3 个；失败信息为 `DVP_ON_HOLIDAY` 或由此导致的 `REJECTED`。
- 这是业务日历口径，不是代码回归。不要为了让周末测试通过而放宽 DVP 或节假日校验；需要完整回归时在周一至周五执行。当前测试套件没有“固定业务日期”开关，若要长期消除该日期依赖，应另开测试夹具批次注入固定工作日时钟。

## 1. 交接结论

本目录可以作为当前实现基线直接移交。项目现有文档、源码、Flyway 迁移、合并建库脚本、前端生产构建和三种 JAR 已完成交叉核验。

当前核验结果以第 0 节为准，历史明细不再维护：

| 核验项 | 当前结果 |
| --- | --- |
| 后端测试 | 工作日 `440/440` 通过，79 个测试套件；周末口径见 §0.1 |
| Web 前端 | Vite 生产构建通过，111 个模块，`index-h6qnUvXp.js` / `index-DJGukU4S.css` |
| PostgreSQL / DM8 / GaussDB 基线 | V1-V56，共 56 个迁移；合并脚本 85 张表 |
| 入站报文处理器 | `MessageHandlerRegistry` 当前注册 52 个报文编号 |
| 本机 DM8 JAR | 35,275,816 字节，SHA-256 `c6f620469b55c852952a4e79a03549274515ed20a148f55e2d13a1ccb199541f`（运行目录同包） |
| 内网 DM8 JAR | 35,275,816 字节，SHA-256 `c6f620469b55c852952a4e79a03549274515ed20a148f55e2d13a1ccb199541f`（已同步刷新） |
| GaussDB JAR | 34,512,541 字节，SHA-256 `af2bcfd64c0cd16668600a3004eab9605e82db6f1496ce26d9afa3c8804d1526`；`org.opengauss.Driver` + `jdbc:opengauss://`，内网 `tmsdb` 配置（已同步刷新） |
| 8080 | 达梦模式运行中；首页引用 `index-h6qnUvXp.js` / `index-DJGukU4S.css`，`/api/system/business-date` 返回 `2026-11-30`/`SS00`；公共控制、安全控制、贸易信息、票据业务发起、异步下行热配置、日终和文件页面均正常运行 |

## 2. AI 必读顺序

内网 AI 首次读取项目时，按以下顺序加载，避免把历史变更记录误当成待办：

1. 本文件：确认事实来源、交付基线和读取边界。
2. `AGENTS.md`：确认维护约束、构建命令和禁止事项。
3. `README.md`：获取启动方法、配置入口和主要接口。
4. `项目开发进度与后续路线.md`：确认已完成阶段、最近变更和明确非目标。
5. `票据业务仿真模拟器需求规格说明书.md`：确认功能和非功能需求。
6. `设计文档/00_设计文档索引.md`：再按业务领域读取架构、协议、数据库和详细设计。
7. 实现代码、Mapper、配置和测试：最终事实来源。
8. `项目业务与接口约束_md`：票交所业务和字段资料来源，不是对本项目现状的自动描述。

不要从项目第一天重新推断需求，也不要把“待确认”事项自动转成开发任务。只有业务方明确重新打开范围时，才建立新迭代。

## 3. 事实优先级

发生文档与实现不一致时，按以下优先级判断，并同步修正文档：

1. 可执行的自动化测试和新鲜构建结果。
2. 当前源码、`src/main/resources/application*.yml` 和 MyBatis Mapper。
3. `src/main/resources/db/migration` 中的 Flyway 迁移。
4. 根目录 `postgresql_16_bill_simulator.sql` 生成产物。
5. 需求、设计和进度文档。
6. `项目业务与接口约束_md` 中的外部规范与样例资料。

根目录合并 SQL 是从迁移生成的派生产物，不应作为新增结构的唯一编辑位置。新增或修改数据库结构时，必须先新增 Flyway 迁移，再执行生成工具。

## 4. 当前系统边界

- 模拟器同时扮演票交所和交易对手侧，机构 A 是被测票据系统。
- 票据介质仅支持 CPES 电票，`CdMedia=ME02`。
- 标准金额固定为 `StdAmt=0.01 CNY`；子票区间序号变化 1 表示金额变化 0.01 元。
- 报文为 191 字节定长报文头加 XML 正文。
- 上行只使用 `xsd/up`，下行只使用 `xsd/down`；核心收发报文执行不可关闭的 XSD 强校验。
- 不实现操作员登录鉴权、角色权限、SM4 加解密、数字信封、CA 信任链、CRL/OCSP 和 HSM。协议层的三级安全准入门禁（`CCM.013` 证书绑定门禁、`CCM.005` 登录门禁、`PKM.003` 公钥登记门禁）以及 `CCM.006.002` 登录应答、`CCM.007.002` 强制退出均已实现，且三级安全准入门禁和日终自动批处理开关当前在生产/离线交付配置与前端默认基线中均**默认开启**（仅 `src/test/resources/application.properties` 为测试便利显式关闭三项门禁），但不代表操作员身份认证。
- `CCM.013.002` 使用真实 SM2 自签名证书和 PKCS#7 对 `<MainBody>` 签名/验签；`PKM.001.001`/`PKM.003.001` 使用真实 SM2 密钥和 SM3withSM2 裸签验签。其他报文的 `PtcptSgntr`/`CdesSgntr` 仍为 `SIMULATED` 占位，不能作为身份、抗抵赖或完整性依据。
- 系统 SM2 公私钥和 CCM013 证书位于 `runtime-keys/`，登录/证书/密钥登记只服务于协议仿真，不提供生产级密钥托管。
- 内部模拟目标不创建 HTTP Outbox，报文查询发送状态显示为“内部处理”，也不会出现在异步下行页；机构 A 和动态报备的非内部渠道通过 `DownlinkEndpointPolicy` 按“渠道专属热配置（`downlink.endpoint.channel.<6位渠道>`） > 运行时默认地址（`downlink.endpoint.default`） > 启动默认（`TICKET_SYSTEM_DOWNLINK_URL`）”三级实时解析下行回调地址，`OutboxDispatcher` 优先提取 191 字节报头中的接收渠道号进行路由且不再回退已清空的旧地址。
- 只有目标接口返回 HTTP `2xx` 才记录下行发送成功。
- 当前导航为报文查询、票据查询、异常处理、异步下行、撤销业务、贸易信息、票据业务发起、业务主体、默认应答策略、公共控制、安全控制、日终批处理、对账与文件、参数配置、业务流程展示；业务流程展示固定在导航最下面。
- 业务操作、人工待办、付款追索、交易台账和贴现台账的组件/部分后端能力保留，但当前不进入固定导航或路由。

## 5. 已实现能力

### 5.1 报文与票据业务

- 协议接入、191 字节报文头、XML 安全解析、SHA-256、方向 XSD、消息防重和协议异常留痕/补收。
- 出票、承兑、提示收票、保证、增信、背书、质押、质押解除、贴现、回购赎回。
- 背书、保证、质押、解质押、贴现支持按低序号子票区间拆出业务包；签收只推进业务包，部分解质押释放包可流通、剩余区间继续质押，拒绝/撤销只合并当前业务拆出的业务包。
- 票据查询对话链按“同包号且报文子票区间包住选中票据区间”加载；票据、报文、异常、撤销和贴现台账支持最小起始-最大截止子票区间筛选；页面子票区间统一去前导零，零票显示 `0,0`。
- 提示付款、主动付款、资金排队、清算成功/失败、票据结清。
- 追索、同意清偿、DVP、部分清偿、再追索、物理拆票、责任顺序和冻结/解冻。
- 对话报价、意向询价、点击成交、匿名回购、部分成交、交易清算和交易台账。
- MEM/PAM 主数据、企业/账户/交易员准入、有限追索、支付信用和主动管理账户。
- `CIM.018.001`/`CIM.019.001` 通用通知和 16 个已接入 `NT/AR` 场景（9 AR + 7 NT）；其余 11 个场景保留统一能力和静态场景说明。
- `CIM.024.001` 票据信息查询、`CIM.025.001` 完整票据详情（参与方、`HistoryInf`、`ExtInfs/RecRange`）。
- `CIM.031.001` 贸易信息登记（OT01–OT04、合同/发票/其他凭证/附件明细、200 条上限、四元键、扩展属性和参与方账户）和 `CIM.032.001`/`CIM.033.001` 贸易信息查询应答。
- `CCM.001/002/004/005/006/007/008/009/010/013/014` 公共控制报文，以及 `PKM.001/003` 安全控制公钥登记；`CCM.013` 为真实 SM2/PKCS#7，PKM 为真实 SM2 裸签验签。

完整支持编号以 `src/main/java/com/finance/billsim/service/MessageHandlerRegistry.java` 为准，当前共 52 个。

### 5.2 异步与批处理

- 事务性 Outbox、持久化下行计划、依赖、延迟、优先级、改期、取消、租约恢复和人工重发。
- 撤销类业务、日终七项任务（未应答业务清退、到期/逾期推进、提示付款自动拒付、批量提示付款、清算未完成检查、日终文件生成、切日）、逐笔检查点、失败隔离、重试和自动调度开关。
- 六类日终内容文件、完成标记、文件生成/下载/推送/重传、外部文件导入和对账差异处理。
- 贴现台账 API 和页面组件；当前 `ENABLE_DISCOUNT_LEDGER=false`。

### 5.3 当前前端

业务主体页面有五个可访问标签：

1. 企业信息报备（主数据）：企业五个筛选条件、当前页票据账户和测试删除。
2. 票据账户：渠道、票据账户、所属企业三个条件及独立后端分页；点击行回到企业详情时保留筛选、定位页码、滚动并高亮约 4 秒。
3. 结算账户：渠道、账号、账号名称三个条件及独立后端分页；详情“查看所属企业”复用同一跳转规范。
4. 渠道与承接关系：渠道状态、会话状态（`CCM.005/006/007`）和 `MEM001`/`MEM004` 通知入口。
5. 主数据变更历史：渠道、业务对象、主数据标识、报文编号、变更类型五个条件及独立后端分页。

五套条件、页码和总数互不影响。历史记录不再固定截取最近 12 条。

业务流程展示页有两个视图，由 `.flow-view-switch` 切换：

- 「业务流程图谱」：32 条流程，按 CCM（11）、PKM（2）、NES（12）、MEM（4）、PAM（3）分类；数据源 `frontend/src/constants/businessFlows.js`，页面组件 `frontend/src/pages/BusinessFlowsPage.jsx`。`NES.001` 使用出票人和票交所仿真两列，其余审批类流程使用发起方、票据模拟器、报文接收方三列；`MEM.006` 为三方 8 条报文，`MEM.007` 为两方 2 条报文。`NES.005/008/012/013/016` 标记为规划中。
- 「通知场景 AR/NT」：`CIM.019` 页签 15 个 AR、`CIM.018` 页签 12 个 NT，共 27 个场景；16 个已有业务触发器（9 AR + 7 NT），11 个仅统一能力。数据源 `frontend/src/constants/notificationScenarios.js`。两个报文编号不得混排；流程步骤为 `CIM.018/019` 时提供跳转，场景详情可跳回已绘制流程。

票据业务发起页（`#business-initiation`）收录 16 项可发起业务（含三合一出票及 NES.001–016 核心链路），采用方案 A 四色语义象限分组（01 出票与签发 海湾蓝 `#1e5aa8` / 02 流通与融资 翡翠青 `#0f766e` / 03 到期与清偿 琥珀橙 `#b45309` / 04 撤销与风控 绛红 `#b43432`），配备阶段筛选胶囊（切换 2×2 象限与单阶段 2 列聚焦）、磨砂常用收藏托盘（`★` 持久化至 `localStorage`）、实时检索与“仅看当前可办（隐藏 0 张）”过滤，并保留全量 `data-guide="initiation-<CODE>"` 引导锚点。

全局搜索位于顶栏标题与业务日期控件之间（`Ctrl/⌘+K`），索引 15 个页面、49 条页内动作、32 条业务流程、27 个 AR/NT 场景和 30 位包号/30–40 位消息 ID/6 位渠道等结构化输入；`SearchGuide` 只负责滚动和高亮提示，不自动点击或提交业务。

列表交互基线：报文查询、票据查询、异常处理、异步下行未选中时收起右侧详情栏（`.workspace.detail-collapsed`），显示 `DetailHint`，`ghost` 关闭按钮清空选中；表格整体横向滚动，不冻结首列；顶栏只有一套“自动刷新 / 刷新 / 密度”；日终日期导航和“执行日终”在页面内 `.day-end-page-toolbar`；时间列统一 `TimeCell`，弱化文字对比度不低于 4.5:1。

## 6. 数据库基线

### 6.1 迁移链

Flyway 目录：`src/main/resources/db/migration`

| 版本 | 用途 |
| --- | --- |
| V1 | 消息、票据、业务案例、状态事件、Outbox、投递和参与机构 |
| V2 | 提示收票、保证、质押、质押解除和增信 |
| V3 | 场景、审批待办和协议异常 |
| V4 | 贴现和回购赎回 |
| V5-V6 | 转贴现及完整交易族 |
| V7 | MEM/PAM 业务主体主数据 |
| V8-V9 | 付款、清算和贴现结算通知 |
| V10-V11 | 追索、责任链、拆票和冻结 |
| V12-V13 | 协议异常补收和结构化筛选列 |
| V14 | 异步下行计划 |
| V15 | 撤销类业务 |
| V16 | 日终批处理 |
| V17-V18 | 文件、对账和承兑到期历史文件 |
| V19 | 通用通知幂等 |
| V20 | 处理结果码扩容和异常留痕 |
| V21-V23 | 三渠道十一套默认虚拟业务主体 |
| V24 | 历史银票/财票承兑人类型修复 |
| V25 | 历史报文票据包号和子票区间回填 |
| V26 | 到期自动提示付款申请外键可空 |
| V27 | 拆出业务包来源业务案例和升级回填 |
| V28 | 协议异常报文子票区间 |
| V29 | 机构参与者主数据代码规范化和 21 位编码重算 |
| V30 | 修复 10 个默认虚拟业务主体并统一代码 |
| V31 | 并发安全、MsgId 唯一索引和 Outbox 积压索引 |
| V32-V33 | PKM 密钥登记与报文关联 |
| V34-V35 | 票交所业务日期和系统状态 |
| V36-V41 | 渠道会话、运行状态、证书绑定、默认主体状态、日终文件关联和成就徽章 |
| V42-V45 | 出票主体、内部渠道标志、运行参数、主体承接关系和字段补齐 |
| V46-V48 | 有限追索、机构通知变更类型和系统行号修复 |
| V49 | `sim_public_control_number`：CCM009/010 查询书号/查复书号按渠道+类型+业务日期唯一 |
| V50 | `sim_business_calendar` 营业日/节假日和 `sim_bill.recourse_scope` 追索范围 |
| V51-V53 | 贸易信息登记汇总、主体角色类型和合同/发票/其他凭证/附件明细 |
| V54 | `sim_endorsement.behavior_seq` 和贸易信息“包号+子区间+行为+行为流水号”唯一键 |
| V55 | `sim_trade_info_extension` 及买卖双方/登记方票据账户、银行账户列 |
| V56 | 规范默认内部渠道与直连金融机构商业银行命名（100000 华东商行、200000 江南商行、100596 浦江商行、100597 申城商行、100598 汇通测试商行） |

### 6.2 合并脚本

根目录 `postgresql_16_bill_simulator.sql` 适用于空数据库首次初始化，创建独立 schema `bill_simulator`。该脚本由迁移自动生成，当前包含 V1-V56 的 56 个来源和 85 张表。

脚本与业务初始数据包含中文状态和名称，必须使用 UTF-8 客户端或等价 UTF-8 连接编码执行，避免票据状态、企业名称和文件定义被错误转码。

重新生成：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build_postgresql_baseline.ps1
```

GaussDB/openGauss 全量基线：`内网gaussdb部署/gaussdb_bill_simulator_tmsdb.sql`，来自 V1-V56、85 张表，schema 为 `tmsdb`；生成时把 PostgreSQL 的 `GENERATED BY DEFAULT AS IDENTITY` 转为 `BIGSERIAL`，并把 `ALTER COLUMN ... SET DATA TYPE` 改为 `ALTER COLUMN ... TYPE`。生成命令：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build_gaussdb_baseline.ps1
```

已有数据库不要重复执行完整基线脚本，应使用 Flyway 增量迁移或由维护人员执行经过确认的迁移。

达梦8 基线：`dameng_8_bill_simulator.sql`（UTF-8）和 `内网达梦部署/dameng_8_bill_simulator_gbk.sql`（Windows DIsql 按 GBK 读取脚本时使用），同样来自 V1-V56 的 56 个来源、85 张表。生成命令：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build_dameng_baseline.ps1
```

DM8 转换规则：`BIGINT GENERATED BY DEFAULT AS IDENTITY`→`BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY`，`BYTEA`→`BLOB`，`TEXT`→`CLOB`，`VARCHAR(n)`→`VARCHAR(n CHAR)`，每张表追加 `STORAGE(USING LONG ROW)`，`ALTER COLUMN ... SET DATA TYPE`→`MODIFY`，`ALTER COLUMN ... DROP NOT NULL`→`MODIFY ... NULL`，去掉 `UPDATE ... AS`、`SUBSTRING` 改 `SUBSTR`、4 个以上参数 `CONCAT` 改 `||`、`SEED` 派生表别名加 `AS`，并把 `COMPLETION_MARKER` 的 `file_name_prefix` 放宽为可空、种子值写 `NULL`（DM8 Oracle 兼容模式下空串等于 NULL）。DM8 基线不创建 schema，执行前由 DBA 创建用户/模式并 `SET SCHEMA`。

### 6.3 默认测试主体

| 渠道 | 机构参与者 | 企业统一社会信用代码 |
| --- | --- | --- |
| `100596` | `000023129` 至 `000023133` | `HH1000000111002000` 至 `HH1000000111002004` |
| `100597` | `000023229` 至 `000023233` | `HH1000000111003000` 至 `HH1000000111003004` |
| `100598` | `000023329` | `91310000MA1K00598X` |

共三个渠道、十一套机构/企业/票据账户/结算账户数据。默认机构均使用交易员 `TRADER1`。

## 7. 构建与运行

### 7.1 前置环境

- JDK 1.8。
- Maven 3.x。当前项目没有 Maven Wrapper，内网环境需预装 Maven，并准备可用的依赖仓库或离线 `.m2`。
- Node.js 与 pnpm。`frontend/pnpm-lock.yaml` 是前端依赖锁定文件。
- PostgreSQL 16；GaussDB 兼容部署使用 PostgreSQL 协议兼容模式。

本次实际核验环境：Oracle JDK `1.8.0_451`、Apache Maven `3.9.16`、Node.js `24.22.1`、pnpm `11.25.0`、Windows 11 x64。

### 7.2 测试

```bash
mvn test
```

### 7.3 前端

```bash
cd frontend
pnpm install --frozen-lockfile
pnpm build
```

### 7.4 PostgreSQL JAR

```bash
mvn package
java -jar target/bill-simulator-0.1.0-SNAPSHOT.jar
```

### 7.5 GaussDB JAR

```bash
mvn -Pgaussdb package
```

内网部署使用外部配置文件，不依赖环境变量：

```text
bill-simulator-0.1.0-SNAPSHOT-gaussdb.jar
config/application-gaussdb.yml
start-gaussdb.sh
gaussdb_00_create_schema_tmsdb.sql
gaussdb_bill_simulator_tmsdb.sql
```

```bash
sh start-gaussdb.sh   # 等价于 java -jar ... --spring.profiles.active=gaussdb
```

`config/application-gaussdb.yml` 覆盖连接地址、账号、密码、端口、schema 和下行地址，修改后重启生效，无需重新打包。数据库 schema 只改 `simulator.database.schema`，Hikari 的 `connection-init-sql` 和 Flyway 的 `schemas` 都引用该值。GaussDB 构建使用 `org.opengauss.Driver`（`opengauss-jdbc:5.0.0-og`）和 `jdbc:opengauss://` 连接串；`gaussdb_bill_simulator_tmsdb.sql` 由 `tools/build_gaussdb_baseline.ps1` 从 V1-V56 生成，把 PostgreSQL 的 `GENERATED BY DEFAULT AS IDENTITY` 转为 `BIGSERIAL`，共 85 张表。内网 `tmsdb` 现场包已按数据库 `tmsgaussdev`、账号 `app1` 和三节点读写连接串配置。

三种 JAR 的 JDBC 驱动严格隔离：PostgreSQL 包只含 PostgreSQL JDBC，GaussDB 包只含 openGauss JDBC，DM8 包只含达梦 JDBC。

### 7.6 达梦8（DM8）JAR

```bash
mvn -Pdameng package
```

内网部署使用外部配置，不依赖环境变量：

```text
bill-simulator-0.1.0-SNAPSHOT-dameng.jar
config/application-dameng.yml
start-dameng.sh
dameng_8_bill_simulator.sql          # UTF-8
dameng_8_bill_simulator_gbk.sql      # Windows DIsql 用 GBK
dameng_8_verify.sql
```

Linux 内网直接使用 `内网达梦部署-linux.tar.gz`：解压后顶层目录 `bill-simulator-dameng`，只含 UTF-8/LF 基线和已带 0755 权限的 `start-dameng.sh`。

```bash
sh start-dameng.sh   # 等价于 java -jar ... --spring.profiles.active=dameng
```

DM8 使用 `simulator.database.schema` 单点配置模式，Hikari 通过 `SET SCHEMA` 切换；独立发号连接由 `SequenceAllocator` 在每次建连后执行 `SET SCHEMA`。DM8 默认关闭 Flyway，使用手工基线；Windows DIsql 必须执行 GBK 副本，否则中文脚本会报 `-2007`。DM8 会把空串和零长度 BLOB 转成 `NULL`，基线中 `file_name_prefix` 和 `sim_file_artifact.content` 已放宽为可空，应用对 `null` 做空值兼容。联调样例支持 `billType`、`amount`、`nonTransferable`、`packageNo`、`rangeEnd`，用于商票、零票、不可转让和背书拆包场景。驱动默认使用 Maven Central 的 `com.dameng:DmJdbcDriver8:8.1.5.45`，现场应优先替换为安装目录 `drivers/jdbc/DmJdbcDriver8.jar` 并按服务端版本重新打包。完整步骤见 `内网达梦部署/部署说明.md`。

如果现场必须替换 GaussDB 驱动：优先把源码和 `frontend/dist` 带进内网，用 `mvn install:install-file` 安装现场驱动，替换 `pom.xml` 的 `gaussdb` profile 依赖后 `mvn -o -Pgaussdb clean package -DskipTests`；没有 Maven 条件时，可解包预构建 JAR，删除 `BOOT-INF/lib/opengauss-jdbc-5.0.0-og.jar`，把现场驱动放入 `BOOT-INF/lib/` 后重新打包。两种方式都只能保留一个 JDBC 驱动，并按驱动文档修改 `spring.datasource.driver-class-name` 和 URL。详见 `内网gaussdb部署/部署说明.md` 的“替换现场 GaussDB 驱动”。

## 8. 关键配置

GaussDB 部署配置统一写在部署目录的 `config/application-gaussdb.yml`，不需要环境变量。达梦8 部署配置统一写在 `config/application-dameng.yml`，同样不需要环境变量。Spring Boot 加载顺序为“JAR 内配置 < 外部 `config/`”，本文件只需写要覆盖的项。

| 配置项（YAML） | 默认值或用途 |
| --- | --- |
| `server.port` | `8080` |
| `spring.datasource.url` | GaussDB/PostgreSQL 连接地址；DM8 由 `simulator.database.host/port` 自动拼装，通常不用改 |
| `spring.datasource.username` | 数据库账号；DM8 引用 `simulator.database.username` |
| `spring.datasource.password` | 数据库密码；DM8 引用 `simulator.database.password`，部署时必须修改 |
| `spring.datasource.driver-class-name` | openGauss JDBC 使用 `org.opengauss.Driver`；DM8 使用 `dm.jdbc.driver.DmDriver` |
| `spring.datasource.hikari.connection-init-sql` | GaussDB 设置 `search_path`；DM8 设置 `SET SCHEMA` |
| `simulator.database.vendor` | `postgresql` / `gaussdb` / `dameng` |
| `simulator.database.host` | DM8 数据库地址，默认 `127.0.0.1`，可用 `DB_HOST` 覆盖 |
| `simulator.database.port` | DM8 数据库端口，默认 `5236`，可用 `DB_PORT` 覆盖 |
| `simulator.database.username` | DM8 数据库账号，可用 `DB_USERNAME` 覆盖 |
| `simulator.database.password` | DM8 数据库密码，可用 `DB_PASSWORD` 覆盖 |
| `simulator.database.schema` | 数据库 schema 唯一修改点；连接、Flyway 和诊断共用 |
| `mybatis.configuration.jdbc-type-for-null` | DM8 profile 覆盖为 `VARCHAR` |
| `spring.flyway.schemas` | 引用 `simulator.database.schema`；Flyway 关闭时不影响运行 |
| `spring.datasource.hikari.maximum-pool-size` / `minimum-idle` | 默认 `20` / `5` |
| `spring.flyway.enabled` | 默认 `false`，手工初始化后保持关闭 |
| `simulator.downlink-endpoint-url` | 外部票据系统唯一下行接收地址 |
| `simulator.inbound-validation.validate-message-length` | 默认 `false` |
| `simulator.inbound-validation.validate-reported-enterprise` | 默认 `true` |
| `simulator.default-response-auto-accept` | 默认 `true` |
| `simulator.day-end.enabled` | 默认 `false` |
| `simulator.day-end.cron` | 默认 `0 58 23 * * *`（每天 23:58） |
| `simulator.day-end.zone` | 默认 `Asia/Shanghai` |
| `simulator.maturity-prompt.enabled` | 默认 `true`，每天自动扫描到期票据 |
| `simulator.maturity-prompt.cron` | 默认 `0 0 10 * * *` |
| `simulator.maturity-prompt.zone` | 默认 `Asia/Shanghai` |
| `simulator.maturity-prompt.accept-risk-bills` | 默认 `false`，风险票据自动应答为拒绝 |
| `simulator.require-login` | 默认 `false`；开启后未登录渠道的业务报文返回 `NOT_LOGGED_IN` |
| `simulator.environment-name` | 默认 `DEV`，可配置任意环境名称，仅用于页面徽标 |
| `business.window.daytime` / `business.window.cutoff` | 运行参数默认 `08:00-17:30` / `17:00`，存 `sim_runtime_parameter`，页面保存即生效 |

配置优先级：命令行参数 > 外部 `config/application-gaussdb.yml` 或 `config/application-dameng.yml` > JAR 内对应 profile 配置 > JAR 内 `application.yml`。环境变量（如 `DB_HOST`、`DB_PORT`、`DB_USERNAME`、`DB_PASSWORD`、`DB_SCHEMA`、`SPRING_DATASOURCE_URL`）仅作为临时覆盖手段，常规内网部署不需要。配置事实来源为 `src/main/resources/application*.yml`、仓库根目录 `config/`、`sim_runtime_parameter` 表和 `runtime-keys/`；参数配置页和调度器开关不写 properties 文件，`runtime-parameters.properties` / `runtime-automation.properties` 是历史遗留文件，不是运行事实来源。不要根据文档猜测未定义配置项。

自定义数据库 schema 时，除修改 `simulator.database.schema` 外，还要注意 `postgresql_16_bill_simulator.sql` 是带 `CREATE SCHEMA bill_simulator` 的生成基线；必须先替换其中的 `bill_simulator`，或改用 Flyway 的 `spring.flyway.schemas`。独立发号连接已在代码中显式使用同一个 `currentSchema`，不依赖 Hikari 初始化 SQL。

### 8.1 本机数据库连接记录

本机 PostgreSQL 16 和达梦 DM8 的实际账号、口令、JDBC URL、运行目录配置来源及当前库状态，统一记录在 [本地环境与数据库连接配置](<本地环境与数据库连接配置.md>)。要点：

- PostgreSQL：`localhost:5432`，库 `postgres`，schema `bill_simulator`，账号 `postgres`；当前 70 张表、Flyway 历史最高 V33，但表集合与版本不一致（含 V36 表、缺 V37/V38/V41/V44/V49/V51–V55 表），业务日期 `2026-11-19`；不能直接承载 V55 代码，需先核对并补齐 V34–V55 增量迁移。
- 达梦 DM8：`127.0.0.1:5236`，schema `TMSDB`，账号 `TMSDB`，当前 85 张表、业务日期 `2026-11-30 SS00`，是 8080 当前运行库；有效配置在 `项目调试产物/其他/dameng-run/config/application-dameng.yml`。
- 该文件含明文口令，已加入 `.gitignore`；对外交付前必须删除或脱敏，生产环境不得复用。

## 9. 主要入口

- 入站报文：`POST /exchange/inbound`
- 本地下行模拟：`POST /dev/ticket-system/downlink`
- 报文与异常：`/api/messages/**`、`/api/protocol-failures/**`
- 票据：`/api/bills/page`、`/api/bills/{id}`、`/api/bills/{id}/conversation`
- 业务主体：`/api/business-entities/**`、`/api/channel-sessions/**`
- 业务发起：`/api/business-initiation/**`
- 人工待办与场景：`/api/approvals/**`、`/api/scenarios/**`
- 异步下行：`/api/downlinks/**`
- 撤销：`/api/cancellations/**`
- 日终：`/api/day-end/**`
- 到期自动提示付款人工触发：`POST /api/day-end/maturity-prompt/run?businessDate=YYYY-MM-DD`
- 文件与对账：`/api/files/**`、`/api/reconciliations/**`
- 贸易信息：`/api/trade-info/page`、`/api/trade-info/{id}`
- 公共控制：`/api/public-control/**`
- 安全控制：`/api/security/**`
- 付款/追索/交易/贴现：`/api/payments`、`/api/recourses`、`/api/trades/**`、`/api/discounts/**`
- 参数：`/api/config/inbound-validation/**`、`/api/config/automation/**`、`/api/config/trade-validation`
- 系统与成就：`/api/system/**`、`/api/achievements/**`
- 联调样例：`/api/dev/**`

详细接口表见 `README.md` 的“主要接口”章节；HTTP 映射最终以 `src/main/java/com/finance/billsim/web` 为准。

## 10. 交付包与校验值

> 下表为 2026-11-29 按最新源码重新构建并同步 `内网达梦部署/`、`内网gaussdb部署/` 与本机运行目录后计算的精确字节数与 SHA-256 校验值。达梦本机运行包与内网达梦交付包完全一致，两份内网离线包均含最新 `SHA256SUMS` 与 `部署说明.md`。

| 交付物 | 大小 | SHA-256 |
| --- | ---: | --- |
| `内网达梦部署/bill-simulator-0.1.0-SNAPSHOT-dameng.jar`（与本机 `dameng-run` 一致） | 35,275,816 字节 | `c6f620469b55c852952a4e79a03549274515ed20a148f55e2d13a1ccb199541f` |
| `内网gaussdb部署/bill-simulator-0.1.0-SNAPSHOT-gaussdb.jar` | 34,512,541 字节 | `af2bcfd64c0cd16668600a3004eab9605e82db6f1496ce26d9afa3c8804d1526` |
| `postgresql_16_bill_simulator.sql` | 163,568 字节 | `b7e83dd7486faa08cf909e1d42ca6b2d2f443ca7a6e17cb0f69de70563dd4ecd` |
| `dameng_8_bill_simulator.sql`（与 `内网达梦部署/` 同名文件一致） | 168,552 字节 | `29f3e4c63dbcc42428720041b3aa2446c2c35a029bf1b5386724ac149f79762b` |
| `内网达梦部署/dameng_8_bill_simulator_gbk.sql` | 164,241 字节 | `a1ac8254c9e65910699f13ed69fa19991281c3a6fa71902827a10037b0460229` |
| `内网达梦部署/V56__rename_default_financial_institutions.sql` | 9,490 字节 | `6db6356093771f28a2e43b1aac99e9d80f292a1eb34d2b06384fd9422d11907a` |
| `内网达梦部署/V56__rename_default_financial_institutions_gbk.sql` | 8,539 字节 | `4858e64a0c7faad98549164747a56cdb20664849b748a6d0f4622b40c7fc751b` |
| `内网gaussdb部署/gaussdb_bill_simulator_tmsdb.sql` | 161,958 字节 | `97b3604540924b2c730b07612470c4940f121044883d63c9b16eb6f3d09ec169` |
| `config/application-gaussdb.yml` | 3,264 字节 | `83c76f611279e0d84f03e1c2eaf6bbbc3ff213dcefb8a7cfb545eb929f20c55f` |
| `config/application-dameng.yml` | 2,794 字节 | `ef08b3fefef76556056f2027b0af7e9f79a32c5ae7e06259ca732d13ff8d3b61` |
| `start-gaussdb.sh` | 1,237 字节 | `268932ff5275ea39785c098ac970040d5b01e6458b78dd793c5b5e54751ac65d` |
| `start-dameng.sh` | 1,239 字节 | `f00a9a53519a36d37bae7de9d7c000cca7002cbe669096e29d9d5452b7274339` |
| `内网达梦部署/config/application-dameng.yml` | 2,835 字节 | `aec9489abb47b7cc53a2e64d65024efab735099e422ca1ae20b0deb99b802ad7` |
| `内网达梦部署/dameng_8_verify.sql` | 6,014 字节 | `46cd312dc5e783a62ac273cf8a126929ef7a2573aa9222201b179a522455f294` |
| `内网达梦部署/部署说明.md` | 5,876 字节 | `8ad57da54c4547cabd845c381fe2a6b711638c7a7ebda40d848d9c3a06430226` |
| `内网gaussdb部署/config/application-gaussdb.yml` | 3,721 字节 | `dfc6157576cb7bd63327cd37e3d78b4917724814c19b2de0523ccc8ca687a05a` |
| `内网gaussdb部署/gaussdb_00_create_schema_tmsdb.sql` | 1,012 字节 | `fc5603cbc088aa860334ae92a67d1326824a5bb668bc1346ae1a042ee01f4010` |
| `内网gaussdb部署/部署说明.md` | 10,370 字节 | `6d228d68073267f8a82426a4c5ff81218ee7afc77ce13b5e1f5712168a8769a5` |

2026-11-27 前端界面体检第一批：列表交互与顶栏结构优化。未选中记录时收起右侧详情栏（报文查询、票据查询、异常处理、异步下行），票据查询 1680px 横向溢出从约 1016px 降到 650px、报文查询从 613px 降到 168px、异步下行降到 0；四右侧详情栏标题右侧新增与抽屉同款的“关闭”按钮（`.panel-close`），点击后清空选中并收起，异常页关闭后抑制默认自动选中，两秒刷新不会再打开；面板收起时筛选条与表格之间显示 `DetailHint` 引导（“点击表格任意一行，右侧会展开……”，≤1180px 自动改为“下方”并旋转箭头），选中后隐藏、关闭后重现；顶栏新增“密度 · 舒适/紧凑”切换（`localStorage` `ui-density`、`body[data-density]`，紧凑行高约 60px → 48px，`≤1450px` 隐藏说明文字）；删除报文查询和票据查询面板标题里重复的自动刷新开关与刷新按钮，只保留顶栏一套，面板标题去重为“票据列表”/“贸易信息记录”；日终业务日期导航和“执行日终”从全局顶栏移到页面内 `.day-end-page-toolbar`，1366×768 顶栏高度 179px → 98px；右下角系统监控静止时收成 16px 圆点并给内容区留 64px 底部安全区，不再遮挡表格行和日终检查点搜索框；弱化文字改为 4.5:1 以上的 `#5f7285`/`#66788a`，最小字号 10px→11px、9px→10px，侧栏切换页面时当前项自动滚入可视区。列表表格不做首列冻结，横向滚动时整行与表头一起移动。改动 `AppLayout.jsx`、`SystemMonitor.jsx`、`App.jsx`、`MessagesPage.jsx`、`BillsPage.jsx`、`ExceptionsPage.jsx`、`DownlinksPage.jsx`、`TradeInfoPage.jsx`、`DayEndPage.jsx` 和 `styles.css`；更新 `设计文档/14`（§6.2、§6.2.1、§8.1、§8.1.1）与 `设计文档/16`。纯前端改动，无数据库迁移、无接口变化；Vite 构建 `index-DKN33bc-.js` / `index-DrjIToGH.css`，DM8 JAR 35,067,117 字节（`A305229712DCEB2E08508D04F324B28173EA3DEC0EAA2364E4F3709F18659CBD`），本机 8080 重启后 15 个页面逐页核验无控制台报错、无页面级横向溢出，密度切换刷新后仍生效，四个详情栏关闭/刷新后保持收起，引导提示按选中状态显示/隐藏。

2026-11-26 贸易信息登记完整实现：CIM.031.001 从汇总行升级为明细登记，V53 新增 `sim_trade_info_contract`、`sim_trade_info_invoice`、`sim_trade_info_other_voucher`、`sim_trade_info_attachment` 并扩展 `sim_trade_info`。OT01 新增、OT02 修改、OT03 删除、OT04 补充支持明细级操作；校验 1–200 条跟单信息、合同/发票/其他凭证编号唯一性、其他凭证附件、出票/背书买卖双方和子票区间一致、供应链 `IsVeriFic` 与提示收票后不得删除全部出票贸易信息。新增 CIM.032.001/CIM.033.001 查询应答（含发票 `UsedTimes`）、`/api/trade-info/page|{id}`、`#trade-info` 页面和搜索入口；供应链提示收票校验移到 CIM.004 应答环节。新增 6 个贸易信息集成测试，全量后端测试 `357/357`（66 个套件）；Vite 构建 93 个模块（`index-9m31l3DK.js` / `index-BviwlcNy.css`）；DM8 JAR 35,003,734 字节（`c556ea9f…20fd4`），GaussDB JAR 34,240,459 字节（`12a2dbbe…18f5a`）；V1-V53 基线 84 张表，PostgreSQL、DM8 UTF-8/GBK、GaussDB `tmsdb` 基线均已重新生成，两个内网包的 JAR、SQL、`SHA256SUMS` 和部署说明已同步。本机 8080 增量执行 V53 后用新 DM8 JAR 重启，实际发送 CIM.031（合同/发票/其他凭证/附件）验证列表和详情，发送 CIM.032 验证 CIM.033 应答原始 XML，Chrome headless 截图通过。

2026-11-26 默认应答策略卡片底部改为按开关显示实际自动应答报文：原“已手动配置 / 使用全局默认”对测试没有实际意义，现直接提示开关当前会发出的报文。提示收票为“自动回复签收 `CIM.004.002` / 自动回复拒签 `CIM.004.002`”；提示承兑、票据保证、质押、质押解除、背书、贴现、回购式贴现赎回、提示付款和追索同意清偿同为 `CIM.004.002`；转贴现对话报价 `CES.011.002`、点击成交 `CES.030.002`、匿名点击撮合 `CES.034.002`；点击成交拒绝和匿名点击不撮合只关闭待办，提示“不生成应答报文”。映射集中在 `frontend/src/constants/labels.js` 的 `DEFAULT_RESPONSE_REPLY_HINTS`，未登记类型回退 `CIM.004.002`；后端 `explicitlyConfigured` 仍返回，只作为提示的 `title` 悬停文案。总开关关闭时追加“总开关关闭，暂不生效”。改动 `ResponsePoliciesPage.jsx`、`labels.js`、`styles.css`；Vite 构建 92 个模块（`index-CA5tN8rN.js` / `index-VVC94A7l.css`），重建 DM8 JAR 34,943,276 字节（`9c61c31f…d843c`）和 GaussDB JAR 34,180,001 字节（`95802036…ac41cd`），`内网达梦部署/` 与 `内网gaussdb部署/` 的 JAR、`SHA256SUMS` 和部署说明均已同步，SQL 基线不变；本机 8080 重启后 Chrome headless 截图与 DOM 校验通过（13 张卡片提示、拒绝红色态、总开关关闭态、`title` 悬停文案），验证后已恢复 COLLECTION 策略与全局总开关原值。PostgreSQL 开发包本轮未重建。

2026-11-26 运行环境徽标支持项目自定义名称与自动配色：`simulator.environment-name` 原本已支持任意字符串，但前端只区分 `DEV` 和非 `DEV`（非 `DEV` 统一暖色），无法区分“中开财司DEV”“TMS3.0 ST”等项目和环境的组合。新增 `frontend/src/utils/environmentBadge.js`：`DEV/ST/UAT/REPRD/PRD/PROD/SIT` 使用固定色相，其他自定义名称用 FNV-1a 名称哈希稳定分配 HSL 色相，同名同色、不同名通常不同色；`AppLayout` 以 CSS 变量设置徽标背景、边框和文字颜色，`title` 保留完整名称，`.sidebar-brand` 改为可换行 flex 并给文本容器 `min-width:0`，长名称在侧边栏内换行/省略。`SystemEnvironmentControllerTest` 增加自定义名称原样返回断言；全量后端测试 `351/351`（66 个套件），Vite 构建 92 个模块（`index-BAQUITvs.js` / `index-CPlu6YfW.css`）。GaussDB 配置预置 `中开财司DEV`、DM8 配置预置 `TMS3.0 ST`；GaussDB JAR 34,179,610 字节（`472b332d…ebf3474`），DM8 JAR 34,942,885 字节（`3120069e…396eda2`），两个内网目录的 `SHA256SUMS`、部署说明已同步。本机 8080 用新 DM8 JAR 和 `TMS3.0 ST` 配置重启，首页引用新资源，`/api/system/environment` 返回 `TMS3.0 ST`，Chrome headless 截图确认徽标换行、颜色和完整名称提示正常。

2026-11-24 修复日终执行时序第二行换行：`DayEndPipeline.jsx` 原先用固定 6 列栅格承载 7 个日终任务，第 7 个“切日”总被挤到第二行。现改为按任务数量计算站点列数（`--station-count`，阶段色带共用同一列数，线路端点按半列宽对齐首尾站点圆心），1600/1366/1280/1180/1100/1024/960 宽度实测 7 个站点均为单行、无横向滚动；900px 以下仍保持原三列换行布局。本轮仅前端改动，Vite 构建产物为 `index-yIt8lEaW.js` / `index-DNTDGsbD.css`，重建 DM8 JAR 并在 8080 重启验证。

2026-11-25 用当前源码重新生成 DM8 交付物：`mvn -Pdameng clean package -DskipTests` 产出 JAR 34,929,835 字节、SHA-256 `f98d6320c6657acf9f6ee61e505ac8a1430b9184e539e25f17c1e886eb71685f`（内嵌 `index-yIt8lEaW.js` / `index-DNTDGsbD.css`）；`tools/build_dameng_baseline.ps1` 由 V1-V52 重新生成 80 张表全量基线（UTF-8 与 GBK 内容哈希不变）。`内网达梦部署/` 已替换为新 JAR 和两份全量 SQL，`SHA256SUMS` 与 `部署说明.md` 同步更新。PostgreSQL/GaussDB JAR 本轮未重建。该版本随后被下一条票据标记可见性优化取代，当前交付包以最新一条为准。

2026-11-25 票据查询页标记可见性优化（方案 A）：`BillsPage` 列表“限制标记”列在冻结/止付/逾期/风险状态之前显示票面登记标记——`transferabilityMark=EM01` 显示“不可转让”、`splitFlag=0` 显示“不可拆分”，使用琥珀色 `.bill-flag.is-mark` 徽标并在 `title` 标注 `BnedMtmrk`/`CdSplit` 口径；右侧票据摘要补“可否转让”“分包标识”。未收票的 EM01 票据不再依赖流通状态是否已经切换，`EM00`/`splitFlag=1` 不占位。仅前端改动（`BillsPage.jsx`、`styles.css`），Vite 构建 89 个模块（`index-DU8l84r6.js` / `index-By_T7D65.css`），重建 DM8 JAR 34,930,104 字节、SHA-256 `bd92b6c093281d267db6138d36e47d475b92b99665b58ea21a6d13e79485bef1`；`内网达梦部署/` 再次刷新 JAR、`SHA256SUMS` 与部署说明，SQL 基线不变。本轮验证含真实 EM01 票据（id=11）与拦截响应模拟的“不可拆分”徽标，后端接口、迁移和测试基线不变。
2026-11-25 报文发起时间窗口参数化：新增 `BusinessWindowPolicy`，把日间处理窗口（`business.window.daytime`，默认 `08:00-17:30`）和结算截止时点（`business.window.cutoff`，默认 `17:00`）持久化到 `sim_runtime_parameter`；参数配置页新增两张卡片（日间开始/结束两个 `type="time"` 输入，结算截止一个时间输入），保存后立即生效、重启后保持。`BusinessWindowService` 改为读取策略，`MESSAGE_OUTSIDE_DAYTIME_WINDOW` 和 `MESSAGE_AFTER_SETTLEMENT_CUTOFF` 都带出实际时段和当前时间，例如“NES.001.001 只能在票交所日间处理阶段 08:00-17:30 发起，当前 22:35”。补充 `BusinessWindowPolicyTest`、`BusinessWindowServiceTest`、`BusinessWindowConfigIntegrationTest`，测试属性把日间窗口放宽到 00:00-23:59、截止时点放宽到 23:59，修复夜间执行 `mvn test` 时 NES 用例被真实时钟拦截的问题；全量后端测试 `342/342`（64 个套件）。前端构建 89 个模块（`index-DIT86BDm.js` / `index-BAhD5h-a.css`），重建 DM8 JAR 34,935,117 字节、SHA-256 `7e958ad26021f8cbc7723620e4ef048ea88b060b6f7bae75f2dbe730c63a938f`，已刷新 `内网达梦部署/` 的 JAR、`SHA256SUMS` 和部署说明（SQL 基线不变）。CDP 实测：参数页三个时间输入回显 08:00/17:30/17:00，改为 23:59 后出票样例 `COMPLETED`，恢复 17:30 后出票被拒且提示带出时段，非法区间返回 422 `BUSINESS_WINDOW_INVALID`。

2026-11-25 业务主体新增“票据账户”分页 tab：在“结算账户”左侧增加独立标签，`/api/business-entities/page` 新增 `ticketPage/ticketSize` 分页和 `ticketChannelCode/ticketNo/ticketEnterpriseName` 筛选，`BusinessSubjectMapper` 新增 `countTicketAccounts`/`findTicketAccountPage`（联表企业主数据带出企业名称和统一社会信用代码），响应返回 `ticketAccounts`、`ticketAccountsTotal/Page/Size`；前端提供渠道、票据账户、所属企业三个筛选、独立分页和六列展示，点击记录回到企业信息报备并打开该企业详情。补充业务主体集成测试用例，全量后端测试 `343/343`（64 个套件）；前端构建 89 个模块（`index-D4j5RG4r.js` / `index-BAhD5h-a.css`），重建 DM8 JAR 34,936,268 字节、SHA-256 `e8093263caba58622c8b7fe81bbd12a1518ce44a73566347f90085cb052c2d45`，`内网达梦部署/` 已刷新 JAR、`SHA256SUMS` 和部署说明（SQL 基线不变）。CDP 实测五标签顺序、28 个账户两页翻页（1-20/21-28）、A-DISCOUNT 筛选 1 条、点击行回到企业详情。

2026-11-25 票据账户跳转定位优化：点击票据账户行后**保留当前企业筛选**，携带 `focusEnterpriseId` 调用企业分页接口定位目标企业所在页（接口新增 `focusEnterpriseFound`/`focusEnterprisePage`，Mapper 新增 `countEnterprisePageById`/`countEnterprisePageBefore`），自动翻到该页；只有当前筛选条件确实不包含该企业时才清空筛选后重新定位。目标行渲染完成后用 `scrollIntoView({block:"center",behavior:"smooth"})` 滚入可视区，并加 4 秒琥珀色 `is-focused` 高亮；企业行增加 `data-enterprise-id` 锚点，高亮计时只启动一次，不再被 2 秒自动刷新续期。前端改动 `SubjectsPage.jsx`/`styles.css`，后端新增定位查询与集成测试；全量后端测试 `344/344`（64 个套件）。Vite 构建 89 个模块（`index-D_TgV_K_.js` / `index-RDsosFJ8.css`），重建 DM8 JAR 34,937,217 字节、SHA-256 `6541afb26b95128a336cbe1f07f28ecec072fa083b3df95cb7966e8d598df7c1`，`内网达梦部署/` 同步。CDP 实测：默认筛选跳转后筛选框保持为空、目标行滚入可视区且 5 秒后高亮取消；设置排斥目标企业的企业名称筛选后跳转，筛选被清空、`B-CORP` 行正确高亮，详情标题“机构B客户有限公司”。

2026-11-25 结算账户渠道列与跨列表跳转规范：结算账户列表在账号前增加渠道列，列顺序为渠道、账号、账号名称、开户行、账户类型、状态、有效期；详情“查看所属企业”改为复用票据账户的 8.6.1 跳转定位行为。设计文档新增 §8.6.1“跨列表跳转定位规范”，AGENTS.md 增加同等约束：保留目标列表筛选、后端 `focus<Entity>Id` 定位页码、仅必要时清空筛选、`scrollIntoView` 居中滚动、4 秒高亮不随自动刷新续期、行级 `data-*` 锚点、同步打开详情。前端构建 89 个模块（`index-Dzcorf8i.js` / `index-RDsosFJ8.css`），重建 DM8 JAR 34,937,221 字节、SHA-256 `7ed2a7ac3180252007458d1cf999f87909cb12fc2bd3f313428b255455ea8321`，`内网达梦部署/` 同步；CDP 实测结算表格七列、详情“查看所属企业”跳转后筛选保持为空、目标企业行滚入可视区并在 5 秒后取消高亮。

2026-11-26 票据包号跳转返回来源页并高亮来源行：`openBill` 跳转前记录来源页 id/名称、来源 hash、窗口滚动位置、来源列表 `data-scroll-key` 容器的横纵滚动位置和 `BillPackageLink` 所在行的 `data-row-key`；票据查询页显示深蓝渐变的吸顶返回条，整条返回条可点击，右侧白色“返回来源页”胶囊强化按钮感，点击返回调用 `returnFromBill` 切回来源 hash，来源筛选、页码和选中记录沿用 `App` 状态，窗口与列表滚动由 `frontend/src/utils/billReturn.js` 在来源页渲染后还原（最多三次、约 240ms），返回后给来源行加 `is-returned` 约 4 秒（蓝色内描边和背景脉冲），高亮由 `billReturnHighlight` 状态控制，两秒自动刷新不刷掉且计时不续期。浏览器后退或侧栏回到来源页同样恢复滚动并高亮；从票据查询切到其他页面后清除来源上下文，手工再进票据查询不残留返回条或高亮。新增 `utils/billReturn.js`，修改 `App.jsx`、`BillPackageLink.jsx`、`BillsPage.jsx`、`MessagesPage.jsx`、`ExceptionsPage.jsx`、`DownlinksPage.jsx`、`CancellationsPage.jsx`（`data-scroll-key`/`data-row-key`）和 `styles.css`。全量后端测试保持 `351/351`（66 个套件）；Vite 构建 91 个模块（`index-pOwwi9CA.js` / `index-Dl_f-s4L.css`），DM8 JAR 34,942,345 字节、SHA-256 `9b820d8c031088df358ef293e41b8bc66fa73ee3d73ab06ad28a12d7c7af1b59`，`内网达梦部署/` 已同步。CDP 实测报文查询筛选 + 第 2 页 + 列表滚动 240px + 窗口滚动 52px + 选中报文，跳转后目标票据 id=123 高亮选中、返回条固定顶部；返回后全部状态一致，点击包号的来源行 `is-returned` 且仅一行高亮，2 秒自动刷新后仍保持、4 秒后清除；带 `#messages?packageNo=…` 查询参数的来源页返回后仍保持第 2 页；异步下行经浏览器后退恢复第 2/16 页、列表滚动 220px、窗口滚动 80px 并高亮来源任务行；撤销业务和异常处理返回同样高亮来源行（异常处理用临时 XSD 失败记录验证后删除，异常总数恢复 53）。

2026-11-25 票据包号跨列表跳转票据查询：报文查询、异常处理、异步下行和撤销业务列表的票据包号列改为共享 `BillPackageLink`，保持 `.bill-package-cell` 深蓝高亮，按钮不继承 `.mono` 的 12px 辅助字号，改为继承票据号单元格的 `--table-number-font-size`（默认 15px）和 Consolas 等宽字体，与票据查询包号列一致；点击按包号和当前行子票区间切到 `#bills`。`GET /api/bills/page` 新增 `focusPackageNo`/`focusSubrangeStart`/`focusSubrangeEnd`，后端优先精确匹配包号和子票区间，未命中退化为按包号取最近一张，再用列表筛选和 `created_at DESC, id DESC` 换算 `focusBillPage` 并返回 `focusBillId`/`focusBillFound`；当前筛选排除目标时前端只清空一次筛选后重试。票据行新增 `data-bill-id` 锚点，目标页渲染后滚动居中、4 秒 `is-focused` 高亮并同步打开交易链路，计时不被两秒自动刷新续期。新增 `BillAdminControllerTest`（4 个用例）和 `BillFocusQueryIntegrationTest`（3 个用例），全量后端测试 `351/351`（66 个套件）；Vite 构建 90 个模块（`index-BljKZtvH.js` / `index-DQi2XMCs.css`），DM8 JAR 34,939,310 字节、SHA-256 `625d66aa68a5753370ccb3ca583faf0da6c76a8f9780b25c0d1a10aea144f4a8`，`内网达梦部署/` 的 JAR、`SHA256SUMS` 和部署说明已同步（SQL 基线不变）。CDP 实测：报文查询包号链接与票据查询包号列均为 15px/Consolas/600；报文查询和异步下行点击同一包号定位到票据 id=127，撤销业务跨页定位到第 4 页 id=56，目标行 `selected is-focused` 且右侧交易链路包号一致，约 4 秒后高亮取消但保持选中；先设置排斥目标包的筛选再跳转时筛选被清空并成功定位。

2026-11-25 异常处理方向列复用报文查询展示逻辑：`/api/protocol-failures/page` 从 191 字节定长 `raw_header` 的第 7–12、13–18 位解析发送方/接收方 6 位渠道、第 105 位解析传输头方向，关联 `sim_business_channel` 带出渠道名称，返回 `headerDirection`、`senderChannelCode`、`receiverChannelCode`、`senderDisplayName`、`receiverDisplayName` 等只读字段；`ProtocolFailureRecord` 增加同名字段，`SimulationMapper.xml` 的 `protocolFailureMap` 和分页查询同步映射。异常列表方向列改用 `DirectionCell`，U 显示“发送渠道 → 票交所”、D 显示“票交所 → 接收渠道”两行，右侧详情方向同步；无可解析报文头时回退 `directionLabel`。`ProtocolFailureReprocessIntegrationTest` 增加发送方渠道、传输头方向和渠道名称断言；全量后端测试保持 `351/351`（66 个套件）；Vite 构建 90 个模块（`index-wRSfJYVT.js` / `index-DQi2XMCs.css`），DM8 JAR 34,940,698 字节、SHA-256 `4267648c255d552a575b0dbecc67c0f3721a2bd3100a86ce758c6312f1a795b2`，`内网达梦部署/` 的 JAR、`SHA256SUMS` 和部署说明已同步（SQL 基线不变）。CDP 实测首行显示“100597 → 票交所 / 虚拟业务办理渠道100597”，详情方向一致。

2026-11-24 完成达梦实机 MEM/CCM 回归修复：CCM013 渠道 CC02 被拒时返回 `REJECTED` 并清空证书状态/序列号/指纹，不再沿用历史 `REVOKED` 行；新增 CCM013 仅接受 `U` 方向的 `MESSAGE_DIRECTION_INVALID` 门禁；CCM013 上行结果面板按 CC00/CC02 显示绑定/撤销，拒绝时隐藏证书元数据。公共控制弹窗默认目标改为内部渠道 100596；MEM001 的 `SettleConfirm` 统一为“财务公司 ECDS 线上清算权限”且仅 `CLE002` 预填，路由说明改为外部渠道“先同步本机主数据再登记下行任务”；MEM004 明确 CC02 不恢复机构 `ST03`。达梦部署说明补齐 V49（原文档从 V49 升级却只列 V50–V52），`dameng_8_verify.sql` 增加 V49–V52 表存在性检查。全量后端测试 `332/332`（61 个套件），三种 JAR 重新构建，DM8 JAR 已在 8080 实机验证。

核验日期为 2026-11-16。本次新增达梦8（DM8）兼容交付：`-Pdameng` JAR、`dameng` Spring profile、DM8 全量基线（UTF-8 + Windows DIsql 用 GBK）、`内网达梦部署/` 离线包和 8.1.5.60 实例验证；同时把 `SELECT EXISTS` 改为 `COUNT(*)`、`LIMIT` 改为标准分页写法，并让 `SequenceAllocator` 在 DM8 上按连接执行 `SET SCHEMA`。三种 JAR 均重新构建，后端全量测试 `183/183`（38 个测试套件），前端 Vite 构建通过。

2026-11-14 为 GaussDB 兼容性重新构建了两个 JAR：`SequenceMapper.ensureSequence` 由 `MERGE ... USING (VALUES ...) AS source(...)` 改为标准 `INSERT ... SELECT ... WHERE NOT EXISTS`，规避 GaussDB/openGauss 对 MERGE 源别名列列表的语法差异；语义不变（记录不存在时插入 `0`，已存在时跳过）。两个 JAR 均包含更新后的 Mapper，后端全量测试仍为 `153/153`。表中基线脚本大小与哈希按现有 `postgresql_16_bill_simulator.sql`（2026-11-14 01:06 生成）更新。

2026-11-14 新增自动应答总开关与人工应答待办：总开关默认开启，关闭后提示承兑、提示收票、背书、保证、质押、贴现、提示付款等需要对方签收的业务进入 `ACCEPTANCE_PENDING`；默认应答区域显示“暂不生效”提示并弱化策略卡片；人工待办以表格展示报文号、业务类型、票据包号、子票区间、金额和状态，只提供同意、拒绝。票据系统在待签收期间发送 `CIM.002.002` 即可撤销申请。新增 `GET/POST /api/response-policies/global`，集成测试覆盖“关闭自动应答 → 提示收票待办 → CIM.002 撤销 → 票据恢复”。后端全量测试 `158/158`（34 个测试套件），两个 JAR 和前端静态资源重新构建，哈希见上表。

2026-11-14 修复报文名称与票据业务索引：`MESSAGE_LABELS` 补齐 `NES.014.001`（撤票申请）和 `NES.015.001`（不得转让撤销）；`MessageRecorder.recordInbound` 增加从原申请继承票据包号和子票区间，`CIM.002.002`、`CIM.004.002` 等应答上行报文不再丢失票据索引。存量数据修复 SQL 按 `original_message_id` 回填空索引（本机修复 2 条），只更新空字段、不覆盖已有值。新增集成断言覆盖手工签收 CIM.004 和撤销 CIM.002 的索引继承；后端测试保持 `158/158`，两个 JAR 已重建。

2026-11-14 报文列表增加 `CIM.018.001`/`CIM.019.001` 细分类型：列表 SQL 从 `sim_message_payload.raw_xml` 的 `<NtType>`/`<Rsn>` 提取 `NTxx`/`ARxx` 写入 `businessSubtype`，前端在报文号后显示，样式与 `CIM.001.002` 成功/失败一致；历史报文无需回填。新增 CIM019 的 `AR09` 断言，并用临时 CIM018 `NT01` 数据验证后清理；后端测试保持 `158/158`，两个 JAR 已重建，哈希见上表。

2026-11-14 业务流程展示补充 `NES.004` 保证申请、`NES.009` 质押申请、`NES.010` 质押解除、`NES.014` 撤票申请、`NES.015` 不得转让撤销 5 条流程，目录按报文号升序排列为 12 条已收录流程 + 5 条规划中流程；`NES.004` 进一步改为四方布局并增加“条件报文 · 承兑保证”步骤。仅修改前端常量和文档，不改变后端接口和状态机。前端构建通过，后端测试保持 `158/158`，两个 JAR 已重建，哈希见上表。

2026-11-14 承兑保证 `AR05` 通知：`NES.004.001` 允许被保证人为票据承兑人，要求票据处于已承兑/待收票；保证签收成功后自动和人工/外部 CIM004 两条路径均通过 `GuaranteeAcceptanceNotifier` 向出票人生成 `CIM.019.001`（AR05 增加保证人），复用统一通知服务和幂等键。新增 `POST /api/dev/acceptance-guarantee-sample` 和 `notifiesDrawerAfterAcceptanceGuaranteeAccepted` 集成测试；`NES.004` 流程图改为四方布局并增加条件通知步骤。全量后端测试 `159/159`，两个 JAR 已重建，哈希见上表。

2026-11-14 修正 `NES.015.001` 不得转让撤销：由直接撤销改为受理确认、向设置 EM01 的背书人转发、票据详情、背书人 `CIM.004.002` 应答、应答确认和最终结果的 7 条报文审批链；补齐进入流通、标记设立方、申请日期、持票人不变、申请人一致、冻结止付六条规则，同意后 EM01 恢复 EM00。新增 `findLatestMarkedEndorsement` 和流程测试断言；业务流程展示 `NES.015` 改为三方 7 条报文。全量后端测试 `159/159`，两个 JAR 已重建，哈希见上表。

2026-11-14 修正 `NES.014.001` 撤票回执与通知对象：`CIM.001.002` 返回出票人；出票已登记撤票不通知出票人、承兑人，只有存在生效保证时通知所有保证人；提示承兑已签收撤票通知承兑人并通知所有保证人，理由统一为 AR02。新增 `findActiveGuaranteesByPackage`，业务流程展示 `NES.014` 改为四方布局和条件通知。全量后端测试 `159/159`，两个 JAR 已重建，哈希见上表。

2026-11-14 `NES.015.001` 接入外部等待：默认虚拟主体自动应答；其他外部渠道返回 `APPLICATION_ACCEPTED`，业务案例进入 `ACCEPTANCE_PENDING`，撤票记录 APPLIED，EM01 保持不变，必须等待真实 `CIM.004.002` 回调后才恢复 EM00。`Cim004ResponseService` 新增 `TRANSFERABILITY_REVOKE` 回写分支。全量后端测试 `159/159`，两个 JAR 已重建，哈希见上表。

2026-11-14 新增提示付款日终自动拒付：日终任务 `PROMPT_PAYMENT_AUTO_REJECT` 处理申请日日终未应答的提前、到期、期后及手动、自动提示付款，拒付付款记录、恢复票据并发送 `CIM.018.001/NT05` 给持票人和承兑人。新增集成测试 `rejectsUnansweredPromptPaymentAtDayEnd`；全量后端测试 `160/160`，两个 JAR 已重建，哈希见上表。

2026-11-14 固定中国时区：`BillSimulatorApplication` 启动时设置 `Asia/Shanghai`，Jackson 同步配置；`start-gaussdb.sh` 移除 `-Duser.timezone` 参数。实测无参数启动 `user.timezone=Asia/Shanghai`；全量后端测试 `160/160`，两个 JAR 已重建，哈希见上表。

2026-11-14 日终默认时间由 18:30 调整为 23:58（`0 58 23 * * *`，`Asia/Shanghai`），`DayEndScheduler` 缺省值、`application.yml` 和 GaussDB 配置示例同步修改；日终开关仍默认关闭。全量后端测试 `160/160`，两个 JAR 已重建，哈希见上表。

2026-11-14 异步下行任务列表在“报文”列前新增“报文号”列，直接展示 `CIM.xxx`/`NES.xxx`；目标机构列在代码下增加中文名称小字（取自 `sim_branch_participant`，未登记显示“未登记名称”）；撤销类业务列表在“撤销类型”前新增“报文号”列，撤票显示 `NES.014.001`、不得转让撤销显示 `NES.015.001`，`APPLIED` 显示“待应答”。前端构建通过，后端测试保持 `160/160`，两个 JAR 已重建，哈希见上表。

2026-11-15 拆包基础与五类业务拆包：背书、质押、保证、贴现、解质押均支持低序号业务包拆出、剩余包保留、签收只处理业务包、拒绝/撤销合并回剩余包；部分解质押把释放区间拆为可流通包，剩余区间继续已质押。全量后端测试 `162/162`，两个 JAR 已重建，哈希见上表。

2026-11-15 拆包业务全链路验证与修复：新增 `SplitBusinessFullChainIntegrationTest` 7 项测试，从出票开始串联提示承兑、提示收票、部分背书、部分保证、部分质押、部分解质押和部分贴现，覆盖拒绝/撤销合并、跨业务隔离、人工 CIM004 部分解质押和拆包边界。修复部分解质押剩余区间停留“处理中”、人工 CIM004 按第一条票据而非 `pledge.bill_id` 定位、已签收拆出包被旧业务合并三类缺陷；新增 V27 `sim_bill.split_business_case_id` 并回填待签收拆包业务。全量后端测试 `169/169`（35 个测试套件），测试设计见 `设计文档/20_拆包业务全链路测试设计.md`。两个 JAR 和合并脚本已重建，哈希按上表更新，核验日期改为 2026-11-15。

2026-11-15 票据/报文查询子票区间优化：票据对话链改为同包号且报文子票区间包住选中票据区间的覆盖查询；票据、报文、异常、撤销和贴现台账增加最小起始-最大截止筛选；页面子票区间去前导零，零票显示 `0,0`；新增 V28 `sim_protocol_failure.business_subrange`。新增子票区间筛选与对话链覆盖集成测试，全量后端测试 `170/170`；两个 JAR、前端静态资源和合并脚本已重建，哈希按上表更新。

2026-11-15 查询筛选条与拆票标注优化：子票区间范围筛选统一改为 `≥ 起点号`、`≤ 终点号` 双输入，标签带“含边界”徽标，输入框下方实时回显“区间起 ≥ … · 区间止 ≤ …”生效条件；`.message-filter-bar` 与 `.filter-grid` 改为 flex 换行布局，修复票据查询“终点号”输入框与“票据状态”下拉框叠放；报文查询为 `CAS.001.002` 增加成功/失败内联标签，后端在无 `PrcCd` 时从 `<StlRlt>R20/R21` 推导 `businessResultStatus`；票据对话链标注拆票步骤，选中剩余包时由 `MessageMapper` 补入各拆票案例的首条业务申请报文。`SplitBusinessFullChainIntegrationTest` 同步覆盖拆票报文补入链路，全量后端测试 `170/170`（35 个测试套件），前端 Vite 生产构建通过；两个 JAR 已重建，哈希按上表更新。

2026-11-15 拆票来源区间与报文金额摘要：`findBillPage` 通过关联子查询返回父票据的 `parent_range_start_no`/`parent_range_end_no`，票据对话链按“子票起始序号 → 父票据截止序号”显示拆票前原区间（如 `由 50001,100000 拆出本子票 50001,60000`），票据摘要新增“拆票来源区间”；修复自连接导致的筛选列名歧义。报文详情顶部新增金额摘要，`frontend/src/utils/amounts.js` 从原始 XML 提取 `CdAmt`/`TxnAmt`/`SetAmt`/`DsctInt`，报文查询详情与票据查询抽屉共用。全量后端测试 `170/170`（35 个测试套件），前端构建通过；两个 JAR 已重建，哈希按上表更新。

2026-11-15 贴现样例计息修复：联调样例 `NES.007.001` 原先写死 `DsctInt=0.01`、`SetAmt=票面×90%`（`redeem` 写死 `10.00/990.00`），与实际票面金额和到期日无关，出现“100.00 − 0.01 ≠ 90.00”的矛盾报文。`SampleDiscountService` 改为按 2% 年利率、30/360 期限从结算日到票据到期日计算利息，实付金额 = 票面金额 − 利息；`discount`、`discountPartial`、`redeem` 三处样例不再写死金额。`DiscountService`、`DiscountRedemptionService` 增加 `SETTLEMENT_AMOUNT_MISMATCH` 校验；`DiscountFlowIntegrationTest` 改为断言“实付金额 = 贴现金额 − 利息”及 30/360 公式结果，`SplitBusinessFullChainIntegrationTest` 的贴现报文同步调整。全量后端测试 `170/170`（35 个测试套件）；两个 JAR 已重建，哈希按上表更新。历史样例报文保留原始传输字节不回写，重新发起贴现样例即可看到新口径。

2026-11-15 拆票原区间补全与金额提示收敛：票据对话链中“剩余包拆出子票”的步骤补齐拆票前原区间和剩余区间（“由 50001,100000 拆出子票 50001,60000，剩余 60001,100000”），`45001,50000` 票据的解质押拆包和 `60001,100000` 剩余包的全部拆包步骤都按“子票起始序号 → 本票据截止序号”说明来源。报文详情金额摘要移除“金额不一致”提示，避免对历史报文产生误导。全量后端测试 `170/170`；两个 JAR 已重建，哈希按上表更新。

2026-11-15 分包报文区间与金额校验收紧：按《概述分册》“票据基本信息组件”注和业务方案 V1.0 5.2.3，申请报文填写实际分包转出的子票区间和金额，金额 = 区间 × 标准金额，区间必须从登记持有区间的最小序号开始。修复 `BillSplitService` 静默放行缺陷：整笔区间配小于区间金额时旧逻辑按整包返回并忽略金额，现改为 `SUBRANGE_AMOUNT_MISMATCH`；起点、截止、金额和不可分包分别返回明确错误码且不写库。`rejectsInvalidSplitBoundariesBeforeWriting` 增加该场景断言；报文协议设计 V1.7 新增 6.7 分包校验规则，拆包测试设计 V1.1 更新 `TC-SPLIT-NEG-001`。全量后端测试 `170/170`；两个 JAR 已重建，哈希按上表更新。

2026-11-15 拆票说明规则化与全链路覆盖：把拆票说明推导抽到 `frontend/src/utils/splitSteps.js`（`resolveSplitSourceRange`、`buildSplitSteps`），说明文本完全由票据区间、父票据区间和报文子票区间计算，不含任何写死区间；新增 `tools/verify_split_notes.mjs` 用 6 组合成数据校验“由原区间拆出 + 剩余区间”“父区间拆出子票”“父区间缺失回退”“整包不误标”“追索部分清偿拆票”。修复追索部分清偿拆票未记录 `split_business_case_id` 导致的链路缺失，`MessageMapper` 补入拆票报文改为按子票业务案例取该案例的业务申请报文（兼容子票后续再次拆分）；`RecourseFlowIntegrationTest` 增加剩余包对话链断言。用 6 条票据链路逐行审计确认每个拆票步骤都有来源区间。全量后端测试 `170/170`；两个 JAR 已重建，哈希按上表更新。

2026-11-15 运行环境标识：新增 `simulator.environment-name`（默认 `DEV`，可用 `ENVIRONMENT_NAME` 或 `--simulator.environment-name=UAT` 覆盖为任意值）和只读接口 `GET /api/system/environment`，空白值回退 `DEV`；前端在“票据仿真台”标题后显示环境徽标，非 `DEV` 使用暖色高亮并悬浮显示完整名称，接口失败保留 `DEV`。新增 `SystemEnvironmentControllerTest`；README 增加配置说明和接口清单。全量后端测试 `173/173`（36 个测试套件），前端构建通过；两个 JAR 已重建，哈希按上表更新。

2026-11-15 业务流程展示新增主数据流程：在 `BUSINESS_FLOW_CATALOG` 最前新增 `MEM.006` 机构参与者信息维护申请和 `MEM.007` 企业参与者信息维护申请，两方时序、各 2 条报文（申请 + `CIM.001.002` 受理确认），内容按 `BusinessSubjectMessageService` 的字段、变更类型和错误码整理。页面支持主数据流程的 `stateTitle`/`stateChangeLabel`、无业务案例统计、可选包号/子票区间规则和 `circulation` 为空时隐藏流通标志。前端构建通过，后端测试保持 `173/173`；两个 JAR 已重建，哈希按上表更新。

2026-11-15 机构参与者维护流程初步修正（后经附录1 核对调整）：`MEM.006` 首次改为三方（发起渠道、票交所仿真、其他机构参与者）和 6 条报文，向发起渠道和其他直连渠道下发 `MEM.002.002`；当时误判为不再返回 `CIM.001.002`，并把 `MEM.002.002` 广播尚未实现、主数据代码未映射列为已知差异。该初步结论已在后续“机构参与者维护链路按规范落地”条目中修正：保留 `CIM.001.002` 受理回执，并补齐 `MEM.005.002` 和 `MEM.002.002`。前端构建通过，后端测试保持 `173/173`；两个 JAR 已重建，哈希按上表更新。

2026-11-15 报文查询 CIM.004 应答结果标签：`MessageMapper` 从 `sim_message_payload.raw_xml` 提取 `<SgnUpMk>` 写入 `businessSubtype`，前端在 `CIM.004.002` 报文号后显示 `SU00` 绿色“签收”、`SU01` 红色“拒签”、`SU02` 橙色“清分失败”，与 `CIM.001.002`/`CAS.001.002` 的成功/失败标签同位置；`ApprovalFlowIntegrationTest` 新增 `SU00`/`SU01` 断言，全量后端测试 `173/173`。前端构建通过，两个 JAR 已重建，哈希按上表更新。

2026-11-15 机构参与者维护链路按规范落地：重新核对概述分册附件后确认 `MEM.006.001` 的“上行报文是否返回通用（交易）业务确认报文”为“是”，保留 `CIM.001.002` 受理回执，同时按业务主体分册补充 `MEM.002.002` 广播。成功路径改为：`CIM.001.002` 受理回执 → 更新主数据 → 1 条 `MEM.005.002` 定向通知所属渠道 → 5 条 `MEM.002.002` 广播全部直连渠道，共 8 条报文。新增 V29 迁移把机构参与者主数据规范为 `BrTp` 1 位数字、`BrClss` 3 位数字、`BrCorpClss` CC00/CC01/CC02、`BrSts` ST01/ST02/ST03、`PrCd` 2 位数字，并按规则重算 21 位机构参与者编码；`BusinessSubjectXmlWriter` 新增 `mem002`/`mem005`，生成的报文通过下行 XSD 校验，业务流程展示 `MEM.006` 同步改为 5 步 8 条报文。后端测试 `173/173`，PostgreSQL 基线按 V30 重新生成，两个 JAR 已重建，哈希按上表更新。

2026-11-15 并发安全、下行重试与积压治理：压测发现相同 MsgId 并发可重复出票、10 个并发协议失败会打满连接池、下行 503 首投不重试、HTTP 客户端无超时。新增 `V31__concurrency_safety_and_outbox_backlog.sql` 对历史重复 MsgId 保留最早一条并追加 `#DUP + 主键` 后缀，建立 `uk_sim_message_message_id` 唯一索引和 `idx_sim_outbox_status_scheduled`；`InboundMessageService` 改为事务外完成协议校验、重复检查和失败留痕，新增 `InboundTransactionService` 承载报文落库/主体门禁/处理器分发；新增 `SequenceSource`/`SequenceAllocator` 使用独立连接按 100 个号段分配票据包号和报文号；`RestTemplate` 增加 3 秒连接/10 秒读取超时，调度线程池默认 4，`408/425/429/5xx` 退避重试并尊重 `Retry-After`；下行页面增加积压指标和“一键重发失败”，新增 `POST /api/downlinks/resend-failed`；`AcceptanceService`/`EndorsementService` 的 `updateBillState` 全部检查受影响行数。新增 `ConcurrencySafetyIntegrationTest` 和 503/400 下行重试断言，全量后端测试 `180/180`（37 个测试套件），前端 Vite 构建通过，PostgreSQL 基线按 V31 重新生成（31 个来源）。

2026-11-15 自动任务页面控制：新增 `SchedulerRuntimePolicy`，把日终自动批处理、到期自动提示付款开关持久化到 `runtime-automation.properties`；`DayEndScheduler`/`MaturityPromptPaymentScheduler` 每次 cron 触发读取开关，`MaturityPromptPaymentScheduler` 移除启动期条件装配，支持运行期开启。参数配置页新增两个开关和到期提示付款“立即执行一次”，新增 `AutomationConfigController`（`GET /api/config/automation`、`POST /day-end`、`POST /maturity-prompt`）。cron 时间仍由配置文件控制，修改需重启。新增 `SchedulerRuntimePolicyTest`，全量后端测试 `182/182`（38 个测试套件），前端构建通过，两个 JAR 已重建。

2026-11-15 查询筛选与布局优化：票据查询和报文查询在子票区间后增加票据种类下拉（AC01 银票/财票、AC02 商票），`GET /api/bills/page`、`GET /api/messages/page` 增加 `billType` 精确过滤；报文查询通过 `business_package_no` 关联 `sim_bill.bill_type`。所有 `.message-filter-bar`/`.filter-grid` 改为 CSS Grid，桌面端每行最多 5 列，子票区间占 2 列，1400/1100/820/560 像素断点依次降为 4/3/2/1 列。票据种类列第二行只显示 AC01/AC02，不再显示 ME02/CS01。票据查询出票人、承兑人、当前持票人改为账户名称大小写不敏感模糊查询，参数为 `drawerName`/`acceptorName`/`currentHolderName`；票据状态按票交所状态流转表固定展示 6 种（已出票、已承兑、已收票、已到期、已终止、已结清），其他历史状态追加；新增“流通状态”下拉，固定展示 9 种流通标志（待收票、可流通、处理中、不可转让、已质押、待赎回、托收在途、追索中、已结束），接口参数 `circulationFlag`。子票区间通过顶部对齐和统一标签高度修复与同排输入框的上下错位。票据详情新增交易链路分层：`frontend/src/utils/transactions.js` 按 `businessCaseId` 聚合，第一层只显示业务申请交易，第二层显示该案例明细报文，第三层复用报文详情抽屉；拆票区分“拆入本票”和“拆出子票”，拆入来源按业务申请报文当时区间与父票据截止序号推算，避免本票后续再拆分后把 40001,50000 误写成 45001,50000；被拒绝报文按 `rootMessageId ?? id` 归组。不得转让票据的背书、质押、贴现、保证、转贴现报价、点击成交校验统一优先返回 `BILL_NOT_TRANSFERABLE`，明确说明“不得转让票据不得……”。全量后端测试 `180/180`（37 个测试套件），前端 Vite 构建通过，两个 JAR 已重建。

2026-11-15 重复 MsgId 业务数据清理：按 `sim_message.message_id LIKE '%#DUP%'` 定位 V31 去重后保留的重复报文，在单个事务中删除 39 张重复票据、39 个业务案例、78 条报文及载荷、117 条票据角色、39 条状态事件、39 条报文关系和 4 条业务实体事件；清理后重复 MsgId 组为 0，剩余 40,262 张票据、80,768 条报文、40,271 个业务案例，孤儿载荷/关系/角色/状态事件均为 0。由唯一 MsgId 压测产生的其余票据未删除。

2026-11-15 不可拆分票据全流程支持与演示数据：`BillSplitService.splitForBusiness` 对 `range_start_no/range_end_no` 为空的不可拆分票据按整包业务直接返回原票，`EndorsementService.validateSubrange` 接受 `CdRange=0`；新增 `ConcurrencySafetyIntegrationTest` 覆盖不可分包整包业务和金额不一致拒绝。用 4 张票据完成出票→承兑→收票→背书→CIM.004 签收→贴现：AC01 可拆分 10,000.00（利息 100.00/实付 9,900.00）、AC01 不可拆分 5,000.00（50.00/4,950.00）、AC02 可拆分 8,000.00（80.00/7,920.00）、AC02 不可拆分 3,000.00（30.00/2,970.00）；4 张票状态均为已收票/可流通，各生成 32 条报文，报价 BC08、结算 `R20`/`SUCCEEDED`。全量后端测试 `180/180`（37 个测试套件）。

2026-11-15 默认虚拟主体修复与发起方限制核查：发现 `100596/000023129` 的名称、简称、联系人和代码曾被历史主数据通知覆盖，V30 恢复 V21 初始定义并统一 10 个默认虚拟主体为 `2/202/CC00/31/ST01` 和 21 位编码；主数据通知样例改为规范代码，避免覆盖机构 A。核查确认业务入口不要求发起方为机构 A，新增机构 B 发起出票集成测试（`CIM.001.002` 返回 `EX_TO_B`），需求新增 FR-PTY-007，并修正系统架构、协议、背书和审批设计中的“机构 A 唯一接入”表述。全量后端测试 `173/173`，PostgreSQL 基线为 V1-V30（30 个来源），两个 JAR 已重建，哈希按上表更新。

建议按以下范围制作内网移交包：

```text
README.md
AGENTS.md
项目文档核验与AI交接指南.md
票据业务仿真模拟器需求规格说明书.md
项目开发进度与后续路线.md
postgresql_16_bill_simulator.sql
pom.xml
runtime-parameters.properties
src/
frontend/index.html
frontend/package.json
frontend/pnpm-lock.yaml
frontend/pnpm-workspace.yaml
frontend/vite.config.js
frontend/README.md
frontend/src/
frontend/dist/
设计文档/
报文校验文件/
项目业务与接口约束_md/
tools/
config/application-gaussdb.yml
start-gaussdb.sh
target/bill-simulator-0.1.0-SNAPSHOT.jar
target/bill-simulator-0.1.0-SNAPSHOT-gaussdb.jar
```

不要移交 `frontend/node_modules`、`.idea`、`backups`、运行日志、`$log`、`$null` 或临时目录。内网环境应使用 `pnpm-lock.yaml` 恢复前端依赖。当前目录没有 Git 元数据，移交完整性以本清单、文件哈希和自动化测试结果为准。

## 11. 文档核验矩阵

| 文档 | 当前版本/状态 | 本次处理 |
| --- | --- | --- |
| `README.md` | 当前运行入口 | 2026-11-29 更新 V1–V56/85 表、440/440（79 套件）、32 流程/49 动作、按渠道下行热配置、方案 A 四色象限业务发起与三级安全门禁/日终默认开启 |
| `AGENTS.md` | 当前维护约束 | 2026-11-29 更新 V1–V56、440 测试/79 套件、`DownlinkEndpointPolicy` 热路由与 DM8 `deleteByKey`、方案 A 四色象限业务发起及三级安全门禁/日终默认开启 |
| `项目文档核验与AI交接指南.md` | V2.18 | 2026-11-29 核验主文档：更新 V1–V56、440/440（79 套件）、111 前端模块、最新达梦/GaussDB 交付包哈希与安全/下行路由边界 |
| `票据业务仿真模拟器需求规格说明书.md` | V2.56 | 2026-11-29 升级至 V2.56：追加按渠道下行热配置加固、业务发起四色象限、三级安全门禁与日终默认开启、V1–V56 双库包刷新记录 |
| `项目开发进度与后续路线.md` | V5.20 | 2026-11-29 升级至 V5.20：新增 2026-11-29 最新交付状态与双库包/测试基线 |
| `frontend/README.md` | 当前前端结构说明 | 已更新 15 页面/43 动作、AR/NT 场景、`notificationScenarios.js`、`TradeInfoPage.jsx` |
| `设计文档/00_设计文档索引.md` | V1.48 | 2026-11-29 更新需求基线 V2.56、440/440（79 套件）、32 流程/49 动作、按渠道下行热配置、四色象限业务发起与三级安全门禁默认开启 |
| `设计文档/01_系统架构设计.md` | V1.10 | 已更新适用需求、达梦8、安全边界、52 个处理器、七项日终任务、MsgId 幂等和签名边界 |
| `设计文档/02_报文协议与接入设计.md` | V1.11 | 已补充 CCM/PKM/CIM024/031-033 协议范围、33 位 MsgId、同渠道幂等/跨渠道冲突、真实签名例外和公共控制协议小节 |
| `设计文档/03_数据库设计.md` | V1.34 | 2026-11-29 更新 V1–V56/85 表、V56 商业银行命名、按渠道独立参数键与 DM8 `deleteByKey` 空值兼容及 440 测试基线 |
| `设计文档/04_背书端到端详细设计.md` | V0.12 | 已核验：拆包全链路、跨业务合并隔离、重复 MsgId 口径和当前需求基线 |
| `设计文档/05_出票与承兑端到端详细设计.md` | V0.11 | 已更新适用需求和安全边界；签名节点仅在本流程为 `SIMULATED` |
| `设计文档/06_审批类业务端到端详细设计.md` | V1.12 | 已更新适用需求、安全边界和 378/378 测试基线 |
| `设计文档/07_贴现与回购式贴现端到端详细设计.md` | V1.7 | 已更新适用需求；保留 `DSC-V011` 金额口径和 30/360 样例计息 |
| `设计文档/08_转贴现对话报价端到端详细设计.md` | V2.2 | 已更新适用需求和安全边界；交易报文不依赖签名结果 |
| `设计文档/09_业务主体基础数据端到端详细设计.md` | V2.10 | 已更新适用需求、五标签/票据账户和安全边界 |
| `设计文档/10_提示付款主动付款与清算端到端详细设计.md` | V1.4 | 已更新适用需求；提示付款/CIM.025/清算链路已核验 |
| `设计文档/11_追索与异常流程端到端详细设计.md` | V1.8 | 已更新适用需求和数据库版本范围 |
| `设计文档/12_代码质量与Java注释规范.md` | V1.2 | 已补充三个类注释标记、方法范围、包级私有方法人工复核和当前 911 条审计问题说明 |
| `设计文档/13_前端页面需求说明.md` | V2.18 | 2026-11-29 对齐需求 V2.56 与前端详细设计 V2.42 |
| `设计文档/14_前端页面详细设计.md` | V2.42 | 2026-11-29 补充 §8.4/§8.21 异步下行热配置与 `endpointUrl` 展示、方案 A 四色象限业务发起及三级安全门禁/日终默认开启 |
| `设计文档/15_异步下行与撤销类业务详细设计.md` | V1.8 | 2026-11-29 更新 `DownlinkEndpointPolicy` 按渠道热配置、`OutboxDispatcher` 191 字节报头接收渠道解析、清空无旧地址回退与 `endpointUrl` 透出 |
| `设计文档/16_日终批处理与贴现台账详细设计.md` | V1.14 | 已更新七任务、10-7 核验/`MATURITY_FILE_NOT_READY`、CIM.025 应答链和切日六收口任务 |
| `设计文档/17_对账与批量文件详细设计.md` | V1.9 | 已更新 378/378、日终对账下线、10-7 门禁、daily-set/day-end-runs API 和安全边界 |
| `设计文档/18_通用业务通知与票据信息变更通知详细设计.md` | V1.6 | 已更新 AR11 无触发器、AR06/08/11/12-15 能力边界和自动验收口径 |
| `设计文档/19_外部报备渠道下行回调路由详细设计.md` | V1.2 | 2026-11-29 升级为三级 `DownlinkEndpointPolicy` 按渠道热配置、DM8 `deleteByKey` 兼容、5 服务前置对齐、探测接口与 440/440 基线 |
| `设计文档/20_拆包业务全链路测试设计.md` | V1.3 | 已更新 378/378、V1-V55 和 378 项回归口径 |
| `设计文档/21_达梦8适配方案与改动范围.md` | V1.2 | 已更新 V1-V55/85 表/378 测试/29 Mapper/62 自增列、V56+ 迁移和 DM8 表数 |
| `设计文档/22_公共控制主动发送详细设计.md` | V0.7 | 已补 CCM013 记录、五类报文、9 个控制器 API 和 messageCode 取值 |
| `设计文档/23_公共控制业务查询查复详细设计.md` | V0.2 | 已改 `/exchange/inbound`、V49 书号唯一和 V1-V55 |
| `设计文档/24_业务发起页面详细设计.md` | V0.8 | 2026-11-29 升级至 16 项业务 + 方案 A 四色语义象限、阶段筛选胶囊、常用收藏托盘、实时检索与仅看当前可办 |
| `设计文档/25_票交所业务日期与切日设计.md` | V1.3 | 已补 `PENDING_BUSINESS_EXPIRY`、七任务/六收口和 `SS00->SS01` 已实现 |
| `设计文档/26_公共控制登录退出详细设计.md` | V1.4 | 2026-11-29 同步登录门禁默认开启（测试配置单独关闭）与当前 440/440 基线 |
| `设计文档/27_公共控制数字证书绑定详细设计.md` | V1.05 | 已更新需求基线、378/70、V1-V55/85 表和登录联动已实现 |
| `设计文档/28_公共控制自由格式报文详细设计.md` | V0.2 | 已补适用需求 V2.55 并复核实现一致 |
| `设计文档/29_贸易信息登记详细设计.md` | V2.2 | 已更新适用需求；V53-V55、CIM.031/032/033 和页面/测试口径已核验 |
| `设计文档/30_票据系统接入与全门禁联调操作指南.md` | V1.2 | 2026-11-29 更新为默认开箱全门禁开启基线，补充异步下行热配置与连通性探测说明 |

`项目业务与接口约束_md` 是外部规范、业务字段和样例资料库，本次只用于对照，不根据当前代码反向改写原始业务资料。

## 12. 移交前仍需人工确认的事项

以下事项不是当前代码未完成项，而是目标环境或业务扩展才需要选择：

1. 实际内网的 Maven、JDK、Node/pnpm 版本和离线依赖仓库。
2. 实际 PostgreSQL/GaussDB/达梦8 版本、账号权限、备份恢复和网络策略。
3. `TICKET_SYSTEM_DOWNLINK_URL` 的真实地址和接收方 HTTP 合同。
4. 实时数据保留期、归档策略和日志脱敏要求。
5. 真实或脱敏报文样例、营业日历、日终窗口和对账文件字符集/传输方式。

系统没有操作员鉴权，不得暴露到公网或非受控网络；`CCM.005/006` 渠道会话、`CCM.013` 证书和 `PKM` 公钥登记只用于协议仿真，不能替代生产级身份认证。生产化或扩大范围时必须重新评估安全、权限、密钥和审计要求。

交付前还需注意：`tools/audit_java_comments.py` 当前报告约 911 条注释问题，集中在贸易信息、业务发起、文件生成等新近交付文件；这不影响运行和测试，但不得在交付说明中宣称“注释审计已通过”。清理应作为独立技术债批次，只补注释、不改业务行为。





