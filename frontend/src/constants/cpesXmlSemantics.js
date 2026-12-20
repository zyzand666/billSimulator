/**
 * CPES V1.4 完整 XML 标签中文词典、官方码表与智能词根合成翻译器。
 * 覆盖全站 59 个入站处理器、全部下行报文及 XSD 常见元素，杜绝“XML 报文节点”类空泛占位。
 */

export const CPES_XML_TAGS = {
  // ===== 根与通用控制 =====
  Document: { zh: "报文根节点", desc: "CPES 标准 XML 报文根元素" },
  MainBody: { zh: "报文主体", desc: "SM2 / PKCS#7 签名覆盖的核心业务区块" },
  MsgId: { zh: "报文标识组件", desc: "33 位报文唯一标识号与创建时间" },
  Id: { zh: "33 位报文标识号", desc: "6位渠道 + 9位参与者 + 8位日期 + 10位流水" },
  CreDtTm: { zh: "报文创建时间", desc: "ISO-8601 本地时间戳" },
  OrgnlMsgId: { zh: "原报文标识组件", desc: "指向所应答/撤销/转发/查复的原始报文" },
  OrgnlMsg: { zh: "原报文信息", desc: "关联原始报文的标识与类型" },
  MsgCode: { zh: "报文编号", desc: "标准 CPES 报文类型编号（如 NES.006.001）" },
  MsgCnts: { zh: "报文正文内容", desc: "自由格式报文正文文本" },
  ReqMsgInf: { zh: "嵌套原申请报文", desc: "CIM.003 业务转发中携带的原申请报文片段" },
  BizCtrlInf: { zh: "业务控制回执", desc: "票交所受理或处理的业务结果码与说明" },
  PrcCd: { zh: "处理结果码", desc: "9 位 CPES 处理码（附录 5）：第 3 位 I/W/O/S、第 4 位 0=成功 / 1-9=失败；常规成功为 <系统><节点>I000000（如 R0I000000），PKM.002 专属成功码为 F0I002000，错误码第 4 位须为 1-9（如 R0O100001、F0O100001）" },
  PrcMsg: { zh: "处理结果说明", desc: "受理成功或被拒收的具体原因描述" },
  PrcSts: { zh: "处理状态", desc: "系统受理或业务执行状态" },
  StsInf: { zh: "状态信息", desc: "业务或系统状态变更详情" },
  SysStsInf: { zh: "系统状态信息", desc: "票交所营业日与运行阶段切换信息" },
  CurSysSts: { zh: "当前系统状态", desc: "SS00 日间营业阶段 / SS01 日终批处理阶段" },
  OrgnlSysSts: { zh: "原系统状态", desc: "切换前的票交所系统运行阶段" },
  OrgnlSysDt: { zh: "原系统营业日", desc: "切日之前的业务日期" },
  SysDt: { zh: "票交所营业日", desc: "当前票交所系统业务日期" },
  SysSts: { zh: "系统运行阶段", desc: "SS00 日间营业 / SS01 日终阶段" },
  Dt: { zh: "业务日期", desc: "业务申请、签收或生效日期" },
  DtInf: { zh: "日期信息", desc: "营业日历或期限日期条目" },
  HldyMk: { zh: "节假日标志", desc: "标记指定日期为营业日或法定节假日" },
  CmonDt: { zh: "公共基础数据", desc: "CCM.002 下发的公共参数条目" },
  CmonDtClss: { zh: "公共数据大类", desc: "公共基础数据分类编号" },
  CmonDtCd: { zh: "公共数据代码", desc: "具体参数代码（如 CDS00021）" },
  CmonDtTp: { zh: "公共数据类型", desc: "参数值数据类型（如 CT01）" },
  CmonDtVal: { zh: "公共数据取值", desc: "变更后的参数配置值" },
  FctvTp: { zh: "生效类型", desc: "FT00 当日立即生效 / FT01 指定日期生效" },
  FctvDt: { zh: "生效日期", desc: "公共数据或日历参数生效日期" },
  IfctvDt: { zh: "失效日期", desc: "参数或账户有效截止日期" },
  AltrnTp: { zh: "变更类型", desc: "信息维护或状态变更类型代码" },
  AltrnTm: { zh: "变更时间", desc: "票据或主数据状态变更时间戳" },
  ChgCtgy: { zh: "变更类别", desc: "主数据或票据信息变更大类" },
  SubChgCtgy: { zh: "变更子类别", desc: "变更明细子类代码" },
  ActnTp: { zh: "操作类型", desc: "申请或通知的具体动作类型" },
  OprTp: { zh: "维护操作类型", desc: "OT01 新增 / OT02 修改 / OT03 删除 / OT04 补充" },
  MdfTp: { zh: "修改类型", desc: "基础数据或报价维护变更类型" },
  TpMk: { zh: "登录退出标识", desc: "TM00 渠道登录 / TM01 渠道退出" },
  MbrId: { zh: "渠道成员代码", desc: "6 位业务办理渠道代码" },
  AppBrId: { zh: "业务办理渠道号", desc: "发起该笔业务的 6 位渠道代码" },
  BrId: { zh: "机构参与者代码", desc: "9 位金融机构参与者编码" },
  CurBrId: { zh: "当前机构代码", desc: "当前持有或操作该业务的 9 位机构代码" },
  OrgnlBrId: { zh: "原机构代码", desc: "原始发起方 9 位机构代码" },
  MainBrId: { zh: "主机构代码", desc: "法人或总行级 9 位机构代码" },
  OpenBrId: { zh: "开户机构代码", desc: "账户开立机构参与者代码" },
  PtcptId: { zh: "直接参与者代码", desc: "9 位直连金融机构参与者编码" },
  PtcptNm: { zh: "参与者名称", desc: "金融机构或企业全称" },
  PtcptTp: { zh: "参与者类型", desc: "直接参与者或非直接参与者分类" },
  RrIdRel: { zh: "承接关系映射", desc: "原接入机构与当前承接渠道映射" },

  // ===== 票据基础与状态 =====
  CdInf: { zh: "票据基础信息", desc: "票据包号、子票区间、种类、票面金额与到期日" },
  DraftBasicInf: { zh: "票据基本信息", desc: "票据正面要素摘要（包号/区间/金额/日期）" },
  DraftInf: { zh: "票据详细信息", desc: "CIM.025 返回的完整票面与权属主体信息" },
  DraftStatusInf: { zh: "票据状态信息", desc: "票据当前状态、流通标志与风险状态" },
  DraftHistInf: { zh: "票据历史信息", desc: "票据历史行为流转记录集合" },
  DrftStsAltrnInf: { zh: "票据状态变更", desc: "CIM.018 票据信息变更通知主节点" },
  BillInf: { zh: "票据要素信息", desc: "交易或清算关联的单张票据信息" },
  Bill: { zh: "票据清单项", desc: "批量业务或交易报价中的单笔票据条目" },
  Blist: { zh: "票据清单列表", desc: "交易报价/成交/再贴现包含的票据集合" },
  AddBlist: { zh: "增补票据清单", desc: "意向询价或修改报价时新增的票据列表" },
  DelBlist: { zh: "剔除票据清单", desc: "修改报价时移除的票据列表" },
  CdNo: { zh: "30 位票据包号", desc: "1位类型 + 12位行号 + 8位出票日 + 8位流水 + 1位校验" },
  CdRange: { zh: "子票区间", desc: "等分化起止序号（每 1 单位 = 0.01 元）" },
  RecRange: { zh: "处理/追索子票区间", desc: "追索范围或本次业务覆盖的子票起止区间" },
  CdType: { zh: "票据种类", desc: "AC01 银票/财票，AC02 商票" },
  CdMedia: { zh: "票据介质", desc: "ME02 表示 CPES 电子票据" },
  CdAmt: { zh: "票据金额", desc: "票据包或当前子票区间的票面金额" },
  StdAmt: { zh: "标准金额", desc: "CPES 等分化最小单位，固定为 0.01 CNY" },
  IssDt: { zh: "出票日期", desc: "电子汇票签发日期" },
  DueDt: { zh: "汇票到期日", desc: "电子汇票法定到期兑付日" },
  DueDtB: { zh: "到期日起", desc: "询价或筛选条件中的到期日下限" },
  DueDtE: { zh: "到期日止", desc: "询价或筛选条件中的到期日上限" },
  MatDt: { zh: "回购/票据到期日", desc: "回购远端结算日或票据到期日" },
  BnedMtmrk: { zh: "不得转让标记", desc: "EM00 可再转让 / EM01 不得转让" },
  BnedMtmrkInf: { zh: "不得转让信息", desc: "包含不得转让标记的复合节点" },
  CdSplit: { zh: "分包流转标识", desc: "1 允许拆包流转 / 0 不可拆包" },
  CdSource: { zh: "票据来源", desc: "CS01 金融机构直连 / CS02 供应链平台" },
  CdStatus: { zh: "票据状态", desc: "官方 6 类票据状态（已出票/已承兑/已收票/已到期/已终止/已结清）" },
  CdSts: { zh: "票据状态", desc: "官方 6 类生命周期状态码" },
  CdTransFlag: { zh: "流通标志", desc: "官方 9 类流通状态（可流通/处理中/已质押/追索中等）" },
  CrcSts: { zh: "流通标志", desc: "官方 9 类票据流通状态标志" },
  RiskStatus: { zh: "风险状态", desc: "RS00 非风险票据，RS01–RS06 为止付/冻结/争议等" },
  RskSts: { zh: "风险状态", desc: "RS00 正常，其余为挂失/冻结/公示催告等" },
  UcondlConsgnmtMrk: { zh: "无条件委托付款标志", desc: "出票/承兑/托收无条件付款承诺标识" },
  AutoSend: { zh: "自动发起标识", desc: "是否由系统到期自动触发提示付款" },

  // ===== 票据行为参与主体与账户 =====
  DwrInf: { zh: "出票人信息", desc: "票据出票企业或机构主体信息" },
  DwrName: { zh: "出票人名称", desc: "出票企业或机构全称" },
  AcptPsnInf: { zh: "承兑人信息", desc: "承兑银行、财务公司或商票承兑企业信息" },
  AcptCfmInf: { zh: "承兑确认信息", desc: "承兑人开户行付款确认相关要素" },
  PyeeInf: { zh: "收款人信息", desc: "出票首手收款主体信息" },
  HldrInf: { zh: "当前持票人信息", desc: "票据当前合法权属持有方" },
  AplPsnInf: { zh: "业务申请人信息", desc: "本次业务或撤销申请的发起主体" },
  RlvBnkInf: { zh: "承兑人开户行信息", desc: "付款行/承兑行机构参与者" },
  DsctBnkInf: { zh: "贴现行信息", desc: "办理贴现业务的金融机构信息" },
  DsctInInf: { zh: "贴入人信息", desc: "贴现资金提供方（贴现金融机构）" },
  DsctOutInf: { zh: "贴出人信息", desc: "发起贴现的持票企业或机构" },
  BedInf: { zh: "背书人信息", desc: "发起背书转让的当前持票主体" },
  BBedInf: { zh: "被背书人信息", desc: "接收背书转让的受让主体" },
  PlgorInf: { zh: "出质人信息", desc: "发起票据质押的持票主体" },
  PlgePsnInf: { zh: "质权人信息", desc: "接受票据质押或发起解质押的质权主体" },
  PlgeInf: { zh: "质押业务信息", desc: "质押或质押解除核心要素" },
  GrntInf: { zh: "保证人信息", desc: "提供票据保证的保证主体信息" },
  WrntInf: { zh: "被保证人信息", desc: "接受保证的票据责任方" },
  CdtGrntInf: { zh: "增信信息", desc: "保证增信行及增信业务明细" },
  CdtPsnInf: { zh: "增信人信息", desc: "提供保证增信的金融机构" },
  BCdtPsnInf: { zh: "被增信人信息", desc: "接受保证增信的主体" },
  PstPsnInf: { zh: "提示付款人信息", desc: "发起到期提示付款的持票主体" },
  RecorInf: { zh: "追索人信息", desc: "行使追索权的持票人或再追索人" },
  RecerInf: { zh: "被追索人信息", desc: "收到追索通知的前手连带责任人" },
  SgnPsnInf: { zh: "签收/应答人信息", desc: "对转发业务执行签收或拒签的应答主体" },
  RspnrInf: { zh: "应答方信息", desc: "查复或业务应答接收/响应主体" },
  RspnrInfs: { zh: "应答方集合", desc: "多个被追索人或应答方列表" },
  Rspnr: { zh: "查复方", desc: "CCM.010 业务查复发起渠道/机构" },
  Qryr: { zh: "查询方", desc: "CCM.009 业务查询发起渠道/机构" },
  Sndr: { zh: "发送方", desc: "自由格式或点对点报文发送主体" },
  Rcvr: { zh: "接收方", desc: "自由格式或点对点报文接收主体" },
  CxlPropsr: { zh: "撤销申请人", desc: "发起 CIM.002 通用撤销的申请方" },
  BusiRlnPsnInf: { zh: "业务关系人信息", desc: "通用业务通知关联的参与主体" },
  PsnInf: { zh: "主体基础信息", desc: "参与主体的名称、识别码与账户集合" },
  DrtPtcptInf: { zh: "直接参与者信息", desc: "直连金融机构 9 位编码与账户组件" },
  NoDrtPtcptInf: { zh: "非直接参与者信息", desc: "企业名称、统一社会信用代码与票据/银行账户" },
  Name: { zh: "主体名称", desc: "企业或金融机构法定全称" },
  SocCode: { zh: "统一社会信用代码", desc: "18 位企业统一社会信用代码或识别号" },
  DistTp: { zh: "主体识别类型", desc: "识别代码类别（如统一社会信用代码）" },
  Acct: { zh: "账号", desc: "票据账户号或银行结算账号" },
  AcctInf: { zh: "账户信息", desc: "账户账号、户名与开户行号组件" },
  AcctNo: { zh: "银行/票据账号", desc: "资金结算账号或电票业务账号" },
  AcctName: { zh: "账户名称", desc: "银行结算账户或票据账户户名" },
  AcctNm: { zh: "账户户名", desc: "资金账户或票据账户开户名称" },
  AcctSvcr: { zh: "开户行行号", desc: "12 位现代化支付系统行号" },
  AcctType: { zh: "账户类型", desc: "账户性质分类代码" },
  AcctSts: { zh: "账户状态", desc: "账户生效/注销等状态码" },
  AcctFctvDt: { zh: "账户生效日期", desc: "报备账户开始生效日期" },
  AcctDueDt: { zh: "账户有效期至", desc: "报备账户有效截止日期" },
  CdAcctInf: { zh: "票据账户信息", desc: "企业电票业务托管账号与名称" },
  CdAcctNo: { zh: "票据账号", desc: "企业在接入机构的电票账户编号" },
  BrAcctInf: { zh: "银行结算账户信息", desc: "清算收付款银行账号与开户行号" },
  BrAcctSvcr: { zh: "结算账户开户行", desc: "12 位结算行支付系统行号" },
  BrAcctNm: { zh: "结算账户户名", desc: "银行资金账户户名" },
  BrAcctId: { zh: "结算账户账号", desc: "银行资金结算账号" },
  AcctAgentInf: { zh: "账户经办人信息", desc: "账户报备经办人姓名、证件与电话" },
  AcctGrantInfs: { zh: "账户授权信息", desc: "票据/资金账户业务授权明细" },

  // ===== 业务明细、应答、贴现、清算与通知 =====
  BusiInf: { zh: "业务明细信息", desc: "当前票据行为的申请日期、金额、清算等核心参数" },
  BusiCategory: { zh: "业务分类代码", desc: "如 BC08 买断贴现 / BC09 回购贴现 / BC14 拒付追索" },
  BusiType: { zh: "业务类型", desc: "交易或通知所属业务类型码（BT01-03 / RBT01-02）" },
  BusiNo: { zh: "业务编号", desc: "单笔业务唯一流水编号" },
  ApplyInf: { zh: "申请信息", desc: "业务或再贴现申请主体参数" },
  ApplyAppInf: { zh: "申请附加信息", desc: "申请补充参数与渠道要素" },
  ApprInf: { zh: "审批信息", desc: "人行或对手行审批意见与结果" },
  AnsInf: { zh: "应答信息", desc: "业务签收/拒签或查询应答详情" },
  SgnUpInf: { zh: "签收应答信息", desc: "CIM.004 签收标识、拒签码与结算结果" },
  SgnUpMk: { zh: "签收标识", desc: "SU00 同意签收 / SU01 拒绝签收 / SU02 清分失败" },
  SgnUpCode: { zh: "拒签/清分原因码", desc: "拒签或清分失败标准代码" },
  SgntrMk: { zh: "签章标记组件", desc: "代理签名标识与电子签章扩展" },
  PrxySgntr: { zh: "代理签名标记", desc: "PS00 非代理签名 / PS01 代理签名" },
  SettleInf: { zh: "清算信息", desc: "结算方式、清算类型与实付金额" },
  StlInf: { zh: "结算信息", desc: "资金清算方式与结算结果详情" },
  StlRstInf: { zh: "清算结果信息", desc: "CAS.001 资金清算状态与交割指令号" },
  StlRlt: { zh: "清算结果", desc: "R20 清算成功 / R21 清算失败" },
  StlRst: { zh: "结算结果", desc: "业务结算最终结果状态" },
  StlFailRsn: { zh: "清算失败原因", desc: "DVP 资金扣划失败的具体原因" },
  StlMd: { zh: "结算方式", desc: "ST01 线上清算 DVP / ST02 线下清算 FOP" },
  SetMode: { zh: "结算方式", desc: "ST01 线上 DVP / ST02 线下 FOP" },
  ClearMode: { zh: "清算模式", desc: "线上/线下或净额/全额清算模式" },
  ClrTp: { zh: "清算类型", desc: "CT01 线上清算 / CT02 线下清算" },
  ClrRsn: { zh: "清退/清算原因", desc: "日终未应答清退或清算处理说明" },
  ClrDt: { zh: "清算日期", desc: "资金实际交割清算日期" },
  ClrNo: { zh: "清算编号", desc: "资金清算批次或流水号" },
  DlvOrderNo: { zh: "清算交割指令号", desc: "票交所 DVP 资金交割指令流水号" },
  SetSpeed: { zh: "清算速度", desc: "TS01 T+0 / TS02 T+1 / TS03 远期" },
  ClrSpd: { zh: "清算速度", desc: "T+0 或 T+1 清算交割速度" },
  SetDate: { zh: "首期结算日", desc: "买断结算日或回购首期交割日" },
  SetDate2: { zh: "到期结算日", desc: "回购远端到期交割日" },
  SetTime: { zh: "结算时间", desc: "资金交割完成时间戳" },
  SetAmt: { zh: "首期结算金额", desc: "买断实付金额或回购首期结算金额" },
  SetAmt2: { zh: "到期结算金额", desc: "回购到期归还/返还结算金额" },
  StlAmt: { zh: "结算金额", desc: "实际清算划付金额" },
  PayInt: { zh: "应付利息", desc: "按年利率与计息天数核算的应付利息" },
  PayInt2: { zh: "到期应付利息", desc: "买断式回购远端计息利息" },
  BuyAmt: { zh: "成交/回购本金", desc: "回购融资本金或交易票面总额" },
  SumAmt: { zh: "票面总金额", desc: "报价或批量清单内所有票据金额合计" },
  SumNum: { zh: "票据总张数", desc: "清单包含的票据包/子票笔数" },
  DrftNm: { zh: "票据张数", desc: "单笔交易或汇总包含的票据数量" },
  TxnAmt: { zh: "交易金额", desc: "当前票据行为的交易本金金额" },
  DsctInt: { zh: "贴现利息", desc: "贴现实扣利息金额" },
  DsctRt: { zh: "贴现年利率", desc: "小数形式年化贴现利率（如 0.02 = 2%）" },
  DsctRate: { zh: "贴现年利率", desc: "小数形式年化贴现利率" },
  DsctDt: { zh: "贴现日期", desc: "贴现业务办理日期" },
  DsctBBOpenDt: { zh: "赎回开放日", desc: "回购式贴现允许开始赎回的日期" },
  DsctBBDueDt: { zh: "赎回截止日", desc: "回购式贴现最晚赎回截止日期" },
  DsctBBRt: { zh: "回购贴现利率", desc: "回购式贴现赎回利率" },
  DsctBBInt: { zh: "回购贴现利息", desc: "回购式贴现赎回利息" },
  PayInf: { zh: "付款信息", desc: "提示付款或主动付款业务明细" },
  Paycfm: { zh: "付款确认标志", desc: "承兑人开户行付款确认标识" },
  RecInf: { zh: "追索信息", desc: "追索通知或追索同意清偿核心要素" },
  NtInf: { zh: "通知内容信息", desc: "CIM.018 / CIM.019 通用通知正文" },
  NtType: { zh: "通知场景类型", desc: "AR01–AR15 / NT01–NT12 场景码" },
  HistoryInf: { zh: "历史流转行为链", desc: "CIM.025 返回的票据全生命周期历史行为" },
  EndorTp: { zh: "历史行为类型", desc: "票据流转链中的行为编码（如 ET05 贴现 / ET18 托收）" },
  BillBeh: { zh: "票据行为类型", desc: "贸易背景或历史链路对应的行为分类" },
  BillBehSeq: { zh: "票据行为流水号", desc: "区分同一票据多次背书等行为的序号" },
  ExtInfs: { zh: "扩展属性集合", desc: "报文自定义扩展键值对列表" },
  ExtInf: { zh: "单条扩展属性", desc: "扩展键名（Name）与键值（Value）" },
  Value: { zh: "扩展属性值", desc: "扩展项或公共参数具体取值" },
  Note: { zh: "备注说明", desc: "业务附言、审批意见或退回说明" },
  Note1: { zh: "附加备注 1", desc: "通知或业务明细第一栏备注" },
  Note2: { zh: "附加备注 2", desc: "通知或业务明细第二栏备注" },
  Notes: { zh: "备注信息", desc: "交易报价或申请附言" },
  Rsn: { zh: "原因说明", desc: "撤销、拒签、止付或终止理由" },
  RjctRsn: { zh: "拒绝原因", desc: "对手方或人行拒收理由" },
  DshnrRsn: { zh: "拒付理由", desc: "承兑人拒绝付款原因说明" },
  StpDt: { zh: "止付/冻结日期", desc: "司法冻结或挂失止付生效日期" },
  StpRlvDt: { zh: "解冻/解除止付日", desc: "解除冻结或止付的日期" },

  // ===== 票据交易（CES.001–037） =====
  QuoteInf: { zh: "报价汇总信息", desc: "对话/点击/匿名报价的核心定价与状态" },
  QuoteFctInf: { zh: "报价要素信息", desc: "利率、期限、清算速度与结算金额" },
  QuoteId: { zh: "报价编号", desc: "交易报价全局唯一业务编号" },
  QuoteRelId: { zh: "关联报价编号", desc: "修改报价或应答指向的原报价号" },
  QuoteOp: { zh: "报价操作类型", desc: "0 新发起报价 / 1 议价修改" },
  QuoteSta: { zh: "报价状态", desc: "点击或匿名报价当前状态（如 OS01/OS02/AQS04）" },
  QuoteTime: { zh: "报价时间", desc: "报价提交或转发时间戳" },
  ModTimes: { zh: "议价修改次数", desc: "买卖双方对话报价累计改价次数" },
  DealInf: { zh: "成交单信息", desc: "交易达成后的成交金额、利率与交割明细" },
  DealDetail: { zh: "成交明细项", desc: "成交单内单笔子票或分笔成交记录" },
  SubDeal: { zh: "部分成交子单", desc: "点击成交部分响应生成的子成交记录" },
  DealId: { zh: "成交单编号", desc: "交易成交后票交所签发的唯一成交号" },
  DealSta: { zh: "成交状态", desc: "成交单清算或终态标识（如 DS05）" },
  DealTime: { zh: "成交时间", desc: "交易撮合或确认成交时间戳" },
  ReqInf: { zh: "询价/请求信息", desc: "意向询价或再贴现/点击请求基础信息" },
  ReqFctInf: { zh: "询价要素信息", desc: "询价方向、金额、利率区间与期限条件" },
  IoiReqInf: { zh: "意向询价信息", desc: "CES.013–019 意向询价主节点" },
  ReqId: { zh: "请求/询价编号", desc: "意向询价或请求单唯一编号" },
  ReqTime: { zh: "请求时间", desc: "询价或请求发起时间" },
  RefInf: { zh: "终止/拒绝信息", desc: "报价终止指令与终止原因" },
  RecCmd: { zh: "报价应答指令", desc: "0 同意成交 / 1 拒绝终止" },
  RefCmd: { zh: "终止原因指令", desc: "0 手工终止 / 1 日终超时终止" },
  TrdDir: { zh: "交易方向", desc: "TDD01 买入 / TDD02 卖出 / CRD01 逆回购 / CRD02 正回购" },
  TrdType: { zh: "交易方式", desc: "TT01 询价 / TT02 匿名点击 / TT03 点击成交" },
  TrdScope: { zh: "交易对手范围", desc: "点击成交允许应答的机构范围限制" },
  TrdRate: { zh: "首期交易利率", desc: "小数形式年化利率（如 0.0235 = 2.35%）" },
  TrdRate2: { zh: "到期交易利率", desc: "买断式回购远端年化利率" },
  YieldRate: { zh: "到期收益率", desc: "换算年化实际收益率" },
  TenorCode: { zh: "期限品种代码", desc: "TM000..TM360 标准化期限档位" },
  TenorDays: { zh: "回购/交易期限", desc: "交易或回购实际占款天数" },
  TenorDays2: { zh: "远端剩余期限", desc: "买断式回购远端剩余计息天数" },
  TenorDaysB: { zh: "期限下限（天）", desc: "意向询价筛选的最短剩余期限" },
  TenorDaysE: { zh: "期限上限（天）", desc: "意向询价筛选的最长剩余期限" },
  TenorAvDays: { zh: "加权平均期限", desc: "多张票据按金额加权的平均剩余天数" },
  MinTenorDays: { zh: "最小剩余期限", desc: "询价条件最小天数" },
  MaxTenorDays: { zh: "最大剩余期限", desc: "询价条件最大天数" },
  MinCdAmt: { zh: "最小单张金额", desc: "询价条件最小票面金额" },
  SendRange: { zh: "发送范围标志", desc: "0 指定对手机构 / 1 全市场广播" },
  SndList: { zh: "定向发送清单", desc: "SendRange=0 时的目标机构列表" },
  RqBrInf: { zh: "本方机构信息", desc: "发起报价或申请的机构、产品与交易员信息" },
  CpBrInf: { zh: "对手机构信息", desc: "对手方机构、产品与交易员信息" },
  RqInf: { zh: "发起方信息", desc: "报价/询价发起机构与经办人" },
  CpInf: { zh: "对手方信息", desc: "报价/询价对手机构与经办人" },
  SlfInf: { zh: "本方信息", desc: "成交单中本方机构与账户信息" },
  ReqBranch: { zh: "发起机构代码", desc: "9 位发起金融机构参与者代码" },
  CpBranch: { zh: "对手机构代码", desc: "9 位对手金融机构参与者代码" },
  RecBranch: { zh: "应答机构代码", desc: "9 位应答方机构参与者代码" },
  ReqUser: { zh: "发起交易员", desc: "发起报价/询价的交易员标识" },
  CpUser: { zh: "对手交易员", desc: "对手方交易员标识" },
  RecUser: { zh: "应答交易员", desc: "点击或对话报价应答操作员" },
  UsrId: { zh: "交易员/操作员 ID", desc: "机构内部经办或交易员编码" },
  ComfirmUsrId: { zh: "复核确认员 ID", desc: "交易复核确认人员编码" },
  ApplyId: { zh: "再贴现申请编号", desc: "再贴现申请全局唯一流水号" },
  ApplyRelId: { zh: "再贴现关联编号", desc: "人行退回修改或作废指向的原申请编号" },
  BrAuthList: { zh: "再贴现授信清单", desc: "CES.026 人行下发的授信额度条目集合" },
  BrAuth: { zh: "再贴现授信项", desc: "单条人行再贴现授信类型与额度" },
  BrAuthType: { zh: "授信控制类型", desc: "2 累计余额上限 / 3 月度发生额上限" },
  BrAuthAmt: { zh: "授信额度金额", desc: "人行核准的再贴现可用额度" },
  AcceptType: { zh: "承兑人类别", desc: "交易筛选条件中的承兑人信用类型" },
  AcptbhType: { zh: "承兑行类别", desc: "国股/城商/农商/财司等承兑行分类" },
  CreditType: { zh: "信用主体类型", desc: "匿名点击或询价限定的信用等级类别" },
  TradeCpType: { zh: "交易对手类别", desc: "对手方金融机构类型" },
  SelType: { zh: "挑票方式", desc: "质押回购选票规则（如 CSM01）" },
  IsAno: { zh: "是否匿名标识", desc: "标记交易是否为匿名撮合" },
  IsGr: { zh: "是否绿色票据", desc: "绿色金融再贴现/交易专项标识" },
  IsTech: { zh: "是否科创票据", desc: "科创金融再贴现专项标识" },

  // ===== 贸易信息（CIM.031–033） =====
  RgstInf: { zh: "贸易登记信息", desc: "CIM.031 贸易背景登记主节点" },
  RgstType: { zh: "登记行为类型", desc: "BB01 出票贸易背景 / BB02 背书贸易背景" },
  PayCorpInf: { zh: "买方企业信息", desc: "贸易背景中的付款/采购企业主体" },
  RcvCorpInf: { zh: "卖方企业信息", desc: "贸易背景中的收款/销售企业主体" },
  ContInf: { zh: "合同明细信息", desc: "贸易合同编号、金额、签订日期与贸易方式" },
  ContNo: { zh: "合同编号", desc: "基础贸易合同唯一编号" },
  ContAmt: { zh: "合同金额", desc: "贸易合同约定总金额" },
  ContTraMod: { zh: "贸易方式", desc: "货物贸易/服务贸易等贸易模式代码" },
  InvInf: { zh: "发票明细信息", desc: "增值税发票代码、号码、金额与复用次数" },
  InvCd: { zh: "发票代码", desc: "税务发票代码" },
  InvNum: { zh: "发票号码", desc: "税务发票号码" },
  InvAmt: { zh: "发票含税金额", desc: "发票价税合计金额" },
  InvDt: { zh: "开票日期", desc: "增值税发票开具日期" },
  UsedTimes: { zh: "发票复用次数", desc: "该发票已被票据贸易背景引用的累计次数" },
  OthVouInf: { zh: "其他凭证信息", desc: "除合同发票外的其他贸易佐证凭证" },
  OthVouNo: { zh: "其他凭证编号", desc: "佐证单据编号" },
  AttInfs: { zh: "附件列表", desc: "贸易背景或主体报备上传的附件集合" },
  AttInf: { zh: "单条附件信息", desc: "附件批次号、类型与文件标识" },
  AttInfCol: { zh: "附件集合容器", desc: "贸易或主体关联的附件组" },
  AttBtNo: { zh: "附件批次号", desc: "影像平台或附件上传批次号" },
  AttType: { zh: "附件类型", desc: "证照、合同、发票或凭证附件类别" },
  BtNoInf: { zh: "批次号信息", desc: "影像/附件批次编号条目" },
  BtNo: { zh: "影像批次号", desc: "文件或影像批次编号" },
  IsVeriFic: { zh: "供应链核验标志", desc: "贸易背景是否已通过供应链核验" },

  // ===== 主体、接入点、安全与公共控制（MEM / PAM / PKM / CCM） =====
  MaintInf: { zh: "主数据维护信息", desc: "MEM.006/007 机构或企业信息维护主节点" },
  BrInfElmt: { zh: "机构参与者要素", desc: "金融机构编码、名称、类别、状态与权限" },
  MbrInfElmt: { zh: "渠道成员要素", desc: "业务办理渠道基础属性与运行状态" },
  TrdrInfElmt: { zh: "交易员信息要素", desc: "机构交易员编号、姓名、角色与状态" },
  SbstitnInfElmt: { zh: "承接关系要素", desc: "机构与业务办理渠道的承接映射" },
  CorpBasicInfs: { zh: "企业基础信息", desc: "企业名称、社会信用代码、法人、规模与行业" },
  CorpAcctInfs: { zh: "企业账户集合", desc: "企业报备的票据账户与银行结算账户列表" },
  CorpAcctInf: { zh: "企业单条账户", desc: "单个票据账户或结算账户明细" },
  CorpAttr: { zh: "企业属性信息", desc: "行业分类、企业规模与性质" },
  CorpProp: { zh: "企业性质", desc: "国企/民企/外资等经济性质代码" },
  CorpScale: { zh: "企业规模", desc: "大/中/小/微型企业规模代码" },
  CorpTp: { zh: "企业类别", desc: "企业主体分类代码" },
  CorpRep: { zh: "法定代表人", desc: "企业法定代表人姓名" },
  CorpCdtRatgsInf: { zh: "企业信用评级", desc: "企业外部主体评级与到期日" },
  CdtRatgs: { zh: "信用评级等级", desc: "如 AAA / AA+ 信用等级" },
  RatgDueDt: { zh: "评级到期日", desc: "信用评级有效截止日期" },
  RatgSub: { zh: "评级机构", desc: "出具信用评级的机构名称" },
  IndCls: { zh: "行业分类", desc: "国民经济行业分类代码" },
  RegCap: { zh: "注册资本", desc: "企业工商注册资本金额" },
  FullNmZh: { zh: "中文全称", desc: "机构或企业法定中文全称" },
  ShrtNmZh: { zh: "中文简称", desc: "机构或企业中文简称" },
  FullNmEn: { zh: "英文全称", desc: "机构英文全称" },
  BrTp: { zh: "机构类型", desc: "金融机构大类代码" },
  BrClss: { zh: "机构细分类型", desc: "商业银行/财务公司等细分代码" },
  BrCorpClss: { zh: "法人属性", desc: "总行/分行/法人机构代码" },
  BrLv: { zh: "机构级别", desc: "机构层级编码" },
  BrSts: { zh: "机构状态", desc: "ST01 正常 / ST02 冻结 / ST03 注销" },
  BrCd: { zh: "机构业务编码", desc: "21 位金融机构规范业务编码" },
  MbrNm: { zh: "渠道名称", desc: "业务办理渠道中文名称" },
  MbrTp: { zh: "渠道类型", desc: "直连/代理等业务办理渠道分类" },
  MbrSts: { zh: "渠道状态", desc: "渠道生效或故障状态" },
  MbrAcctSvcr: { zh: "渠道大额行号", desc: "渠道关联的 12 位支付系统行号" },
  PrCd: { zh: "省份代码", desc: "行政区划省份代码（如 31 上海）" },
  CityCd: { zh: "城市代码", desc: "行政区划城市代码" },
  Addr: { zh: "联系地址", desc: "企业或机构注册/办公地址" },
  Tel: { zh: "联系电话", desc: "机构或企业固定电话" },
  Cel: { zh: "联系手机", desc: "联系人手机号码" },
  Email: { zh: "电子邮箱", desc: "联系人电子邮箱" },
  ZpCd: { zh: "邮政编码", desc: "通信地址邮编" },
  Attn: { zh: "联系人", desc: "机构或企业业务联系人姓名" },
  SettleConfirm: { zh: "ECDS 线上清算权限", desc: "财务公司等机构的线上清算确认权限" },
  AcmtAcctInfo: { zh: "接入点账户信息", desc: "PAM 接入点关联账户与状态" },
  AcmtBizInfo: { zh: "接入点业务信息", desc: "PAM.001–004 接入点开通/变更/注销要素" },
  AcmtOperTp: { zh: "接入点操作类型", desc: "接入点申请、变更或注销类型" },
  AcmtAcctTp: { zh: "接入点账户类别", desc: "接入点资金/业务账户分类" },
  CertNtfctnInf: { zh: "数字证书变更通知", desc: "CCM.013 证书绑定（CC00）或撤销（CC02）详情" },
  BizQryInf: { zh: "业务查询书信息", desc: "CCM.009 渠道间查询书编号、日期与内容" },
  BizRspnInf: { zh: "业务查复书信息", desc: "CCM.010 渠道间查复书编号、日期与内容" },
  QryId: { zh: "查询书编号", desc: "渠道当日唯一的查询书流水号" },
  RspnId: { zh: "查复书编号", desc: "渠道当日唯一的查复书流水号" },
  QryDt: { zh: "查询日期", desc: "查询书发起营业日" },
  RspnDt: { zh: "查复日期", desc: "查复书回复营业日" },
  QryType: { zh: "查询类型", desc: "CIM.024（CQT01/CQT03）或主体查询类别" },
  CdtQryRspn: { zh: "授信/信用查询应答", desc: "信用信息查询返回明细" },
  CdtInfType: { zh: "信用信息类别", desc: "查询或披露的信用指标类型" },
  CdtAmt: { zh: "授信/信用金额", desc: "授信或承兑信用额度金额" },
  CPEPk: { zh: "票交所系统加密公钥", desc: "PKM.002/004 下发的 SM2 DER 十六进制公钥" },
  PukCpeEnc: { zh: "系统 SM2 加密公钥", desc: "票交所 SM2 加密公钥内容" },
  MbrPk: { zh: "渠道成员公钥", desc: "PKM.003 渠道登记的 SM2 加密/签名公钥" },
  PtcptSgntr: { zh: "参与方数字签名", desc: "渠道侧 SM2 / PKCS#7 签名（覆盖 MainBody）" },
  CdesSgntr: { zh: "票交所数字签名", desc: "票交所系统 SM2 / SM3 签名（覆盖 MainBody）" },
  Cert: { zh: "X.509 SM2 数字证书", desc: "Base64 编码的数字证书原文" },
  FileCntt: { zh: "附件 Base64 内容", desc: "自由格式报文或凭证附件二进制内容" },
  FileName: { zh: "附件文件名", desc: "上传附件原始名称" },
  FileSuffix: { zh: "附件扩展名", desc: "4 字符内附件后缀（如 pdf / zip）" },
  FileType: { zh: "文件类型", desc: "日终或附件文件分类" },
  NdInf: { zh: "节点信息", desc: "网络节点或系统接入节点信息" },
  PrtPtInfs: { zh: "接入点集合", desc: "渠道下挂接入点列表" },
  PrtPtInf: { zh: "单条接入点信息", desc: "单个接入点编码与状态" },
  BusiQry: { zh: "业务查询条件", desc: "通用业务或主数据查询条件节点" },
  BusiItem: { zh: "业务条目", desc: "单条业务明细项" },
  BusiValue: { zh: "业务取值", desc: "业务项对应数值或代码" },
  RgtType: { zh: "权属/登记类型", desc: "业务登记或权属分类" },
  DrAcg: { zh: "借贷/收付方向", desc: "资金清算借贷方向标识" },
  RegAcctSts: { zh: "登记账户状态", desc: "报备账户登记状态" },
  TxAcctSts: { zh: "交易账户状态", desc: "交易资金账户状态" },
  UsrNm: { zh: "操作员姓名", desc: "交易员或经办人中文姓名" },
  UsrRole: { zh: "操作员角色", desc: "交易员/复核员/管理员角色" },
  UsrSts: { zh: "操作员状态", desc: "正常/停用/注销状态" },
  UsrTp: { zh: "操作员类型", desc: "操作员业务分类" },
  ProdBegDt: { zh: "产品生效日期", desc: "金融产品开始有效日期" },
  ProdEndDt: { zh: "产品到期日期", desc: "金融产品有效截止日期" },
  ProductId: { zh: "产品代码", desc: "资管/非法人产品唯一编号" },
  CpProductId: { zh: "对手方产品代码", desc: "对手方资管产品编号" },
  RecProductId: { zh: "应答方产品代码", desc: "应答方资管产品编号" },
  FxCd: { zh: "传真号码", desc: "机构传真联系号码" },
  LglPrsn: { zh: "法人代表", desc: "企业法定代表人" },
  DocNb: { zh: "证件号码", desc: "经办人或法人证件号" },
  DocTp: { zh: "证件类型", desc: "身份证/统一社会信用代码等证件类型" },
};

