package com.demo.bill;

import com.demo.bill.dto.Nes006EndorsementDto;
import com.demo.bill.handler.Cim004DownlinkConsumer;
import com.demo.bill.handler.Nes006Handler;

/**
 * 插件全功能实机验证入口（JDK 1.8 直接右键 Run 或 Debug 即可）。
 *
 * 建议按以下 5 步逐项体验：
 * 1. 直接 Run：在下方 Console 日志中点击蓝色 30 位票号、33 位 MsgId 和 DVP_ON_HOLIDAY / XML_BOM_INVALID 错误码超链接；
 * 2. 在下方标注 "👉 断点" 的行打断点并 Debug：
 *    - 右键 String 变量 `splitPackageNo` -> 点击 "CPES: 透视仿真器实时票据"
 *    - 右键业务对象 `dto` -> 自动探测内部 cdNo 与 cdRange 并高亮对应子票区间！
 *    - 右键 String 变量 `brokenXml` -> 点击 "CPES: 预检变量 XML（XSD & 191B）" 查看无状态 XSD 体检报错！
 * 3. 按两次 Shift（Search Everywhere）切到 CPES 页签：输入 "背书"、"回购"、"SU01" 或粘贴 30 位票号；
 * 4. 点右侧 CPES 工具窗 -> 「🩺 渠道体检」Tab -> 输入 100596 点击「一键渠道体检」；
 * 5. 在浏览器打开 http://localhost:8080 改一下参数配置或默认应答策略，观察 IDEA 右下角防背刺气泡和底部状态栏业务日！
 */
public class DemoPluginVerificationApp {

    public static void main(String[] args) {
        // 来自本机 localhost:8080 达梦数据库的真实存量票号与报文 ID
        String splitPackageNo = "631329009992120261130000008010";
        String acceptedPackageNo = "500000002322920261203000000010";
        String realMsgId = "000000000000000202612040000016034";

        Nes006EndorsementDto dto = new Nes006EndorsementDto();
        dto.setCdNo(splitPackageNo);
        dto.setCdRange("000000000001,000001000000");
        dto.setCdAmt("10000.00");
        dto.setBnedMtmrk("EM00");
        dto.setDsctInt("125.50");
        dto.setSgnUpMk("SU00");

        // 故意缺少 <?xml ...?> 声明且节点不完整的报文片段，用于在 Debug 中右键做 F-03 XSD 体检
        String brokenXml = "  <Document><MainBody><MsgId><Id>" + realMsgId + "</Id></MsgId></MainBody></Document>";

        // 👉 断点 1：在这里打断点，右键 splitPackageNo / dto / brokenXml 验证 F-05 实时透视与 F-03 XSD 体检！
        Nes006Handler handler = new Nes006Handler();
        String checkResult = handler.checkEndorsement(dto);

        // 以下 Console 日志中的票号、MsgId 与错误码都会自动变成可点击蓝色超链接（F-04）
        System.out.println("============================================================");
        System.out.println("[DEMO] 背书预检结果: " + checkResult);
        System.out.println("[DEMO] 点击透视拆包多子票主档 -> packageNo=" + splitPackageNo);
        System.out.println("[DEMO] 点击透视已承兑票据主档 -> packageNo=" + acceptedPackageNo);
        System.out.println("[DEMO] 点击透视真实报文详情   -> msgId=" + realMsgId);
        System.out.println("[DEMO] 点击查看错误码修复指南 -> errorCode=DVP_ON_HOLIDAY");
        System.out.println("[DEMO] 点击查看错误码修复指南 -> errorCode=XML_BOM_INVALID");
        System.out.println("[DEMO] 点击查看错误码修复指南 -> errorCode=CHANNEL_NOT_LOGGED_IN");
        System.out.println("============================================================");

        Cim004DownlinkConsumer consumer = new Cim004DownlinkConsumer();
        // 👉 断点 2：模拟异步消费
        consumer.handleCim004Downlink(brokenXml);
    }
}
