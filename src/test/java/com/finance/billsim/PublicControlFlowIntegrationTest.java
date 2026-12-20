package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ChannelOperatingStatusRecord;
import com.finance.billsim.domain.ChannelSessionEventRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ChannelOperatingStatusMapper;
import com.finance.billsim.persistence.mapper.ChannelSessionMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.ChannelSessionActionResult;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.ChannelSessionEventPage;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.PublicControlCommonDataCatalog;
import com.finance.billsim.service.PublicControlCommonDataClass;
import com.finance.billsim.service.PublicControlCommonDataItem;
import com.finance.billsim.service.PublicControlMessagePage;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlSendResult;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlBusinessDayRequest;
import com.finance.billsim.web.PublicControlCommonDataRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlMessageRequest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.runtime-config-path=target/test-runtime-public-control.properties",
    "simulator.security.key-store-directory=target/test-keys-public-control",
    "spring.datasource.url=jdbc:h2:mem:billsim-public-control;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class PublicControlFlowIntegrationTest {
    @Autowired
    private PublicControlMessageService messageService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private ChannelSessionMapper sessionMapper;

    @Autowired
    private ChannelOperatingStatusMapper operatingStatusMapper;

    @Autowired
    private ChannelSessionAdminService channelSessionAdminService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private PublicControlCommonDataCatalog commonDataCatalog;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Autowired
    private Ccm013CertificateService certificateService;

    /**
     * V39 会为默认渠道预置 LOGGED_IN 会话；CCM007 用例需要验证登录后强制退出，
     * 每个用例前清空会话和事件，避免默认会话改变事件序列。
     */
    @BeforeEach
    void resetDefaultSessions() {
        jdbcTemplate.update("DELETE FROM sim_channel_session_event");
        jdbcTemplate.update("DELETE FROM sim_channel_session");
    }

    @Test
    void commonDataCatalogComesFromAppendixTwoAndSupportsCcm002Types() {
        List<PublicControlCommonDataClass> classes = commonDataCatalog.classes();
        assertThat(classes).extracting(PublicControlCommonDataClass::getDataClass)
            .contains("CDS00001", "CDS00018", "CDS00019");

        PublicControlCommonDataClass tradeParameters = classes.stream()
            .filter(entry -> "CDS00001".equals(entry.getDataClass()))
            .findFirst()
            .orElse(null);
        assertThat(tradeParameters).isNotNull();
        assertThat(tradeParameters.getItems()).hasSize(16);
        PublicControlCommonDataItem maxRate = tradeParameters.getItems().stream()
            .filter(item -> "CD000001".equals(item.getDataCode()))
            .findFirst()
            .orElse(null);
        assertThat(maxRate).isNotNull();
        assertThat(maxRate.getDataType()).isEqualTo("CT03");
        assertThat(maxRate.getSampleValue()).isEqualTo("99.9999");
        assertThat(classes)
            .flatExtracting(PublicControlCommonDataClass::getItems)
            .allSatisfy(item -> {
                assertThat(item.getDataType())
                    .isIn("CT00", "CT01", "CT02", "CT03", "CT04");
                assertThat(item.getSampleValue()).isNotBlank();
            });
        PublicControlCommonDataClass corpCategory = classes.stream()
            .filter(entry -> "CDS00021".equals(entry.getDataClass()))
            .findFirst()
            .orElse(null);
        assertThat(corpCategory).isNotNull();
        assertThat(corpCategory.getItems())
            .isNotEmpty()
            .allSatisfy(item -> assertThat(item.getDataType()).isEqualTo("CT01"));

        PublicControlSendResult corpSend = messageService.send(
            ccm002(
                "100596",
                "CC01",
                "FT00",
                LocalDate.now().toString(),
                "CDS00021",
                "1100",
                "CT01",
                "有限责任公司"
            )
        );
        assertThat(corpSend.getStatus()).isEqualTo("COMPLETED");

        // 附录2「不下发」类别标记 distributed=false，下发类别标记 distributed=true，且补齐 CDS00002 晚间 14 项
        assertThat(classes)
            .filteredOn(entry -> "CDS00018".equals(entry.getDataClass())
                || "CDS00019".equals(entry.getDataClass())
                || "CDS00021".equals(entry.getDataClass()))
            .hasSize(3)
            .allSatisfy(entry -> assertThat(entry.isDistributed()).isFalse());
        PublicControlCommonDataClass runtimeParams = classes.stream()
            .filter(entry -> "CDS00002".equals(entry.getDataClass()))
            .findFirst()
            .orElse(null);
        assertThat(runtimeParams).isNotNull();
        assertThat(runtimeParams.isDistributed()).isTrue();
        assertThat(runtimeParams.getItems()).hasSize(105);
        assertThat(runtimeParams.getItems())
            .extracting(PublicControlCommonDataItem::getDataCode)
            .contains("CD000097", "CD000105", "CD000110");
        assertThat(runtimeParams.getItems())
            .filteredOn(item -> "CD000097".equals(item.getDataCode()))
            .allSatisfy(item -> {
                assertThat(item.getDataType()).isEqualTo("CT04");
                assertThat(item.isSupplyChainApplicable()).isTrue();
            });
    }

    @Test
    void rejectsSupplyChainChannelForCcm007AndCcm014AndSupportsExchangeCertRotation() {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('880055', 'MT05', '测试供应链平台', 'ACTIVE', 1, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        try {
            assertThatThrownBy(() -> messageService.send(ccm007("880055", "强制退出测试")))
                .isInstanceOf(BusinessValidationException.class)
                .extracting(ex -> ((BusinessValidationException) ex).getCode())
                .isEqualTo("CHANNEL_TYPE_NOT_APPLICABLE");

            assertThatThrownBy(() -> messageService.send(ccm014("FA00", "880055")))
                .isInstanceOf(BusinessValidationException.class)
                .extracting(ex -> ((BusinessValidationException) ex).getCode())
                .isEqualTo("CHANNEL_TYPE_NOT_APPLICABLE");

            // targets 返回多机构列表 participants
            assertThat(messageService.targets())
                .filteredOn(target -> "100596".equals(target.getChannelCode()))
                .allSatisfy(target -> assertThat(target.getParticipants()).isNotEmpty());
        } finally {
            jdbcTemplate.update("DELETE FROM sim_business_channel WHERE channel_code = '880055'");
        }

        // CCM.013 下行支持 CC00 先轮换票交所证书再签发，拒绝 CC02 轮换
        String beforeFingerprint = certificateService.exchangeCertificate().getFingerprint();
        PublicControlMessageRequest rotateReq = new PublicControlMessageRequest();
        rotateReq.setMessageCode("CCM.013.002");
        rotateReq.setDeliveryScope("SINGLE");
        rotateReq.setTargetChannelCode("100596");
        rotateReq.setCertificateChangeType("CC00");
        rotateReq.setRotateExchangeCertificate(Boolean.TRUE);
        PublicControlSendResult rotated = messageService.send(rotateReq);
        assertThat(rotated.getStatus()).isEqualTo("COMPLETED");
        String afterFingerprint = certificateService.exchangeCertificate().getFingerprint();
        assertThat(afterFingerprint).isNotEqualTo(beforeFingerprint);
        assertThat(rotated.getResultMessage()).contains(afterFingerprint);

        PublicControlMessageRequest invalidRotate = new PublicControlMessageRequest();
        invalidRotate.setMessageCode("CCM.013.002");
        invalidRotate.setDeliveryScope("SINGLE");
        invalidRotate.setTargetChannelCode("100596");
        invalidRotate.setCertificateChangeType("CC02");
        invalidRotate.setRotateExchangeCertificate(Boolean.TRUE);
        assertThatThrownBy(() -> messageService.send(invalidRotate))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(ex -> ((BusinessValidationException) ex).getCode())
            .isEqualTo("CERTIFICATE_ROTATE_NOT_APPLICABLE");
    }

    @Test
    void ccm001AndCcm002UseRealSm2CdesSignature() {
        PublicControlSendResult ccm001Result = messageService.send(
            ccm001("100596", "2026-11-22", "0")
        );
        String ccm001Xml = messageMapper.findPayload(ccm001Result.getMessageInstanceId())
            .getRawXml();
        assertThat(ccm001Xml).doesNotContain("<CdesSgntr>SIMULATED</CdesSgntr>");
        String ccm001Sig = extractTag(ccm001Xml, "CdesSgntr");
        assertThat(certificateService.verifyNakedAsExchange(
            ccm001Sig,
            certificateService.extractMainBody(ccm001Xml)
        )).isTrue();
        assertThat(messageMapper.findPayload(ccm001Result.getMessageInstanceId())
            .getSignatureResult()).isEqualTo("SIGNED_SM2");

        PublicControlSendResult ccm002Result = messageService.send(
            ccm002(
                "100596",
                "CC01",
                "FT00",
                LocalDate.now().toString(),
                "CDS00001",
                "CD000001",
                "CT03",
                "99.9999"
            )
        );
        String ccm002Xml = messageMapper.findPayload(ccm002Result.getMessageInstanceId())
            .getRawXml();
        assertThat(ccm002Xml).doesNotContain("<CdesSgntr>SIMULATED</CdesSgntr>");
        String ccm002Sig = extractTag(ccm002Xml, "CdesSgntr");
        assertThat(certificateService.verifyNakedAsExchange(
            ccm002Sig,
            certificateService.extractMainBody(ccm002Xml)
        )).isTrue();
        assertThat(messageMapper.findPayload(ccm002Result.getMessageInstanceId())
            .getSignatureResult()).isEqualTo("SIGNED_SM2");
    }

    @Test
    void targetsIncludeParticipantAAndInternalChannels() {
        List<com.finance.billsim.service.PublicControlTarget> targets =
            messageService.targets();

        assertThat(targets).extracting("channelCode")
            .contains("100000", "100596", "200000");
        assertThat(targets)
            .filteredOn(target -> "100000".equals(target.getChannelCode()))
            .allSatisfy(target -> assertThat(target.isInternal()).isFalse());
        assertThat(targets)
            .filteredOn(target -> "100596".equals(target.getChannelCode()))
            .allSatisfy(target -> {
                assertThat(target.isInternal()).isTrue();
                assertThat(target.getSessionStatus()).isEqualTo("LOGGED_OUT");
            });
        jdbcTemplate.update(
            "DELETE FROM sim_channel_operating_status WHERE channel_code = '100596'"
        );
        channelSessionAdminService.login(sessionRequest("100596"));
        assertThat(messageService.targets())
            .filteredOn(target -> "100596".equals(target.getChannelCode()))
            .allSatisfy(target ->
                assertThat(target.getSessionStatus()).isEqualTo("LOGGED_IN")
            );
    }

    @Test
    void internalTargetRecordsMessageWithoutHttpOutbox() {
        PublicControlSendResult result = messageService.send(
            ccm001(
                "100596",
                "2026-11-17",
                "0",
                "2026-11-18",
                "1"
            )
        );

        assertThat(result.getDeliveryMode()).isEqualTo("INTERNAL");
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(result.getOutboxId()).isNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isZero();
        MessageRecord message = messageMapper.findById(result.getMessageInstanceId());
        assertThat(message.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(message.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(messageMapper.findPayload(message.getId()).getRawXml())
            .contains("<HldyMk>0</HldyMk>", "<HldyMk>1</HldyMk>");
    }

    @Test
    void externalTargetEnqueuesRealDownlinkTask() {
        PublicControlSendResult result = messageService.send(
            ccm002(
                "100000",
                "CC01",
                "FT00",
                LocalDate.now().toString(),
                "CDS00001",
                "CD000001",
                "CT03",
                "99.9999"
            )
        );

        assertThat(result.getDeliveryMode()).isEqualTo("DOWNLINK");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxId()).isNotNull();
        Map<String, Object> outbox = jdbcTemplate.queryForMap(
            "SELECT target_participant_code, send_status, endpoint_url FROM sim_outbox WHERE id = ?",
            result.getOutboxId()
        );
        assertThat(outbox.get("target_participant_code")).isEqualTo("100000001");
        assertThat(outbox.get("send_status")).isEqualTo("PENDING");
        assertThat(outbox.get("endpoint_url"))
            .isEqualTo("http://127.0.0.1:9/ticket-system/downlink");
        assertThat(messageMapper.findPayload(result.getMessageInstanceId()).getRawXml())
            .contains(
                "<AltrnTp>CC01</AltrnTp>",
                "<FctvTp>FT00</FctvTp>",
                "<CmonDtClss>CDS00001</CmonDtClss>",
                "<CmonDtVal>99.9999</CmonDtVal>"
            );
    }

    @Test
    void recentMessagesOnlyExposePublicControlMessages() {
        String futureDate = LocalDate.now().plusDays(1).toString();
        messageService.send(ccm001("100596", "2026-11-19", "0"));
        messageService.send(
            ccm002(
                "100000",
                "CC00",
                "FT01",
                futureDate,
                "CDS00009",
                "CD000009",
                "CT03",
                "10"
            )
        );

        PublicControlMessagePage page = messageService.pageMessages(0, 20);
        List<MessageRecord> messages = page.getRecords();
        assertThat(page.getSize()).isEqualTo(20);
        assertThat(page.getTotal()).isGreaterThanOrEqualTo(2);
        assertThat(messages).extracting(MessageRecord::getMessageCode)
            .contains("CCM.001.002", "CCM.002.002");
        assertThat(messages).allSatisfy(message ->
            assertThat(message.getMessageCode())
                .isIn(
                    "CCM.001.002",
                    "CCM.002.002",
                    "CCM.005.002",
                    "CCM.006.002",
                    "CCM.007.002",
                    "CCM.008.002",
                    "CCM.009.002",
                    "CCM.010.002",
                    "CCM.013.002",
                    "CCM.014.002"
                ));
        assertThat(messageService.pageMessages(0, 5).getSize()).isEqualTo(10);
        assertThat(messageService.pageMessages(0, 500).getSize()).isEqualTo(100);
    }

    @Test
    void rejectsCommonDataValueThatDoesNotMatchDeclaredType() {
        String futureDate = LocalDate.now().plusDays(1).toString();
        assertThatThrownBy(() ->
            messageService.send(
                ccm002(
                    "100596",
                    "CC00",
                    "FT01",
                    futureDate,
                    "CDS99999",
                    "CD999901",
                    "CT00",
                    "2026-13-01"
                )
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("COMMON_DATA_VALUE_INVALID");

        assertThatThrownBy(() ->
            messageService.send(
                ccm002(
                    "100596",
                    "CC00",
                    "FT01",
                    futureDate,
                    "CDS00022",
                    "001",
                    "CT04",
                    "25:00:00"
                )
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("COMMON_DATA_VALUE_INVALID");

        assertThatThrownBy(() ->
            messageService.send(
                ccm002(
                    "100596",
                    "CC00",
                    "FT01",
                    futureDate,
                    "CDS00001",
                    "CD000001",
                    "CT03",
                    "not-a-number"
                )
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("COMMON_DATA_VALUE_INVALID");
    }

    @Test
    void enforcesCcm002HardeningAndCcm008DownlinkAndPayloadMutualExclusionAndServerFilter() {
        String pastDate = LocalDate.now().minusDays(1).toString();
        String futureDate = LocalDate.now().plusDays(1).toString();

        // P2-1: FT01 过去日期拒绝
        assertThatThrownBy(() ->
            messageService.send(
                ccm002("100596", "CC01", "FT01", pastDate, "CDS00009", "CD000009", "CT01", "X")
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(e -> ((BusinessValidationException) e).getCode())
            .isEqualTo("EFFECTIVE_DATE_IN_PAST");

        // P2-1: CT03 科学计数法拒绝、CT02 负数/3位小数拒绝
        assertThatThrownBy(() ->
            messageService.send(
                ccm002("100596", "CC01", "FT01", futureDate, "CDS00001", "CD000001", "CT03", "1e5")
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(e -> ((BusinessValidationException) e).getCode())
            .isEqualTo("COMMON_DATA_VALUE_INVALID");

        assertThatThrownBy(() ->
            messageService.send(
                ccm002("100596", "CC01", "FT01", futureDate, "CDS00009", "CD000099", "CT02", "10.123")
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(e -> ((BusinessValidationException) e).getCode())
            .isEqualTo("COMMON_DATA_VALUE_INVALID");

        // P2-1: 附录2中已收录项的 dataType 必须与目录一致
        PublicControlCommonDataClass firstClass = commonDataCatalog.classes().get(0);
        PublicControlCommonDataItem firstItem = firstClass.getItems().get(0);
        String wrongType = "CT01".equals(firstItem.getDataType()) ? "CT03" : "CT01";
        assertThatThrownBy(() ->
            messageService.send(
                ccm002(
                    "100596",
                    "CC01",
                    "FT01",
                    futureDate,
                    firstClass.getDataClass(),
                    firstItem.getDataCode(),
                    wrongType,
                    "100"
                )
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(e -> ((BusinessValidationException) e).getCode())
            .isEqualTo("COMMON_DATA_TYPE_MISMATCH");

        // P2-4: CCM007 禁止广播、跨报文载荷互斥
        PublicControlMessageRequest ccm007Broadcast = ccm007("100596", "测试强退");
        ccm007Broadcast.setDeliveryScope("BROADCAST");
        assertThatThrownBy(() -> messageService.send(ccm007Broadcast))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(e -> ((BusinessValidationException) e).getCode())
            .isEqualTo("PUBLIC_CONTROL_PAYLOAD_MISMATCH");

        PublicControlMessageRequest mixedCcm001 = ccm001("100596", "2026-12-03", "0");
        mixedCcm001.setCertificateChangeType("CC00");
        assertThatThrownBy(() -> messageService.send(mixedCcm001))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(e -> ((BusinessValidationException) e).getCode())
            .isEqualTo("PUBLIC_CONTROL_PAYLOAD_MISMATCH");

        // P2-3: CCM008 票交所下行（单渠道 + 全市场广播 999999，无签名节点）
        PublicControlMessageRequest ccm008Single = new PublicControlMessageRequest();
        ccm008Single.setMessageCode("CCM.008.002");
        ccm008Single.setDeliveryScope("SINGLE");
        ccm008Single.setTargetChannelCode("100596");
        ccm008Single.setTargetParticipantCode("000023129");
        ccm008Single.setFreeFormatContent("票交所主动点对点下行自由格式");
        PublicControlSendResult singleRes = messageService.send(ccm008Single);
        assertThat(singleRes.getMessageCode()).isEqualTo("CCM.008.002");
        assertThat(singleRes.getDeliveryMode()).isEqualTo("INTERNAL");
        String singleXml = messageMapper.findPayload(singleRes.getMessageInstanceId()).getRawXml();
        assertThat(singleXml)
            .contains("<Sndr><MbrId>000000</MbrId><BrId>000000000</BrId></Sndr>")
            .contains("<Rcvr><MbrId>100596</MbrId><RvBrId>000023129</RvBrId></Rcvr>")
            .doesNotContain("CdesSgntr");

        PublicControlMessageRequest ccm008Broadcast = new PublicControlMessageRequest();
        ccm008Broadcast.setMessageCode("CCM.008.002");
        ccm008Broadcast.setDeliveryScope("BROADCAST");
        ccm008Broadcast.setFreeFormatContent("票交所全市场广播自由格式");
        PublicControlSendResult broadcastRes = messageService.send(ccm008Broadcast);
        assertThat(broadcastRes.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(broadcastRes.getTargetChannelCode()).isEqualTo("999999");
        String broadcastXml = messageMapper.findPayload(broadcastRes.getMessageInstanceId()).getRawXml();
        assertThat(broadcastXml)
            .contains("<Rcvr><MbrId>999999</MbrId><RvBrId>999999999</RvBrId></Rcvr>")
            .doesNotContain("CdesSgntr");

        // P2-6: 服务端全量筛选分页（类型 + 广播方向 + 关键字）
        PublicControlMessagePage filtered = messageService.pageMessages(
            0,
            10,
            "CCM008",
            "B",
            broadcastRes.getMessageId()
        );
        assertThat(filtered.getTotal()).isEqualTo(1L);
        assertThat(filtered.getRecords()).hasSize(1);
        assertThat(filtered.getRecords().get(0).getMessageId())
            .isEqualTo(broadcastRes.getMessageId());
    }

    @Test
    void rejectsDuplicateBusinessDates() {
        assertThatThrownBy(() ->
            messageService.send(
                ccm001("100596", "2026-11-20", "0", "2026-11-20", "1")
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("BUSINESS_DATE_DUPLICATE");
    }

    @Test
    void rejectsImmediateEffectiveDateThatIsNotToday() {
        assertThatThrownBy(() ->
            messageService.send(
                ccm002(
                    "100000",
                    "CC01",
                    "FT00",
                    LocalDate.now().minusDays(1).toString(),
                    "CDS00001",
                    "CD000001",
                    "CT03",
                    "1"
                )
            )
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("EFFECTIVE_DATE_NOT_TODAY");
    }

    @Test
    void rejectsExternalTargetWhenDownlinkEndpointIsMissing() {
        String original = properties.getDownlinkEndpointUrl();
        properties.setDownlinkEndpointUrl("");
        try {
            assertThatThrownBy(() ->
                messageService.send(
                    ccm001("100000", "2026-11-21", "0")
                )
            )
                .isInstanceOf(BusinessValidationException.class)
                .extracting(exception -> ((BusinessValidationException) exception).getCode())
                .isEqualTo("DOWNLINK_ENDPOINT_NOT_CONFIGURED");
        } finally {
            properties.setDownlinkEndpointUrl(original);
        }
    }

    @Test
    void ccm007RecordsNoticeAndForcesChannelLogout() {
        ChannelSessionActionResult login = channelSessionAdminService.login(
            sessionRequest("100596")
        );
        assertThat(login.getSessionStatus()).isEqualTo("LOGGED_IN");
        assertThat(sessionMapper.findByChannel("100596").getSessionStatus())
            .isEqualTo("LOGGED_IN");

        PublicControlSendResult result = messageService.send(
            ccm007("100596", "票交所强制退出，请重新登录")
        );

        assertThat(result.getMessageCode()).isEqualTo("CCM.007.002");
        assertThat(result.getDeliveryMode()).isEqualTo("INTERNAL");
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(result.getOutboxId()).isNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isZero();

        ChannelSessionRecord session = sessionMapper.findByChannel("100596");
        assertThat(session.getSessionStatus()).isEqualTo("FORCED_OUT");
        assertThat(session.getForcedOutAt()).isNotNull();
        assertThat(session.getLogoutAt()).isNotNull();
        assertThat(session.getLastAction()).isEqualTo("TM00");

        ChannelSessionEventPage events = channelSessionAdminService.events(
            "100596",
            0,
            20
        );
        assertThat(events.getEvents())
            .extracting(ChannelSessionEventRecord::getEventType)
            .contains("LOGIN_SUCCESS", "FORCED_LOGOUT");
        ChannelSessionEventRecord forcedOut = events.getEvents().stream()
            .filter(event -> "FORCED_LOGOUT".equals(event.getEventType()))
            .findFirst()
            .orElse(null);
        assertThat(forcedOut).isNotNull();
        assertThat(forcedOut.getRequestInstanceId())
            .isEqualTo(result.getMessageInstanceId());
        assertThat(forcedOut.getReason()).contains("票交所强制退出，请重新登录");

        assertThat(messageMapper.findPayload(result.getMessageInstanceId()).getRawXml())
            .contains("<NtInf><Cnts>票交所强制退出，请重新登录</Cnts></NtInf>")
            .doesNotContain("CdesSgntr");

        // P2-1：强制退出后 /api/public-control/targets 必须保留 FORCED_OUT，不得折叠为 LOGGED_OUT
        assertThat(messageService.targets())
            .filteredOn(target -> "100596".equals(target.getChannelCode()))
            .allSatisfy(target ->
                assertThat(target.getSessionStatus()).isEqualTo("FORCED_OUT")
            );
    }

    @Test
    void ccm001AndCcm002SupportMarketBroadcastAndOptionalExtensions() {
        PublicControlExtensionRequest ext = new PublicControlExtensionRequest();
        ext.setName("CalendarBatch");
        ext.setValue("2026Q4");

        PublicControlMessageRequest ccm001Broadcast = ccm001(null, "2026-11-25", "1");
        ccm001Broadcast.setDeliveryScope("BROADCAST");
        ccm001Broadcast.setExtensions(Arrays.asList(ext));

        PublicControlSendResult r1 = messageService.send(ccm001Broadcast);
        assertThat(r1.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(r1.getTargetChannelCode()).isEqualTo("999999");
        assertThat(r1.getOutboxId()).isNotNull();
        String xml1 = messageMapper.findPayload(r1.getMessageInstanceId()).getRawXml();
        assertThat(xml1)
            .contains("<Dt>2026-11-25</Dt><HldyMk>1</HldyMk>")
            .contains("<ExtInfs><ExtInf><Name>CalendarBatch</Name><Value>2026Q4</Value></ExtInf></ExtInfs>");
        assertThat(certificateService.verifyNakedAsExchange(
            extractTag(xml1, "CdesSgntr"),
            certificateService.extractMainBody(xml1)
        )).isTrue();

        PublicControlMessageRequest ccm002Broadcast = ccm002(
            null,
            "CC01",
            "FT00",
            LocalDate.now().toString(),
            "CDS00021",
            "1100",
            "CT01",
            "有限责任公司"
        );
        ccm002Broadcast.setDeliveryScope("BROADCAST");
        ccm002Broadcast.setExtensions(Arrays.asList(ext));

        PublicControlSendResult r2 = messageService.send(ccm002Broadcast);
        assertThat(r2.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(r2.getTargetChannelCode()).isEqualTo("999999");
        String xml2 = messageMapper.findPayload(r2.getMessageInstanceId()).getRawXml();
        assertThat(xml2)
            .contains("<CmonDtClss>CDS00021</CmonDtClss>")
            .contains("<ExtInfs><ExtInf><Name>CalendarBatch</Name><Value>2026Q4</Value></ExtInf></ExtInfs>");
        assertThat(certificateService.verifyNakedAsExchange(
            extractTag(xml2, "CdesSgntr"),
            certificateService.extractMainBody(xml2)
        )).isTrue();

        PublicControlMessageRequest invalidBroadcast = ccm001("100596", "2026-11-26", "0");
        invalidBroadcast.setDeliveryScope("BROADCAST");
        assertThatThrownBy(() -> messageService.send(invalidBroadcast))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("PUBLIC_CONTROL_TARGET_NOT_APPLICABLE");
    }

    @Test
    void ccm007ExternalTargetCreatesForcedOutSessionAndDownlink() {
        channelSessionAdminService.login(sessionRequest("100000"));
        PublicControlSendResult result = messageService.send(
            ccm007("100000", "外部渠道强制退出")
        );

        assertThat(result.getMessageCode()).isEqualTo("CCM.007.002");
        assertThat(result.getDeliveryMode()).isEqualTo("DOWNLINK");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxId()).isNotNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isEqualTo(1L);

        ChannelSessionRecord session = sessionMapper.findByChannel("100000");
        assertThat(session).isNotNull();
        assertThat(session.getSessionStatus()).isEqualTo("FORCED_OUT");
        assertThat(session.getForcedOutAt()).isNotNull();
        assertThat(session.getLastAction()).isEqualTo("TM00");
    }

    @Test
    void ccm007RejectsUnknownOrNotLoggedInTarget() {
        assertThatThrownBy(() ->
            messageService.send(ccm007("123456", "未登记渠道"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("TARGET_CHANNEL_UNKNOWN");

        assertThatThrownBy(() ->
            messageService.send(ccm007("100596", "未登录渠道"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("FORCE_LOGOUT_TARGET_NOT_LOGGED_IN");
    }

    @Test
    void ccm007RejectsBlankOrTooLongNoticeContent() {
        channelSessionAdminService.login(sessionRequest("100598"));
        assertThatThrownBy(() -> messageService.send(ccm007("100598", "   ")))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("NOTICE_CONTENT_INVALID");
        assertThatThrownBy(() -> messageService.send(ccm007("100598", text(151))))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("NOTICE_CONTENT_INVALID");
    }

    @Test
    void ccm014BroadcastRecordsOneMessageAndUpdatesNotifiedChannels() {
        PublicControlSendResult result = messageService.send(
            ccm014("FA00", "100596", "100000")
        );

        assertThat(result.getMessageCode()).isEqualTo("CCM.014.002");
        assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(result.getTargetChannelCode()).isEqualTo("999999");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxId()).isNotNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isEqualTo(1L);

        MessageRecord broadcast =
            messageMapper.findById(result.getMessageInstanceId());
        assertThat(broadcast.getReceiverParticipantCode()).isEqualTo("999999");
        String xml = messageMapper.findPayload(result.getMessageInstanceId()).getRawXml();
        assertThat(xml).contains(
            "<StsInf><Tp>FA00</Tp></StsInf>"
                + "<NdInf><MbrId>100596</MbrId><MbrId>100000</MbrId></NdInf>"
        );
        assertThat(xml).doesNotContain("CdesSgntr");

        ChannelOperatingStatusRecord ownStatus =
            operatingStatusMapper.findByChannel("100596");
        assertThat(ownStatus.getMemSysStatus()).isEqualTo("FA00");
        assertThat(ownStatus.getLastMessageInstanceId())
            .isEqualTo(result.getMessageInstanceId());
        assertThat(ownStatus.getLastMessageId()).isEqualTo(result.getMessageId());
        assertThat(operatingStatusMapper.findByChannel("100000").getMemSysStatus())
            .isEqualTo("FA00");
        assertThat(messageService.targets())
            .filteredOn(target -> "100596".equals(target.getChannelCode()))
            .allSatisfy(target -> assertThat(target.getMemSysStatus())
                .isEqualTo("FA00"));

        PublicControlSendResult recovered = messageService.send(
            ccm014("FA01", "100596", "100000")
        );
        assertThat(recovered.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(operatingStatusMapper.findByChannel("100596").getMemSysStatus())
            .isEqualTo("FA01");
        assertThat(operatingStatusMapper.findByChannel("100000").getMemSysStatus())
            .isEqualTo("FA01");
    }

    @Test
    void ccm014BroadcastUsesMarketReceiverAndSingleDownlinkTask() {
        PublicControlSendResult result = messageService.send(
            ccm014("FA00", "100596")
        );

        assertThat(result.getMessageCode()).isEqualTo("CCM.014.002");
        assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(result.getTargetChannelCode()).isEqualTo("999999");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxId()).isNotNull();
        Map<String, Object> outbox = jdbcTemplate.queryForMap(
            "SELECT target_participant_code, send_status FROM sim_outbox WHERE id = ?",
            result.getOutboxId()
        );
        assertThat(outbox.get("target_participant_code")).isEqualTo("999999");
        assertThat(outbox.get("send_status")).isEqualTo("PENDING");
        assertThat(messageMapper.findById(result.getMessageInstanceId())
            .getReceiverParticipantCode()).isEqualTo("999999");

        messageService.send(ccm014("FA01", "100596"));
        assertThat(operatingStatusMapper.findByChannel("100596").getMemSysStatus())
            .isEqualTo("FA01");
    }

    @Test
    void ccm014BroadcastFansOutByDeduplicatedExternalChannelEndpoints() {
        String originalStartupDefault = properties.getDownlinkEndpointUrl();
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109966', 'MT01', '外部测试银行一', 'ACTIVE', 0, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109977', 'MT01', '外部测试银行二', 'ACTIVE', 0, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        try {
            endpointPolicy.putChannelEndpoint(
                "109966",
                "http://127.0.0.1:19101/ch-shared"
            );
            endpointPolicy.putChannelEndpoint(
                "109977",
                "http://127.0.0.1:19101/ch-shared"
            );

            PublicControlSendResult result = messageService.send(
                ccm014("FA00", "100596")
            );

            assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
            assertThat(result.getTargetChannelCode()).isEqualTo("999999");
            assertThat(result.getOutboxIds()).hasSize(2);
            assertThat(result.getOutboxId()).isEqualTo(result.getOutboxIds().get(0));
            List<Map<String, Object>> outboxes = jdbcTemplate.queryForList(
                "SELECT id, plan_id, target_participant_code, endpoint_url, sequence_no "
                    + "FROM sim_outbox WHERE message_instance_id = ? ORDER BY sequence_no",
                result.getMessageInstanceId()
            );
            assertThat(outboxes).hasSize(2);
            assertThat(outboxes.get(0).get("target_participant_code")).isEqualTo("109966");
            assertThat(outboxes.get(0).get("endpoint_url"))
                .isEqualTo("http://127.0.0.1:19101/ch-shared");
            assertThat(outboxes.get(1).get("target_participant_code")).isEqualTo("999999");
            assertThat(outboxes.get(1).get("endpoint_url"))
                .isEqualTo(originalStartupDefault);
            assertThat(outboxes.get(0).get("plan_id"))
                .isEqualTo(outboxes.get(1).get("plan_id"));

            // 多条扇出 Outbox 不得导致 MessageMapper.findById 返回多行冲突
            MessageRecord stored = messageMapper.findById(result.getMessageInstanceId());
            assertThat(stored).isNotNull();
            assertThat(stored.getSendStatus()).isEqualTo("PENDING");

            // 清空全局默认地址并给 100000 单独配专属地址后，仍可按专属地址扇出且不再落 999999 默认任务
            properties.setDownlinkEndpointUrl("");
            endpointPolicy.updateDefaultEndpoint("");
            endpointPolicy.putChannelEndpoint(
                "100000",
                "http://127.0.0.1:19100/ch-100000"
            );

            PublicControlSendResult dedicatedOnly = messageService.send(
                ccm014("FA01", "100596")
            );
            assertThat(dedicatedOnly.getOutboxIds()).hasSize(2);
            List<Map<String, Object>> dedicatedOutboxes = jdbcTemplate.queryForList(
                "SELECT target_participant_code, endpoint_url "
                    + "FROM sim_outbox WHERE message_instance_id = ? ORDER BY sequence_no",
                dedicatedOnly.getMessageInstanceId()
            );
            assertThat(dedicatedOutboxes).hasSize(2);
            assertThat(dedicatedOutboxes.get(0).get("target_participant_code"))
                .isEqualTo("100000");
            assertThat(dedicatedOutboxes.get(0).get("endpoint_url"))
                .isEqualTo("http://127.0.0.1:19100/ch-100000");
            assertThat(dedicatedOutboxes.get(1).get("target_participant_code"))
                .isEqualTo("109966");
            assertThat(dedicatedOutboxes.get(1).get("endpoint_url"))
                .isEqualTo("http://127.0.0.1:19101/ch-shared");
        } finally {
            properties.setDownlinkEndpointUrl(originalStartupDefault);
            endpointPolicy.updateDefaultEndpoint("");
            endpointPolicy.removeChannelEndpoint("100000");
            endpointPolicy.removeChannelEndpoint("109966");
            endpointPolicy.removeChannelEndpoint("109977");
            jdbcTemplate.update(
                "DELETE FROM sim_business_channel WHERE channel_code IN ('109966', '109977')"
            );
        }
    }

    @Test
    void ccm014WritesOptionalExtensionInformation() {
        PublicControlExtensionRequest extension = new PublicControlExtensionRequest();
        extension.setName("FaultReason");
        extension.setValue("系统升级&A");

        PublicControlSendResult result = messageService.send(
            ccm014WithExtensions(
                "FA00",
                Arrays.asList("100596"),
                Arrays.asList(extension)
            )
        );

        assertThat(messageMapper.findPayload(result.getMessageInstanceId()).getRawXml())
            .contains(
                "<ExtInfs><ExtInf><Name>FaultReason</Name>"
                    + "<Value>系统升级&amp;A</Value></ExtInf></ExtInfs>"
            )
            .doesNotContain("CdesSgntr");
    }

    @Test
    void ccm014RejectsInvalidStatusChannelCodesExtensionsAndTarget() {
        assertThatThrownBy(() -> messageService.send(ccm014("FA02", "100596")))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("CHANNEL_STATUS_INVALID");
        assertThatThrownBy(() -> messageService.send(ccm014("FA00")))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("PUBLIC_CONTROL_ROWS_REQUIRED");
        assertThatThrownBy(() ->
            messageService.send(ccm014("FA00", "100596", "100596"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("CHANNEL_CODE_DUPLICATE");
        assertThatThrownBy(() ->
            messageService.send(ccm014("FA00", "12AB"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("CHANNEL_CODE_INVALID");
        assertThatThrownBy(() ->
            messageService.send(ccm014("FA00", "000000"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("CHANNEL_CODE_INVALID");
        assertThatThrownBy(() ->
            messageService.send(ccm014("FA00", "123456"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("CHANNEL_CODE_UNKNOWN");

        PublicControlMessageRequest withTarget = ccm014("FA00", "100596");
        withTarget.setTargetChannelCode("100596");
        assertThatThrownBy(() -> messageService.send(withTarget))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("PUBLIC_CONTROL_TARGET_NOT_APPLICABLE");

        PublicControlExtensionRequest blankName = new PublicControlExtensionRequest();
        blankName.setName("  ");
        blankName.setValue("A");
        assertThatThrownBy(() ->
            messageService.send(ccm014WithExtensions(
                "FA00",
                Arrays.asList("100596"),
                Arrays.asList(blankName)
            ))
        )
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception -> ((BusinessValidationException) exception).getCode())
            .isEqualTo("EXTENSION_NAME_INVALID");
    }

    private PublicControlMessageRequest ccm001(
        String targetChannelCode,
        String... dateAndHolidayPairs
    ) {
        PublicControlMessageRequest request = new PublicControlMessageRequest();
        request.setMessageCode("CCM.001.002");
        request.setTargetChannelCode(targetChannelCode);
        List<PublicControlBusinessDayRequest> rows =
            new ArrayList<PublicControlBusinessDayRequest>();
        for (int index = 0; index + 1 < dateAndHolidayPairs.length; index += 2) {
            PublicControlBusinessDayRequest row = new PublicControlBusinessDayRequest();
            row.setDate(dateAndHolidayPairs[index]);
            row.setHolidayMark(dateAndHolidayPairs[index + 1]);
            rows.add(row);
        }
        request.setBusinessDays(rows);
        request.setCommonData(new ArrayList<PublicControlCommonDataRequest>());
        return request;
    }

    private PublicControlMessageRequest ccm002(
        String targetChannelCode,
        String changeType,
        String effectiveType,
        String effectiveDate,
        String dataClass,
        String dataCode,
        String dataType,
        String dataValue
    ) {
        PublicControlMessageRequest request = new PublicControlMessageRequest();
        request.setMessageCode("CCM.002.002");
        request.setTargetChannelCode(targetChannelCode);
        request.setBusinessDays(new ArrayList<PublicControlBusinessDayRequest>());
        PublicControlCommonDataRequest row = new PublicControlCommonDataRequest();
        row.setChangeType(changeType);
        row.setEffectiveType(effectiveType);
        row.setEffectiveDate(effectiveDate);
        row.setDataClass(dataClass);
        row.setDataCode(dataCode);
        row.setDataType(dataType);
        row.setDataValue(dataValue);
        request.setCommonData(Arrays.asList(row));
        return request;
    }

    private PublicControlMessageRequest ccm007(
        String targetChannelCode,
        String noticeContent
    ) {
        PublicControlMessageRequest request = new PublicControlMessageRequest();
        request.setMessageCode("CCM.007.002");
        request.setTargetChannelCode(targetChannelCode);
        request.setNoticeContent(noticeContent);
        return request;
    }

    private PublicControlMessageRequest ccm014(
        String statusType,
        String... notifiedChannelCodes
    ) {
        return ccm014WithExtensions(
            statusType,
            Arrays.asList(notifiedChannelCodes),
            new ArrayList<PublicControlExtensionRequest>()
        );
    }

    private PublicControlMessageRequest ccm014WithExtensions(
        String statusType,
        List<String> notifiedChannelCodes,
        List<PublicControlExtensionRequest> extensions
    ) {
        PublicControlMessageRequest request = new PublicControlMessageRequest();
        request.setMessageCode("CCM.014.002");
        request.setStatusType(statusType);
        request.setNotifiedChannelCodes(notifiedChannelCodes);
        request.setExtensions(extensions);
        return request;
    }

    private ChannelSessionActionRequest sessionRequest(String channelCode) {
        ChannelSessionActionRequest request = new ChannelSessionActionRequest();
        request.setChannelCode(channelCode);
        return request;
    }

    private String extractTag(String xml, String tag) {
        Matcher matcher = Pattern.compile("(?s)<" + tag + ">(.*?)</" + tag + ">")
            .matcher(xml);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private String text(int length) {
        StringBuilder builder = new StringBuilder(length);
        for (int index = 0; index < length; index += 1) {
            builder.append('字');
        }
        return builder.toString();
    }
}
