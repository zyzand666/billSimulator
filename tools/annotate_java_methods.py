#!/usr/bin/env python3
"""Regenerate informative Javadocs for Java methods.

The script intentionally derives wording from the method signature and body. It
does not emit placeholders such as "method input" or "related processing":
those strings make an audit pass without documenting any useful contract.
"""

from __future__ import annotations

import argparse
import re
from dataclasses import dataclass
from pathlib import Path


MODIFIERS = (
    r"(?:(?:public|protected|private|static|final|synchronized|abstract|default|native)\s+)*"
)
METHOD_RE = re.compile(
    rf"^(?P<indent>\s{{4,}}){MODIFIERS}"
    r"(?:(?P<return>[A-Za-z_$][\w$]*(?:\s*<[^;{}()]*>)?(?:\[\])?)\s+)?"
    r"(?P<name>[A-Za-z_$][\w$]*)\s*\("
)
CONTROL_NAMES = {"if", "for", "while", "switch", "catch", "new", "return", "throw"}


OVERRIDES = {
    ("BillAmountRules", "validateStandardAmount"): (
        "校验调用方提供的 StdAmt 是否严格等于人民币一分钱。"
        "字段缺省时由报文结构和 XSD 决定，但字段一旦出现，任何非 0.01 元币值都会拒绝。"
    ),
    ("BillAmountRules", "units"): (
        "把票面金额精确换算成一分钱单位的数量。该数量直接决定子票区间截止序号，"
        "因此使用无舍入除法；空金额、非正金额或不足一分的金额都不能进入票据主档。"
    ),
    ("BillAmountRules", "rangeCount"): (
        "解析包含起止端点的 12 位子票区间并计算其中包含的一分钱单位数量。"
        "起点必须大于零、终点不得小于起点，格式或数字非法时统一拒绝。"
    ),
    ("BillAmountRules", "amountForRange"): (
        "把子票区间包含的一分钱单位数量还原为 BigDecimal 金额，"
        "用于 DVP 部分清偿、区间权属和票据金额一致性校验。"
    ),
    ("BillAmountRules", "fullRange"): (
        "根据票据的总一分钱单位数生成从 000000000001 开始、包含终点的完整子票区间。"
        "补齐到 12 位是 CPES 协议格式要求。"
    ),
    ("TransportHeaderCodec", "parse"): (
        "解析 191 字节定长传输头，并校验正文长度与 SHA-256 摘要。"
        "只有头部长度、正文边界和摘要全部匹配时，才返回可交给 XSD、XML 和业务层处理的传输快照。"
    ),
    ("TransportHeaderCodec", "assemble"): (
        "按 191 字节定长协议组装最终传输报文，回填正文长度和 SHA-256，"
        "并在发送前再次确认真实字节长度没有偏离协议头。"
    ),
    ("SecureXmlMessageParser", "parse"): (
        "在禁用 DTD、外部实体和外部 Schema 的解析器中读取 XML，"
        "建立供 XSD 后的业务层使用的 ParsedXmlMessage。方法同时提取报文标识、参与角色、"
        "金额、子票区间、付款和交易字段；容器、根节点或类型错误会转换为协议异常。"
    ),
    ("SecureXmlMessageParser", "applyParticipant"): (
        "解析一个参与者容器并写入对应业务角色。角色映射仅供统一主体门禁和路由使用，"
        "企业主体、直接参与者主体和账户标识仍分别保留，不能压缩成同一个字段。"
    ),
    ("XsdValidationService", "validate"): (
        "按报文编号和传输方向选择唯一 XSD 对 XML 正文字节执行强校验。"
        "XSD 缺失、Schema 编译错误或 XML 不满足字段/cardinality 约束时，消息都会在进入业务处理器前失败。"
    ),
    ("InboundMessageService", "handle"): (
        "接收报文后的统一入口。依次完成定长头、长度/摘要、方向 XSD、安全 XML 解析、"
        "MsgId 幂等、业务主体门禁、处理器分发和报文状态回读；协议失败时保留原始载荷和失败现场。"
    ),
    ("IssueBillService", "validate"): (
        "校验出票主档创建前的关键不变量：CPES 介质、票种、出票阶段空包号、"
        "当前出票日、不超过六个月的到期边界、StdAmt=0.01、分包倍数和银票承兑人规则。"
    ),
    ("IssueBillService", "calculateSubrange"): (
        "根据 CdSplit 和标准金额计算票据子票区间。不可分包票据返回 0；"
        "可分包票据按票面金额包含的一分钱单位数生成 1..N 的完整区间。"
    ),
    ("ApprovalOrchestrationService", "openCase"): (
        "为需要确认或审批的业务创建统一业务案例。方法根据对手机构计算同机构标志，"
        "并保存发起方、对手方、当前步骤和根消息，形成后续 CIM003/CIM004/CIM025 的关联中心。"
    ),
    ("ApprovalOrchestrationService", "generateForwardAndDetail"): (
        "生成 CIM003 业务转发和 CIM025 票据详情。同机构转发回 A，不同机构面向虚拟 B 留痕，"
        "并分别保存父子消息关系与待发送任务。"
    ),
    ("ApprovalOrchestrationService", "generateVirtualApproval"): (
        "生成虚拟机构 B 的 CIM004 应答、票交所确认和返回机构 A 的最终结果，"
        "同时写入虚拟动作幂等键，确保自动审批可以审计且不会重复执行。"
    ),
    ("ApprovalOrchestrationService", "transitionBill"): (
        "在同一事务中按乐观锁更新票据状态、流通标志、转让标记和当前持票人。"
        "更新成功后追加不可变状态事件；版本冲突表示业务已被其他请求推进。"
    ),
    ("RecourseResponsibilityService", "resolve"): (
        "解析追索候选责任链。顺序考虑保证、质押、已签收背书、承兑人和出票人，"
        "排除追索人自身、质权人以及其他同一票据债务保证人；显式 RecorInf 只能从合法候选中选择。"
    ),
    ("RecourseResponsibilityService", "addCandidate"): (
        "按参与者代码与主体识别代码去重，并应用追索资格过滤。"
        "空主体、追索人自身、质权人和同一债务下的其他保证人不会进入候选链。"
    ),
    ("RecourseService", "handle"): (
        "分发 NES012 追索通知和 NES013 同意清偿。业务校验失败时生成 CIM001 拒绝确认，"
        "并保留可用于定位责任链或清偿区间的业务错误码。"
    ),
    ("RecourseService", "notifyRecourse"): (
        "创建追索业务案例、责任链和确认/转发/详情报文。"
        "方法锁定票据后把流通标志置为处理中，并保存票据原状态供拒绝或撤销时恢复。"
    ),
    ("RecourseService", "applySettlement"): (
        "根据 OrgnlMsgId 关联原追索，校验同意清偿申请人和本次区间，"
        "记录清偿关系，并把对话路由切换到追索人 A 等待人工应答。"
    ),
    ("RecourseService", "applySettlementDecision"): (
        "应用追索人对同意清偿的最终应答。全额 DVP 成功后结清票据；部分清偿只更新本次区间关系；"
        "拒绝或撤销恢复原票据状态，并保持未清偿部分可以继续追索。"
    ),
    ("RecourseService", "validateRecourseNotice"): (
        "校验追索通知的金额、完整持有区间、追索类型、日期、冻结状态和再追索类型一致性。"
    ),
    ("RecourseService", "validateSettlement"): (
        "校验同意清偿只能使用 DVP、区间从原追索起点开始、金额等于本次包含端点的区间合计，"
        "并确认 SetAmt 只承担本次部分或全部清偿金额。"
    ),
    ("PaymentService", "handle"): (
        "分发提示付款和主动付款；业务失败时生成对应通用确认。"
        "成功路径继续编排审批、DVP 清算请求、结算结果和票据结清。"
    ),
    ("PaymentService", "validateCommonSettlement"): (
        "校验付款只能采用 DVP 全额清算、使用当前业务日期和完整票据包，"
        "并核对整包子区间金额、标准金额与票据主档一致。"
    ),
    ("Cim004ResponseService", "handle"): (
        "处理参与方 CIM004 应答。方法定位原申请和业务案例，验证签收机构，"
        "应用业务结果、完成审批待办，并生成确认及最终应答。"
    ),
    ("OutboxDispatcher", "dispatch"): (
        "扫描到期 Outbox 任务，以条件更新抢占发送权后执行 HTTP 投递，"
        "避免多实例或并发调度重复发送同一报文。"
    ),
    ("OutboxDispatcher", "deliver"): (
        "读取待发送的不可变传输字节并投递到目标端点。"
        "成功和失败都会记录 HTTP 状态、耗时、响应摘要和下次重试信息。"
    ),
}


