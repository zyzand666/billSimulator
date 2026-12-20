package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.TransportMessage;
import com.finance.billsim.protocol.XsdValidationService;
import org.springframework.stereotype.Service;

/**
 * 报文协议校验、解析、幂等和业务事务分发的总入口。
 *
 * <p><b>职责契约：</b>业务边界：本类在数据库事务外完成报文头、XSD、XML 和重复检查，
 * 再把业务写入委托给 {@link InboundTransactionService}；协议失败留痕不得占用业务事务连接。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `headerCodec`、`xmlParser`、`messageMapper`、
 * `xsdValidationService`、`protocolFailureRecorder`、`transactionService`；主要入口包括
 * `InboundMessageService`、`handle`、`handleForReprocessing`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复
 * 产生业务副作用；协议失败记录必须使用独立事务，且不能与业务事务争抢同一连接池。
 */
@Service
public class InboundMessageService {
    private final TransportHeaderCodec headerCodec;
    private final SecureXmlMessageParser xmlParser;
    private final MessageMapper messageMapper;
    private final XsdValidationService xsdValidationService;
    private final ProtocolFailureRecorder protocolFailureRecorder;
    private DownlinkSmartRoutingService smartRoutingService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSmartRoutingService(DownlinkSmartRoutingService smartRoutingService) {
        this.smartRoutingService = smartRoutingService;
    }
    private final InboundTransactionService transactionService;
    private final InboundConfirmationService confirmationService;

    /**
     * 构造 `InboundMessageService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param xmlParser 协议解析组件，负责把报文安全转换为统一字段模型。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param xsdValidationService xsdvalidation业务组件，用于完成对应的校验、编排或持久化。
     * @param protocolFailureRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param transactionService 入站业务事务服务，负责报文落库、主体门禁和处理器分发。
     * @param confirmationService 通用业务的成功、失败和重复确认服务。
     */
    public InboundMessageService(
        TransportHeaderCodec headerCodec,
        SecureXmlMessageParser xmlParser,
        MessageMapper messageMapper,
        XsdValidationService xsdValidationService,
        ProtocolFailureRecorder protocolFailureRecorder,
        InboundTransactionService transactionService,
        InboundConfirmationService confirmationService
    ) {
        this.headerCodec = headerCodec;
        this.xmlParser = xmlParser;
        this.messageMapper = messageMapper;
        this.xsdValidationService = xsdValidationService;
        this.protocolFailureRecorder = protocolFailureRecorder;
        this.transactionService = transactionService;
        this.confirmationService = confirmationService;
    }

    /**
     * 接收报文后的统一入口。依次完成定长头、长度/摘要、方向 XSD、安全 XML 解析、MsgId 唯一性校验，
     * 再把报文和业务处理委托给事务服务；协议失败时保留原始载荷和失败现场。
     *
     * <p>实现要点：本方法不开启数据库事务，重复检查和协议失败留痕都不会占用业务事务连接。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult handle(byte[] payload) {
        return process(payload, true);
    }

    /**
     * 重放协议异常保存的原始载荷，并禁止再次创建协议异常记录。
     *
     * <p>实现要点：复用与线上入站完全相同的报文头、XSD、XML、幂等和业务处理流程；重放结果由
     * 补收尝试台账单独记录，避免同一个异常现场在列表中重复出现。
     *
     * <p>失败语义：原始载荷仍然不合法时抛出 ProtocolException，但不会新增协议异常记录。
     *
     * @param payload 协议异常记录中保存的完整传输报文字节。
     *
     * @return 返回重放成功后的统一处理结果。
     */
    public InboundResult handleForReprocessing(byte[] payload) {
        return process(payload, false);
    }

