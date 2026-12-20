package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.web.Pkm004KeyUpdateRequest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PKM.004.001 票据业务系统密钥更新广播与点对点补发服务。
 *
 * <p><b>职责契约：</b>业务边界：依据《中国票据业务系统直连接口规范（安全控制分册）》V1.4
 * 实现票据业务系统加密密钥轮换、旧密钥归档共存及 `PKM.004.001` 下行报文下发，同时支持全市场
 * 广播（接收方 `999999`）和单渠道点对点补发（`SINGLE`）。报文严格按 `down/PKM.004.001.xsd`
 * 校验，使用与 `CCM.013.002` 同源的票交所证书私钥对 `<MainBody>` 生成 `CdesSgntr` SM2 裸签，
 * 明文传输不做数字信封加密。
 * <p><b>结构说明：</b>核心协作者包括 `Sm2KeyService`、`Ccm013CertificateService`、`SimulatorXmlWriter`、
 * `MessageIdService`、`TransportHeaderFactory`、`MessageRecorder`、`MessageMapper`、`OutboxService`、
 * `SecurityKeyService`、`PublicControlMessageService`、`DownlinkEndpointPolicy`、`PlatformTransactionManager`
 * 和仿真配置。
 * <p><b>关键不变量：</b>整个密钥轮换与数据库落库周期受进程内互斥锁保护并位于事务边界之外，
 * 杜绝并发轮换版本交错；磁盘密钥仅在所有参数、目标渠道、回调地址、XSD 校验与数据库写入成功后提交，
 * 事务提交失败自动回滚磁盘与内存快照；`BROADCAST` 模式不得指定单一渠道且任一外部渠道缺失回调地址
 * 时整体拒绝；`SINGLE` 模式必须指定已登记且已完成 `PKM.001` 系统公钥交付的 6 位渠道。
 */
@Service
public class Pkm004KeyUpdateService {
    public static final String PKM004 = "PKM.004.001";
    public static final String BROADCAST_CHANNEL_CODE = "999999";
    private static final String INTEGRATED_PLATFORM_CHANNEL = "888888";
    public static final String SCOPE_BROADCAST = "BROADCAST";
    public static final String SCOPE_SINGLE = "SINGLE";

    private final Sm2KeyService sm2KeyService;
    private final Ccm013CertificateService certificateService;
    private final SimulatorXmlWriter xmlWriter;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final MessageRecorder messageRecorder;
    private final MessageMapper messageMapper;
    private final OutboxService outboxService;
    private final SecurityKeyService securityKeyService;
    private final PublicControlMessageService publicControlMessageService;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final SimulatorProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final Object updateLock = new Object();

    /**
     * 构造 PKM.004.001 密钥更新服务并保存运行期协作者（单元测试兼容重载）。
     *
     * <p>实现要点：只保存协作者引用，构造阶段不读写密钥文件或数据库。
     *
     * @param sm2KeyService 系统 SM2 加密密钥管理与轮换服务。
     * @param certificateService 票交所证书与 `CdesSgntr` 裸签服务。
     * @param xmlWriter PKM.004 XML 组装器。
     * @param messageIdService 票交所下行报文标识号服务。
     * @param headerFactory 191 字节传输头工厂。
     * @param messageRecorder 报文留痕与 down XSD 强校验记录器。
     * @param messageMapper 报文持久化接口（回写签名审计结果）。
     * @param outboxService 下行 Outbox 队列服务。
     * @param securityKeyService 渠道系统公钥交付台账服务。
     * @param publicControlMessageService 目标直连渠道清单服务。
     * @param endpointPolicy 外部下行回调地址三级解析策略。
     * @param properties 仿真器运行配置。
     * @param clock 统一业务时钟。
     */
    public Pkm004KeyUpdateService(
        Sm2KeyService sm2KeyService,
        Ccm013CertificateService certificateService,
        SimulatorXmlWriter xmlWriter,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        MessageRecorder messageRecorder,
        MessageMapper messageMapper,
        OutboxService outboxService,
        SecurityKeyService securityKeyService,
        PublicControlMessageService publicControlMessageService,
        DownlinkEndpointPolicy endpointPolicy,
        SimulatorProperties properties,
        Clock clock
    ) {
        this(
            sm2KeyService,
            certificateService,
            xmlWriter,
            messageIdService,
            headerFactory,
            messageRecorder,
            messageMapper,
            outboxService,
            securityKeyService,
            publicControlMessageService,
            endpointPolicy,
            properties,
            clock,
            null
        );
    }