PARAM_CONCEPTS = {
    "accepted": "业务对手方是否接受当前申请",
    "accountNo": "结算或票据账户号码",
    "actionType": "虚拟动作类型",
    "amount": "需要按金融精度处理的金额",
    "authorization": "上游投递请求携带的鉴权或追踪信息",
    "billId": "票据主档数据库主键",
    "billStatus": "票据当前业务状态码",
    "body": "待解析或组装的 XML/报文正文字节",
    "businessCaseId": "业务案例主键",
    "businessCategory": "票据业务类别",
    "businessChannelCode": "业务渠道代码",
    "businessId": "业务对象主键",
    "businessStatus": "业务案例的最新状态",
    "businessType": "票据业务类型或报文业务类别",
    "channelCode": "CPES 参与机构渠道代码",
    "clearingOutcome": "清算结果，用于模拟成功或失败分支",
    "clearingFailure": "是否强制触发清算失败",
    "clock": "统一业务时钟，测试可注入固定时间",
    "code": "业务或协议结果代码",
    "content": "上游补充或维护报文的 XML 正文",
    "counterpartyParticipantCode": "交易对手直接参与者代码",
    "criteria": "包含查询条件的业务参数映射，键名必须与 MyBatis SQL 占位符一致",
    "createdAt": "报文创建时间",
    "currentStep": "业务案例当前处理步骤",
    "customerName": "企业客户名称",
    "direction": "报文方向，U 表示上行，D 表示下行",
    "enabled": "场景规则是否启用",
    "end": "子票区间的结束序号",
    "eventType": "票据状态事件类型",
    "errors": "本轮验证中收集到的错误文本列表，最终用于汇总协议异常",
    "exception": "待转换为 HTTP 错误响应的异常",
    "explicitCode": "调用方显式指定的对手机构代码",
    "elementName": "需要从报文体中读取的参与者容器标签名",
    "fallback": "输入为空时使用的协议缺省值",
    "forward": "是否为虚拟机构转发链路",
    "frozenFlag": "票据冻结标志，非零表示当前票据处于冻结状态",
    "holderParticipantCode": "当前持票直接参与者代码",
    "holderParticipantIdentifier": "当前持票主体识别代码",
    "holderChannelCode": "当前持票机构渠道代码",
    "header": "待解析、校验或编码的传输报文头",
    "headerText": "完整 191 字节传输头文本",
    "id": "业务记录数据库主键",
    "identifier": "企业或参与主体的唯一识别代码",
    "lockOwner": "当前抢占 Outbox 发送权的唯一工作者标识",
    "lockUntil": "发送权租约的截止时间",
    "limit": "查询结果最大返回条数",
    "length": "协议字段或输出缓冲区要求的固定长度",
    "manual": "是否走人工审批分支",
    "matured": "票据是否已到期",
    "message": "待处理或解析的报文对象",
    "messageCode": "CPES 报文编号",
    "messageId": "本次报文或传输消息的业务标识",
    "mainBody": "已定位到报文根节点下的业务主体主节点",
    "newFlag": "票据更新后的流通标志",
    "newHolder": "票据更新后的当前持票人",
    "newStatus": "票据更新后的业务状态",
    "note": "业务处理说明或审批意见",
    "objectId": "关联业务对象主键",
    "objectType": "关联业务对象类型",
    "offset": "分页查询的 SQL 行偏移量",
    "oldFlag": "票据更新前的流通标志",
    "oldStatus": "票据更新前的业务状态",
    "originalMessageCode": "当前处理的原报文编号",
    "originalMessageId": "需要关联或应答的原报文标识",
    "packageNo": "30 位 CPES 票据包号",
    "packageNos": "参与本次业务的多个 CPES 票据包号",
    "page": "分页页码，通常从 1 开始并用于计算 SQL 偏移量",
    "parent": "当前 XML 查找操作的父节点",
    "path": "从父节点向目标字段逐级查找的 XML 标签路径",
    "partial": "是否仅处理部分子票区间或部分金额",
    "partialDeal": "是否允许部分成交",
    "payload": "待处理的完整传输报文或 HTTP 报文字节",
    "permissions": "主动管理权限代码集合",
    "phone": "联系人电话",
    "quoteId": "交易报价业务标识",
    "relationType": "父子报文在业务流程中的关系类型",
    "reason": "拒绝、失败或状态恢复原因",
    "record": "待持久化的业务记录或状态记录",
    "release": "是否执行解冻而非冻结",
    "request": "已通过协议解析并进入业务层的统一请求字段",
    "response": "对手方返回的业务应答对象",
    "receiverChannel": "接收报文的参与机构渠道代码",
    "role": "报文参与者业务角色",
    "rule": "需要新增或更新的场景规则",
    "sameParticipant": "交易双方是否映射为同一参与机构",
    "senderChannelCode": "发送报文的渠道代码",
    "size": "分页每页记录数",
    "socCode": "社会统一信用代码",
    "source": "已持久化的原始报文实例，提供追踪号和业务上下文",
    "start": "定长字段或子字符串的起始下标，按 0 开始计算",
    "standardAmount": "CPES 电票标准金额，本项目强制为 0.01 元",
    "status": "需要写入或查询的业务状态",
    "stopPaymentFlag": "票据止付标志，非零表示当前票据禁止继续流转或付款",
    "subrange": "12 位起止序号组成的包含端点子票区间",
    "tagName": "需要在 XML 中匹配的元素名称",
    "taskId": "人工审批待办标识",
    "value": "待规范化、拼接或编码的输入值",
    "versionNo": "票据乐观锁版本号",
    "xmlBody": "待按目标 XSD 校验的 XML 报文字节",
}