export const CPES_ENUM_VALUES = {
  AC01: "银票 / 财务公司承兑汇票",
  AC02: "商业承兑汇票（商票）",
  ME02: "CPES 电子票据",
  EM00: "可再转让",
  EM01: "不得转让（背书/贴现/质押将被拦截）",
  SU00: "同意签收",
  SU01: "拒绝签收",
  SU02: "清分失败 / 无法签收",
  ST01: "线上清算（DVP 票款对付）",
  ST02: "线下清算（FOP 见券付款）",
  ST03: "已注销",
  CT01: "线上清算（CT01）",
  CT02: "线下清算（CT02）",
  PS00: "非代理签名",
  PS01: "代理签名",
  R20: "清算成功（资金已结清）",
  R21: "清算失败（资金未结清）",
  SS00: "营业阶段（允许日间业务）",
  SS01: "日终阶段（拦截日间业务）",
  TM00: "渠道登录",
  TM01: "渠道退出",
  FT00: "当日立即生效",
  FT01: "指定日期生效",
  TDD01: "买入（转贴现买断）",
  TDD02: "卖出（转贴现买断）",
  CRD01: "逆回购（资金融出/收票）",
  CRD02: "正回购（资金融入/出票）",
  BT01: "转贴现买断交易",
  BT02: "质押式回购交易",
  BT03: "买断式回购交易",
  RBT01: "再贴现买断（锁定 ST02）",
  RBT02: "再贴现质押式回购",
  TT01: "对话报价 / 意向询价",
  TT02: "匿名点击成交",
  TT03: "点击成交",
  TS01: "T+0 当日清算（强制 DVP）",
  TS02: "T+1 次日清算（支持 DVP/FOP）",
  TS03: "T+0 实时清算（强制 DVP）",
  CS01: "金融机构直连签发",
  CS02: "供应链平台票据",
  CQT01: "票据基本信息查询",
  CQT03: "票据正面与流转详情查询",
  BB01: "出票登记贸易背景",
  BB02: "背书转让贸易背景",
  RS00: "非风险票据（正常）",
  RS01: "挂失止付",
  RS02: "公示催告",
  RS03: "司法冻结",
  RS04: "争议票据",
  RS05: "争议/除权风险票据",
  RS06: "除权判决",
  BC08: "买断式贴现",
  BC09: "回购式贴现",
  BC10: "回购式贴现赎回",
  BC14: "拒付追索",
  BC15: "非拒付追索",
  OP01: "有限追索范围",
  OT01: "新增登记",
  OT02: "修改登记",
  OT03: "删除登记",
  OT04: "补充登记",
  CC00: "证书绑定启用",
  CC02: "证书变更 / 撤销停用",
  FA00: "渠道故障（阻断入站）",
  FA01: "渠道正常运行",
  OS01: "点击报价有效",
  OS02: "点击报价过期 / 日终失效",
  AQS04: "匿名报价失效",
  DS05: "匿名成交超时失效",
  RE1011: "转贴现首期清算完成",
  RE1021: "质押式回购首期清算完成",
  RE1022: "质押式回购到期解押清算",
  RE1031: "买断式回购首期清算完成",
  RE1032: "买断式回购到期返还清算",
  RE3022: "再贴现回购到期清算",
  RE4022: "回购式贴现赎回清算",
  ET05: "买断式贴现历史行为",
  ET18: "委托收款 / 托收历史行为",
  PE000000: "历史 ECDS 成功码（CPES V1.4 已统一为 9 位码如 R0I000000）",
};

