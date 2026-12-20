package com.finance.billsim.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.RuntimeParameterRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.RuntimeParameterMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

class DownlinkEndpointPolicyTest {
    private Map<String, String> db;
    private RuntimeParameterMapper parameterMapper;
    private RuntimeParameterStore store;
    private SimulatorProperties properties;
    private BusinessSubjectMapper subjectMapper;
    private DownlinkEndpointPolicy policy;

    @BeforeEach
    void setUp() {
        db = new TreeMap<String, String>();
        parameterMapper = mock(RuntimeParameterMapper.class);
        when(parameterMapper.findByKey(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            String value = db.get(key);
            if (value == null) {
                return null;
            }
            RuntimeParameterRecord record = new RuntimeParameterRecord();
            record.setParamKey(key);
            record.setParamValue(value);
            return record;
        });
        when(parameterMapper.findByKeyPrefix(anyString())).thenAnswer(invocation -> {
            String prefix = invocation.getArgument(0);
            List<RuntimeParameterRecord> matched = new ArrayList<RuntimeParameterRecord>();
            for (Map.Entry<String, String> entry : db.entrySet()) {
                if (entry.getKey().startsWith(prefix)) {
                    RuntimeParameterRecord record = new RuntimeParameterRecord();
                    record.setParamKey(entry.getKey());
                    record.setParamValue(entry.getValue());
                    matched.add(record);
                }
            }
            return matched;
        });
        when(parameterMapper.updateValue(anyString(), anyString(), any(LocalDateTime.class)))
            .thenAnswer(invocation -> {
                String key = invocation.getArgument(0);
                String value = invocation.getArgument(1);
                if (value == null || value.isEmpty()) {
                    throw new IllegalStateException("DM8 NOT NULL constraint violation on empty PARAM_VALUE");
                }
                if (!db.containsKey(key)) {
                    return 0;
                }
                db.put(key, value);
                return 1;
            });
        doAnswer(invocation -> {
            RuntimeParameterRecord record = invocation.getArgument(0);
            if (record.getParamValue() == null || record.getParamValue().isEmpty()) {
                throw new IllegalStateException("DM8 NOT NULL constraint violation on empty PARAM_VALUE");
            }
            if (record.getParamValue().length() > 500) {
                throw new IllegalStateException("VARCHAR(500) overflow");
            }
            db.put(record.getParamKey(), record.getParamValue());
            return null;
        }).when(parameterMapper).insert(any(RuntimeParameterRecord.class));
        when(parameterMapper.deleteByKey(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            return db.remove(key) != null ? 1 : 0;
        });

        store = new RuntimeParameterStore(parameterMapper, Clock.systemDefaultZone());
        properties = new SimulatorProperties();
        properties.setDownlinkEndpointUrl("http://127.0.0.1:18088/startup");
        subjectMapper = mock(BusinessSubjectMapper.class);
        policy = new DownlinkEndpointPolicy(
            store,
            properties,
            subjectMapper,
            mock(RestTemplate.class),
            new ObjectMapper()
        );
    }

    @Test
    void clearingDefaultDeletesParameterInsteadOfWritingEmptyString() {
        policy.updateDefaultEndpoint("http://127.0.0.1:19101/runtime-default");
        assertEquals("http://127.0.0.1:19101/runtime-default", policy.effectiveDefaultUrl());
        assertTrue(db.containsKey(DownlinkEndpointPolicy.KEY_DEFAULT_URL));

        Map<String, Object> snapshot = policy.updateDefaultEndpoint("");
        assertFalse(db.containsKey(DownlinkEndpointPolicy.KEY_DEFAULT_URL));
        assertEquals("", snapshot.get("runtimeDefaultUrl"));
        assertEquals("http://127.0.0.1:18088/startup", snapshot.get("effectiveDefaultUrl"));
    }

    @Test
    void storesEachChannelUnderIndependentKeyWithoutVarchar500Ceiling() {
        for (int i = 0; i < 15; i++) {
            String channel = String.format("1099%02d", i);
            String url = "http://10.20.30." + (10 + i) + ":18080/cpes/downlink/channel/" + channel;
            policy.putChannelEndpoint(channel, url);
        }

        Map<String, String> all = policy.channelEndpoints();
        assertEquals(15, all.size());
        assertFalse(db.containsKey(DownlinkEndpointPolicy.KEY_CHANNEL_URLS));
        assertEquals(
            "http://10.20.30.24:18080/cpes/downlink/channel/109914",
            policy.resolveEndpoint("109914")
        );

        policy.removeChannelEndpoint("109914");
        assertEquals(14, policy.channelEndpoints().size());
        assertEquals("http://127.0.0.1:18088/startup", policy.resolveEndpoint("109914"));
    }

    @Test
    void migratesLegacyJsonChannelMapOnWriteAndRemove() {
        db.put(
            DownlinkEndpointPolicy.KEY_CHANNEL_URLS,
            "{\"100000\":\"http://127.0.0.1:19001/a\",\"109966\":\"http://127.0.0.1:19002/b\"}"
        );
        assertEquals("http://127.0.0.1:19001/a", policy.resolveEndpoint("100000"));
        assertEquals("http://127.0.0.1:19002/b", policy.resolveEndpoint("109966"));

        policy.putChannelEndpoint("109977", "http://127.0.0.1:19003/c");
        assertFalse(db.containsKey(DownlinkEndpointPolicy.KEY_CHANNEL_URLS));
        assertEquals("http://127.0.0.1:19001/a", policy.resolveEndpoint("100000"));
        assertEquals("http://127.0.0.1:19002/b", policy.resolveEndpoint("109966"));
        assertEquals("http://127.0.0.1:19003/c", policy.resolveEndpoint("109977"));

        policy.removeChannelEndpoint("100000");
        assertEquals("http://127.0.0.1:18088/startup", policy.resolveEndpoint("100000"));
    }

    @Test
    void resolvesHotConfiguredEndpointWhenStartupDefaultIsBlank() {
        properties.setDownlinkEndpointUrl("");
        assertFalse(policy.hasAnyEndpointConfigured());
        assertFalse(policy.hasEndpointFor("109966"));

        policy.putChannelEndpoint("109966", "http://127.0.0.1:19102/ch-109966");
        assertTrue(policy.hasAnyEndpointConfigured());
        assertTrue(policy.hasEndpointFor("109966"));
        assertFalse(policy.hasEndpointFor("109977"));

        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setParticipantCode("109966001");
        branch.setBusinessChannelCode("109966");
        when(subjectMapper.findBranchByParticipantCode("109966001")).thenReturn(branch);
        assertEquals("http://127.0.0.1:19102/ch-109966", policy.resolveEndpoint("109966001"));
        assertTrue(policy.hasEndpointFor("109966001"));
    }
}