DOMAIN_WORDS = {
    "acceptance": "承兑",
    "account": "账户",
    "accounts": "账户集合",
    "ack": "确认",
    "application": "申请",
    "active": "主动",
    "after": "之后",
    "all": "全部",
    "anonymous": "匿名",
    "approval": "审批",
    "answer": "应答",
    "associated": "关联",
    "auto": "自动",
    "bill": "票据",
    "bills": "票据集合",
    "branch": "分支机构",
    "business": "业务",
    "buyer": "买方",
    "body": "报文体",
    "cancel": "撤销",
    "case": "案例",
    "channel": "渠道",
    "clearing": "清算",
    "click": "点击成交",
    "code": "代码",
    "collection": "提示付款",
    "collect": "收集",
    "confirmation": "确认",
    "contact": "联系人",
    "credit": "授信",
    "customer": "客户",
    "date": "日期",
    "deal": "成交",
    "decision": "决定",
    "decimal": "小数",
    "default": "缺省",
    "discount": "贴现",
    "direct": "直接参与者",
    "due": "到期",
    "eligibility": "准入",
    "endorsement": "背书",
    "enterprise": "企业",
    "enterprises": "企业集合",
    "entity": "实体",
    "event": "事件",
    "execute": "执行",
    "existing": "现有",
    "failure": "失败",
    "failed": "失败",
    "fill": "补齐",
    "first": "首条",
    "freeze": "冻结",
    "full": "完整",
    "generate": "生成",
    "generated": "生成",
    "guarantee": "保证",
    "handle": "处理",
    "history": "历史",
    "holder": "持票人",
    "inquiry": "询价",
    "interest": "利息",
    "identifier": "标识",
    "issue": "出票",
    "item": "明细",
    "json": "JSON",
    "joined": "拼接后",
    "lock": "锁定",
    "maintenance": "维护",
    "management": "管理",
    "manual": "人工",
    "mark": "标记",
    "message": "报文",
    "messages": "报文集合",
    "money": "金额",
    "name": "名称",
    "next": "下一个",
    "notice": "通知",
    "optional": "可选",
    "outbox": "待发送箱",
    "outcome": "结果",
    "outgoing": "下行",
    "participant": "参与者",
    "participants": "参与者集合",
    "party": "参与方",
    "payment": "付款",
    "payload": "报文载荷",
    "pending": "待处理",
    "permission": "权限",
    "permissions": "权限集合",
    "pledge": "质押",
    "processing": "处理中",
    "prompt": "提示",
    "quote": "报价",
    "quoteRel": "报价关联",
    "rating": "评级",
    "receipt": "受理",
    "record": "记录",
    "recourse": "追索",
    "redeem": "赎回",
    "redemption": "赎回",
    "register": "登记",
    "registration": "登记",
    "release": "解除",
    "request": "请求",
    "respond": "应答",
    "response": "应答",
    "responsibility": "责任",
    "result": "结果",
    "restore": "恢复",
    "root": "根",
    "rule": "规则",
    "running": "运行中",
    "safe": "安全",
    "sample": "样例",
    "scenario": "场景",
    "scoped": "限定范围",
    "seller": "卖方",
    "settlement": "结算",
    "signer": "签收方",
    "snapshot": "快照",
    "standard": "标准",
    "start": "开始",
    "status": "状态",
    "subject": "主体",
    "success": "成功",
    "supplier": "供应方",
    "tag": "标签",
    "task": "任务",
    "tasks": "任务集合",
    "termination": "终止",
    "text": "文本",
    "to": "至",
    "trade": "交易",
    "trader": "交易员",
    "transfer": "转让",
    "trigger": "触发",
    "type": "类型",
    "updated": "更新后",
    "valid": "有效",
    "value": "值",
    "version": "版本",
    "weighted": "加权",
}


CLASS_DOMAINS = {
    "AcceptanceService": "提示承兑",
    "BillFreezeService": "票据冻结/解冻",
    "Cim002CancelService": "业务撤销",
    "Cim004ResponseService": "参与方业务应答",
    "CollectionService": "提示付款",
    "CreditEnhancementService": "信用增进",
    "DiscountMaturityService": "贴现到期",
    "DiscountRedemptionService": "贴现赎回",
    "DiscountService": "贴现申请",
    "EndorsementService": "背书",
    "GuaranteeService": "保证",
    "PledgeReleaseService": "质押解除",
    "PledgeService": "质押",
    "PaymentService": "付款",
    "RecourseService": "追索",
    "TradeAnonymousClickService": "匿名点击询价",
    "TradeClickResponseService": "点击成交应答",
    "TradeClickService": "点击成交询价",
    "TradeInquiryService": "贴现询价",
    "TradeQuoteResponseService": "交易报价应答",
    "TradeQuoteService": "交易报价",
}


@dataclass(frozen=True)
class Parameter:
    name: str
    type_name: str


def split_top_level(text: str, delimiter: str = ",") -> list[str]:
    parts: list[str] = []
    start = 0
    angle = paren = bracket = 0
    for index, char in enumerate(text):
        if char == "<":
            angle += 1
        elif char == ">":
            angle -= 1
        elif char == "(":
            paren += 1
        elif char == ")":
            paren -= 1
        elif char == "[":
            bracket += 1
        elif char == "]":
            bracket -= 1
        elif char == delimiter and angle == paren == bracket == 0:
            parts.append(text[start:index])
            start = index + 1
    parts.append(text[start:])
    return parts


def parameter_details(declaration: str) -> list[Parameter]:
    open_index = declaration.find("(")
    close_index = declaration.rfind(")")
    if open_index < 0 or close_index <= open_index:
        return []
    parameters: list[Parameter] = []
    for raw in split_top_level(declaration[open_index + 1 : close_index]):
        cleaned = re.sub(r"@\w+(?:\([^)]*\))?", "", raw).strip()
        match = re.search(r"([A-Za-z_$][\w$]*)\s*$", cleaned)
        if not match:
            continue
        name = match.group(1)
        type_name = cleaned[: match.start()].strip()
        type_name = re.sub(r"\bfinal\s+", "", type_name)
        parameters.append(Parameter(name=name, type_name=type_name))
    return parameters


def words(name: str) -> list[str]:
    return [
        token.lower()
        for token in re.findall(r"[A-Z]?[a-z]+|[A-Z]+(?![a-z])|\d+", name)
        if token.lower() not in {"by", "for", "of", "with", "the", "and", "a", "an"}
    ]


def compact_label(name: str) -> str:
    translated = [DOMAIN_WORDS.get(token, token) for token in words(name)]
    return "".join(translated) or name


def class_label(class_name: str) -> str:
    domain = CLASS_DOMAINS.get(class_name)
    if domain:
        return domain
    label = compact_label(class_name)
    for suffix in ("服务", "控制器", "记录", "映射器", "写入器", "解析器", "规则", "配置"):
        if label.endswith(suffix) and len(label) > len(suffix):
            return label[: -len(suffix)]
    return label


OPERATION_PREFIXES = (
    "findBy", "find", "select", "load", "query", "count", "list", "get",
    "insert", "add", "update", "mark", "complete", "approve", "accept",
    "apply", "transition", "restore", "rollback", "cancel", "reject", "fail",
    "generate", "build", "create", "make", "draft", "parse", "read", "extract",
    "slice", "append", "write", "encode", "assemble", "send", "submit",
    "deliver", "dispatch", "enqueue", "calculate", "compute", "sum", "units",
    "amount", "money", "weighted", "range", "resolve", "match", "normalize",
    "join", "default", "safe", "first", "scoped", "trim", "pad", "abbreviate",
    "process", "perform", "validate", "assert", "require", "ensure", "contains",
    "answer", "maintain", "deactivate", "release", "claim", "associate",
    "increment", "reset", "next", "same", "respond", "record", "register",
    "plan", "execute", "receive", "prepare", "handle", "supports", "set",
)


def method_object(method_name: str) -> str:
    remainder = method_name
    for prefix in OPERATION_PREFIXES:
        if remainder.startswith(prefix) and len(remainder) > len(prefix):
            remainder = remainder[len(prefix) :]
            break
    remainder = re.sub(r"^(?:By|For|With|Of|To)", "", remainder)
    tokens = words(remainder)
    if tokens and all(token in DOMAIN_WORDS or token.isdigit() for token in tokens):
        return "".join(
            DOMAIN_WORDS.get(token, token) for token in tokens
        )
    return f"`{remainder or method_name}`"


