package com.demo.bill.handler;

import com.demo.bill.annotation.MsgHandler;
import com.demo.bill.dto.Nes006EndorsementDto;

/**
 * 验证场景汇总：
 * - F-02 行号旁 ⚡ 小闪电：类定义处自动挂 1 个 ⚡（同类中多次出现 nes006 / NES.006.001 会自动去重不刷屏）
 * - F-01 宽容报文号 & 码值行内翻译：支持 nes006 / NES_006 / ces004 / su01 / em01（大小写不敏感）
 * - D-022 跳过注释：下面注释里的 EM01、NES.006.001 不会被重复标注行内中文
 * - Ctrl+Q 悬停：把光标放到 SU00 / TDD01 / AC01 / nes006 上按 Ctrl+Q 可查看同组全量官方枚举
 */
@MsgHandler("nes006")
public class Nes006Handler {

    // 注释中的 EM01 和 NES.006.001 应被跳过，不会叠字
    public static final String MSG_ENDORSE = "nes006";
    public static final String MSG_ENDORSE_ALT = "NES_006";
    public static final String MSG_REPO_QUOTE = "ces004";
    public static final String MSG_REDISCOUNT = "CES.020.002";

    public String checkEndorsement(Nes006EndorsementDto dto) {
        String media = "me02";
        String billType = "ac01";
        String banMark = "em01";
        String signAccept = "su00";
        String signReject = "su01";
        String settleMode = "st01";
        String repoDir = "crd02";
        String customFlag = "MY_CUSTOM_FLAG";

        if (banMark.equalsIgnoreCase(dto.getBnedMtmrk())) {
            return "REJECT:" + signReject + " (不得转让票据不可背书)";
        }
        return "READY:" + MSG_ENDORSE + "|" + media + "|" + billType + "|" + settleMode + "|" + repoDir + "|" + signAccept + "|" + customFlag;
    }
}
