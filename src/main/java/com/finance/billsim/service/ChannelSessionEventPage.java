package com.finance.billsim.service;

import com.finance.billsim.domain.ChannelSessionEventRecord;
import java.util.List;
import lombok.Value;

/**
 * 渠道会话事件分页结果。
 *
 * <p><b>职责契约：</b>接口边界：本类只承载一页会话事件和分页元数据，不修改会话状态。
 * <p><b>结构说明：</b>字段包括当前页事件、总数、页码和页大小；页码从 0 开始。
 * <p><b>关键不变量：</b>总数与列表来自同一筛选条件；页大小只能取服务端规范化的 20—100。
 */
@Value
public class ChannelSessionEventPage {
    List<ChannelSessionEventRecord> events;
    long total;
    int page;
    int size;
}
