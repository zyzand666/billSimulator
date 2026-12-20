package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.service.MessageMaterializer;
import org.junit.jupiter.api.Test;

/**
 * 校验 CPES 概述分册附录 5 处理码编码规则与安全控制分册 PKM.002 专属成功码（F0I002000）。
 */
class PrcCdComplianceTest {

    @Test
    void defaultSimulatorPropertiesComplyWithAppendix5AndSecurityVolume() {
        SimulatorProperties properties = new SimulatorProperties();

        assertThat(properties.getSuccessCode()).isEqualTo("R0I000000");
        assertThat(properties.getFailureCode()).isEqualTo("R0O100001");
        assertThat(properties.getRejectCode()).isEqualTo("R0O100002");
        assertThat(properties.getSecurity().getPkmSuccessCode()).isEqualTo("F0I002000");
        assertThat(properties.getSecurity().getPkmFailureCode()).isEqualTo("F0O100001");

        // 所有错误码第 4 位处理结果位必须为 1-9（不得为 0）
        assertThat(properties.getFailureCode().charAt(3)).isBetween('1', '9');
        assertThat(properties.getRejectCode().charAt(3)).isBetween('1', '9');
        assertThat(properties.getSecurity().getPkmFailureCode().charAt(3)).isBetween('1', '9');

        // 所有成功码第 3 位为 I 且第 4 位为 0
        assertThat(properties.getSuccessCode().charAt(2)).isEqualTo('I');
        assertThat(properties.getSuccessCode().charAt(3)).isEqualTo('0');
        assertThat(properties.getSecurity().getPkmSuccessCode().charAt(2)).isEqualTo('I');
        assertThat(properties.getSecurity().getPkmSuccessCode().charAt(3)).isEqualTo('0');
    }

    @Test
    void messageMaterializerClassifiesSuccessAndFailureCodesByThirdAndFourthChars() {
        // 常规成功码 + PKM.002 专属成功码 F0I002000
        assertThat(MessageMaterializer.classifyPrcCd("R0I000000")).isEqualTo("SUCCESS");
        assertThat(MessageMaterializer.classifyPrcCd("E0I000000")).isEqualTo("SUCCESS");
        assertThat(MessageMaterializer.classifyPrcCd("C0I000000")).isEqualTo("SUCCESS");
        assertThat(MessageMaterializer.classifyPrcCd("F2I000000")).isEqualTo("SUCCESS");
        assertThat(MessageMaterializer.classifyPrcCd("F0I002000")).isEqualTo("SUCCESS");

        // 合规错误码（第 4 位为 1-9）
        assertThat(MessageMaterializer.classifyPrcCd("R0O100001")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("R0O100002")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("F0O100001")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("R1O1AB003")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("R0S100001")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("R0I100001")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("R0W100001")).isEqualTo("FAILURE");

        // 历史遗留错误码兼容识别
        assertThat(MessageMaterializer.classifyPrcCd("R0O000001")).isEqualTo("FAILURE");
        assertThat(MessageMaterializer.classifyPrcCd("F0O000001")).isEqualTo("FAILURE");

        // 非处理码文本不误判
        assertThat(MessageMaterializer.classifyPrcCd("CLEARING_QUEUED")).isNull();
        assertThat(MessageMaterializer.classifyPrcCd(null)).isNull();
    }

    @Test
    void extractBusinessResultStatusReadsPkm002AndGeneralXmlPrcCd() {
        String pkm002SuccessXml = "<Document><MainBody><BizCtrlInf><PrcCd>F0I002000</PrcCd></BizCtrlInf></MainBody></Document>";
        String pkm002FailureXml = "<Document><MainBody><BizCtrlInf><PrcCd>F0O100001</PrcCd></BizCtrlInf></MainBody></Document>";
        String cim001FailureXml = "<Document><MainBody><BizCtrlInf><PrcCd>R0O100001</PrcCd></BizCtrlInf></MainBody></Document>";

        assertThat(MessageMaterializer.extractBusinessResultStatus("PKM.002.001", null, pkm002SuccessXml))
            .isEqualTo("SUCCESS");
        assertThat(MessageMaterializer.extractBusinessResultStatus("PKM.002.001", null, pkm002FailureXml))
            .isEqualTo("FAILURE");
        assertThat(MessageMaterializer.extractBusinessResultStatus("CIM.001.002", null, cim001FailureXml))
            .isEqualTo("FAILURE");
        assertThat(MessageMaterializer.extractBusinessResultStatus("PKM.001.001", "F0I002000", null))
            .isEqualTo("SUCCESS");
        assertThat(MessageMaterializer.extractBusinessResultStatus("PKM.001.001", "F0O100001", null))
            .isEqualTo("FAILURE");
    }
}