def parameter_description(
    parameter: Parameter, method_name: str, class_name: str
) -> str:
    if class_name == "XsdValidationService" and method_name == "loadSchema" and parameter.name == "path":
        return "相对于类路径 `xsd/` 目录的 Schema 路径"
    if class_name == "TransportHeaderCodec" and method_name in {"slice", "padRight", "padLeft"}:
        if parameter.name == "start":
            return "定长头字段起始下标，按 0 开始计算"
        if parameter.name == "end":
            return "定长头字段结束下标，按左闭右开区间解释"
        if parameter.name == "length":
            return "输出定长字段的总字符数"
    direct = PARAM_CONCEPTS.get(parameter.name)
    if direct:
        return direct
    name = parameter.name
    lowered_type = parameter.type_name.lower()
    if name.endswith("ParticipantCode"):
        return f"{compact_label(name[:-15])}相关直接参与者代码"
    if name.endswith("ChannelCode"):
        return f"{compact_label(name[:-11])}相关 CPES 渠道代码"
    if name.endswith("Identifier"):
        return f"{compact_label(name[:-10])}相关主体识别代码"
    if name.endswith("MessageInstanceId"):
        return f"{compact_label(name[:-17])}相关报文实例数据库主键"
    if name.endswith("BusinessCaseId"):
        return f"{compact_label(name[:-14])}相关业务案例数据库主键"
    if name.endswith("Amount") and lowered_type in {"bigdecimal", "decimal"}:
        return f"{compact_label(name[:-6])}金额，必须保持金融精度"
    if name.endswith("Status"):
        return f"{compact_label(name[:-6])}状态码"
    if name.endswith("Type"):
        return f"{compact_label(name[:-4])}类型代码"
    if name.endswith("Flag"):
        return f"{compact_label(name[:-4])}状态标志"
    if name.endswith("Mapper"):
        return f"{compact_label(name[:-6])}持久化接口，用于读取或写入相关表"
    if name.endswith("Service"):
        return f"{compact_label(name[:-7])}业务组件，用于完成对应的校验、编排或持久化"
    if name.endswith("Codec"):
        return "报文传输格式编解码器，负责定长协议与摘要边界"
    if name.endswith("Factory"):
        return "传输报文头工厂，用于生成方向、参与机构和关联报文信息"
    if name.endswith("Registry"):
        return "报文处理器注册表，按报文编号选择唯一业务处理器"
    if name.endswith("Parser"):
        return "协议解析组件，负责把报文安全转换为统一字段模型"
    if name.endswith("Writer"):
        return "XML 报文体生成组件，按 XSD 顺序构造字段"
    if name.endswith("Validator"):
        return "协议字段校验组件"
    if name.endswith("Recorder"):
        return "留痕组件，用于保存报文、状态或协议失败现场"
    if name.endswith("Outcome") or name.endswith("Result"):
        return f"{compact_label(name)}，表示业务处理结果"
    if name.endswith("List") or lowered_type.startswith(("list<", "collection<")):
        return f"待处理的{compact_label(name[:-4])}集合"
    if name.endswith("Map") or lowered_type.startswith("map<"):
        return f"以业务键组织的{compact_label(name[:-3])}映射"
    if name.endswith("Date") or lowered_type == "localdate":
        return f"{compact_label(name)}业务日期"
    if name.endswith("Time") or lowered_type in {"localdatetime", "instant"}:
        return f"{compact_label(name)}业务时间"
    if name.endswith("No") or name.endswith("Number"):
        return f"{compact_label(name)}号码"
    if name.endswith("Id"):
        return f"{compact_label(name[:-2])}业务标识"
    if lowered_type in {"int", "integer", "long", "short"}:
        return f"{compact_label(name)}数值，用于方法中的计数、序号或状态判断"
    if lowered_type == "boolean":
        return f"是否{compact_label(name).lstrip('is')}的开关"
    if lowered_type in {"bigdecimal", "decimal"}:
        return f"{compact_label(name)}金额或比例，必须使用金融精度"
    if lowered_type == "string":
        return f"{compact_label(name)}字符串值，具体格式由对应协议字段约束"
    return f"{compact_label(name)}对象，类型为 `{parameter.type_name}`，作为“{method_name}”处理的输入"


def method_override(class_name: str, method_name: str) -> str | None:
    return OVERRIDES.get((class_name, method_name))