/** 附录 5：CPES V1.4 9 位处理码动态解码器（系统类型1 + 节点类型1 + 信息类型1 + 结果1 + 板块2 + 序号3） */
const PRC_CD_SYSTEMS = {
  R: "登记系统",
  C: "清算系统",
  E: "交易系统",
  M: "渠道管理系统",
  U: "服务集成系统",
  F: "服务前置",
  B: "非交易业务系统",
  Z: "综服平台",
};

const PRC_CD_NODES = {
  0: "公共节点",
  1: "应用服务器",
  2: "前置节点",
};

const PRC_CD_LEVELS = {
  I: "通知",
  W: "警告",
  O: "业务错误",
  S: "系统错误",
};

export function decodeCpesPrcCd(code) {
  const val = String(code ?? "").trim().toUpperCase();
  if (!/^[RCEMUFZB][012][IWOS][0-9][A-Z0-9]{5}$/.test(val)) return "";
  const sys = PRC_CD_SYSTEMS[val[0]] ?? `系统(${val[0]})`;
  const node = PRC_CD_NODES[val[1]] ?? `节点(${val[1]})`;
  const level = PRC_CD_LEVELS[val[2]] ?? val[2];
  const result = val[3];
  const rest = val.slice(4);
  if (val === "F0I002000") {
    return `${val} = 处理成功（PKM.002 公钥申请应答专属成功码 · ${sys} · ${node} · ${level}）`;
  }
  if (val[2] === "I" && result === "0" && rest === "00000") {
    return `${val} = 处理成功（${sys} · ${node} · ${level}）`;
  }
  const outcome = result === "0" ? "成功" : `失败(${result})`;
  const sector = val.slice(4, 6);
  const seq = val.slice(6, 9);
  return `${val} = ${level} · ${outcome}（${sys} · ${node} · 板块 ${sector} / 序号 ${seq}）`;
}

