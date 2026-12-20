package com.finance.billsim.web;

import lombok.Data;

/**
 * 公共控制页面提交的单个营业日日期项。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载 CCM.001.002 弹窗中一行日期输入的字符串，
 * 日期格式、节假日标识和重复性由服务层校验并转换为领域数据。
 * <p><b>结构说明：</b>字段为营业日期 {@code date} 和节假日标识 {@code holidayMark}；
 * 页面以动态行方式提交，允许一次发送多个日期。
 * <p><b>关键不变量：</b>请求对象不决定投递路由；内部/外部只由目标渠道和运行配置决定。
 */
@Data
public class PublicControlBusinessDayRequest {
    private String date;
    private String holidayMark;
}