    /**
     * 构造 PKM.004.001 密钥更新服务并装配事务模板，确保进程内锁严格包裹在数据库事务边界之外。
     *
     * <p>实现要点：通过 {@link TransactionTemplate} 精确控制磁盘密钥提交与数据库事务回滚协同，
     * 避免异常回滚导致磁盘密钥与数据库台账脱节。
     *
     * @param sm2KeyService 系统 SM2 加密密钥管理与轮换服务。
     * @param certificateService 票交所证书与 `CdesSgntr` 裸签服务。
     * @param xmlWriter PKM.004 XML 组装器。
     * @param messageIdService 票交所下行报文标识号服务。
     * @param headerFactory 191 字节传输头工厂。
     * @param messageRecorder 报文留痕与 down XSD 强校验记录器。
     * @param messageMapper 报文持久化接口（回写签名审计结果）。
     * @param outboxService 下行 Outbox 队列服务。
     * @param securityKeyService 渠道系统公钥交付台账服务。
     * @param publicControlMessageService 目标直连渠道清单服务。
     * @param endpointPolicy 外部下行回调地址三级解析策略。
     * @param properties 仿真器运行配置。
     * @param clock 统一业务时钟。
     * @param transactionManager Spring 事务管理器；单测可为 null。
     */
    @Autowired
    public Pkm004KeyUpdateService(
        Sm2KeyService sm2KeyService,
        Ccm013CertificateService certificateService,
        SimulatorXmlWriter xmlWriter,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        MessageRecorder messageRecorder,
        MessageMapper messageMapper,
        OutboxService outboxService,
        SecurityKeyService securityKeyService,
        PublicControlMessageService publicControlMessageService,
        DownlinkEndpointPolicy endpointPolicy,
        SimulatorProperties properties,
        Clock clock,
        PlatformTransactionManager transactionManager
    ) {
        this.sm2KeyService = sm2KeyService;
        this.certificateService = certificateService;
        this.xmlWriter = xmlWriter;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.messageRecorder = messageRecorder;
        this.messageMapper = messageMapper;
        this.outboxService = outboxService;
        this.securityKeyService = securityKeyService;
        this.publicControlMessageService = publicControlMessageService;
        this.endpointPolicy = endpointPolicy;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = transactionManager == null
            ? null
            : new TransactionTemplate(transactionManager);
    }