/** 视为超长签章/附件并默认自动折叠的 XML 标签 */
export const AUTO_FOLD_TAGS = new Set([
  "PtcptSgntr",
  "CdesSgntr",
  "Cert",
  "FileCntt",
  "Sgntr",
  "AttachContent",
  "CPEPk",
  "PukCpeEnc",
  "MbrPk",
  "Img",
  "AttFile",
]);

const AMOUNT_TAGS = new Set([
  "CdAmt",
  "SetAmt",
  "SetAmt2",
  "PayInt",
  "PayInt2",
  "BuyAmt",
  "TxnAmt",
  "DsctInt",
  "DsctBBInt",
  "StlAmt",
  "SumAmt",
  "BillAmt",
  "ContAmt",
  "InvAmt",
  "InvAmtNoTax",
  "InvAmtTax",
  "BrAuthAmt",
  "CdtAmt",
  "Bal",
  "CurBal",
  "DshnrBal",
  "RegCap",
  "Amt",
]);

const RATE_TAGS = new Set([
  "TrdRate",
  "TrdRate2",
  "DsctRate",
  "DsctRt",
  "DsctBBRt",
  "YieldRate",
  "IntRate",
]);

/** CPES 驼峰词根表：当遇到罕见 XSD 标签时按词根自动拼出准确中文，绝不显示“XML 报文节点” */
const CPES_STEM_DICT = {
  Acpt: "承兑",
  Accptd: "已承兑",
  Acct: "账户",
  Acmt: "接入点",
  Actn: "操作",
  Actl: "实际",
  Add: "增补",
  Addr: "地址",
  Adm: "管理员",
  Agent: "经办人",
  Altrn: "变更",
  Amt: "金额",
  Ano: "匿名",
  Ans: "应答",
  Anx: "附件",
  Apl: "申请",
  App: "办理",
  Apply: "申请",
  Appr: "审批",
  Approval: "审批",
  Apv: "审批",
  Att: "附件",
  Attr: "属性",
  Auth: "授信/授权",
  Auto: "自动",
  Av: "平均",
  Bal: "余额",
  Basic: "基础",
  Batch: "批量",
  BBed: "被背书人",
  Bed: "背书人",
  Beg: "起始",
  Beh: "行为",
  Bill: "票据",
  Biz: "业务",
  Bk: "银行",
  Blist: "票据清单",
  Bned: "不得转让",
  Br: "机构",
  Branch: "机构",
  Bt: "批次",
  Btch: "批次",
  Busi: "业务",
  Buy: "回购/买入",
  Category: "分类",
  Ccpc: "大额支付",
  Cd: "票据",
  Cdes: "票交所",
  Cdt: "信用",
  Cel: "手机",
  Cert: "证书",
  Certi: "证件",
  Cfm: "确认",
  Check: "校验",
  Chg: "变更",
  Chk: "核对",
  Chng: "变更",
  City: "城市",
  Class: "分类",
  Clear: "清算",
  Close: "关闭",
  Clr: "清算",
  Clss: "类别",
  Cls: "分类",
  Cmd: "指令",
  Cmon: "公共数据",
  Cnts: "内容",
  Code: "代码",
  Col: "集合",
  Comfirm: "复核",
  Complete: "完成",
  Confirm: "确认",
  Cont: "合同",
  Corp: "企业",
  Cp: "对手方",
  Cre: "创建",
  Credit: "信用",
  Ctgy: "类别",
  Ctrl: "控制",
  Cur: "当前",
  Cxl: "撤销",
  Date: "日期",
  Days: "天数",
  Dbtr: "债务人",
  Deal: "成交",
  Del: "删除",
  Detail: "明细",
  Dir: "方向",
  Disc: "贴现",
  Dist: "识别",
  Dlv: "交割",
  Doc: "证件/单据",
  Draft: "票据",
  Drct: "直连",
  Drft: "票据",
  Drt: "直接",
  Dsct: "贴现",
  Dshnr: "拒付",
  Dt: "日期",
  Due: "到期",
  Dwr: "出票人",
  Ecds: "ECDS",
  Elmt: "要素",
  Enc: "加密",
  End: "截止",
  Endor: "背书",
  Ext: "扩展",
  Fail: "失败",
  Fct: "要素",
  Fctv: "生效",
  Fee: "费用",
  File: "文件",
  Flag: "标志",
  For: "关联",
  Full: "全称",
  Grant: "授权",
  Grn: "绿色",
  Grnt: "保证",
  Hist: "历史",
  History: "历史",
  Hldr: "持票人",
  Hldy: "节假日",
  Id: "编号",
  Ifctv: "失效",
  Img: "影像",
  Ind: "行业",
  Inf: "信息",
  Infs: "信息集合",
  Info: "信息",
  Inner: "内部",
  Instr: "指令",
  Int: "利息",
  Intr: "同业",
  Inv: "发票",
  Ioi: "意向询价",
  Iss: "出票",
  Item: "条目",
  Label: "标签",
  Last: "近",
  Lgl: "法人",
  List: "列表",
  Lv: "级别",
  Main: "主",
  Maint: "维护",
  Mat: "到期",
  Max: "最大",
  Mbr: "渠道成员",
  Mdf: "修改",
  Media: "介质",
  Member: "成员",
  Min: "最小",
  Mk: "标志",
  Mod: "模式/修改",
  Mode: "模式",
  Msg: "报文",
  Mtmrk: "转让标记",
  Name: "名称",
  Nb: "数量/编号",
  Nd: "节点",
  Nm: "名称",
  No: "编号",
  Non: "非",
  Note: "备注",
  Nt: "通知",
  Ntfctn: "通知",
  Num: "数量",
  Op: "操作",
  Open: "开放/开户",
  Oper: "操作",
  Opi: "意见",
  Opr: "操作",
  Ordr: "指令",
  Orgnl: "原",
  Oth: "其他",
  Other: "其他",
  Pack: "包",
  Param: "参数",
  Party: "参与方",
  Pay: "付款",
  Period: "周期",
  Phone: "电话",
  Pk: "公钥",
  Plge: "质权",
  Plgor: "出质人",
  Policy: "政策",
  Pr: "省份",
  Prc: "处理",
  Prd: "期限",
  Prod: "产品",
  Product: "产品",
  Prop: "性质",
  Prpser: "发起方",
  Prsn: "人员",
  Prxy: "代理",
  Psn: "主体",
  Pst: "提示付款",
  Ptcpt: "参与者",
  Pub: "公开",
  Puk: "公钥",
  Pur: "用途",
  Pyee: "收款人",
  Pymnt: "付款",
  Qry: "查询",
  Qty: "数量",
  Quote: "报价",
  Range: "区间",
  Rate: "利率",
  Ratg: "评级",
  Rcd: "记录",
  Rcv: "接收/收款",
  Rcvr: "接收方",
  Rec: "追索/应答",
  Recer: "被追索人",
  Recor: "追索人",
  Ref: "终止/参考",
  Reg: "登记",
  Rel: "关联",
  Rep: "代表",
  Req: "请求",
  Result: "结果",
  Rgst: "登记",
  Rgt: "权属",
  Risk: "风险",
  Rln: "关系",
  Rlt: "结果",
  Rlv: "开户/解除",
  Role: "角色",
  Rpd: "赎回",
  Rq: "发起",
  Rsk: "风险",
  Rsn: "原因",
  Rsp: "应答",
  Rspn: "查复/应答",
  Rspnr: "应答方",
  Rst: "结果",
  Rt: "利率",
  Scale: "规模",
  Scope: "范围",
  Sel: "挑票",
  Send: "发送",
  Seq: "序号",
  Set: "结算",
  Settle: "结算",
  Sgmnt: "分段",
  Sgn: "签收",
  Sgntr: "签章",
  Shrt: "简称",
  Slf: "本方",
  Snd: "发送",
  Sndr: "发送方",
  Soc: "社会信用",
  Source: "来源",
  Speed: "速度",
  Split: "拆包",
  Sta: "状态",
  Start: "起始",
  Status: "状态",
  Std: "标准",
  Stl: "清算",
  Stp: "止付",
  Sts: "状态",
  Sub: "子",
  Succ: "成功",
  Suffix: "后缀",
  Sum: "汇总",
  Suppl: "补充",
  Svcr: "开户行号",
  Sys: "系统",
  Tax: "税额",
  Tech: "科创",
  Tel: "电话",
  Tenor: "期限",
  Time: "时间",
  Times: "次数",
  Tm: "时间",
  Tp: "类型",
  Tra: "贸易",
  Trade: "交易",
  Trans: "流转",
  Trd: "交易",
  Trdr: "交易员",
  Ttl: "总计",
  Tx: "交易",
  Txn: "交易",
  Typ: "类型",
  Type: "类型",
  Up: "签收",
  Upl: "上传",
  Used: "使用",
  User: "用户",
  Usr: "操作员",
  Val: "取值",
  Valid: "有效",
  Value: "取值",
  Veri: "核验",
  Vou: "凭证",
  Wrnt: "被保证人",
  Yield: "收益率",
  Yr: "年",
  Zh: "中文",
  Zp: "邮编",
};