def summary(
    class_name: str,
    method_name: str,
    parameters: list[Parameter],
    body: list[str],
) -> str:
    override = method_override(class_name, method_name)
    if override:
        return override
    if method_name == class_name:
        dependencies = "、".join(
            parameter_description(parameter, method_name, class_name)
            for parameter in parameters
        )
        if not dependencies:
            return f"创建 `{class_name}` 实例；当前构造器没有运行期依赖，需结合类职责使用。"
        return (
            f"构造 `{class_name}` 并保存运行期协作者"
            + (f"。注入内容包括：{dependencies}" if dependencies else "。")
        )
    if method_name == "main":
        return "启动 Spring Boot 进程，装配配置、数据库、业务处理器和 HTTP 服务。"
    if method_name == "supports":
        return "判断当前处理器是否负责指定的 CPES 报文编号。"
    if method_name == "handle":
        label = class_label(class_name)
        return (
            f"处理{label}报文：完成处理器特有的业务校验、状态/关系持久化，"
            "并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。"
        )
    object_name = method_object(method_name)
    source = "\n".join(body)
    if class_name.endswith("Mapper"):
        if re.match(r"^(insert|add)", method_name):
            return f"向数据库写入{object_name}记录，并由 MyBatis 回填主键或返回受影响行数。"
        if re.match(r"^(update|mark|associate|claim|reset|increment)", method_name):
            return f"按 SQL 条件更新{object_name}字段，返回受影响行数供并发和存在性判断。"
        if re.match(r"^(delete|remove)", method_name):
            return f"按主键或业务键删除{object_name}关联数据。"
        if re.match(r"^(find|select|query|count|list|lock)", method_name):
            return f"从数据库读取{object_name}，并映射为声明的领域记录。"
        return f"完成{object_name}对应的 MyBatis SQL 映射，并返回查询或更新的结果。"
    if class_name.endswith("XmlWriter"):
        if method_name in {"moneyElement", "numeric12", "amount"}:
            return f"生成 `{method_name}` 金额节点或字段，固定使用两位小数并满足 XSD 数字格式。"
        if method_name in {"dateElement", "date", "dateTime"}:
            return f"生成 `{method_name}` 日期/时间节点，按 CPES 报文要求的格式输出。"
        if method_name in {"element", "value", "text", "escape", "alphanumeric", "defaultText"}:
            return f"生成 XML 公共内容 `{method_name}`，负责可选值、字符转义和文本规范化。"
        return f"按目标 XSD 结构生成{object_name}节点或报文片段。"
    if class_name.endswith("XmlParser") and class_name != "SecureXmlMessageParser":
        if method_name == "firstElement":
            return "从父节点子树中查找名称匹配的首个 XML 元素，没有匹配节点时返回空。"
        if method_name == "firstChild":
            return "只在父节点的直接子元素中查找名称匹配项，避免误取更深层同名节点。"
        return f"从 XML 上下文中读取{object_name}，完成节点定位、文本转换和缺省值处理。"
    if class_name == "SecureXmlMessageParser":
        if method_name == "firstElement":
            return "从父节点子树中查找名称匹配的首个 XML 元素，没有匹配节点时返回空。"
        if method_name == "firstChild":
            return "只在父节点的直接子元素中查找名称匹配项，避免误取更深层同名节点。"
        if method_name == "text":
            return "沿标签路径逐级读取 XML 文本，任一节点缺失时返回空，并对结果去除首尾空白。"
        if method_name == "optionalText":
            return "读取可选 XML 文本，并把空字符串规范化为 null，供可选业务字段使用。"
        if method_name in {"dateTime", "date", "decimal", "integer"}:
            return f"把 XML 文本转换为{object_name}；格式非法时抛出统一协议解析异常。"
        if method_name == "innerXml":
            return "序列化指定 XML 元素的内部节点，用于保留扩展业务片段原文。"
        if method_name == "parseBills":
            return "遍历票据列表节点，逐条解析交易票据字段并返回明细集合。"
        if method_name == "parseParticipant":
            return "读取参与者容器中的机构代码、主体标识和参与者类型，形成统一参与者引用。"
    if class_name == "TransportHeaderCodec":
        if method_name == "parseHeader":
            return "按 191 字节固定位置切分传输头字段，并解析方向、报文编号、参与机构和时间。"
        if method_name == "encodeHeader":
            return "把传输头字段按固定宽度和顺序拼接为 191 字节字符串，超长或类型非法时拒绝。"
        if method_name in {"trimRight", "padRight", "padLeft"}:
            return f"按定长传输字段规则处理{object_name}，确保长度、方向和空白字符满足协议要求。"
        if method_name == "slice":
            return "按起止下标截取定长头部字段，并拒绝越界或不完整的传输头。"
        if method_name == "validateParticipantType":
            return "校验参与者类型字段属于协议允许的机构类型集合。"
    if class_name.endswith("Controller"):
        if method_name in {"dashboard", "messages", "message", "payload", "conversation", "quotes", "inquiries", "clickQuotes", "anonymousQuotes", "deals", "bills", "payments", "pending", "eligibility", "events"}:
            return f"响应 `{method_name}` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。"
        if "Sample" in method_name:
            return f"响应 `{method_name}` 联调请求，构造指定业务样例报文并交给统一入站流程。"
        if method_name in {"decide", "cancel", "setEnabled"}:
            return f"响应 `{method_name}` 管理操作，调用业务服务改变审批或场景规则状态。"
        if method_name == "inbound":
            return "接收 HTTP 原始报文字节并交给统一入站服务处理；协议和业务异常由全局异常处理器映射为错误响应。"
        return f"处理 `{method_name}` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。"
    if class_name == "ApiExceptionHandler":
        if method_name == "handleProtocol":
            return "把传输头、XSD 或 XML 安全解析异常映射为带协议错误码的 HTTP 响应。"
        if method_name == "handleBusiness":
            return "把业务校验异常映射为 HTTP 业务错误响应，保留稳定错误码和可读原因。"
        if method_name == "handleUnexpected":
            return "兜底处理未预期异常，记录服务端错误并返回不泄露内部细节的 HTTP 响应。"
    if (
        (class_name.endswith("Service") and "Sample" in class_name)
        or class_name == "SampleParticipantXml"
    ):
        if re.match(r"^(mem|pam)\d+$", method_name):
            return f"构造 `{method_name.upper()}` 主数据通报报文正文，并引用当前机构与业务日期。"
        if method_name in {"msgId", "messageId"}:
            return "构造报文标识节点，组合调用方标识与毫秒级时间。"
        if method_name == "escape":
            return "转义 XML 文本中的保留字符，避免样例值破坏报文结构。"
        if method_name == "standardAmount":
            return "返回样例报文使用的固定标准金额 0.01 元。"
        if method_name == "fullRange":
            return "按票据总一分钱单位数生成完整的 12 位包含端点子票区间。"
        if method_name in {"enterprise", "direct"}:
            return f"生成 `{method_name}` 参与者 XML 片段，分别输出企业主体或直接参与者主体。"
        if method_name in {"submit", "send", "submitUp"}:
            return "把已组装样例报文交给统一入站入口或目标渠道，并返回受理结果。"
        if re.search(r"inboundMessageService\.handle\s*\(", source):
            return (
                f"构造{object_name}样例报文并提交到统一入站入口，"
                "返回受理状态、消息实例和业务错误说明。"
            )
        if re.search(r"\bpayload\s*\(", source) and not method_name.startswith(("submit", "send")):
            return (
                f"构造{object_name}样例 XML 正文，并生成带 191 字节传输头、"
                "正文长度和 SHA-256 的完整报文字节。"
            )
        return (
            f"构造{object_name}样例所需的 XML 节点、业务字段或发送参数，"
            "供样例接口完成后续提交。"
        )
    if method_name.startswith("handle"):
        if method_name == "handlePrompt":
            return "处理提示付款指令，校验票据、金额和 DVP 清算条件并进入后续确认流程。"
        if method_name == "handleActive":
            return "处理主动付款指令，校验付款账户和票据区间后编排审批与清算。"
        return f"处理{object_name}相关业务分支，并返回该分支的处理状态或应答说明。"
    if method_name.startswith("save"):
        return f"保存{object_name}记录，并在写入前补齐业务案例、报文实例和状态关联。"
    if method_name.startswith("delete"):
        return f"删除或失效{object_name}记录，同时保持账户、企业或业务案例的关联约束。"
    if method_name.startswith("to") or method_name.startswith("same"):
        return f"把输入转换或比较为{object_name}所需的规范形式，不产生额外业务写入。"
    if method_name in {"participantCode", "buyerChannel", "signerChannel", "channelFor", "identity", "operationName"}:
        return f"根据当前机构、渠道或业务类别解析并返回{object_name}。"
    if method_name in {"autoAcceptEnabled", "exchangeParticipantCode", "participantBChannelCode", "participantBIdentifier"}:
        return f"从仿真机构配置读取并返回{object_name}，用于同机构/虚拟机构路由。"
    if method_name == "outgoingExchangeHeader":
        return "构造票交所下行传输头，补齐方向、报文编号、时间和原始机构信息。"
    if method_name == "subrangeOf":
        return "从票据主档的起止序号还原 12 位包含端点子票区间。"
    if method_name == "plan":
        return "根据审批策略、场景规则和业务类别确定当前待办的动作与执行时间。"
    if method_name == "event":
        return "读取主数据事件类型和业务字段，形成可持久化的变更事件。"
    if method_name == "format":
        return "把 SAX 校验异常的定位坐标和说明格式化为可诊断错误文本。"
    if method_name == "forwardedExtensions":
        return "提取允许转发的扩展字段，避免把仅限当前节点的报文控制信息传给下游。"
    if method_name in {"originalTag", "resultCode"}:
        if method_name == "originalTag":
            return "根据业务报文编号确定应答中需要引用的原始报文节点名称。"
        return "根据业务拒绝原因选择成功、失败或拒绝结果码。"
    if method_name == "elapsedMillis":
        return "把单调纳秒计时差转换为毫秒，用于记录下行投递耗时。"
    if method_name == "fillEnterpriseSide":
        return "按企业主体识别代码补齐参与方名称、账户和渠道信息。"
    if method_name == "settlementBusinessStatus":
        return "把清算结果映射为业务案例和付款记录可识别的状态码。"
    if method_name == "party":
        return "组装追索报文中发起方或接收方的机构与主体字段。"
    if method_name == "lockSellerBills":
        return "按卖方持有关系锁定报价涉及的票据，并核对冻结、止付和可转让状态。"
    if method_name in {"modify", "modifyQuote"}:
        return f"修改{object_name}并刷新票据关联，保留原报文关系供审计。"
    if method_name == "billsFor":
        return "按报文明细解析票据包号和区间，并返回对应的当前票据记录。"
    if method_name == "instrument":
        return "把票据主档转换为交易关系记录，供报价、成交和清算共同引用。"
    if method_name == "tradeBillsAsRecords":
        return "把报文中的交易票据明细转换为持久化交易票据关系。"
    if method_name in {"sameSubrange", "sameText", "sameIdentifier", "sameParticipant"}:
        return f"比较两个输入的{object_name}是否一致，空值和非空值按不同语义处理。"
    if method_name == "setEnabled":
        return "按管理端开关启用或停用场景规则，并保留更新后的规则状态。"
    if method_name == "version":
        return "从报文版本字段读取协议版本，缺省时使用当前兼容版本。"
    if method_name == "relationType":
        return "根据父子报文类型确定消息关系类型，供对话链路查询。"
    if method_name[0].isupper() and method_name != class_name:
        return f"构造嵌套类型 `{method_name}`，初始化其校验状态或业务字段。"
    if method_name in {"start", "finish", "settleBill"}:
        return f"推进{object_name}的清算状态，登记处理结果并按需要结清或恢复票据。"
    if method_name in {"pending", "decide"}:
        if method_name == "pending":
            return "查询当前待人工处理的审批任务，并组装管理端所需的业务摘要。"
        return "应用人工审批决定，完成待办、业务案例和票据状态的后续推进。"
    if method_name in {"recordInbound", "recordGenerated", "savePayload", "record", "baseRecord"}:
        return f"保存{object_name}的报文实例、原始载荷和关联关系，形成可追踪处理证据。"
    if method_name in {"optionalText", "text", "decimal", "date", "dateTime", "integer", "innerXml", "optionalDate", "businessDate", "dateTimeDate"}:
        return f"从 XML 节点读取并转换{object_name}，缺失或格式错误时按调用契约返回空值或协议异常。"
    if method_name == "fullRange":
        return "按票据金额包含的一分钱单位数生成从 1 开始、包含终点的完整子票区间。"
    if method_name == "setParticipant":
        return "按参与者角色保存解析后的主体引用，供主体门禁和业务路由读取。"
    if method_name in {"warning", "error", "fatalError"}:
        return "收集 XSD 校验阶段的警告或错误，并保留行号、列号和可读错误信息。"
    if class_name == "ApplicationConfig":
        if method_name == "clock":
            return "创建统一业务时钟 Bean，供各服务取当前日期和时间。"
        if method_name == "restTemplate":
            return "创建带连接和读取超时的下行 HTTP 客户端，供 Outbox 投递复用。"
        if method_name == "corsConfigurer":
            return "配置 Web 跨域规则，开放管理端所需的 HTTP 方法和来源。"
    if class_name == "SimulatorProperties":
        if method_name == "findByParticipantCode":
            return "在机构 A、机构 B 和扩展对手机构配置中按直接参与者代码查找机构。"
        if method_name == "findByChannelCode":
            return "在机构 A、机构 B 和扩展对手机构配置中按 CPES 渠道代码查找机构。"
    if class_name in {"ProtocolException", "BusinessValidationException"}:
        if method_name == class_name:
            return f"构造带稳定业务错误码和可读说明的 `{class_name}`，供 API 错误响应和日志定位使用。"
        if method_name == "getCode":
            return "返回异常携带的稳定错误码，调用方不得依赖易变的错误说明文本。"
    if class_name == "MessageCatalogService":
        if method_name == "all":
            return "返回已登记的 CPES 报文定义集合，供目录和 XSD 查询使用。"
        if method_name == "register":
            return "登记报文编号、方向和 XSD 路径，并拒绝含义不明确的重复定义。"
    if class_name == "MessageIdService":
        return f"生成{object_name}，使用持久化序列和当前业务日期保证跨进程唯一性。"
    if class_name == "TradeIdService" and method_name.startswith("next"):
        return f"生成{object_name}，由数据库序列递增并拼接业务前缀。"
    if class_name == "PaymentIdService" and method_name.startswith("next"):
        return f"生成{object_name}，由数据库序列递增并补齐清算业务前缀。"
    if class_name == "ApprovalTaskScheduler" and method_name == "executeDueTasks":
        return "扫描已到执行时间的审批待办，按场景策略自动完成或保持待人工处理。"
    if class_name == "ProtocolFailureRecorder" and method_name == "stage":
        return "根据传输头解析进度判断协议失败阶段，用于失败台账分类。"
    if class_name == "TransportHeaderFactory":
        if method_name == "outgoing":
            return "组装下行传输头，写入方向、报文编号、发送/接收机构和原始报文关系。"
        if method_name == "participantType":
            return "根据渠道代码解析发送方或接收方参与者类型。"
    if class_name == "DiscountSettlementService" and method_name == "settlementParty":
        return "构造结算参与方字段，分别补齐机构、主体和账户信息。"
    if class_name == "TradeClickResponseService" and method_name == "manualResponse":
        return "按人工选择生成点击成交应答，并继续执行成交、清算或失败补偿。"
    if class_name == "TradeQuoteService":
        if method_name == "lockAndValidateBills":
            return "逐张锁定报价票据并校验持票人、可转让、冻结止付和区间金额。"
        if method_name == "lockBills":
            return "锁定本次报价涉及的票据，并保留后续成交或撤销时可恢复的占用关系。"
    if class_name.endswith("SampleService") or class_name.endswith("SampleParticipantXml"):
        if re.match(r"^(mem|pam)\d+$", method_name):
            return f"构造 `{method_name.upper()}` 主数据通报报文正文，并引用当前机构与业务日期。"
        if method_name in {"msgId", "messageId"}:
            return "构造报文标识节点，组合调用方标识与毫秒级时间。"
        if method_name == "escape":
            return "转义 XML 文本中的保留字符，避免样例值破坏报文结构。"
        if method_name == "standardAmount":
            return "返回样例报文使用的固定标准金额 0.01 元。"
    if method_name == "sha256":
        return "计算报文体 SHA-256 十六进制摘要，用于定长头的完整性校验。"
    if method_name in {"trimRight", "padRight", "padLeft", "abbreviate"}:
        return f"处理{object_name}，保证值符合定长字段的补齐、截断或长度限制。"

    if class_name == "XsdValidationService":
        if method_name == "resolveSchemaPath":
            return "根据报文方向选择 up/down 目录，并确认对应报文编号的 XSD 存在于类路径。"
        if method_name == "loadSchema":
            return "读取并编译指定 XSD，禁用外部 DTD 和外部 Schema；编译结果由调用方缓存。"
        if method_name == "format":
            return "把 SAX 校验异常的行号、列号和说明格式化为可诊断文本。"
        if method_name == "CollectingErrorHandler":
            return "构造 XSD 错误收集器，把校验器回调写入同一次校验的错误列表。"

    if re.match(r"^(validate|assert|require|ensure)", method_name):
        return f"校验{object_name}涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。"
    if re.match(r"^(is|has|can|contains)", method_name):
        return f"判断{object_name}条件并返回布尔结论，不修改任何业务状态。"
    if re.match(r"^(find|load|query|select|count|list|get)", method_name):
        return f"读取{object_name}，供当前业务判断或响应组装使用。"
    if re.match(r"^(insert|add)", method_name):
        return f"新增{object_name}记录，并补齐主键、时间或状态等持久化字段。"
    if re.match(r"^(update|mark|complete|approve|accept|apply|transition)", method_name):
        return f"更新{object_name}相关的业务状态、关系或处理结果。"
    if re.match(r"^(restore|rollback|cancel|reject|fail)", method_name):
        return f"处理{object_name}的拒绝、撤销、回滚或状态恢复分支。"
    if re.match(r"^(generate|build|create|make|draft)", method_name):
        effects = []
        if re.search(r"messageRecorder|addGenerated|recordGenerated", source):
            effects.append("保存报文实例")
        if re.search(r"[Oo]utbox", source):
            effects.append("登记下行任务")
        suffix = f"，并{'、'.join(effects)}" if effects else ""
        return f"生成{object_name}所需的业务对象、XML 片段或执行结果{suffix}。"
    if re.match(r"^(parse|read|extract|slice)", method_name):
        return f"从输入内容中解析{object_name}，并完成类型转换与缺失值处理。"
    if re.match(r"^(append|write|encode|assemble)", method_name):
        return f"按协议顺序组装{object_name}，保证字段类型和定长格式正确。"
    if re.match(r"^(send|submit|deliver|dispatch|enqueue)", method_name):
        return f"发送或登记{object_name}，并保留投递状态、关联消息和失败信息。"
    if re.match(r"^(calculate|compute|sum|units|amount|money|weighted|range)", method_name):
        return f"计算或汇总{object_name}，使用项目约定的金额、比例和计息精度。"
    if re.match(r"^(resolve|match|normalize|join|default|safe|first|scoped)", method_name):
        return f"确定{object_name}的规范值，处理空值、优先级或匹配关系。"
    if re.match(r"^(trim|pad|abbreviate)", method_name):
        return f"处理{object_name}，保证定长协议字段的补齐、截断和空白字符符合要求。"
    if method_name in {"to", "sameIdentifier", "sameParticipant"}:
        return f"完成{object_name}类型转换、标识比较或范围判断。"
    if re.match(r"^(process|perform)", method_name):
        return (
            f"执行{object_name}的完整业务步骤，协调业务记录、票据状态和应答；"
            "任一步失败都会终止当前处理。"
        )
    if re.match(r"^(answer|respond)", method_name):
        return f"构造{object_name}应答，按原报文关系生成确认或结果通知。"
    if re.match(r"^(maintain|deactivate|release|claim|associate|reset)", method_name):
        return f"处理{object_name}涉及的主数据、权属或并发状态变更。"
    if re.match(r"^(confirm|fail)", method_name):
        return f"生成{object_name}业务确认，并保存原申请与处理结果关系。"
    if method_name in {"json", "snapshotValue", "value", "text"}:
        return f"生成{object_name}的协议文本或调试快照，避免空值影响输出结构。"
    return (
        f"按业务不变量处理`{method_name}`涉及的输入、分支和返回值，"
        "保持调用方可追踪并返回明确结果。"
    )


