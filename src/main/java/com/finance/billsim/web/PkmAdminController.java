package com.finance.billsim.web;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.SecurityKeyRecord;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.ChannelCertificateService;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.Pkm004KeyUpdateResult;
import com.finance.billsim.service.Pkm004KeyUpdateService;
import com.finance.billsim.service.PkmChannelAdminService;
import com.finance.billsim.service.PkmOnboardingResult;
import com.finance.billsim.service.PkmSubmissionResult;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlTarget;
import com.finance.billsim.service.Sm2KeyService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 安全控制 PKM 开发/测试页面数据与渠道代发接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：提供系统 SM2 加密公钥、与 CCM.013 同源的票交所签名公钥、
 * 可选私钥、签名验签策略、渠道公钥登记、证书绑定状态与可用渠道列表查询，并转发替渠道发起
 * PKM.001.001 / PKM.003.001 及一键连续登记的请求；不直接修改密钥表或绕过统一入站链路。
 * <p><b>结构说明：</b>核心协作者为 `Sm2KeyService`、`Ccm013CertificateService`、
 * `ChannelCertificateService`、`SecurityKeyMapper`、`PublicControlMessageService`、
 * `PkmChannelAdminService` 和仿真配置。
 * <p><b>关键不变量：</b>私钥只有在 `simulator.security.expose-private-keys=true` 时返回；
 * 密钥版本历史查询通过 SQL 条件过滤而非全表内存过滤；所有 PKM 代发动作必须走真实入站门禁与验签。
 */
@RestController
@RequestMapping("/api/security")
public class PkmAdminController {
    private final Sm2KeyService sm2KeyService;
    private final Ccm013CertificateService certificateService;
    private final ChannelCertificateService channelCertificateService;
    private final SecurityKeyMapper securityKeyMapper;
    private final PublicControlMessageService publicControlMessageService;
    private final PkmChannelAdminService pkmChannelAdminService;
    private final Pkm004KeyUpdateService pkm004KeyUpdateService;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final BusinessDateProvider businessDateProvider;
    private final SimulatorProperties properties;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.finance.billsim.config.InboundValidationPolicy validationPolicy;

    /**
     * 构造安全控制页面数据与代发接口。
     *
     * @param sm2KeyService SM2 加密密钥服务。
     * @param certificateService 票交所证书服务（提供与 CCM.013 同源的签名密钥和本机证书只读查询）。
     * @param channelCertificateService 渠道证书注册表服务。
     * @param securityKeyMapper 公钥登记持久化接口。
     * @param publicControlMessageService 公共控制目标渠道服务（提供渠道列表、登录态与故障态）。
     * @param pkmChannelAdminService 替渠道发起 PKM.001 / PKM.003 的编排服务。
     * @param pkm004KeyUpdateService 票交所主动下发 PKM.004.001 密钥更新广播/点对点补发服务。
     * @param endpointPolicy 下行回调地址三级解析策略（供页面预检外部回调地址）。
     * @param businessDateProvider 票交所营业日提供器（供页面展示报文标识日期要素）。
     * @param properties 仿真配置。
     */
    public PkmAdminController(
        Sm2KeyService sm2KeyService,
        Ccm013CertificateService certificateService,
        ChannelCertificateService channelCertificateService,
        SecurityKeyMapper securityKeyMapper,
        PublicControlMessageService publicControlMessageService,
        PkmChannelAdminService pkmChannelAdminService,
        Pkm004KeyUpdateService pkm004KeyUpdateService,
        DownlinkEndpointPolicy endpointPolicy,
        BusinessDateProvider businessDateProvider,
        SimulatorProperties properties
    ) {
        this.sm2KeyService = sm2KeyService;
        this.certificateService = certificateService;
        this.channelCertificateService = channelCertificateService;
        this.securityKeyMapper = securityKeyMapper;
        this.publicControlMessageService = publicControlMessageService;
        this.pkmChannelAdminService = pkmChannelAdminService;
        this.pkm004KeyUpdateService = pkm004KeyUpdateService;
        this.endpointPolicy = endpointPolicy;
        this.businessDateProvider = businessDateProvider;
        this.properties = properties;
    }

