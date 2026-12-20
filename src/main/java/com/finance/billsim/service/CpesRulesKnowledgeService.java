package com.finance.billsim.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * CPES V1.4 协议编码规范、票据状态流转矩阵、业务交互时序、语义校验规则、
 * 27 项 AR/NT 通知触发场景与完整错误码知识库（只读权威查询服务）。
 *
 * <p><b>职责契约：</b>为 MCP / OpenAPI / Skill / CLI 提供结构化、可按主题与关键字精准过滤的
 * 规则知识查询能力，使 AI 助手在编码、联调与排错时直接获取与当前仿真器代码 100% 一致的规范定义，
 * 不产生任何数据库或状态副作用。
 */
@Service
public class CpesRulesKnowledgeService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CpesRulesKnowledgeService.class);
    private static final String KNOWLEDGE_VERSION = "2026.12.09.2";
    private static final String UI_FLOW_ATLAS_RESOURCE = "cpes-flows/business-flows-atlas.json";

    private final Map<String, Object> protocolSpec;
    private final Map<String, Object> stateMachine;
    private final List<Map<String, Object>> businessFlows;
    private final List<Map<String, Object>> validationRules;
    private final List<Map<String, Object>> notificationScenarios;
    private final List<Map<String, Object>> errorCodes;

    /**
     * 构造 CPES 业务与协议规则知识库并初始化全部不可变规则索引。
     */
    public CpesRulesKnowledgeService() {
        this.protocolSpec = buildProtocolSpec();
        this.stateMachine = buildStateMachine();
        this.businessFlows = buildBusinessFlows();
        this.validationRules = buildValidationRules();
        this.notificationScenarios = buildNotificationScenarios();
        this.errorCodes = buildErrorCodes();
    }

    /**
     * 按主题（{@code topic}）及可选领域、报文号、关键字查询 CPES 规则与流转知识库。
     *
     * @param topic 主题：OVERVIEW / PROTOCOL_SPEC / STATE_MACHINE / BUSINESS_FLOWS /
     *              VALIDATION_RULES / NOTIFICATION_SCENARIOS / ERROR_CODES。
     * @param domain 可选领域/分组过滤（如 NES / CES_TRADE / SECURITY_GATES / AR / NT / HEADER）。
     * @param messageCode 可选报文号过滤（支持简写如 NES.006 / CIM.031 / CES.004）。
     * @param keyword 可选关键字模糊过滤。
     * @return 结构化规则知识响应映射。
     */
    public Map<String, Object> query(String topic, String domain, String messageCode, String keyword) {
        String safeTopic = (topic == null || topic.trim().isEmpty())
            ? "OVERVIEW"
            : topic.trim().toUpperCase(Locale.ROOT);
        String dom = normalizeFilter(domain);
        String msg = normalizeFilter(messageCode);
        String kw = normalizeFilter(keyword);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("version", KNOWLEDGE_VERSION);
        out.put("topic", safeTopic);

        if ("OVERVIEW".equals(safeTopic)) {
            out.put("availableTopics", Arrays.asList(
                topicDesc("PROTOCOL_SPEC", "191B 定长报头逐字节规范、33 位 MsgId、30 位包号/子票区间、XML 声明与 SM2/PKCS#7 签名规范"),
                topicDesc("STATE_MACHINE", "票据状态 × 流通状态完整流转矩阵、拆包子票不合并保留规则、冻结/止付阻断与日终流转规则"),
                topicDesc("BUSINESS_FLOWS", "端到端业务交互时序图谱（安全入网、NES 非交易、CES 交易/再贴现、CIM 通用、CAS 清算、MEM 主体、CCM 公共控制、日终）"),
                topicDesc("VALIDATION_RULES", "超越 XSD 的核心业务语义校验规则与 CPES V1.4 计算公式（门禁、营业窗口、出票同法人、贴现/回购、贸易背景三档、追索）"),
                topicDesc("NOTIFICATION_SCENARIOS", "全部 27 项官方 CIM.019(AR01-AR15) 与 CIM.018(NT01-NT12) 通知触发场景矩阵"),
                topicDesc("ERROR_CODES", "完整协议与业务错误码库（含触发阶段、根因与修复指引）")
            ));
            out.put("counts", buildCounts());
            out.put("validationDomains", Arrays.asList(
                "SECURITY_GATES", "BUSINESS_WINDOW", "ISSUE_AND_PARTY", "ENDORSEMENT_AND_SPLIT",
                "DISCOUNT_AND_PLEDGE", "PAYMENT_AND_RECOURSE", "TRADE_AND_REPO", "REDISCOUNT",
                "TRADE_INFO", "SUBJECTS_MEM", "PUBLIC_CONTROL_CCM"
            ));
            out.put("flowFamilies", Arrays.asList(
                "SECURITY_ONBOARDING", "CCM", "PKM", "NES", "MEM", "PAM", "CES_TRADE", "CES_REDISCOUNT", "CIM", "DAY_END"
            ));
            out.put("tip", "查询单条报文的完整 XSD 字段树（含可选节点、choice、正则/长度/枚举）与官方 XML 样例，请配合调用 cpes_protocol_assistant（mode=SCHEMA 或 mode=SAMPLE）。");
            return out;
        }

        if ("PROTOCOL_SPEC".equals(safeTopic)) {
            out.put("protocolSpec", protocolSpec);
            return out;
        }

        if ("STATE_MACHINE".equals(safeTopic)) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> allTransitions = (List<Map<String, Object>>) stateMachine.get("transitions");
            List<Map<String, Object>> matched = filterMaps(allTransitions, dom, msg, kw);
            out.put("billStatuses", stateMachine.get("billStatuses"));
            out.put("circulationFlags", stateMachine.get("circulationFlags"));
            out.put("splitRetentionRules", stateMachine.get("splitRetentionRules"));
            out.put("riskBlockingRules", stateMachine.get("riskBlockingRules"));
            out.put("transitionCount", matched.size());
            out.put("transitions", matched);
            return out;
        }

        if ("BUSINESS_FLOWS".equals(safeTopic)) {
            List<Map<String, Object>> matched = matchBusinessFlows(dom, msg, kw);
            boolean compactIndex = dom.isEmpty() && msg.isEmpty() && kw.isEmpty() && matched.size() > 8;
            List<Map<String, Object>> rendered = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> f : matched) {
                if (compactIndex) {
                    rendered.add(toCompactFlowSummary(f));
                } else {
                    rendered.add(enrichFlowWithNotificationsAndDocs(f));
                }
            }
            out.put("total", rendered.size());
            out.put("detailMode", compactIndex ? "INDEX_SUMMARY" : "FULL_HOP_BY_HOP");
            out.put("flows", rendered);
            if (compactIndex) {
                out.put("tip", "当前返回全部 " + rendered.size() + " 条业务流程目录索引（与前端业务流程展示页同源）；请传入 messageCode（如 NES.006 / CES.004）或 keyword（如 背书 / 贴现 / 质押式回购）获取完整逐跳报文时序、关键字段、异常分支与关联 AR/NT 通知。");
            } else {
                out.put("completenessRule", "以下 flows 与前端「业务流程展示页」及后端真实引擎 100% 同源。回答用户时请严格按 steps 顺序完整输出全部报文（含每一条 CIM.001.002 / CES.010.002 受理确认与回执、CIM.003.002 转发、CIM.025.001 票据明细、CIM.004.002 应答、CAS.001.002 清算，以及 failureBranch / extraBranches / relatedNotifications），严禁合并或省略任何中间报文。");
            }
            return out;
        }

        if ("VALIDATION_RULES".equals(safeTopic)) {
            List<Map<String, Object>> matched = filterMaps(validationRules, dom, msg, kw);
            out.put("total", matched.size());
            out.put("ruleGroups", matched);
            return out;
        }

        if ("NOTIFICATION_SCENARIOS".equals(safeTopic)) {
            List<Map<String, Object>> matched = filterMaps(notificationScenarios, dom, msg, kw);
            int triggeredCount = 0;
            int capabilityCount = 0;
            for (Map<String, Object> item : matched) {
                if ("triggered".equals(item.get("status"))) {
                    triggeredCount++;
                } else {
                    capabilityCount++;
                }
            }
            out.put("total", matched.size());
            out.put("triggeredCount", triggeredCount);
            out.put("capabilityCount", capabilityCount);
            out.put("messageMapping", mapOf(
                "CIM.019.001", "票据信息变更通知（AltrnRsn = AR01-AR15，共 15 项）",
                "CIM.018.001", "通用业务通知（NtType = NT01-NT12，共 12 项）"
            ));
            out.put("scenarios", matched);
            return out;
        }

        if ("ERROR_CODES".equals(safeTopic)) {
            List<Map<String, Object>> matched = filterMaps(errorCodes, dom, msg, kw);
            out.put("total", matched.size());
            out.put("errorCodes", matched);
            return out;
        }

        throw new AiAccessException(
            org.springframework.http.HttpStatus.BAD_REQUEST,
            "INVALID_RULES_TOPIC",
            "topic 仅支持 OVERVIEW / PROTOCOL_SPEC / STATE_MACHINE / BUSINESS_FLOWS / VALIDATION_RULES / NOTIFICATION_SCENARIOS / ERROR_CODES"
        );
    }

    private Map<String, Object> buildCounts() {
        @SuppressWarnings("unchecked")
        List<?> transitions = (List<?>) stateMachine.get("transitions");
        int triggered = 0;
        for (Map<String, Object> s : notificationScenarios) {
            if ("triggered".equals(s.get("status"))) {
                triggered++;
            }
        }
        Map<String, Object> counts = new LinkedHashMap<String, Object>();
        counts.put("stateTransitions", transitions.size());
        counts.put("businessFlows", businessFlows.size());
        counts.put("validationRuleGroups", validationRules.size());
        counts.put("notificationScenariosTotal", notificationScenarios.size());
        counts.put("notificationScenariosAutoTriggered", triggered);
        counts.put("notificationScenariosCapabilityOnly", notificationScenarios.size() - triggered);
        counts.put("errorCodes", errorCodes.size());
        return counts;
    }

    private Map<String, Object> topicDesc(String topic, String description) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("topic", topic);
        m.put("description", description);
        return m;
    }

    // ==================== 1. PROTOCOL_SPEC ====================

    private Map<String, Object> buildProtocolSpec() {
        Map<String, Object> spec = new LinkedHashMap<String, Object>();

        List<Map<String, Object>> headerFields = new ArrayList<Map<String, Object>>();
        addHeaderField(headerFields, 1, "BeginFlag", 0, 3, "固定", "{H:", "报头起始锚点，必须为 ASCII '{H:'");
        addHeaderField(headerFields, 2, "VersionId", 3, 3, "右补空格", "001", "协议版本号，固定 '001'");
        addHeaderField(headerFields, 3, "SenderId", 6, 6, "右补空格", "6位渠道号", "发送方业务办理渠道代码（票交所为 000000）");
        addHeaderField(headerFields, 4, "ReceiverId", 12, 6, "右补空格", "6位渠道号", "接收方渠道代码（上行填 000000；全市场广播为 999999）");
        addHeaderField(headerFields, 5, "OriginalSender", 18, 6, "右补空格", "6位渠道号", "原始发起渠道代码");
        addHeaderField(headerFields, 6, "OriginalReceiver", 24, 6, "右补空格", "6位渠道号", "原始接收渠道代码");
        addHeaderField(headerFields, 7, "OriginalSendDate", 30, 8, "定长", "yyyyMMdd", "原始发送日期（与当前票交所营业日一致）");
        addHeaderField(headerFields, 8, "OriginalSendTime", 38, 6, "定长", "HHmmss", "原始发送时间");
        addHeaderField(headerFields, 9, "MessageType", 44, 20, "右补空格", "如 NES.006.001", "CPES 报文编号（右补空格至 20 字节）");
        addHeaderField(headerFields, 10, "TransportMessageId", 64, 20, "右补空格", "20位数字", "通信级报文标识（通常取 33 位 MsgId 后 20 位）");
        addHeaderField(headerFields, 11, "TransportReferenceId", 84, 20, "右补空格", "20位数字", "通信级参考标识（无关联填 20 个 0）");
        addHeaderField(headerFields, 12, "Direction", 104, 1, "定长", "U 或 D", "报文方向：U=上行（参与方→票交所），D=下行（票交所→参与方）");
        addHeaderField(headerFields, 13, "Priority", 105, 1, "定长", "0~3", "报文优先级");
        addHeaderField(headerFields, 14, "EncryptFlag", 106, 1, "定长", "N 或 0", "加密标志（模拟器不使用 SM4 传输信封）");
        addHeaderField(headerFields, 15, "BodyLength", 107, 8, "左补0", "8位数字", "XML 正文 UTF-8 真实字节长度（含 <?xml ...?> 声明，非字符数）");
        addHeaderField(headerFields, 16, "BodyChecksum", 115, 64, "定长", "64位小写HEX", "XML 正文完整 UTF-8 字节的 SHA-256 十六进制摘要");
        addHeaderField(headerFields, 17, "OriginalSenderType", 179, 1, "定长", "0 / 1 / 空格", "原发送方类型（0=平台/直连机构, 1=非直连, 空格=票交所）");
        addHeaderField(headerFields, 18, "OriginalReceiverType", 180, 1, "定长", "0 / 1 / 空格", "原接收方类型（同上）");
        addHeaderField(headerFields, 19, "Reserve", 181, 7, "定长", "7个空格", "保留字段");
        addHeaderField(headerFields, 20, "EndFlag", 188, 3, "固定", "}\\r\\n", "报头结束锚点，必须为 ASCII '}\\r\\n'（总长严格 191 字节）");
        spec.put("transportHeader191B", mapOf(
            "totalLengthBytes", 191,
            "encoding", "US-ASCII",
            "inboundEndpoint", "POST /exchange/inbound (Content-Type: application/octet-stream)",
            "fields", headerFields
        ));

        spec.put("xmlPrologAndXsdRules", mapOf(
            "mandatoryProlog", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document>",
            "rules", Arrays.asList(
                "第 0 字节必须是 '<?xml version=\"1.0\" encoding=\"UTF-8\"?>' 并紧凑衔接 '<Document>'（依据概述分册 V1.4 §2.1 & §2.5.2）",
                "严格禁止 UTF-8 BOM（EF BB BF）→ 报错 XML_BOM_INVALID",
                "严格禁止前导空格/回车/换行 → 报错 XML_LEADING_WHITESPACE_INVALID",
                "严格禁止省略或使用非 UTF-8/非 1.0 声明 → 报错 XML_DECLARATION_REQUIRED / XML_DECLARATION_INVALID",
                "严格禁止 DOCTYPE / XXE 外部实体声明",
                "BodyLength 与 BodyChecksum 必须覆盖包含 <?xml ...?> 声明在内的完整紧凑 UTF-8 字节",
                "上行报文严格匹配 xsd/up/<MsgCode>.xsd，下行严格匹配 xsd/down/<MsgCode>.xsd，绝不跨方向回退",
                "CIM.003.002 内嵌 <ReqMsgInf> 原申请报文片段必须省略 <?xml ...?>"
            )
        ));

        spec.put("msgIdRules", mapOf(
            "totalLength", 33,
            "format", "<6位渠道号><8位当前票交所营业日yyyyMMdd><9位参与者代码><10位流水号>",
            "rules", Arrays.asList(
                "前 6 位必须等于传输头 SenderId（渠道代码）",
                "第 7~14 位必须等于当前票交所营业日 sim_business_date（非自然日）",
                "第 15~23 位为 9 位机构参与者代码；渠道级报文（CCM.005/008/013、PKM.001/003）固定填 000000000",
                "同渠道重复提交相同 MsgId 走幂等回放并返回专属应答（CCM.005→CCM.006、PKM.001→PKM.002、MEM.008/011→MEM.009/012、CES.*→CES.010、其余→CIM.001），且保留原 REJECTED 结果",
                "不同渠道复用同一 MsgId 直接拒绝并报错 MESSAGE_ID_CONFLICT"
            )
        ));

        spec.put("packageNoAndSubrangeRules", mapOf(
            "packageNoLength", 30,
            "packageNoStructure", "1位种类(5=AC01银票/财票, 6=AC02商票) + 12位出票人开户行行号 + 8位出票登记日期(yyyyMMdd) + 8位当日流水 + 1位校验位",
            "billMedia", "仅支持电票 CdMedia=ME02",
            "subrangeFormat", "12位起始序号,12位截止序号（如 000000000001,000001000000，标准分包单位 StdAmt=0.01 元）",
            "splitRetentionRule", "拆包发起业务后若被拒签（SU01）、撤销（CIM.002）或日终清退，严格遵循 CPES 规范保留已拆出的子票区间，不回并（mergeBack）到父票剩余区间"
        ));

        spec.put("signatureRules", mapOf(
            "algorithm", "SM2 + SM3（无 SM4 信封、无 CA 链/CRL/OCSP/HSM）",
            "coverage", "签名摘要仅覆盖 <MainBody>...</MainBody> 原文，不含 <?xml ...?> 与 <Document>",
            "ccm013", "CCM.013.002 使用真实自签 SM2 证书生成/验证 PKCS#7 SignedData（兼容 Attached/Detached、MIME Base64、GM/T 0010 OID）",
            "pkm", "PKM.001/003 验证 PtcptSgntr SM2 裸签是否与该渠道已绑定的有效 CCM.013 证书匹配（默认策略 ENFORCE）",
            "exchangeDownlink", "票交所下行报文（含 CCM.001/002/004/009/010、CIM/CES/CAS 等）携带真实 SM2/SM3 CdesSgntr"
        ));

        spec.put("prcCdRules", mapOf(
            "length", 9,
            "structure", "系统类型(1位 R/C/E/M/U/F/B/Z) + 节点类型(1位 0/1/2) + 信息类型(1位 I/W/O/S) + 处理结果(1位 0=成功, 1-9=失败) + 功能板块(2位) + 信息编号(3位)",
            "successRule", "常规处理成功返回 <系统><节点>I000000（如 R0I000000、E0I000000、F2I000000）；《安全控制分册》5.2 规定 PKM.002.001 加密公钥申请应答专属成功码为 F0I002000（第3位 I、第4位 0）",
            "errorRule", "业务错误（第3位 O）与系统错误（第3位 S）的第 4 位处理结果位必须为 1-9（不可为 0），例如模拟器默认失败码 R0O100001、拒绝码 R0O100002、PKM.002 失败码 F0O100001（规范示例 R1O1AB003）"
        ));
        return spec;
    }

    private void addHeaderField(
        List<Map<String, Object>> list,
        int index,
        String name,
        int offset,
        int length,
        String padding,
        String format,
        String description
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("index", index);
        m.put("field", name);
        m.put("offset", offset);
        m.put("endExclusive", offset + length);
        m.put("length", length);
        m.put("padding", padding);
        m.put("format", format);
        m.put("description", description);
        list.add(m);
    }

    // ==================== 2. STATE_MACHINE ====================

    private Map<String, Object> buildStateMachine() {
        Map<String, Object> sm = new LinkedHashMap<String, Object>();
        sm.put("billStatuses", Arrays.asList("已出票", "已承兑", "已收票", "已到期", "已结清", "已终止"));
        sm.put("circulationFlags", Arrays.asList("待收票", "可流通", "处理中", "已质押", "追索中", "已结束"));
        sm.put("splitRetentionRules", Arrays.asList(
            "所有拆包业务（NES.006/007/009/011 等）从源票切出目标子票并保留余票，余票保持可流通",
            "拆出的子票在被拒签（CIM.004 SU01）、撤销（CIM.002）或日终清退（NT06/NT07）时，恢复为「可流通」但保留原拆分子票区间，不合并回父票",
            "下游 NES.008/010/011/012/013/015/016、CIM.002/004/023 与日终任务均按精确 bill_id 或 (package_no, range_start, range_end) 加锁"
        ));
        sm.put("riskBlockingRules", Arrays.asList(
            "frozen_flag=1（司法冻结）、stop_payment_flag=1（止付）或 risk_status 非空（RS01-RS06）时，阻断背书/贴现/质押/交易/到期自动提示付款等流转业务",
            "transferability_mark=EM01（不得转让）阻断背书转让、贴现、质押及交易流转，需先经 NES.015 撤销不得转让标记",
            "已到期且未结清票据不再允许普通背书/贴现/交易，应进入提示付款（NES.011）、主动付款（NES.016）或拒付追索（NES.012/013）"
        ));

        List<Map<String, Object>> tr = new ArrayList<Map<String, Object>>();
        addTransition(tr, "NES", "ISSUE", "NES.001.001", "出票信息登记", "无（新建票据）", "已出票 / 待收票", "已出票 / 待收票（单步生效）", "拒绝不建票", "AC01 出票人≠收款人，AC02 承兑人≠收款人；仅 ME02 电票");
        addTransition(tr, "NES", "ACCEPTANCE", "NES.002.001", "提示承兑", "已出票 / 待收票", "已出票 / 处理中（CIM.025 为 TF0302 在途快照）", "已承兑 / 待收票", "已出票 / 待收票", "承兑人通过 CIM.004 签收 SU00/SU01");
        addTransition(tr, "NES", "COLLECTION", "NES.003.001", "提示收票", "已承兑 / 待收票（或已出票未承兑按类型）", "已承兑 / 处理中", "已收票 / 可流通", "已承兑 / 待收票", "收款人签收后成为首任持票人，可开始流转");
        addTransition(tr, "NES", "GUARANTEE", "NES.004.001", "票据保证", "已出票/已承兑/已收票（非终态、非冻结）", "原状态 / 处理中", "保持原票据状态 / 恢复原流通标志（登记保证人）", "恢复原状态", "承兑保证签收成功额外触发 CIM.019 AR05 通知出票人");
        addTransition(tr, "NES", "ENDORSEMENT", "NES.006.001", "背书转让（支持拆包）", "已收票 / 可流通（且非 EM01/非冻结）", "已收票 / 处理中（拆包时仅子票进处理中）", "已收票 / 可流通（持票人变更为被背书人）", "已收票 / 可流通（拆包子票保留区间不回并）", "支持多次背书与回头票记录，每手分配 behavior_seq");
        addTransition(tr, "NES", "DISCOUNT", "NES.007.001", "贴现（BC08 买断 / BC09 回购）", "已收票 / 可流通（非 EM01/非冻结）", "已收票 / 处理中", "BC08: 已收票/可流通(贴入人持票)；BC09: 已收票/已质押或受限待赎回", "已收票 / 可流通", "ST01 线上 DVP 需工作日且未过 cutoff，清算完成后下发 CAS.001");
        addTransition(tr, "NES", "DISCOUNT_REDEMPTION", "NES.008.001", "回购式贴现赎回（BC10）", "回购式贴现有效期内（贴入人/原贴出人）", "已收票 / 处理中", "已收票 / 可流通（权属回归原贴出人，触发 CAS.001 RE4022）", "恢复回购贴现态", "到期未赎回由日终 DiscountMaturityService 推进并触发 AR11");
        addTransition(tr, "NES", "PLEDGE", "NES.009.001", "票据质押", "已收票 / 可流通（非冻结）", "已收票 / 处理中", "已收票 / 已质押（登记质权人）", "已收票 / 可流通", "质押期间不可背书/贴现/交易，到期自动提示付款路由至质权人");
        addTransition(tr, "NES", "PLEDGE_RELEASE", "NES.010.001", "质押解除", "已收票 / 已质押", "已收票 / 处理中", "已收票 / 可流通（清除质权人）", "已收票 / 已质押", "由质权人发起、出质人签收（或按原质押关系校验）");
        addTransition(tr, "NES", "PROMPT_PAYMENT", "NES.011.001", "提示付款（含 10:00 到期自动发起）", "已收票或已到期 / 可流通（或已质押由质权人）", "原状态 / 处理中", "清算成功 → 已结清 / 已结束（settled_flag=1）", "拒付(SU01) → 已到期 / 追索中（提前提示付款拒付不自动转 BC14）", "到期日非工作日顺延；DVP 失败恢复状态并可触发 AR07");
        addTransition(tr, "NES", "RECOURSE_NOTICE", "NES.012.001", "追索通知", "已到期 / 追索中（或已拒付）", "已到期 / 追索中（记录追索案例）", "被追索人可发起 NES.013 清偿", "可通过 CIM.002 撤销在途追索通知", "受连带责任链与可追索前手范围约束（可查 cpes_get_recourse_liability_map）");
        addTransition(tr, "NES", "RECOURSE_SETTLEMENT", "NES.013.001", "追索同意清偿", "存在有效追索通知（NES.012）", "已到期 / 处理中", "全额结清→已结清/已结束(settled_flag=1)；非终局清偿→清偿人获再追索权；触发 AR04", "已到期 / 追索中", "虚拟机构立即签收同步完成清算");
        addTransition(tr, "NES", "BILL_WITHDRAW", "NES.014.001", "撤票申请（未用退回）", "已出票或已承兑 / 待收票", "单步生效", "已终止 / 已结束（触发 CIM.019 AR02）", "校验失败保持原态", "仅出票人可发起，须尚未被收款人签收");
        addTransition(tr, "NES", "TRANSFERABILITY_REVOKE", "NES.015.001", "不得转让标记撤销", "已收票 / 可流通且带 EM01", "单步生效", "保持已收票 / 可流通（标记改为 EM00）", "校验失败保持 EM01", "解除背书/贴现/交易禁止限制");
        addTransition(tr, "NES", "ACTIVE_PAYMENT", "NES.016.001", "主动付款", "已到期 / 可流通或存在在途提示付款", "已到期 / 处理中", "清算成功 → 已结清 / 已结束（若替代在途提示付款则触发 NT05）", "恢复原态", "由承兑人主动发起付款结清");
        addTransition(tr, "CIM", "GENERAL_CANCEL", "CIM.002.002", "通用业务撤销", "存在待应答业务（ACCEPTANCE_PENDING / WAIT_EXTERNAL_RESPONSE / RECOURSE_NOTIFIED）", "单步撤销", "原在途业务置为已撤销，票据恢复至发起前状态（拆包子票保留区间）", "已签收/已终结则冲突拒绝", "与 CIM.004 共享 sim_business_case 行锁防并发竞争");
        addTransition(tr, "CIM", "BILL_FREEZE", "CIM.023.001", "司法冻结 / 解冻", "非终态票据", "单步生效", "同步更新 frozen_flag / risk_status，触发 CIM.019 AR09 通知持票人与质权人", "校验失败保持原态", "冻结态阻断所有常规流转");
        addTransition(tr, "CES", "TRADE_BUYOUT", "CES.001/028", "转贴现买断成交（BT01）", "已收票 / 可流通（金融机构持票、未到期、非回头/非冻结）", "挂牌/报价锁定目标子票", "成交清算后持票机构变更为买方（仍为已收票/可流通），下发 CES.003 + CAS.001(RE1011)", "终止(CES.012)或撤销(CES.031)释放票据锁定", "支持对话报价(CES.001)、意向询价(CES.013)与点击成交(CES.028)");
        addTransition(tr, "CES", "TRADE_PLEDGE_REPO", "CES.004/033", "质押式回购成交（BT02 / 匿名点击）", "已收票 / 可流通（金融机构持票、未到期）", "报价/提票锁定目标子票", "首期成交后票据置为「已质押」，下发 CES.006 + CAS.001(RE1021)；到期日终解押回「可流通」+ CAS.001(RE1022)", "终止/超时释放锁定", "SetAmt = BuyAmt - PayInt，SetAmt2 = BuyAmt");
        addTransition(tr, "CES", "TRADE_BUYOUT_REPO", "CES.007.002", "买断式回购成交（BT03）", "已收票 / 可流通（金融机构持票、未到期）", "报价锁定目标子票", "首期成交过户给逆回购方 + CAS.001(RE1031)；到期日终权属返还正回购方 + CAS.001(RE1032)", "终止释放锁定", "到期返还由 TradeRepoMaturityService 执行");
        addTransition(tr, "CES", "REDISCOUNT", "CES.020/022", "再贴现（RBT02 质押 / RBT01 买断）", "已收票 / 可流通且机构具人行受理关系与足够授信", "申请待人行审批（锁定票据）", "人行同意后：RBT02→已质押（到期日终解押 RE3022），RBT01→过户人行（仅 ST02）", "人行退回(CES.024)或机构作废(CES.025)释放锁定", "RBT01 强锁 ST02；校验余额(authType=2)与月累额(authType=3)");
        addTransition(tr, "DAY_END", "DAY_END_LIFECYCLE", "DAY_END", "日终生命周期推进", "到期 T-1 待收票 / 到期日未结清 / 未应答业务 / 到期回购", "批量推进", "T-1 待收票→已终止(AR01)；到期未结清→已到期/逾期(AR03)；未应答→清退(NT06/NT07)；未成交报价→超时终止(CES.012/032/037)", "不适用", "营业日仅由 BUSINESS_DATE_SWITCH 推进；联调测到期请用 cpes_time_warp_bill");
        sm.put("transitions", tr);
        return sm;
    }

    private void addTransition(
        List<Map<String, Object>> list,
        String domain,
        String businessCode,
        String messageCode,
        String name,
        String allowedPreStates,
        String inFlightState,
        String onAcceptState,
        String onRejectOrCancelState,
        String keyRules
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("domain", domain);
        m.put("businessCode", businessCode);
        m.put("messageCode", messageCode);
        m.put("name", name);
        m.put("allowedPreStates", allowedPreStates);
        m.put("inFlightState", inFlightState);
        m.put("onAcceptState", onAcceptState);
        m.put("onRejectOrCancelState", onRejectOrCancelState);
        m.put("keyRules", keyRules);
        list.add(m);
    }

    // ==================== 3. BUSINESS_FLOWS ====================

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> buildBusinessFlows() {
        List<Map<String, Object>> flows = new ArrayList<Map<String, Object>>();

        // 1) 从前端「业务流程展示页」同源导出的 36 条完整逐跳流程图谱（CCM/PKM/NES/MEM/PAM）
        flows.addAll(loadUiFlowAtlas());

        // 2) 补齐前端尚未建档的 17 条同等逐跳颗粒度完整流程（安全入网总链、NES.008/012/013/016、CIM.002/023/024/031、CES全系、日终）
        flows.add(detailedFlow(
            "SECURITY_ONBOARDING", "ONBOARDING_3_STAGE", "CCM.013+CCM.005+PKM.001/003", "新渠道三级安全门禁完整入网流程",
            "新接入外部业务办理渠道按严格顺序完成证书绑定、渠道登录、获取票交所公钥与登记本渠道公钥四步入网，全链路 8 条报文。",
            Arrays.asList("CCM.013.002", "CIM.001.002", "CCM.005.002", "CCM.006.002", "PKM.001.001", "PKM.002.001", "PKM.003.001"),
            Arrays.asList(
                hop(1, "U", "外部渠道", "票交所", "CCM.013.002", "渠道证书变更公告（CC00）", "携带 PKCS#7 SignedData 签名与自签 SM2 证书上送绑定申请"),
                hop(2, "D", "票交所", "外部渠道", "CIM.001.002", "通用业务确认（证书绑定）", "验签通过后落库 sim_channel_certificate，返回 R0I000000 成功确认"),
                hop(3, "U", "外部渠道", "票交所", "CCM.005.002", "渠道登录申请（TpMk=TM00）", "MsgId 参与者段固定填 000000000，申请建立渠道级登录会话"),
                hop(4, "D", "票交所", "外部渠道", "CCM.006.002", "登录退出应答", "会话置为 LOGGED_IN 并返回成功登录应答（重复登录幂等返回）"),
                hop(5, "U", "外部渠道", "票交所", "PKM.001.001", "加密公钥申请", "携带 MbrId=发送渠道与 PtcptSgntr SM2 裸签向票交所申请系统加密公钥"),
                hop(6, "D", "票交所", "外部渠道", "PKM.002.001", "加密公钥申请应答", "验证证书裸签通过后下发票交所当前有效 SM2 公钥（DER HEX）"),
                hop(7, "U", "外部渠道", "票交所", "PKM.003.001", "渠道加密公钥登记", "上送渠道自身 SM2 加密公钥并附 PtcptSgntr 裸签验证"),
                hop(8, "D", "票交所", "外部渠道", "CIM.001.002", "通用业务确认（PKM登记）", "登记完成，三级安全准入门禁全部通过，可正常收发业务报文")
            ),
            mapOf("title", "门禁拦截分支", "chain", Arrays.asList("未完成对应阶段即发送业务报文", "门禁拒绝并返回 CIM.001.002（CES.* 返回 CES.010.002）"), "examples", "CERTIFICATE_NOT_BOUND / CHANNEL_NOT_LOGGED_IN / PKM_NOT_REGISTERED / CHANNEL_FAULT"),
            Arrays.asList(branch("一键代办", "AUTO_ONBOARD_ALL", "联调测试可直接调用 cpes_channel_security_onboarding(action=\"AUTO_ONBOARD_ALL\") 自动补齐缺失门禁")),
            "可用 cpes_check_channel_readiness 检查五维就绪度，用 cpes_channel_security_onboarding(AUTO_ONBOARD_ALL) 一键入网"
        ));

        flows.add(detailedFlow(
            "NES", "NES.008", "NES.008.001", "回购式贴现赎回申请（BC10）",
            "回购式贴现（BC09）在回购开放日至截止日窗口内，由原贴出人或贴入人发起赎回申请，经对手签收与清算（DVP/FOP）后票据权属归还原贴出人。",
            Arrays.asList("NES.008.001", "CIM.001.002", "CIM.003.002", "CIM.025.001", "CIM.004.002", "CAS.001.002", "CIM.019.001"),
            Arrays.asList(
                hop(1, "U", "赎回发起方渠道", "票交所", "NES.008.001", "回购式贴现赎回申请", "提交原回购贴现票据包号、子票区间、赎回金额与清算方式（ST01 DVP / ST02 FOP）"),
                hop(2, "D", "票交所", "赎回发起方渠道", "CIM.001.002", "通用业务确认（受理回执）", "校验处于回购开放窗口且票据有效后，置票据为处理中并返回 R0I000000 受理确认"),
                hop(3, "D", "票交所", "赎回接收方渠道", "CIM.003.002", "通用业务转发", "向对手方转发原 NES.008.001 赎回申请正文"),
                hop(4, "D", "票交所", "赎回接收方渠道", "CIM.025.001", "票据详细信息下发", "成对下发处于处理中的票据主档与流转历史快照"),
                hop(5, "U", "赎回接收方渠道", "票交所", "CIM.004.002", "通用业务应答（SU00/SU01）", "接收方回复同意（SU00）或拒绝（SU01）赎回"),
                hop(6, "D", "票交所", "赎回接收方渠道", "CIM.001.002", "通用业务确认（应答回执）", "向接收方确认 CIM.004.002 已受理"),
                hop(7, "D", "票交所", "赎回发起方渠道", "CIM.004.002", "通用业务应答转发（最终结果）", "将 SU00/SU01 最终应答结果回推给发起方"),
                hop(8, "D", "票交所", "赎回双方渠道", "CAS.001.002", "通用结算结果通知（RE4022）", "SU00 且清算完成后下发 RE4022（R20 成功/R21 失败），成功时权属回归原贴出人并恢复可流通")
            ),
            mapOf("title", "失败与逾期分支", "chain", Arrays.asList("未到回购开放日或已过截止日 → CIM.001.002 拒绝", "SU01 拒签或 DVP 清算失败 → 恢复回购式贴现态"), "examples", "过回购截止日未赎回，由日终 DiscountMaturityService 标记逾期并下发 CIM.019.001（AR11）"),
            Arrays.asList(branch("在途撤销分支", "CIM.002.002", "对手方未应答前发起方可上送 CIM.002.002 撤销在途赎回，票交所回 CIM.001.002 并转发 CIM.002.002 给对手方")),
            "可用 cpes_time_warp_bill(openRepoWindow=true) 快速将回购贴现票切入赎回窗口"
        ));

        flows.add(detailedFlow(
            "NES", "NES.012", "NES.012.001", "追索通知申请（BC14）",
            "票据到期被拒付（已到期/追索中）后，持票人按连带责任链向出票人、承兑人、保证人或前手背书人发出追索通知，无需对手方签收即进入在途追索。",
            Arrays.asList("NES.012.001", "CIM.001.002", "CIM.003.002", "CIM.025.001", "CIM.002.002"),
            Arrays.asList(
                hop(1, "U", "追索人（当前持票人）渠道", "票交所", "NES.012.001", "追索通知申请", "提交票据包号/子票区间、追索类型（RT00 拒付追索/RT01 非拒付追索）、追索金额与被追索人名单"),
                hop(2, "D", "票交所", "追索人渠道", "CIM.001.002", "通用业务确认（追索受理）", "校验票据已拒付且被追索人在合法连带责任链内，登记追索案例（RECOURSE_NOTIFIED）并返回 R0I000000"),
                hop(3, "D", "票交所", "被追索人渠道", "CIM.003.002", "通用业务转发", "向各被追索人渠道转发原 NES.012.001 追索通知正文"),
                hop(4, "D", "票交所", "被追索人渠道", "CIM.025.001", "票据详细信息下发", "成对下发含完整背书与拒付历史的票据详情，供被追索人发起 NES.013 同意清偿")
            ),
            mapOf("title", "校验失败分支", "chain", Arrays.asList("票据未拒付、提前提示付款拒付或被追索人不在合法前手链内 → CIM.001.002 拒绝"), "examples", "回头票等复杂责任链可先调 cpes_get_recourse_liability_map 确认合法被追索人范围"),
            Arrays.asList(branch("撤销追索分支", "CIM.002.002", "在被追索人发起清偿前，追索人可上送 CIM.002.002 撤销在途追索通知（RECOURSE_NOTIFIED），票交所回 CIM.001.002 并转发 CIM.002.002 通知被追索人")),
            "发起追索前可用 cpes_get_recourse_liability_map 预演连带责任链"
        ));

        flows.add(detailedFlow(
            "NES", "NES.013", "NES.013.001", "追索同意清偿申请（BC15）",
            "被追索人收到追索通知后发起同意清偿申请，经追索人签收并完成资金清算（DVP/FOP）后，全额终局清偿直接结清票据，非终局清偿则清偿人取得再追索权。",
            Arrays.asList("NES.013.001", "CIM.001.002", "CIM.003.002", "CIM.025.001", "CIM.004.002", "CAS.001.002", "CIM.019.001"),
            Arrays.asList(
                hop(1, "U", "被追索人（清偿人）渠道", "票交所", "NES.013.001", "同意清偿申请", "提交关联追索票据包号/子票区间、清偿金额与清算方式（ST01 DVP / ST02 FOP）"),
                hop(2, "D", "票交所", "被追索人渠道", "CIM.001.002", "通用业务确认（受理回执）", "校验存在有效追索通知，置票据为处理中并返回 R0I000000 受理确认"),
                hop(3, "D", "票交所", "追索人渠道", "CIM.003.002", "通用业务转发", "向追索人转发 NES.013.001 同意清偿申请正文"),
                hop(4, "D", "票交所", "追索人渠道", "CIM.025.001", "票据详细信息下发", "成对下发票据详细信息快照"),
                hop(5, "U", "追索人渠道", "票交所", "CIM.004.002", "通用业务应答（SU00/SU01）", "追索人回复同意清偿（SU00）或拒绝（SU01）；虚拟机构自动签收并即时推进清算"),
                hop(6, "D", "票交所", "追索人渠道", "CIM.001.002", "通用业务确认（应答回执）", "向追索人确认 CIM.004.002 已受理"),
                hop(7, "D", "票交所", "被追索人渠道", "CIM.004.002", "通用业务应答转发（最终结果）", "向清偿人回推最终签收结果"),
                hop(8, "D", "票交所", "清偿双方渠道", "CAS.001.002", "通用结算结果通知", "清算完成后下发 R20 成功/R21 失败；终局清偿置已结清/已结束（settled_flag=1），非终局清偿转移再追索权"),
                hop(9, "D", "票交所", "其他被追索人与承兑人渠道", "CIM.019.001 (AR04)", "票据信息变更通知（追索清偿）", "清偿成功后向其他被追索人及承兑人下发 AR04 变更通知")
            ),
            mapOf("title", "拒签与清算失败分支", "chain", Arrays.asList("SU01 拒签或 DVP 清算失败（R21） → 票据恢复已到期/追索中，可重新发起清偿"), "examples", "ST01 DVP 排队时可用 cpes_complete_pending_clearing 推进成功或失败"),
            Arrays.asList(branch("在途撤销分支", "CIM.002.002", "追索人签收前，清偿人可发 CIM.002.002 撤销同意清偿申请")),
            "可配合 cpes_query_recourses 查看追索台账、责任链与清偿记录"
        ));

        flows.add(detailedFlow(
            "NES", "NES.016", "NES.016.001", "主动付款申请（BC16）",
            "票据到期未结清时由承兑人主动向当前持票人发起付款结清，经持票人签收并完成资金清算后票据结清；若存在在途提示付款则自动终止原提示付款并下发 NT05。",
            Arrays.asList("NES.016.001", "CIM.001.002", "CIM.003.002", "CIM.025.001", "CIM.004.002", "CAS.001.002", "CIM.018.001"),
            Arrays.asList(
                hop(1, "U", "承兑人渠道", "票交所", "NES.016.001", "主动付款申请", "由承兑人发起，提交票据包号/子票区间、付款金额与清算方式（ST01/ST02）"),
                hop(2, "D", "票交所", "承兑人渠道", "CIM.001.002", "通用业务确认（受理回执）", "校验承兑人身份及票据到期状态，置票据处理中并返回 R0I000000"),
                hop(3, "D", "票交所", "持票人渠道", "CIM.003.002", "通用业务转发", "向当前持票人转发主动付款申请"),
                hop(4, "D", "票交所", "持票人渠道", "CIM.025.001", "票据详细信息下发", "成对下发票据详细信息快照"),
                hop(5, "U", "持票人渠道", "票交所", "CIM.004.002", "通用业务应答（SU00/SU01）", "持票人确认收款（SU00）或拒绝（SU01）"),
                hop(6, "D", "票交所", "持票人渠道", "CIM.001.002", "通用业务确认（应答回执）", "向持票人确认应答已接收"),
                hop(7, "D", "票交所", "承兑人渠道", "CIM.004.002", "通用业务应答转发", "向承兑人回推最终应答结果"),
                hop(8, "D", "票交所", "付款双方渠道", "CAS.001.002", "通用结算结果通知", "清算成功后票据置为已结清/已结束（settled_flag=1）"),
                hop(9, "D", "票交所", "原提示付款相关方（如替代在途提示付款）", "CIM.018.001 (NT05)", "通用业务通知（原在途提示付款终止）", "若主动付款替代了在途 NES.011 提示付款，则向相关渠道下发 NT05 通知")
            ),
            mapOf("title", "拒签与失败分支", "chain", Arrays.asList("非承兑人发起或未到期 → CIM.001.002 拒绝", "SU01 拒签或 DVP 失败 → 恢复原到期状态"), "examples", "冻结/止付票据禁止主动付款结清"),
            Arrays.asList(branch("跨渠道结清通知", "CIM.018.001 (NT10)", "跨渠道结清成功按业务通知规则下发结算完成通知")),
            "可配合 cpes_query_payments 查询主动付款与 DVP 清算记录"
        ));

        flows.add(detailedFlow(
            "CIM", "CIM.002", "CIM.002.002", "通用业务撤销",
            "在对手方尚未应答（ACCEPTANCE_PENDING / WAIT_EXTERNAL_RESPONSE / RECOURSE_NOTIFIED）前，由原申请发起方撤销在途非交易业务；拆包子票撤销后保留拆分区间不回并。",
            Arrays.asList("CIM.002.002", "CIM.001.002"),
            Arrays.asList(
                hop(1, "U", "原业务发起方渠道", "票交所", "CIM.002.002", "通用业务撤销申请", "携带 <OrgnlMsgId> 原业务申请报文 ID 与 <AplPsnInf> 申请人信息提交撤销"),
                hop(2, "D", "票交所", "原业务发起方渠道", "CIM.001.002", "通用业务确认（撤销结果）", "按 sim_business_case 行锁（与 CIM.004 互斥防并发）校验未终结后，置原案例 CANCELED、恢复票据发起前状态并返回 R0I000000"),
                hop(3, "D", "票交所", "原业务对手方渠道", "CIM.002.002", "通用业务撤销通知转发", "经原案例 expectedSignerChannel 向对手方转发 CIM.002.002 告知原申请已撤销，无需再签收")
            ),
            mapOf("title", "撤销冲突与失败分支", "chain", Arrays.asList("对手方已签收/已拒绝/案例已完结 → CIM.001.002 返回冲突拒绝", "非原发起方撤销 → 权限校验拒绝"), "examples", "拆包后撤销严格保留子票区间（不 mergeBack 回母票）"),
            Arrays.asList(branch("与 NES.014 撤票区别", "未用退回 vs 在途撤销", "NES.014 用于彻底作废未收票的票据（终态已终止）；CIM.002 用于撤回尚未签收的在途申请（如承兑/收票/背书/贴现/质押/追索通知）")),
            "可通过 cpes_query_cancellations 查看撤销记录与前后状态对比"
        ));

        flows.add(detailedFlow(
            "CIM", "CIM.023", "CIM.023.001", "司法冻结 / 解冻登记",
            "对非终态票据执行冻结或解冻登记，同步更新 frozen_flag 与 risk_status，并向持票人与质权人渠道推送 CIM.019.001（AR09）变更通知。",
            Arrays.asList("CIM.023.001", "CIM.001.002", "CIM.019.001"),
            Arrays.asList(
                hop(1, "U", "冻结/解冻发起渠道", "票交所", "CIM.023.001", "票据冻结/解冻申请", "提交精确票据包号、子票区间、操作类型（冻结/解冻）与原因说明"),
                hop(2, "D", "票交所", "发起渠道", "CIM.001.002", "通用业务确认", "同步更新票据 frozen_flag 与 risk_status 后返回 R0I000000 成功确认"),
                hop(3, "D", "票交所", "当前持票人及质权人渠道", "CIM.019.001 (AR09)", "票据信息变更通知（冻结/解冻）", "向受影响的持票人与质权人推送 AR09 通知，冻结态阻断背书/贴现/质押/交易与自动提示付款")
            ),
            mapOf("title", "校验失败分支", "chain", Arrays.asList("票据已结清/已终止、重复冻结或未冻结时解冻 → CIM.001.002 返回失败码"), "examples", "冻结态与止付态均通过 BillStatusChangeService 与 risk_status 强同步"),
            Collections.<Map<String, Object>>emptyList(),
            "可通过 cpes_initiate_business 或 cpes_create_scenario_bill(steps:[{stepType:\"FREEZE\"}]) 演练"
        ));

        flows.add(detailedFlow(
            "CIM", "CIM.024", "CIM.024.001", "票据详细信息查询",
            "渠道按 CQT01/CQT03 授权维度实时查询票据当前主档快照，纯只读无写锁，返回带 BizCtrlInf 的 CIM.025.001（不含 HistoryInf）。",
            Arrays.asList("CIM.024.001", "CIM.025.001"),
            Arrays.asList(
                hop(1, "U", "查询渠道", "票交所", "CIM.024.001", "票据详细信息查询申请", "提交查询类型（CQT01/CQT03）、票据包号与子票区间"),
                hop(2, "D", "票交所", "查询渠道", "CIM.025.001", "票据详细信息查询应答", "授权通过返回完整票面快照 + BizCtrlInf（不含 HistoryInf，含 DwrInf/AcptPsnInf/PyeeInf/RlvBnkInf/DsctBnkInf）；无权限仅返回失败 BizCtrlInf")
            ),
            mapOf("title", "无权限或查无此票分支", "chain", Arrays.asList("CQT01/CQT03 授权校验不通过或票据不存在 → 直接返回仅含失败 BizCtrlInf 的 CIM.025.001"), "examples", "注意与业务转发触发的 CIM.025.001 区分：业务转发带 HistoryInf 且无 BizCtrlInf"),
            Collections.<Map<String, Object>>emptyList(),
            "可用 cpes_send_raw_inbound 直接发 CIM.024.001 验证实时响应"
        ));

        flows.add(detailedFlow(
            "CIM", "CIM.031", "CIM.031.001", "贸易背景信息登记与查询（CIM.031/032/033）",
            "按 (票据包号, 子票区间, 票据行为 BB01/BB02, 行为序号 behavior_seq) 登记合同、发票、其他凭证、附件及 ExtInfs，并支持 CIM.032/033 授权查询回放。",
            Arrays.asList("CIM.031.001", "CIM.001.002", "CIM.032.001", "CIM.033.001"),
            Arrays.asList(
                hop(1, "U", "登记渠道", "票交所", "CIM.031.001", "贸易背景信息登记申请", "提交票据基础信息、票据行为（BB01承兑/BB02背书等）、买卖双方账户、合同/发票/其他凭证与附件"),
                hop(2, "D", "票交所", "登记渠道", "CIM.001.002", "通用业务确认（登记结果）", "按运行时参数 trade.validation.mode（OFF/BASIC/STRICT）与 documentLimit（1~200）校验落库，返回 R0I000000"),
                hop(3, "U", "查询渠道", "票交所", "CIM.032.001", "贸易背景信息查询申请", "携带 DraftBasicInf 与查询范围发起授权查询"),
                hop(4, "D", "票交所", "查询渠道", "CIM.033.001", "贸易背景信息查询应答", "原样回显 DraftBasicInf 并回放已登记的合同/发票/凭证、票据与银行账户组件及 ExtInfs")
            ),
            mapOf("title", "三档校验拒绝分支", "chain", Arrays.asList("OFF 仅校验结构；BASIC 增加单据规则；STRICT 额外校验主体/子票区间/登记日/供应链门禁 → 失败回 CIM.001.002"), "examples", "同一票据的多次背书按 behavior_seq 独立建档，互不覆盖"),
            Collections.<Map<String, Object>>emptyList(),
            "可用 cpes_query_trade_info 查看登记台账与明细"
        ));

        flows.add(detailedFlow(
            "CES_TRADE", "CES.001", "CES.001.002", "转贴现买断对话报价与成交（BT01）",
            "金融机构间通过对话报价（CES.001）达成转贴现买断交易，支持多票清单、拆包子票锁定、买卖双方往返修改报价（QuoteOp=1），成交后双边下发成交单与 DVP/FOP 清算结果。",
            Arrays.asList("CES.001.002", "CES.010.002", "CES.002.002", "CES.011.002", "CES.003.002", "CES.012.002", "CAS.001.002", "CIM.025.001"),
            Arrays.asList(
                hop(1, "U", "报价发起机构渠道", "票交所", "CES.001.002", "转贴现对话报价申请（QuoteOp=0 新增）", "指定交易方向（TDD01买入/TDD02卖出）、结算方式（TS01/TS03 强制 ST01 DVP，TS02 可选 ST01/ST02）、利率与多票清单，锁定目标子票"),
                hop(2, "D", "票交所", "报价发起机构渠道", "CES.010.002", "交易通用确认（报价受理）", "校验业务窗口、持票权属与报价要素后返回 CES.010.002（注意 CES 族用 CES.010 而非 CIM.001）"),
                hop(3, "D", "票交所", "报价对手机构渠道", "CES.002.002", "转贴现对话报价通知（转发）", "按对手方视角翻转方向后转发报价明细，供对手修改、成交或终止"),
                hop(4, "U/D", "买方或卖方机构（可选）", "票交所→对手方", "CES.001.002 (QuoteOp=1) → CES.010 + CES.002", "往返修改对话报价", "校验不可改字段，OrgnlMsgId 关联最新转发报文 ID，票交所确认并再次翻转方向转发"),
                hop(5, "U", "应答机构渠道", "票交所", "CES.011.002", "对话报价回复（RecCmd=0 成交 / 1 终止）", "应答方确认成交（0）或手工终止报价（1）"),
                hop(6, "D", "票交所", "应答机构渠道", "CES.010.002", "交易通用确认（回复受理）", "向应答机构确认 CES.011.002 已受理"),
                hop(7, "D", "票交所", "买卖双方渠道", "CES.003.002", "转贴现成交单通知（双边方向翻转）", "RecCmd=0 成交后双边下发成交单，分别呈现买方/卖方视角"),
                hop(8, "D", "票交所", "买卖双方渠道", "CAS.001.002 (RE1011)", "通用结算结果通知（转贴现结算）", "资金清算完成后双边下发 RE1011，票据权属过户至买方（仍为已收票/可流通）"),
                hop(9, "D", "票交所", "买方机构渠道", "CIM.025.001", "票据详细信息下发（权属明细）", "向新持票机构下发过户后的票据详情快照")
            ),
            mapOf("title", "终止与超时分支", "chain", Arrays.asList("RecCmd=1 手工终止 → 双边下发 CES.012.002（RefCmd=0）并释放票据锁定", "日终未成交超时 → TradeDayEndExpiryService 双边下发 CES.012.002（RefCmd=1）"), "examples", "门禁或营业窗口拒绝统一返回 CES.010.002"),
            Collections.<Map<String, Object>>emptyList(),
            "可用 cpes_query_trade_eligible_bills + cpes_trade_and_rediscount_action(DIALOGUE_INITIATE/MODIFY/RESPOND) 一键演练"
        ));

        flows.add(detailedFlow(
            "CES_TRADE", "CES.004", "CES.004.002", "质押式回购对话报价、成交与到期解押（BT02）",
            "正回购方（CRD02）与逆回购方（CRD01）通过 CES.004 对话报价达成质押式回购：SetAmt = BuyAmt - PayInt、SetAmt2 = BuyAmt；首期成交后票据置为「已质押」，到期日终自动解押并双边下发 RE1022。",
            Arrays.asList("CES.004.002", "CES.010.002", "CES.005.002", "CES.011.002", "CES.006.002", "CES.012.002", "CAS.001.002", "CIM.025.001"),
            Arrays.asList(
                hop(1, "U", "回购发起机构渠道", "票交所", "CES.004.002", "质押式回购对话报价（QuoteOp=0）", "指定回购方向（CRD01逆回购/CRD02正回购）、回购期限、利率、首期/到期结算金额与质押票据清单"),
                hop(2, "D", "票交所", "回购发起机构渠道", "CES.010.002", "交易通用确认（报价受理）", "校验公式（SetAmt=BuyAmt-PayInt, SetAmt2=BuyAmt）与票据权属，锁定子票并返回 CES.010.002"),
                hop(3, "D", "票交所", "对手机构渠道", "CES.005.002", "质押式回购对话报价转发", "按双边视角翻转 CRD01/CRD02 后转发给对手方"),
                hop(4, "U/D", "买卖双方（可选）", "票交所→对手方", "CES.004.002 (QuoteOp=1) → CES.010 + CES.005", "往返修改质押式回购报价", "支持往返修改报价，不可改字段强校验"),
                hop(5, "U", "应答机构渠道", "票交所", "CES.011.002", "对话报价回复（RecCmd=0 成交 / 1 终止）", "应答机构回复成交或终止"),
                hop(6, "D", "票交所", "应答机构渠道", "CES.010.002", "交易通用确认（回复受理）", "向应答机构确认收到 CES.011.002"),
                hop(7, "D", "票交所", "正逆回购双方渠道", "CES.006.002", "质押式回购成交单通知（双边）", "双边下发成交单，票据流通状态变更为「已质押」"),
                hop(8, "D", "票交所", "正逆回购双方渠道", "CAS.001.002 (RE1021)", "首期结算结果通知", "首期清算完成后双边下发 RE1021，并向相关方下发 CIM.025.001"),
                hop(9, "D", "票交所日终（到期日）", "正逆回购双方渠道", "CAS.001.002 (RE1022)", "到期解押结算结果通知", "到期由 TradeRepoMaturityService 自动解押（票据恢复可流通）并双边下发 RE1022")
            ),
            mapOf("title", "终止与超时分支", "chain", Arrays.asList("RecCmd=1 手工终止 → 双边 CES.012.002（RefCmd=0）释放锁定", "日终未成交 → 双边 CES.012.002（RefCmd=1）"), "examples", "成交金额与利息可用 cpes_calculate_cpes_formula(formulaType=\"PLEDGED_REPO\") 精确预验"),
            Collections.<Map<String, Object>>emptyList(),
            "可用 cpes_trade_and_rediscount_action 发起并在 cpes_query_trades 查报价与成交单"
        ));

        flows.add(detailedFlow(
            "CES_TRADE", "CES.007", "CES.007.002", "买断式回购对话报价、成交与到期返还（BT03）",
            "正逆回购方通过 CES.007 达成买断式回购：首期成交票据过户给逆回购方并双边下发 RE1031；到期日终权属自动返还正回购方并双边下发 RE1032。",
            Arrays.asList("CES.007.002", "CES.010.002", "CES.008.002", "CES.011.002", "CES.009.002", "CES.012.002", "CAS.001.002", "CIM.025.001"),
            Arrays.asList(
                hop(1, "U", "发起机构渠道", "票交所", "CES.007.002", "买断式回购对话报价（QuoteOp=0）", "提交方向（CRD01/CRD02）、回购期限、利率与标的票据清单"),
                hop(2, "D", "票交所", "发起机构渠道", "CES.010.002", "交易通用确认（报价受理）", "校验并锁定票据后回 CES.010.002"),
                hop(3, "D", "票交所", "对手机构渠道", "CES.008.002", "买断式回购对话报价转发", "翻转方向转发给对手方（支持 QuoteOp=1 往返修改）"),
                hop(4, "U", "应答机构渠道", "票交所", "CES.011.002", "对话报价回复（RecCmd=0/1）", "应答成交或终止"),
                hop(5, "D", "票交所", "应答机构渠道", "CES.010.002", "交易通用确认（回复受理）", "确认收到应答"),
                hop(6, "D", "票交所", "正逆回购双方渠道", "CES.009.002", "买断式回购成交单通知（双边）", "双边下发买断式回购成交单"),
                hop(7, "D", "票交所", "正逆回购双方渠道", "CAS.001.002 (RE1031) + CIM.025.001", "首期结算与过户明细", "首期过户给逆回购方并双边下发 RE1031 及权属详情"),
                hop(8, "D", "票交所日终（到期日）", "正逆回购双方渠道", "CAS.001.002 (RE1032)", "到期权属返还结算通知", "到期由 TradeRepoMaturityService 将权属返还正回购方并双边下发 RE1032")
            ),
            mapOf("title", "终止与超时分支", "chain", Arrays.asList("RecCmd=1 或日终超时 → 双边下发 CES.012.002（RefCmd=0/1）释放锁定"), "examples", "所有 CES.* 上行门禁拒绝均回 CES.010.002"),
            Collections.<Map<String, Object>>emptyList(),
            "可用 cpes_calculate_cpes_formula(formulaType=\"BUYOUT_REPO\") 核验双期金额"
        ));

        flows.add(detailedFlow(
            "CES_TRADE", "CES.013", "CES.013.002", "意向询价发布、增量修改与撤销（CES.013/015/017 → 019）",
            "覆盖转贴现意向询价（CES.013/014）、质押式回购意向询价（CES.015/016）与买断式回购意向询价（CES.017/018），上行无 OrgnlMsgId，支持全市场或定向 SndList 转发、增量修改及 CES.019 撤销。",
            Arrays.asList("CES.013.002", "CES.014.002", "CES.015.002", "CES.016.002", "CES.017.002", "CES.018.002", "CES.019.002", "CES.010.002"),
            Arrays.asList(
                hop(1, "U", "询价发起机构", "票交所", "CES.013 / CES.015 / CES.017", "意向询价新增或修改", "上行不填 OrgnlMsgId；SendRange=0 定向必填 SndList；AddBlist 严格 6 字段；BT01 期限枚举 TM000..TM360"),
                hop(2, "D", "票交所", "询价发起机构", "CES.010.002", "交易通用确认（受理）", "校验通过后返回 CES.010.002"),
                hop(3, "D", "票交所", "全市场或 SndList 定向机构", "CES.014 / CES.016 / CES.018", "意向询价通知转发", "新增全量转发，修改增量转发给目标机构"),
                hop(4, "U/D", "原询价机构（可选）", "票交所→目标机构", "CES.019.002 → CES.010 + 下行 CES.019", "撤销意向询价", "票交所确认后向原接收范围广播带 CdesSgntr 的下行 CES.019.002")
            ),
            mapOf("title", "校验失败分支", "chain", Arrays.asList("SendRange=0 缺 SndList、AddBlist 字段不齐或期限枚举非法 → CES.010.002 拒绝"), "examples", "询价本身不锁定票据权属，达成意向后转入对话报价或点击成交"),
            Collections.<Map<String, Object>>emptyList(),
            "可通过 cpes_trade_and_rediscount_action(INQUIRY_*) 与 cpes_query_trades(ledger=\"inquiries\") 演练"
        ));

        flows.add(detailedFlow(
            "CES_TRADE", "CES.028", "CES.028.002", "点击成交挂牌、部分成交、撤销与日终失效（CES.028–032）",
            "挂牌方通过 CES.028 按 TrdScope 发布点击报价，对手方通过 CES.030 应答成交（支持部分票据成交），未成交部分可由挂牌方 CES.031 撤销或日终 CES.032(OS02) 自动失效。",
            Arrays.asList("CES.028.002", "CES.010.002", "CES.029.002", "CES.030.002", "CES.031.002", "CES.032.002", "CES.003.002", "CAS.001.002"),
            Arrays.asList(
                hop(1, "U", "点击报价方渠道", "票交所", "CES.028.002", "点击成交报价申请", "提交 TrdScope 交易范围、报价利率与 ACTIVE 票据清单，锁定挂牌子票"),
                hop(2, "D", "票交所", "点击报价方渠道", "CES.010.002", "交易通用确认（挂牌受理）", "校验并锁定票据后回 CES.010.002"),
                hop(3, "D", "票交所", "TrdScope 范围内机构", "CES.029.002", "点击成交报价转发", "仅转发 ACTIVE 状态票据给范围内机构"),
                hop(4, "U", "点击应答方渠道", "票交所", "CES.030.002", "点击成交应答（支持部分成交）", "携带 <QuoteInf> 汇总要素与选中票据清单发起点击成交"),
                hop(5, "D", "票交所", "应答方渠道", "CES.010.002", "交易通用确认（应答受理）", "确认收到 CES.030.002"),
                hop(6, "D", "票交所", "买卖双方渠道", "CES.003/006/009 + CAS.001.002", "成交单与清算通知", "成交部分双边下发成交单与清算结果；剩余 ACTIVE 票据继续挂牌（清算失败亦保留此前已成交部分）"),
                hop(7, "U/D", "挂牌方或日终", "票交所→相关机构", "CES.031.002 / CES.032.002 (OS02)", "点击报价撤销或日终失效", "主动发 CES.031 撤销剩余挂牌，或日终由 TradeDayEndExpiryService 下发 CES.032(OS02) 并释放剩余锁定")
            ),
            mapOf("title", "越权与清算失败分支", "chain", Arrays.asList("不在 TrdScope 范围内应答 → CES.010.002 拒绝", "某笔部分成交清算失败 → 仅回滚该笔、保留此前已完成的部分成交"), "examples", "支持在前端转贴现页手工应答 CES.030"),
            Collections.<Map<String, Object>>emptyList(),
            "可通过 cpes_trade_and_rediscount_action(CLICK_*) 与 cpes_query_trades(ledger=\"click\") 演练"
        ));

        flows.add(detailedFlow(
            "CES_TRADE", "CES.033", "CES.033.002", "匿名点击质押式回购撮合、提票与成交（CES.033–037）",
            "正逆回购方匿名提交点击报价（CES.033），票交所优先真实双向订单簿撮合后双边下发 CES.034 撮合结果，由正回购方（或逆回购发起关联）提交 CES.035 提票后双边下发 CES.006 成交单与 CAS.001（RE1021）。",
            Arrays.asList("CES.033.002", "CES.010.002", "CES.034.002", "CES.035.002", "CES.036.002", "CES.006.002", "CES.037.002", "CAS.001.002"),
            Arrays.asList(
                hop(1, "U", "正/逆回购方渠道", "票交所", "CES.033.002", "匿名点击回购报价申请", "提交 CRD01（逆回购）或 CRD02（正回购）匿名报价"),
                hop(2, "D", "票交所", "报价方渠道", "CES.010.002", "交易通用确认（报价受理）", "校验挂单并返回 CES.010.002"),
                hop(3, "D", "票交所", "撮合双方渠道", "CES.034.002", "匿名点击撮合成交通知", "优先真实相反方向订单簿撮合（无真实对手时走虚拟兜底），双边下发撮合结果"),
                hop(4, "U", "提票方渠道", "票交所", "CES.035.002", "匿名点击质押式回购提票", "按撮合结果提交合规质押票据清单（支持 CRD01 发起撮合后的关联提票）"),
                hop(5, "D", "票交所", "提票方渠道", "CES.010.002", "交易通用确认（提票受理）", "锁定质押票据并返回 CES.010.002"),
                hop(6, "D", "票交所", "正逆回购双方渠道", "CES.006.002 + CAS.001.002 (RE1021)", "成交单与首期清算通知", "双边下发质押式回购成交单与 RE1021，票据置为「已质押」（到期日终解押下发 RE1022）")
            ),
            mapOf("title", "撤销与日终失效分支", "chain", Arrays.asList("未撮合撤单发 CES.036.002 → 释放挂单", "日终未撮合/未提票超时 → TradeDayEndExpiryService 下发 CES.037.002（AQS04/DS05）"), "examples", "全部匿名回购台账可在 cpes_query_trades(ledger=\"anonymous\") 查询"),
            Collections.<Map<String, Object>>emptyList(),
            "可通过 cpes_trade_and_rediscount_action(ANON_*) 全链路驱动"
        ));

        flows.add(detailedFlow(
            "CES_REDISCOUNT", "CES.020", "CES.020.002", "再贴现申请、人行审批、退回作废与到期解押（CES.020–027）",
            "人行前置下发授信额度（CES.026）与受理关系（CES.027）；金融机构发起质押式再贴现（CES.020 RBT02）或买断式再贴现（CES.022 RBT01 强锁 ST02），经人行审批同意（CES.021/023）或退回（CES.024），未审批前可作废（CES.025）。",
            Arrays.asList("CES.026.002", "CES.027.002", "CES.020.002", "CES.022.002", "CES.010.002", "CES.021.002", "CES.023.002", "CES.024.002", "CES.025.002", "CAS.001.002"),
            Arrays.asList(
                hop(1, "D", "人民银行（前置）", "申请机构渠道", "CES.026.002 + CES.027.002", "再贴现授信通知与受理关系通知", "下发余额授信（authType=2）、月累额授信（authType=3）与人行受理关系"),
                hop(2, "U", "申请机构渠道", "票交所/人行", "CES.020.002 (RBT02 质押) / CES.022.002 (RBT01 买断)", "再贴现申请", "允许非交易员 UsrId/ComfirmUsrId；RBT01 强锁 ST02；校验双维度授信水位与受理关系并锁定票据"),
                hop(3, "D", "票交所", "申请机构渠道", "CES.010.002", "交易通用确认（申请受理）", "校验通过后登记再贴现申请并回 CES.010.002"),
                hop(4, "D", "人民银行", "申请机构渠道", "CES.021.002 (RBT02同意) / CES.023.002 (RBT01同意)", "人行审批通过成交通知", "审批通过（跨日审批重算利息）：RBT02 票据置「已质押」，RBT01 过户人行；清算后下发 CAS.001.002"),
                hop(5, "D", "票交所日终（RBT02 到期日）", "申请机构渠道", "CAS.001.002 (RE3022)", "质押式再贴现到期解押通知", "到期由 TradeRepoMaturityService 自动解押恢复可流通并下发 RE3022")
            ),
            mapOf("title", "退回与作废分支", "chain", Arrays.asList("人行审批退回 → 下发 CES.024.002 并释放票据锁定与授信占用", "人行审批前机构主动撤回 → 上送 CES.025.002 → 回 CES.010.002 并释放锁定"), "examples", "授信不足或无受理关系在申请阶段即回 CES.010.002 拒绝"),
            Collections.<Map<String, Object>>emptyList(),
            "可用 cpes_query_rediscount_quota_summary 实时查看余额/月累额双维度授信水位"
        ));

        flows.add(detailedFlow(
            "DAY_END", "DAY_END_7_NODE_PIPELINE", "DAY_END", "票交所日终 7 节点流水线与 6 类按渠道批量文件",
            "系统切入 SS01 阻断日间业务入站，依次完成未应答业务清退、交易报价超时终止、到期票据与回购生命周期推进、6 类按渠道隔离批量文件校验生成，最后切日推进 sim_business_date 并下发 CCM.004 恢复 SS00。",
            Arrays.asList("CCM.004.002", "CIM.018.001", "CIM.019.001", "CAS.001.002", "CES.012.002", "CES.032.002", "CES.037.002"),
            Arrays.asList(
                hop(1, "D", "票交所日终", "全市场渠道（999999）", "CCM.004.002 (SS01)", "切入日终阶段", "系统状态置 SS01，阻断全部 NES/CIM/CES 上行入站"),
                hop(2, "D", "票交所日终", "相关渠道", "CIM.018.001 (NT06/NT07)", "未应答非交易业务日终清退", "清退超时未应答业务并恢复票据状态（拆包子票保留区间不回并）"),
                hop(3, "D", "票交所日终", "交易双方渠道", "CES.012(RefCmd=1) / CES.032(OS02) / CES.037(AQS04/DS05)", "交易报价日终超时终止", "TradeDayEndExpiryService 终止未成交对话报价、点击报价与匿名回购并释放票据锁定"),
                hop(4, "D", "票交所日终", "相关持票/承兑/交易渠道", "CIM.019 (AR01/AR03/AR11) + CAS.001 (RE1022/RE1032/RE3022)", "到期票据与回购生命周期推进", "T-1 待收票作废(AR01)、到期未结清逾期(AR03)、回购式贴现逾期(AR11)、质押/买断回购与再贴现到期解押返还"),
                hop(5, "INTERNAL", "票交所日终", "按参与渠道落盘", "DAY_END_FILE_GENERATION", "生成并校验 6 类日终批量文件", "按渠道隔离生成 SETTLED_BILL / MESSAGE_RECONCILIATION / CLEARING_SETTLEMENT_DETAIL / PROMPT_PAYMENT_UNPAID / BATCH_CLEARING_PREDICTION，并校验 10:00 批次生成的 ACCEPTED_MATURITY_HISTORY"),
                hop(6, "D", "票交所日终", "全市场渠道（999999）", "CCM.004.002 (SS00)", "营业日切换并恢复日间处理", "推进 sim_business_date 至下一营业日，恢复 SS00 日间处理状态")
            ),
            mapOf("title", "日终前置校验失败分支", "chain", Arrays.asList("10:00 到期承兑历史文件未生成 → DAY_END_FILE_GENERATION 报错 MATURITY_FILE_NOT_READY"), "examples", "AI 安全红线禁止触发全局日终或切营业日；测到期/逾期请用单票时空机 cpes_time_warp_bill"),
            Collections.<Map<String, Object>>emptyList(),
            "只读巡检请用 cpes_query_day_end_and_files 或 cpes_smart_query_day_end"
        ));

        return flows;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> loadUiFlowAtlas() {
        List<Map<String, Object>> loaded = new ArrayList<Map<String, Object>>();
        ClassPathResource resource = new ClassPathResource(UI_FLOW_ATLAS_RESOURCE);
        if (!resource.exists()) {
            LOGGER.warn("UI business flow atlas resource not found: {}", UI_FLOW_ATLAS_RESOURCE);
            return loaded;
        }
        try (InputStream in = resource.getInputStream()) {
            ObjectMapper mapper = new ObjectMapper();
            Map<String, Object> root = mapper.readValue(in, new TypeReference<Map<String, Object>>() {});
            Object rawFlows = root.get("flows");
            if (rawFlows instanceof List) {
                for (Object item : (List<?>) rawFlows) {
                    if (item instanceof Map) {
                        Map<String, Object> copy = new LinkedHashMap<String, Object>((Map<String, Object>) item);
                        Object family = copy.get("family");
                        Object id = copy.get("id");
                        copy.put("domain", family == null ? "OTHER" : String.valueOf(family));
                        copy.put("flowId", id == null ? "" : String.valueOf(id));
                        loaded.add(copy);
                    }
                }
            }
            LOGGER.info("Loaded {} complete hop-by-hop UI business flows from {}", loaded.size(), UI_FLOW_ATLAS_RESOURCE);
        } catch (Exception ex) {
            LOGGER.warn("Failed to load UI business flow atlas from {}: {}", UI_FLOW_ATLAS_RESOURCE, ex.getMessage());
        }
        return loaded;
    }

    private Map<String, Object> detailedFlow(
        String family,
        String id,
        String code,
        String title,
        String summary,
        List<String> messageCodes,
        List<Map<String, Object>> steps,
        Map<String, Object> failureBranch,
        List<Map<String, Object>> extraBranches,
        String aiUsageTip
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("source", "BACKEND_COMPLETE_ATLAS");
        m.put("domain", family);
        m.put("family", family);
        m.put("flowId", id);
        m.put("id", id);
        m.put("code", code);
        m.put("shortCode", id);
        m.put("title", title);
        m.put("summary", summary);
        m.put("messageCount", steps == null ? 0 : steps.size());
        m.put("messageCodes", messageCodes);
        m.put("steps", steps);
        m.put("failureBranch", failureBranch);
        m.put("extraBranches", extraBranches);
        m.put("aiUsageTip", aiUsageTip);
        return m;
    }

    private Map<String, Object> hop(
        int stepNo,
        String direction,
        String from,
        String to,
        String messageCode,
        String messageName,
        String summary
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("stepNo", stepNo);
        m.put("kind", "INTERNAL".equals(direction) ? "INTERNAL" : "MESSAGE");
        m.put("direction", direction);
        m.put("directionLabel", "U".equals(direction) ? "上行" : "D".equals(direction) ? "下行" : "U/D".equals(direction) ? "上行/下行" : "内部");
        m.put("from", from);
        m.put("to", to);
        m.put("messageCode", messageCode);
        m.put("messageName", messageName);
        m.put("summary", summary);
        return m;
    }

    private Map<String, Object> branch(String title, String badge, String detail) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("title", title);
        m.put("badge", badge);
        m.put("detail", detail);
        return m;
    }

    private List<Map<String, Object>> matchBusinessFlows(String domain, String messageCode, String keyword) {
        String cleaned = cleanFlowKeyword(keyword);
        List<Map<String, Object>> exact = filterMaps(businessFlows, domain, messageCode, keyword);
        List<Map<String, Object>> candidates = exact;
        if (candidates.isEmpty() && !cleaned.isEmpty() && !cleaned.equals(keyword)) {
            candidates = filterMaps(businessFlows, domain, messageCode, cleaned);
        }
        if (candidates.isEmpty() && !cleaned.isEmpty()) {
            String[] tokens = cleaned.split("[\\s,，、/+]+");
            List<Map<String, Object>> tokenMatched = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> item : businessFlows) {
                if (!domain.isEmpty()) {
                    String itemDom = item.get("domain") == null ? "" : String.valueOf(item.get("domain")).toLowerCase(Locale.ROOT);
                    if (!itemDom.equals(domain) && !itemDom.contains(domain)) {
                        continue;
                    }
                }
                String serialized = String.valueOf(item).toLowerCase(Locale.ROOT);
                if (!messageCode.isEmpty() && !serialized.contains(messageCode)) {
                    continue;
                }
                boolean allTokensHit = true;
                boolean anyToken = false;
                for (String tk : tokens) {
                    if (tk.length() < 2) {
                        continue;
                    }
                    anyToken = true;
                    if (!serialized.contains(tk)) {
                        allTokensHit = false;
                        break;
                    }
                }
                if (anyToken && allTokensHit) {
                    tokenMatched.add(item);
                }
            }
            candidates = tokenMatched;
        }
        if (candidates.size() <= 1 || (messageCode.isEmpty() && cleaned.isEmpty())) {
            return candidates;
        }
        final String effectiveMsg = messageCode;
        final String effectiveKw = cleaned.isEmpty() ? keyword : cleaned;
        List<Map<String, Object>> sorted = new ArrayList<Map<String, Object>>(candidates);
        Collections.sort(sorted, new java.util.Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return Integer.compare(scoreFlowRelevance(b, effectiveMsg, effectiveKw), scoreFlowRelevance(a, effectiveMsg, effectiveKw));
            }
        });
        return sorted;
    }

    private static String cleanFlowKeyword(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return "";
        }
        return keyword
            .replace("报文流程", "")
            .replace("业务流程", "")
            .replace("交互流程", "")
            .replace("流转流程", "")
            .replace("流程", "")
            .replace("时序", "")
            .replace("报文", "")
            .replace("转让", "")
            .replace("申请", "")
            .replace("怎么", "")
            .replace("完整", "")
            .trim();
    }

    private static int scoreFlowRelevance(Map<String, Object> flow, String msg, String kw) {
        int score = 0;
        String id = flow.get("flowId") == null ? "" : String.valueOf(flow.get("flowId")).toLowerCase(Locale.ROOT);
        String code = flow.get("code") == null ? "" : String.valueOf(flow.get("code")).toLowerCase(Locale.ROOT);
        String title = flow.get("title") == null ? "" : String.valueOf(flow.get("title")).toLowerCase(Locale.ROOT);
        String summary = flow.get("summary") == null ? "" : String.valueOf(flow.get("summary")).toLowerCase(Locale.ROOT);
        if (!msg.isEmpty()) {
            if (code.equals(msg) || id.equals(msg)) {
                score += 200;
            } else if (code.contains(msg) || id.contains(msg)) {
                score += 120;
            }
        }
        if (!kw.isEmpty()) {
            if (title.equals(kw) || id.equals(kw) || code.equals(kw)) {
                score += 150;
            } else if (title.contains(kw)) {
                score += 80;
            } else if (summary.contains(kw)) {
                score += 25;
            }
        }
        return score;
    }

    private Map<String, Object> toCompactFlowSummary(Map<String, Object> f) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("flowId", f.get("flowId"));
        m.put("domain", f.get("domain"));
        m.put("code", f.get("code"));
        m.put("title", f.get("title"));
        m.put("messageCount", f.get("messageCount"));
        m.put("messageCodes", f.get("messageCodes"));
        m.put("summary", f.get("summary"));
        m.put("source", f.get("source"));
        return m;
    }

    private Map<String, Object> enrichFlowWithNotificationsAndDocs(Map<String, Object> f) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(f);
        String flowCode = f.get("code") == null ? "" : String.valueOf(f.get("code")).toUpperCase(Locale.ROOT);
        String shortCode = f.get("shortCode") == null ? "" : String.valueOf(f.get("shortCode")).toUpperCase(Locale.ROOT);
        String title = f.get("title") == null ? "" : String.valueOf(f.get("title"));
        String domain = f.get("domain") == null ? "" : String.valueOf(f.get("domain")).toUpperCase(Locale.ROOT);

        List<Map<String, Object>> relatedNotifs = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> notif : notificationScenarios) {
            String text = String.valueOf(notif).toUpperCase(Locale.ROOT);
            boolean hit = (!flowCode.isEmpty() && flowCode.length() >= 7 && text.contains(flowCode))
                || (!shortCode.isEmpty() && shortCode.length() >= 7 && text.contains(shortCode))
                || (title.contains("撤票") && text.contains("AR02"))
                || (title.contains("追索") && text.contains("AR04"))
                || (title.contains("保证") && text.contains("AR05"))
                || (title.contains("提示付款") && (text.contains("NT01") || text.contains("NT05") || text.contains("NT10") || text.contains("AR07")))
                || (title.contains("贴现") && (text.contains("AR11") || text.contains("NT06")))
                || (title.contains("冻结") && text.contains("AR09"))
                || (title.contains("背书") && (text.contains("NT06") || text.contains("NT07")))
                || (title.contains("日终") && (text.contains("AR01") || text.contains("AR03") || text.contains("NT06") || text.contains("NT07")));
            if (hit) {
                Map<String, Object> brief = new LinkedHashMap<String, Object>();
                brief.put("messageCode", notif.get("messageCode"));
                brief.put("code", notif.get("code"));
                brief.put("officialName", notif.get("officialName"));
                brief.put("status", notif.get("status"));
                brief.put("triggerPoint", notif.get("triggerPoint"));
                brief.put("targets", notif.get("targets"));
                relatedNotifs.add(brief);
            }
        }
        copy.put("relatedNotifications", relatedNotifs);
        copy.put("relatedKbDocs", resolveRelatedKbDocs(domain));
        return copy;
    }

    private List<String> resolveRelatedKbDocs(String domain) {
        if ("NES".equals(domain)) {
            return Arrays.asList("spec/non-trade", "appendix/6-state-transition", "guide/shcpe-business-guide");
        }
        if ("CES_TRADE".equals(domain) || "CES_REDISCOUNT".equals(domain)) {
            return Arrays.asList("spec/trade", "appendix/6-state-transition");
        }
        if ("CIM".equals(domain)) {
            return Arrays.asList("spec/common", "spec/non-trade");
        }
        if ("CCM".equals(domain) || "SECURITY_ONBOARDING".equals(domain)) {
            return Arrays.asList("spec/public-control", "spec/security", "spec/overview");
        }
        if ("PKM".equals(domain)) {
            return Arrays.asList("spec/security", "spec/public-control");
        }
        if ("MEM".equals(domain) || "PAM".equals(domain)) {
            return Arrays.asList("spec/business-subject", "appendix/2-basic-data");
        }
        if ("DAY_END".equals(domain)) {
            return Arrays.asList("spec/public-control", "spec/common", "appendix/10-batch-files");
        }
        return Arrays.asList("spec/overview", "guide/knowledge-map");
    }

    // ==================== 4. VALIDATION_RULES ====================

    private List<Map<String, Object>> buildValidationRules() {
        List<Map<String, Object>> groups = new ArrayList<Map<String, Object>>();

        groups.add(ruleGroup("SECURITY_GATES", "三级安全准入门禁与运行状态校验",
            Arrays.asList("CCM.013.002", "CCM.005.002", "PKM.001.001", "PKM.003.001", "CCM.014.002"),
            Arrays.asList(
                "三级安全门禁默认全部开启（require-certificate-binding=true、require-login=true、require-pkm-registration=true）",
                "第一级：渠道必须在 sim_channel_certificate 具备有效 CCM.013 绑定证书（CC00），否则报错 CERTIFICATE_NOT_BOUND",
                "第二级：渠道会话必须为 LOGGED_IN（通过 CCM.005 TM00 登录，且未被 CCM.007 强制退出 FORCED_OUT），否则报错 CHANNEL_NOT_LOGGED_IN",
                "第三级：渠道必须完成 PKM.003 SM2 加密公钥登记，且 PKM.001/003 上送时默认 ENFORCE 校验 MbrId=发送渠道 + PtcptSgntr 裸签匹配有效 CCM.013 证书；可通过运行参数 verify-inbound-signature（inbound.validation.verifyInboundSignature）统一切换 CCM.013 / PKM.001 / PKM.003 是否执行密码学验签（默认开启）",
                "故障状态门禁：被 CCM.014 标记为 FA00 故障的渠道禁止入站业务报文（报错 CHANNEL_FAULT），需恢复 FA01"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("BUSINESS_WINDOW", "营业阶段、日间处理窗口与清算截止时点规则",
            Arrays.asList("NES.*", "CIM.002", "CIM.004", "CIM.023", "CIM.024", "CIM.031", "CIM.032", "CES.*"),
            Arrays.asList(
                "系统状态门禁：仅 SS00 日间处理阶段允许业务入站；SS01 日终阶段强制拦截全部 NES.001-016、CIM.002/004/023/024/031/032 与 17 类上行 CES.*",
                "日间窗口（business.window.daytime，默认 08:00-23:00）按服务器真实时钟判断；越界返回 OUTSIDE_BUSINESS_WINDOW 并附带生效窗口与当前时间",
                "结算指令截止时点（business.window.cutoff，默认 23:00）先于日间窗口校验，仅约束 ST01 线上 DVP 结算；ST02 线下 FOP 不受 cutoff 限制",
                "非工作日/节假日规则：依据 sim_business_calendar 判断当前营业日是否工作日，周末/节假日发起 DVP 线上清算直接拒绝 DVP_ON_HOLIDAY",
                "CES 门禁拒绝/重复回执返回 CES.010.002（而非 CIM.001.002）"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("ISSUE_AND_PARTY", "出票登记与业务主体同法人校验规则",
            Arrays.asList("NES.001.001", "NES.002.001", "NES.003.001"),
            Arrays.asList(
                "仅支持电子票据：CdMedia 必须为 ME02",
                "同法人校验（按统一社会信用代码 SocCode）：AC01（银票/财票）要求出票人 ≠ 收款人；AC02（商票）要求承兑人 ≠ 收款人，但允许出票人 = 收款人",
                "主体准入：当启用 reported-enterprise 校验时，出票人/收款人/承兑人及账号须已在业务主体台账有效报备",
                "企业参与方在 XML 与 CIM.025 中使用 <NoDrtPtcptInf>，直连金融机构使用 <DrtPtcptInf>",
                "到期日须晚于出票日（且电票期限合规，常规 ≤ 6 个月/180 天或按配置）"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("ENDORSEMENT_AND_SPLIT", "背书流转、子票拆包与撤销并发锁规则",
            Arrays.asList("NES.006.001", "NES.015.001", "CIM.002.002", "CIM.004.002"),
            Arrays.asList(
                "可拆分标记 CdSplit=1 时允许传入子票区间 CdRange 拆包，区间起止须落在源票子票区间内且金额 = (end - start + 1) × StdAmt",
                "拆包拒签/撤销/清退均保留拆出的子票区间，不回并父票剩余区间",
                "带 EM01（不得转让）标记或冻结/止付/风险状态的票据禁止背书、贴现、质押及交易",
                "CIM.002 通用撤销解析 <AplPsnInf>，仅允许撤销处于 ACCEPTANCE_PENDING / WAIT_EXTERNAL_RESPONSE / RECOURSE_NOTIFIED 的在途业务，并与 CIM.004 共享 sim_business_case 行锁（FOR UPDATE）"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("DISCOUNT_AND_PLEDGE", "贴现、回购式贴现与质押业务规则",
            Arrays.asList("NES.007.001", "NES.008.001", "NES.009.001", "NES.010.001"),
            Arrays.asList(
                "贴现区分 BC08（买断式）与 BC09（回购式）；BC09 须满足回购开放日 ≤ 回购截止日 ≤ 票面到期日",
                "贴现利率 DsctRate 与贴现利息 DsctInt、实付金额须满足合规范围；ST01 DVP 清算受节假日与 cutoff 约束",
                "NES.008 回购式贴现赎回清算完成触发 CAS.001.002（RE4022），并按 discount_id 精确关联台账",
                "已质押票据不可再次质押、背书、贴现或交易，必须先由质权人完成 NES.010 解质押"
            ),
            mapOf("实付金额", "SetAmt = CdAmt - DsctInt")
        ));

        groups.add(ruleGroup("PAYMENT_AND_RECOURSE", "提示付款、拒付、主动付款与追索权规则",
            Arrays.asList("NES.011.001", "NES.012.001", "NES.013.001", "NES.016.001", "CAS.001.002"),
            Arrays.asList(
                "到期日自动提示付款遇周末/节假日顺延至下一工作日执行（due_date <= businessDate），发起前先将流通状态置为「处理中」再下发 CIM.025",
                "已质押票据到期自动提示付款路由至质权人而非出质人",
                "提前提示付款被拒付，以及冻结/止付/风险票据拒付，均不自动转入 BC14 追索流程",
                "追索通知（NES.012）须指向有效连带责任前手，排除不负连带责任或已被排除的主体（如回头票特定段、特殊标记），可通过 cpes_get_recourse_liability_map 预演",
                "NES.013 全额终局清偿完成后将票据置为 settled_flag=1 并结束流通"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("TRADE_AND_REPO", "转贴现、质押/买断式回购、询价与匿名点击合规规则（CPES V1.4）",
            Arrays.asList("CES.001.002", "CES.004.002", "CES.007.002", "CES.011.002", "CES.013.002", "CES.028.002", "CES.030.002", "CES.033.002", "CES.035.002"),
            Arrays.asList(
                "官方方向码严格约束：转贴现 TDD01=买入 / TDD02=卖出；回购 CRD01=逆回购（融出资金收票） / CRD02=正回购（融入资金出票）",
                "应答与终止码：RecCmd 0=成交 / 1=终止；RefCmd 0=手工终止 / 1=超时终止；交易方式 TT01=询价/对话、TT02=匿名点击、TT03=点击成交",
                "结算速度与方式约束：TS01 与 TS03 强制要求 ST01（DVP 线上清算）；仅 TS02 允许 ST01 或 ST02",
                "质押式回购（BT02 / 匿名点击）与质押式再贴现（RBT02）成交后票据流通状态置为「已质押」",
                "对话报价买方往返修改（QuoteOp=1）禁止修改不可变核心字段（如交易类型、买卖双方等），并按 forward_message_id 校验 OrgnlMsgId",
                "意向询价上行严禁携带 <OrgnlMsgId>，<AddBlist> 须符合 6 字段规范，SendRange=0 必填 <SndList>，BT01 期限枚举须在 TM000..TM360",
                "点击成交（CES.028/030）按 TrdScope 过滤对手，支持部分成交，清算出失败保留既有部分成交且仅重转发 ACTIVE 票据",
                "匿名点击（CES.033/035）优先撮合真实反向订单簿，允许 CRD01 发起后通过 CES.035 提票并向双方下发 CES.006 + CAS.001"
            ),
            mapOf(
                "质押式回购首期结算金额", "SetAmt = BuyAmt - PayInt",
                "质押式回购到期结算金额", "SetAmt2 = BuyAmt",
                "清算代码映射", "BT01→RE1011, BT02首期→RE1021 / 到期→RE1022, BT03首期→RE1031 / 到期→RE1032"
            )
        ));

        groups.add(ruleGroup("REDISCOUNT", "再贴现申请、人行审批与双维度授信限额规则",
            Arrays.asList("CES.020.002", "CES.021.002", "CES.022.002", "CES.023.002", "CES.024.002", "CES.025.002", "CES.026.002", "CES.027.002"),
            Arrays.asList(
                "再贴现允许非交易员作为经办/复核员（UsrId / ComfirmUsrId 不强制要求在交易员白名单）",
                "买断式再贴现 RBT01（CES.022）强制锁定清算方式为 ST02（线下清算）",
                "申请机构必须与目标人行存在有效再贴现受理关系（CES.027）",
                "双维度授信校验（对照 CES.026）：同时校验再贴现授信余额上限（authType=2）与当月累计发生额上限（authType=3），隔夜人行审批自动重算有效水位",
                "人行退回（CES.024）后申请机构可发 CES.025 作废并释放票据锁定"
            ),
            mapOf("到期清算代码", "RBT02 质押式再贴现到期解押 → RE3022")
        ));

        groups.add(ruleGroup("TRADE_INFO", "贸易背景登记（CIM.031）三档校验与查询授权（CIM.032/033）规则",
            Arrays.asList("CIM.031.001", "CIM.032.001", "CIM.033.001"),
            Arrays.asList(
                "记录粒度主键：packageNo + subrange + 票据行为(BB01出票/BB02背书) + behaviorSeq，同一票据多手背书独立登记不互相覆盖",
                "单据数量上限：运行参数 trade.validation.documentLimit（1~200，默认 200）",
                "OFF 模式（默认）：仅执行 XSD 与基础结构校验，最大化兼容开发联调",
                "BASIC 模式：增加合同/发票/其他凭证单据字段完整性与数量规则校验",
                "STRICT 模式：全量校验主体一致性、子票区间归属、登记日期合法性、供应链平台门禁以及 CIM.032 查询授权",
                "CIM.033 应答原样回显查询报文 DraftBasicInf，并回放全部单据、账户组件与 ExtInfs"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("SUBJECTS_MEM", "业务主体维护（MEM.006/007）与主数据通知规则",
            Arrays.asList("MEM.001.002", "MEM.002.002", "MEM.003.002", "MEM.004.002", "MEM.005.002", "MEM.006.001", "MEM.007.001"),
            Arrays.asList(
                "MEM.001/002/004 向全市场广播（999999）；MEM.003 向非供应链/B2B 平台直连渠道广播；MEM.005 定向发所属渠道并可同事务联动广播 MEM.002",
                "MEM.007 支持 CC00 新增企业、CC01 分项维护（SC01基本信息/SC02属性/SC03评级/SC04结算账户/SC05法人/SC06附件，配 OT02修改/OT03删除）与 CC02 注销",
                "广播主数据通知按去重后的外部回调地址扇出 Outbox，本机主数据更新与 Outbox 登记同事务提交"
            ),
            Collections.<String, String>emptyMap()
        ));

        groups.add(ruleGroup("PUBLIC_CONTROL_CCM", "公共控制（CCM.001/002/008/009/010/013）业务校验规则",
            Arrays.asList("CCM.001.002", "CCM.002.002", "CCM.008.002", "CCM.009.002", "CCM.010.002", "CCM.013.002"),
            Arrays.asList(
                "CCM.001 支持单渠道或全市场广播，同时更新 sim_business_calendar 营业日历",
                "CCM.002 公共数据值按 CmonDtTp 强校验；FT00 立即生效日期必须锁定为当前营业日",
                "CCM.008 自由格式支持接收方为票交所 000000/000000000，校验正文 ≤ 1000 字、Base64 附件大小上限、4 字符以内后缀白名单（jpg/png/pdf/doc/xls/zip 等）",
                "CCM.009/010 强校验同渠道同日 QryId/RspnId 共享唯一性（sim_public_control_number）、QryDt == 当前营业日，查复须精确匹配原查询 OrgnlMsgId/CreDtTm 与查复方",
                "CCM.013 渠道上送 CC00/CC02 必须携带合法内嵌 SM2 PKCS#7 签名并校验叶子证书与摘要"
            ),
            Collections.<String, String>emptyMap()
        ));

        return groups;
    }

    private Map<String, Object> ruleGroup(
        String domain,
        String title,
        List<String> messageCodes,
        List<String> rules,
        Map<String, String> formulas
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("domain", domain);
        m.put("title", title);
        m.put("messageCodes", messageCodes);
        m.put("rules", rules);
        if (formulas != null && !formulas.isEmpty()) {
            m.put("formulas", formulas);
        }
        return m;
    }

    // ==================== 5. NOTIFICATION_SCENARIOS (27 items) ====================

    private List<Map<String, Object>> buildNotificationScenarios() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        // CIM.019.001 (AR01 - AR15)
        addScenario(list, "AR01", "AR", "CIM.019.001", "票据作废", "triggered", "batch", "到期日 T-1 日终自动作废",
            Arrays.asList("已出票或已承兑", "流通标志为待收票", "业务日期 = 到期日 - 1 天"),
            Arrays.asList("出票人", "出票保证人", "承兑人", "承兑保证人", "收款人"), "CS05（作废），BILL_DUE_TRANSITION", "DayEndBusinessExecutor");
        addScenario(list, "AR02", "AR", "CIM.019.001", "未用退回", "triggered", "business", "NES.014 撤票成功",
            Arrays.asList("出票人发起 NES.014 撤票校验通过", "票据处于已出票/已承兑且待收票"),
            Arrays.asList("承兑人（已承兑时）", "全部生效保证人"), "Note1=撤票申请备注", "BillCancellationService");
        addScenario(list, "AR03", "AR", "CIM.019.001", "票据权利已逾失效日（模拟器：到期日终逾期推进）", "triggered", "batch", "到期日日终逾期推进",
            Arrays.asList("到期日 <= 当前业务日期", "未结清、未冻结、未止付、非处理中/终态"),
            Arrays.asList("出票人", "出票保证人", "承兑人", "承兑保证人", "收款人", "持票人", "未解除质押质权人"), "CS04（逾期）", "DayEndBusinessExecutor");
        addScenario(list, "AR04", "AR", "CIM.019.001", "票据追偿清偿结果", "triggered", "business", "NES.013 同意清偿 DVP 成功",
            Arrays.asList("NES.013 同意清偿成功且 DVP 清算成功", "存在其他被追索人或承兑人"),
            Arrays.asList("追索通知中的其他被追索人", "承兑人（非追索人且非清偿人时）"), "关联 NES.012/013", "RecourseService");
        addScenario(list, "AR05", "AR", "CIM.019.001", "增加保证人", "triggered", "business", "NES.004 承兑保证签收成功",
            Arrays.asList("被保证人与承兑人一致（承兑保证）", "已承兑/待收票阶段", "保证人签收成功"),
            Arrays.asList("出票人"), "Note1=被保证人备注, Note2=保证人备注", "GuaranteeAcceptanceNotifier");
        addScenario(list, "AR06", "AR", "CIM.019.001", "票据不得转让撤销", "capability", "business", "规范定义（暂无业务触发器）",
            Arrays.asList("带 EM01 票据执行 NES.015 撤销"), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "AR07", "AR", "CIM.019.001", "票据或有追偿", "triggered", "clearing", "提示付款清算失败",
            Arrays.asList("到期自动提示付款或主动付款替代清算失败", "存在保证增信行/贴现行/贴现保证人"),
            Arrays.asList("保证增信行", "贴现行", "贴现保证人（排除持票人）"), "清算失败恢复状态后发送", "PaymentClearingService");
        addScenario(list, "AR08", "AR", "CIM.019.001", "规范清单预留码（待确认）", "capability", "operations", "附录2 缺行预留",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "枚举保留", "");
        addScenario(list, "AR09", "AR", "CIM.019.001", "票据冻结/冻结解除登记", "triggered", "operations", "CIM.023 冻结/解冻成功",
            Arrays.asList("CIM.023 处理成功", "存在当前持票人"),
            Arrays.asList("当前持票人", "未解除质押的质权人"), "AltrnTp: ST01冻结 / ST02解冻", "BillFreezeService");
        addScenario(list, "AR10", "AR", "CIM.019.001", "场务状态变更", "triggered", "operations", "场务变更票据/风险/应急状态",
            Arrays.asList("场务接口实际改变了票据状态、风险状态或应急状态"),
            Arrays.asList("权属机构", "库存机构", "质权机构"), "AltrnTp: 01票据状态/02风险状态/03应急状态, Note1=是否应急(0/1)", "BillStatusChangeService");
        addScenario(list, "AR11", "AR", "CIM.019.001", "回购式贴现已逾赎回截止日", "triggered", "batch", "回购到期未赎回",
            Arrays.asList("回购式贴现（BC09）", "已过赎回截止日且未完成赎回"),
            Arrays.asList("原贴出人", "贴入人"), "标记逾期", "DiscountMaturityService");
        addScenario(list, "AR12", "AR", "CIM.019.001", "场务权属变更", "capability", "operations", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "AR13", "AR", "CIM.019.001", "票付通票据锁定", "capability", "operations", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "AR14", "AR", "CIM.019.001", "线上贴现票据锁定", "capability", "operations", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "AR15", "AR", "CIM.019.001", "线上贴现权属过户", "capability", "operations", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");

        // CIM.018.001 (NT01 - NT12)
        addScenario(list, "NT01", "NT", "CIM.018.001", "自动提示付款发起", "triggered", "batch", "到期日 10:00 自动发起",
            Arrays.asList("已到票据到期日且未结清", "持票人已授权自动提示付款", "未冻结、未止付"),
            Arrays.asList("持票人（已质押时路由至质权人）"), "无 NES.011 申请报文，同时向承兑人下发 CIM.003 + CIM.025", "MaturityPromptPaymentService");
        addScenario(list, "NT02", "NT", "CIM.018.001", "自动影像付款确认发起", "capability", "batch", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "NT03", "NT", "CIM.018.001", "自动库存退票申请", "capability", "batch", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "NT04", "NT", "CIM.018.001", "自动付款确认应答", "triggered", "batch", "系统自动付款确认拒绝",
            Arrays.asList("商票/冻结/止付/风险票据需承兑人应答", "系统判定不能同意付款"),
            Arrays.asList("解付行（承兑人渠道）"), "SU01 拒绝 + RefuseReason（如 RR05）", "MaturityPromptPaymentService");
        addScenario(list, "NT05", "NT", "CIM.018.001", "自动提示付款应答", "triggered", "batch", "日终自动拒付 / 主动付款替代",
            Arrays.asList("提示付款仍在途未应答", "业务日终自动拒付 或 承兑人发起 NES.016 主动付款替代"),
            Arrays.asList("持票人、承兑人（自动拒付）", "收款方、付款方（主动付款替代）"), "SU01 拒绝 + DishonorCode（如 CP07）", "PromptPaymentAutoRejectService / PaymentService");
        addScenario(list, "NT06", "NT", "CIM.018.001", "到期清退", "triggered", "batch", "到期前一日日终清退",
            Arrays.asList("在途业务未应答", "票据到期日 = 业务日期 + 1 天"),
            Arrays.asList("申请渠道", "对手方渠道"), "清退原因 CR03（到期前一日）", "PendingBusinessExpiryService");
        addScenario(list, "NT07", "NT", "CIM.018.001", "日终清退", "triggered", "batch", "业务日终未应答清退",
            Arrays.asList("在途业务未应答", "票据到期日非业务日期次日"),
            Arrays.asList("申请渠道", "对手方渠道"), "清退原因 CR02（日终）", "PendingBusinessExpiryService");
        addScenario(list, "NT08", "NT", "CIM.018.001", "票据结束清退", "capability", "batch", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "NT09", "NT", "CIM.018.001", "提前赎回申请场务审核拒绝结果", "capability", "operations", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        addScenario(list, "NT10", "NT", "CIM.018.001", "供应链平台业务通知（模拟器：跨渠道清算成功通知）", "triggered", "clearing", "跨渠道清算成功",
            Arrays.asList("付款方与收款方跨渠道", "清算成功"),
            Arrays.asList("收款方渠道"), "SU00 同意 + 结算结果 R20", "PaymentClearingService");
        addScenario(list, "NT11", "NT", "CIM.018.001", "资金清算行处理结果", "triggered", "clearing", "扣款确认失败",
            Arrays.asList("付款方办理机构与结算账户开户行不一致", "扣款确认失败"),
            Arrays.asList("付款方渠道", "收款方渠道"), "SU01 拒绝 + 结算结果 R21/R23", "PaymentClearingService");
        addScenario(list, "NT12", "NT", "CIM.018.001", "扣款确认未应答清退", "capability", "batch", "规范定义（暂无业务触发器）",
            Collections.<String>emptyList(), Collections.<String>emptyList(), "仅统一通知服务支持", "");
        return list;
    }

    private void addScenario(
        List<Map<String, Object>> list,
        String code,
        String family,
        String messageCode,
        String officialName,
        String status,
        String triggerKind,
        String triggerLabel,
        List<String> conditions,
        List<String> targets,
        String keyFields,
        String implService
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("domain", family);
        m.put("family", family);
        m.put("messageCode", messageCode);
        m.put("officialName", officialName);
        m.put("status", status);
        m.put("triggerKind", triggerKind);
        m.put("triggerLabel", triggerLabel);
        m.put("conditions", conditions);
        m.put("targets", targets);
        m.put("keyFields", keyFields);
        m.put("implService", implService);
        list.add(m);
    }

    // ==================== 6. ERROR_CODES ====================

    private List<Map<String, Object>> buildErrorCodes() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        // HEADER / XML / XSD
        addErr(list, "HEADER_TOO_SHORT", "HEADER", "报文长度不足 191 字节", "按 191B 定长报头规范补齐 {H: ... }\\r\\n 报头，或用 cpes_send_raw_inbound(autoWrapHeader=true)");
        addErr(list, "HEADER_BEGIN_INVALID", "HEADER", "报头起始锚点不是 {H:", "确认第 0~2 字节为 ASCII '{H:'，无多余前缀或 BOM");
        addErr(list, "HEADER_END_INVALID", "HEADER", "报头结束锚点不是 }\\r\\n", "确认第 188~190 字节为 '}\\r\\n'（CRLF，不能仅 LF）");
        addErr(list, "HEADER_FIELD_INVALID", "HEADER", "报头日期、时间或正文长度格式错误", "检查 30~37 位 yyyyMMdd、38~43 位 HHmmss、107~114 位 8 位数字长度");
        addErr(list, "BODY_LENGTH_MISMATCH", "HEADER", "191B 报头声明正文长度与实际 UTF-8 字节数不一致", "按包含 <?xml ...?> 在内的 UTF-8 字节数组长度重算 8 位左补零 BodyLength");
        addErr(list, "BODY_CHECKSUM_MISMATCH", "HEADER", "191B 报头 SHA-256 摘要与正文不匹配", "对紧凑 UTF-8 完整正文字节重算 64 位小写 SHA-256");
        addErr(list, "XML_BOM_INVALID", "XML_XSD", "XML 正文含 UTF-8 BOM（EF BB BF）", "改用无 BOM 的 UTF-8 编码输出");
        addErr(list, "XML_LEADING_WHITESPACE_INVALID", "XML_XSD", "XML 报文首字符含空格或换行", "移除 <?xml 之前的所有空白字符");
        addErr(list, "XML_DECLARATION_REQUIRED", "XML_XSD", "缺少标准 <?xml version=\"1.0\" encoding=\"UTF-8\"?> 声明", "在 <Document> 前紧凑拼接标准 UTF-8 声明");
        addErr(list, "XML_DECLARATION_INVALID", "XML_XSD", "XML 声明版本或编码不符合 1.0 + UTF-8", "改为 <?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        addErr(list, "XSD_VALIDATION_FAILED", "XML_XSD", "报文体不符合对应方向官方 XSD 规范", "调用 cpes_protocol_assistant(mode=SCHEMA/VALIDATE) 查看精确行号、节点顺序与枚举约束");
        addErr(list, "MESSAGE_ID_INVALID", "HEADER", "33 位 MsgId 格式、发送渠道前缀或营业日段不合法", "按 6位渠道 + 8位当前营业日 + 9位参与者(渠道级填000000000) + 10位流水生成");
        addErr(list, "MESSAGE_ID_CONFLICT", "HEADER", "不同渠道复用了相同 33 位 MsgId", "确保 MsgId 前 6 位为本渠道代码且全局唯一");

        // SECURITY_GATE & BUSINESS_WINDOW
        addErr(list, "CERTIFICATE_NOT_BOUND", "SECURITY_GATE", "渠道未完成 CCM.013.002 数字证书绑定", "调用 cpes_channel_security_onboarding(action=ANNOUNCE_CERT) 绑定渠道证书");
        addErr(list, "CHANNEL_NOT_LOGGED_IN", "SECURITY_GATE", "渠道未登录或已被强制退出（FORCED_OUT）", "调用 cpes_channel_security_onboarding(action=LOGIN) 发送 CCM.005 登录");
        addErr(list, "PKM_KEY_NOT_REGISTERED", "SECURITY_GATE", "渠道尚未完成 PKM.003 公钥登记", "调用 cpes_channel_security_onboarding(action=PKM_REGISTER) 一键登记公钥");
        addErr(list, "PKM_SIGNATURE_INVALID", "SECURITY_GATE", "PKM.001/003 的 PtcptSgntr SM2 裸签验签失败", "确认使用该渠道已绑定 CCM.013 证书对应的 SM2 私钥对 <MainBody> 签名");
        addErr(list, "CHANNEL_FAULT", "SECURITY_GATE", "渠道被 CCM.014 标记为 FA00 故障态", "通过仿真器公共控制页发送 CCM.014 FA01 恢复正常");
        addErr(list, "SYSTEM_NOT_OPEN", "BUSINESS_WINDOW", "当前系统处于 SS01 日终阶段，暂停业务受理", "等待日终完成恢复 SS00 日间处理后再发业务");
        addErr(list, "OUTSIDE_BUSINESS_WINDOW", "BUSINESS_WINDOW", "当前服务器真实时间不在日间处理窗口内", "检查错误信息中的生效窗口，或在参数配置页调宽 business.window.daytime");
        addErr(list, "PAST_SETTLEMENT_CUTOFF", "BUSINESS_WINDOW", "已过当日线上结算（ST01 DVP）截止时点", "延后 business.window.cutoff 或改用 ST02 线下清算");
        addErr(list, "DVP_ON_HOLIDAY", "BUSINESS_WINDOW", "非营业日/节假日禁止 DVP 线上清算", "切换营业日至工作日，或改用 ST02 线下清算");

        // BILL_STATE & ISSUE_PARTY
        addErr(list, "SAME_LEGAL_ENTITY_NOT_ALLOWED", "ISSUE_PARTY", "同法人主体禁止出票/收款（SocCode 相同）", "AC01 需出票人≠收款人，AC02 需承兑人≠收款人，请更换企业主体");
        addErr(list, "INVALID_BILL_MEDIA", "ISSUE_PARTY", "不支持纸票介质，仅允许 CdMedia=ME02", "将 CdMedia 设为 ME02");
        addErr(list, "ENTITY_NOT_ELIGIBLE", "ISSUE_PARTY", "企业/账号未报备或已注销", "先用 cpes_check_entity_eligibility 校验，必要时用 cpes_manage_business_subjects(SUBMIT_MEM007) 报备");
        addErr(list, "BILL_NOT_FOUND", "BILL_STATE", "目标票据包或子票区间不存在", "调用 cpes_query_bills / cpes_inspect_bill 核对准确 billId、packageNo 与 subrange");
        addErr(list, "BILL_STATUS_INVALID", "BILL_STATE", "当前票据状态或流通状态不允许办理该业务", "查询 cpes_query_rules_and_flows(topic=STATE_MACHINE) 核对前置状态");
        addErr(list, "BILL_FROZEN", "BILL_STATE", "票据处于司法冻结或止付/风险状态", "检查 frozen_flag / stop_payment_flag / risk_status，先解冻再流转");
        addErr(list, "BILL_NON_TRANSFERABLE", "BILL_STATE", "票据带 EM01 不得转让标记", "先发起 NES.015 不得转让标记撤销");
        addErr(list, "BILL_SPLIT_NOT_ALLOWED", "BILL_STATE", "不可拆分票据（CdSplit=0）或子票区间越界/金额不匹配", "确认 CdSplit=1 且 CdRange 落在源子票区间内，金额与子票张数匹配");
        addErr(list, "HOLDER_MISMATCH", "BILL_STATE", "发起方不是当前合法持票人/质权人", "用 cpes_inspect_bill 核对 currentHolder 与发起账户");
        addErr(list, "CASE_ALREADY_DECIDED", "BILL_STATE", "业务案例已签收或已撤销，禁止重复应答/撤销", "查看 cpes_diagnose_trace 确认该笔业务最终状态");
        addErr(list, "CANCEL_NOT_ALLOWED", "BILL_STATE", "目标业务当前状态不可执行 CIM.002 撤销", "仅允许撤销 ACCEPTANCE_PENDING / WAIT_EXTERNAL_RESPONSE / RECOURSE_NOTIFIED");

        // TRADE_REDISCOUNT
        addErr(list, "TRADE_SETTLEMENT_MODE_INVALID", "TRADE_REDISCOUNT", "结算速度与清算方式组合非法", "TS01/TS03 必须用 ST01；RBT01 买断再贴现必须用 ST02");
        addErr(list, "TRADE_QUOTE_IMMUTABLE_FIELD", "TRADE_REDISCOUNT", "对话报价修改（QuoteOp=1）改动了不可变字段", "保持原交易品种、方向基础字段与关联原报文 ID 一致");
        addErr(list, "REDISCOUNT_RELATION_NOT_FOUND", "TRADE_REDISCOUNT", "申请机构与目标人行无有效再贴现受理关系", "先调用 cpes_trade_and_rediscount_action(REDISCOUNT_RELATION_NOTICE) 下发 CES.027");
        addErr(list, "REDISCOUNT_CREDIT_EXCEEDED", "TRADE_REDISCOUNT", "超出再贴现授信余额（authType=2）或月累额（authType=3）", "用 cpes_query_rediscount_quota_summary 查看余量，或下发 CES.026 调增授信");
        addErr(list, "TRADER_NOT_ACTIVE", "TRADE_REDISCOUNT", "交易员不存在或状态非有效（再贴现除外）", "调用 cpes_query_subjects(scope=traders) 核对有效交易员 ID");

        // TRADE_INFO / SUBJECT_CCM / CHAOS
        addErr(list, "TRADE_INFO_LIMIT_EXCEEDED", "TRADE_INFO", "贸易背景单据数量超过 trade.validation.documentLimit", "精简单据条数至上限内（默认 200）");
        addErr(list, "TRADE_INFO_VALIDATION_FAILED", "TRADE_INFO", "贸易背景未通过 BASIC/STRICT 校验", "检查当前 trade.validation.mode，核对主体/子票区间/单据要素与授权");
        addErr(list, "CCM_QUERY_ID_DUPLICATE", "SUBJECT_CCM", "同渠道同日 CCM.009/010 查询/查复书号重复", "更换当日唯一 QryId / RspnId");
        addErr(list, "CCM_ATTACHMENT_INVALID", "SUBJECT_CCM", "CCM.008 附件后缀不在白名单、超 4 字符或 Base64 越限", "使用白名单扩展名（pdf/jpg/png/doc/xls/zip 等）并控制大小");
        addErr(list, "MATURITY_FILE_NOT_READY", "DAY_END", "10:00 到期承兑历史文件（10-7）尚未生成", "先完成当日到期批次文件生成，再执行日终文件汇总");
        addErr(list, "DOWNLINK_ENDPOINT_UNCONFIGURED", "DOWNLINK", "外部渠道未配置有效下行回调地址", "先配置渠道回调地址或使用 cpes_manage_workstation 绑定个人工作站名片");
        addErr(list, "CHAOS_SCOPE_REQUIRED", "CHAOS_AI", "混沌故障规则未指定任何作用域", "至少指定 targetChannelCode、targetWorkstationId 或 targetPackageNo 之一");
        addErr(list, "AI_HARD_DENY", "CHAOS_AI", "触及 AI 安全红线被强制拦截", "高危全局运维操作（切全局营业日/全库日终/改全局门禁/删主数据/强退与故障广播）仅允许人工在控制台操作");
        return list;
    }

    private void addErr(
        List<Map<String, Object>> list,
        String code,
        String domain,
        String cause,
        String fix
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("domain", domain);
        m.put("cause", cause);
        m.put("fix", fix);
        list.add(m);
    }

    // ==================== 过滤与构建辅助 ====================

    private List<Map<String, Object>> filterMaps(
        List<Map<String, Object>> source,
        String domain,
        String messageCode,
        String keyword
    ) {
        if (domain.isEmpty() && messageCode.isEmpty() && keyword.isEmpty()) {
            return source;
        }
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> item : source) {
            if (!domain.isEmpty()) {
                String itemDom = item.get("domain") == null ? "" : String.valueOf(item.get("domain")).toLowerCase(Locale.ROOT);
                if (!itemDom.equals(domain) && !itemDom.contains(domain)) {
                    continue;
                }
            }
            String serialized = String.valueOf(item).toLowerCase(Locale.ROOT);
            if (!messageCode.isEmpty() && !serialized.contains(messageCode)) {
                continue;
            }
            if (!keyword.isEmpty() && !serialized.contains(keyword)) {
                continue;
            }
            out.add(item);
        }
        return out;
    }

    private static String normalizeFilter(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return m;
    }

    private static Map<String, String> mapOf(String... pairs) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return m;
    }
}