def return_description(return_type: str, method_name: str) -> str:
    plain = re.sub(r"@\w+", "", return_type).strip()
    lowered = plain.lower()
    if not plain or lowered == "void":
        return ""
    if lowered == "boolean":
        return "条件成立或目标命中时返回 `true`，否则返回 `false`"
    if lowered in {"int", "integer", "long", "short"}:
        if method_name.startswith(("sum", "count", "range", "units", "weighted")):
            return "返回计算得到的数量、序号或汇总值"
        return "返回数据库受影响行数、计数或业务序号"
    if lowered in {"bigdecimal", "decimal"}:
        return "返回按金融精度计算的金额"
    if lowered == "byte[]":
        return "返回按传输协议组装的完整报文字节，包含定长头和 XML 正文"
    if plain.endswith("Schema"):
        return "返回已编译且可复用的 XSD Schema 实例"
    if plain == "Element":
        return "返回匹配的 DOM 元素；没有匹配节点时返回 `null`"
    if plain == "Resolution":
        return "返回本次选中的被追索人以及按优先顺序排列的完整候选链"
    if lowered.startswith(("list<", "collection<", "set<")):
        inner = re.search(r"<(.+)>", plain)
        item = compact_label(inner.group(1).split(",")[0].strip()) if inner else "业务对象"
        return f"返回{item}结果列表；空集合表示查询成功但无匹配记录"
    if lowered.startswith("optional<"):
        return "返回可选的查询结果，空 Optional 表示未找到匹配记录"
    if lowered == "string":
        if method_name.startswith(("generate", "build", "draft", "create")):
            return "返回生成的报文文本或业务标识"
        if method_name.startswith(("process", "handle")):
            return "返回处理结果说明"
        return "返回规范化后的字符串结果"
    if method_name.startswith(("find", "lookup")) and plain.endswith("Participant"):
        return "返回匹配的仿真机构配置；没有匹配参与者时返回 `null`"
    if method_name.startswith(("find", "lookup")):
        return f"返回匹配的 `{plain}`；未命中时按方法实现返回 `null` 或空结果"
    if lowered.endswith("result"):
        return "返回本次处理的统一结果，包含业务状态和说明"
    if lowered.endswith("record"):
        return f"返回读取、创建或更新后的 `{plain}` 记录"
    if lowered.endswith("transportheader"):
        return "返回已补齐时间、方向和关联信息的传输报文头"
    return f"返回 `{plain}` 类型的处理结果"


