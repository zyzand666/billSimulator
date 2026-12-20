package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CpesKnowledgeBaseServiceTest {

    private static CpesKnowledgeBaseService kb;

    @BeforeAll
    static void initKb() {
        kb = new CpesKnowledgeBaseService();
    }

    @Test
    @SuppressWarnings("unchecked")
    void colloquialChineseMaturityRefusalRecourseHitsNonTradeAndRecourseSections() {
        Map<String, Object> res = kb.search("票据到期没钱付拒付后怎么追索", "CORE", null, 8);
        assertThat(res.get("searchMode")).isEqualTo("BM25_SEMANTIC");
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();

        List<Map<String, Object>> intents = (List<Map<String, Object>>) res.get("matchedIntents");
        assertThat(intents).isNotEmpty();
        assertThat(intents)
            .extracting(m -> String.valueOf(m.get("id")))
            .anyMatch(id -> "INTENT_RECOURSE_SETTLEMENT".equals(id) || "INTENT_PROMPT_PAYMENT_AND_ACTIVE_PAY".equals(id));

        assertThat(hits)
            .extracting(h -> String.valueOf(h.get("docId")))
            .contains("spec/non-trade");
        assertThat(hits.subList(0, Math.min(5, hits.size())))
            .extracting(h -> String.valueOf(h.get("headingPath")) + " " + String.valueOf(h.get("snippet")))
            .anyMatch(text -> text.contains("追索") || text.contains("提示付款") || text.contains("NES.012"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void colloquialRepoFormulaHitsTradeSpecAndSetAmt() {
        Map<String, Object> res = kb.search("质押式回购首期金额和到期金额怎么算", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).get("docId")).isIn("spec/trade", "guide/shcpe-business-guide", "appendix/1-messages");
        assertThat(hits)
            .extracting(h -> String.valueOf(h.get("docId")))
            .contains("spec/trade");
    }

    @Test
    @SuppressWarnings("unchecked")
    void dotlessMessageCodeAndColloquialSplitBillQueryWorks() {
        Map<String, Object> res = kb.search("NES006 拆包背书子票区间", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits.subList(0, Math.min(5, hits.size())))
            .extracting(h -> String.valueOf(h.get("headingPath")) + " " + String.valueOf(h.get("snippet")))
            .anyMatch(text -> text.contains("NES.006") || text.contains("背书"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void securityAndCertificateColloquialQueryHitsSecurityAndPublicControl() {
        Map<String, Object> res = kb.search("渠道刚接入怎么绑定数字证书和公钥登记验签", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits)
            .extracting(h -> String.valueOf(h.get("docId")))
            .anyMatch(d -> "spec/security".equals(d) || "spec/public-control".equals(d) || "spec/overview".equals(d));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rediscountColloquialQueryHitsTradeSpec() {
        Map<String, Object> res = kb.search("向人民银行申请再贴现授信和审批退回怎么走", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits)
            .extracting(h -> String.valueOf(h.get("docId")))
            .contains("spec/trade");
        assertThat(hits.subList(0, Math.min(5, hits.size())))
            .extracting(h -> String.valueOf(h.get("headingPath")) + " " + String.valueOf(h.get("snippet")))
            .anyMatch(text -> text.contains("再贴现") || text.contains("CES.02"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void dayEndBatchFileColloquialQueryHitsAppendix10Files() {
        Map<String, Object> res = kb.search("日终结清票据文件和承兑到期历史文件格式是什么", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits)
            .extracting(h -> String.valueOf(h.get("docId")))
            .anyMatch(d -> d.startsWith("appendix/10-7") || d.startsWith("appendix/10-8"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void dvpVsFopClearingColloquialQueryHitsClearingSpec() {
        Map<String, Object> res = kb.search("票款对付DVP和纯票过户FOP清算排队结果通知", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits)
            .extracting(h -> String.valueOf(h.get("docId")))
            .contains("spec/clearing");
    }

    @Test
    @SuppressWarnings("unchecked")
    void header191ByteAndXmlBomQueryHitsOverviewSpec() {
        Map<String, Object> res = kb.search("191字节定长报头SHA256校验和XML不能带BOM", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits.subList(0, Math.min(4, hits.size())))
            .extracting(h -> String.valueOf(h.get("docId")))
            .anyMatch(d -> "spec/overview".equals(d) || "guide/knowledge-map".equals(d));
    }

    @Test
    @SuppressWarnings("unchecked")
    void exactXmlTagAndCodeQueryRemainsSharp() {
        Map<String, Object> res = kb.search("CIM.031.001 贸易信息登记", "CORE", null, 8);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) res.get("hits");
        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).get("docId")).isIn("spec/common", "appendix/1-messages");
    }
}
