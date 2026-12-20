package com.finance.billsim.service;

/**
 * 入站报文唯一索引冲突的内部异常。
 *
 * <p><b>职责契约：</b>内部异常：只承载重复的报文标识号和底层唯一键异常，供
 * {@link InboundMessageService} 在事务外生成重复确认；不携带业务状态，也不直接返回给接口。
 * <p><b>结构说明：</b>唯一字段为 {@code messageId}，原异常保留在 cause 中。
 * <p><b>关键不变量：</b>该异常必须在原入站事务回滚后处理，不能在已 aborted 的事务中继续查询。
 */
public class DuplicateMessageException extends RuntimeException {
    private final String messageId;

    /**
     * 构造重复报文异常。
     *
     * <p>实现要点：保存重复的报文标识号和底层异常，供外层查找首次处理的报文。
     *
     * @param messageId 重复的报文标识号。
     * @param cause 底层唯一键异常。
     */
    public DuplicateMessageException(String messageId, Throwable cause) {
        super("上行报文 ID 重复：" + messageId, cause);
        this.messageId = messageId;
    }

    /**
     * 返回重复的报文标识号。
     *
     * <p>实现要点：直接读取构造时保存的值。
     *
     * @return 报文标识号。
     */
    public String getMessageId() {
        return messageId;
    }
}
