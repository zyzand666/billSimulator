# CPES Companion — IntelliJ IDEA 联调插件

CPES 票据业务仿真模拟器官方配套 IntelliJ IDEA 插件（兼容 **IDEA 2022.1 ~ 2026.x**，JVM 11 字节码，业务工程可继续使用 JDK 1.8，支持纯内网离线分发与自动升级）。

## 1. 团队 1 分钟离线安装（零外网依赖）

1. 打开 IntelliJ IDEA → `Settings` → `Plugins` → 点击右上角 `⚙` → `Manage Plugin Repositories...`
2. 点击 `+` 填入内网仿真器私有仓库地址：
   ```text
   http://<内网仿真器IP>:8080/idea-plugin/updatePlugins.xml
   ```
3. 切回 `Marketplace` 标签页搜索 **CPES Companion** 点击 `Install`；后续发新版时 IDEA 自动弹窗一键升级。
4. （可选）也可直接下载 `cpes-companion-1.0.0.zip`，在 `⚙ → Install Plugin from Disk...` 离线安装。

## 2. 项目零配置共享（`.cpes-sim.json`）

在票据业务系统 Git 仓库根目录放入 `.cpes-sim.json`（个人覆盖可放 `.cpes-sim.local.json` 并加入 `.gitignore`）：

```json
{
  "simulatorUrl": "http://10.10.20.30:8080",
  "defaultChannelCode": "100596",
  "availableChannels": [
    { "code": "100596", "label": "联调渠道A" },
    { "code": "100597", "label": "测试渠道B" }
  ],
  "notifications": {
    "watchGlobalHighRisk": true,
    "watchChannelEvents": true
  },
  "dictionary": {
    "ignoreTokens": [],
    "customAliases": {}
  }
}
```

## 3. 已交付能力（v1.1.0）

- **原生 New UI 精装视觉体系**：全量采用抗锯齿圆角卡片、语义胶囊、1px 极细分割线与 IDEA 原生 XML/JSON 语法高亮查看器，顶部常驻与 Web 端同源的环境语义色带、业务日与本机路由接管状态。
- **编码与阅读增强**：Java + XML 默认行内中文翻译（码值、宽容报文号 `nes006`/`NES_006`、JAXB `@XmlElement` 与 DTO 驼峰字段/getter/setter）、跳过注释、超长自动截断、`Ctrl+Q` 全量同组枚举悬停、输入补全、状态栏 `CPES 译` 与 `Ctrl+Alt+Shift+C` 一键显隐。
- **代码行号旁 ⚡ 小闪电 & DTO 静态体检**：一键查官方 XSD 标准样例与必填字段速查、向当前渠道推送带真实 SM2 签名的合规模拟下行、对照官方 XSD 静态体检当前 JAXB DTO 缺失必填节点与 `<xs:sequence>` 顺序倒置。
- **无状态实时 XSD 预检、原生 Diff & 一键封 191B 真发**：编辑器/Debug 右键体检（支持点击报错 `[行:列]` 直接跳转源码、一键调起 IDEA 原生 Side-by-Side Diff 对比官方样例、以及一键自动刷新营业日 `MsgId` 封 191B 头发送到 `/exchange/inbound`）。
- **联调控制台（本机工作站分流 + 原地待办速批 + 断点重放）**：一键登记/接管/暂停本机工作站与血缘染色、票据包定向认领、原地同意/拒绝人工审批待办、一键切换全局自动应答、将任意历史下行改派重发到本机断点。
- **实景因果泳道 & Debug 深度透视 & 双击 Shift 主体速查**：Console / Debug 支持 30 位票号与 33 位 `MsgId` 双识别直达实景因果泳道（含协议阻断兜底）、Debug/编辑器右键拆解 `String`/`byte[]` 191B 报头 12 段校验表；双击 `Shift`（`CPES` 页签）直查已报备企业/机构/账号并生成参与方 XML 片段与合规 `MsgId`。
- **一键渠道接入体检 & 共享环境防背刺广播 & 内置网页**：一键核查 `CCM.013`/`CCM.005`/`PKM.003`/`CCM.014` 与回调 probe；SSE 实时推送切日/日终/门禁/默认应答/强退等变更（30 秒合并、一键静默 1 小时）。

## 4. 本机打包与发布到内网仿真器

```powershell
$env:JAVA_HOME = "D:\IntelliJ IDEA 2026.3\jbr"
cd idea-plugin
.\gradlew.bat buildPlugin --no-daemon
```

产物位于 `idea-plugin/build/distributions/cpes-companion-1.0.0.zip`，放入内网仿真器运行目录 `./idea-plugin-repo/` 即可自动生效。
