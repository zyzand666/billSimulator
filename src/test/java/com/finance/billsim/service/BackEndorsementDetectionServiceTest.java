package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BackEndorsementDetectionServiceTest {

    @Test
    void detectsDrawerReturnAndIntermediatePriorLoopAcrossSplitLineage() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        GraphTraceMapper graphTraceMapper = mock(GraphTraceMapper.class);
        String pkg = "631329009992120261130000008010";

        BillRecord root = bill(10L, null, null, pkg, "ENT_D", "ENT_A", "ENT_P", "ENT_P");
        BillRecord childDrawerReturn = bill(11L, 10L, 100L, pkg, "ENT_D", "ENT_A", "ENT_P", "ENT_D");
        BillRecord childPriorLoop = bill(12L, 10L, 200L, pkg, "ENT_D", "ENT_A", "ENT_P", "ENT_X");
        BillRecord childClean = bill(13L, 10L, 300L, pkg, "ENT_D", "ENT_A", "ENT_P", "ENT_Z");

        // child 11: Payee -> Drawer (出票人回头，当前正处于回头持票)
        EndorsementRecord e1 = endr(1L, 100L, 11L, "ENT_P", "ENT_D", "ACCEPTED", "1");
        // child 12: Payee -> X -> Y -> X (一般前手闭环回头)
        EndorsementRecord e2 = endr(2L, 200L, 12L, "ENT_P", "ENT_X", "ACCEPTED", "1");
        EndorsementRecord e3 = endr(3L, 201L, 12L, "ENT_X", "ENT_Y", "ACCEPTED", "2");
        EndorsementRecord e4 = endr(4L, 202L, 12L, "ENT_Y", "ENT_X", "ACCEPTED", "3");
        // child 13: 正常背书 Payee -> Z，外加一笔 CANCELED 回头背书（必须忽略）
        EndorsementRecord e5 = endr(5L, 300L, 13L, "ENT_P", "ENT_Z", "ACCEPTED", "1");
        EndorsementRecord e6Canceled = endr(6L, 301L, 13L, "ENT_Z", "ENT_D", "CANCELED", "2");

        when(businessMapper.findBillDetailsByPackageNo(pkg)).thenReturn(
            Arrays.asList(root, childDrawerReturn, childPriorLoop, childClean)
        );
        when(graphTraceMapper.findEndorsementsByPackageNo(pkg)).thenReturn(
            Arrays.asList(e1, e2, e3, e4, e5, e6Canceled)
        );
        when(graphTraceMapper.findEnterpriseDisplayIndex()).thenReturn(
            Arrays.asList(
                ent("ENT_D", "盛海精密制造"),
                ent("ENT_A", "盛海物流"),
                ent("ENT_P", "盛海贸易"),
                ent("ENT_X", "启明供应链"),
                ent("ENT_Y", "华东贸易"),
                ent("ENT_Z", "江南科技")
            )
        );
        when(graphTraceMapper.findBranchDisplayIndex()).thenReturn(Collections.emptyList());

        BackEndorsementDetectionService service =
            new BackEndorsementDetectionService(businessMapper, graphTraceMapper);
        service.enrichBills(Arrays.asList(childDrawerReturn, childPriorLoop, childClean));

        // 1. 出票人回头
        assertThat(childDrawerReturn.getBackEndorsed()).isTrue();
        assertThat(childDrawerReturn.getCurrentlyBackEndorsed()).isTrue();
        assertThat(childDrawerReturn.getBackEndorseType()).isEqualTo(BackEndorsementDetectionService.TYPE_DRAWER);
        assertThat(childDrawerReturn.getBackEndorseLabel()).isEqualTo("出票人回头");
        assertThat(childDrawerReturn.getBackEndorseLegalNotice()).contains("第69条");

        // 2. 一般前手闭环回头（X -> Y -> X）
        assertThat(childPriorLoop.getBackEndorsed()).isTrue();
        assertThat(childPriorLoop.getCurrentlyBackEndorsed()).isTrue();
        assertThat(childPriorLoop.getBackEndorseType()).isEqualTo(BackEndorsementDetectionService.TYPE_PRIOR);
        assertThat(childPriorLoop.getBackEndorseLabel()).isEqualTo("前手回头");
        assertThat(childPriorLoop.getBackEndorseLoopSummary()).contains("华东贸易").contains("启明供应链");

        // 3. CANCELED 回头背书不误报
        assertThat(childClean.getBackEndorsed()).isFalse();
        assertThat(childClean.getBackEndorseType()).isEqualTo(BackEndorsementDetectionService.TYPE_NONE);
    }

    private static BillRecord bill(
        Long id, Long parentId, Long splitCaseId, String pkg,
        String drawer, String acceptor, String payee, String holder
    ) {
        BillRecord b = new BillRecord();
        b.setId(id);
        b.setParentBillId(parentId);
        b.setSplitBusinessCaseId(splitCaseId);
        b.setPackageNo(pkg);
        b.setDrawerParticipantIdentifier(drawer);
        b.setAcceptorParticipantIdentifier(acceptor);
        b.setPayeeParticipantIdentifier(payee);
        b.setCurrentHolderParticipantIdentifier(holder);
        return b;
    }

    private static EndorsementRecord endr(
        Long id, Long caseId, Long billId, String from, String to, String status, String seq
    ) {
        EndorsementRecord e = new EndorsementRecord();
        e.setId(id);
        e.setBusinessCaseId(caseId);
        e.setBillId(billId);
        e.setEndorsementAmount(new BigDecimal("100.00"));
        e.setEndorserParticipantIdentifier(from);
        e.setEndorseeParticipantIdentifier(to);
        e.setApplicationStatus(status);
        e.setBehaviorSeq(seq);
        return e;
    }

    private static Map<String, Object> ent(String sub, String name) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("subject_identifier", sub);
        m.put("soc_code", sub);
        m.put("customer_name", name);
        return m;
    }
}
