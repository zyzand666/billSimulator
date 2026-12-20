package com.finance.billsim.domain;

import java.time.LocalDate;
import lombok.Data;

/**
 * 公共控制营业日调整中的单个日期项。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存 CCM.001.002 的一个日期和节假日标识，
 * 日期合法性、重复项和枚举值由公共控制服务统一校验。
 * <p><b>结构说明：</b>字段为营业日期 {@code date} 和节假日标识 {@code holidayMark}，
 * 生成报文时映射为 {@code DtInf/Dt} 与 {@code DtInf/HldyMk}。
 * <p><b>关键不变量：</b>日期不得为空；节假日标识只允许 0（否）或 1（是）。
 */
@Data
public class PublicControlBusinessDay {
    private LocalDate date;
    private String holidayMark;
}
