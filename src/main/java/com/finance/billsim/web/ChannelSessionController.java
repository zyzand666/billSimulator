package com.finance.billsim.web;

import com.finance.billsim.service.ChannelSessionActionResult;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.ChannelSessionEventPage;
import com.finance.billsim.service.ChannelSessionView;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 渠道登录/退出会话页面 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责会话列表、详情、事件分页和登录/退出请求绑定，
 * 不直接访问数据库，也不替代服务层执行渠道、报文头和 CCM005 校验。
 * <p><b>结构说明：</b>对外动作包括 `list`、`detail`、`events`、`login` 和 `logout`；
 * 返回对象直接决定渠道会话页面的表格、抽屉和按钮状态。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；登录/退出必须返回 CCM006 的生成和投递结果，
 * 不能只返回“操作成功”。
 */
@RestController
@RequestMapping("/api/channel-sessions")
public class ChannelSessionController {
    private final ChannelSessionAdminService adminService;

    /**
     * 构造会话控制器并保存管理服务。
     *
     * <p>实现要点：只保存服务引用，构造过程不读取数据库、不生成报文。
     *
     * @param adminService 渠道会话管理服务。
     */
    public ChannelSessionController(ChannelSessionAdminService adminService) {
        this.adminService = adminService;
    }

    /**
     * 查询渠道会话列表。
     *
     * <p>实现要点：合并公共控制目标渠道和已建立会话；`status`、`keyword` 为空时返回全部。
     *
     * @param status 会话状态筛选，可选。
     * @param keyword 渠道代码或名称关键字，可选。
     *
     * @return 返回按渠道代码排序的会话列表。
     */
    @GetMapping
    public List<ChannelSessionView> list(
        @RequestParam(name = "status", required = false) String status,
        @RequestParam(name = "keyword", required = false) String keyword
    ) {
        return adminService.list(status, keyword);
    }

    /**
     * 查询全部业务渠道的五维联调就绪状态和当前门禁开关。
     *
     * <p>实现要点：一次性返回证书绑定、登录会话、PKM 公钥、CCM014 运行状态与实时门禁策略，
     * 供业务主体页的渠道健康矩阵与企业准入体检复用。
     *
     * @return 返回包含 `gates` 与 `channels` 的只读状态映射。
     */
    @GetMapping("/readiness")
    public Map<String, Object> readiness() {
        return adminService.readiness();
    }

    /**
     * 查询单个渠道的会话详情。
     *
     * <p>实现要点：未登录过的渠道返回 `LOGGED_OUT` 默认视图，不抛 404。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回渠道会话视图。
     */
    @GetMapping("/{channelCode}")
    public ChannelSessionView detail(@PathVariable("channelCode") String channelCode) {
        return adminService.detail(channelCode);
    }

    /**
     * 返回渠道三类状态及关联来源。
     *
     * <p>实现要点：把渠道代码交给会话管理服务，按查询结果返回详情或 404。
     *
     * @param channelCode 六位业务办理渠道代码。
     * @return 渠道诊断数据，渠道主数据不存在时返回 404。
     */
    @GetMapping("/{channelCode}/diagnostics")
    public ResponseEntity<Map<String, Object>> diagnostics(@PathVariable("channelCode") String channelCode) {
        Map<String, Object> result = adminService.diagnostics(channelCode);
        return result.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(result);
    }

    /**
     * 分页查询指定渠道的会话事件。
     *
     * <p>实现要点：页大小由服务层规范化为 20—100；按事件时间倒序返回。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param page 页码，从 0 开始。
     * @param size 每页条数，服务层规范化为 20—100。
     *
     * @return 返回当前页事件和总数。
     */
    @GetMapping("/{channelCode}/events")
    public ChannelSessionEventPage events(
        @PathVariable("channelCode") String channelCode,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return adminService.events(channelCode, page, size);
    }

    /**
     * 以指定渠道发送 CCM005 登录申请。
     *
     * <p>实现要点：后端生成 33 位报文标识、191 字节头和 XML，再走统一入站；返回值包含 CCM006 摘要。
     *
     * @param request 渠道代码请求。
     *
     * @return 返回统一入站结果和 CCM006 摘要。
     */
    @PostMapping("/login")
    public ChannelSessionActionResult login(
        @RequestBody ChannelSessionActionRequest request
    ) {
        return adminService.login(request);
    }

    /**
     * 以指定渠道发送 CCM005 退出申请。
     *
     * <p>实现要点：与登录共用报文结构，只把 `TpMk` 改为 `TM01`；重复退出按幂等成功处理。
     *
     * @param request 渠道代码请求。
     *
     * @return 返回统一入站结果和 CCM006 摘要。
     */
    @PostMapping("/logout")
    public ChannelSessionActionResult logout(
        @RequestBody ChannelSessionActionRequest request
    ) {
        return adminService.logout(request);
    }
}
