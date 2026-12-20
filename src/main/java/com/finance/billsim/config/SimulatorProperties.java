package com.finance.billsim.config;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 仿真机构、渠道、场景默认行为及下行投递配置。
 *
 * <p><b>职责契约：</b>配置边界：本类只描述进程级参数或装配基础组件，不承载票据业务状态；配置值缺失时应使用明确缺省值或在启动阶段快速失败。
 * <p><b>结构说明：</b>可配置字段包括 `environmentName`、`participantA`、`participantB`、`counterparties`、`internalChannelCodes`、`downlinkEndpointUrl`、`outboxConnectTimeoutMs`、`outboxReadTimeoutMs`、`outboxMaxRetryCount`、`outboxMaxRetryDelaySeconds`、`exchangeChannelCode`、`exchangeParticipantCode`、`endorsementAutoAccept`、`defaultResponseAutoAccept`、`successCode`、`failureCode`、`rejectCode`；缺省值应适合本地仿真，同时允许生产部署覆盖。
 * <p><b>关键不变量：</b>敏感凭据不得写入日志；运行参数应可通过外部配置覆盖。
 */
@Data
@ConfigurationProperties(prefix = "simulator")
public class SimulatorProperties {

    /**
     * 运行环境名称，默认 `DEV`，可通过环境变量 `ENVIRONMENT_NAME` 或 `--simulator.environment-name` 覆盖。
     *
     * <p>该值只用于页面标识和联调核对，不参与任何业务校验。
     */
    private String environmentName = "DEV";
    private Participant participantA = new Participant();
    private Participant participantB = new Participant();
    private Map<String, Participant> counterparties =
        new LinkedHashMap<String, Participant>();
    private List<String> internalChannelCodes =
        new ArrayList<String>(Arrays.asList("200000", "100596", "100597", "100598", "900001"));
    /** 再贴现专用内部模拟人民银行渠道（仅限再贴现业务）。 */
    private String pbocChannelCode = "900001";
    /** 再贴现专用内部模拟人民银行 9 位机构参与者代码（机构类别 101）。 */
    private String pbocParticipantCode = "900000001";
    private String pbocSystemBankCode = "001100000001";
    private String pbocShortName = "中国人民银行";
    private String pbocFullName = "中国人民银行再贴现中心";
    private String downlinkEndpointUrl;
    private String exchangeChannelCode = "000000";
    private String exchangeParticipantCode = "000000000";
    private boolean endorsementAutoAccept = true;
    private boolean defaultResponseAutoAccept = true;
    private String successCode = "R0I000000";
    /** 通用业务失败处理码（附录5：第3位 O=业务错误，第4位 1=失败，非 0）。 */
    private String failureCode = "R0O100001";
    /** 通用业务拒绝处理码（附录5：第3位 O=业务错误，第4位 1=失败，非 0）。 */
    private String rejectCode = "R0O100002";
    private boolean outboxEnabled = true;
    private long outboxPollIntervalMs = 1000L;
    private int outboxBatchSize = 20;
    private long outboxConnectTimeoutMs = 3000L;
    private long outboxReadTimeoutMs = 10000L;
    private int outboxMaxRetryCount = 5;
    private long outboxMaxRetryDelaySeconds = 300L;
    private boolean approvalSchedulerEnabled = true;
    private long approvalSchedulerIntervalMs = 1000L;
    private Security security = new Security();

    /**
     * 在机构 A、机构 B 和扩展对手机构配置中按直接参与者代码查找机构。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的仿真机构配置；没有匹配参与者时返回 `null`。
     */
    public Participant findByParticipantCode(String participantCode) {
        if (Objects.equals(participantA.getParticipantCode(), participantCode)) {
            return participantA;
        }
        if (Objects.equals(participantB.getParticipantCode(), participantCode)) {
            return participantB;
        }
        if (isPbocParticipant(participantCode)) {
            return buildPbocParticipant();
        }
        return counterparties == null ? null : counterparties.get(participantCode);
    }