    /**
     * 查询 PKM 页面的系统密钥、验签策略、渠道公钥、证书绑定、可用渠道、下行回调状态和本机托管证书指纹概览。
     *
     * @return 页面所需的安全控制数据。
     */
    @GetMapping("/pkm")
    public Map<String, Object> overview() {
        boolean exposePrivate = properties.getSecurity().isExposePrivateKeys();
        List<Map<String, Object>> systemKeys = new ArrayList<Map<String, Object>>();
        systemKeys.add(systemKey("encryption", sm2KeyService.systemEncryptionPublicKey(), exposePrivate));
        systemKeys.add(systemKey("signing", certificateService.exchangeSigningPublicKeyDerHex(), exposePrivate));

        List<PublicControlTarget> targets = publicControlMessageService.targets();
        List<ChannelCertificateRecord> channelCertificates = channelCertificateService.findAll();
        Map<String, String> localCertificateFingerprints = collectLocalCertificateFingerprints(
            targets,
            channelCertificates
        );

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("keyDirectory", sm2KeyService.keyDirectoryPath());
        result.put("exposePrivateKeys", exposePrivate);
        result.put("pkmSignaturePolicy", properties.getSecurity().getPkmSignaturePolicy());
        result.put("pkmSuccessCode", properties.getSecurity().getPkmSuccessCode());
        result.put("generalSuccessCode", properties.getSuccessCode());
        result.put(
            "businessDate",
            businessDateProvider == null || businessDateProvider.currentDate() == null
                ? null
                : businessDateProvider.currentDate().toString()
        );
        result.put("algorithm", "SM2 / sm2p256v1 (DER HEX)");
        result.put("systemKeys", systemKeys);
        result.put("channelKeys", securityKeyMapper.findAll());
        result.put("channelCertificates", channelCertificates);
        result.put("targets", targets);
        result.put("localCertificateFingerprints", localCertificateFingerprints);
        result.put("downlinkStatus", collectDownlinkStatus(targets));
        if (validationPolicy != null) {
            result.put("verifyInboundSignature", validationPolicy.isVerifyInboundSignature());
            result.put("requireCertificateBinding", validationPolicy.isRequireCertificateBinding());
            result.put("requireLogin", validationPolicy.isRequireLogin());
            result.put("requirePkmRegistration", validationPolicy.isRequirePkmRegistration());
        }
        return result;
    }

    /**
     * 查询指定渠道和密钥类型的全部历史版本（SQL 条件查询，按版本倒序）。
     *
     * @param memberId 业务办理渠道代码。
     * @param keyType 密钥类型：`SYSTEM_DELIVERY` 或 `CHANNEL`。
     *
     * @return 渠道/类型信息和全部版本。
     */
    @GetMapping("/pkm/keys")
    public Map<String, Object> keyHistory(
        @RequestParam("memberId") String memberId,
        @RequestParam("keyType") String keyType
    ) {
        List<SecurityKeyRecord> versions = securityKeyMapper.findByMemberAndType(
            memberId,
            keyType
        );
        String channelName = versions.isEmpty() ? null : versions.get(0).getChannelName();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("memberId", memberId);
        result.put("keyType", keyType);
        result.put("channelName", channelName);
        result.put("versions", versions);
        return result;
    }

    /**
     * 管理端替渠道上送 PKM.001.001（票据业务系统加密公钥申请），返回 PKM.002.001 应答与交付状态。
     *
     * @param request 目标渠道代码。
     *
     * @return PKM.001 上送结果与 PKM.002 应答摘要。
     */
    @PostMapping("/pkm/001")
    public PkmSubmissionResult submitPkm001(
        @RequestBody PkmChannelRequest request
    ) {
        return pkmChannelAdminService.submitPkm001(request);
    }

    /**
     * 管理端替渠道上送 PKM.003.001（业务办理渠道加密公钥登记），返回 CIM.001.002 确认与登记状态。
     *
     * @param request 目标渠道代码与可选渠道加密公钥 HEX。
     *
     * @return PKM.003 上送结果与 CIM.001 确认摘要。
     */
    @PostMapping("/pkm/003")
    public PkmSubmissionResult submitPkm003(
        @RequestBody PkmChannelRequest request
    ) {
        return pkmChannelAdminService.submitPkm003(request);
    }

    /**
     * 管理端替渠道一键连续上送 PKM.001.001 与 PKM.003.001 完成公钥申请和登记。
     *
     * @param request 目标渠道代码与可选渠道加密公钥 HEX。
     *
     * @return 两步执行汇总结果。
     */
    @PostMapping("/pkm/register")
    public PkmOnboardingResult registerOneStep(
        @RequestBody PkmChannelRequest request
    ) {
        return pkmChannelAdminService.registerOneStep(request);
    }

    /**
     * 由票交所主动发起 PKM.004.001（票据业务系统密钥更新广播或单渠道点对点补发）。
     *
     * @param request 下发范围、可选目标渠道与是否轮换系统加密密钥标志；可为空，默认全市场广播并轮换密钥。
     *
     * @return PKM.004.001 生成、签名、密钥轮换与下行投递结果摘要。
     */
    @PostMapping("/pkm/004")
    public Pkm004KeyUpdateResult sendPkm004(
        @RequestBody(required = false) Pkm004KeyUpdateRequest request
    ) {
        return pkm004KeyUpdateService.sendKeyUpdate(request);
    }

