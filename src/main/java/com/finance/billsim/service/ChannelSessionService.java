package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ChannelSessionEventRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ChannelSessionMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * CCM.005.002 登录/退出状态机、CCM.006.002 应答、CCM.007.002 强制退出和会话事件持久化。
 *
 * <p><b>职责契约：</b>业务边界：本类只处理已通过方向和 XSD 校验的登录/退出申请，
 * 以及票交所主动下发的 CCM007 强制退出通知；按报文头渠道维护会话状态，
 * 生成 CCM006 并按内部/外部目标投递；不修改票据状态、不创建业务案例。
 * <p><b>结构说明：</b>核心协作者包括会话 Mapper、报文留痕、报文号、报文头工厂、公共控制 XML 组装器、
 * 业务日期服务、Outbox、主键序列和运行配置；入口为 {@code handle} 和 {@code applyForcedLogout}。
 * <p><b>关键不变量：</b>一个渠道最多一行会话；登录/退出、CCM005 状态、CCM006 报文、会话事件和 Outbox
 * 必须同事务提交；重复登录/退出按幂等成功处理；CCM007 与 FORCED_OUT 会话、强制退出事件必须同事务提交；
 * 外部目标未配置回调地址时不得留下半会话状态。
 */
@Service
public class ChannelSessionService {
    private static final String CCM006 = "CCM.006.002";
    private static final String LOGGED_IN = "LOGGED_IN";
    private static final String LOGGED_OUT = "LOGGED_OUT";
    private static final String FORCED_OUT = "FORCED_OUT";
    private static final String FORCED_LOGOUT = "FORCED_LOGOUT";
    private static final String LOGIN = "TM00";
    private static final String LOGOUT = "TM01";
    private static final String SESSION_SEQUENCE = "CHANNEL_SESSION";
    private static final String EVENT_SEQUENCE = "CHANNEL_SESSION_EVENT";

    private final ChannelSessionMapper sessionMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final PublicControlXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final BusinessDateService businessDateService;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final Ccm013DownlinkService ccm013DownlinkService;
    private final com.finance.billsim.persistence.mapper.BusinessSubjectMapper subjectMapper;
    private final SequenceSource sequenceSource;
    private final Clock clock;
    private final ConcurrentHashMap<String, ReentrantLock> channelLocks =
        new ConcurrentHashMap<String, ReentrantLock>();

    /**
     * 构造渠道会话服务（测试兼容重载，未注入运行时路由策略时回退读取启动配置）。
     */
    public ChannelSessionService(
        ChannelSessionMapper sessionMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        PublicControlXmlWriter xmlWriter,
        OutboxService outboxService,
        BusinessDateService businessDateService,
        SimulatorProperties properties,
        Ccm013DownlinkService ccm013DownlinkService,
        com.finance.billsim.persistence.mapper.BusinessSubjectMapper subjectMapper,
        SequenceSource sequenceSource,
        Clock clock
    ) {
        this(
            sessionMapper,
            messageMapper,
            messageRecorder,
            messageIdService,
            headerFactory,
            xmlWriter,
            outboxService,
            businessDateService,
            properties,
            null,
            ccm013DownlinkService,
            subjectMapper,
            sequenceSource,
            clock
        );
    }

    /**
     * 构造渠道会话服务并保存运行期协作者。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库、不生成报文。
     *
     * @param sessionMapper 会话和事件持久化接口。
     * @param messageMapper 报文状态更新接口。
     * @param messageRecorder 报文和原始载荷留痕组件。
     * @param messageIdService 报文标识号生成组件。
     * @param headerFactory 191 字节报文头工厂。
     * @param xmlWriter 公共控制 XML 组装器。
     * @param outboxService 事务性下行队列组件。
     * @param businessDateService 票交所业务日期和系统状态读取服务。
     * @param properties 仿真器运行配置。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param ccm013DownlinkService CCM013 证书通知下行服务。
     * @param subjectMapper 业务主体持久化接口。
     * @param sequenceSource 会话和事件主键序列来源。
     * @param clock 统一业务时钟。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public ChannelSessionService(
        ChannelSessionMapper sessionMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        PublicControlXmlWriter xmlWriter,
        OutboxService outboxService,
        BusinessDateService businessDateService,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        Ccm013DownlinkService ccm013DownlinkService,
        com.finance.billsim.persistence.mapper.BusinessSubjectMapper subjectMapper,
        SequenceSource sequenceSource,
        Clock clock
    ) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.businessDateService = businessDateService;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.ccm013DownlinkService = ccm013DownlinkService;
        this.subjectMapper = subjectMapper;
        this.sequenceSource = sequenceSource;
        this.clock = clock;
    }

    /**
     * 判断指定渠道当前是否处于已登录状态。
     *
     * <p>实现要点：只读取会话行并比较 `LOGGED_IN`；未登记会话、退出、强制退出都返回 false，
     * 供 CCM007 强制退出前校验目标渠道确实在线。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 已登录返回 true。
     */
    public boolean isLoggedIn(String channelCode) {
        if (channelCode == null || channelCode.trim().isEmpty()) {
            return false;
        }
        ChannelSessionRecord session = sessionMapper.findByChannel(channelCode.trim());
        return session != null && LOGGED_IN.equals(session.getSessionStatus());
    }