    /**
     * 在机构 A、机构 B 和扩展对手机构配置中按 CPES 渠道代码查找机构。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回匹配的仿真机构配置；没有匹配参与者时返回 `null`。
     */
    public Participant findByChannelCode(String channelCode) {
        if (Objects.equals(participantA.getChannelCode(), channelCode)) {
            return participantA;
        }
        if (Objects.equals(participantB.getChannelCode(), channelCode)) {
            return participantB;
        }
        if (isPbocChannel(channelCode)) {
            return buildPbocParticipant();
        }
        if (counterparties != null) {
            for (Participant participant : counterparties.values()) {
                if (Objects.equals(participant.getChannelCode(), channelCode)) {
                    return participant;
                }
            }
        }
        return null;
    }

    /**
     * 判断渠道是否为模拟器内部虚拟主体。
     *
     * <p>实现要点：票交所、虚拟机构 B、显式内部渠道清单和静态虚拟对手均属于内部；机构 A 即使配置在默认主数据中也始终属于外部回调侧。
     *
     * @param channelCode CPES 渠道代码。
     *
     * @return 内部虚拟渠道返回 true。
     */
    public boolean isInternalSimulatedChannel(String channelCode) {
        if (channelCode == null || channelCode.trim().isEmpty()) {
            return false;
        }
        if (Objects.equals(channelCode, participantA.getChannelCode())) {
            return false;
        }
        if (Objects.equals(channelCode, exchangeChannelCode)
            || Objects.equals(channelCode, participantB.getChannelCode())
            || isPbocChannel(channelCode)) {
            return true;
        }
        if (internalChannelCodes != null
            && internalChannelCodes.contains(channelCode)) {
            return true;
        }
        if (counterparties != null) {
            for (Participant participant : counterparties.values()) {
                if (Objects.equals(channelCode, participant.getChannelCode())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 判断渠道是否为票据系统接入方机构 A。
     *
     * <p>实现要点：只按配置中的机构 A 渠道代码比较，空值按不匹配处理。
     *
     * @param channelCode CPES 渠道代码。
     *
     * @return 与机构 A 渠道一致时返回 true。
     */
    public boolean isParticipantAChannel(String channelCode) {
        return channelCode != null
            && Objects.equals(channelCode, participantA.getChannelCode());
    }

    /**
     * 判断渠道是否应通过票据系统统一下行回调投递。
     *
     * <p>实现要点：机构 A 以及所有未登记为内部虚拟主体的动态报备渠道均返回 true；票交所和默认虚拟渠道返回 false。
     *
     * @param channelCode CPES 渠道代码。
     *
     * @return 应调用统一回调接口时返回 true。
     */
    public boolean isExternalCallbackChannel(String channelCode) {
        return channelCode != null
            && !channelCode.trim().isEmpty()
            && !isInternalSimulatedChannel(channelCode);
    }

    /**
     * 判断报文目标参与者或渠道是否属于模拟器内部虚拟主体。
     *
     * <p>实现要点：同时接受渠道代码和参与者代码。机构 A 始终属于外部票据系统一侧，
     * 即使它出现在默认机构主数据中也不能被判定为内部虚拟目标。
     *
     * @param targetCode 渠道代码或参与者代码。
     *
     * @return 内部虚拟目标返回 true。
     */
    public boolean isInternalSimulatedTarget(String targetCode) {
        if (targetCode == null || targetCode.trim().isEmpty()) {
            return false;
        }
        String normalized = targetCode.trim();
        if (Objects.equals(normalized, participantA.getChannelCode())
            || Objects.equals(normalized, participantA.getParticipantCode())) {
            return false;
        }
        if (Objects.equals(normalized, exchangeChannelCode)
            || Objects.equals(normalized, exchangeParticipantCode)
            || Objects.equals(normalized, participantB.getChannelCode())
            || Objects.equals(normalized, participantB.getParticipantCode())
            || isPbocChannel(normalized)
            || isPbocParticipant(normalized)) {
            return true;
        }
        if (internalChannelCodes != null
            && internalChannelCodes.contains(normalized)) {
            return true;
        }
        if (counterparties != null) {
            for (Participant participant : counterparties.values()) {
                if (Objects.equals(normalized, participant.getChannelCode())
                    || Objects.equals(normalized, participant.getParticipantCode())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 判断目标参与者或渠道是否应通过票据系统统一下行回调投递。
     *
     * <p>实现要点：非空目标只要不属于内部模拟侧即返回 true，动态渠道无需预先登记。
     *
     * @param targetCode 渠道代码或参与者代码。
     *
     * @return 应调用统一回调接口时返回 true。
     */
    public boolean isExternalCallbackTarget(String targetCode) {
        return targetCode != null
            && !targetCode.trim().isEmpty()
            && !isInternalSimulatedTarget(targetCode);
    }

    /** 判断 6 位业务渠道代码是否为再贴现专用内部人民银行渠道。 */
    public boolean isPbocChannel(String channelCode) {
        return channelCode != null
            && pbocChannelCode != null
            && Objects.equals(channelCode.trim(), pbocChannelCode.trim());
    }

    /** 判断 9 位机构参与者代码是否为再贴现专用内部人民银行参与者。 */
    public boolean isPbocParticipant(String participantCode) {
        return participantCode != null
            && pbocParticipantCode != null
            && Objects.equals(participantCode.trim(), pbocParticipantCode.trim());
    }

    /** 构造再贴现专用内部人民银行参与者投影对象。 */
    public Participant buildPbocParticipant() {
        Participant pboc = new Participant();
        pboc.setChannelCode(pbocChannelCode);
        pboc.setParticipantCode(pbocParticipantCode);
        pboc.setSystemBankCode(pbocSystemBankCode);
        pboc.setTypeCode("0");
        pboc.setName(pbocFullName);
        return pboc;
    }

    /**
     * `SimulatorProperties` 的内嵌 `Security` 类型，用于承载 PKM 安全控制分册的仿真参数。
     *
     * <p><b>职责契约：</b>配置边界：只保存占位公钥、成功/失败码和签名占位文本，不承载真实私钥。
     * <p><b>结构说明：</b>字段包括 `pkmSuccessCode`、`pkmFailureCode`、
     * `signaturePlaceholder` 和 `keyStoreDirectory`。
     * <p><b>关键不变量：</b>系统密钥由 `Sm2KeyService` 真实生成，配置只指定私有密钥文件目录。
     */
    @Data
    public static class Security {
        /** PKM.002 加密公钥申请应答专属成功码（安全控制分册 5.2：F0I002000 为成功）。 */
        private String pkmSuccessCode = "F0I002000";
        /** PKM.002 加密公钥申请应答失败码（附录5：第3位 O=业务错误，第4位 1=失败，非 0）。 */
        private String pkmFailureCode = "F0O100001";
        private String signaturePlaceholder = "SIMULATED";
        private String pkmSignaturePolicy = "ENFORCE";
        private String keyStoreDirectory = "runtime-keys";
        private boolean exposePrivateKeys = true;
    }

    /**
     * `SimulatorProperties` 的内嵌 `Participant` 类型，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>配置边界：本类只描述进程级参数或装配基础组件，不承载票据业务状态；配置值缺失时应使用明确缺省值或在启动阶段快速失败。
     * <p><b>结构说明：</b>可配置字段包括 `channelCode`、`participantCode`、`systemBankCode`、`typeCode` 和 `name`；统一回调地址由外层 `downlinkEndpointUrl` 单独维护。
     * <p><b>关键不变量：</b>敏感凭据不得写入日志；运行参数应可通过外部配置覆盖。
     */
    @Data
    public static class Participant {
        private String channelCode;
        private String participantCode;
        private String systemBankCode;
        private String typeCode = "0";
        private String name;

    }
}
