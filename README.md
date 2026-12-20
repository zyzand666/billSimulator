# CPES 票据业务仿真模拟器（Bill Draft Simulator）

面向中国票据业务系统（CPES，电票 `CdMedia=ME02`）的全链路协议仿真与联调测试平台。系统同时模拟**上海票据交易所**与**虚拟对手机构**，为外部票据业务系统提供开箱即用的 191 字节定长报文头 + XML/XSD 强校验接入、异步下行投递、日终切日对账、压测与混沌演练、双模 AI（MCP / Skill）协同以及 IntelliJ IDEA 联调插件支持。

---

## 核心特性

### 1. CPES V1.4 全量业务协议仿真（59 个入站处理器）

| 报文族 | 覆盖范围 | 核心仿真能力 |
| --- | --- | --- |
| **票据行为 `NES`** | `NES.001` – `NES.016` | 出票登记、提示承兑、提示收票、保证、保证增信、背书转让、买断/回购式贴现、贴现赎回、质押/质押解除、提示付款、追索通知与清偿、撤票申请、不得转让标记撤销、主动付款；完整支持 `StdAmt=0.01 CNY` 拆包与子票区间锁 |
| **票据交易与再贴现 `CES`** | `CES.001` – `CES.037`（不含 `CES.038`） | 转贴现、质押式回购、买断式回购（对话报价、意向询价、点击成交、匿名点击撮合与实盘订单簿），以及再贴现质押/买断申请、人行审批/退回/作废与主动授信/受理关系下发 |
| **通用交互与通知 `CIM` / `CAS`** | `CIM.001/002/003/004/018/019/023/024/025/031/032/033`、`CAS.001` | 业务受理确认、转发与签收应答、通用撤消、冻结/解冻、票据详情与历史行为链查询、27 个 AR/NT 业务变更通知场景、贸易背景登记（四元键粒度与 `OFF`/`BASIC`/`STRICT` 三档校验）及 DVP/FOP 清算结果通知 |
| **主数据与账户 `MEM` / `PAM`** | `MEM.001` – `MEM.013`、`PAM.001` – `PAM.004` | 企业、直连金融机构、渠道、票据账户、结算账户、交易员主数据维护与统一业务准入门禁 |
| **公共控制与安全 `CCM` / `PKM`** | `CCM.001` – `CCM.014`、`PKM.001` – `PKM.003` | 营业日与节假日日历通知、基础数据变更、渠道登录/退出/强制退出、自由格式报文、业务查询查复、渠道故障广播；真实 SM2 自签名证书、PKCS#7 签名/验签与公钥登记（三级安全准入门禁默认开启） |

### 2. 协议引擎与异步下行路由

- **严格报文协议校验**：完整解析 191 字节定长报文头（偏移、正文长度、SHA-256 摘要、33 位 `MsgId` 唯一性与发起方绑定），上行仅校验 `up` XSD、下行仅校验 `down` XSD，禁止反方向回退。
- **事务性 Outbox 与智能分流**：基于数据库事务 Outbox 投递异步下行，支持延迟、依赖、改期、取消、人工重发与 429/5xx 指数退避重试；支持按 6 位渠道实时热配置回调地址，并支持同渠道多开发者血缘染色与工作站智能分流。

### 3. 日终批处理与批量对账

- **7 阶段日终流水线**：支持未应答业务清退、到期/逾期推进、回购到期解押/还权、提示付款自动拒付、批量提示付款、清算未完成检查、日终文件生成与业务日期切换（`BUSINESS_DATE_SWITCH`），支持断点恢复与逐笔重跑。
- **6 类日终对账文件**：按渠道生成并校验日终文件集（含 `YYYYMMDD_SUC.chk` 完成标记），支持导入外部对账文件与差异定位。

### 4. 工程测试工具、AI 接入与 IDE 插件

- **场景造票工厂与单票时空机（`#scenario-factory`）**：快速合成复杂拆包、背书、贴现、质押、追索真票，支持在不改动全局营业日的前提下进行单票时间折叠演练。
- **压测造票与下行洪峰发射器（`#load-test`）**：面向大规模票据与高并发下行压测，支持蓄水一键开闸、实时调速与延迟观测。
- **混沌工程故障注入台（`#chaos-studio`）**：对入站与下行链路精准注入延迟、乱序、幂等轰炸、瞬断抖动、假超时、强制拒收与渠道突袭，具备作用域约束与 TTL 自动熔断。
- **双模 AI 接入中心（`#ai-hub`）**：内置原生 Java 8 MCP Server（Streamable HTTP & Legacy SSE）、OpenAPI 3.0.3、动态 `SKILL.md` 与零依赖 CLI 套件，提供 58 项统一原子工具（只读诊断/XSD 预检 + 受控写演练）与实时审计流。
- **IntelliJ IDEA 联调插件（`idea-plugin/`）**：官方配套插件 **CPES Companion**（兼容 IDEA 2022.1–2026.x），提供码值与 XML 行内中文翻译、DTO 静态 XSD 体检、一键封 191B 头直发、本机工作站分流接管、断点重放与内网私有插件仓库托管。

