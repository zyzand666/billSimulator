package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-achievements;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class AchievementIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 清理成就档案和徽章，保证每个用例从空数据开始。
     *
     * <p>实现要点：先删徽章再删档案，避免外键约束阻止清理。
     */
    @BeforeEach
    void resetAchievements() {
        jdbcTemplate.update("DELETE FROM sim_achievement_badge");
        jdbcTemplate.update("DELETE FROM sim_achievement_profile");
        jdbcTemplate.update("DELETE FROM sim_dev_workstation");
    }

    @Test
    void keepsAchievementsPerWorkstationAndRetainsEarliestTimestamp() throws Exception {
        Map<String, String> initial = new LinkedHashMap<String, String>();
        initial.put("first-business", "2026-11-21T10:00:00");
        initial.put("message-collector", "2026-11-21T10:05:00");

        Map<String, Object> first = sync("10.20.1.10", initial);
        assertThat(first).containsEntry("clientIp", "10.20.1.10");
        assertThat(badges(first))
            .containsEntry("first-business", "2026-11-21T10:00")
            .containsEntry("message-collector", "2026-11-21T10:05");

        Map<String, String> later = Collections.singletonMap(
            "first-business",
            "2026-11-21T12:00:00"
        );
        assertThat(badges(sync("10.20.1.10", later)))
            .containsEntry("first-business", "2026-11-21T10:00");

        Map<String, String> earlier = Collections.singletonMap(
            "first-business",
            "2026-11-21T09:00:00"
        );
        assertThat(badges(sync("10.20.1.10", earlier)))
            .containsEntry("first-business", "2026-11-21T09:00");

        assertThat(badges(load("10.20.1.10")))
            .containsEntry("first-business", "2026-11-21T09:00")
            .containsEntry("message-collector", "2026-11-21T10:05");
        assertThat(badges(load("10.20.1.11"))).isEmpty();
    }

    @Test
    void treatsIpv4MappedAddressAsTheSameWorkstation() throws Exception {
        Map<String, String> badge = Collections.singletonMap(
            "night-owl",
            "2026-11-21T23:30:00"
        );
        Map<String, Object> synced = sync("::ffff:10.20.1.12", badge);

        assertThat(synced).containsEntry("clientIp", "10.20.1.12");
        assertThat(badges(load("10.20.1.12")))
            .containsEntry("night-owl", "2026-11-21T23:30");
    }

    @Test
    void resetOnlyClearsTheCurrentWorkstation() throws Exception {
        sync(
            "10.20.1.20",
            Collections.singletonMap("first-issue", "2026-11-21T11:00:00")
        );
        sync(
            "10.20.1.21",
            Collections.singletonMap("first-issue", "2026-11-21T11:10:00")
        );

        assertThat(badges(reset("10.20.1.20"))).isEmpty();
        assertThat(badges(load("10.20.1.20"))).isEmpty();
        assertThat(badges(load("10.20.1.21")))
            .containsEntry("first-issue", "2026-11-21T11:10");
    }

    @Test
    @SuppressWarnings("unchecked")
    void syncMergesProgressSetsAndUnlockContextsAndResetClearsThem() throws Exception {
        Map<String, Object> payload1 = new LinkedHashMap<String, Object>();
        payload1.put("badges", Collections.singletonMap("key-rotator", "2026-12-01T10:00:00"));
        payload1.put("contexts", Collections.singletonMap("key-rotator", "渠道 100596 · PKM.003 v2 轮换"));
        Map<String, Object> progress1 = new LinkedHashMap<String, Object>();
        progress1.put("ccm-collector", java.util.Arrays.asList("CCM001", "CCM013"));
        payload1.put("progress", progress1);

        Map<String, Object> first = performJson(
            post("/api/achievements/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload1)),
            "10.20.1.30"
        );
        assertThat((Map<String, String>) first.get("contexts"))
            .containsEntry("key-rotator", "渠道 100596 · PKM.003 v2 轮换");
        assertThat(((Map<String, java.util.List<String>>) first.get("progress")).get("ccm-collector"))
            .containsExactly("CCM001", "CCM013");

        Map<String, Object> payload2 = new LinkedHashMap<String, Object>();
        payload2.put("badges", Collections.emptyMap());
        Map<String, Object> progress2 = new LinkedHashMap<String, Object>();
        progress2.put("ccm-collector", java.util.Arrays.asList("CCM013", "CCM002", "CCM007"));
        payload2.put("progress", progress2);

        Map<String, Object> merged = performJson(
            post("/api/achievements/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload2)),
            "10.20.1.30"
        );
        assertThat(((Map<String, java.util.List<String>>) merged.get("progress")).get("ccm-collector"))
            .containsExactly("CCM001", "CCM002", "CCM007", "CCM013");

        Map<String, Object> afterReset = reset("10.20.1.30");
        assertThat(badges(afterReset)).isEmpty();
        assertThat((Map<String, Object>) afterReset.get("progress")).isEmpty();
        assertThat((Map<String, Object>) load("10.20.1.30").get("progress")).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void leaderboardReturnsTopFiveOrderedByUnlockedCountAndEarliestCompletion() throws Exception {
        // 构造 6 个工位，其中 .12 和 .13 同为 2 枚，但 .12 达成更早应排在前面
        Map<String, String> ip11 = new LinkedHashMap<String, String>();
        ip11.put("first-business", "2026-12-01T09:00:00");
        ip11.put("first-issue", "2026-12-01T09:05:00");
        ip11.put("three-in-one", "2026-12-01T09:10:00");
        ip11.put("split-master", "2026-12-01T09:15:00");
        sync("10.20.1.11", ip11);

        Map<String, String> ip12 = new LinkedHashMap<String, String>();
        ip12.put("first-business", "2026-12-01T08:00:00");
        ip12.put("first-issue", "2026-12-01T08:05:00");
        sync("10.20.1.12", ip12);

        Map<String, String> ip13 = new LinkedHashMap<String, String>();
        ip13.put("first-business", "2026-12-01T10:00:00");
        ip13.put("first-issue", "2026-12-01T10:10:00");
        sync("10.20.1.13", ip13);

        Map<String, String> ip14 = new LinkedHashMap<String, String>();
        ip14.put("first-business", "2026-12-01T09:00:00");
        ip14.put("first-issue", "2026-12-01T09:01:00");
        ip14.put("three-in-one", "2026-12-01T09:02:00");
        sync("10.20.1.14", ip14);

        sync("10.20.1.15", Collections.singletonMap("first-business", "2026-12-01T07:00:00"));
        sync("10.20.1.16", Collections.singletonMap("first-business", "2026-12-01T12:00:00"));

        // 榜内工位（第 3 名 .12）视角
        Map<String, Object> inTopBoard = performJson(get("/api/achievements/leaderboard"), "10.20.1.12");
        assertThat(inTopBoard.get("totalRanked")).isEqualTo(6);
        assertThat(inTopBoard.get("inTop")).isEqualTo(true);
        java.util.List<Map<String, Object>> top = (java.util.List<Map<String, Object>>) inTopBoard.get("top");
        assertThat(top).hasSize(5);
        assertThat(top.get(0)).containsEntry("rank", 1).containsEntry("clientIp", "10.20.1.11").containsEntry("unlockedCount", 4);
        assertThat(top.get(1)).containsEntry("rank", 2).containsEntry("clientIp", "10.20.1.14").containsEntry("unlockedCount", 3);
        assertThat(top.get(2)).containsEntry("rank", 3).containsEntry("clientIp", "10.20.1.12").containsEntry("unlockedCount", 2).containsEntry("self", true);
        assertThat(top.get(3)).containsEntry("rank", 4).containsEntry("clientIp", "10.20.1.13").containsEntry("unlockedCount", 2);
        assertThat(top.get(4)).containsEntry("rank", 5).containsEntry("clientIp", "10.20.1.15").containsEntry("unlockedCount", 1);

        // 榜外工位（第 6 名 .16）视角：inTop=false 且 myRank 返回第 6 名
        Map<String, Object> outTopBoard = performJson(get("/api/achievements/leaderboard"), "10.20.1.16");
        assertThat(outTopBoard.get("inTop")).isEqualTo(false);
        assertThat((Map<String, Object>) outTopBoard.get("myRank"))
            .containsEntry("rank", 6)
            .containsEntry("clientIp", "10.20.1.16")
            .containsEntry("unlockedCount", 1)
            .containsEntry("self", true);

        // 未解锁任何徽章的工位视角：myRank 为 null
        Map<String, Object> emptyBoard = performJson(get("/api/achievements/leaderboard"), "10.20.1.99");
        assertThat(emptyBoard.get("inTop")).isEqualTo(false);
        assertThat(emptyBoard.get("myRank")).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void leaderboardAttachesWorkstationNameAndPicksOneWhenMultipleConfigured() throws Exception {
        // .21 配置一条启用名片
        jdbcTemplate.update(
            "INSERT INTO sim_dev_workstation (id, dev_name, workstation_ip, channel_code, callback_url, lineage_enabled, enabled) "
                + "VALUES (?, ?, ?, '*', 'http://10.20.1.21:8081/downlink', 1, 1)",
            1001L, "张三", "10.20.1.21"
        );
        // .22 同一 IP 配置三条名片（2 条启用 + 1 条停用），应优先取启用且最新 ID 的一条（王五）
        jdbcTemplate.update(
            "INSERT INTO sim_dev_workstation (id, dev_name, workstation_ip, channel_code, callback_url, lineage_enabled, enabled) "
                + "VALUES (?, ?, ?, '*', 'http://10.20.1.22:8081/downlink', 1, 1)",
            1002L, "李四-旧", "10.20.1.22"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_dev_workstation (id, dev_name, workstation_ip, channel_code, callback_url, lineage_enabled, enabled) "
                + "VALUES (?, ?, ?, '100000', 'http://10.20.1.22:8082/downlink', 1, 1)",
            1003L, "王五", "10.20.1.22"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_dev_workstation (id, dev_name, workstation_ip, channel_code, callback_url, lineage_enabled, enabled) "
                + "VALUES (?, ?, ?, '100001', 'http://10.20.1.22:8083/downlink', 1, 0)",
            1004L, "王五-停用", "10.20.1.22"
        );
        // .23 仅配置停用名片，也允许展示名称
        jdbcTemplate.update(
            "INSERT INTO sim_dev_workstation (id, dev_name, workstation_ip, channel_code, callback_url, lineage_enabled, enabled) "
                + "VALUES (?, ?, ?, '*', 'http://10.20.1.23:8081/downlink', 0, 0)",
            1005L, "赵六", "10.20.1.23"
        );
        // .26（榜外第 6 名）配置一条名片
        jdbcTemplate.update(
            "INSERT INTO sim_dev_workstation (id, dev_name, workstation_ip, channel_code, callback_url, lineage_enabled, enabled) "
                + "VALUES (?, ?, ?, '*', 'http://10.20.1.26:8081/downlink', 1, 1)",
            1006L, "钱七", "10.20.1.26"
        );

        Map<String, String> fourBadges = new LinkedHashMap<String, String>();
        fourBadges.put("first-business", "2026-12-01T08:00:00");
        fourBadges.put("first-issue", "2026-12-01T08:01:00");
        fourBadges.put("three-in-one", "2026-12-01T08:02:00");
        fourBadges.put("split-master", "2026-12-01T08:03:00");
        sync("10.20.1.21", fourBadges);

        Map<String, String> threeBadges = new LinkedHashMap<String, String>();
        threeBadges.put("first-business", "2026-12-01T09:00:00");
        threeBadges.put("first-issue", "2026-12-01T09:01:00");
        threeBadges.put("three-in-one", "2026-12-01T09:02:00");
        sync("10.20.1.22", threeBadges);

        Map<String, String> twoBadges = new LinkedHashMap<String, String>();
        twoBadges.put("first-business", "2026-12-01T10:00:00");
        twoBadges.put("first-issue", "2026-12-01T10:01:00");
        sync("10.20.1.23", twoBadges);

        // .24 未配置工作站名片
        sync("10.20.1.24", Collections.singletonMap("first-business", "2026-12-01T10:30:00"));
        sync("10.20.1.25", Collections.singletonMap("first-business", "2026-12-01T10:40:00"));
        sync("10.20.1.26", Collections.singletonMap("first-business", "2026-12-01T10:50:00"));

        Map<String, Object> board = performJson(get("/api/achievements/leaderboard"), "10.20.1.26");
        java.util.List<Map<String, Object>> top = (java.util.List<Map<String, Object>>) board.get("top");
        assertThat(top).hasSize(5);
        assertThat(top.get(0)).containsEntry("clientIp", "10.20.1.21").containsEntry("workstationName", "张三");
        assertThat(top.get(1)).containsEntry("clientIp", "10.20.1.22").containsEntry("workstationName", "王五");
        assertThat(top.get(2)).containsEntry("clientIp", "10.20.1.23").containsEntry("workstationName", "赵六");
        assertThat(top.get(3)).containsEntry("clientIp", "10.20.1.24");
        assertThat(top.get(3).get("workstationName")).isNull();

        Map<String, Object> myRank = (Map<String, Object>) board.get("myRank");
        assertThat(myRank)
            .containsEntry("rank", 6)
            .containsEntry("clientIp", "10.20.1.26")
            .containsEntry("workstationName", "钱七");
    }

    /**
     * 以指定来源 IP 调用同步接口并解析响应。
     *
     * <p>实现要点：请求体只携带徽章映射，来源 IP 通过 MockMvc 请求属性设置，模拟浏览器直连。
     *
     * @param clientIp 工位 IP。
     * @param badges 徽章标识到解锁时间的映射。
     * @return 接口返回的 JSON 对象。
     */
    private Map<String, Object> sync(
        String clientIp,
        Map<String, String> badges
    ) throws Exception {
        String body = objectMapper.writeValueAsString(
            Collections.singletonMap("badges", badges)
        );
        return performJson(
            post("/api/achievements/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
            clientIp
        );
    }

    /**
     * 以指定来源 IP 读取当前工位成就。
     *
     * <p>实现要点：调用只读接口并返回解析后的 JSON 对象。
     *
     * @param clientIp 工位 IP。
     * @return 接口返回的 JSON 对象。
     */
    private Map<String, Object> load(String clientIp) throws Exception {
        return performJson(get("/api/achievements"), clientIp);
    }

    /**
     * 以指定来源 IP 清空当前工位成就。
     *
     * <p>实现要点：调用重置接口并返回解析后的 JSON 对象。
     *
     * @param clientIp 工位 IP。
     * @return 接口返回的 JSON 对象。
     */
    private Map<String, Object> reset(String clientIp) throws Exception {
        return performJson(post("/api/achievements/reset"), clientIp);
    }

    /**
     * 设置请求来源 IP，执行请求并解析为 JSON 对象。
     *
     * <p>实现要点：只对当前请求覆盖 `remoteAddr`，不修改全局 MockMvc 配置；响应必须是 2xx。
     *
     * @param builder 待执行的 MockMvc 请求构造器。
     * @param clientIp 工位 IP。
     * @return 响应 JSON 对象。
     */
    private Map<String, Object> performJson(
        MockHttpServletRequestBuilder builder,
        String clientIp
    ) throws Exception {
        MvcResult result = mockMvc.perform(
            builder.with(request -> {
                request.setRemoteAddr(clientIp);
                return request;
            })
        )
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readValue(
            result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8),
            new TypeReference<Map<String, Object>>() {
            }
        );
    }

    /**
     * 从响应中取出徽章映射。
     *
     * <p>实现要点：接口固定返回 `badges` 对象，测试只用它做字段断言。
     *
     * @param body 接口响应对象。
     * @return 徽章标识到解锁时间的映射。
     */
    @SuppressWarnings("unchecked")
    private Map<String, String> badges(Map<String, Object> body) {
        return (Map<String, String>) body.get("badges");
    }
}
