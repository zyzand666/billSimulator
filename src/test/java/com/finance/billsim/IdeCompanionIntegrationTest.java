package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * IntelliJ IDEA 联调插件服务端配套接口集成测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
class IdeCompanionIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void dictionaryEndpointReturnsMessagesCodesTagsAndErrorGuides() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/ide/dictionary"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode root = objectMapper.readTree(
            result.getResponse().getContentAsString(StandardCharsets.UTF_8)
        );
        assertThat(root.path("version").asText()).isNotBlank();
        assertThat(root.path("messages").size()).isGreaterThanOrEqualTo(50);
        assertThat(root.path("codes").has("SU00")).isTrue();
        assertThat(root.path("codes").has("TDD01")).isTrue();
        assertThat(root.path("xmlTags").path("BnedMtmrk").asText()).contains("不得转让");
        assertThat(root.path("errorCodes").has("DVP_ON_HOLIDAY")).isTrue();
    }

    @Test
    void sampleEndpointNormalizesLooseCodeAndGeneratesXsdValidXml() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/ide/messages/nes006/sample"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode root = objectMapper.readTree(
            result.getResponse().getContentAsString(StandardCharsets.UTF_8)
        );
        assertThat(root.path("messageCode").asText()).isEqualTo("NES.006.001");
        assertThat(root.path("direction").asText()).isEqualTo("U");
        assertThat(root.path("xsdValid").asBoolean()).isTrue();
        assertThat(root.path("compactXml").asText())
            .startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document>");
        assertThat(root.path("fields").size()).isGreaterThan(5);
    }

    @Test
    void statelessValidateXmlPassesValidSampleAndDetectsBomWithoutPersistingMessages() throws Exception {
        long countBefore = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message",
            Long.class
        );

        MvcResult sampleResult = mockMvc.perform(get("/api/ide/messages/NES.006.001/sample"))
            .andExpect(status().isOk())
            .andReturn();
        String validXml = objectMapper.readTree(sampleResult.getResponse().getContentAsString())
            .path("compactXml")
            .asText();

        Map<String, String> okBody = new LinkedHashMap<String, String>();
        okBody.put("payload", validXml);
        okBody.put("messageCode", "nes_006");
        okBody.put("direction", "U");
        MvcResult okResult = mockMvc.perform(
            post("/api/ide/validate-xml")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(okBody))
        ).andExpect(status().isOk()).andReturn();
        JsonNode okNode = objectMapper.readTree(okResult.getResponse().getContentAsString());
        assertThat(okNode.path("valid").asBoolean()).isTrue();
        assertThat(okNode.path("prologValid").asBoolean()).isTrue();
        assertThat(okNode.path("messageCode").asText()).isEqualTo("NES.006.001");
        assertThat(okNode.path("sha256").asText()).hasSize(64);

        // 注入 UTF-8 BOM 字节验证体检能够准确报出 XML_BOM_INVALID
        byte[] xmlBytes = validXml.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[xmlBytes.length + 3];
        withBom[0] = (byte) 0xef;
        withBom[1] = (byte) 0xbb;
        withBom[2] = (byte) 0xbf;
        System.arraycopy(xmlBytes, 0, withBom, 3, xmlBytes.length);

        Map<String, String> bomBody = new LinkedHashMap<String, String>();
        bomBody.put("rawBase64", Base64.getEncoder().encodeToString(withBom));
        bomBody.put("messageCode", "NES.006.001");
        bomBody.put("direction", "U");
        MvcResult bomResult = mockMvc.perform(
            post("/api/ide/validate-xml")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(bomBody))
        ).andExpect(status().isOk()).andReturn();
        JsonNode bomNode = objectMapper.readTree(bomResult.getResponse().getContentAsString());
        assertThat(bomNode.path("valid").asBoolean()).isFalse();
        assertThat(bomNode.path("prologValid").asBoolean()).isFalse();
        assertThat(bomNode.path("issues").toString()).contains("XML_BOM_INVALID");

        // 确认全程无状态，未向报文表写入任何记录
        long countAfter = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message",
            Long.class
        );
        assertThat(countAfter).isEqualTo(countBefore);
    }

    @Test
    void environmentChangesPublishEventsToRecentEndpointWithChannelFiltering() throws Exception {
        mockMvc.perform(
            post("/api/config/inbound-validation")
                .param("validateMessageLength", "true")
        ).andExpect(status().isOk());

        Map<String, String> endpointBody = new LinkedHashMap<String, String>();
        endpointBody.put("endpointUrl", "http://127.0.0.1:18080/downlink");
        mockMvc.perform(
            put("/api/downlinks/endpoints/channels/100596")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(endpointBody))
        ).andExpect(status().isOk());

        MvcResult chAResult = mockMvc.perform(
            get("/api/ide/events/recent").param("channelCode", "100596")
        ).andExpect(status().isOk()).andReturn();
        String chAJson = chAResult.getResponse().getContentAsString();
        assertThat(chAJson).contains("GATE_CHANGED");
        assertThat(chAJson).contains("CHANNEL_ENDPOINT_CHANGED");

        MvcResult otherChannelResult = mockMvc.perform(
            get("/api/ide/events/recent").param("channelCode", "999888")
        ).andExpect(status().isOk()).andReturn();
        String otherJson = otherChannelResult.getResponse().getContentAsString();
        assertThat(otherJson).contains("GATE_CHANGED");
        assertThat(otherJson).doesNotContain("CHANNEL_ENDPOINT_CHANGED");
    }

    @Test
    void triggerSampleDownlinkSignsAndEnqueuesOutboxForExternalChannel() throws Exception {
        Map<String, String> endpointBody = new LinkedHashMap<String, String>();
        endpointBody.put("endpointUrl", "http://127.0.0.1:18080/downlink");
        mockMvc.perform(
            put("/api/downlinks/endpoints/channels/100000")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(endpointBody))
        ).andExpect(status().isOk());

        Map<String, String> req = new LinkedHashMap<String, String>();
        req.put("messageCode", "cim004");
        req.put("targetChannelCode", "100000");
        MvcResult res = mockMvc.perform(
            post("/api/ide/downlinks/trigger-sample")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req))
        ).andExpect(status().isOk()).andReturn();
        JsonNode node = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(node.path("messageCode").asText()).isEqualTo("CIM.004.002");
        assertThat(node.path("messageId").asText()).hasSize(33);
        assertThat(node.path("targetChannelCode").asText()).isEqualTo("100000");
        assertThat(node.path("outboxId").asLong()).isGreaterThan(0L);
    }

    @Test
    void pluginRepositoryServesValidXmlAndRejectsMissingZip() throws Exception {
        mockMvc.perform(get("/idea-plugin/updatePlugins.xml"))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("<plugins>")));

        mockMvc.perform(get("/idea-plugin/non-existent-1.0.0.zip"))
            .andExpect(status().isNotFound());
    }
}