---

## 技术栈

| 层级 | 技术选型 |
| --- | --- |
| **后端** | Java 8（JDK 1.8）、Spring Boot 2.7.18、MyBatis 2.3.2、Flyway 8.5.13、BouncyCastle 1.70（SM2 / SM3 / PKCS#7） |
| **前端** | React 18.3.1、Vite 5.4.11（纯原生 CSS 体系，零重型 UI 库依赖） |
| **数据库** | PostgreSQL 16（默认）、GaussDB / openGauss（`-Pgaussdb` 隔离构建）、达梦 DM8（`-Pdameng` 隔离构建）；含 `V1`–`V73` 迁移脚本（100 张表） |
| **IDE 插件** | Kotlin / Gradle IntelliJ Platform Plugin（JVM 11 字节码，兼容 JDK 8 业务工程） |

---

## Web 控制台功能导览

系统提供 **21 个业务与工程页面**（6 大菜单分组），并支持 `Ctrl/⌘ + K` 全局检索与 36 条业务流程图谱可视化：

- **联调监控**：报文查询、异常处理、异步下行
- **票据业务**：票据查询、票据业务发起（四色语义象限）、默认应答策略、贸易信息、撤销业务
- **主体与接入**：业务主体、公共控制（CCM）、安全控制（PKM）
- **票据交易**：转贴现（含质押/买断回购）、再贴现（商行申请与人行审批台）
- **测试工具**：场景造票与时空机、压测造票与洪峰、混沌故障注入台、AI 接入中心
- **日终与系统**：日终批处理、对账与文件、参数配置、业务流程展示（流程图谱 + AR/NT 通知场景矩阵）

---

## 目录结构

```text
billDraftSimulator/
├── src/
│   ├── main/java/com/finance/billsim/   # 核心后端代码（protocol/service/persistence/web/domain/config/catalog）
│   ├── main/resources/
│   │   ├── application*.yml             # PostgreSQL / DM8 / GaussDB 默认配置
│   │   ├── db/migration/                # Flyway 增量脚本 V1 ~ V73
│   │   ├── mappers/                     # MyBatis XML 映射
│   │   └── cpes-flows/                  # 同步导出的业务流程图谱（供 MCP 消费）
│   └── test/                            # 114 个后端单元测试与集成测试套件
├── frontend/                            # React 18 + Vite 前端控制台源码
├── idea-plugin/                         # CPES Companion IntelliJ IDEA 联调插件工程
├── config/                              # 达梦 DM8 / GaussDB 外部部署配置模板
├── 报文校验文件/                          # CPES 上行（up）/ 下行（down）官方 XSD 校验文件
├── 项目业务与接口约束_md/                  # CPES 接口规范与业务知识库（打包进 cpes-kb）
├── 设计文档/                             # 34 篇系统架构与端到端详细设计文档
├── postman-samples/                     # 报文联调样例与生成脚本
├── tools/                               # PostgreSQL / GaussDB / DM8 SQL 基线生成与辅助脚本
├── postgresql_16_bill_simulator.sql     # PostgreSQL 16 全量建表与种子数据基线
├── dameng_8_bill_simulator.sql          # 达梦 DM8（UTF-8）全量建表与种子数据基线
├── start-dameng.sh / start-gaussdb.sh   # 达梦 / GaussDB Linux 启动脚本
└── pom.xml                              # Maven 构建配置（含 postgresql / gaussdb / dameng Profiles）
```

---

## 快速开始

### 环境要求

- **JDK**：1.8（后端编译与运行）
- **Maven**：3.6+
- **Node.js**：18+（推荐使用 `pnpm` 或 `npm`）
- **数据库**：PostgreSQL 16 / 达梦 DM8 / GaussDB（openGauss）任选其一

### 1. 初始化数据库

- **PostgreSQL 16**（默认 Profile）：
  - 方式 A（推荐）：手工执行根目录 `postgresql_16_bill_simulator.sql` 初始化 `bill_simulator` Schema（100 张表及默认种子数据）。
  - 方式 B：启动时通过 `--spring.flyway.enabled=true`（或环境变量 `FLYWAY_ENABLED=true`）自动执行 `V1`–`V73` 迁移。
