package com.demo.bill.dto;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlElement;
import javax.xml.bind.annotation.XmlRootElement;

/**
 * 模拟真实票据业务工程的 JAXB 报文实体 DTO：
 * 1. 验证 F-16：@XmlElement(name = "...") 注解值、DTO 驼峰字段名、getter/setter 行内中文翻译；
 * 2. 验证 F-05：Debug 断点直接右键此业务对象实例，自动浅层探测内部 cdNo 与 cdRange 透视仿真器实时票据！
 */
@XmlRootElement(name = "Document")
@XmlAccessorType(XmlAccessType.FIELD)
public class Nes006EndorsementDto {

    @XmlElement(name = "CdNo")
    private String cdNo;

    @XmlElement(name = "CdRange")
    private String cdRange;

    @XmlElement(name = "CdAmt")
    private String cdAmt;

    @XmlElement(name = "CdMedia")
    private String cdMedia = "ME02";

    @XmlElement(name = "CdType")
    private String cdType = "AC01";

    @XmlElement(name = "BnedMtmrk")
    private String bnedMtmrk = "EM00";

    @XmlElement(name = "RlvBnkInf")
    private String rlvBnkInf;

    @XmlElement(name = "SgnUpMk")
    private String sgnUpMk = "SU00";

    @XmlElement(name = "SetMode")
    private String setMode = "ST01";

    // 没有 JAXB 注解、纯 DTO 驼峰命名的字段，同样触发 F-16 行内中文翻译
    private String dsctInt;
    private String payInt;
    private String yieldRate;
    private String trdDir = "TDD01";

    public String getCdNo() {
        return cdNo;
    }

    public void setCdNo(String cdNo) {
        this.cdNo = cdNo;
    }

    public String getCdRange() {
        return cdRange;
    }

    public void setCdRange(String cdRange) {
        this.cdRange = cdRange;
    }

    public String getCdAmt() {
        return cdAmt;
    }

    public void setCdAmt(String cdAmt) {
        this.cdAmt = cdAmt;
    }

    public String getBnedMtmrk() {
        return bnedMtmrk;
    }

    public void setBnedMtmrk(String bnedMtmrk) {
        this.bnedMtmrk = bnedMtmrk;
    }

    public String getDsctInt() {
        return dsctInt;
    }

    public void setDsctInt(String dsctInt) {
        this.dsctInt = dsctInt;
    }

    public String getSgnUpMk() {
        return sgnUpMk;
    }

    public void setSgnUpMk(String sgnUpMk) {
        this.sgnUpMk = sgnUpMk;
    }

    public String getPayInt() {
        return payInt;
    }

    public void setPayInt(String payInt) {
        this.payInt = payInt;
    }

    public String getYieldRate() {
        return yieldRate;
    }

    public void setYieldRate(String yieldRate) {
        this.yieldRate = yieldRate;
    }

    public String getTrdDir() {
        return trdDir;
    }

    public void setTrdDir(String trdDir) {
        this.trdDir = trdDir;
    }
}
