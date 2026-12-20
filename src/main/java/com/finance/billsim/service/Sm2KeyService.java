package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.PostConstruct;
import org.bouncycastle.asn1.ASN1BitString;
import org.bouncycastle.asn1.ASN1Primitive;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECParameterSpec;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.util.encoders.Hex;
import org.springframework.stereotype.Service;

/**
 * 使用国密 SM2 管理并持久化系统加密密钥对，并复用票交所证书私钥生成下行 `CdesSgntr`。
 *
 * <p><b>职责契约：</b>安全边界：负责系统加密 SM2 密钥对生成、公钥标准 DER HEX 输出与入站
 * 公钥校验，以及委托 {@link Ccm013CertificateService} 使用与 `CCM.013.002` 同源的票交所证书
 * 私钥完成 `<MainBody>` 裸签；不做 SM4 对称加密或数字信封。
 * <p><b>结构说明：</b>加密密钥持久化于 `system-encryption.pk8`/`.x509`，签名私钥统一复用
 * `certificates/exchange.pk8`/`.der`，确保渠道导入 `CCM.013` 票交所证书后可直接验签。
 * <p><b>关键不变量：</b>系统加密公钥默认输出标准 X.509 DER HEX；入站公钥校验严格遵循
 * 《安全控制分册》V1.4 口径，仅接受标准 X.509 SPKI DER HEX 或 ASN.1 BIT STRING DER HEX，
 * 拒绝未压缩裸点坐标 HEX。
 */
@Service
public class Sm2KeyService {
    private static final String CURVE = "sm2p256v1";
    private static final String PROVIDER = "BC";
    private static final String ENCRYPTION_ALIAS = "system-encryption";
    private static final String PREVIOUS_ENCRYPTION_ALIAS = "system-encryption-previous";
    private static final Pattern MAIN_BODY = Pattern.compile(
        "(?s)<MainBody(?:\\s[^>]*)?>.*?</MainBody>"
    );
    private static final Pattern CDES_SIGNATURE = Pattern.compile(
        "(?s)<CdesSgntr>.*?</CdesSgntr>"
    );

    private final Path keyDirectory;
    private volatile KeyPair encryptionKey;
    private volatile KeyPair previousEncryptionKey;
    private volatile KeyPair signingKey;

    /**
     * 构造 SM2 密钥服务并确定密钥目录。
     *
     * <p>实现要点：只解析目录配置，密钥在 `@PostConstruct` 阶段加载或生成。
     *
     * @param properties 仿真配置。
     */
    public Sm2KeyService(SimulatorProperties properties) {
        this.keyDirectory = Paths.get(
            properties.getSecurity().getKeyStoreDirectory()
        ).toAbsolutePath().normalize();
    }