function synthesizeTagChinese(cleanTag) {
  // 按驼峰和数字切分，如 PayInnerSumAmt -> ["Pay", "Inner", "Sum", "Amt"]
  const tokens = cleanTag.match(/[A-Z][a-z]+|[A-Z]+(?=[A-Z][a-z]|\d|$)|\d+/g);
  if (!tokens || tokens.length === 0) return cleanTag;
  const translated = [];
  let hitCount = 0;
  for (const tok of tokens) {
    if (CPES_STEM_DICT[tok]) {
      translated.push(CPES_STEM_DICT[tok]);
      hitCount += 1;
    } else if (/^\d+$/.test(tok)) {
      translated.push(tok);
    } else {
      translated.push(tok);
    }
  }
  if (hitCount === 0) return cleanTag;
  // 去重相邻重复中文词（如 结算结算 -> 结算）
  const deduped = translated.filter((t, i) => i === 0 || t !== translated[i - 1]);
  return deduped.join("");
}

/** 将数字金额转中文大写（便于校验票面与结算金额） */
export function amountToChineseUpper(raw) {
  const num = Number(raw);
  if (!Number.isFinite(num) || num < 0 || num >= 1e13) return "";
  if (num === 0) return "零元整";
  const digits = ["零", "壹", "贰", "叁", "肆", "伍", "陆", "柒", "捌", "玖"];
  const radices = ["", "拾", "佰", "仟"];
  const bigRadices = ["", "万", "亿", "兆"];
  const [intPart, decPart = ""] = num.toFixed(2).split(".");
  let out = "";
  if (Number(intPart) > 0) {
    let zeroCount = 0;
    const len = intPart.length;
    for (let i = 0; i < len; i += 1) {
      const d = Number(intPart[i]);
      const p = len - i - 1;
      const q = Math.floor(p / 4);
      const m = p % 4;
      if (d === 0) {
        zeroCount += 1;
      } else {
        if (zeroCount > 0) out += digits[0];
        zeroCount = 0;
        out += digits[d] + radices[m];
      }
      if (m === 0 && zeroCount < 4) {
        out += bigRadices[q];
      }
    }
    out += "元";
  }
  const jiao = Number(decPart[0] || 0);
  const fen = Number(decPart[1] || 0);
  if (jiao === 0 && fen === 0) {
    out += "整";
  } else {
    if (jiao > 0) out += `${digits[jiao]}角`;
    else if (Number(intPart) > 0) out += "零";
    if (fen > 0) out += `${digits[fen]}分`;
  }
  return out;
}

