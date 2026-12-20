package com.finance.billsim.web;

import com.finance.billsim.config.BusinessWindowPolicy;
import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供运行参数配置页面的查询和更新接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责参数绑定和策略服务调用；
 * 不解析票据报文，也不直接修改业务状态。
 * <p><b>结构说明：</b>当前提供报文长度与摘要校验、企业信息报备校验、渠道登录门禁、
 * PKM 公钥登记门禁、日间处理窗口、结算截止时点和显示参数的读取和更新。
 * <p><b>关键不变量：</b>参数保存失败必须返回错误，不得向页面报告未生效的成功状态；
 * 时间参数只接受 {@code HH:mm}。
 */
@RestController
@RequestMapping("/api/config")
public class ParameterConfigController {
    private final InboundValidationPolicy validationPolicy;
    private final BusinessWindowPolicy windowPolicy;
    private final TradeBackgroundPolicy tradeBackgroundPolicy;
    private IdeEnvironmentEventBus ideEventBus;

    /**
     * 注入可选的 IDE 环境变更事件总线，用于向联调插件广播门禁与营业窗口变动。
     *
     * @param ideEventBus IDE 环境变更事件总线。
     */
    @Autowired(required = false)
    public void setIdeEventBus(IdeEnvironmentEventBus ideEventBus) {
        this.ideEventBus = ideEventBus;
    }

    /**
     * 构造参数配置控制器并保存参数策略服务。
     *
     * <p>实现要点：只保存策略服务引用，构造过程不读取或修改参数表。
     *
     * @param validationPolicy 入站报文校验策略。
     * @param windowPolicy 日间窗口和结算截止时点策略。
     * @param tradeBackgroundPolicy 贸易背景校验强度策略。
     */
    public ParameterConfigController(
        InboundValidationPolicy validationPolicy,
        BusinessWindowPolicy windowPolicy,
        TradeBackgroundPolicy tradeBackgroundPolicy
    ) {
        this.validationPolicy = validationPolicy;
        this.windowPolicy = windowPolicy;
        this.tradeBackgroundPolicy = tradeBackgroundPolicy;
    }

    /**
     * 查询当前入站报文校验参数。
     *
     * <p>实现要点：读取策略服务中的 volatile 运行值并组装为前端约定的字段结构。
     *
     * @return 当前参数值。
     */
    @GetMapping("/inbound-validation")
    public Map<String, Object> inboundValidation() {
        return response();
    }

    /**
     * 更新入站报文长度与摘要校验开关。
     *
     * <p>实现要点：调用策略服务写入运行参数表后返回保存结果；持久化异常由统一
     * 异常处理器返回失败，不提前更新页面状态。
     *
     * @param validateMessageLength 是否开启校验。
     *
     * @return 保存后的参数值。
     */
    @PostMapping("/inbound-validation")
    public Map<String, Object> updateInboundValidation(
        @RequestParam("validateMessageLength") boolean validateMessageLength
    ) {
        validationPolicy.setValidateMessageLength(validateMessageLength);
        publishGlobalGateChange(
            "入站报文长度与摘要校验",
            validateMessageLength ? "已开启" : "已关闭"
        );
        return response();
    }

