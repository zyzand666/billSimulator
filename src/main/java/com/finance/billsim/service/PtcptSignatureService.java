package com.finance.billsim.service;

import com.finance.billsim.domain.ChannelCertificateRecord;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import javax.annotation.PostConstruct;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECPublicKeySpec;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.util.encoders.Hex;
import org.springframework.stereotype.Service;

/**
 * PKM.001/PKM.003 渠道参与者裸签验签。
 *
 * <p><b>职责契约：</b>安全边界：本类只按渠道当前 CCM013 生效证书的公钥验证 `PtcptSgntr`
 * 对 `<MainBody>` 的 SM2/SM3 裸签，返回可读失败原因；不做 PKCS#7、证书链、CRL/OCSP 或私钥操作。
 * <p><b>结构说明：</b>核心协作者为渠道证书注册表和统一时钟；入口为 {@code verify}。
 * 公钥使用 CCM013 注册表中的 `04||X||Y` 未压缩点 HEX，签名值为 Base64。
 * <p><b>关键不变量：</b>验签失败不得返回成功；没有生效证书时返回 `CERTIFICATE_NOT_BOUND`；
 * 签名覆盖的是报文 `<MainBody>` 原始 UTF-8 文本，不能只验证解析后的字段。
 */
@Service
public class PtcptSignatureService {
    private static final String PROVIDER = "BC";
    private static final String CURVE = "sm2p256v1";
    private static final String ALGORITHM = "SM3withSM2";

    private final ChannelCertificateService channelCertificateService;
    private final Clock clock;

    /**
     * 构造裸签验签服务并保存证书注册表和时钟。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取证书或数据库。
     *
     * @param channelCertificateService 渠道证书注册表服务。
     * @param clock 统一业务时钟，用于证书有效期判断。
     */
    public PtcptSignatureService(
        ChannelCertificateService channelCertificateService,
        Clock clock
    ) {
        this.channelCertificateService = channelCertificateService;
        this.clock = clock;
    }

    /**
     * 确保 BouncyCastle Provider 已注册。
     *
     * <p>实现要点：其他安全组件可能先注册，重复调用保持幂等。
     */
    @PostConstruct
    public synchronized void initialize() {
        if (Security.getProvider(PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    /**
     * 验证渠道 `PtcptSgntr` 裸签。
     *
     * <p>实现要点：先查渠道当前生效证书并校验有效期，再用证书公钥验证
     * `SM3withSM2` 签名；签名覆盖 `<MainBody>` 原始 UTF-8 文本。
     *
     * <p>失败语义：证书缺失、证书过期、签名缺失或验签失败都返回 `valid=false` 和可读原因，
     * 不抛出底层异常。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param mainBodyXml `<MainBody>...</MainBody>` 原始文本。
     * @param signatureBase64 Base64 编码的 SM2 裸签。
     *
     * @return 返回验签结果。
     */
    public PtcptSignatureVerification verify(
        String channelCode,
        String mainBodyXml,
        String signatureBase64
    ) {
        ChannelCertificateRecord certificate =
            channelCertificateService.findActive(channelCode);
        if (certificate == null) {
            return new PtcptSignatureVerification(
                false,
                "CERTIFICATE_NOT_BOUND",
                null
            );
        }
        if (mainBodyXml == null || mainBodyXml.isEmpty()) {
            return new PtcptSignatureVerification(
                false,
                "MAIN_BODY_MISSING",
                certificate.getCertificateFingerprint()
            );
        }
        if (signatureBase64 == null || signatureBase64.trim().isEmpty()) {
            return new PtcptSignatureVerification(
                false,
                "SIGNATURE_MISSING",
                certificate.getCertificateFingerprint()
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (certificate.getValidFrom() != null
            && now.isBefore(certificate.getValidFrom())) {
            return new PtcptSignatureVerification(
                false,
                "CERTIFICATE_NOT_YET_VALID",
                certificate.getCertificateFingerprint()
            );
        }
        if (certificate.getValidTo() != null
            && now.isAfter(certificate.getValidTo())) {
            return new PtcptSignatureVerification(
                false,
                "CERTIFICATE_EXPIRED",
                certificate.getCertificateFingerprint()
            );
        }
        try {
            Signature verifier = Signature.getInstance(ALGORITHM, PROVIDER);
            verifier.initVerify(publicKey(certificate.getPublicKey()));
            verifier.update(mainBodyXml.getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(Base64.getMimeDecoder().decode(signatureBase64.trim()))) {
                return new PtcptSignatureVerification(
                    false,
                    "SIGNATURE_INVALID",
                    certificate.getCertificateFingerprint()
                );
            }
            return new PtcptSignatureVerification(
                true,
                null,
                certificate.getCertificateFingerprint()
            );
        } catch (RuntimeException exception) {
            return new PtcptSignatureVerification(
                false,
                "SIGNATURE_INVALID",
                certificate.getCertificateFingerprint()
            );
        } catch (Exception exception) {
            return new PtcptSignatureVerification(
                false,
                "SIGNATURE_INVALID",
                certificate.getCertificateFingerprint()
            );
        }
    }

    /**
     * 把 `04||X||Y` 十六进制公钥转换为 SM2 公钥。
     *
     * <p>实现要点：使用 SM2 曲线解码未压缩点，再通过 BouncyCastle KeyFactory 生成公钥；
     * 格式错误时抛出异常，由验签方法统一转换为失败结果。
     *
     * @param publicKeyHex 未压缩点 HEX。
     *
     * @return 返回 SM2 公钥。
     *
     * @throws Exception 公钥格式非法或曲线不支持时抛出。
     */
    private PublicKey publicKey(String publicKeyHex) throws Exception {
        ECPoint q = ECNamedCurveTable.getParameterSpec(CURVE)
            .getCurve()
            .decodePoint(Hex.decode(publicKeyHex));
        ECPublicKeySpec spec = new ECPublicKeySpec(
            q,
            ECNamedCurveTable.getParameterSpec(CURVE)
        );
        return KeyFactory.getInstance("EC", PROVIDER).generatePublic(spec);
    }
}