    /**
     * 按票交所口径发起一条 PKM.004.001 密钥更新广播或点对点补发报文。
     *
     * <p>实现要点：
     * 1. 全程在进程内互斥锁 `updateLock` 内串行执行，避免并发轮换导致磁盘与台账版本倒挂；
     * 2. 先完成下发范围、目标渠道（`SINGLE` 须已完成 `PKM.001` 系统公钥交付）及全部外部回调地址的前置校验；
     * 3. 当 `rotateKey=true` 时先调用 {@link Sm2KeyService#prepareEncryptionKeyRotation()} 在内存预备新密钥，
     * 待事务内报文组装、XSD 强校验、Outbox 与渠道台账全部落库成功后再提交磁盘与内存密钥；
     * 若数据库事务提交异常，自动回滚磁盘与内存快照，确保磁盘密钥与数据库台账强一致。
     *
     * @param request 下发范围、可选目标渠道与是否轮换密钥参数；为 null 时默认全市场广播并轮换密钥。
     *
     * @return PKM.004.001 报文、签名、密钥轮换、Outbox 与渠道台账更新摘要。
     */
    public Pkm004KeyUpdateResult sendKeyUpdate(Pkm004KeyUpdateRequest request) {
        synchronized (updateLock) {
            Pkm004KeyUpdateRequest effective = request == null
                ? new Pkm004KeyUpdateRequest()
                : request;
            String scope = resolveScope(effective.getDeliveryScope());
            boolean rotateKey = effective.getRotateKey() != null
                ? effective.getRotateKey().booleanValue()
                : SCOPE_BROADCAST.equals(scope);

            List<PublicControlTarget> allTargets = publicControlMessageService.targets();
            if (SCOPE_BROADCAST.equals(scope)) {
                if (!isBlank(effective.getTargetChannelCode())) {
                    throw new BusinessValidationException(
                        "PKM004_TARGET_NOT_APPLICABLE",
                        "PKM.004 全市场广播不能指定单一目标渠道"
                    );
                }
                if (allTargets.isEmpty()) {
                    throw new BusinessValidationException(
                        "PUBLIC_CONTROL_TARGETS_REQUIRED",
                        "没有可广播的直连业务办理渠道"
                    );
                }
                List<String> broadcastOutboxTargets = resolveBroadcastOutboxTargets(allTargets);
                return executeWithAtomicKeyRotation(rotateKey, material ->
                    deliverBroadcast(material, rotateKey, broadcastOutboxTargets)
                );
            }

            String targetChannel = requireTargetChannel(effective.getTargetChannelCode(), allTargets);
            if (!securityKeyService.hasSystemDelivery(targetChannel)) {
                throw new BusinessValidationException(
                    "PKM_SYSTEM_KEY_NOT_DELIVERED",
                    "目标渠道 " + targetChannel + " 尚未通过 PKM.001 完成系统加密公钥申请，不能发起 PKM.004 点对点补发"
                );
            }
            boolean internal = properties.isInternalSimulatedTarget(targetChannel);
            if (!internal && !externalDownlinkConfigured(targetChannel)) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                    "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
                );
            }
            return executeWithAtomicKeyRotation(rotateKey, material ->
                deliverSingle(material, rotateKey, targetChannel, internal)
            );
        }
    }

    /**
     * 在数据库事务边界内协同执行预备轮换、报文/台账落库与磁盘密钥提交，失败时自动恢复磁盘快照。
     *
     * @param rotateKey 是否执行密钥轮换。
     * @param action 数据库事务内执行的报文组装与投递逻辑。
     *
     * @return PKM.004.001 发送结果摘要。
     */
    private Pkm004KeyUpdateResult executeWithAtomicKeyRotation(
        boolean rotateKey,
        java.util.function.Function<KeyMaterial, Pkm004KeyUpdateResult> action
    ) {
        Sm2KeyService.PreparedEncryptionKeyRotation prepared = rotateKey
            ? sm2KeyService.prepareEncryptionKeyRotation()
            : null;
        KeyMaterial material = prepared != null
            ? new KeyMaterial(prepared.getNewPublicKey(), prepared.getOldPublicKey())
            : new KeyMaterial(
                sm2KeyService.systemEncryptionPublicKey(),
                sm2KeyService.previousSystemEncryptionPublicKey()
            );
        try {
            return executeInTransaction(() -> {
                Pkm004KeyUpdateResult result = action.apply(material);
                if (prepared != null) {
                    sm2KeyService.commitEncryptionKeyRotation(prepared);
                }
                return result;
            });
        } catch (RuntimeException exception) {
            sm2KeyService.rollbackEncryptionKeyRotation(prepared);
            throw exception;
        } catch (Error error) {
            sm2KeyService.rollbackEncryptionKeyRotation(prepared);
            throw error;
        }
    }

    /**
     * 在事务模板可用时开启事务执行操作。
     *
     * @param supplier 业务数据库逻辑。
     * @param <T> 返回类型。
     *
     * @return 执行结果。
     */
    private <T> T executeInTransaction(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate == null) {
            return supplier.get();
        }
        return transactionTemplate.execute(status -> supplier.get());
    }

    /**
     * 组装并投递全市场广播（接收方 `999999`）PKM.004.001，并同步刷新已交付渠道的系统公钥台账。
     *
     * @param material 本次下发的系统加密公钥及归档旧公钥。
     * @param rotatedKey 本次是否执行了密钥轮换。
     * @param broadcastOutboxTargets 去重后的外部回调扇出目标列表。
     *
     * @return 广播发送结果摘要。
     */
    private Pkm004KeyUpdateResult deliverBroadcast(
        KeyMaterial material,
        boolean rotatedKey,
        List<String> broadcastOutboxTargets
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = buildSignedXml(messageId, material.currentPublicKey);
        boolean hasExternalTarget = !broadcastOutboxTargets.isEmpty();
        TransportHeader header = headerFactory.outgoing(
            PKM004,
            messageId,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            "D"
        );
        // 《概述分册》§2.2：由票交所系统发出的报文，OrigSenderTp 与 OrigReceiveTp 均填写空格。
        header.setOriginalSenderType(" ");
        header.setOriginalReceiverType(" ");
        MessageRecord generated = messageRecorder.recordGenerated(
            PKM004,
            xml,
            header,
            UUID.randomUUID().toString(),
            null,
            null,
            null,
            "EXCHANGE",
            "EX_TO_ALL",
            hasExternalTarget ? "GENERATED" : "COMPLETED"
        );
        messageMapper.updatePayloadSignatureResult(generated.getId(), "SIGNED_SM2");

        List<OutboxRecord> outboxes = new ArrayList<OutboxRecord>();
        int sequence = 1;
        for (String target : broadcastOutboxTargets) {
            outboxes.add(outboxService.enqueueBroadcastTarget(generated, target, sequence++));
        }
        List<Long> outboxIds = extractOutboxIds(outboxes);

        List<String> updatedChannels = new ArrayList<String>();
        for (String memberId : securityKeyService.activeSystemDeliveryMembers()) {
            securityKeyService.recordSystemKeyUpdate(
                memberId,
                material.currentPublicKey,
                messageId
            );
            updatedChannels.add(memberId);
        }

        String fingerprint = certificateService.exchangeCertificate().getFingerprint();
        String prefix = rotatedKey
            ? "已轮换系统 SM2 加密密钥并归档旧密钥，"
            : "已沿用当前系统 SM2 加密公钥，";
        String deliveryHint = outboxes.size() > 1
            ? "按全市场广播生成 PKM.004.001（接收方 999999），并按去重回调地址扇出 "
                + outboxes.size() + " 条下行任务"
            : hasExternalTarget
                ? "按全市场广播生成 PKM.004.001（接收方 999999），已登记外部下行任务"
                : "按全市场广播生成 PKM.004.001（接收方 999999），当前仅内部渠道本机留痕";
        String syncHint = updatedChannels.isEmpty()
            ? ""
            : hasExternalTarget
                ? "；已预登记 " + updatedChannels.size() + " 个已交付渠道的系统公钥台账（外部渠道待异步下行送达）"
                : "；已同步更新 " + updatedChannels.size() + " 个已交付渠道的系统公钥记录";
        return new Pkm004KeyUpdateResult(
            PKM004,
            messageId,
            generated.getId(),
            SCOPE_BROADCAST,
            "BROADCAST",
            hasExternalTarget ? "GENERATED" : "COMPLETED",
            BROADCAST_CHANNEL_CODE,
            rotatedKey,
            material.currentPublicKey,
            material.previousPublicKey,
            "SIGNED_SM2",
            fingerprint,
            outboxIds.isEmpty() ? null : outboxIds.get(0),
            outboxIds,
            outboxes.isEmpty() ? "NOT_REQUIRED" : outboxes.get(0).getSendStatus(),
            updatedChannels,
            prefix + deliveryHint + syncHint
        );
    }

    /**
     * 组装并投递点对点补发（`SINGLE`）PKM.004.001，并同步更新目标渠道的 `SYSTEM_DELIVERY` 台账。
     *
     * @param material 本次下发的系统加密公钥及归档旧公钥。
     * @param rotatedKey 本次是否执行了密钥轮换。
     * @param targetChannel 目标 6 位业务办理渠道代码。
     * @param internal 是否为内部虚拟渠道。
     *
     * @return 点对点补发结果摘要。
     */
    private Pkm004KeyUpdateResult deliverSingle(
        KeyMaterial material,
        boolean rotatedKey,
        String targetChannel,
        boolean internal
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = buildSignedXml(messageId, material.currentPublicKey);
        TransportHeader header = headerFactory.outgoing(
            PKM004,
            messageId,
            properties.getExchangeChannelCode(),
            targetChannel,
            properties.getExchangeChannelCode(),
            targetChannel,
            "D"
        );
        // 《概述分册》§2.2：由票交所系统发出的报文，OrigSenderTp 与 OrigReceiveTp 均填写空格。
        header.setOriginalSenderType(" ");
        header.setOriginalReceiverType(" ");
        MessageRecord generated = messageRecorder.recordGenerated(
            PKM004,
            xml,
            header,
            UUID.randomUUID().toString(),
            null,
            null,
            null,
            "EXCHANGE",
            logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        messageMapper.updatePayloadSignatureResult(generated.getId(), "SIGNED_SM2");

        OutboxRecord outbox = outboxService.enqueueToA(generated, 1);
        securityKeyService.recordSystemKeyUpdate(
            targetChannel,
            material.currentPublicKey,
            messageId
        );

        String fingerprint = certificateService.exchangeCertificate().getFingerprint();
        List<Long> outboxIds = internal || outbox.getId() == null
            ? Collections.<Long>emptyList()
            : Collections.singletonList(outbox.getId());
        String prefix = rotatedKey
            ? "已轮换系统 SM2 加密密钥并归档旧密钥，"
            : "已沿用当前系统 SM2 加密公钥，";
        String deliveryHint = internal
            ? "向内部渠道 " + targetChannel + " 点对点生成 PKM.004.001（仅本机记录，不发送 HTTP 下行）"
            : "向外部渠道 " + targetChannel + " 点对点补发 PKM.004.001 并登记真实下行任务";
        return new Pkm004KeyUpdateResult(
            PKM004,
            messageId,
            generated.getId(),
            SCOPE_SINGLE,
            internal ? "INTERNAL" : "DOWNLINK",
            internal ? "COMPLETED" : "GENERATED",
            targetChannel,
            rotatedKey,
            material.currentPublicKey,
            material.previousPublicKey,
            "SIGNED_SM2",
            fingerprint,
            outboxIds.isEmpty() ? null : outboxIds.get(0),
            outboxIds,
            internal ? "NOT_REQUIRED" : outbox.getSendStatus(),
            Collections.singletonList(targetChannel),
            prefix + deliveryHint
        );
    }

    /**
     * 组装 PKM.004.001 XML 并使用票交所证书私钥对 `<MainBody>` 生成 `CdesSgntr` SM2 裸签。
     *
     * @param messageId 33 位票交所下行报文标识号。
     * @param publicKey 本次下发的系统加密公钥标准 DER HEX。
     *
     * @return 带真实 SM2 裸签的 PKM.004.001 XML。
     */
    private String buildSignedXml(String messageId, String publicKey) {
        String xml = xmlWriter.pkm004(
            messageId,
            LocalDateTime.now(clock),
            publicKey,
            properties.getSecurity().getSignaturePlaceholder()
        );
        return certificateService.signCdes(xml);
    }

    /**
     * 规范化并校验 PKM.004 下发范围。
     *
     * @param value 页面或接口传入的下发范围。
     *
     * @return `BROADCAST` 或 `SINGLE`。
     */
    private String resolveScope(String value) {
        String normalized = trim(value).toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return SCOPE_BROADCAST;
        }
        if (SCOPE_BROADCAST.equals(normalized) || SCOPE_SINGLE.equals(normalized)) {
            return normalized;
        }
        throw new BusinessValidationException(
            "PKM004_DELIVERY_SCOPE_INVALID",
            "PKM.004 下发范围必须为 BROADCAST（全市场广播）或 SINGLE（单渠道点对点补发）"
        );
    }

    /**
     * 校验点对点目标渠道为有效的已登记 6 位业务办理渠道。
     *
     * @param value 提交的目标渠道代码。
     * @param allTargets 全部已登记可用直连渠道清单。
     *
     * @return 规范化后的 6 位渠道代码。
     */
    private String requireTargetChannel(
        String value,
        List<PublicControlTarget> allTargets
    ) {
        String target = trim(value);
        if (!target.matches("[0-9]{6}")) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INVALID",
                "目标渠道必须为 6 位数字"
            );
        }
        if (target.equals(properties.getExchangeChannelCode())
            || INTEGRATED_PLATFORM_CHANNEL.equals(target)) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INVALID",
                "目标渠道不能是票交所（000000）或综服平台（888888）"
            );
        }
        for (PublicControlTarget item : allTargets) {
            if (item != null && target.equals(item.getChannelCode())) {
                return target;
            }
        }
        throw new BusinessValidationException(
            "TARGET_CHANNEL_UNKNOWN",
            "目标渠道未登记或已停用：" + target
        );
    }

    /**
     * 解析全市场广播需要扇出的去重外部回调目标清单（与 CCM.013/014 广播口径完全一致）。
     *
     * @param targets 全部直连渠道清单。
     *
     * @return 去重后的外部 Outbox 目标代码列表；全为内部渠道时返回空列表。
     */
    private List<String> resolveBroadcastOutboxTargets(
        List<PublicControlTarget> targets
    ) {
        List<String> externalChannels = new ArrayList<String>();
        for (PublicControlTarget target : targets) {
            if (target != null && !target.isInternal()) {
                externalChannels.add(target.getChannelCode());
            }
        }
        if (externalChannels.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, String> urlToTarget = new LinkedHashMap<String, String>();
        List<String> defaultFallbackChannels = new ArrayList<String>();
        for (String channelCode : externalChannels) {
            String overrideUrl = endpointPolicy == null
                ? ""
                : endpointPolicy.resolveBroadcastChannelEndpoint(channelCode, PKM004);
            if (overrideUrl != null && !overrideUrl.trim().isEmpty()) {
                String normalizedUrl = overrideUrl.trim();
                if (!urlToTarget.containsKey(normalizedUrl)) {
                    urlToTarget.put(normalizedUrl, channelCode);
                }
            } else {
                defaultFallbackChannels.add(channelCode);
            }
        }
        if (!defaultFallbackChannels.isEmpty()) {
            String defaultUrl = endpointPolicy != null
                ? endpointPolicy.resolveBroadcastFallbackEndpoint(PKM004)
                : trim(properties.getDownlinkEndpointUrl());
            if (defaultUrl != null && !defaultUrl.trim().isEmpty()) {
                String normalizedDefault = defaultUrl.trim();
                if (!urlToTarget.containsKey(normalizedDefault)) {
                    urlToTarget.put(normalizedDefault, BROADCAST_CHANNEL_CODE);
                }
            } else {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                    "存在未配置专属下行回调地址的外部直连渠道，且未配置全局默认回调地址："
                        + String.join("、", defaultFallbackChannels)
                );
            }
        }
        if (urlToTarget.isEmpty()) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "存在外部直连渠道，且未配置外部票据系统下行回调地址"
            );
        }
        return new ArrayList<String>(urlToTarget.values());
    }

    /**
     * 判断指定外部渠道是否存在可用下行回调地址。
     *
     * @param targetChannel 6 位渠道代码。
     *
     * @return 已配置可用地址返回 true。
     */
    private boolean externalDownlinkConfigured(String targetChannel) {
        if (endpointPolicy != null) {
            return endpointPolicy.hasEndpointFor(targetChannel);
        }
        return !isBlank(properties.getDownlinkEndpointUrl());
    }

    /**
     * 按接收渠道计算页面展示用的逻辑方向。
     *
     * @param receiverChannel 6 位接收渠道代码。
     *
     * @return `EX_TO_A`、`EX_TO_EXT` 或 `EX_TO_B`。
     */
    private String logicalDirectionTo(String receiverChannel) {
        if (properties.getParticipantA().getChannelCode().equals(receiverChannel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(receiverChannel)
            ? "EX_TO_EXT"
            : "EX_TO_B";
    }

    /**
     * 从 Outbox 列表提取非空任务主键。
     *
     * @param outboxes 已入队的 Outbox 记录列表。
     *
     * @return 任务主键列表。
     */
    private List<Long> extractOutboxIds(List<OutboxRecord> outboxes) {
        List<Long> ids = new ArrayList<Long>();
        for (OutboxRecord outbox : outboxes) {
            if (outbox != null && outbox.getId() != null) {
                ids.add(outbox.getId());
            }
        }
        return ids;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private boolean isBlank(String value) {
        return trim(value).isEmpty();
    }

    /**
     * 内部不可变密钥材料载体，封装本次下发的当前公钥与共存旧公钥。
     */
    private static final class KeyMaterial {
        private final String currentPublicKey;
        private final String previousPublicKey;

        private KeyMaterial(String currentPublicKey, String previousPublicKey) {
            this.currentPublicKey = currentPublicKey;
            this.previousPublicKey = previousPublicKey;
        }
    }
}
