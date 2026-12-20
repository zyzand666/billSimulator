package com.finance.billsim.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class OutboxDispatcherTest {
    private static final Long OUTBOX_ID = 42L;
    private static final Long MESSAGE_ID = 99L;

    @Mock
    private OutboxMapper outboxMapper;

    @Mock
    private DownlinkMapper downlinkMapper;

    @Mock
    private MessageMapper messageMapper;

    @Mock
    private RestTemplate restTemplate;

    private OutboxDispatcher dispatcher;
    private OutboxRecord outbox;

    @BeforeEach
    void setUp() {
        SimulatorProperties properties = new SimulatorProperties();
        properties.setOutboxBatchSize(20);
        dispatcher = new OutboxDispatcher(
            outboxMapper,
            downlinkMapper,
            messageMapper,
            restTemplate,
            properties,
            Clock.systemDefaultZone()
        );

        outbox = new OutboxRecord();
        outbox.setId(OUTBOX_ID);
        outbox.setMessageInstanceId(MESSAGE_ID);
        outbox.setEndpointUrl("http://ticket-system/downlink");
        outbox.setRetryCount(0);
        outbox.setMaxRetryCount(5);

        MessagePayloadRecord payload = new MessagePayloadRecord();
        payload.setMessageInstanceId(MESSAGE_ID);
        payload.setRawTransportBytes(new byte[] {1, 2, 3});

        when(outboxMapper.findDue(any(LocalDateTime.class), eq(20)))
            .thenReturn(Collections.singletonList(outbox));
        when(outboxMapper.claim(
            eq(OUTBOX_ID),
            anyString(),
            any(LocalDateTime.class),
            any(LocalDateTime.class)
        )).thenReturn(1);
        when(outboxMapper.countOwnedClaim(
            eq(OUTBOX_ID),
            anyString(),
            any(LocalDateTime.class)
        )).thenReturn(1);
        org.mockito.Mockito.lenient().when(messageMapper.findPayload(MESSAGE_ID)).thenReturn(payload);
    }

    @Test
    void marksSentForEverySuccessful2xxResponse() {
        when(restTemplate.postForEntity(
            anyString(),
            any(HttpEntity.class),
            eq(String.class)
        )).thenReturn(
            ResponseEntity.ok("received"),
            new ResponseEntity<>("created", HttpStatus.CREATED),
            new ResponseEntity<>("accepted", HttpStatus.ACCEPTED),
            new ResponseEntity<>(HttpStatus.NO_CONTENT)
        );

        for (int attempt = 0; attempt < 4; attempt++) {
            dispatcher.dispatch();
        }

        verify(outboxMapper, times(4))
            .markSentOwned(eq(OUTBOX_ID), anyString(), any(LocalDateTime.class));
        verify(outboxMapper, never()).markFailedOwned(
            anyLong(),
            anyString(),
            anyString(),
            anyString(),
            any(LocalDateTime.class)
        );
    }

    @Test
    void marksFailedWhenDownstreamReturnsRedirectStatus() {
        when(restTemplate.postForEntity(
            anyString(),
            any(HttpEntity.class),
            eq(String.class)
        )).thenReturn(new ResponseEntity<>("redirect", HttpStatus.FOUND));

        dispatcher.dispatch();

        verify(outboxMapper, never())
            .markSentOwned(anyLong(), anyString(), any(LocalDateTime.class));
        verify(outboxMapper).markFailedOwned(
            eq(OUTBOX_ID),
            anyString(),
            eq("HTTP_302"),
            contains("仅 HTTP 2xx 视为发送成功"),
            any(LocalDateTime.class)
        );
        verify(outboxMapper, never()).markRetryOwned(
            anyLong(),
            anyString(),
            org.mockito.ArgumentMatchers.anyInt(),
            any(LocalDateTime.class),
            anyString(),
            anyString(),
            any(LocalDateTime.class)
        );
    }

    @Test
    void retriesServiceUnavailableWithBackoff() {
        when(restTemplate.postForEntity(
            anyString(),
            any(HttpEntity.class),
            eq(String.class)
        )).thenThrow(new RestClientResponseException(
            "downstream unavailable",
            503,
            "Service Unavailable",
            HttpHeaders.EMPTY,
            "unavailable".getBytes(StandardCharsets.UTF_8),
            StandardCharsets.UTF_8
        ));

        dispatcher.dispatch();

        verify(outboxMapper, never())
            .markSentOwned(anyLong(), anyString(), any(LocalDateTime.class));
        verify(outboxMapper).markRetryOwned(
            eq(OUTBOX_ID),
            anyString(),
            eq(1),
            any(LocalDateTime.class),
            eq("HTTP_503"),
            contains("downstream unavailable"),
            any(LocalDateTime.class)
        );
        verify(outboxMapper, never()).markFailedOwned(
            anyLong(),
            anyString(),
            anyString(),
            anyString(),
            any(LocalDateTime.class)
        );
    }

    @Test
    void doesNotRetryClientRejection() {
        when(restTemplate.postForEntity(
            anyString(),
            any(HttpEntity.class),
            eq(String.class)
        )).thenThrow(new RestClientResponseException(
            "bad request",
            400,
            "Bad Request",
            HttpHeaders.EMPTY,
            "bad".getBytes(StandardCharsets.UTF_8),
            StandardCharsets.UTF_8
        ));

        dispatcher.dispatch();

        verify(outboxMapper).markFailedOwned(
            eq(OUTBOX_ID),
            anyString(),
            eq("HTTP_400"),
            contains("bad request"),
            any(LocalDateTime.class)
        );
        verify(outboxMapper, never()).markRetryOwned(
            anyLong(),
            anyString(),
            org.mockito.ArgumentMatchers.anyInt(),
            any(LocalDateTime.class),
            anyString(),
            anyString(),
            any(LocalDateTime.class)
        );
    }

    @Test
    void prefersReceiverChannelCodeOverParticipantCodeWhenResolvingLiveEndpoint() {
        DownlinkEndpointPolicy endpointPolicy = org.mockito.Mockito.mock(DownlinkEndpointPolicy.class);
        SimulatorProperties properties = new SimulatorProperties();
        properties.setOutboxBatchSize(20);
        OutboxDispatcher policyDispatcher = new OutboxDispatcher(
            outboxMapper,
            downlinkMapper,
            messageMapper,
            restTemplate,
            properties,
            endpointPolicy,
            Clock.systemDefaultZone()
        );
        outbox.setTargetParticipantCode("123456001");
        outbox.setReceiverChannelCode("123456");
        outbox.setEndpointUrl("http://old-default/downlink");
        when(endpointPolicy.resolveEndpoint("123456")).thenReturn("http://127.0.0.1:19200/ch-123456");
        when(restTemplate.postForEntity(
            eq("http://127.0.0.1:19200/ch-123456"),
            any(HttpEntity.class),
            eq(String.class)
        )).thenReturn(ResponseEntity.ok("ACK"));

        policyDispatcher.dispatch();

        verify(outboxMapper).updateEndpointUrl(
            eq(OUTBOX_ID),
            eq("http://127.0.0.1:19200/ch-123456"),
            any(LocalDateTime.class)
        );
        verify(outboxMapper).markSentOwned(eq(OUTBOX_ID), anyString(), any(LocalDateTime.class));
    }

    @Test
    void failsWithoutStaleFallbackWhenLiveEndpointCleared() {
        DownlinkEndpointPolicy endpointPolicy = org.mockito.Mockito.mock(DownlinkEndpointPolicy.class);
        SimulatorProperties properties = new SimulatorProperties();
        properties.setOutboxBatchSize(20);
        OutboxDispatcher policyDispatcher = new OutboxDispatcher(
            outboxMapper,
            downlinkMapper,
            messageMapper,
            restTemplate,
            properties,
            endpointPolicy,
            Clock.systemDefaultZone()
        );
        outbox.setTargetParticipantCode("109966");
        outbox.setReceiverChannelCode("109966");
        outbox.setEndpointUrl("http://stale-endpoint/downlink");
        when(endpointPolicy.resolveEndpoint("109966")).thenReturn("");

        policyDispatcher.dispatch();

        verify(restTemplate, never()).postForEntity(
            anyString(),
            any(HttpEntity.class),
            eq(String.class)
        );
        verify(outboxMapper).updateEndpointUrl(
            eq(OUTBOX_ID),
            eq(""),
            any(LocalDateTime.class)
        );
        verify(outboxMapper).markFailedOwned(
            eq(OUTBOX_ID),
            anyString(),
            eq("DOWNLINK_ENDPOINT_NOT_CONFIGURED"),
            anyString(),
            any(LocalDateTime.class)
        );
    }

    @Test
    void usesTargetParticipantCodeForBroadcastFanoutWhenHeaderReceiverIs999999() {
        DownlinkEndpointPolicy endpointPolicy = org.mockito.Mockito.mock(DownlinkEndpointPolicy.class);
        SimulatorProperties properties = new SimulatorProperties();
        properties.setOutboxBatchSize(20);
        OutboxDispatcher policyDispatcher = new OutboxDispatcher(
            outboxMapper,
            downlinkMapper,
            messageMapper,
            restTemplate,
            properties,
            endpointPolicy,
            Clock.systemDefaultZone()
        );
        outbox.setTargetParticipantCode("109966");
        outbox.setReceiverChannelCode("999999");
        outbox.setEndpointUrl("http://old-default/downlink");
        when(endpointPolicy.resolveEndpoint("109966"))
            .thenReturn("http://127.0.0.1:19200/ch-109966");
        when(restTemplate.postForEntity(
            eq("http://127.0.0.1:19200/ch-109966"),
            any(HttpEntity.class),
            eq(String.class)
        )).thenReturn(ResponseEntity.ok("ACK"));

        policyDispatcher.dispatch();

        verify(endpointPolicy).resolveEndpoint("109966");
        verify(endpointPolicy, never()).resolveEndpoint("999999");
        verify(outboxMapper).updateEndpointUrl(
            eq(OUTBOX_ID),
            eq("http://127.0.0.1:19200/ch-109966"),
            any(LocalDateTime.class)
        );
        verify(outboxMapper).markSentOwned(eq(OUTBOX_ID), anyString(), any(LocalDateTime.class));
    }
}
