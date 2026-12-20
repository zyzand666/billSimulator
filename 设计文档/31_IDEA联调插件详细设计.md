# IntelliJ IDEA 联调插件（CPES Companion）详细设计

| 项目 | 内容 |
| --- | --- |
| 文档版本 | V1.2 |
| 编制日期 | 2026-12-06 |
| 适用需求 | `票据业务仿真模拟器需求规格说明书.md` V2.56+ |
| 源码目录 | `idea-plugin/`（独立 Kotlin + Gradle 9 工程，不侵入根目录 Maven Java 8 主工程） |
| 兼容 IDE | IntelliJ IDEA 2022.1 ~ 2026.x（`sinceBuild=221`，JVM 11 字节码，业务工程可继续使用 JDK 1.8） |

---

## 1. 背景与定位

票据业务系统采用异步下行架构，团队按 6 位渠道号在共享内网 Linux 仿真器上独立分流联调。`CPES Companion` 插件聚焦编码阅读增强、Console/Debug 透视排错、渠道接入体检、共享环境防背刺广播与内网零外网离线分发，不重造仿真器 Web 端监控台与审批台。

## 2. 已落地能力范围（v1.0）与演进路线（v1.1）

### 2.1 v1.0 已交付（11 项核心能力 + 场景工厂联动占位）

1. **`F-01` CPES 码值与报文号行内翻译及补全**：默认在 `Java` / `XML` 开启行内淡灰中文翻译，跳过注释，超长截断 ≤8 字，`Ctrl+Q` 悬停展示完整释义与同组全量枚举对照表（`SQL`/`YAML`/`Properties` 默认仅悬停）；宽容归一化大小写、无点号/缺版本号/下划线/连字符写法（如 `nes006`、`NES_006`、`ces004002`）。
2. **`F-16` CPES XML 标签名行内中文翻译**：覆盖 `.xml` 元素标签、JAXB 注解（`@XmlElement`/`@XmlRootElement`/`@XmlElementWrapper`/`@XmlType`）及 Java DTO 驼峰字段/getter/setter（自动剥离 `get`/`set`/`is` 前缀）。
3. **`F-02` 代码行号旁 ⚡ 小闪电触发器**：识别类/方法名（如 `Nes006Handler`/`handleCim004`）、注解路由（`@Service`/`@MsgHandler`）与常量；同一类/方法内对同一报文号去重仅挂 1 个 ⚡，其余位置通过 `Alt+Enter` 呼出。点击支持查看官方 XSD 标准样例与核心字段速查、向当前渠道推送带真实 SM2 `CdesSgntr` 签名的合规模拟下行。
4. **`F-03` 实时 XSD 预检 & 191B 报头体检**：编辑器右键或 Debug 变量右键调用无状态 `POST /api/ide/validate-xml`，零落库检测 UTF-8 BOM、前导空白、XML 声明、UTF-8 字节长、SHA-256 及行列级 XSD 报错。
5. **`F-04` Console 日志超链接**：自动将 30 位票号、33 位 `MsgId` 与仿真器错误码转为蓝色超链接直达右侧「实时透视」。
6. **`F-05` Debug 变量右键透视**：支持直接右键 `String` 票号，以及右键业务对象浅层探测内部票号与子票区间字段。
7. **`F-18` 双击 `Shift` 全局直查**：Search Everywhere 新增 `CPES` 页签，支持 30 位票号、33 位 `MsgId`、中文业务名、码值与错误码检索。
8. **`F-12` 共享环境变更防背刺广播**：通过 `GET /api/ide/events?channelCode=...` SSE 实时监听全局高危变更（切业务日、日终、安全门禁、默认应答策略、营业窗口）与本人绑定渠道专属告警（`CCM.007` 强制退登、`CCM.014` 故障、回调地址变更）；30 秒内自动合并气泡，支持一键「静默 1 小时」；状态栏常驻当前业务日与行内翻译一键显隐开关（`Ctrl+Alt+Shift+C`）。
9. **`F-13` 一键渠道接入体检**：右侧 `CPES` ToolWindow「渠道体检」页签复用 `/api/channel-sessions/readiness` 与 `/api/downlinks/endpoints/probe` 一键红绿灯展示三级准入门禁与回调连通性，并支持快捷 `CCM.005` 登录。
10. **`F-14` 仿真器托管内网私有插件仓库**：仿真器暴露 `GET /idea-plugin/updatePlugins.xml` 与 `GET /idea-plugin/{filename}.zip`（优先读取外部目录 `./idea-plugin-repo/`，回退 `classpath:idea-plugin/`），团队零外网依赖离线安装与自动升级。
11. **`F-15` `.cpes-sim.json` 项目零配置共享**：项目打开自动加载 `.cpes-sim.json` 与个人覆盖 `.cpes-sim.local.json`。

