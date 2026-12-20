package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.stereotype.Component;

/**
 * CCM.005.002 登录/退出申请入站处理器。
 *
 * <p><b>职责契约：</b>业务边界：本类只识别 CCM005，把已通过协议校验的登录/退出申请交给
 * 渠道会话服务完成状态机、CCM006 应答和投递，不自行拼接 XML 或创建 Outbox。
 * <p><b>结构说明：</b>唯一协作者为 {@link ChannelSessionService}；入口为 {@code supports}
 * 和 {@code handle}。
 * <p><b>关键不变量：</b>一个报文编号只能绑定一个处理器；处理器不得绕过统一入站事务。
 */
@Component
public class Ccm005LoginHandler implements MessageHandler {
    private static final String CODE = "CCM.005.002";

    private final ChannelSessionService sessionService;

    /**
     * 构造登录/退出处理器并保存会话服务。
     *
     * <p>实现要点：只保存服务引用，构造过程不访问数据库。
     *
     * @param sessionService 渠道会话服务。
     */
    public Ccm005LoginHandler(ChannelSessionService sessionService) {
        this.sessionService = sessionService;
    }

    /**
     * 判断是否负责 CCM005。
     *
     * <p>实现要点：仅精确匹配 `CCM.005.002`，不接受简写或其他公共控制报文。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 匹配返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return CODE.equals(messageCode);
    }

    /**
     * 处理登录/退出上行报文。
     *
     * <p>实现要点：直接委托会话服务完成渠道、动作、幂等状态和 CCM006 投递；异常由入站事务统一回滚。
     *
     * @param source 已留痕的登录/退出上行报文。
     * @param request 已解析的登录/退出字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Override
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        return sessionService.handle(source, request);
    }
}
