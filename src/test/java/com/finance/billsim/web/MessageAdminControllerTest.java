package com.finance.billsim.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.catalog.MessageCatalogService;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ProtocolFailureSummary;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.ProtocolFailureReprocessService;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MessageAdminControllerTest {

    @Test
    @SuppressWarnings("unchecked")
    void messageCodeOptionsMergeExistingMessagesWithRegisteredCatalog() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(messageMapper.countMatching(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(0L);
        when(messageMapper.findDistinctMessageCodes())
            .thenReturn(Arrays.asList("NES.001.001", "CIM.001.002"));
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null
        );
        Iterable<String> messageCodes =
            (Iterable<String>) page.get("messageCodes");

        assertThat(messageCodes).contains(
            "CIM.018.001",
            "CIM.019.001",
            "NES.001.001"
        );
    }

    /**
     * 渠道、方向、状态和日期条件必须原样传到 Mapper，并完成大小写与日期换算。
     *
     * <p>方向按大写规范为 `U`，状态按大写规范为 `COMPLETED`，`timeTo` 的截止日期换算成
     * 次日 00:00:00（不含），从而包含截止日期当天。Mockito 的精确参数匹配同时充当断言：
     * 参数不一致时 Mapper 返回 `null`，`total` 拆箱会直接让用例失败。
     */
    @Test
    void messagePagePassesNormalizedDeliveryFiltersToMapper() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(messageMapper.countMatching(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "100596",
            "U",
            "COMPLETED",
            LocalDateTime.of(2026, 11, 1, 0, 0),
            LocalDateTime.of(2026, 11, 21, 0, 0)
        )).thenReturn(0L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "100596",
            "u",
            "completed",
            "2026-11-01",
            "2026-11-20",
            null
        );

        verify(messageMapper).countMatching(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "100596",
            "U",
            "COMPLETED",
            LocalDateTime.of(2026, 11, 1, 0, 0),
            LocalDateTime.of(2026, 11, 21, 0, 0)
        );
        assertThat(page.get("total")).isEqualTo(0L);
    }

    /**
     * 非法方向和非法日期按“未筛选”处理，避免静默返回空列表。
     *
     * <p>未知方向被丢弃为空串，非法日期被解析为 `null`；Mapper 收到的仍是空条件，
     * 与用户未填写这些条件时的查询一致。
     */
    @Test
    void messagePageIgnoresUnknownDirectionAndInvalidDate() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(messageMapper.countMatching(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(0L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "X",
            "",
            "not-a-date",
            "",
            null
        );

        verify(messageMapper).countMatching(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        );
        assertThat(page.get("total")).isEqualTo(0L);
    }

    /**
     * 协议异常分页接口必须规范化阶段、补收状态、关键词、渠道和日期条件，并返回汇总计数。
     */
    @Test
    void protocolFailurePageNormalizesFiltersAndReturnsSummary() {
        SimulationMapper simulationMapper = mock(SimulationMapper.class);
        ProtocolFailureSummary summary = new ProtocolFailureSummary();
        summary.setTotal(5L);
        summary.setUnresolved(2L);
        summary.setXsd(3L);
        when(simulationMapper.countProtocolFailures(
            "NES.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "XSD",
            "UNRESOLVED",
            "长度",
            "100596",
            LocalDateTime.of(2026, 11, 1, 0, 0),
            LocalDateTime.of(2026, 11, 21, 0, 0)
        )).thenReturn(0L);
        when(simulationMapper.summarizeProtocolFailures(
            "NES.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "长度",
            "100596",
            LocalDateTime.of(2026, 11, 1, 0, 0),
            LocalDateTime.of(2026, 11, 21, 0, 0)
        )).thenReturn(summary);
        MessageAdminController controller = new MessageAdminController(
            mock(MessageMapper.class),
            simulationMapper,
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.protocolFailurePage(
            0,
            20,
            " NES.001 ",
            "",
            "",
            null,
            null,
            "",
            "",
            "xsd",
            "unresolved",
            " 长度 ",
            " 100596 ",
            "2026-11-01",
            "2026-11-20"
        );

        assertThat(page.get("total")).isEqualTo(0L);
        assertThat(page.get("summary")).isSameAs(summary);
    }

    /**
     * 非法阶段、非法补收状态和非法日期在协议异常分页中应按未筛选处理。
     */
    @Test
    void protocolFailurePageIgnoresUnknownStageAndStatus() {
        SimulationMapper simulationMapper = mock(SimulationMapper.class);
        when(simulationMapper.countProtocolFailures(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(0L);
        MessageAdminController controller = new MessageAdminController(
            mock(MessageMapper.class),
            simulationMapper,
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.protocolFailurePage(
            0,
            20,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "BOGUS",
            "UNKNOWN",
            "",
            "",
            "bad-date",
            "bad-date"
        );

        verify(simulationMapper).countProtocolFailures(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        );
        assertThat(page.get("summary")).isInstanceOf(ProtocolFailureSummary.class);
    }

    /**
     * 无点号报文编号（如 NES001、cim001002）在报文查询中应自动规范为带点号片段再传入 Mapper。
     */
    @Test
    void messagePageNormalizesDotlessMessageCodes() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(messageMapper.countMatching(
            "NES.001",
            "CIM.001.002",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(0L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            " nes001 ",
            "cim001002",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null
        );

        verify(messageMapper).countMatching(
            "NES.001",
            "CIM.001.002",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        );
        assertThat(page.get("total")).isEqualTo(0L);
    }

    /**
     * 跨页跳转传入 focusMessageId 时，必须在保持当前筛选条件下计算目标报文所在页码。
     */
    @Test
    void messagePageResolvesFocusMessagePageWithinCurrentFilters() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(messageMapper.countMatching(
            "NES.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(50L);
        when(messageMapper.countMatchingById(
            88L,
            "NES.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(1L);
        when(messageMapper.countMatchingBefore(
            88L,
            "NES.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(42L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "NES001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            88L
        );

        assertThat(page.get("focusMessageId")).isEqualTo(88L);
        assertThat(page.get("focusMessageFound")).isEqualTo(true);
        assertThat(page.get("focusMessagePage")).isEqualTo(2);
    }

    /**
     * 按原消息 ID（33 位业务消息标识）跳转定位时，应解析目标报文主键并计算其所在页码。
     */
    @Test
    void messagePageResolvesFocusBusinessMessageIdWithinCurrentFilters() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        MessageRecord original = new MessageRecord();
        original.setId(64L);
        original.setMessageId("100596202611010000000000000000001");
        when(messageMapper.findByMessageId("100596202611010000000000000000001"))
            .thenReturn(original);
        when(messageMapper.countMatching(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(60L);
        when(messageMapper.countMatchingById(
            64L,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(1L);
        when(messageMapper.countMatchingBefore(
            64L,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(25L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            " 100596202611010000000000000000001 "
        );

        assertThat(page.get("focusMessageId")).isEqualTo(64L);
        assertThat(page.get("focusMessageFound")).isEqualTo(true);
        assertThat(page.get("focusMessagePage")).isEqualTo(1);
    }

    /**
     * 原报文在库中存在但被当前筛选排除时，应回填其主键并标记 focusMessageFound=false，
     * 供前端识别“存在但被筛选排除”进而清空筛选重试。
     */
    @Test
    void messagePageReturnsResolvedIdWhenExcludedByCurrentFilters() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        MessageRecord original = new MessageRecord();
        original.setId(64L);
        when(messageMapper.findByMessageId("100596202611010000000000000000001"))
            .thenReturn(original);
        when(messageMapper.countMatching(
            "CIM.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(10L);
        when(messageMapper.countMatchingById(
            64L,
            "CIM.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(0L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "CIM001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            "100596202611010000000000000000001"
        );

        assertThat(page.get("focusMessageId")).isEqualTo(64L);
        assertThat(page.get("focusMessageFound")).isEqualTo(false);
        assertThat(page.get("focusMessagePage")).isEqualTo(0);
    }

    /**
     * 原消息 ID 在数据库中不存在时，focusMessageId 应为 null 且 focusMessageFound=false，
     * 避免前端误清空用户当前筛选条件。
     */
    @Test
    void messagePageReturnsNullFocusIdWhenBusinessMessageDoesNotExist() {
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(messageMapper.findByMessageId("999999202611010000000000000000000"))
            .thenReturn(null);
        when(messageMapper.countMatching(
            "CIM.001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).thenReturn(10L);
        MessageAdminController controller = new MessageAdminController(
            messageMapper,
            mock(SimulationMapper.class),
            mock(ProtocolFailureReprocessService.class),
            new MessageCatalogService()
        );

        Map<String, Object> page = controller.messagePage(
            0,
            20,
            "CIM001",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            "999999202611010000000000000000000"
        );

        assertThat(page.get("focusMessageId")).isNull();
        assertThat(page.get("focusMessageFound")).isEqualTo(false);
        assertThat(page.get("focusMessagePage")).isEqualTo(0);
    }
}
