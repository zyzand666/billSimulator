package com.finance.billsim.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class SecureXmlMessageParserParticipantTest {
    private final SecureXmlMessageParser parser = new SecureXmlMessageParser();

    @Test
    void resolvesOptionalSocCodeFromBankAccountUsingMandatoryDistTp() {
        ParsedXmlMessage message = parse(
            "<DwrInf><AppBrId>100596</AppBrId>"
                + "<NoDrtPtcptInf>"
                + "<Name>对接账户1</Name>"
                + "<DistTp>DT02</DistTp>"
                + "<BrAcctInf><AcctName>对接账户1</AcctName>"
                + "<Acct>10000100001</Acct><OpenBrId>000023129</OpenBrId>"
                + "</BrAcctInf>"
                + "</NoDrtPtcptInf></DwrInf>"
        );

        ParticipantReference drawer = message.getParticipant(ParticipantRole.DRAWER);
        assertThat(drawer.getIdentificationType())
            .isEqualTo(ParticipantReference.IdentificationType.BANK_ACCOUNT);
        assertThat(drawer.getIdentifier()).isEqualTo("10000100001");
        assertThat(drawer.getSocialCode()).isNull();
        assertThat(drawer.getDistributionType()).isEqualTo("DT02");
        assertThat(drawer.getBankOpenBranchId()).isEqualTo("000023129");
        assertThat(message.getDrawerParticipantIdentifier()).isEqualTo("10000100001");
    }

    @Test
    void resolvesOptionalSocCodeFromTicketAccountUsingMandatoryDistTp() {
        ParsedXmlMessage message = parse(
            "<BBedInf><AppBrId>100012</AppBrId>"
                + "<NoDrtPtcptInf>"
                + "<DistTp>DT01</DistTp>"
                + "<CdAcctInf><Acct>TICKET-ACCOUNT-1</Acct></CdAcctInf>"
                + "</NoDrtPtcptInf></BBedInf>"
        );

        ParticipantReference endorsee = message.getParticipant(ParticipantRole.ENDORSEE);
        assertThat(endorsee.getIdentificationType())
            .isEqualTo(ParticipantReference.IdentificationType.TICKET_ACCOUNT);
        assertThat(endorsee.getIdentifier()).isEqualTo("TICKET-ACCOUNT-1");
        assertThat(message.getEndorseeParticipantIdentifier())
            .isEqualTo("TICKET-ACCOUNT-1");
    }

    private ParsedXmlMessage parse(String participantXml) {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>100596000023129202611112000000001</Id>"
            + "<CreDtTm>2026-11-11T10:00:00</CreDtTm></MsgId>"
            + participantXml
            + "</MainBody></Document>";
        return parser.parse(xml.getBytes(StandardCharsets.UTF_8));
    }
}
