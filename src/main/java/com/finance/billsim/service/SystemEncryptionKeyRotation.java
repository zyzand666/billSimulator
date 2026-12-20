package com.finance.billsim.service;

/**
 * 票据业务系统 SM2 加密密钥轮换结果载体。
 *
 * <p><b>职责契约：</b>值对象边界：封装一次系统加密密钥轮换产生的旧公钥、新公钥与时间元数据，
 * 供 PKM.004.001 报文组装与接口响应回显，不携带任何私钥材料。
 * <p><b>结构说明：</b>只读字段包括归档旧公钥、当前新公钥、新密钥生成时间与旧密钥归档时间。
 * <p><b>关键不变量：</b>轮换后的新旧加密公钥均为合法 X.509 DER HEX 且彼此不同。
 */
public class SystemEncryptionKeyRotation {
    private final String previousPublicKey;
    private final String currentPublicKey;
    private final String rotatedAt;
    private final String previousArchivedAt;

    /**
     * 构造系统加密密钥轮换结果。
     *
     * <p>实现要点：只保存公开的公钥与文件时间戳元数据，不持有私钥引用。
     *
     * @param previousPublicKey 轮换前并已归档的旧系统加密公钥 DER HEX。
     * @param currentPublicKey 新生成并已生效的系统加密公钥 DER HEX。
     * @param rotatedAt 新加密密钥文件的生成时间（ISO 文本）。
     * @param previousArchivedAt 旧加密密钥文件的归档时间（ISO 文本）。
     */
    public SystemEncryptionKeyRotation(
        String previousPublicKey,
        String currentPublicKey,
        String rotatedAt,
        String previousArchivedAt
    ) {
        this.previousPublicKey = previousPublicKey;
        this.currentPublicKey = currentPublicKey;
        this.rotatedAt = rotatedAt;
        this.previousArchivedAt = previousArchivedAt;
    }

    /**
     * 返回已归档的旧系统加密公钥 DER HEX。
     *
     * @return 旧系统加密公钥标准 X.509 DER HEX。
     */
    public String getPreviousPublicKey() {
        return previousPublicKey;
    }

    /**
     * 返回新生效的系统加密公钥 DER HEX。
     *
     * @return 新系统加密公钥标准 X.509 DER HEX。
     */
    public String getCurrentPublicKey() {
        return currentPublicKey;
    }

    /**
     * 返回新加密密钥生效时间。
     *
     * @return ISO 时间文本。
     */
    public String getRotatedAt() {
        return rotatedAt;
    }

    /**
     * 返回旧加密密钥归档时间。
     *
     * @return ISO 时间文本。
     */
    public String getPreviousArchivedAt() {
        return previousArchivedAt;
    }
}