/**
 * 根据标签名、文本值与父级路径生成精准 CPES 语义透视说明。
 */
export function interpretXmlSemantic(tagName, rawValue, parentPath = "") {
  const cleanTag = String(tagName ?? "").replace(/^.*:/, "");
  const val = String(rawValue ?? "").trim();
  const tagMeta = CPES_XML_TAGS[cleanTag] || null;
  const zh = tagMeta?.zh ?? synthesizeTagChinese(cleanTag);
  let valueHint = "";

  if (val) {
    const prcCdDecoded =
      cleanTag === "PrcCd" || /^[RCEMUFZB][012][IWOS][0-9][A-Z0-9]{5}$/.test(val)
        ? decodeCpesPrcCd(val)
        : "";
    if (prcCdDecoded) {
      valueHint = prcCdDecoded;
    } else if (CPES_ENUM_VALUES[val]) {
      valueHint = `${val} = ${CPES_ENUM_VALUES[val]}`;
    } else if (cleanTag === "CdRange" && /^\d+\s*,\s*\d+$/.test(val)) {
      const [sStr, eStr] = val.split(",").map((x) => x.trim());
      const start = Number(sStr);
      const end = Number(eStr);
      if (Number.isFinite(start) && Number.isFinite(end) && end >= start && start >= 0) {
        const units = start === 0 && end === 0 ? 0 : end - start + 1;
        const yuan = (units * 0.01).toLocaleString("zh-CN", {
          minimumFractionDigits: 2,
          maximumFractionDigits: 2,
        });
        valueHint = `${start.toLocaleString()}~${end.toLocaleString()} · 共 ${units.toLocaleString()} 张标准票 = ¥${yuan}`;
      }
    } else if (AMOUNT_TAGS.has(cleanTag) && /^\d+(\.\d+)?$/.test(val)) {
      const num = Number(val);
      const fmt = num.toLocaleString("zh-CN", {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      });
      const upper = amountToChineseUpper(num);
      valueHint = `¥${fmt}${upper ? `（${upper}）` : ""}`;
    } else if (RATE_TAGS.has(cleanTag) && /^\d+(\.\d+)?$/.test(val)) {
      const num = Number(val);
      if (num <= 1) {
        const pct = (num * 100).toFixed(4);
        const bp = Math.round(num * 10000);
        valueHint = `${pct}%（${bp} BP）`;
      }
    } else if ((cleanTag === "Id" || cleanTag === "OrgnlMsgId") && /^\d{33}$/.test(val)) {
      const ch = val.slice(0, 6);
      const pt = val.slice(6, 15);
      const dt = `${val.slice(15, 19)}-${val.slice(19, 21)}-${val.slice(21, 23)}`;
      const seq = val.slice(23);
      valueHint = `渠道 ${ch} · 参与者 ${pt === "000000000" ? "000000000(渠道级)" : pt} · 日期 ${dt} · 流水 ${seq}`;
    } else if (cleanTag === "CdNo" && /^\d{30}$/.test(val)) {
      const dt = `${val.slice(13, 17)}-${val.slice(17, 19)}-${val.slice(19, 21)}`;
      valueHint = `类型码 ${val[0]} · 行号段 ${val.slice(1, 13)} · 出票日 ${dt} · 流水 ${val.slice(21, 29)}`;
    } else if (AUTO_FOLD_TAGS.has(cleanTag)) {
      valueHint = `${val.length.toLocaleString()} 字符（点击胶囊展开或收起）`;
    } else if (/^TM\d{3}$/.test(val)) {
      valueHint = `${val}（${Number(val.slice(2))} 天期限档位）`;
    } else if (/^\d{4}-\d{2}-\d{2}$/.test(val)) {
      valueHint = `日期 ${val}`;
    } else if (cleanTag === "CdSplit") {
      valueHint = val === "1" ? "1 = 允许拆包流转" : val === "0" ? "0 = 不可拆包" : val;
    } else if (cleanTag === "QuoteOp") {
      valueHint = val === "0" ? "0 = 新发起报价" : val === "1" ? "1 = 议价修改" : val;
    } else if (cleanTag === "RecCmd") {
      valueHint = val === "0" ? "0 = 同意成交" : val === "1" ? "1 = 拒绝终止" : val;
    } else if (cleanTag === "RefCmd") {
      valueHint = val === "0" ? "0 = 手工终止" : val === "1" ? "1 = 日终超时终止" : val;
    } else if (cleanTag === "SendRange") {
      valueHint = val === "0" ? "0 = 指定对手机构" : val === "1" ? "1 = 全市场广播" : val;
    } else {
      valueHint = val.length > 72 ? `${val.slice(0, 70)}…` : val;
    }
  }

  const desc =
    tagMeta?.desc ??
    (parentPath
      ? `归属节点 ${parentPath}`
      : `${zh}（CPES 协议字段）`);

  return {
    tag: cleanTag,
    zh,
    desc,
    path: parentPath,
    valueHint,
    hasSpecialHint: Boolean(tagMeta || valueHint),
  };
}
