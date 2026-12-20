package com.finance.billsim.service;

import java.util.List;
import lombok.Value;

/**
 * 业务发起弹窗分页查询票据候选结果。
 */
@Value
public class BusinessInitiationBillPage {
    List<BusinessInitiationBill> items;
    long total;
    int page;
    int size;
    boolean hasMore;
}
