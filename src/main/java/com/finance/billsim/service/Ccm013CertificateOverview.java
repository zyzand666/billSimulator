package com.finance.billsim.service;

import java.util.List;
import lombok.Value;

/**
 * 公共控制页数字证书总览。
 *
 * <p><b>职责契约：</b>接口边界：本类汇总票交所当前证书和全部渠道证书绑定历史，
 * 供 CCM013 下行弹窗、上行弹窗和证书面板使用；不生成报文、不修改注册表。
 * <p><b>结构说明：</b>{@code exchange} 是票交所当前签名证书；{@code bindings} 是渠道证书历史，
 * 按渠道代码和更新时间排序；页面按 {@code status} 区分当前生效、已替换和已撤销。
 * <p><b>关键不变量：</b>票交所证书来自本机真实生成的证书文件，渠道绑定状态来自注册表；
 * 两者都不能由页面提交值直接覆盖。
 */
@Value
public class Ccm013CertificateOverview {
    Ccm013CertificateInfo exchange;
    List<Ccm013CertificateBindingView> bindings;
}
