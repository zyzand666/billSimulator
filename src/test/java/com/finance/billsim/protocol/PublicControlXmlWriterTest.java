package com.finance.billsim.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.PublicControlBusinessDay;
import com.finance.billsim.domain.PublicControlDataChange;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class PublicControlXmlWriterTest {
    private final PublicControlXmlWriter writer = new PublicControlXmlWriter();
    private final LocalDateTime createdAt = LocalDateTime.of(2026, 11, 16, 10, 30, 0);

    @Test
    void ccm007WritesNoticeContentWithoutSignature() {
        String xml = writer.ccm007(
            "00000000000000000005",
            createdAt,
            "票交所强制退出，请重新登录"
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>00000000000000000005</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<NtInf><Cnts>票交所强制退出，请重新登录</Cnts></NtInf>"
                + "</MainBody></Document>"
        );
        assertThat(xml).doesNotContain("CdesSgntr");
    }

    @Test
    void ccm007EscapesNoticeContent() {
        String xml = writer.ccm007(
            "00000000000000000006",
            createdAt,
            "A&B<退出>"
        );

        assertThat(xml).contains(
            "<NtInf><Cnts>A&amp;B&lt;退出&gt;</Cnts></NtInf>"
        );
    }

    @Test
    void ccm014WritesStatusChannelsAndOptionalExtensionsWithoutSignature() {
        PublicControlExtensionInfo extension = new PublicControlExtensionInfo();
        extension.setName("FaultReason");
        extension.setValue("A&B");

        String xml = writer.ccm014(
            "00000000000000000007",
            createdAt,
            "FA00",
            Arrays.asList("100596", "100000"),
            Arrays.asList(extension)
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>00000000000000000007</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<StsInf><Tp>FA00</Tp></StsInf>"
                + "<NdInf><MbrId>100596</MbrId><MbrId>100000</MbrId></NdInf>"
                + "<ExtInfs><ExtInf><Name>FaultReason</Name>"
                + "<Value>A&amp;B</Value></ExtInf></ExtInfs>"
                + "</MainBody></Document>"
        );
        assertThat(xml).doesNotContain("CdesSgntr");
    }

    @Test
    void ccm014OmitsExtensionContainerWhenNoExtensionIsProvided() {
        String xml = writer.ccm014(
            "00000000000000000008",
            createdAt,
            "FA01",
            Collections.singletonList("100596"),
            Collections.<PublicControlExtensionInfo>emptyList()
        );

        assertThat(xml).contains(
            "<StsInf><Tp>FA01</Tp></StsInf>"
                + "<NdInf><MbrId>100596</MbrId></NdInf>"
        );
        assertThat(xml).doesNotContain("<ExtInfs>");
        assertThat(xml).endsWith("</NdInf></MainBody></Document>");
    }

    @Test
    void ccm009UpWritesQueryPartiesAndParticipantSignature() {
        String xml = writer.ccm009Up(
            "10000000000000000003",
            createdAt,
            "100596",
            "000023129",
            "100000",
            "100000001",
            LocalDate.of(2026, 11, 17),
            "00000001",
            "请确认业务状态"
        );

        assertThat(xml).contains(
            "<Qryr><MbrId>100596</MbrId><BrId>000023129</BrId></Qryr>"
                + "<Rspnr><MbrId>100000</MbrId><BrId>100000001</BrId></Rspnr>"
                + "<BizQryInf><QryDt>2026-11-17</QryDt><QryId>00000001</QryId>"
                + "<Cnts>请确认业务状态</Cnts></BizQryInf>"
        );
        assertThat(xml).endsWith(
            "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
    }

    @Test
    void ccm010DownWritesOriginalQueryAndReplySignature() {
        String xml = writer.ccm010Down(
            "10000000000000000004",
            createdAt,
            "10000000000000000003",
            createdAt.minusMinutes(5),
            "100596",
            "000023129",
            "100000",
            "100000001",
            LocalDate.of(2026, 11, 17),
            "00000001",
            LocalDate.of(2026, 11, 17),
            "00000002",
            "已核对"
        );

        assertThat(xml).contains(
            "<OrgnlMsgId><Id>10000000000000000003</Id>"
                + "<CreDtTm>2026-11-16T10:25:00.000</CreDtTm></OrgnlMsgId>"
                + "<Qryr><MbrId>100596</MbrId><BrId>000023129</BrId></Qryr>"
                + "<Rspnr><MbrId>100000</MbrId><BrId>100000001</BrId></Rspnr>"
                + "<BizQryInf><QryDt>2026-11-17</QryDt><QryId>00000001</QryId></BizQryInf>"
                + "<BizRspnInf><RspnDt>2026-11-17</RspnDt><RspnId>00000002</RspnId>"
                + "<Cnts>已核对</Cnts></BizRspnInf>"
        );
        assertThat(xml).endsWith(
            "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>"
        );
    }

    @Test
    void ccm013UpWritesChangeTypeExtensionsAndParticipantSignature() {
        PublicControlExtensionInfo extension = new PublicControlExtensionInfo();
        extension.setName("CertificateScene");
        extension.setValue("A&B");

        String xml = writer.ccm013Up(
            "100596000023129202611160000000001",
            createdAt,
            "CC00",
            Collections.singletonList(extension),
            "PKCS7+SIGNATURE=="
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>100596000023129202611160000000001</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<CertNtfctnInf><ChngTp>CC00</ChngTp></CertNtfctnInf>"
                + "<ExtInfs><ExtInf><Name>CertificateScene</Name>"
                + "<Value>A&amp;B</Value></ExtInf></ExtInfs>"
                + "</MainBody><PtcptSgntr>PKCS7+SIGNATURE==</PtcptSgntr></Document>"
        );
    }

    @Test
    void ccm013DownWithoutExtensionsWritesCdesSignature() {
        String xml = writer.ccm013Down(
            "00000000000000000009",
            createdAt,
            "CC02",
            Collections.<PublicControlExtensionInfo>emptyList(),
            "PKCS7-SIGNATURE"
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>00000000000000000009</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<CertNtfctnInf><ChngTp>CC02</ChngTp></CertNtfctnInf>"
                + "</MainBody><CdesSgntr>PKCS7-SIGNATURE</CdesSgntr></Document>"
        );
        assertThat(xml).doesNotContain("<ExtInfs>");
    }

    @Test
    void ccm013UsesSimulatedSignatureWhenNoneIsProvided() {
        String xml = writer.ccm013Up(
            "00000000000000000010",
            createdAt,
            "CC00",
            Collections.<PublicControlExtensionInfo>emptyList(),
            null
        );

        assertThat(xml).endsWith(
            "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
    }

    @Test
    void ccm008UpWritesContentAttachmentSuffixAndExtensionsWithoutSignature() {
        PublicControlExtensionInfo extension = new PublicControlExtensionInfo();
        extension.setName("Note");
        extension.setValue("V1");

        String xml = writer.ccm008Up(
            "10000000000000000011",
            createdAt,
            "100000",
            "100000001",
            "100596",
            "000023129",
            "测试&A",
            "QUJD",
            "pdf",
            Arrays.asList(extension)
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>10000000000000000011</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<Sndr><MbrId>100000</MbrId><BrId>100000001</BrId></Sndr>"
                + "<Rcvr><MbrId>100596</MbrId><RvBrId>000023129</RvBrId></Rcvr>"
                + "<MsgCnts><Cnts>测试&amp;A</Cnts><Att>QUJD</Att>"
                + "<FileSuffix>pdf</FileSuffix></MsgCnts>"
                + "<ExtInfs><ExtInf><Name>Note</Name><Value>V1</Value></ExtInf></ExtInfs>"
                + "</MainBody></Document>"
        );
        assertThat(xml).doesNotContain("PtcptSgntr").doesNotContain("CdesSgntr");
    }

    @Test
    void ccm008DownOmitsOptionalPartiesAttachmentAndExtensions() {
        String xml = writer.ccm008Down(
            "00000000000000000012",
            createdAt,
            "100000",
            null,
            "000000",
            null,
            "向票交所报送",
            null,
            null,
            Collections.<PublicControlExtensionInfo>emptyList()
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>00000000000000000012</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<Sndr><MbrId>100000</MbrId></Sndr>"
                + "<Rcvr><MbrId>000000</MbrId></Rcvr>"
                + "<MsgCnts><Cnts>向票交所报送</Cnts></MsgCnts>"
                + "</MainBody></Document>"
        );
        assertThat(xml).doesNotContain("<Att>").doesNotContain("<ExtInfs>");
    }

    @Test
    void ccm001WritesAllDatesInOrderWithSignaturePlaceholder() {
        PublicControlBusinessDay first = new PublicControlBusinessDay();
        first.setDate(LocalDate.of(2026, 11, 17));
        first.setHolidayMark("0");
        PublicControlBusinessDay second = new PublicControlBusinessDay();
        second.setDate(LocalDate.of(2026, 11, 18));
        second.setHolidayMark("1");

        String xml = writer.ccm001("10000000000000000001", createdAt, Arrays.asList(first, second));

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>10000000000000000001</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<DtInf><Dt>2026-11-17</Dt><HldyMk>0</HldyMk></DtInf>"
                + "<DtInf><Dt>2026-11-18</Dt><HldyMk>1</HldyMk></DtInf>"
                + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>"
        );
    }

    @Test
    void ccm004WritesDaySwitchDatesAndStatusesInXsdOrder() {
        String xml = writer.ccm004(
            "00000000000000000001",
            createdAt,
            LocalDate.of(2026, 11, 18),
            LocalDate.of(2026, 11, 19),
            "SS01",
            "SS00"
        );

        assertThat(xml).isEqualTo(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                + "<MsgId><Id>00000000000000000001</Id>"
                + "<CreDtTm>2026-11-16T10:30:00.000</CreDtTm></MsgId>"
                + "<SysStsInf><OrgnlSysDt>2026-11-18</OrgnlSysDt>"
                + "<SysDt>2026-11-19</SysDt><OrgnlSysSts>SS01</OrgnlSysSts>"
                + "<CurSysSts>SS00</CurSysSts></SysStsInf>"
                + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>"
        );
    }

    @Test
    void ccm002WritesAllCommonDataFieldsInXsdOrder() {
        PublicControlDataChange first = new PublicControlDataChange();
        first.setChangeType("CC01");
        first.setEffectiveType("FT00");
        first.setEffectiveDate(LocalDate.of(2026, 11, 16));
        first.setDataClass("CDS00001");
        first.setDataCode("CD000001");
        first.setDataType("CT03");
        first.setDataValue("99.9999");
        PublicControlDataChange second = new PublicControlDataChange();
        second.setChangeType("CC02");
        second.setEffectiveType("FT01");
        second.setEffectiveDate(LocalDate.of(2026, 12, 1));
        second.setDataClass("CDS00002");
        second.setDataCode("CD000002");
        second.setDataType("CT01");
        second.setDataValue("A&B");

        String xml = writer.ccm002("10000000000000000002", createdAt, Arrays.asList(first, second));

        assertThat(xml).contains(
            "<CmonDt><AltrnTp>CC01</AltrnTp><FctvTp>FT00</FctvTp>"
                + "<FctvDt>2026-11-16</FctvDt><CmonDtClss>CDS00001</CmonDtClss>"
                + "<CmonDtCd>CD000001</CmonDtCd><CmonDtTp>CT03</CmonDtTp>"
                + "<CmonDtVal>99.9999</CmonDtVal></CmonDt>"
        );
        assertThat(xml).contains(
            "<CmonDt><AltrnTp>CC02</AltrnTp><FctvTp>FT01</FctvTp>"
                + "<FctvDt>2026-12-01</FctvDt><CmonDtClss>CDS00002</CmonDtClss>"
                + "<CmonDtCd>CD000002</CmonDtCd><CmonDtTp>CT01</CmonDtTp>"
                + "<CmonDtVal>A&amp;B</CmonDtVal></CmonDt>"
        );
        assertThat(xml).endsWith("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
    }

    @Test
    void ccm005UpWritesOptionalExtensionsBeforeParticipantSignature() {
        PublicControlExtensionInfo ext = new PublicControlExtensionInfo();
        ext.setName("ClientVersion");
        ext.setValue("V1.4&Lab");

        String xml = writer.ccm005Up(
            "100596000000000202611160000000001",
            createdAt,
            "TM00",
            Collections.singletonList(ext)
        );

        assertThat(xml).contains(
            "<ActnTp><TpMk>TM00</TpMk></ActnTp>"
                + "<ExtInfs><ExtInf><Name>ClientVersion</Name>"
                + "<Value>V1.4&amp;Lab</Value></ExtInf></ExtInfs>"
        );
        assertThat(xml).endsWith("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
    }
}
