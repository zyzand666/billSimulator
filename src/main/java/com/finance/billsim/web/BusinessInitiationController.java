package com.finance.billsim.web;

import com.finance.billsim.service.BusinessInitiationAccount;
import com.finance.billsim.service.BusinessInitiationBill;
import com.finance.billsim.service.BusinessInitiationBillPage;
import com.finance.billsim.service.BusinessInitiationDefinition;
import com.finance.billsim.service.BusinessInitiationReceiver;
import com.finance.billsim.service.BusinessInitiationService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ThreeInOneResult;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 业务发起页面的查询和提交接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只做参数绑定和服务调用，不组装 XML、
 * 不直接修改票据状态，也不创建下行任务。
 * <p><b>结构说明：</b>提供业务目录、机构参与者账户、可发起票据、接收方候选和发起提交五个接口。
 * <p><b>关键不变量：</b>发起提交必须经过统一入站服务；页面不得通过本类绕过 XSD 和业务校验。
 */
@RestController
@RequestMapping("/api/business-initiation")
public class BusinessInitiationController {
    private final BusinessInitiationService initiationService;

    /**
     * 构造控制器并保存业务发起服务。
     *
     * @param initiationService 业务发起服务。
     */
    public BusinessInitiationController(BusinessInitiationService initiationService) {
        this.initiationService = initiationService;
    }

    /**
     * 查询可发起业务定义，可通过 {@code includeCounts=false} 跳过余量统计实现首屏 0ms 秒开。
     *
     * @param includeCounts 是否同时返回各业务可发起票据余量，默认 true。
     *
     * @return 返回业务定义列表。
     */
    @GetMapping("/catalog")
    public List<BusinessInitiationDefinition> catalog(
        @RequestParam(name = "includeCounts", defaultValue = "true") boolean includeCounts
    ) {
        return initiationService.catalog(includeCounts);
    }

    /**
     * 独立查询各需选票业务当前可发起票据总张数（命中快照缓存 < 1ms）。
     *
     * @return 返回业务代码到可发起张数的映射。
     */
    @GetMapping("/counts")
    public Map<String, Integer> counts() {
        return initiationService.counts();
    }

    /**
     * 查询有效机构参与者账户；传入需要选票的业务代码时仅返回存在可发起票据的企业账户。
     *
     * @param businessCode 业务代码，可为空。
     *
     * @return 返回账户列表。
     */
    @GetMapping("/accounts")
    public List<BusinessInitiationAccount> accounts(
        @RequestParam(name = "businessCode", required = false) String businessCode
    ) {
        return initiationService.accounts(businessCode);
    }

    /**
     * 查询指定账户下可发起指定业务的票据。
     *
     * @param businessCode 业务代码。
     * @param channelCode 发起账户渠道。
     * @param participantCode 发起账户机构参与者代码。
     *
     * @return 返回票据摘要列表。
     */
    @GetMapping("/bills")
    public List<BusinessInitiationBill> bills(
        @RequestParam("businessCode") String businessCode,
        @RequestParam("channelCode") String channelCode,
        @RequestParam("participantCode") String participantCode
    ) {
        return initiationService.bills(businessCode, channelCode, participantCode);
    }

    /**
     * 分页与关键词检索指定账户下可发起目标业务的票据，支撑上万张存量票据的弹窗秒选。
     *
     * @param businessCode 业务代码。
     * @param channelCode 发起账户渠道。
     * @param participantCode 发起账户机构参与者代码或企业账户识别码。
     * @param keyword 可选检索关键词（包号/金额/到期日/参与方名称或代码）。
     * @param focusPackageNo 可选需置顶匹配的票据包号。
     * @param page 页码（从 0 开始）。
     * @param size 每页条数（1～100，默认 50）。
     *
     * @return 返回分页票据结果。
     */
    @GetMapping("/bills/page")
    public BusinessInitiationBillPage billsPage(
        @RequestParam("businessCode") String businessCode,
        @RequestParam("channelCode") String channelCode,
        @RequestParam("participantCode") String participantCode,
        @RequestParam(name = "keyword", required = false) String keyword,
        @RequestParam(name = "focusPackageNo", required = false) String focusPackageNo,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "50") int size
    ) {
        return initiationService.billsPage(
            businessCode,
            channelCode,
            participantCode,
            keyword,
            focusPackageNo,
            page,
            size
        );
    }

    /**
     * 查询接收方候选。
     *
     * @param businessCode 业务代码。
     * @param billId 票据主键，可为空。
     * @param channelCode 发起账户渠道，可为空。
     * @param participantCode 发起账户机构参与者代码，可为空。
     *
     * @return 返回接收方模式和候选。
     */
    @GetMapping("/receivers")
    public BusinessInitiationReceiver receivers(
        @RequestParam("businessCode") String businessCode,
        @RequestParam(name = "billId", required = false) Long billId,
        @RequestParam(name = "channelCode", required = false) String channelCode,
        @RequestParam(name = "participantCode", required = false) String participantCode
    ) {
        return initiationService.receivers(
            businessCode,
            billId,
            channelCode,
            participantCode
        );
    }

    /**
     * 发起一笔业务并返回统一入站处理结果。
     *
     * @param request 业务发起请求。
     *
     * @return 返回处理结果。
     */
    @PostMapping
    public InboundResult initiate(@RequestBody BusinessInitiationRequest request) {
        return initiationService.initiate(request);
    }

    /**
     * 发起三合一出票：出票登记 → 提示承兑 → 提示收票。
     *
     * @param request 三合一出票请求。
     *
     * @return 返回三阶段结果。
     */
    @PostMapping("/three-in-one")
    public ThreeInOneResult initiateThreeInOne(@RequestBody BusinessInitiationRequest request) {
        return initiationService.initiateThreeInOne(request);
    }
}