    /**
     * 更新企业、机构和账户报备准入校验开关。
     *
     * <p>实现要点：调用策略服务持久化新值并返回完整参数快照；保存失败时
     * 由统一异常处理器返回错误。
     *
     * @param validateReportedEnterprise 是否执行企业信息报备校验。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/reported-enterprise")
    public Map<String, Object> updateReportedEnterpriseValidation(
        @RequestParam("validateReportedEnterprise")
        boolean validateReportedEnterprise
    ) {
        validationPolicy.setValidateReportedEnterprise(validateReportedEnterprise);
        publishGlobalGateChange(
            "企业报备准入校验",
            validateReportedEnterprise ? "已开启" : "已关闭"
        );
        return response();
    }

    /**
     * 更新入站报文密码学验签开关（控制 CCM.013.002、PKM.001.001、PKM.003.001）。
     *
     * <p>实现要点：调用策略服务持久化新值并返回完整参数快照；保存失败时由统一异常处理器返回错误。
     *
     * @param verifyInboundSignature 是否对入站报文执行密码学验签。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/verify-signature")
    public Map<String, Object> updateVerifyInboundSignature(
        @RequestParam("verifyInboundSignature")
        boolean verifyInboundSignature
    ) {
        validationPolicy.setVerifyInboundSignature(verifyInboundSignature);
        publishGlobalGateChange(
            "入站报文验签（CCM.013 / PKM.001 / PKM.003）",
            verifyInboundSignature ? "已开启" : "已关闭"
        );
        return response();
    }

    /**
     * 更新数字证书绑定门禁开关。
     *
     * <p>实现要点：调用策略服务持久化新值并返回完整参数快照；保存失败时由统一异常处理器返回错误。
     *
     * @param requireCertificateBinding 是否要求渠道先通过 CCM.013.002 绑定数字证书。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/require-certificate-binding")
    public Map<String, Object> updateRequireCertificateBinding(
        @RequestParam("requireCertificateBinding")
        boolean requireCertificateBinding
    ) {
        validationPolicy.setRequireCertificateBinding(requireCertificateBinding);
        publishGlobalGateChange(
            "数字证书绑定门禁（CCM.013）",
            requireCertificateBinding ? "已开启" : "已关闭"
        );
        return response();
    }

    /**
     * 更新渠道登录门禁开关。
     *
     * <p>实现要点：调用策略服务持久化新值并返回完整参数快照；保存失败时由统一异常处理器返回错误。
     *
     * @param requireLogin 是否要求业务报文先通过 CCM005 登录。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/require-login")
    public Map<String, Object> updateRequireLogin(
        @RequestParam("requireLogin") boolean requireLogin
    ) {
        validationPolicy.setRequireLogin(requireLogin);
        publishGlobalGateChange(
            "渠道登录门禁（CCM.005）",
            requireLogin ? "已开启" : "已关闭"
        );
        return response();
    }

    /**
     * 更新 PKM 公钥登记门禁开关。
     *
     * <p>实现要点：调用策略服务持久化新值并返回完整参数快照；保存失败时由统一异常处理器返回错误。
     *
     * @param requirePkmRegistration 是否要求业务报文先完成 PKM.003 公钥登记。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/require-pkm-registration")
    public Map<String, Object> updateRequirePkmRegistration(
        @RequestParam("requirePkmRegistration") boolean requirePkmRegistration
    ) {
        validationPolicy.setRequirePkmRegistration(requirePkmRegistration);
        publishGlobalGateChange(
            "PKM 公钥登记门禁（PKM.003）",
            requirePkmRegistration ? "已开启" : "已关闭"
        );
        return response();
    }

    /**
     * 更新日间处理窗口和结算指令默认截止时点。
     *
     * <p>实现要点：先把三个时间解析为 {@code HH:mm}，非法或开始不早于结束时返回
     * `BUSINESS_WINDOW_INVALID`；保存成功后返回完整参数快照。
     *
     * @param daytimeStart 日间处理开始时间，格式 HH:mm。
     * @param daytimeEnd 日间处理结束时间，格式 HH:mm。
     * @param settlementCutoff 结算指令默认截止时点，格式 HH:mm。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/business-window")
    public Map<String, Object> updateBusinessWindow(
        @RequestParam("daytimeStart") String daytimeStart,
        @RequestParam("daytimeEnd") String daytimeEnd,
        @RequestParam("settlementCutoff") String settlementCutoff
    ) {
        LocalTime start = parseTime(daytimeStart, "日间处理开始时间");
        LocalTime end = parseTime(daytimeEnd, "日间处理结束时间");
        LocalTime cutoff = parseTime(settlementCutoff, "结算截止时点");
        windowPolicy.setWindowAndCutoff(start, end, cutoff);
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "BUSINESS_WINDOW_CHANGED",
                "WARN",
                "营业窗口 / 结算截止时点已变更",
                "日间窗口调整为 " + daytimeStart + "-" + daytimeEnd + "，结算截止 " + settlementCutoff
            );
        }
        return response();
    }

    private void publishGlobalGateChange(String gateName, String statusLabel) {
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "GATE_CHANGED",
                "WARN",
                "全局安全门禁变更：" + gateName,
                gateName + "已被切换为【" + statusLabel + "】"
            );
        }
    }

    /**
     * 查询当前贸易背景校验参数。
     *
     * <p>实现要点：读取策略服务当前模式、可选项和跟单信息上限，字段名与前端配置页一致。
     *
     * @return 当前贸易背景校验参数。
     */
    @GetMapping("/trade-validation")
    public Map<String, Object> tradeValidation() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("tradeValidationMode", tradeBackgroundPolicy.getMode());
        result.put(
            "tradeDocumentLimit",
            tradeBackgroundPolicy.getDocumentLimit()
        );
        result.put("tradeValidationModes", tradeBackgroundPolicy.modes());
        return result;
    }

    /**
     * 更新贸易背景校验模式和跟单信息上限。
     *
     * <p>实现要点：先把模式和上限交给策略服务校验；非法模式或上限越界返回
     * `TRADE_VALIDATION_PARAMETER_INVALID`，保存成功后返回完整参数快照。
     *
     * @param tradeValidationMode 贸易背景校验模式 OFF/BASIC/STRICT。
     * @param tradeDocumentLimit 跟单信息上限，允许 1–200。
     *
     * @return 保存后的贸易背景校验参数。
     */
    @PostMapping("/trade-validation")
    public Map<String, Object> updateTradeValidation(
        @RequestParam("tradeValidationMode") String tradeValidationMode,
        @RequestParam("tradeDocumentLimit") int tradeDocumentLimit
    ) {
        tradeBackgroundPolicy.setAll(tradeValidationMode, tradeDocumentLimit);
        return tradeValidation();
    }

    /**
     * 更新表格数据字号。
     *
     * <p>实现要点：调用策略服务把字号约束并写入运行参数表，返回完整参数快照；
     * 保存失败时由统一异常处理器返回错误，不提前发布新字号。
     *
     * @param tableFontSize 表格数据字号，允许 13 至 16 像素。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/table-font-size")
    public Map<String, Object> updateTableFontSize(
        @RequestParam("tableFontSize") int tableFontSize
    ) {
        validationPolicy.setTableFontSize(tableFontSize);
        return response();
    }

    /**
     * 更新全站汉字字号偏移。
     *
     * <p>实现要点：调用策略服务把偏移约束并写入运行参数表，返回完整参数快照；
     * 保存失败时由统一异常处理器返回错误，不提前发布新字号。
     *
     * @param fontOffsetPx 全站字号偏移，允许 -1 至 3 像素。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/font-offset")
    public Map<String, Object> updateFontOffset(
        @RequestParam("fontOffsetPx") int fontOffsetPx
    ) {
        validationPolicy.setFontOffsetPx(fontOffsetPx);
        return response();
    }

    /**
     * 更新资源监控组件的刷新间隔。
     *
     * <p>实现要点：调用策略服务把间隔约束到 3/5/10/30 秒并写入运行参数表，
     * 返回完整参数快照；保存失败时由统一异常处理器返回错误。
     *
     * @param monitorIntervalSeconds 资源监控刷新间隔，单位秒。
     *
     * @return 保存后的全部参数值。
     */
    @PostMapping("/inbound-validation/monitor-interval")
    public Map<String, Object> updateMonitorInterval(
        @RequestParam("monitorIntervalSeconds") int monitorIntervalSeconds
    ) {
        validationPolicy.setMonitorIntervalSeconds(monitorIntervalSeconds);
        return response();
    }

    /**
     * 把页面提交的时分文本解析为时间，格式非法时返回业务错误。
     *
     * <p>实现要点：只接受 {@code HH:mm}，空值和非法文本都抛出带稳定错误码的
     * `BUSINESS_WINDOW_INVALID`，由统一异常处理器转换为 422。
     *
     * @param value 页面提交的时间文本。
     * @param label 字段中文名称，用于错误说明。
     *
     * @return 解析后的时间。
     */
    private LocalTime parseTime(String value, String label) {
        if (value == null || value.trim().isEmpty()) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                label + "不能为空"
            );
        }
        try {
            return LocalTime.parse(value.trim(), BusinessWindowPolicy.CLOCK_FORMAT);
        } catch (RuntimeException exception) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                label + "格式必须为 HH:mm：" + value
            );
        }
    }

    /**
     * 构造参数响应，字段名与前端配置页保持一致。
     *
     * <p>实现要点：每次查询都读取当前运行值，避免缓存导致多客户端配置不一致。
     *
     * @return 参数响应。
     */
    private Map<String, Object> response() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put(
            "validateMessageLength",
            validationPolicy.isValidateMessageLength()
        );
        result.put(
            "validateReportedEnterprise",
            validationPolicy.isValidateReportedEnterprise()
        );
        result.put(
            "verifyInboundSignature",
            validationPolicy.isVerifyInboundSignature()
        );
        result.put(
            "requireCertificateBinding",
            validationPolicy.isRequireCertificateBinding()
        );
        result.put("requireLogin", validationPolicy.isRequireLogin());
        result.put(
            "requirePkmRegistration",
            validationPolicy.isRequirePkmRegistration()
        );
        result.put("daytimeStart", BusinessWindowPolicy.format(windowPolicy.getDaytimeStart()));
        result.put("daytimeEnd", BusinessWindowPolicy.format(windowPolicy.getDaytimeEnd()));
        result.put(
            "settlementCutoff",
            BusinessWindowPolicy.format(windowPolicy.getSettlementCutoff())
        );
        result.put("tableFontSize", validationPolicy.getTableFontSize());
        result.put("fontOffsetPx", validationPolicy.getFontOffsetPx());
        result.put(
            "monitorIntervalSeconds",
            validationPolicy.getMonitorIntervalSeconds()
        );
        return result;
    }
}