### 2.2 v1.1 规划联动

- 随仿真器「测试工具 / 票据场景工厂」（`/api/test-tools/scenario-factory/*` 与 `/api/test-tools/time-warp/bill`）落地，自动激活右侧 `CPES` ToolWindow 的「⚡ 场景工厂与调期」页签（`F-11`）及 ⚡ 小闪电「上行报文一键造前置票」联动。

## 3. 仿真器配套 API 清单

| 方法与路径 | 说明 |
| --- | --- |
| `POST /api/ide/validate-xml` | 无状态 XML / 191B 报头体检（复用 `TransportHeaderCodec`、`XmlDeclarations`、`XsdValidationService.validateDetailed`） |
| `GET /api/ide/events` | 共享环境防背刺 SSE 实时事件流（支持 `?channelCode=` 过滤渠道专属告警） |
| `GET /api/ide/events/recent` | 最近共享环境变更事件列表（断线兜底） |
| `GET /api/ide/dictionary` | CPES V1.4 权威词典（报文、码值、XML 标签、错误码指南） |
| `GET /api/ide/messages/{code}/sample` | 基于类路径官方 XSD 动态生成合规样例与字段速查 |
| `POST /api/ide/downlinks/trigger-sample` | 生成带真实 SM2 `CdesSgntr` 签名的合规模拟下行并入队 Outbox |
| `GET /idea-plugin/updatePlugins.xml` | JetBrains Custom Plugin Repository 元数据 |
| `GET /idea-plugin/{filename}.zip` | 插件离线安装包下载（白名单防目录穿越） |

---

## 4. 演进交付状态与剩余候选（v1.1.0 已交付 5 项，场景工厂与单票调期暂缓）

> 说明：2026-12-06 已按约定完成除「迷你场景工厂 + 单票调期」外的全部 5 项联调提效能力并发布为 `v1.1.0`（严格遵循 §5 UI 规范）；「迷你场景工厂 + 单票调期」继续保留为后续候选。

### 已交付（v1.1.0）

1. **✅ 本机工作站一键接管/释放 + 票据包认领（对接 V64/V65 智能分流）**
   - 工具窗新增「联调控制台」页签（`CpesDebugWorkbenchPanel`）与顶部状态徽标、底部状态栏快捷菜单联动，自动识别本机 IP，一键登记/保存/接管/暂停本机工作站与血缘染色。
   - 票据主从卡片顶部新增「认领到本机」按钮与实时认领状态徽标；联调控制台支持批量查看与释放票据包认领。
   - 对接 API：`/api/downlinks/smart-routing/**`（`workstations`、`bill-claims`、`rules/{id}`、`tasks/{id}/reassign`）。

2. **✅ 「为什么没收到回调？」实景因果泳道诊断 + 历史下行一键重放 + 原地待办速批**
   - 透视 33 位 `MsgId` 时同步拉取 `/api/messages/{id}/trace`（未入主表时自动兜底 `/api/protocol-failures/page` + `/api/protocol-failures/{id}/trace`），卡片化展示全链路泳道与阻断/失败红标，支持单步切换查看与一键「重放到本机」。
   - 「联调控制台」内置待人工审批速批卡片（兼容达梦/PG 字段大小写，一键同意/拒绝 + 全局自动应答总开关快切）与近期下行/失败重放列表。

