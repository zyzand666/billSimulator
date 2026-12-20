package com.finance.billsim.service;

import com.finance.billsim.protocol.ProtocolException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 按报文编号绑定业务处理器并检测重复注册。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `SUPPORTED_CODES`、`handlers`；主要入口包括 `MessageHandlerRegistry`、`require`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class MessageHandlerRegistry {
    private static final String[] SUPPORTED_CODES = {
        "NES.001.001",
        "NES.002.001",
        "NES.003.001",
        "NES.004.001",
        "NES.005.001",
        "NES.006.001",
        "NES.007.001",
        "NES.008.001",
        "NES.009.001",
        "NES.010.001",
        "NES.011.001",
        "NES.012.001",
        "NES.013.001",
        "NES.014.001",
        "NES.015.001",
        "NES.016.001",
        "CES.001.002",
        "CES.004.002",
        "CES.007.002",
        "CES.011.002",
        "CES.013.002",
        "CES.015.002",
        "CES.017.002",
        "CES.019.002",
        "CES.020.002",
        "CES.022.002",
        "CES.025.002",
        "CES.028.002",
        "CES.030.002",
        "CES.031.002",
        "CES.033.002",
        "CES.035.002",
        "CES.036.002",
        "MEM.001.002",
        "MEM.002.002",
        "MEM.003.002",
        "MEM.004.002",
        "MEM.005.002",
        "MEM.006.001",
        "MEM.007.001",
        "MEM.008.001",
        "MEM.011.001",
        "MEM.013.001",
        "PAM.001.001",
        "PAM.002.001",
        "PAM.003.001",
        "CIM.023.001",
        "CIM.024.001",
        "CIM.031.001",
        "CIM.032.001",
        "CIM.002.002",
        "CIM.004.002",
        "CCM.005.002",
        "CCM.008.002",
        "CCM.009.002",
        "CCM.010.002",
        "CCM.013.002",
        "PKM.001.001",
        "PKM.003.001"
    };

    private final Map<String, MessageHandler> handlers = new HashMap<String, MessageHandler>();

    /**
     * 构造 `MessageHandlerRegistry` 并保存运行期协作者。注入内容包括：待处理的handler集合
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param handlerList 待处理的handler集合。
     */
    public MessageHandlerRegistry(List<MessageHandler> handlerList) {
        for (MessageHandler handler : handlerList) {
            for (String messageCode : SUPPORTED_CODES) {
                if (handler.supports(messageCode)) {
                    MessageHandler previous = handlers.put(messageCode, handler);
                    if (previous != null) {
                        throw new IllegalStateException("报文处理器重复注册：" + messageCode);
                    }
                }
            }
        }
    }

    /**
     * 校验`require`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回 `MessageHandler` 类型的处理结果。
     */
    public MessageHandler require(String messageCode) {
        MessageHandler handler = handlers.get(messageCode);
        if (handler == null) {
            throw new ProtocolException("HANDLER_NOT_FOUND", "未实现报文处理器：" + messageCode);
        }
        return handler;
    }

    /**
     * 返回当前已注册的全部 CPES 入站报文编号清单，供指挥大屏协议全景矩阵展示。
     *
     * @return 按登记顺序排列的不可变报文编号列表。
     */
    public List<String> supportedCodes() {
        return Collections.unmodifiableList(Arrays.asList(SUPPORTED_CODES));
    }
}