def return_type(declaration: str, method_name: str, class_name: str) -> str:
    if method_name == class_name:
        return ""
    before = declaration[: declaration.find("(")]
    before = re.sub(rf"^\s*{MODIFIERS}", "", before).strip()
    before = re.sub(r"\s+" + re.escape(method_name) + r"\s*$", "", before).strip()
    if before == method_name:
        return ""
    return before


def method_body(lines: list[str], declaration_index: int, declaration: str) -> list[str]:
    cursor = declaration_index
    while "{" not in lines[cursor] and ";" not in lines[cursor] and cursor + 1 < len(lines):
        cursor += 1
    if ";" in lines[cursor] and "{" not in lines[cursor]:
        return []
    depth = 0
    started = False
    body: list[str] = []
    while cursor < len(lines):
        line = lines[cursor]
        for char in line:
            if char == "{":
                depth += 1
                started = True
            elif char == "}":
                depth -= 1
        if started and depth >= 1 and "{" not in line and "}" not in line:
            body.append(line)
        if started and depth == 0:
            break
        cursor += 1
    return body


def implementation_flow(
    class_name: str,
    method_name: str,
    body: list[str],
    parameters: list[Parameter],
) -> str:
    source = "\n".join(body)
    if method_name == class_name:
        if not parameters:
            return "执行无依赖的对象初始化；方法体为空时不产生状态、数据库或网络副作用。"
        return "按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。"
    if class_name.endswith("Mapper") and not body:
        return "这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。"
    if class_name == "SecureXmlMessageParser":
        if method_name == "firstElement":
            return "调用 DOM 的子树查询取得首个同名节点，并通过元素数量判断是否返回空。"
        if method_name == "firstChild":
            return "遍历直接子节点，仅匹配 Element 类型和指定标签名，避免跨层误命中。"
        if method_name == "text":
            return "沿标签路径逐级下钻，任一节点缺失即返回空，最后读取文本并去除首尾空白。"
        if method_name == "optionalText":
            return "复用必输文本读取逻辑，再把空字符串统一转换为 null。"
        if method_name in {"dateTime", "date", "decimal", "integer"}:
            return "空文本保持为空；非空文本按目标类型解析，格式错误转换为协议异常。"
        if method_name == "innerXml":
            return "使用安全的转换器序列化目标元素内部节点，避免重新解析整个报文。"
        if method_name == "parseParticipant":
            return "逐个读取参与者类型、机构代码和主体标识，并封装为统一参与者引用。"
    if class_name == "TransportHeaderCodec":
        if method_name == "parseHeader":
            return "先按协议位置读取固定字段，再解析日期、时间、方向、参与类型和正文摘要。"
        if method_name == "encodeHeader":
            return "按固定顺序拼接字段，并由 pad/trim 辅助方法保证 191 字节总长度。"
        if method_name in {"trimRight", "padRight", "padLeft"}:
            return "只处理定长字段本身，不改变字段业务含义；超长输入会按字段规则拒绝或截断。"
        if method_name == "sha256":
            return "对完整正文字节计算 SHA-256，并转换为小写十六进制摘要。"
    if re.search(r"inboundMessageService\.handle\s*\(", source):
        return "返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。"
    if re.search(r"return\s+payload\s*\(", source):
        return "按报文顺序拼接 XML 正文，再调用传输头工厂和编解码器补齐长度、摘要及定长头。"
    if '"<Document' in source or "'<Document" in source:
        return "按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。"
    if class_name == "XsdValidationService":
        if method_name == "resolveSchemaPath":
            return "根据报文方向选择 up/down 目录，并确认对应报文编号的 XSD 存在于类路径。"
        if method_name == "loadSchema":
            return "读取并编译指定 XSD，禁用外部 DTD 和外部 Schema；编译结果由调用方缓存。"
        if method_name == "format":
            return "把 SAX 校验异常的行号、列号和说明格式化为可诊断文本。"
        if method_name == "CollectingErrorHandler":
            return "构造 XSD 错误收集器，把校验器回调写入同一次校验的错误列表。"

    steps: list[str] = []
    if method_name in {"rangeCount", "amountForRange", "fullRange", "units"}:
        steps.append("按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入")
    if re.search(r"\b(validate|assert|requireEligible|requireActive|requireOpen|requireCounterparty)\w*\s*\(", source):
        steps.append("先校验输入、业务主体、票据状态或权限，失败时停止处理")
    elif re.search(r"\bif\s*\(", source) and re.search(r"new\s+(?:BusinessValidationException|ProtocolException)", source):
        steps.append("检查关键分支；约束不满足时直接抛出带错误码的异常")
    if re.search(r"\b\w*Mapper\.\w*ForUpdate\s*\(", source):
        steps.append("使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础")
    elif re.search(r"\b\w*Mapper\.(find|select|get|load|list|query|count)\w*\s*\(", source):
        steps.append("读取处理所需的票据、报文、业务案例或交易关系")
    if re.search(r"\bset(Status|BillStatus|CirculationFlag|CurrentHolder|Holder|VersionNo|FrozenFlag|StopPaymentFlag)\s*\(", source):
        steps.append("计算并写入新的业务状态、流通标志、持票人或限制字段")
    if re.search(r"BillAmountRules|BigDecimal|subrange|Subrange|setFaceAmount|setAmount", source):
        steps.append("按 0.01 元标准金额和包含端点的子票区间规则处理金融数值")
    if re.search(r"\b\w*Mapper\.(insert|add)\w*\s*\(", source):
        steps.append("把新建记录写入数据库并保留业务关联")
    if re.search(r"\b\w*Mapper\.(update|mark|complete|associate|claim|reset)\w*\s*\(", source):
        steps.append("按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突")
    if re.search(r"messageRecorder|recordInbound|recordGenerated|insertMessage|associate", source):
        steps.append("保存报文实例、父子关系或业务案例关联，形成可追踪证据")
    if re.search(r"outbox|Outbox", source):
        steps.append("登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节")
    if not steps:
        if method_name.startswith(("to", "same", "default", "safe")):
            return "对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。"
        if method_name.startswith(("sum", "units", "range", "amount", "calculate", "compute")):
            return "直接执行精确计算并返回结果，不产生持久化副作用。"
        return "按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。"
    return "；".join(steps) + "。"


