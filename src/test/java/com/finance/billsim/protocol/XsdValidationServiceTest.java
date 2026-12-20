package com.finance.billsim.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class XsdValidationServiceTest {
    private final XsdValidationService service = new XsdValidationService();

    @Test
    void rejectsMissingDirectionSchemaWithoutUsingOppositeDirection() {
        byte[] xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> service.validate("CIM.001.002", "U", xml))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                exception -> {
                    assertThat(exception.getCode()).isEqualTo("XSD_NOT_FOUND");
                    assertThat(exception.getMessage()).contains("方向 U");
                }
            );
    }

    @Test
    void acceptsOptionalSocCodeButRejectsMissingMandatoryDistTp() {
        String valid = nes001Body(true);

        assertThatCode(() -> service.validate(
            "NES.001.001",
            "U",
            valid.getBytes(StandardCharsets.UTF_8)
        )).doesNotThrowAnyException();

        String missingDistType = nes001Body(false);
        assertThatThrownBy(() -> service.validate(
            "NES.001.001",
            "U",
            missingDistType.getBytes(StandardCharsets.UTF_8)
        ))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                exception -> {
                    assertThat(exception.getCode()).isEqualTo("XSD_VALIDATION_FAILED");
                    assertThat(exception.getMessage()).contains("DistTp");
                }
            );
    }

    private String nes001Body(boolean includeDistType) {
        String distType = includeDistType ? "<DistTp>DT02</DistTp>" : "";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>100596000023129202611112000000001</Id>"
            + "<CreDtTm>2026-11-11T10:00:00</CreDtTm></MsgId>"
            + "<DwrInf><AppBrId>100596</AppBrId><NoDrtPtcptInf>"
            + "<Name>出票企业</Name>" + distType
            + "<BrAcctInf><AcctName>出票企业</AcctName>"
            + "<Acct>10000100001</Acct><OpenBrId>000023129</OpenBrId>"
            + "</BrAcctInf></NoDrtPtcptInf></DwrInf>"
            + "<SgntrMk><PrxySgntr>PS01</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>2026-11-11</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">100.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS02</CdSource><IssDt>2026-11-11</IssDt>"
            + "<DueDt>2027-02-11</DueDt></DraftInf>"
            + "<AcptPsnInf><AppBrId>100596</AppBrId>"
            + "<DrtPtcptInf><PtcptId>000023129</PtcptId></DrtPtcptInf>"
            + "</AcptPsnInf>"
            + "<PyeeInf><AppBrId>100596</AppBrId><NoDrtPtcptInf>"
            + "<Name>收款企业</Name>" + distType
            + "<BrAcctInf><AcctName>收款企业</AcctName>"
            + "<Acct>10000100002</Acct><OpenBrId>000023129</OpenBrId>"
            + "</BrAcctInf></NoDrtPtcptInf></PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }
}