3. **✅ Debug 断点深度补齐（33 位 `MsgId` 透视 + 191B 报头结构化拆解）**
   - `CpesDebugInspectBillAction` 升级支持 33 位 `MsgId` 与 30 位票据包号双识别（覆盖 String 与业务对象子字段）。
   - 新增 `CpesDebugParse191HeaderAction` 与编辑器右键 `CpesParse191HeaderEditorAction`，支持将 String 或 `byte[]` 形态的 191B 传输报文离线拆解为 12 段结构化校验表（自动比对 UTF-8 长度、SHA-256、方向与当前营业日段）并在 `CpesCodeViewer` 展示格式化 XML。

4. **✅ XML 预检行内跳转 + 官方样例原生 Side-by-Side Diff + JAXB DTO 静态体检**
   - 实时 XSD 预检报错条目的 `[行:列]` 按钮可直接跳转高亮源码对应位置；报文透视与 XSD 预检均提供一键「与官方样例 Diff」（调起 IDEA 原生 `DiffManager`，自动屏蔽 `MsgId`/`CreDtTm`/`Sgntr` 动态噪音）。
   - 新增 `CpesDtoXsdChecker`，在代码行号旁 `⚡` 菜单与 `Alt+Enter` 意图操作中提供「静态体检当前 DTO 与官方 XSD 顺序一致性」，标出缺失必填节点与 `<xs:sequence>` 顺序倒置并支持点击定位字段。

5. **✅ 联调主体/账户速查 + 编辑器 191B 一键封头真发入站**
   - 新增 `CpesOnboardingCacheService` 缓存 `/api/system/onboarding`，双击 `Shift`（`CPES` 页签）可直接搜索已报备企业、直接参与者机构、渠道号、统一社会信用代码与电票/结算账号，打开速查卡一键复制或获取 `<NoDrtPtcptInf>`/`<DrtPtcptInf>` XML 片段及合规 33 位 `MsgId`。
   - 新增编辑器右键与预检卡片入口「封 191B 报头并真发入站（`/exchange/inbound`）」，自动清洗 BOM/缩进、刷新当前营业日 `MsgId` 与 `CreDtTm`、重算长度与 SHA-256，发送后一键直达实景因果泳道。

### 暂缓候选（待明确启动后再做）

- **⏸ 激活「迷你场景工厂 + 单票调期」**：按 2026-12-06 确认范围本批暂不实施，后续如需要再补后端场景编排与单票调期接口并接入插件。

---

## 5. IDEA 插件 UI 视觉与组件规范（强制基线）

> **约束范围**：自 `v1.0.8` 起，`idea-plugin/` 下所有新增与修改的 ToolWindow、面板、弹窗及表格必须严格遵循本规范，统一复用 `com.finance.cpes.companion.ui.CpesUiKit` 与 `com.finance.cpes.companion.ui.CpesCodeViewer`，保持 IntelliJ New UI 原生质感并兼容 **IDEA 2022.1 ~ 2026.x（`sinceBuild=221`）**。

### 5.1 架构分层原则（原生精装为主 + JCEF 补复杂可视化）

- **高频联调面板（默认走纯原生组件）**：实时透视、票据主从联动、渠道体检、工作站路由、待办审批、场景工厂表单等全部采用 IntelliJ 原生组件 + `CpesUiKit` 自绘圆角组件，做到零额外内存开销、毫秒级渲染、100% 跟随浅色 / Darcula / New UI 主题切换。
- **重可视化视图（按需走 JCEF）**：复杂因果泳道图、票据流转图谱、内置仿真器 Web 控制台通过 `CpesWebBrowserPanel`（JCEF 懒加载 + optional 降级提示）承载，严禁用 Swing 手绘复杂流程图。
- **暂不引入 Compose / Jewel**：因需兼容 `sinceBuild=221`（IDEA 2022.1），暂不引入 Jewel/Compose 框架。

### 5.2 色彩、字体与缩放规范

1. **严禁硬编码单色 RGB**：所有表面色、边框色、文字色必须使用 `JBColor(light, dark)` 令牌，直接引用 `CpesUiKit` 常量：
   - 画布底色 `CpesUiKit.CANVAS`（`#F5F7FA` / `#1E1F22`）与卡片浮层色 `CpesUiKit.SURFACE`（`#FFFFFF` / `#2B2D30`）形成清晰层级；
   - 细边框 `CpesUiKit.CARD_BORDER`、1px 分隔线 `CpesUiKit.DIVIDER`、表格网格 `CpesUiKit.TABLE_GRID`、斑马纹 `CpesUiKit.TABLE_STRIPE`；
   - 次级文本 `CpesUiKit.TEXT_MUTED`（`#5F7285` / `#8C95A6`）在浅色与深色主题下均需保持 ≥4.5:1 对比度；
   - 语义状态胶囊统一走 `CpesUiKit.PillTone`（`PRIMARY` / `SUCCESS` / `WARNING` / `DANGER` / `INFO` / `NEUTRAL`）。