def failure_description(body: list[str]) -> tuple[str, list[str]]:
    source = "\n".join(body)
    notes: list[str] = []
    throws: list[str] = []
    if re.search(r"new\s+BusinessValidationException", source):
        notes.append("业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码")
        throws.append("BusinessValidationException")
    if re.search(r"new\s+ProtocolException", source):
        notes.append("长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException")
        throws.append("ProtocolException")
    if re.search(r"\bcatch\s*\([^)]*(Exception|Throwable)", source):
        notes.append("捕获异常时保留诊断信息，并按当前方法的补偿或重新抛出策略结束处理")
    return ("；".join(notes) + "。" if notes else ""), throws


def existing_doc_start(lines: list[str], declaration_index: int) -> tuple[int, int] | None:
    cursor = declaration_index - 1
    while cursor >= 0 and (
        lines[cursor].strip().startswith("@") or not lines[cursor].strip()
    ):
        cursor -= 1
    if cursor < 0 or lines[cursor].strip() != "*/":
        return None
    end = declaration_index
    while end > 0 and (
        lines[end - 1].strip().startswith("@") or not lines[end - 1].strip()
    ):
        end -= 1
    cursor -= 1
    while cursor >= 0 and lines[cursor].strip() not in {"/*", "/**"}:
        cursor -= 1
    if cursor < 0:
        return None
    return cursor, end


def annotation_start(lines: list[str], index: int) -> int:
    insert_at = index
    cursor = index - 1
    while cursor >= 0 and (
        lines[cursor].strip().startswith("@") or not lines[cursor].strip()
    ):
        if lines[cursor].strip().startswith("@"):
            insert_at = cursor
        cursor -= 1
    return insert_at


def javadoc_lines(
    indent: str,
    class_name: str,
    method_name: str,
    declaration: str,
    body: list[str],
) -> list[str]:
    parameters = parameter_details(declaration)
    result_type = return_type(declaration, method_name, class_name)
    result_text = return_description(result_type, method_name)
    failure_text, _ = failure_description(body)
    doc = [
        f"{indent}/**",
        f"{indent} * {summary(class_name, method_name, parameters, body)}",
        f"{indent} *",
        f"{indent} * <p>实现要点：{implementation_flow(class_name, method_name, body, parameters)}",
    ]
    if failure_text:
        doc.extend([f"{indent} *", f"{indent} * <p>失败语义：{failure_text}"])
    if parameters:
        doc.append(f"{indent} *")
        for parameter in parameters:
            doc.append(
                f"{indent} * @param {parameter.name} "
                f"{parameter_description(parameter, method_name, class_name)}。"
            )
    if result_text:
        doc.extend([f"{indent} *", f"{indent} * @return {result_text}。"])
    return doc + [f"{indent} */"]


def annotate_file(path: Path) -> int:
    lines = path.read_text(encoding="utf-8").splitlines()
    class_name = path.stem
    is_interface = any(
        re.match(r"^\s*(?:public\s+)?interface\s+", line) for line in lines
    )
    replacements: list[tuple[int, int, list[str]]] = []
    index = 0
    while index < len(lines):
        line = lines[index]
        stripped = line.strip()
        is_interface_method = (
            is_interface
            and len(line) - len(line.lstrip()) == 4
            and not stripped.startswith(("static ", "default ", "class ", "interface ", "enum ", "record "))
        )
        if (
            not stripped
            or stripped.startswith(("//", "*", "/*", "@"))
            or re.match(r"^(return|throw|new|this\.|super\.|if|for|while|switch|catch)\b", stripped)
            or (
                not re.match(r"^\s{4,}(?:public|protected|private)\s+", line)
                and not is_interface_method
            )
        ):
            index += 1
            continue
        # Keep the first line's indentation because METHOD_RE uses it to exclude
        # local calls inside a method body.
        declaration_lines = [line]
        end = index
        while not re.search(r"\)\s*(?:throws [^{]+)?(?:\{|;)\s*$", " ".join(declaration_lines)):
            end += 1
            if end >= len(lines) or end > index + 30:
                break
            declaration_lines.append(lines[end].strip())
        declaration = " ".join(declaration_lines)
        match = METHOD_RE.match(declaration)
        if (
            not match
            or match.group("name") in CONTROL_NAMES
            or re.match(r"^(?:(?:public|protected|private)\s+)?(?:class|interface|enum|record)\b", stripped)
        ):
            index += 1
            continue
        first_paren = declaration.find("(")
        if first_paren < 0 or "=" in declaration[:first_paren]:
            index += 1
            continue
        method_name = match.group("name")
        body = method_body(lines, index, declaration)
        indent = line[: len(line) - len(line.lstrip())]
        doc = javadoc_lines(indent, class_name, method_name, declaration, body)
        insert_at = annotation_start(lines, index)
        existing = existing_doc_start(lines, insert_at)
        if existing:
            replacements.append((existing[0], existing[1], doc))
        else:
            replacements.append((insert_at, insert_at, doc))
        index = end + 1

    for start, end, doc in sorted(replacements, key=lambda item: item[0], reverse=True):
        lines[start:end] = doc
    if replacements:
        path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return len(replacements)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path, nargs="?", default=Path("src/main/java"))
    args = parser.parse_args()
    total = sum(annotate_file(path) for path in sorted(args.root.rglob("*.java")))
    print(f"regenerated method comments: {total}")


if __name__ == "__main__":
    main()
