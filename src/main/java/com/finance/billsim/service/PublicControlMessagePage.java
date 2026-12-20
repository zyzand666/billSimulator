package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import java.util.List;
import lombok.Value;

/**
 * 公共控制记录分页结果。
 *
 * <p><b>职责契约：</b>接口边界：本类只承载当前页报文、总条数、页码和页大小，
 * 供前端表格和分页条使用，不参与报文校验或投递。
 * <p><b>结构说明：</b>{@code records} 为当前页记录，{@code total} 为符合条件的总条数，
 * {@code page} 从 0 开始，{@code size} 为实际生效的页大小。
 * <p><b>关键不变量：</b>页大小最小为 20、最大为 100；返回的页码和页大小必须是服务层规范化后的值。
 */
@Value
public class PublicControlMessagePage {
    List<MessageRecord> records;
    long total;
    int page;
    int size;
}
