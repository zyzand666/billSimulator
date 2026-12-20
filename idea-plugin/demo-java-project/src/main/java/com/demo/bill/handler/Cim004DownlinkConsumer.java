package com.demo.bill.handler;

import com.demo.bill.annotation.MsgHandler;

/**
 * 模拟异步下行消费者：
 * 把鼠标移到下方三个方法行号旁的 ⚡ 小闪电图标点击，可直接选择：
 * 1) 查看官方 XSD 标准 XML 样例与核心字段速查
 * 2) 向当前绑定渠道（100596）推送一条带真实 SM2 签名的合规模拟下行！
 */
public class Cim004DownlinkConsumer {

    @MsgHandler("cim004")
    public void handleCim004Downlink(String rawXml) {
        String okCode = "SU00";
        String rejectCode = "SU01";
        System.out.println("[CIM004] 异步消费通用应答报文，支持状态：" + okCode + "/" + rejectCode + "，长度=" + rawXml.length());
    }

    public void handleCas001Clearing(String rawXml) {
        String settleCode = "RE1021";
        System.out.println("[CAS001] 异步消费清算结果通知，业务码：" + settleCode + "，长度=" + rawXml.length());
    }

    public void handleCes006RepoDeal(String rawXml) {
        String tradeType = "BT02";
        String settleSpeed = "TS01";
        System.out.println("[CES006] 异步消费质押式回购成交单：" + tradeType + "/" + settleSpeed + "，长度=" + rawXml.length());
    }
}
