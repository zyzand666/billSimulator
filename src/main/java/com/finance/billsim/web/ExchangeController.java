package com.finance.billsim.web;

import com.finance.billsim.service.ChaosInboundInterceptor;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 接收 191 字节报文头和 XML 正文的原始字节入口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `ExchangeController`、`inbound`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/exchange")
public class ExchangeController {
    private final InboundMessageService inboundMessageService;
    private ChaosInboundInterceptor chaosInboundInterceptor;

    /**
     * 构造 `ExchangeController` 并保存运行期协作者。注入内容包括：inbound报文业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     */
    public ExchangeController(InboundMessageService inboundMessageService) {
        this.inboundMessageService = inboundMessageService;
    }

    /** 注入可选的上行混沌故障拦截器。 */
    @Autowired(required = false)
    public void setChaosInboundInterceptor(ChaosInboundInterceptor chaosInboundInterceptor) {
        this.chaosInboundInterceptor = chaosInboundInterceptor;
    }

    /**
     * 接收 HTTP 原始报文字节并交给统一入站服务处理；协议和业务异常由全局异常处理器映射为错误响应。
     *
     * <p>实现要点：若命中活跃上行混沌规则（如假超时或强制拒收），按规则执行演练拦截；否则正常交付统一入站服务。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     *
     * @return 返回处理结果响应（正常时为 {@link InboundResult}，假超时/协议拒收时为对应 HTTP 状态与说明）。
     */
    @PostMapping(value = "/inbound", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<?> inbound(@RequestBody byte[] payload) {
        if (chaosInboundInterceptor != null) {
            return chaosInboundInterceptor.handleInbound(payload, inboundMessageService);
        }
        return ResponseEntity.ok(inboundMessageService.handle(payload));
    }
}
