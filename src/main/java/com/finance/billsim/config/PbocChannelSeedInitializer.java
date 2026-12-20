package com.finance.billsim.config;

import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 启动期幂等初始化再贴现专用内部人民银行渠道（900001 / 900000001 / PBOC01）。
 *
 * <p><b>职责契约：</b>达梦 DM8 等手工基线部署关闭 Flyway 时，保证已存量库重启后自动补齐专用人行内部渠道并置
 * {@code internal_flag = 1}，不覆盖已有人工维护记录。
 * <p><b>关键不变量：</b>仅在缺失时插入，绝不修改商业银行或外部渠道主数据。
 */
@Component
public class PbocChannelSeedInitializer implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(PbocChannelSeedInitializer.class);

    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;
    private final JdbcTemplate jdbcTemplate;

    public PbocChannelSeedInitializer(
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper,
        JdbcTemplate jdbcTemplate
    ) {
        this.properties = properties;
        this.subjectMapper = subjectMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            ensurePbocSeedData();
        } catch (Exception ex) {
            log.warn("自动初始化再贴现专用内部人行渠道失败（可在数据库手工执行 V67 迁移）：{}", ex.getMessage());
        }
    }

    private void ensurePbocSeedData() {
        String channelCode = properties.getPbocChannelCode();
        String participantCode = properties.getPbocParticipantCode();
        String systemBankCode = properties.getPbocSystemBankCode();
        if (channelCode == null || channelCode.trim().isEmpty()
            || participantCode == null || participantCode.trim().isEmpty()) {
            return;
        }

        BusinessChannelRecord existingChannel = subjectMapper.findChannel(channelCode);
        if (existingChannel == null) {
            BusinessChannelRecord channel = new BusinessChannelRecord();
            channel.setChannelCode(channelCode);
            channel.setChannelType("MT01");
            channel.setChannelName("中国人民银行再贴现专用内部渠道");
            channel.setChannelStatus("ST01");
            channel.setSocCode("11100000000014311M");
            channel.setClearingBankCode(systemBankCode);
            channel.setClearingMode("CLE001");
            channel.setEffectiveFrom(LocalDate.of(2026, 1, 1));
            subjectMapper.insertChannel(channel);
            log.info("已自动补齐再贴现专用内部人行渠道：{}", channelCode);
        }
        jdbcTemplate.update(
            "UPDATE sim_business_channel SET internal_flag = 1 WHERE channel_code = ? AND internal_flag <> 1",
            channelCode
        );

        BranchParticipantRecord existingBranch =
            subjectMapper.findBranch(channelCode, participantCode);
        if (existingBranch == null) {
            BranchParticipantRecord branch = new BranchParticipantRecord();
            branch.setBusinessChannelCode(channelCode);
            branch.setParticipantCode(participantCode);
            branch.setParticipantBusinessCode(channelCode + "000000000000001");
            branch.setBranchType("2");
            branch.setBranchClass("101");
            branch.setFullNameZh(properties.getPbocFullName());
            branch.setFullNameEn("People's Bank of China Rediscount Center");
            branch.setShortNameZh(properties.getPbocShortName());
            branch.setShortNameEn("PBOC");
            branch.setSocCode("11100000000014311M");
            branch.setProvinceCode("11");
            branch.setCorporateClass("CC00");
            branch.setProductBeginDate(LocalDate.of(2026, 1, 1));
            branch.setProductEndDate(LocalDate.of(2099, 12, 31));
            branch.setBranchStatus("ST01");
            branch.setTransactionAccountStatus("ST01");
            branch.setCustodyAccountStatus("ST01");
            branch.setLegalRepresentative("人民银行");
            branch.setAddress("北京市西城区成方街32号");
            branch.setContactName("再贴现审核员");
            branch.setContactPhone("010-66194114");
            branch.setFax("010-66194114");
            branch.setPostCode("100800");
            branch.setSystemBankCode(systemBankCode);
            branch.setNote("再贴现业务专用内部模拟人民银行渠道（仅限办理再贴现业务）");
            subjectMapper.insertBranch(branch);
            log.info("已自动补齐再贴现专用内部人行机构参与者：{} ({})", participantCode, properties.getPbocFullName());
        }

        List<BranchTraderRecord> traders = subjectMapper.findTraders();
        boolean hasPbocTrader = false;
        if (traders != null) {
            for (BranchTraderRecord trader : traders) {
                if (channelCode.equals(trader.getBusinessChannelCode())
                    && participantCode.equals(trader.getParticipantCode())
                    && "PBOC01".equals(trader.getUserId())) {
                    hasPbocTrader = true;
                    break;
                }
            }
        }
        if (!hasPbocTrader) {
            BranchTraderRecord trader = new BranchTraderRecord();
            trader.setBusinessChannelCode(channelCode);
            trader.setParticipantCode(participantCode);
            trader.setUserId("PBOC01");
            trader.setUserType("UT04");
            trader.setUserRole("UR01");
            trader.setUserName("人民银行再贴现审核员");
            trader.setUserStatus("US01");
            trader.setProductId("TP900001");
            trader.setAddress("北京");
            trader.setTelephone("010-66194114");
            trader.setMobilePublicFlag("0");
            trader.setMobile("13800090001");
            trader.setEmail("pboc01@pboc-rediscount.internal");
            subjectMapper.insertTrader(trader);
            log.info("已自动补齐再贴现专用人行操作员：PBOC01");
        }
    }
}
