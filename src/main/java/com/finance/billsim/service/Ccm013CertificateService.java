package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.PostConstruct;
import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1Set;
import org.bouncycastle.asn1.DERBitString;
import org.bouncycastle.asn1.DEROctetString;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.DERSet;
import org.bouncycastle.asn1.gm.GMObjectIdentifiers;
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.Attribute;
import org.bouncycastle.asn1.pkcs.ContentInfo;
import org.bouncycastle.asn1.pkcs.IssuerAndSerialNumber;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.SignedData;
import org.bouncycastle.asn1.pkcs.SignerInfo;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.Certificate;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.asn1.x509.TBSCertificate;
import org.bouncycastle.asn1.x509.Time;
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.util.encoders.Hex;
import org.springframework.stereotype.Service;

/**
 * CCM.013.002 数字证书的生成、PKCS#7 签名和验签服务。
 *
 * <p><b>职责契约：</b>安全边界：本类为票交所和每个业务办理渠道维护自签名 SM2 数字证书，
 * 按概述分册要求使用带签名者证书（公钥）的 PKCS#7 对报文 `<MainBody>` 加签，并在交换端
 * 解析证书、验证签名覆盖范围、证书自签名和有效期；不执行 SM4 信封、证书链信任校验或 HSM 操作。
 * <p><b>结构说明：</b>私钥和证书保存在 `simulator.security.key-store-directory/certificates`
 * 下的 `<alias>.pk8` 与 `<alias>.der`；票交所别名为 `exchange`，渠道别名为 `channel-<6 位渠道>`。
 * 对页面提供 {@code exchangeCertificate}、{@code ensureChannelCertificate}、
 * {@code rotateChannelCertificate}；对报文流提供 {@code signAsExchange}、{@code signAsChannel}、
 * {@code verify}、{@code extractMainBody} 和 {@code applySignature}。
 * <p><b>关键不变量：</b>签名覆盖从 `<MainBody>` 开始到 `</MainBody>` 结束的原始文本；PKCS#7
 * 内嵌的证书必须是签名证书；证书指纹按 DER 的 SHA-256 计算；私钥只落本机密钥目录，绝不进入
 * 数据库、报文或接口响应；仿真证书是自签名证书，不能宣称为生产级证书体系。
 */
@Service
public class Ccm013CertificateService {
    private static final String PROVIDER = "BC";
    private static final String EXCHANGE_ALIAS = "exchange";
    private static final String EXCHANGE_LABEL = "CPES-EXCHANGE";
    private static final String CHANNEL_ALIAS_PREFIX = "channel-";
    private static final String SIGNATURE_ALGORITHM = "SM3withSM2";
    private static final ASN1ObjectIdentifier GM_SIGNED_DATA_OID =
        new ASN1ObjectIdentifier("1.2.156.10197.6.1.4.2.2");
    private static final ASN1ObjectIdentifier GM_DATA_OID =
        new ASN1ObjectIdentifier("1.2.156.10197.6.1.4.2.1");
    private static final int MAX_SIGNATURE_LENGTH = 10000;
    private static final long CERTIFICATE_VALID_DAYS = 3650L;
    private static final Pattern MAIN_BODY = Pattern.compile(
        "(?s)<MainBody(?:\\s[^>]*)?>.*?</MainBody>"
    );
    private static final Pattern CDES_SIGNATURE = Pattern.compile(
        "(?s)<CdesSgntr>.*?</CdesSgntr>"
    );

    private final Path certificateDirectory;
    private final Sm2KeyService sm2KeyService;
    private final Clock clock;
    private final CertificateStore store;

    /**
     * 构造数字证书服务并解析证书目录。
     *
     * <p>实现要点：只解析 `simulator.security.key-store-directory/certificates` 目录，
     * 构造阶段不生成密钥、不读文件。
     *
     * @param properties 仿真配置，提供密钥目录。
     * @param sm2KeyService SM2 密钥服务，用于生成证书密钥对。
     * @param clock 统一业务时钟，用于证书有效期和展示时间。
     */
    public Ccm013CertificateService(
        SimulatorProperties properties,
        Sm2KeyService sm2KeyService,
        Clock clock
    ) {
        this.certificateDirectory = Paths.get(
            properties.getSecurity().getKeyStoreDirectory()
        ).toAbsolutePath().normalize().resolve("certificates");
        this.sm2KeyService = sm2KeyService;
        this.clock = clock;
        this.store = new CertificateStore();
    }