2. **环境语义色与 Web 端同源**：顶部环境徽标必须调用 `CpesUiKit.environmentColors(envName)`（与前端 `frontend/src/utils/environmentBadge.js` 一致的 FNV-1a 哈希与标准环境固定色相：`DEV=210`、`ST=150`、`UAT=38`、`REPRD/PRD/PROD=355`、`SIT=168`），并配在线/日终/离线指示点，严禁把环境色用于任何业务逻辑判断。
3. **字号与 HiDPI 缩放**：所有像素尺寸与间距必须通过 `JBUI.scale(...)` / `JBUI.Borders.empty(...)` 缩放；正文/表格字号使用 `CpesUiKit.uiFont(...)`，票号/MsgId/金额/子票区间/时间戳/SHA-256 必须使用 `CpesUiKit.monoFont(...)` 且不小于 11px。

### 5.3 核心组件替换与禁用清单

| 场景 | 必须使用（规范组件） | 禁止使用（淘汰写法） |
| --- | --- | --- |
| 详情卡片 / 概览 / 体检项 | `RoundedCardPanel`（10px 抗锯齿圆角 + 可选左侧 4px 语义色条）+ `CpesUiKit.verticalCardStack(...)` | 禁止用 `JEditorPane("text/html")` 拼 HTML 3.2 布局和表格 |
| 状态 / 方向 / 风险 / 必填标记 | `StatusPill` + `CpesUiKit.pillWrapPanel(...)`（窄窗口自动折行） | 禁止用纯文字 emoji 充当状态标签或 HTML `<span>` |
| XML / JSON / 报文字段正文 | `CpesCodeViewer`（IDEA 原生只读 `EditorEx`，自带语法高亮、折叠、行号、软换行与复制，必须挂 `Disposer.register`） | 禁止使用裸 `JTextArea` 展示 XML/JSON |
| 面板分割 | `OnePixelSplitter`（1px 极细主题分隔线） | 禁止使用原生粗边框 `JSplitPane` |
| 工具栏与操作按钮 | `FlatIconButton`（默认透明扁平，悬停柔和圆角底色，主动作 `primary = true`）+ `AllIcons` 矢量图标 | 禁止堆叠带厚边框的裸 `JButton` 与按钮文案混排 Emoji |
| 关键长标识（票号 / MsgId / SHA-256 / 191B 头） | `CpesUiKit.copyableMono(...)`（等宽字体 + 悬停手型 + 点击一键复制与绿色“已复制”瞬时反馈） | 禁止不可复制的普通 `JLabel` |
| 数据表格（子票列表 / 报文链 / 枚举表 / 字段速查） | `CpesUiKit.styleTable(table)` + `CpesPillTableCellRenderer`（离散状态/方向列）+ `CpesTextTableCellRenderer`（金额右对齐加粗等宽、无竖线、斑马纹） | 禁止未定制渲染器的裸 `JBTable` |
| 键值信息块 | `CpesUiKit.keyValueGrid()`（2 列 / 4 列整齐网格） | 禁止用 HTML `<table>` 或手动拼空格对齐 |

### 5.4 资源释放与兼容性红线

- 任何持有 `CpesCodeViewer`、`JBCefBrowser` 或监听器的面板必须实现 `Disposable` 并在父容器初始化时调用 `Disposer.register(parent, child)`，防止项目关闭或工具窗重建时发生 `Editor` / Chromium 句柄泄漏。
- 仅使用 IDEA 2022.1（`221`）至 2026.x 均稳定的平台 API；图标优先选用核心 `AllIcons`，文件类型通过 `FileTypeManager.getInstance().getFileTypeByExtension("xml" / "json")` 动态解析（避免硬依赖可选插件类）。