    /**
     * 读取指定渠道当前的会话状态（保留 FORCED_OUT，不再折叠为 LOGGED_OUT）。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回 `LOGGED_IN`、`FORCED_OUT` 或 `LOGGED_OUT`。
     */
    public String sessionStatusOf(String channelCode) {
        if (channelCode == null || channelCode.trim().isEmpty()) {
            return LOGGED_OUT;
        }
        ChannelSessionRecord session = sessionMapper.findByChannel(channelCode.trim());
        if (session == null || session.getSessionStatus() == null
            || session.getSessionStatus().trim().isEmpty()) {
            return LOGGED_OUT;
        }
        return session.getSessionStatus();
    }

    /**
     * 处理一条 CCM005 登录/退出申请，生成 CCM006 应答并更新渠道会话。
     *
     * <p>实现要点：先锁定渠道会话行并在必要时插入占位行；按 TM00/TM01 和当前状态确定幂等结果；
     * 生成 CCM006、登记内部记录或外部 Outbox；最后更新会话、写事件并标记 CCM005 完成。
     *
     * <p>失败语义：渠道或动作非法、外部回调地址未配置、会话版本冲突时抛出
     * BusinessValidationException，入站事务整体回滚，不留下半登录状态。
     *
     * @param source 已留痕的 CCM005 上行报文。
     * @param request 已解析的登录/退出字段。
     *
     * @return 返回处理结果说明。
     */
    @Transactional
    public String handle(MessageRecord source, ParsedXmlMessage request) {
        String channelCode = requireChannel(source);
        com.finance.billsim.domain.BusinessChannelRecord channelRecord =
            subjectMapper.findChannel(channelCode);
        if (channelRecord == null && properties.findByChannelCode(channelCode) == null) {
            throw new BusinessValidationException(
                "CHANNEL_UNKNOWN",
                "渠道 " + channelCode + " 未登记，禁止办理登录/退出"
            );
        }
        if (channelRecord != null) {
            String status = channelRecord.getChannelStatus();
            if ("INACTIVE".equalsIgnoreCase(status) || "ST02".equalsIgnoreCase(status)) {
                throw new BusinessValidationException(
                    "CHANNEL_INACTIVE",
                    "渠道 " + channelCode + " 已停用，禁止办理登录/退出"
                );
            }
            String channelType = channelRecord.getChannelType() == null
                ? ""
                : channelRecord.getChannelType().trim().toUpperCase();
            if ("MT05".equals(channelType) || "SUPPLY_CHAIN".equals(channelType)) {
                throw new BusinessValidationException(
                    "CHANNEL_TYPE_NOT_APPLICABLE",
                    "按 CPES 附录1 规范，供应链平台渠道（MT05）不适用 CCM.005 登录/退出：" + channelCode
                );
            }
        }
        String actionType = requireActionType(request.getActionType());
        lockChannel(channelCode);
        ChannelSessionRecord session = lockOrCreateSession(
            channelCode,
            participantCode(source)
        );

        SessionTransition transition = evaluate(session.getSessionStatus(), actionType);
        boolean firstLogin = LOGIN.equals(actionType)
            && "LOGIN_SUCCESS".equals(transition.getEventType())
            && sessionMapper.countLoginSuccessEvents(channelCode) == 0;
        LocalDateTime now = LocalDateTime.now(clock);
        String processMessage = transition.getProcessMessage();
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ccm006Down(
            messageId,
            now,
            source.getMessageId(),
            source.getMessageCreatedAt(),
            properties.getSuccessCode(),
            processMessage,
            actionType,
            businessDateService.currentDate(),
            businessDateService.currentStatus()
        );

        boolean internal = properties.isInternalSimulatedTarget(channelCode);
        boolean hasEndpoint = endpointPolicy != null
            ? endpointPolicy.hasEndpointFor(channelCode)
            : !isBlank(properties.getDownlinkEndpointUrl());
        if (!internal && !hasEndpoint) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
            );
        }
        TransportHeader header = headerFactory.outgoing(
            CCM006,
            messageId,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            "D"
        );
        Long rootMessageId = source.getRootMessageId() == null
            ? source.getId()
            : source.getRootMessageId();
        MessageRecord response = messageRecorder.recordGenerated(
            CCM006,
            xml,
            header,
            source.getCorrelationId(),
            rootMessageId,
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirection(channelCode),
            internal ? "COMPLETED" : "GENERATED"
        );
        outboxService.enqueueToA(response, 1);

        applyTransition(session, transition, actionType, source, response, now);
        if (sessionMapper.update(session) != 1) {
            throw new BusinessValidationException(
                "SESSION_CONCURRENT_UPDATE",
                "渠道会话已被其他请求修改，请稍后重试"
            );
        }
        recordEvent(session, transition, actionType, source, response, now);
        boolean platformChannel = isPlatformChannel(channelRecord);
        if (firstLogin && !platformChannel) {
            // 首次登录成功后按公共控制分册 5.13 向银行、非银、资管、存托类渠道下发票交所当前证书
            // （供应链平台 MT05 与 B2B 平台 MT06 由 CCM.013 证书绑定成功时单独下发）。
            ccm013DownlinkService.sendToChannel(
                channelCode,
                "CC00",
                java.util.Collections.emptyList(),
                source
            );
        }
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSuccessCode(),
            properties.getSuccessCode(),
            null
        );
        return transition.getResultMessage();
    }

    /**
     * 应用 CCM.007.002 强制退出，把目标渠道会话置为 `FORCED_OUT` 并追加强制退出事件。
     *
     * <p>实现要点：与 CCM007 报文生成处于同一事务；按渠道加锁并读取/创建会话行，
     * 更新强制退出时间、退出时间和系统日期状态；事件关联 CCM007 报文实例，
     * 不改写最近一次 CCM005/CCM006 摘要，避免页面把强制退出误认为渠道主动退出。
     *
     * <p>失败语义：渠道非法、通知报文缺失或会话版本冲突时抛出 BusinessValidationException，
     * 由外层事务回滚 CCM007 报文和 Outbox，不留下“已通知但未退出”的半状态。
     *
     * @param channelCode 目标业务办理渠道代码。
     * @param notice 已留痕的 CCM007 下行报文。
     * @param reason 强制退出原因，写入会话事件。
     */
    @Transactional
    public void applyForcedLogout(
        String channelCode,
        MessageRecord notice,
        String reason
    ) {
        String target = requireChannelCode(channelCode);
        if (notice == null) {
            throw new BusinessValidationException(
                "SESSION_FORCE_LOGOUT_NOTICE_MISSING",
                "强制退出通知报文不存在，无法更新渠道会话"
            );
        }
        lockChannel(target);
        ChannelSessionRecord session = lockOrCreateSession(
            target,
            forcedParticipantCode(notice)
        );
        LocalDateTime now = LocalDateTime.now(clock);
        session.setSessionStatus(FORCED_OUT);
        session.setForcedOutAt(now);
        session.setLogoutAt(now);
        session.setSystemDate(businessDateService.currentDate());
        session.setSystemStatus(businessDateService.currentStatus());
        session.setUpdatedAt(now);
        if (sessionMapper.update(session) != 1) {
            throw new BusinessValidationException(
                "SESSION_CONCURRENT_UPDATE",
                "渠道会话已被其他请求修改，请稍后重试"
            );
        }
        recordForcedLogoutEvent(session, notice, reason, now);
    }

    /**
     * 追加一条 CCM007 强制退出事件。
     *
     * <p>实现要点：事件只追加不更新；请求实例和报文标识指向 CCM007 下行报文，
     * 动作类型留空，原因保留票交所下发的退出原因，便于会话页回溯。
     *
     * @param session 已更新为强制退出的会话记录。
     * @param notice 已留痕的 CCM007 下行报文。
     * @param reason 强制退出原因。
     * @param now 本次处理时间。
     */
    private void recordForcedLogoutEvent(
        ChannelSessionRecord session,
        MessageRecord notice,
        String reason,
        LocalDateTime now
    ) {
        String detail = trimToNull(reason);
        ChannelSessionEventRecord event = new ChannelSessionEventRecord();
        event.setId(sequenceSource.next(EVENT_SEQUENCE));
        event.setChannelCode(session.getChannelCode());
        event.setEventType(FORCED_LOGOUT);
        event.setActionType(null);
        event.setRequestInstanceId(notice.getId());
        event.setResponseInstanceId(null);
        event.setRequestMessageId(notice.getMessageId());
        event.setResponseMessageId(null);
        event.setSystemDate(session.getSystemDate());
        event.setSystemStatus(session.getSystemStatus());
        event.setReason(detail == null
            ? "票交所下发 CCM.007.002 强制退出"
            : "票交所下发 CCM.007.002 强制退出：" + detail);
        event.setCreatedAt(now);
        sessionMapper.insertEvent(event);
    }

    /**
     * 按渠道获取进程内互斥锁，并在当前事务完成后释放。
     *
     * <p>实现要点：同一渠道的首次登录可能在会话行尚未提交时被第二个请求读到空行；
     * PostgreSQL 唯一键冲突会使整个事务进入 aborted 状态，不能在捕获后继续查询。因此这里用
     * 进程内锁把同渠道首次插入串行化到事务提交之后。模拟器按单实例运行，数据库唯一索引仍作为
     * 最终兜底；多实例部署需要改用数据库级锁或重试事务。
     *
     * @param channelCode 6 位业务办理渠道代码。
     */
    private void lockChannel(String channelCode) {
        ReentrantLock lock = channelLocks.computeIfAbsent(
            channelCode,
            key -> new ReentrantLock()
        );
        lock.lock();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    /**
                     * 在当前事务提交或回滚后释放渠道锁。
                     *
                     * <p>实现要点：无论业务成功还是回滚都释放锁，避免异常路径永久阻塞同渠道后续请求。
                     *
                     * @param status Spring 事务完成状态。
                     */
                    @Override
                    public void afterCompletion(int status) {
                        lock.unlock();
                    }
                }
            );
        } else {
            lock.unlock();
        }
    }

    /**
     * 加锁读取渠道会话；首次登录/退出或首次强制退出时插入占位行并由唯一索引兜底并发。
     *
     * <p>实现要点：先通过行锁读取渠道会话；没有会话时插入 `LOGGED_OUT` 占位行，
     * 唯一键冲突时重新加锁读取，避免把并发首次登录暴露成数据库异常。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param participantCode 9 位机构参与者代码，可为空。
     *
     * @return 返回已加锁的会话记录。
     */
    private ChannelSessionRecord lockOrCreateSession(
        String channelCode,
        String participantCode
    ) {
        ChannelSessionRecord session = sessionMapper.lockByChannel(channelCode);
        if (session != null) {
            return session;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        ChannelSessionRecord created = new ChannelSessionRecord();
        created.setId(sequenceSource.next(SESSION_SEQUENCE));
        created.setChannelCode(channelCode);
        created.setParticipantCode(participantCode);
        created.setSessionStatus(LOGGED_OUT);
        created.setLastAction(null);
        created.setVersionNo(0L);
        created.setCreatedAt(now);
        created.setUpdatedAt(now);
        try {
            sessionMapper.insert(created);
            return created;
        } catch (DuplicateKeyException exception) {
            // PostgreSQL 在唯一键冲突后会把事务标记为 aborted；进程内锁正常情况下不会走到这里，
            // 多实例或外部并发时直接回滚本次入站，避免在 aborted 事务上继续查询。
            throw new BusinessValidationException(
                "SESSION_CONCURRENT_LOGIN",
                "渠道会话并发创建，请重试"
            );
        }
    }

    /**
     * 根据当前会话状态和本次动作确定目标状态与幂等结果。
     *
     * <p>实现要点：登录/退出均按幂等成功处理；重复登录保持 LOGGED_IN，重复退出保持 LOGGED_OUT；
     * 首次退出没有会话时按已退出处理；强制退出后可重新登录。
     *
     * @param currentStatus 当前会话状态，可能为空。
     * @param actionType TM00 登录或 TM01 退出。
     *
     * @return 返回本次状态迁移、事件类型和可读说明。
     */
    private SessionTransition evaluate(String currentStatus, String actionType) {
        boolean loggedIn = LOGGED_IN.equals(currentStatus);
        boolean forcedOut = FORCED_OUT.equals(currentStatus);
        if (LOGIN.equals(actionType)) {
            if (loggedIn) {
                return new SessionTransition(
                    LOGGED_IN,
                    "DUPLICATE_LOGIN",
                    "重复登录，会话保持",
                    "已保持登录状态",
                    false,
                    false
                );
            }
            return new SessionTransition(
                LOGGED_IN,
                "LOGIN_SUCCESS",
                "登录成功",
                "已登录",
                true,
                false
            );
        }
        if (loggedIn || forcedOut) {
            return new SessionTransition(
                LOGGED_OUT,
                "LOGOUT_SUCCESS",
                "退出成功",
                "已退出",
                false,
                true
            );
        }
        if (LOGGED_OUT.equals(currentStatus)) {
            return new SessionTransition(
                LOGGED_OUT,
                "DUPLICATE_LOGOUT",
                "当前已退出",
                "当前已退出",
                false,
                true
            );
        }
        return new SessionTransition(
            LOGGED_OUT,
            "LOGOUT_SUCCESS",
            "退出成功",
            "已退出",
            false,
            true
        );
    }

    /**
     * 把状态迁移结果写入会话记录，保留首次创建时间和并发版本号。
     *
     * <p>实现要点：更新最近动作、请求/应答摘要、登录时间、退出时间、系统日期/状态；
     * 重新登录时清空强制退出时间，退出时保留历史登录时间。
     *
     * @param session 待更新的会话记录。
     * @param transition 本次状态迁移。
     * @param actionType 本次动作类型。
     * @param source 当前 CCM005 报文。
     * @param response 已生成的 CCM006 报文。
     * @param now 本次处理时间。
     */
    private void applyTransition(
        ChannelSessionRecord session,
        SessionTransition transition,
        String actionType,
        MessageRecord source,
        MessageRecord response,
        LocalDateTime now
    ) {
        session.setParticipantCode(participantCode(source));
        session.setSessionStatus(transition.getTargetStatus());
        session.setLastAction(actionType);
        session.setLastRequestMessageId(source.getMessageId());
        session.setLastRequestInstanceId(source.getId());
        session.setLastRequestAt(now);
        session.setLastResponseMessageId(response.getMessageId());
        session.setLastResponseInstanceId(response.getId());
        session.setLastResponseCode(response.getProcessingResultCode());
        session.setLastResponseMessage(transition.getProcessMessage());
        if (transition.isSetLoginAt()) {
            session.setLoginAt(now);
        }
        if (transition.isSetLogoutAt()) {
            session.setLogoutAt(now);
        }
        if (LOGIN.equals(session.getLastAction())) {
            session.setForcedOutAt(null);
        }        session.setSystemDate(businessDateService.currentDate());
        session.setSystemStatus(businessDateService.currentStatus());
        session.setUpdatedAt(now);
    }

    /**
     * 追加一条会话事件，关联 CCM005/CCM006 报文实例和本次系统状态。
     *
     * <p>实现要点：事件只追加不更新；主键由独立序列分配，原因字段写入本次可读处理说明。
     *
     * @param session 已更新的会话记录。
     * @param transition 本次状态迁移。
     * @param actionType 本次动作类型。
     * @param source 当前 CCM005 报文。
     * @param response 已生成的 CCM006 报文。
     * @param now 本次处理时间。
     */
    private void recordEvent(
        ChannelSessionRecord session,
        SessionTransition transition,
        String actionType,
        MessageRecord source,
        MessageRecord response,
        LocalDateTime now
    ) {
        ChannelSessionEventRecord event = new ChannelSessionEventRecord();
        event.setId(sequenceSource.next(EVENT_SEQUENCE));
        event.setChannelCode(session.getChannelCode());
        event.setEventType(transition.getEventType());
        event.setActionType(actionType);
        event.setRequestInstanceId(source.getId());
        event.setResponseInstanceId(response.getId());
        event.setRequestMessageId(source.getMessageId());
        event.setResponseMessageId(response.getMessageId());
        event.setSystemDate(session.getSystemDate());
        event.setSystemStatus(session.getSystemStatus());
        event.setReason(transition.getProcessMessage());
        event.setCreatedAt(now);
        sessionMapper.insertEvent(event);
    }

    /**
     * 从当前 CCM005 报文头读取并校验 6 位渠道代码。
     *
     * <p>实现要点：优先使用报文头 SenderID；为空时回退参与者代码，但只接受 6 位数字；
     * 票交所自身不能作为登录渠道。
     *
     * @param source 当前 CCM005 报文。
     *
     * @return 返回合法的 6 位渠道代码。
     */
    private String requireChannel(MessageRecord source) {
        String channelCode = trimToNull(source.getSenderChannelCode());
        if (channelCode == null) {
            channelCode = trimToNull(source.getSenderParticipantCode());
        }
        return requireChannelCode(channelCode);
    }

    /**
     * 校验渠道代码为 6 位数字且不是票交所。
     *
     * <p>实现要点：空值、非 6 位数字和票交所自身都返回稳定错误码；登录/退出和 CCM007
     * 强制退出共用同一校验，避免页面或报文头把票交所当作业务渠道。
     *
     * @param value 待校验的渠道代码。
     *
     * @return 返回合法的 6 位渠道代码。
     */
    private String requireChannelCode(String value) {
        String channelCode = trimToNull(value);
        if (channelCode == null
            || !channelCode.matches("[0-9]{6}")
            || channelCode.equals(properties.getExchangeChannelCode())) {
            throw new BusinessValidationException(
                "SESSION_CHANNEL_INVALID",
                "渠道代码必须为 6 位数字且不能是票交所"
            );
        }
        return channelCode;
    }

    /**
     * 校验登录/退出动作类型。
     *
     * <p>实现要点：只接受 TM00/TM01；XSD 已做枚举校验，这里保留服务层保护管理端构造入口。
     *
     * @param value 报文体中的 TpMk。
     *
     * @return 返回规范化后的动作类型。
     */
    private String requireActionType(String value) {
        String actionType = trimToNull(value);
        if (!LOGIN.equals(actionType) && !LOGOUT.equals(actionType)) {
            throw new BusinessValidationException(
                "SESSION_ACTION_INVALID",
                "登录/退出操作类型必须为 TM00 或 TM01"
            );
        }
        return actionType;
    }

    /**
     * 从 CCM007 下行报文读取 9 位机构参与者代码。
     *
     * <p>实现要点：只接受 9 位数字；动态外部渠道未配置参与机构时，报文接收参与者
     * 会回退为 6 位渠道代码，此时返回 null，不把渠道代码写入参与者字段。
     *
     * @param notice 已留痕的 CCM007 下行报文。
     *
     * @return 返回 9 位机构参与者代码或 null。
     */
    private String forcedParticipantCode(MessageRecord notice) {
        String participantCode = trimToNull(notice.getReceiverParticipantCode());
        return participantCode != null && participantCode.matches("[0-9]{9}")
            ? participantCode
            : null;
    }

    /**
     * 从报文头发送参与者读取 9 位机构参与者代码。
     *
     * <p>实现要点：只接受 9 位数字；未知渠道在报文中可能只有 6 位渠道代码，此时返回 null，
     * 不把渠道代码伪造成机构参与者代码。
     *
     * @param source 当前 CCM005 报文。
     *
     * @return 返回 9 位机构参与者代码或 null。
     */
    private String participantCode(MessageRecord source) {
        String participantCode = trimToNull(source.getSenderParticipantCode());
        return participantCode != null && participantCode.matches("[0-9]{9}")
            ? participantCode
            : null;
    }

    /**
     * 把目标渠道映射为前端展示的逻辑方向。
     *
     * <p>实现要点：机构 A 使用 EX_TO_A，机构 B 使用 EX_TO_B，其余使用 EX_TO_EXT。
     *
     * @param targetChannel 目标渠道代码。
     *
     * @return 返回逻辑方向代码。
     */
    private String logicalDirection(String targetChannel) {
        if (properties.isParticipantAChannel(targetChannel)) {
            return "EX_TO_A";
        }
        if (targetChannel.equals(properties.getParticipantB().getChannelCode())) {
            return "EX_TO_B";
        }
        return "EX_TO_EXT";
    }

    /**
     * 判断渠道是否属于供应链平台（MT05）或 B2B 平台（MT06）。
     *
     * @param channelRecord 渠道主数据记录，可为空。
     * @return 属于平台类渠道返回 true。
     */
    private boolean isPlatformChannel(
        com.finance.billsim.domain.BusinessChannelRecord channelRecord
    ) {
        if (channelRecord == null || channelRecord.getChannelType() == null) {
            return false;
        }
        String type = channelRecord.getChannelType().trim();
        return "MT05".equalsIgnoreCase(type)
            || "SUPPLY_CHAIN".equalsIgnoreCase(type)
            || "MT06".equalsIgnoreCase(type)
            || "B2B".equalsIgnoreCase(type);
    }

    /**
     * 判断字符串是否为空白。
     *
     * <p>实现要点：null、空串和仅空格都视为空白。
     *
     * @param value 待判断字符串。
     *
     * @return 空白返回 true。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 去除首尾空白并把空串转为 null。
     *
     * <p>实现要点：统一处理 null 和空白，避免把空字符串写入数据库。
     *
     * @param value 待处理字符串。
     *
     * @return 返回处理后的字符串或 null。
     */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * 一次登录/退出迁移的目标状态、事件类型和可读说明。
     *
     * <p><b>职责契约：</b>内部值对象：只承载状态机计算出的字段，不访问数据库或生成报文。
     * <p><b>结构说明：</b>字段包括目标状态、事件类型、处理说明、结果说明、是否刷新登录时间和是否刷新退出时间。
     * <p><b>关键不变量：</b>目标状态只能取 LOGGED_IN/LOGGED_OUT；事件类型和说明必须成对出现。
     */
    private static final class SessionTransition {
        private final String targetStatus;
        private final String eventType;
        private final String processMessage;
        private final String resultMessage;
        private final boolean setLoginAt;
        private final boolean setLogoutAt;

        /**
         * 构造一次状态迁移结果。
         *
         * <p>实现要点：保存状态机计算结果，构造过程不产生副作用。
         *
         * @param targetStatus 目标会话状态。
         * @param eventType 会话事件类型。
         * @param processMessage 写入 CCM006 PrcMsg 的说明。
         * @param resultMessage 返回给调用方的处理说明。
         * @param setLoginAt 是否刷新登录时间。
         * @param setLogoutAt 是否刷新退出时间。
         */
        private SessionTransition(
            String targetStatus,
            String eventType,
            String processMessage,
            String resultMessage,
            boolean setLoginAt,
            boolean setLogoutAt
        ) {
            this.targetStatus = targetStatus;
            this.eventType = eventType;
            this.processMessage = processMessage;
            this.resultMessage = resultMessage;
            this.setLoginAt = setLoginAt;
            this.setLogoutAt = setLogoutAt;
        }

        /**
         * 返回目标会话状态。
         *
         * <p>实现要点：直接读取构造时保存的值。
         *
         * @return 目标状态。
         */
        private String getTargetStatus() {
            return targetStatus;
        }

        /**
         * 返回会话事件类型。
         *
         * <p>实现要点：直接读取构造时保存的值。
         *
         * @return 事件类型。
         */
        private String getEventType() {
            return eventType;
        }

        /**
         * 返回写入 CCM006 的处理说明。
         *
         * <p>实现要点：直接读取构造时保存的值。
         *
         * @return 处理说明。
         */
        private String getProcessMessage() {
            return processMessage;
        }

        /**
         * 返回调用方结果说明。
         *
         * <p>实现要点：直接读取构造时保存的值。
         *
         * @return 结果说明。
         */
        private String getResultMessage() {
            return resultMessage;
        }

        /**
         * 判断是否刷新登录时间。
         *
         * <p>实现要点：直接读取构造时保存的值。
         *
         * @return 需要刷新返回 true。
         */
        private boolean isSetLoginAt() {
            return setLoginAt;
        }

        /**
         * 判断是否刷新退出时间。
         *
         * <p>实现要点：直接读取构造时保存的值。
         *
         * @return 需要刷新返回 true。
         */
        private boolean isSetLogoutAt() {
            return setLogoutAt;
        }
    }
}