    /**
     * 确保国密 Provider 已注册，并预先准备票交所证书。
     *
     * <p>实现要点：其他组件可能先于 `Sm2KeyService` 触发本服务，因此这里幂等注册
     * BouncyCastle；随后加载或生成票交所证书，避免首次页面打开时才创建文件。
     */
    @PostConstruct
    public synchronized void initialize() {
        if (Security.getProvider(PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        exchangeCertificate();
    }

    /**
     * 返回票交所当前数字证书，缺失时生成一对新 SM2 密钥和自签名证书。
     *
     * <p>实现要点：以 `exchange` 为别名加载 `.pk8` 和 `.der`；任一文件缺失或解析失败时重新生成并覆盖，
     * 保证页面展示、下行签名和渠道验签使用同一张证书。
     *
     * @return 票交所证书公开信息。
     */
    public Ccm013CertificateInfo exchangeCertificate() {
        return info(
            "EXCHANGE",
            store.loadOrCreate(EXCHANGE_ALIAS, EXCHANGE_LABEL).certificate
        );
    }

    /**
     * 轮换并重新生成票交所数字证书，用于票交所换证广播场景（CCM.013.002 下行 CC00）。
     *
     * <p>实现要点：覆盖 `exchange` 别名下的私钥和证书文件，后续下行 CCM.013 广播及其他
     * `CdesSgntr` 签名均立即切换为新证书私钥。
     *
     * @return 新生成的票交所证书公开信息。
     */
    public Ccm013CertificateInfo rotateExchangeCertificate() {
        return info(
            "EXCHANGE",
            store.generate(EXCHANGE_ALIAS, EXCHANGE_LABEL).certificate
        );
    }

    /**
     * 确保指定渠道存在可用的数字证书，缺失时生成。
     *
     * <p>实现要点：用于页面展示渠道“准备中的新证书”和首次 CC00 上送；不会读取或改动注册表，
     * 证书是否已被票交所绑定由 {@link ChannelCertificateService} 判断。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 渠道证书公开信息。
     */
    public Ccm013CertificateInfo ensureChannelCertificate(String channelCode) {
        return info(
            channelCode,
            store.loadOrCreate(
                channelAlias(channelCode),
                channelLabel(channelCode)
            ).certificate
        );
    }

    /**
     * 重新生成渠道数字证书，表示渠道准备了一张新证书。
     *
     * <p>实现要点：覆盖渠道别名下的私钥和证书文件；新证书用于 CC00 上行的 `PtcptSgntr`，
     * 交换端验签成功后才写入注册表。旧证书的公开信息仍保留在数据库中用于追溯。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 新生成的渠道证书公开信息。
     */
    public Ccm013CertificateInfo rotateChannelCertificate(String channelCode) {
        return info(
            channelCode,
            store.generate(
                channelAlias(channelCode),
                channelLabel(channelCode)
            ).certificate
        );
    }

    /**
     * 判断渠道是否已经在本机生成过证书。
     *
     * <p>实现要点：只检查密钥和证书文件是否同时存在，不访问数据库，不生成新证书；
     * CC02 撤销前必须为 true，避免用一张从未上送的证书去撤销。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 已存在返回 true。
     */
    public boolean hasChannelCertificate(String channelCode) {
        return store.exists(channelAlias(channelCode));
    }

    /**
     * 备份票交所当前磁盘证书与私钥字节，供轮换后发生校验或下行失败时回滚恢复。
     *
     * @return 票交所证书备份快照。
     */
    public CertificateBackup backupExchangeCertificate() {
        return store.backup(EXCHANGE_ALIAS);
    }

    /**
     * 备份指定渠道当前磁盘证书与私钥字节，供上行 CC00/CC02 被门禁拒绝时回滚恢复。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 渠道证书备份快照。
     */
    public CertificateBackup backupChannelCertificate(String channelCode) {
        return store.backup(channelAlias(channelCode));
    }

    /**
     * 按备份快照回滚磁盘证书与私钥文件并刷新内存缓存。
     *
     * @param backup 之前保存的证书备份快照，可为空。
     */
    public void restoreCertificate(CertificateBackup backup) {
        if (backup == null) {
            return;
        }
        store.restore(backup);
    }

    /**
     * 用渠道已有本机证书私钥生成 SM2/SM3 裸签；若本机尚未托管该渠道证书，则使用临时内存密钥签名，
     * 不向磁盘写入新证书文件（避免测试未绑证渠道门禁拒绝时静默污染本机证书目录）。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param mainBodyXml `<MainBody>...</MainBody>` 原始文本。
     *
     * @return Base64 编码的 SM2 裸签。
     */
    public String signNakedAsChannelOrEphemeral(String channelCode, String mainBodyXml) {
        String alias = channelAlias(channelCode);
        PrivateKey signingKey;
        if (store.exists(alias)) {
            signingKey = store.loadOrCreate(alias, channelLabel(channelCode)).privateKey;
        } else {
            signingKey = sm2KeyService.generateEphemeralKeyPair().getPrivate();
        }
        try {
            Signature signer = Signature.getInstance(SIGNATURE_ALGORITHM, PROVIDER);
            signer.initSign(signingKey);
            signer.update(mainBodyXml.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception exception) {
            throw new IllegalStateException("生成渠道裸签失败", exception);
        }
    }

    /**
     * 只读查询指定渠道在本机托管证书的 SHA-256 指纹。
     *
     * <p>实现要点：只在本机 `.pk8` 和 `.der` 文件均存在时读取指纹，不生成新证书；
     * 供安全控制页判断当前生效证书是否由本机托管，从而在代发 PKM 报名前提示验签风险。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 本机证书的 SHA-256 指纹；本机未托管或读取失败时返回 null。
     */
    public String localChannelCertificateFingerprint(String channelCode) {
        if (channelCode == null || !channelCode.matches("[0-9]{6}")) {
            return null;
        }
        String alias = CHANNEL_ALIAS_PREFIX + channelCode;
        if (!store.exists(alias)) {
            return null;
        }
        try {
            return info(channelCode, store.loadOrCreate(alias, channelLabel(channelCode)).certificate)
                .getFingerprint();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * 用票交所当前证书对 `<MainBody>` 做 PKCS#7 签名。
     *
     * <p>实现要点：签名内容取传入的原始 `<MainBody>` 片段，签名值内嵌票交所证书；
     * 供下行 CCM.013.002 的 `CdesSgntr` 使用。
     *
     * @param mainBodyXml 从下行报文提取的 `<MainBody>...</MainBody>` 原文。
     *
     * @return Base64 编码的 PKCS#7 SignedData。
     */
    public String signAsExchange(String mainBodyXml) {
        return sign(EXCHANGE_ALIAS, EXCHANGE_LABEL, mainBodyXml);
    }

    /**
     * 用渠道当前证书对 `<MainBody>` 做 PKCS#7 签名。
     *
     * <p>实现要点：供上行 CCM.013.002 的 `PtcptSgntr` 使用；渠道证书缺失时先生成一张，
     * 确保上行报文的签名证书与后续注册表登记的是同一张。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param mainBodyXml 从上行报文提取的 `<MainBody>...</MainBody>` 原文。
     *
     * @return Base64 编码的 PKCS#7 SignedData。
     */
    public String signAsChannel(String channelCode, String mainBodyXml) {
        return sign(
            channelAlias(channelCode),
            channelLabel(channelCode),
            mainBodyXml
        );
    }

    /**
     * 用票交所当前证书私钥对 `<MainBody>` 生成 SM2/SM3 裸签。
     *
     * <p>实现要点：与 `CCM.013.002` 下发的票交所证书共用同一对 `exchange` SM2 密钥，
     * 供 `PKM.002.001` 等下行报文的 `CdesSgntr` 使用，确保渠道导入票交所证书后可直接验签。
     *
     * @param mainBodyXml `<MainBody>...</MainBody>` 原始文本。
     *
     * @return Base64 编码的 SM2 裸签。
     */
    public String signNakedAsExchange(String mainBodyXml) {
        StoredCertificate stored = store.loadOrCreate(EXCHANGE_ALIAS, EXCHANGE_LABEL);
        try {
            Signature signer = Signature.getInstance(SIGNATURE_ALGORITHM, PROVIDER);
            signer.initSign(stored.privateKey);
            signer.update(mainBodyXml.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception exception) {
            throw new IllegalStateException("生成票交所裸签失败", exception);
        }
    }

    /**
     * 用与 `CCM.013.002` 同源的票交所证书私钥对报文 `<MainBody>` 生成 SM2/SM3 裸签并写入 `<CdesSgntr>`。
     *
     * <p>实现要点：若 XML 中不存在 `<MainBody>` 或 `<CdesSgntr>`，原样返回。
     *
     * @param xml 待签名的完整下行 XML。
     *
     * @return 替换 `<CdesSgntr>` 后的 XML。
     */
    public String signCdes(String xml) {
        if (xml == null) {
            return null;
        }
        Matcher bodyMatcher = MAIN_BODY.matcher(xml);
        if (!bodyMatcher.find()) {
            return xml;
        }
        Matcher signatureMatcher = CDES_SIGNATURE.matcher(xml);
        if (!signatureMatcher.find()) {
            return xml;
        }
        String signature = signNakedAsExchange(bodyMatcher.group());
        return signatureMatcher.replaceFirst(
            Matcher.quoteReplacement("<CdesSgntr>" + signature + "</CdesSgntr>")
        );
    }

    /**
     * 返回票交所当前签名证书对应的标准 DER HEX 公钥。
     *
     * @return 票交所签名公钥标准 X.509 DER HEX。
     */
    public String exchangeSigningPublicKeyDerHex() {
        StoredCertificate stored = store.loadOrCreate(EXCHANGE_ALIAS, EXCHANGE_LABEL);
        return Hex.toHexString(stored.certificate.getPublicKey().getEncoded()).toUpperCase();
    }

    /**
     * 返回票交所当前签名私钥的 PKCS#8 Base64（仅用于本地仿真排查）。
     *
     * @return PKCS#8 私钥 Base64。
     */
    public String exchangeSigningPrivateKeyBase64() {
        StoredCertificate stored = store.loadOrCreate(EXCHANGE_ALIAS, EXCHANGE_LABEL);
        return Base64.getEncoder().encodeToString(stored.privateKey.getEncoded());
    }

    /**
     * 返回票交所签名私钥文件的最后修改时间。
     *
     * @return ISO 时间文本；无法读取时返回 null。
     */
    public String exchangeSigningKeyModifiedAt() {
        return store.privateKeyModifiedAt(EXCHANGE_ALIAS);
    }

    /**
     * 用渠道当前证书私钥对 `<MainBody>` 生成 SM2/SM3 裸签。
     *
     * <p>实现要点：供 PKM.001/PKM.003 及联调样例生成 `PtcptSgntr`；签名值为 Base64 裸签，
     * 不使用 PKCS#7，也不携带证书；证书缺失时先生成一张，保证签名与后续 CCM013 注册一致。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param mainBodyXml `<MainBody>...</MainBody>` 原始文本。
     *
     * @return Base64 编码的 SM2 裸签。
     */
    public String signNakedAsChannel(String channelCode, String mainBodyXml) {
        StoredCertificate stored = store.loadOrCreate(
            channelAlias(channelCode),
            channelLabel(channelCode)
        );
        try {
            Signature signer = Signature.getInstance(SIGNATURE_ALGORITHM, PROVIDER);
            signer.initSign(stored.privateKey);
            signer.update(mainBodyXml.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception exception) {
            throw new IllegalStateException("生成渠道裸签失败", exception);
        }
    }

    /**
     * 使用票交所当前证书公钥验证 SM2/SM3 裸签。
     *
     * @param signatureBase64 Base64 编码的 SM2 裸签。
     * @param mainBodyXml `<MainBody>...</MainBody>` 原文。
     * @return 验签通过返回 true。
     */
    public boolean verifyNakedAsExchange(String signatureBase64, String mainBodyXml) {
        if (signatureBase64 == null || signatureBase64.trim().isEmpty()
            || mainBodyXml == null || mainBodyXml.isEmpty()) {
            return false;
        }
        try {
            StoredCertificate stored = store.loadOrCreate(EXCHANGE_ALIAS, EXCHANGE_LABEL);
            Signature verifier = Signature.getInstance(SIGNATURE_ALGORITHM, PROVIDER);
            verifier.initVerify(stored.certificate.getPublicKey());
            verifier.update(mainBodyXml.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getMimeDecoder().decode(signatureBase64.trim()));
        } catch (Exception exception) {
            return false;
        }
    }

    /**
     * 验证渠道上送或票交所下行的 PKCS#7 签名。
     *
     * <p>实现要点：兼容 Attached（内嵌原文）与 Detached（分离式）SignedData、换行 Base64、
     * 多证书链按 IssuerAndSerialNumber 匹配签名者证书，以及含 SignedAttrs（authenticatedAttributes）
     * 的 CMS/PKCS#7 结构；用签名者证书公钥验证 SM3withSM2 签名，自签名证书校验自身签名并检查有效期。
     *
     * <p>失败语义：Base64、ASN.1、证书解析、签名不匹配、内容不一致或证书过期时返回
     * `valid=false` 并给出可读原因，不抛出底层异常。
     *
     * @param signatureBase64 Base64 编码的 PKCS#7 SignedData。
     * @param mainBodyXml 从同一报文提取的 `<MainBody>...</MainBody>` 原文。
     *
     * @return 验签结果；成功时包含签名者证书信息。
     */
    public Ccm013Verification verify(String signatureBase64, String mainBodyXml) {
        if (signatureBase64 == null || signatureBase64.trim().isEmpty()) {
            return new Ccm013Verification(false, "报文缺少数字签名", null);
        }
        if (mainBodyXml == null || mainBodyXml.isEmpty()) {
            return new Ccm013Verification(false, "报文缺少 MainBody，无法验签", null);
        }
        try {
            byte[] der = Base64.getMimeDecoder().decode(signatureBase64.trim());
            ContentInfo outer = ContentInfo.getInstance(der);
            if (!PKCSObjectIdentifiers.signedData.equals(outer.getContentType())
                && !GM_SIGNED_DATA_OID.equals(outer.getContentType())) {
                return new Ccm013Verification(false, "签名不是 PKCS#7 SignedData", null);
            }
            SignedData signedData = SignedData.getInstance(outer.getContent());
            if (signedData.getCertificates() == null
                || signedData.getCertificates().size() == 0) {
                return new Ccm013Verification(false, "PKCS#7 未携带签名者证书", null);
            }
            if (!PKCSObjectIdentifiers.data.equals(
                signedData.getContentInfo().getContentType()
            ) && !GM_DATA_OID.equals(
                signedData.getContentInfo().getContentType()
            )) {
                return new Ccm013Verification(false, "PKCS#7 内容类型不是 data", null);
            }
            if (signedData.getSignerInfos() == null
                || signedData.getSignerInfos().size() == 0) {
                return new Ccm013Verification(false, "PKCS#7 未携带签名者信息", null);
            }
            byte[] expected = mainBodyXml.getBytes(StandardCharsets.UTF_8);
            byte[] contentBytes = expected;
            if (signedData.getContentInfo().getContent() != null) {
                byte[] embedded = ASN1OctetString.getInstance(
                    signedData.getContentInfo().getContent()
                ).getOctets();
                if (!Arrays.equals(embedded, expected)) {
                    return new Ccm013Verification(false, "签名内容与报文 MainBody 不一致", null);
                }
                contentBytes = embedded;
            }
            SignerInfo signerInfo = SignerInfo.getInstance(
                signedData.getSignerInfos().getObjectAt(0)
            );
            X509Certificate certificate = resolveSignerCertificate(
                signedData.getCertificates(),
                signerInfo.getIssuerAndSerialNumber()
            );
            if (certificate == null) {
                return new Ccm013Verification(
                    false,
                    "PKCS#7 证书链中未找到与 SignerInfo 匹配的签名者证书",
                    null
                );
            }
            if (certificate.getSubjectX500Principal().equals(
                certificate.getIssuerX500Principal()
            )) {
                certificate.verify(certificate.getPublicKey());
            }
            ASN1Set authAttrs = signerInfo.getAuthenticatedAttributes();
            byte[] dataToVerify = contentBytes;
            if (authAttrs != null && authAttrs.size() > 0) {
                if (!verifyMessageDigestAttribute(authAttrs, contentBytes, signerInfo.getDigestAlgorithm())) {
                    return new Ccm013Verification(
                        false,
                        "PKCS#7 SignedAttrs 摘要与报文 MainBody 不一致",
                        null
                    );
                }
                // RFC 5652 Section 5.4：验签时须以通用 SET (0x31) 编码替代隐式 [0] 标签。
                dataToVerify = new DERSet(authAttrs.toArray()).getEncoded("DER");
            }
            Signature verifier = Signature.getInstance(SIGNATURE_ALGORITHM, PROVIDER);
            verifier.initVerify(certificate.getPublicKey());
            verifier.update(dataToVerify);
            if (!verifier.verify(signerInfo.getEncryptedDigest().getOctets())) {
                return new Ccm013Verification(false, "数字签名验证失败", null);
            }
            LocalDateTime now = LocalDateTime.now(clock);
            LocalDateTime validFrom = toLocalDateTime(certificate.getNotBefore());
            LocalDateTime validTo = toLocalDateTime(certificate.getNotAfter());
            if (now.isBefore(validFrom) || now.isAfter(validTo)) {
                return new Ccm013Verification(false, "签名者证书不在有效期内", null);
            }
            return new Ccm013Verification(true, null, info(null, certificate));
        } catch (Exception exception) {
            return new Ccm013Verification(
                false,
                "数字签名解析或验签失败：" + exception.getClass().getSimpleName(),
                null
            );
        }
    }

    /**
     * 在关闭入站验签开关时，尝试从 PKCS#7 SignedData 或原始 Base64 X.509 证书中提取证书公开元数据，
     * 不验证数字签名、摘要及证书有效期；当内容为非证书占位文本（如 SIMULATED）时返回 null。
     *
     * @param signatureBase64 报文 `PtcptSgntr` 文本。
     *
     * @return 解析得到的 SM2 证书公开信息；无法提取时返回 null。
     */
    public Ccm013CertificateInfo extractCertificateWithoutVerification(String signatureBase64) {
        if (signatureBase64 == null || signatureBase64.trim().isEmpty()) {
            return null;
        }
        byte[] der;
        try {
            der = Base64.getMimeDecoder().decode(signatureBase64.trim());
        } catch (IllegalArgumentException exception) {
            return null;
        }
        if (der == null || der.length == 0) {
            return null;
        }
        try {
            ContentInfo outer = ContentInfo.getInstance(der);
            if (outer != null
                && (PKCSObjectIdentifiers.signedData.equals(outer.getContentType())
                    || GM_SIGNED_DATA_OID.equals(outer.getContentType()))) {
                SignedData signedData = SignedData.getInstance(outer.getContent());
                ASN1Set certs = signedData == null ? null : signedData.getCertificates();
                if (certs != null && certs.size() > 0) {
                    IssuerAndSerialNumber signerId = null;
                    if (signedData.getSignerInfos() != null && signedData.getSignerInfos().size() > 0) {
                        SignerInfo signerInfo = SignerInfo.getInstance(
                            signedData.getSignerInfos().getObjectAt(0)
                        );
                        signerId = signerInfo == null ? null : signerInfo.getIssuerAndSerialNumber();
                    }
                    X509Certificate cert = resolveSignerCertificate(certs, signerId);
                    if (cert == null) {
                        cert = toCertificate(Certificate.getInstance(certs.getObjectAt(0)));
                    }
                    if (cert != null && cert.getPublicKey() instanceof ECPublicKey) {
                        return info(null, cert);
                    }
                }
            }
        } catch (Exception ignored) {
            // 非 PKCS#7 结构时继续尝试裸 X.509 DER 证书，均失败则返回 null。
        }
        try {
            X509Certificate cert = (X509Certificate) CertificateFactory
                .getInstance("X.509", PROVIDER)
                .generateCertificate(new ByteArrayInputStream(der));
            if (cert != null && cert.getPublicKey() instanceof ECPublicKey) {
                return info(null, cert);
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    /**
     * 按 SignerInfo 的 IssuerAndSerialNumber 从证书集中定位签名者叶证书。
     */
    private X509Certificate resolveSignerCertificate(
        ASN1Set certificates,
        IssuerAndSerialNumber signerId
    ) {
        if (certificates == null || certificates.size() == 0) {
            return null;
        }
        if (signerId != null) {
            BigInteger targetSerial = signerId.getCertificateSerialNumber().getValue();
            X500Name targetIssuer = signerId.getName();
            for (int index = 0; index < certificates.size(); index++) {
                X509Certificate candidate = toCertificate(
                    Certificate.getInstance(certificates.getObjectAt(index))
                );
                X500Name candidateIssuer = X500Name.getInstance(
                    candidate.getIssuerX500Principal().getEncoded()
                );
                if (candidate.getSerialNumber().equals(targetSerial)
                    && candidateIssuer.equals(targetIssuer)) {
                    return candidate;
                }
            }
        }
        return certificates.size() == 1
            ? toCertificate(Certificate.getInstance(certificates.getObjectAt(0)))
            : null;
    }

    /**
     * 校验 SignedAttrs 中的 messageDigest 属性与原文摘要一致。
     */
    private boolean verifyMessageDigestAttribute(
        ASN1Set authAttrs,
        byte[] contentBytes,
        AlgorithmIdentifier digestAlgorithm
    ) throws Exception {
        byte[] expectedDigest = null;
        for (int index = 0; index < authAttrs.size(); index++) {
            Attribute attribute = Attribute.getInstance(authAttrs.getObjectAt(index));
            if (PKCSObjectIdentifiers.pkcs_9_at_messageDigest.equals(attribute.getAttrType())
                && attribute.getAttrValues() != null
                && attribute.getAttrValues().size() > 0) {
                expectedDigest = ASN1OctetString.getInstance(
                    attribute.getAttrValues().getObjectAt(0)
                ).getOctets();
                break;
            }
        }
        if (expectedDigest == null) {
            return false;
        }
        String digestName = digestAlgorithm != null
            && NISTObjectIdentifiers.id_sha256.equals(digestAlgorithm.getAlgorithm())
            ? "SHA-256"
            : "SM3";
        MessageDigest digest = MessageDigest.getInstance(digestName, PROVIDER);
        byte[] actualDigest = digest.digest(contentBytes);
        return Arrays.equals(expectedDigest, actualDigest);
    }

    /**
     * 从 XML 中提取第一个 `<MainBody>...</MainBody>` 原文。
     *
     * <p>实现要点：使用非贪婪匹配保留原始文本，供签名和验签使用；找不到时抛出业务校验异常，
     * 避免生成没有签名覆盖范围的空报文。
     *
     * @param xml 完整报文体。
     *
     * @return `<MainBody>` 起始到 `</MainBody>` 结束的原文。
     */
    public String extractMainBody(String xml) {
        Matcher matcher = MAIN_BODY.matcher(xml == null ? "" : xml);
        if (!matcher.find()) {
            throw new BusinessValidationException(
                "CERTIFICATE_MESSAGE_BODY_MISSING",
                "报文缺少 MainBody，无法生成数字签名"
            );
        }
        return matcher.group();
    }

    /**
     * 把签名值写入指定签名节点。
     *
     * <p>实现要点：只替换第一个同名节点，签名值按 XML 文本转义；找不到节点时原样返回，
     * 由后续 XSD 校验暴露结构错误，避免静默丢弃签名。
     *
     * @param xml 已组装的完整 XML。
     * @param elementName `PtcptSgntr` 或 `CdesSgntr`。
     * @param signatureBase64 PKCS#7 签名 Base64。
     *
     * @return 替换签名节点后的 XML。
     */
    public String applySignature(
        String xml,
        String elementName,
        String signatureBase64
    ) {
        Pattern pattern = Pattern.compile(
            "(?s)<" + elementName + ">.*?</" + elementName + ">"
        );
        Matcher matcher = pattern.matcher(xml);
        if (!matcher.find()) {
            return xml;
        }
        String replacement = "<" + elementName + ">"
            + escape(signatureBase64)
            + "</" + elementName + ">";
        return matcher.replaceFirst(Matcher.quoteReplacement(replacement));
    }

    /**
     * 使用指定别名生成 PKCS#7 签名。
     *
     * <p>实现要点：先加载或生成证书和私钥，再生成 SignedData；票交所和渠道复用同一签名实现，
     * 仅密钥材料不同。
     *
     * @param alias 证书别名，由服务内部按归属生成。
     * @param label 证书 CN 标签，用于自签名证书主题。
     * @param mainBodyXml 待签名的 `<MainBody>` 原始文本。
     *
     * @return Base64 编码的 PKCS#7 签名。
     */
    private String sign(String alias, String label, String mainBodyXml) {
        return store.sign(store.loadOrCreate(alias, label), mainBodyXml);
    }

    /**
     * 返回渠道证书别名。
     *
     * <p>实现要点：别名只由 6 位渠道代码组成，不接受外部任意路径，避免目录穿越。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 渠道证书别名。
     */
    private String channelAlias(String channelCode) {
        if (channelCode == null || !channelCode.matches("[0-9]{6}")) {
            throw new BusinessValidationException(
                "CERTIFICATE_CHANNEL_INVALID",
                "数字证书渠道代码必须为 6 位数字"
            );
        }
        return CHANNEL_ALIAS_PREFIX + channelCode;
    }

    /**
     * 返回写入证书主题的渠道标签。
     *
     * <p>实现要点：使用 `CPES-CHANNEL-<渠道代码>`，便于页面和联调人员从 DN 区分渠道；
     * 不是信任依据，绑定关系仍以传输头和注册表为准。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 证书 CN 标签。
     */
    private String channelLabel(String channelCode) {
        return "CPES-CHANNEL-" + channelCode;
    }

    /**
     * 把 X.509 证书转换为公开信息。
     *
     * <p>实现要点：从证书真实编码计算 SHA-256 指纹，从公钥点计算未压缩 HEX；
     * 时间按本地时区展示，避免页面出现 UTC 偏移。
     *
     * @param owner 归属：`EXCHANGE`、6 位渠道代码或空。
     * @param certificate 已解析的 X.509 证书。
     *
     * @return 证书公开信息。
     */
    private Ccm013CertificateInfo info(String owner, X509Certificate certificate) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String fingerprint = Hex.toHexString(
                digest.digest(certificate.getEncoded())
            ).toUpperCase();
            ECPublicKey publicKey = (ECPublicKey) certificate.getPublicKey();
            String publicKeyHex = Hex.toHexString(
                publicKey.getQ().getEncoded(false)
            ).toUpperCase();
            return new Ccm013CertificateInfo(
                owner,
                certificate.getSubjectX500Principal().getName(),
                certificate.getIssuerX500Principal().getName(),
                certificate.getSerialNumber().toString(16).toUpperCase(),
                fingerprint,
                publicKeyHex,
                certificate.getSigAlgName(),
                toLocalDateTime(certificate.getNotBefore()),
                toLocalDateTime(certificate.getNotAfter())
            );
        } catch (Exception exception) {
            throw new IllegalStateException("解析数字证书信息失败", exception);
        }
    }

    /**
     * 把证书字节转换为 Java X.509 证书。
     *
     * <p>实现要点：使用 BouncyCastle Provider 解析 DER；转换失败时抛出运行时异常，
     * 由验签方法统一转换为失败结果。
     *
     * @param certificate BouncyCastle 证书结构。
     *
     * @return Java X.509 证书。
     */
    private X509Certificate toCertificate(Certificate certificate) {
        try {
            return (X509Certificate) CertificateFactory
                .getInstance("X.509", PROVIDER)
                .generateCertificate(new ByteArrayInputStream(
                    certificate.getEncoded("DER")
                ));
        } catch (Exception exception) {
            throw new IllegalStateException("读取签名者证书失败", exception);
        }
    }

    /**
     * 把证书时间转换为本地日期时间。
     *
     * <p>实现要点：使用 JVM 本地时区，与页面和数据库的 `Asia/Shanghai` 展示保持一致；
     * 证书本身是绝对时间点，不改变签名语义。
     *
     * @param date 证书生效或失效时间。
     *
     * @return 本地日期时间。
     */
    private LocalDateTime toLocalDateTime(Date date) {
        return LocalDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault());
    }

    /**
     * 转义签名文本中的 XML 特殊字符。
     *
     * <p>实现要点：Base64 通常不含特殊字符，但统一转义可避免未来证书链文本破坏 XML 结构。
     *
     * @param value 待写入 XML 文本节点的签名。
     *
     * @return 转义后的签名文本。
     */
    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }

    /**
     * 证书文件读写和 PKCS#7 组装的内部实现。
     *
     * <p><b>职责契约：</b>安全边界：本类型只在 {@link Ccm013CertificateService} 内部使用，
     * 负责按别名读写私钥和证书文件，不判断业务状态。
     * <p><b>结构说明：</b>{@code exists} 判断文件是否完整；{@code loadOrCreate} 加载或生成；
     * {@code generate} 强制生成新证书；{@code sign} 用已加载私钥生成 PKCS#7。
     * <p><b>关键不变量：</b>私钥文件只写入本机证书目录；证书和私钥必须成对存在。
     */
    /**
     * 磁盘证书与私钥的原子回滚快照。
     */
    public static final class CertificateBackup {
        private final String alias;
        private final boolean existed;
        private final byte[] privateKeyBytes;
        private final byte[] certificateDerBytes;

        private CertificateBackup(
            String alias,
            boolean existed,
            byte[] privateKeyBytes,
            byte[] certificateDerBytes
        ) {
            this.alias = alias;
            this.existed = existed;
            this.privateKeyBytes = privateKeyBytes;
            this.certificateDerBytes = certificateDerBytes;
        }
    }

    private final class CertificateStore {
        private final ConcurrentHashMap<String, StoredCertificate> cache =
            new ConcurrentHashMap<String, StoredCertificate>();
        private final ConcurrentHashMap<String, Object> aliasLocks =
            new ConcurrentHashMap<String, Object>();

        /**
         * 返回指定证书别名对应的互斥锁对象，避免不同别名之间互相阻塞。
         *
         * @param alias 证书别名。
         *
         * @return 别名级锁对象。
         */
        private Object lockFor(String alias) {
            return aliasLocks.computeIfAbsent(alias, key -> new Object());
        }

        /**
         * 判断别名下的私钥和证书文件是否都存在。
         *
         * <p>实现要点：只做文件存在性判断，不解析内容。
         *
         * @param alias 证书别名，由服务内部生成。
         *
         * @return 两个文件都存在时返回 true。
         */
        private boolean exists(String alias) {
            return Files.exists(privatePath(alias)) && Files.exists(certPath(alias));
        }

        private CertificateBackup backup(String alias) {
            synchronized (lockFor(alias)) {
                try {
                    Path pkPath = privatePath(alias);
                    Path crtPath = certPath(alias);
                    if (Files.exists(pkPath) && Files.exists(crtPath)) {
                        return new CertificateBackup(
                            alias,
                            true,
                            Files.readAllBytes(pkPath),
                            Files.readAllBytes(crtPath)
                        );
                    }
                    return new CertificateBackup(alias, false, null, null);
                } catch (Exception exception) {
                    throw new IllegalStateException("备份数字证书失败：" + alias, exception);
                }
            }
        }

        private void restore(CertificateBackup backup) {
            String alias = backup.alias;
            synchronized (lockFor(alias)) {
                try {
                    Path pkPath = privatePath(alias);
                    Path crtPath = certPath(alias);
                    if (backup.existed) {
                        Files.createDirectories(certificateDirectory);
                        Files.write(pkPath, backup.privateKeyBytes);
                        Files.write(crtPath, backup.certificateDerBytes);
                        cache.put(alias, load(alias));
                    } else {
                        Files.deleteIfExists(pkPath);
                        Files.deleteIfExists(crtPath);
                        cache.remove(alias);
                    }
                } catch (Exception exception) {
                    throw new IllegalStateException("回滚数字证书失败：" + alias, exception);
                }
            }
        }

        /**
         * 读取指定别名私钥文件的最后修改时间。
         *
         * @param alias 证书别名。
         *
         * @return ISO 时间文本；文件不存在或读取失败时返回 null。
         */
        private String privateKeyModifiedAt(String alias) {
            try {
                Path path = privatePath(alias);
                return Files.exists(path)
                    ? Files.getLastModifiedTime(path).toInstant().toString()
                    : null;
            } catch (Exception exception) {
                return null;
            }
        }

        /**
         * 加载别名下的证书和私钥，文件缺失或损坏时重新生成。
         *
         * <p>实现要点：优先无锁读取内存缓存，消除高频签名路径上的磁盘 I/O 与全局锁串行化；
         * 缓存未命中时仅按别名加锁加载或重建。
         *
         * @param alias 证书别名，由服务内部生成。
         * @param label 证书 CN 标签，用于自签名证书主题。
         *
         * @return 证书和私钥。
         */
        private StoredCertificate loadOrCreate(String alias, String label) {
            StoredCertificate cached = cache.get(alias);
            if (cached != null) {
                return cached;
            }
            synchronized (lockFor(alias)) {
                cached = cache.get(alias);
                if (cached != null) {
                    return cached;
                }
                if (exists(alias)) {
                    try {
                        StoredCertificate loaded = load(alias);
                        cache.put(alias, loaded);
                        return loaded;
                    } catch (RuntimeException exception) {
                        // 密钥文件损坏时重新生成，避免仿真页面因历史文件无法使用。
                    }
                }
                return generate(alias, label);
            }
        }

        /**
         * 强制生成别名下的 SM2 密钥和自签名证书并写入文件。
         *
         * <p>实现要点：私钥写 PKCS#8，证书写 DER；目录不存在时创建；
         * 序列号取正随机数，有效期从当前时间前一天开始，避免时钟偏差导致刚生成即失效。
         *
         * @param alias 证书别名，由服务内部生成。
         * @param label 证书 CN 标签，用于自签名证书主题。
         *
         * @return 新生成的证书和私钥。
         */
        private StoredCertificate generate(String alias, String label) {
            synchronized (lockFor(alias)) {
                try {
                    Files.createDirectories(certificateDirectory);
                    KeyPair keyPair = sm2KeyService.generateEphemeralKeyPair();
                    X500Name name = new X500Name("CN=" + label + ",O=SHCPE,C=CN");
                    AlgorithmIdentifier algorithm = new AlgorithmIdentifier(
                        GMObjectIdentifiers.sm2sign_with_sm3
                    );
                    BigInteger serial = new BigInteger(63, new SecureRandom())
                        .add(BigInteger.ONE);
                    Date notBefore = Date.from(
                        LocalDateTime.now(clock)
                            .minusDays(1)
                            .atZone(ZoneId.systemDefault())
                            .toInstant()
                    );
                    Date notAfter = Date.from(
                        LocalDateTime.now(clock)
                            .plusDays(CERTIFICATE_VALID_DAYS)
                            .atZone(ZoneId.systemDefault())
                            .toInstant()
                    );
                    V3TBSCertificateGenerator generator = new V3TBSCertificateGenerator();
                    generator.setSerialNumber(new ASN1Integer(serial));
                    generator.setSignature(algorithm);
                    generator.setIssuer(name);
                    generator.setSubject(name);
                    generator.setStartDate(new Time(notBefore));
                    generator.setEndDate(new Time(notAfter));
                    generator.setSubjectPublicKeyInfo(
                        SubjectPublicKeyInfo.getInstance(
                            keyPair.getPublic().getEncoded()
                        )
                    );
                    TBSCertificate tbsCertificate = generator.generateTBSCertificate();
                    Signature certificateSigner = Signature.getInstance(
                        SIGNATURE_ALGORITHM,
                        PROVIDER
                    );
                    certificateSigner.initSign(keyPair.getPrivate());
                    certificateSigner.update(tbsCertificate.getEncoded("DER"));
                    Certificate bcCertificate = Certificate.getInstance(
                        new DERSequence(new ASN1Encodable[] {
                            tbsCertificate,
                            algorithm,
                            new DERBitString(certificateSigner.sign())
                        })
                    );
                    byte[] certificateDer = bcCertificate.getEncoded("DER");
                    Files.write(privatePath(alias), keyPair.getPrivate().getEncoded());
                    Files.write(certPath(alias), certificateDer);
                    X509Certificate certificate = (X509Certificate) CertificateFactory
                        .getInstance("X.509", PROVIDER)
                        .generateCertificate(new ByteArrayInputStream(certificateDer));
                    StoredCertificate stored = new StoredCertificate(
                        certificate,
                        keyPair.getPrivate()
                    );
                    cache.put(alias, stored);
                    return stored;
                } catch (Exception exception) {
                    throw new IllegalStateException("生成数字证书失败：" + alias, exception);
                }
            }
        }

        /**
         * 从文件加载证书和私钥。
         *
         * <p>实现要点：私钥按 PKCS#8、证书按 X.509 DER 读取；公钥取自证书，
         * 保证签名和验签使用同一对密钥；读取失败抛出运行时异常由上层决定是否重建。
         *
         * @param alias 证书别名，由服务内部生成。
         *
         * @return 已加载的证书和私钥。
         */
        private StoredCertificate load(String alias) {
            try {
                KeyFactory keyFactory = KeyFactory.getInstance("EC", PROVIDER);
                PrivateKey privateKey = keyFactory.generatePrivate(
                    new PKCS8EncodedKeySpec(Files.readAllBytes(privatePath(alias)))
                );
                X509Certificate certificate = (X509Certificate) CertificateFactory
                    .getInstance("X.509", PROVIDER)
                    .generateCertificate(new ByteArrayInputStream(
                        Files.readAllBytes(certPath(alias))
                    ));
                return new StoredCertificate(certificate, privateKey);
            } catch (Exception exception) {
                throw new IllegalStateException("加载数字证书失败：" + alias, exception);
            }
        }

        /**
         * 用指定证书和私钥生成 PKCS#7 SignedData。
         *
         * <p>实现要点：SignedData 内嵌签名者证书，摘要算法为 SM3，签名算法为 SM2withSM3；
         * 签名覆盖 MainBody 原始字节，不附加认证属性，便于交换端直接验证内容。
         *
         * @param stored 签名证书和私钥。
         * @param mainBodyXml 待签名的 `<MainBody>` 原始文本。
         *
         * @return Base64 编码的 PKCS#7 签名。
         */
        private String sign(StoredCertificate stored, String mainBodyXml) {
            try {
                byte[] content = mainBodyXml.getBytes(StandardCharsets.UTF_8);
                Signature signer = Signature.getInstance(
                    SIGNATURE_ALGORITHM,
                    PROVIDER
                );
                signer.initSign(stored.privateKey);
                signer.update(content);
                byte[] signature = signer.sign();

                ASN1EncodableVector digestAlgorithms = new ASN1EncodableVector();
                digestAlgorithms.add(new AlgorithmIdentifier(GMObjectIdentifiers.sm3));
                ContentInfo dataContent = new ContentInfo(
                    PKCSObjectIdentifiers.data,
                    new DEROctetString(content)
                );
                ASN1EncodableVector certificates = new ASN1EncodableVector();
                certificates.add(Certificate.getInstance(stored.certificate.getEncoded()));
                ASN1EncodableVector signerInfos = new ASN1EncodableVector();
                signerInfos.add(new SignerInfo(
                    new ASN1Integer(1),
                    new IssuerAndSerialNumber(
                        new X500Name(
                            stored.certificate.getIssuerX500Principal().getName()
                        ),
                        stored.certificate.getSerialNumber()
                    ),
                    new AlgorithmIdentifier(GMObjectIdentifiers.sm3),
                    null,
                    new AlgorithmIdentifier(GMObjectIdentifiers.sm2sign_with_sm3),
                    new DEROctetString(signature),
                    null
                ));
                SignedData signedData = new SignedData(
                    new ASN1Integer(1),
                    new DERSet(digestAlgorithms),
                    dataContent,
                    new DERSet(certificates),
                    null,
                    new DERSet(signerInfos)
                );
                String base64 = Base64.getEncoder().encodeToString(
                    new ContentInfo(
                        PKCSObjectIdentifiers.signedData,
                        signedData
                    ).getEncoded("DER")
                );
                if (base64.length() > MAX_SIGNATURE_LENGTH) {
                    throw new IllegalStateException(
                        "数字证书签名超过 CCM013 的 10000 字符上限"
                    );
                }
                return base64;
            } catch (Exception exception) {
                throw new IllegalStateException("生成数字证书签名失败", exception);
            }
        }

        /**
         * 返回别名对应的私钥文件路径。
         *
         * <p>实现要点：路径固定为证书目录下的 `<alias>.pk8`，别名由内部生成。
         *
         * @param alias 证书别名，由服务内部生成。
         *
         * @return 私钥文件路径。
         */
        private Path privatePath(String alias) {
            return certificateDirectory.resolve(alias + ".pk8");
        }

        /**
         * 返回别名对应的证书文件路径。
         *
         * <p>实现要点：路径固定为证书目录下的 `<alias>.der`，别名由内部生成。
         *
         * @param alias 证书别名，由服务内部生成。
         *
         * @return 证书文件路径。
         */
        private Path certPath(String alias) {
            return certificateDirectory.resolve(alias + ".der");
        }
    }

    /**
     * 证书和私钥的内部组合。
     *
     * <p><b>职责契约：</b>安全边界：只在签名过程中传递证书和私钥，不暴露给接口或数据库。
     * <p><b>结构说明：</b>包含 Java X.509 证书和 PKCS#8 私钥两个字段。
     * <p><b>关键不变量：</b>两者必须来自同一密钥对；私钥不得写日志。
     */
    private static final class StoredCertificate {
        private final X509Certificate certificate;
        private final PrivateKey privateKey;

        /**
         * 构造证书和私钥组合。
         *
         * <p>实现要点：只保存引用，不执行复制或解析。
         *
         * @param certificate Java X.509 证书。
         * @param privateKey 与证书匹配的 SM2 私钥。
         */
        private StoredCertificate(
            X509Certificate certificate,
            PrivateKey privateKey
        ) {
            this.certificate = certificate;
            this.privateKey = privateKey;
        }
    }
}