- **达梦 DM8 / GaussDB**：
  - 达梦 DM8 执行 `dameng_8_bill_simulator.sql`（默认关闭 Flyway），并在外部 `config/application-dameng.yml` 中配置数据库连接与口令。
  - 重新生成三库全量 SQL 基线可使用 `tools/` 下的脚本：
    ```powershell
    powershell -NoProfile -ExecutionPolicy Bypass -File tools/build_postgresql_baseline.ps1
    powershell -NoProfile -ExecutionPolicy Bypass -File tools/build_gaussdb_baseline.ps1
    powershell -NoProfile -ExecutionPolicy Bypass -File tools/build_dameng_baseline.ps1
    ```

### 2. 构建前端与打包后端

```bash
# 1. 安装依赖并构建前端（会同步导出业务流程图谱并生成 frontend/dist）
cd frontend
pnpm install --frozen-lockfile
pnpm build
cd ..

# 2. 按目标数据库打包（三选一）
mvn clean package -DskipTests            # PostgreSQL 16（默认）
mvn -Pgaussdb clean package -DskipTests  # GaussDB / openGauss（独立驱动）
mvn -Pdameng clean package -DskipTests   # 达梦 DM8（独立驱动）
```

> **提示**：前端静态资源会自动打入 JAR 的 `classpath:/static`，`报文校验文件/` 与 `项目业务与接口约束_md/` 会分别打入 `xsd/` 与 `cpes-kb/`。

### 3. 启动与验证

```bash
# PostgreSQL 模式（可通过环境变量覆盖连接信息）
DB_URL="jdbc:postgresql://localhost:5432/postgres?currentSchema=bill_simulator,public" \
DB_USERNAME=postgres \
DB_PASSWORD=your_password \
java -Dfile.encoding=UTF-8 -jar target/bill-simulator-0.1.0-SNAPSHOT.jar

# 达梦 DM8 模式（同目录放置 config/application-dameng.yml）
java -Dfile.encoding=UTF-8 -jar target/bill-simulator-0.1.0-SNAPSHOT-dameng.jar --spring.profiles.active=dameng

# GaussDB 模式（同目录放置 config/application-gaussdb.yml）
java -Dfile.encoding=UTF-8 -jar target/bill-simulator-0.1.0-SNAPSHOT-gaussdb.jar --spring.profiles.active=gaussdb
```

启动后访问 `http://localhost:8080`，或通过以下接口快速验证：

```bash
# 查询当前票交所业务日期
curl http://localhost:8080/api/system/business-date

# 快速生成一张联调测试电票
curl -X POST "http://localhost:8080/api/dev/issue-sample?billType=AC01&amount=1000.00"
```

#### 自定义运行环境标识

侧边栏环境徽标通过 `simulator.environment-name`（环境变量 `ENVIRONMENT_NAME`）配置，支持 `DEV`、`ST`、`UAT`、`REPRD` 及任意项目自定义名称（自动分配稳定语义色，仅用于视觉区分，不参与业务校验）。

### 4. 运行测试

```bash
# 后端全量测试（基于内置 H2，无需外部数据库）
mvn test

# 前端工具函数单测与质量检查
cd frontend
npm test
npm run check
```

> **业务日历说明**：在周六、周日运行后端全量测试时，少量 DVP/节假日敏感用例会按 CPES 业务日历口径返回 `DVP_ON_HOLIDAY`，属于预期业务规则而非代码回归。

### 5. 构建 IntelliJ IDEA 插件（可选）

```bash
cd idea-plugin
./gradlew buildPlugin --no-daemon   # Windows 使用 .\gradlew.bat buildPlugin --no-daemon
```

产物位于 `idea-plugin/build/distributions/`，详情见 [`idea-plugin/README.md`](idea-plugin/README.md)。

---

## 仿真边界说明

- 仅覆盖 **CPES 电票（`CdMedia=ME02`）**，不支持纸票。
- 协议层实现了 `CCM.005/006/007` 渠道会话、`CCM.013` 自签名 SM2 证书与 PKCS#7 签名验签、`PKM.001/003` 公钥登记与验签；**不包含**操作员 RBAC 权限管理、SM4 对称加密数字信封、生产 CA 证书信任链（CRL/OCSP）及硬件加密机（HSM）。
- 运行时业务参数（时间窗口、安全门禁开关、贸易背景校验档位、按渠道下行回调地址等）统一持久化在 `sim_runtime_parameter` 表，修改后即时生效。

---

## 延伸文档

- [设计文档总索引](设计文档/00_设计文档索引.md)（34 篇架构与端到端详细设计）
- [票据业务仿真模拟器需求规格说明书](票据业务仿真模拟器需求规格说明书.md)
- [新渠道接入与联调操作指南](新渠道接入与联调操作指南.md)
- [CPES Companion IDEA 插件说明](idea-plugin/README.md)
- [报文联调样例说明](postman-samples/README.md)
- [项目文档核验与 AI 交接指南](项目文档核验与AI交接指南.md)
- [项目开发进度与后续路线](项目开发进度与后续路线.md)
