package com.finance.billsim.web;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.service.Ccm013AnnouncementResult;
import com.finance.billsim.service.Ccm013CertificateAdminService;
import com.finance.billsim.service.Ccm013CertificateOverview;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlCommonDataCatalog;
import com.finance.billsim.service.PublicControlCommonDataClass;
import com.finance.billsim.service.PublicControlDownlinkQueryView;
import com.finance.billsim.service.PublicControlFreeFormatAdminService;
import com.finance.billsim.service.PublicControlMessagePage;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.service.PublicControlSendResult;
import com.finance.billsim.service.PublicControlTarget;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公共控制 CCM.001.002 / CCM.002.002 / CCM.007.002 / CCM.008.002 / CCM.013.002 / CCM.014.002 页面 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责目标渠道查询、最近发送记录查询、数字证书总览和发送请求绑定，
 * 不直接访问数据库，也不替代服务层执行字段、日期、路由、强制退出、证书验签和故障状态校验。
 * <p><b>结构说明：</b>对外动作包括 {@code targets}、{@code recentMessages}、{@code send}、
 * {@code submitQuery}、{@code submitReply}、{@code submitFreeFormat}、{@code certificates} 和
 * {@code announceCertificate}；返回对象直接决定公共控制页面下拉、历史、证书面板和提交结果的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；内部处理和真实下行必须由服务返回值区分；
 * CCM007 的渠道会话变更、CCM014 的渠道运行状态变更和 CCM013 的证书绑定都必须由服务层在
 * 同一事务内完成。
 */
@RestController
@RequestMapping("/api/public-control")
public class PublicControlController {
    private final PublicControlMessageService messageService;
    private final PublicControlCommonDataCatalog commonDataCatalog;
    private final PublicControlQueryAdminService queryAdminService;
    private final PublicControlFreeFormatAdminService freeFormatAdminService;
    private final Ccm013CertificateAdminService certificateAdminService;
    private IdeEnvironmentEventBus ideEventBus;

    /**
     * 注入可选的 IDE 环境变更事件总线，用于广播 CCM.007 强制退出和 CCM.014 渠道故障状态变更。
     *
     * @param ideEventBus IDE 环境变更事件总线。
     */
    @Autowired(required = false)
    public void setIdeEventBus(IdeEnvironmentEventBus ideEventBus) {
        this.ideEventBus = ideEventBus;
    }

    /**
     * 构造公共控制控制器并保存消息服务、公共数据目录、查询查复构造器、自由格式构造器和证书上送服务。
     *
     * <p>实现要点：只保存服务引用，构造过程不读取配置、不访问数据库，也不生成报文。
     *
     * @param messageService 公共控制消息服务。
     * @param commonDataCatalog 附录2 派生的公共数据类别目录。
     * @param queryAdminService 管理端查询/查复上行报文构造器。
     * @param freeFormatAdminService 管理端自由格式上行报文构造器。
     * @param certificateAdminService 管理端证书上送和证书总览服务。
     */
    public PublicControlController(
        PublicControlMessageService messageService,
        PublicControlCommonDataCatalog commonDataCatalog,
        PublicControlQueryAdminService queryAdminService,
        PublicControlFreeFormatAdminService freeFormatAdminService,
        Ccm013CertificateAdminService certificateAdminService
    ) {
        this.messageService = messageService;
        this.commonDataCatalog = commonDataCatalog;
        this.queryAdminService = queryAdminService;
        this.freeFormatAdminService = freeFormatAdminService;
        this.certificateAdminService = certificateAdminService;
    }

    /**
     * 查询公共控制目标渠道和 CCM014 故障渠道候选。
     *
     * <p>实现要点：委托服务合并业务渠道主数据、运行配置和 CCM014 运行状态，
     * 排除票交所与停用渠道，返回渠道代码、名称、类别、状态、运行状态和内部模拟标记。
     *
     * @return 返回按渠道代码排序的目标渠道列表。
     */
    @GetMapping("/targets")
    public List<PublicControlTarget> targets() {
        return messageService.targets();
    }