    /**
     * 初始化国密 Provider 并加载或生成系统加密密钥对。
     *
     * <p>实现要点：缺少密钥文件时生成真实 SM2 密钥对并写入 PKCS#8/X.509 文件；
     * 已存在时直接加载，避免每次启动更换公钥。
     */
    @PostConstruct
    public synchronized void initialize() {
        if (Security.getProvider(PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        this.encryptionKey = loadOrCreate(ENCRYPTION_ALIAS);
        this.previousEncryptionKey = loadIfExists(PREVIOUS_ENCRYPTION_ALIAS);
        this.signingKey = loadOrCreate("system-signing");
    }

    /**
     * 返回系统加密公钥的标准 X.509 DER HEX（符合安全控制分册 V1.4 `CPEPk`/`PukCpeEnc` 要求）。
     *
     * @return 系统加密公钥标准 DER HEX。
     */
    public String systemEncryptionPublicKey() {
        return publicKeyDerHex(encryptionKey);
    }

    /**
     * 返回已归档的上一代系统加密公钥标准 X.509 DER HEX（新旧密钥共存期参考）。
     *
     * <p>实现要点：尚未执行过密钥轮换时返回 null；轮换后返回归档的旧系统加密公钥。
     *
     * @return 已归档的旧系统加密公钥 DER HEX；未轮换过时返回 null。
     */
    public String previousSystemEncryptionPublicKey() {
        KeyPair previous = this.previousEncryptionKey;
        return previous == null ? null : publicKeyDerHex(previous);
    }

    /**
     * 返回已归档旧系统加密私钥文件的最后修改时间。
     *
     * @return ISO 时间文本；未轮换过或无法读取时返回 null。
     */
    public String previousEncryptionKeyArchivedAt() {
        Path previousPrivate = keyDirectory.resolve(PREVIOUS_ENCRYPTION_ALIAS + ".pk8");
        if (!Files.exists(previousPrivate)) {
            return null;
        }
        try {
            return Files.getLastModifiedTime(previousPrivate).toInstant().toString();
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * 轮换票据业务系统加密密钥对：将当前密钥对归档为共存旧密钥，并生成持久化全新 SM2 加密密钥对。
     *
     * <p>实现要点：按安全控制分册 §4.3 密钥更新流程，通过预备与提交两阶段完成旧密钥归档至
     * `system-encryption-previous.pk8/.x509` 及新 `sm2p256v1` 密钥对覆盖
     * `system-encryption.pk8/.x509`，并原子切换内存引用；整过程加同步锁避免并发交错。
     *
     * @return 包含旧公钥、新公钥与时间戳的轮换结果。
     */
    public synchronized SystemEncryptionKeyRotation rotateEncryptionKey() {
        PreparedEncryptionKeyRotation prepared = prepareEncryptionKeyRotation();
        return commitEncryptionKeyRotation(prepared);
    }

    /**
     * 预备一次系统 SM2 加密密钥轮换：仅在内存中生成新密钥对并记录当前/历史快照，不改写磁盘或生效引用。
     *
     * <p>实现要点：供 {@link Pkm004KeyUpdateService} 在数据库落库前获取新公钥组装并校验报文；
     * 若后续 XSD 校验、报文入库或台账更新失败，磁盘与内存中的当前生效密钥不会受到任何污染。
     *
     * @return 包含新旧密钥对与回滚快照的预备轮换句柄。
     */
    public synchronized PreparedEncryptionKeyRotation prepareEncryptionKeyRotation() {
        if (Security.getProvider(PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        KeyPair oldPair = this.encryptionKey;
        if (oldPair == null) {
            oldPair = loadOrCreate(ENCRYPTION_ALIAS);
            this.encryptionKey = oldPair;
        }
        KeyPair newPair = generateEphemeralKeyPair();
        return new PreparedEncryptionKeyRotation(
            this.previousEncryptionKey,
            oldPair,
            newPair,
            publicKeyDerHex(oldPair),
            publicKeyDerHex(newPair)
        );
    }

    /**
     * 提交已预备的系统 SM2 加密密钥轮换：持久化归档旧密钥、写入新密钥并切换内存生效引用。
     *
     * <p>实现要点：提交前校验当前内存生效密钥未被其他并发轮换替换；磁盘写入任一步失败时
     * 自动恢复磁盘快照并保持内存引用不变，避免半写入污染。
     *
     * @param prepared 由 {@link #prepareEncryptionKeyRotation()} 生成的预备轮换句柄。
     *
     * @return 包含旧公钥、新公钥与文件时间戳的轮换结果。
     */
    public synchronized SystemEncryptionKeyRotation commitEncryptionKeyRotation(
        PreparedEncryptionKeyRotation prepared
    ) {
        if (prepared == null) {
            throw new IllegalArgumentException("预备轮换句柄不能为空");
        }
        if (this.encryptionKey != prepared.oldPair) {
            throw new IllegalStateException("系统加密密钥已被并发修改，拒绝覆盖提交");
        }
        try {
            Files.createDirectories(keyDirectory);
            writeKeyPair(PREVIOUS_ENCRYPTION_ALIAS, prepared.oldPair);
            writeKeyPair(ENCRYPTION_ALIAS, prepared.newPair);
            this.previousEncryptionKey = prepared.oldPair;
            this.encryptionKey = prepared.newPair;
            prepared.markCommitted();
            return new SystemEncryptionKeyRotation(
                prepared.oldPublicKey,
                prepared.newPublicKey,
                keyFileModifiedAt("encryption"),
                previousEncryptionKeyArchivedAt()
            );
        } catch (Exception exception) {
            restoreKeyFilesQuietly(prepared.oldPair, prepared.previousBeforeRotation);
            throw new IllegalStateException("轮换系统 SM2 加密密钥失败", exception);
        }
    }

    /**
     * 在数据库事务提交异常时回滚已提交的磁盘与内存系统加密密钥轮换。
     *
     * <p>实现要点：仅当预备句柄已提交时恢复原 `system-encryption` 与 `system-encryption-previous`
     * 文件及内存引用；原无历史归档密钥时删除新生成的归档文件。
     *
     * @param prepared 待回滚的预备轮换句柄；未提交或为 null 时直接忽略。
     */
    public synchronized void rollbackEncryptionKeyRotation(
        PreparedEncryptionKeyRotation prepared
    ) {
        if (prepared == null || !prepared.isCommitted()) {
            return;
        }
        restoreKeyFilesQuietly(prepared.oldPair, prepared.previousBeforeRotation);
        this.encryptionKey = prepared.oldPair;
        this.previousEncryptionKey = prepared.previousBeforeRotation;
        prepared.markRolledBack();
    }

    /**
     * 尽力将磁盘中的当前与历史系统加密密钥文件还原到轮换前快照。
     *
     * @param currentPair 轮换前生效的加密密钥对。
     * @param previousPair 轮换前已归档的旧加密密钥对；原不存在时为 null。
     */
    private void restoreKeyFilesQuietly(KeyPair currentPair, KeyPair previousPair) {
        try {
            if (currentPair != null) {
                writeKeyPair(ENCRYPTION_ALIAS, currentPair);
            }
            if (previousPair != null) {
                writeKeyPair(PREVIOUS_ENCRYPTION_ALIAS, previousPair);
            } else {
                Files.deleteIfExists(keyDirectory.resolve(PREVIOUS_ENCRYPTION_ALIAS + ".pk8"));
                Files.deleteIfExists(keyDirectory.resolve(PREVIOUS_ENCRYPTION_ALIAS + ".x509"));
            }
        } catch (Exception ignored) {
            // 保持主异常不被磁盘清理失败掩盖。
        }
    }

    /**
     * 预备阶段的系统 SM2 加密密钥轮换句柄，用于解耦密钥生成与磁盘/内存提交。
     *
     * <p><b>职责契约：</b>内部协调载体：持有轮换前后的内存密钥对及对应标准 DER HEX 公钥，
     * 供事务提交与失败回滚使用；不对外暴露私钥方法。
     */
    public static final class PreparedEncryptionKeyRotation {
        private final KeyPair previousBeforeRotation;
        private final KeyPair oldPair;
        private final KeyPair newPair;
        private final String oldPublicKey;
        private final String newPublicKey;
        private boolean committed;

        private PreparedEncryptionKeyRotation(
            KeyPair previousBeforeRotation,
            KeyPair oldPair,
            KeyPair newPair,
            String oldPublicKey,
            String newPublicKey
        ) {
            this.previousBeforeRotation = previousBeforeRotation;
            this.oldPair = oldPair;
            this.newPair = newPair;
            this.oldPublicKey = oldPublicKey;
            this.newPublicKey = newPublicKey;
        }

        /** @return 轮换前生效（将被归档）的系统加密公钥 DER HEX。 */
        public String getOldPublicKey() {
            return oldPublicKey;
        }

        /** @return 本次预备生成的新系统加密公钥 DER HEX。 */
        public String getNewPublicKey() {
            return newPublicKey;
        }

        /** @return 是否已完成磁盘与内存提交。 */
        public boolean isCommitted() {
            return committed;
        }

        private void markCommitted() {
            this.committed = true;
        }

        private void markRolledBack() {
            this.committed = false;
        }
    }

    /**
     * 返回本地备用签名公钥的标准 DER HEX；对外签名统一由 {@link Ccm013CertificateService} 的
     * 票交所证书密钥提供。
     *
     * @return 备用签名公钥标准 DER HEX。
     */
    public String systemSigningPublicKey() {
        return publicKeyDerHex(signingKey);
    }

    /**
     * 返回指定用途私钥的 PKCS#8 Base64。
     *
     * <p>实现要点：仅用于本地仿真页面的开发/测试查看。
     *
     * @param purpose `encryption` 或 `signing`。
     *
     * @return PKCS#8 私钥 Base64。
     */
    public String privateKeyBase64(String purpose) {
        String alias = "signing".equalsIgnoreCase(purpose)
            ? "system-signing"
            : ENCRYPTION_ALIAS;
        try {
            return Base64.getEncoder().encodeToString(
                Files.readAllBytes(keyDirectory.resolve(alias + ".pk8"))
            );
        } catch (Exception exception) {
            throw new IllegalStateException("读取 SM2 私钥失败：" + alias, exception);
        }
    }

    /**
     * 返回密钥目录的绝对路径，供页面展示和排查。
     *
     * @return 密钥目录路径。
     */
    public String keyDirectoryPath() {
        return keyDirectory.toString();
    }

    /**
     * 返回指定私钥文件的最后修改时间。
     *
     * @param purpose `encryption` 或 `signing`。
     *
     * @return ISO 时间文本；无法读取时返回 null。
     */
    public String keyFileModifiedAt(String purpose) {
        String alias = "signing".equalsIgnoreCase(purpose)
            ? "system-signing"
            : ENCRYPTION_ALIAS;
        try {
            return Files.getLastModifiedTime(
                keyDirectory.resolve(alias + ".pk8")
            ).toInstant().toString();
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * 使用本地备用签名密钥对 `<MainBody>` 做 SM2/SM3 裸签并写入 `CdesSgntr`。
     *
     * <p>实现要点：生产联调链路应调用 {@link Ccm013CertificateService#signCdes(String)} 以复用
     * `CCM.013` 票交所证书私钥；本方法仅保留给不依赖证书服务的底层单测。
     *
     * @param xml 已生成的完整 XML。
     *
     * @return 带真实 SM2 签名的 XML；找不到 MainBody 或 CdesSgntr 时返回原 XML。
     */
    public String signCdes(String xml) {
        Matcher bodyMatcher = MAIN_BODY.matcher(xml);
        if (!bodyMatcher.find()) {
            return xml;
        }
        Matcher signatureMatcher = CDES_SIGNATURE.matcher(xml);
        if (!signatureMatcher.find()) {
            return xml;
        }
        try {
            Signature signer = Signature.getInstance("SM3withSM2", PROVIDER);
            signer.initSign(signingKey.getPrivate(), new SecureRandom());
            signer.update(bodyMatcher.group().getBytes(StandardCharsets.UTF_8));
            String signature = Base64.getEncoder().encodeToString(signer.sign());
            return signatureMatcher.replaceFirst(
                Matcher.quoteReplacement("<CdesSgntr>" + signature + "</CdesSgntr>")
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SM2 签名失败", exception);
        }
    }

    /**
     * 判断文本是否为合法的 SM2 加密公钥。
     *
     * <p>实现要点：严格遵循《安全控制分册》V1.4 口径，仅接受标准 X.509 SPKI DER HEX
     * 或 ASN.1 BIT STRING DER HEX，并校验公钥点位于 `sm2p256v1` 曲线上；拒绝裸点坐标 HEX。
     *
     * @param publicKeyHex 公钥 HEX。
     *
     * @return 合法返回 true。
     */
    public boolean isValidEncryptionPublicKey(String publicKeyHex) {
        if (publicKeyHex == null) {
            return false;
        }
        String trimmed = publicKeyHex.trim();
        if (trimmed.isEmpty() || (trimmed.length() & 1) != 0 || trimmed.length() > 512) {
            return false;
        }
        byte[] encoded;
        try {
            encoded = Hex.decode(trimmed);
        } catch (RuntimeException exception) {
            return false;
        }
        if (isValidX509Der(encoded)) {
            return true;
        }
        return isValidAsn1BitStringDer(encoded);
    }

    /**
     * 生成一对临时 SM2 密钥，供联调样例构造渠道公钥。
     *
     * <p>实现要点：使用 SM2 曲线和安全随机数生成，不写入系统密钥目录。
     *
     * @return 临时 SM2 密钥对。
     */
    public KeyPair generateEphemeralKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", PROVIDER);
            generator.initialize(new ECGenParameterSpec(CURVE), new SecureRandom());
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("SM2 密钥生成失败", exception);
        }
    }

    /**
     * 返回密钥对的标准 X.509 DER 公钥 HEX。
     *
     * @param keyPair SM2 密钥对。
     *
     * @return X.509 SubjectPublicKeyInfo DER 大写 HEX。
     */
    public String publicKeyDerHex(KeyPair keyPair) {
        return Hex.toHexString(keyPair.getPublic().getEncoded()).toUpperCase();
    }

    /**
     * 返回密钥对的未压缩裸点公钥 HEX（用于历史兼容和调试对照）。
     *
     * @param keyPair SM2 密钥对。
     *
     * @return `04||X||Y` 大写 HEX。
     */
    public String publicKeyHex(KeyPair keyPair) {
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        return Hex.toHexString(publicKey.getQ().getEncoded(false)).toUpperCase();
    }

    private boolean isValidRawPoint(byte[] encoded) {
        if (encoded.length != 65 || encoded[0] != 0x04) {
            return false;
        }
        try {
            ECPoint point = ECNamedCurveTable.getParameterSpec(CURVE)
                .getCurve()
                .decodePoint(encoded);
            return point.isValid() && !point.isInfinity();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private boolean isValidX509Der(byte[] encoded) {
        try {
            PublicKey key = KeyFactory.getInstance("EC", PROVIDER)
                .generatePublic(new X509EncodedKeySpec(encoded));
            if (!(key instanceof ECPublicKey)) {
                return false;
            }
            ECPublicKey ecKey = (ECPublicKey) key;
            ECParameterSpec expected = ECNamedCurveTable.getParameterSpec(CURVE);
            return ecKey.getParameters() != null
                && expected.getCurve().equals(ecKey.getParameters().getCurve())
                && ecKey.getQ() != null
                && ecKey.getQ().isValid()
                && !ecKey.getQ().isInfinity();
        } catch (Exception exception) {
            return false;
        }
    }

    private boolean isValidAsn1BitStringDer(byte[] encoded) {
        try {
            ASN1Primitive primitive = ASN1Primitive.fromByteArray(encoded);
            if (!(primitive instanceof ASN1BitString)) {
                return false;
            }
            return isValidRawPoint(((ASN1BitString) primitive).getOctets());
        } catch (Exception exception) {
            return false;
        }
    }

    /**
     * 从目录加载密钥对；私钥或公钥缺失时重新生成并保存。
     *
     * <p>实现要点：私钥使用 PKCS#8，公钥使用 X.509；写入前创建目录，文件只用于本机仿真。
     *
     * @param alias 密钥别名。
     *
     * @return 已加载或新生成的密钥对。
     */
    private KeyPair loadOrCreate(String alias) {
        Path privatePath = keyDirectory.resolve(alias + ".pk8");
        Path publicPath = keyDirectory.resolve(alias + ".x509");
        try {
            Files.createDirectories(keyDirectory);
            if (Files.exists(privatePath) && Files.exists(publicPath)) {
                KeyFactory factory = KeyFactory.getInstance("EC", PROVIDER);
                PrivateKey privateKey = factory.generatePrivate(
                    new PKCS8EncodedKeySpec(Files.readAllBytes(privatePath))
                );
                PublicKey publicKey = factory.generatePublic(
                    new X509EncodedKeySpec(Files.readAllBytes(publicPath))
                );
                return new KeyPair(publicKey, privateKey);
            }
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", PROVIDER);
            generator.initialize(new ECGenParameterSpec(CURVE), new SecureRandom());
            KeyPair pair = generator.generateKeyPair();
            writeKeyPair(alias, pair);
            return pair;
        } catch (Exception exception) {
            throw new IllegalStateException("SM2 密钥加载失败：" + alias, exception);
        }
    }

    /**
     * 按别名加载已存在的密钥对；文件缺失或解析异常时返回 null。
     *
     * <p>实现要点：供启动阶段加载归档的共存旧系统加密密钥对使用，不自动创建新文件。
     *
     * @param alias 密钥别名。
     *
     * @return 已存在的密钥对；不存在或损坏时返回 null。
     */
    private KeyPair loadIfExists(String alias) {
        Path privatePath = keyDirectory.resolve(alias + ".pk8");
        Path publicPath = keyDirectory.resolve(alias + ".x509");
        if (!Files.exists(privatePath) || !Files.exists(publicPath)) {
            return null;
        }
        try {
            KeyFactory factory = KeyFactory.getInstance("EC", PROVIDER);
            PrivateKey privateKey = factory.generatePrivate(
                new PKCS8EncodedKeySpec(Files.readAllBytes(privatePath))
            );
            PublicKey publicKey = factory.generatePublic(
                new X509EncodedKeySpec(Files.readAllBytes(publicPath))
            );
            return new KeyPair(publicKey, privateKey);
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * 将 SM2 密钥对分别以 PKCS#8 与 X.509 格式写入密钥目录。
     *
     * @param alias 密钥别名。
     * @param pair 待持久化的密钥对。
     *
     * @throws java.io.IOException 文件写入失败时抛出。
     */
    private void writeKeyPair(String alias, KeyPair pair) throws java.io.IOException {
        Files.write(keyDirectory.resolve(alias + ".pk8"), pair.getPrivate().getEncoded());
        Files.write(keyDirectory.resolve(alias + ".x509"), pair.getPublic().getEncoded());
    }
}
