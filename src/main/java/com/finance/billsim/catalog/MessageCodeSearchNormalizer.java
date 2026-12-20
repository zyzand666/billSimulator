package com.finance.billsim.catalog;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 报文编号查询条件规范化工具。
 *
 * <p><b>职责契约：</b>协议查询辅助边界：把用户输入的无点号或混合大小写报文编号（如 `NES001`、
 * `nes001001`、`cim019.001`）规范化为带点号的 CPES 报文编号片段，供分页查询条件统一复用。
 * <p><b>结构说明：</b>只提供无状态静态方法 `normalize`，不访问数据库或外部配置。
 * <p><b>关键不变量：</b>输入为空白时返回空字符串；无法识别为 CPES 字母前缀加数字的文本保持去首尾空白后的原值。
 */
public final class MessageCodeSearchNormalizer {
    private static final Pattern PREFIX_DIGITS = Pattern.compile(
        "^([A-Za-z]{3})\\.?([0-9]{1,3})(?:\\.?([0-9]{1,3}))?$"
    );

    private MessageCodeSearchNormalizer() {}

    /**
     * 将用户输入的报文编号查询词规范化为带点号的 CPES 报文编号片段。
     *
     * <p>例如：`NES001` 规范为 `NES.001`，`nes001001` 规范为 `NES.001.001`，
     * `PAM01` 规范为 `PAM.01`；带点号或非编号文本保持原语义。
     *
     * @param raw 原始查询输入，可为空。
     *
     * @return 规范化后的查询片段；空或纯空白输入返回空字符串。
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        Matcher matcher = PREFIX_DIGITS.matcher(trimmed);
        if (!matcher.matches()) {
            return trimmed;
        }
        String family = matcher.group(1).toUpperCase(Locale.ROOT);
        String middle = matcher.group(2);
        String suffix = matcher.group(3);
        if (suffix != null && !suffix.isEmpty()) {
            return family + "." + middle + "." + suffix;
        }
        return family + "." + middle;
    }
}