    /**
     * 分页查询公共控制发送记录。
     *
     * <p>实现要点：只返回 CCM.001.002、CCM.002.002、CCM.007.002 和 CCM.014.002，
     * 按接收时间或创建时间倒序；页大小最小 10、最大 100，页面据此展示分页条和当前页记录。
     *
     * @param page 页码，从 0 开始。
     * @param size 每页条数，最小 10、最大 100。
     *
     * @return 返回当前页记录、总条数、页码和实际页大小。
     */
    @GetMapping("/messages")
    public PublicControlMessagePage messages(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "10") int size,
        @RequestParam(name = "messageCode", required = false) String messageCode,
        @RequestParam(name = "direction", required = false) String direction,
        @RequestParam(name = "keyword", required = false) String keyword
    ) {
        return messageService.pageMessages(page, size, messageCode, direction, keyword);
    }

    /**
     * 查询 CCM002 可选的公共数据类别和数据代码。
     *
     * <p>实现要点：从类路径中由《附录2 基础数据清单》派生的目录读取，前端先选类别、
     * 再选数据代码，并自动带出数据类型和示例值；不访问数据库。
     *
     * @return 返回按类别代码排序的公共数据类别列表。
     */
    @GetMapping("/common-data")
    public List<PublicControlCommonDataClass> commonData() {
        return commonDataCatalog.classes();
    }

    /**
     * 管理端构造查询方上行 CCM009，并交给统一入站流程。
     *
     * <p>实现要点：服务端只构造上行报文，后续转发、CIM001 确认和内部/外部路由走真实入站链路，
     * 便于联调验证查询方、查复方和原查询关联。
     *
     * @param request 查询方、查复方和查询书字段。
     *
     * @return 返回统一入站处理结果。
     */
    @PostMapping("/queries")
    public InboundResult submitQuery(
        @RequestBody PublicControlQueryRequest request
    ) {
        return queryAdminService.submitQuery(request);
    }

    /**
     * 查询最近可查复的下行 CCM.009.002 列表（跨分页，含原查询书要素与是否已查复状态，供前端 CCM010 弹窗选择原查询）。
     */
    @GetMapping("/queries/downlinks")
    public List<PublicControlDownlinkQueryView> downlinkQueries(
        @RequestParam(name = "limit", defaultValue = "50") int limit
    ) {
        return messageService.recentDownlinkQueries(limit);
    }

    /**
     * 按实例 ID 查询单条下行 CCM.009.002 的原查询解析视图（支持历史翻页行的「去查复」精确回显）。
     */
    @GetMapping("/queries/downlinks/{id}")
    public PublicControlDownlinkQueryView downlinkQueryDetail(
        @PathVariable("id") Long id
    ) {
        return messageService.findDownlinkQuery(id);
    }

    /**
     * 管理端读取原 CCM009 并构造查复方上行 CCM010。
     *
     * <p>实现要点：原查询实例必须存在且为 CCM009；查复方必须与原 Rspnr 一致，
     * 组装后的上行报文继续走统一 XSD、幂等、转发和确认链路。
     *
     * @param request 原查询实例、查复方和查复书字段。
     *
     * @return 返回统一入站处理结果。
     */
    @PostMapping("/replies")
    public InboundResult submitReply(
        @RequestBody PublicControlReplyRequest request
    ) {
        return queryAdminService.submitReply(request);
    }

    /**
     * 管理端代表渠道上送 CCM.008.002 自由格式信息。
     *
     * <p>实现要点：服务端按 up XSD 组装上行报文并交给统一入站流程；票交所向发起渠道返回
     * CIM.001.002，接收方为其他参与者时再转发一条下行 CCM008。广播、附件扩展名和接收方
     * 故障等业务检查由入站处理器完成，失败时同样返回失败 CIM001。
     *
     * @param request 发起方、接收方、正文、附件和扩展属性字段。
     *
     * @return 返回统一入站处理结果。
     */
    @PostMapping("/free-format")
    public InboundResult submitFreeFormat(
        @RequestBody PublicControlFreeFormatRequest request
    ) {
        return freeFormatAdminService.submit(request);
    }

    /**
     * 按页面提交内容生成并投递一条公共控制报文。
     *
     * <p>实现要点：请求体只承载页面字段；报文编号、目标渠道、明细数量、枚举、日期、
     * CCM007 退出原因、CCM013 证书变更类型/下发范围/扩展属性、CCM014 状态类型/被通知渠道/
     * 扩展属性均由服务层校验，内部目标不创建 HTTP 下行，外部目标登记事务性 Outbox；
     * CCM007 还会在同一事务内把目标渠道会话置为强制退出，CCM014 还会在同一事务内
     * 更新被通知渠道的运行状态，CCM013 下行会用票交所当前证书生成 PKCS#7 签名。
     *
     * @param request 页面提交的报文编号、目标渠道和载荷。
     *
     * @return 返回内部处理、真实下行队列或全市场广播的结果。
     */
    @PostMapping("/messages")
    public PublicControlSendResult send(
        @RequestBody PublicControlMessageRequest request
    ) {
        PublicControlSendResult result = messageService.send(request);
        if (ideEventBus != null && request != null && request.getMessageCode() != null) {
            String code = request.getMessageCode().trim();
            if ("CCM.007.002".equalsIgnoreCase(code) && request.getTargetChannelCode() != null) {
                ideEventBus.publishChannel(
                    request.getTargetChannelCode(),
                    "CHANNEL_FORCED_LOGOUT",
                    "CRITICAL",
                    "渠道 " + request.getTargetChannelCode() + " 已被强制退出（CCM.007）",
                    request.getNoticeContent() == null || request.getNoticeContent().trim().isEmpty()
                        ? "会话已置为 FORCED_OUT，需重新执行 CCM.005 登录"
                        : "强制退出原因：" + request.getNoticeContent().trim()
                );
            } else if ("CCM.014.002".equalsIgnoreCase(code)
                && request.getNotifiedChannelCodes() != null) {
                boolean fault = "FA00".equalsIgnoreCase(request.getStatusType());
                for (String channel : request.getNotifiedChannelCodes()) {
                    if (channel != null && !channel.trim().isEmpty()) {
                        ideEventBus.publishChannel(
                            channel.trim(),
                            "CHANNEL_FAULT_STATUS",
                            fault ? "CRITICAL" : "INFO",
                            "渠道 " + channel.trim() + (fault ? " 被标记为故障（FA00）" : " 已恢复正常（FA01）"),
                            fault
                                ? "已广播 CCM.014 FA00 故障通知，该渠道入站业务报文将被拦截"
                                : "已广播 CCM.014 FA01 恢复通知，该渠道恢复正常收发"
                        );
                    }
                }
            }
        }
        return result;
    }

    /**
     * 查询票交所当前数字证书和全部渠道证书绑定历史。
     *
     * <p>实现要点：票交所证书来自本机真实生成的证书文件，渠道证书来自 CCM013 注册表；
     * 页面据此展示当前生效、已替换和已撤销的证书，以及 CCM013 上行可撤销的渠道。
     *
     * @return 返回证书总览。
     */
    @GetMapping("/certificates")
    public Ccm013CertificateOverview certificates() {
        return certificateAdminService.overview();
    }

    /**
     * 管理端代表渠道上送 CCM.013.002，并返回票交所 CIM.001.002 确认。
     *
     * <p>实现要点：服务端生成渠道证书、组装并签名上行报文，后续验签、绑定/撤销和确认走真实
     * 入站链路；页面不接触渠道私钥，也不直接写证书注册表。
     *
     * @param request 渠道代码、证书变更类型和可选扩展属性。
     *
     * @return 返回上行处理结果、证书状态和 CIM001 确认。
     */
    @PostMapping("/certificates/announcements")
    public Ccm013AnnouncementResult announceCertificate(
        @RequestBody PublicControlCertificateRequest request
    ) {
        return certificateAdminService.announce(request);
    }
}