    /**
     * 执行统一入站流程，并按调用来源决定是否登记协议异常现场。
     *
     * <p>实现要点：先完成通信层、XSD、XML 和业务门禁校验，再委托事务服务写入报文和业务数据；
     * 普通入站失败时保留新的失败现场，补收重放失败时只由调用方记录补收尝试。
     *
     * <p>失败语义：协议校验失败抛出 ProtocolException；业务主体门禁失败由事务服务返回拒绝结果。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     * @param recordProtocolFailure true 表示普通入站失败需要新增异常记录，false 表示补收重放不得重复登记异常。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult process(byte[] payload, boolean recordProtocolFailure) {
        TransportMessage transport = null;
        ParsedXmlMessage request = null;
        try {
            // 先完成通信层与 XML 首部声明边界校验，再执行 XSD 和业务解析。
            transport = headerCodec.parse(payload);
            xmlParser.validateProlog(transport.getBody());
            xsdValidationService.validate(
                transport.getHeader().getMessageType(),
                transport.getHeader().getDirection(),
                transport.getBody()
            );
            request = xmlParser.parse(transport.getBody());

            // 上行 XML MsgId 必须全局唯一；同渠道重复按规范返回“原申请已收到”确认，
            // 不同渠道复用同一标识按报文标识冲突拒绝。并发窗口由数据库唯一索引兜底。
            MessageRecord existing = messageMapper.findByMessageId(request.getMessageId());
            if (existing != null) {
                return confirmDuplicate(existing, transport, request);
            }

            // 报文实例和业务副作用必须在同一事务中提交；本方法在事务外，协议失败留痕不占用业务连接。
            InboundResult result = transactionService.process(transport, request);
            if (smartRoutingService != null && result != null && result.getMessageInstanceId() != null) {
                MessageRecord saved = messageMapper.findById(result.getMessageInstanceId());
                if (saved != null) {
                    Long rootId = saved.getRootMessageId() != null
                        ? saved.getRootMessageId()
                        : saved.getId();
                    smartRoutingService.captureLineage(
                        saved.getBusinessCaseId(),
                        rootId,
                        transport.getHeader().getSenderId(),
                        saved.getMessageCode(),
                        saved.getBusinessPackageNo()
                    );
                    if (saved.getId() != null && !saved.getId().equals(rootId)) {
                        smartRoutingService.captureRequestLineage(
                            saved.getId(),
                            transport.getHeader().getSenderId(),
                            saved.getMessageCode(),
                            saved.getBusinessPackageNo()
                        );
                    }
                }
            }
            return result;
        } catch (DuplicateMessageException exception) {
            MessageRecord existing = messageMapper.findByMessageId(exception.getMessageId());
            if (existing == null || transport == null || request == null) {
                throw new ProtocolException(
                    "DUPLICATE_MESSAGE_ID",
                    exception.getMessage(),
                    exception
                );
            }
            return confirmDuplicate(existing, transport, request);
        } catch (ProtocolException exception) {
            if (recordProtocolFailure) {
                protocolFailureRecorder.record(payload, transport, request, exception);
            }
            throw exception;
        } catch (RuntimeException exception) {
            if (recordProtocolFailure) {
                protocolFailureRecorder.recordUnexpected(
                    payload,
                    transport,
                    request,
                    exception
                );
            }
            throw exception;
        }
    }

    /**
     * 对重复报文生成通用业务确认，不重复执行业务处理器。
     *
     * <p>实现要点：用首次处理的原报文作为父报文，确认报文继承原关联链；发送渠道必须与原报文
     * 一致，由 {@link InboundConfirmationService#duplicate} 统一校验和留痕。
     *
     * @param existing 首次处理的原报文。
     * @param transport 本次重复报文的传输快照。
     * @param request 本次重复报文的已解析字段。
     *
     * @return 返回状态为 DUPLICATE 的统一入站结果。
     */
    private InboundResult confirmDuplicate(
        MessageRecord existing,
        TransportMessage transport,
        ParsedXmlMessage request
    ) {
        return confirmationService.duplicate(
            existing,
            request,
            transport.getHeader().getSenderId()
        );
    }
}