    /**
     * 汇总目标渠道与证书表中已在本机托管的渠道证书 SHA-256 指纹（只读，不生成新证书）。
     *
     * @param targets 可用目标渠道列表。
     * @param certificates 渠道证书注册表记录。
     *
     * @return 渠道代码到本机证书指纹的映射。
     */
    private Map<String, String> collectLocalCertificateFingerprints(
        List<PublicControlTarget> targets,
        List<ChannelCertificateRecord> certificates
    ) {
        Set<String> channelCodes = new LinkedHashSet<String>();
        if (targets != null) {
            for (PublicControlTarget target : targets) {
                if (target != null && target.getChannelCode() != null) {
                    channelCodes.add(target.getChannelCode());
                }
            }
        }
        if (certificates != null) {
            for (ChannelCertificateRecord cert : certificates) {
                if (cert != null && cert.getChannelCode() != null) {
                    channelCodes.add(cert.getChannelCode());
                }
            }
        }
        Map<String, String> fingerprints = new LinkedHashMap<String, String>();
        for (String channelCode : channelCodes) {
            String fingerprint = certificateService.localChannelCertificateFingerprint(channelCode);
            if (fingerprint != null) {
                fingerprints.put(channelCode, fingerprint);
            }
        }
        return fingerprints;
    }

    /**
     * 汇总当前外部直连渠道的下行回调地址配置状态及广播去重扇出数量（只读预检，供 PKM.004 弹窗展示）。
     *
     * @param targets 可用直连渠道列表。
     *
     * @return 下行回调预检摘要。
     */
    private Map<String, Object> collectDownlinkStatus(List<PublicControlTarget> targets) {
        Map<String, Boolean> channelEndpointStatus = new LinkedHashMap<String, Boolean>();
        List<String> missingExternalChannels = new ArrayList<String>();
        Set<String> distinctBroadcastUrls = new LinkedHashSet<String>();
        int externalCount = 0;
        int internalCount = 0;
        boolean hasDefaultFallbackChannel = false;

        String broadcastFallbackUrl = endpointPolicy != null
            ? endpointPolicy.resolveBroadcastFallbackEndpoint(Pkm004KeyUpdateService.PKM004)
            : (properties.getDownlinkEndpointUrl() == null ? "" : properties.getDownlinkEndpointUrl().trim());
        boolean defaultConfigured = broadcastFallbackUrl != null && !broadcastFallbackUrl.trim().isEmpty();

        if (targets != null) {
            for (PublicControlTarget target : targets) {
                if (target == null || target.getChannelCode() == null) {
                    continue;
                }
                if (target.isInternal()) {
                    internalCount++;
                    continue;
                }
                externalCount++;
                String code = target.getChannelCode();
                boolean singleConfigured = endpointPolicy != null
                    ? endpointPolicy.hasEndpointFor(code)
                    : defaultConfigured;
                channelEndpointStatus.put(code, singleConfigured);
                String broadcastOverride = endpointPolicy != null
                    ? endpointPolicy.resolveBroadcastChannelEndpoint(code, Pkm004KeyUpdateService.PKM004)
                    : "";
                if (broadcastOverride != null && !broadcastOverride.trim().isEmpty()) {
                    distinctBroadcastUrls.add(broadcastOverride.trim());
                } else {
                    hasDefaultFallbackChannel = true;
                    if (!defaultConfigured) {
                        missingExternalChannels.add(code);
                    }
                }
            }
        }
        if (hasDefaultFallbackChannel && defaultConfigured) {
            distinctBroadcastUrls.add(broadcastFallbackUrl.trim());
        }

        Map<String, Object> status = new LinkedHashMap<String, Object>();
        status.put("defaultConfigured", defaultConfigured);
        status.put("externalChannelCount", externalCount);
        status.put("internalChannelCount", internalCount);
        status.put("broadcastOutboxCount", distinctBroadcastUrls.size());
        status.put("missingExternalChannels", missingExternalChannels);
        status.put("channelEndpointStatus", channelEndpointStatus);
        return status;
    }

    /**
     * 组装单个系统密钥的页面数据。
     *
     * @param purpose `encryption` 或 `signing`。
     * @param publicKey SM2 公钥标准 DER HEX。
     * @param exposePrivate 是否返回私钥。
     *
     * @return 页面密钥对象。
     */
    private Map<String, Object> systemKey(
        String purpose,
        String publicKey,
        boolean exposePrivate
    ) {
        boolean signing = "signing".equals(purpose);
        String privateKey = !exposePrivate
            ? null
            : (signing
                ? certificateService.exchangeSigningPrivateKeyBase64()
                : sm2KeyService.privateKeyBase64(purpose));
        Map<String, Object> key = new LinkedHashMap<String, Object>();
        key.put("purpose", purpose);
        key.put("label", signing ? "系统签名密钥（与 CCM013 票交所证书同源）" : "系统加密密钥（DER HEX）");
        key.put("publicKey", publicKey);
        key.put("privateKey", privateKey);
        key.put("privateKeyPkcs8Base64", privateKey);
        key.put(
            "createdAt",
            signing
                ? certificateService.exchangeSigningKeyModifiedAt()
                : sm2KeyService.keyFileModifiedAt(purpose)
        );
        if (!signing) {
            key.put("previousPublicKey", sm2KeyService.previousSystemEncryptionPublicKey());
            key.put("previousArchivedAt", sm2KeyService.previousEncryptionKeyArchivedAt());
        }
        return key;
    }
}
