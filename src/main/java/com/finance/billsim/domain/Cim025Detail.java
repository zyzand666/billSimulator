package com.finance.billsim.domain;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * CIM.025 票据详细信息中的参与方、历史行为和扩展信息快照。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只承载组装好的展示数据，不访问数据库、不生成 XML；
 * 参与方的直接/非直接主体编码由 {@link HistoryPartyInfo} 的字段组合表达。
 * <p><b>结构说明：</b>核心字段包括出票人、承兑人、收款人、解付行、贴现机构、持票人、
 * 票据历史行为列表、追索权范围和可选的查询/结算附加字段。
 * <p><b>关键不变量：</b>历史行为按发生时间升序；扩展信息只回放已登记的值，不得凭空生成。
 */
@Data
public class Cim025Detail {
    private HistoryPartyInfo drawer;
    private HistoryPartyInfo acceptor;
    private HistoryPartyInfo payee;
    private HistoryPartyInfo releaseBank;
    private HistoryPartyInfo discountBank;
    private HistoryPartyInfo holder;
    private String recourseScope;
    private List<Cim025History> history = new ArrayList<Cim025History>();
    private String deliveryOrderNo;
    private String processCode;
    private String processMessage;
    private boolean omitDraft;
}
