package com.finance.billsim.service;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 将实景因果泳道、协议失败、下行投递与混沌命中事件渲染为结构化 Markdown 诊断包，
 * 既供 {@code cpes_diagnose_trace} 返回给 AI 工具，也供前端「复制 AI 诊断包」直接粘贴至纯聊天网页。
 */
@Component
public class AiDiagnosisMarkdownBuilder {

    /**
     * 将诊断聚合结果格式化为可直接粘贴给 DeepSeek 等大模型的 Markdown 报告。
     *
     * @param diagnosis 包含目标标识、环境概览、泳道链路、协议失败、混沌事件与根因提示的诊断映射。
     * @return Markdown 格式的诊断文本。
     */
    @SuppressWarnings("unchecked")
    public String buildMarkdown(Map<String, Object> diagnosis) {
        StringBuilder sb = new StringBuilder();
        sb.append("# CPES 电票模拟器实景诊断报告\n\n");
        sb.append("- 查询目标：`").append(str(diagnosis.get("target"))).append("`\n");
        sb.append("- 解析类型：`").append(str(diagnosis.get("resolvedBy"))).append("`\n");
        sb.append("- 当前营业日：`").append(str(diagnosis.get("businessDate"))).append("`\n");
        sb.append("- 活跃混沌规则数：`").append(str(diagnosis.get("activeChaosRuleCount"))).append("`\n\n");

        List<String> hints = diagnosis.get("rootCauseHints") instanceof List
            ? (List<String>) diagnosis.get("rootCauseHints")
            : null;
        if (hints != null && !hints.isEmpty()) {
            sb.append("## 根因初步判断\n");
            for (String hint : hints) {
                sb.append("- ").append(hint).append("\n");
            }
            sb.append("\n");
        }

        if (diagnosis.get("trace") instanceof Map) {
            Map<String, Object> trace = (Map<String, Object>) diagnosis.get("trace");
            if (trace.get("summary") instanceof Map) {
                Map<String, Object> summary = (Map<String, Object>) trace.get("summary");
                sb.append("## 因果泳道摘要\n");
                sb.append("- 业务类型：").append(str(summary.get("businessTypeLabel")))
                    .append("（").append(str(summary.get("businessType"))).append("）\n");
                sb.append("- 票据包号：`").append(str(summary.get("packageNo"))).append("`\n");
                sb.append("- 链路状态：").append(str(summary.get("overallStatus"))).append("\n");
                sb.append("- 报文步骤数：").append(str(summary.get("stepCount"))).append("\n\n");
            }
            if (trace.get("steps") instanceof List) {
                List<Map<String, Object>> steps = (List<Map<String, Object>>) trace.get("steps");
                if (!steps.isEmpty()) {
                    sb.append("## 实景报文交互步骤\n");
                    sb.append("| 序号 | 报文号 | 方向 | 发送方 → 接收方 | 处理/发送状态 | 混沌注入/异常摘要 |\n");
                    sb.append("| --- | --- | --- | --- | --- | --- |\n");
                    int idx = 1;
                    for (Map<String, Object> step : steps) {
                        String chaosNote = buildStepNote(step);
                        sb.append("| ").append(idx++)
                            .append(" | `").append(str(step.get("messageCode"))).append("`")
                            .append(" | ").append(str(step.get("direction")))
                            .append(" | ").append(str(step.get("fromLaneLabel"))).append(" → ").append(str(step.get("toLaneLabel")))
                            .append(" | ").append(str(step.get("processingStatus"))).append(" / ").append(str(step.get("sendStatus")))
                            .append(" | ").append(chaosNote.replace("|", "/"))
                            .append(" |\n");
                    }
                    sb.append("\n");
                }
            }
        }

        if (diagnosis.get("protocolFailures") instanceof List) {
            List<Map<String, Object>> failures = (List<Map<String, Object>>) diagnosis.get("protocolFailures");
            if (!failures.isEmpty()) {
                sb.append("## 关联协议异常\n");
                for (Map<String, Object> f : failures) {
                    sb.append("- #").append(str(f.get("id")))
                        .append(" [").append(str(f.get("failureStage"))).append("] ")
                        .append("`").append(str(f.get("errorCode"))).append("`: ")
                        .append(str(f.get("errorMessage"))).append("\n");
                }
                sb.append("\n");
            }
        }

        if (diagnosis.get("chaosEvents") instanceof List) {
            List<Map<String, Object>> chaos = (List<Map<String, Object>>) diagnosis.get("chaosEvents");
            if (!chaos.isEmpty()) {
                sb.append("## 关联混沌故障注入命中记录\n");
                for (Map<String, Object> ev : chaos) {
                    sb.append("- 规则 #").append(str(ev.get("ruleId")))
                        .append("（").append(str(ev.get("faultType"))).append(" / ").append(str(ev.get("direction"))).append("）：")
                        .append(str(ev.get("actionSummary"))).append("\n");
                }
                sb.append("\n");
            }
        }

        if (diagnosis.get("pendingApprovals") instanceof List) {
            List<Map<String, Object>> pending = (List<Map<String, Object>>) diagnosis.get("pendingApprovals");
            if (!pending.isEmpty()) {
                sb.append("## 挂起人工审批待办（sim_approval_task）\n");
                for (Map<String, Object> p : pending) {
                    sb.append("- 任务 #").append(str(p.get("id")))
                        .append(" [").append(str(p.get("businessType"))).append("] ")
                        .append("状态=").append(str(p.get("taskStatus")))
                        .append("，待签收方=").append(str(p.get("expectedSignerName"))).append("\n");
                }
                sb.append("\n");
            }
        }

        if (diagnosis.get("queuedClearings") instanceof List) {
            List<Map<String, Object>> queued = (List<Map<String, Object>>) diagnosis.get("queuedClearings");
            if (!queued.isEmpty()) {
                sb.append("## 排队中的 DVP 清算请求\n");
                for (Map<String, Object> q : queued) {
                    sb.append("- 清算请求 #").append(str(q.get("id")))
                        .append(" 金额=").append(str(q.get("settlementAmount")))
                        .append(" 状态=").append(str(q.get("clearingStatus"))).append("\n");
                }
                sb.append("\n");
            }
        }

        if (diagnosis.get("downlinkOutbox") instanceof List) {
            List<Map<String, Object>> outbox = (List<Map<String, Object>>) diagnosis.get("downlinkOutbox");
            if (!outbox.isEmpty()) {
                sb.append("## 关联异步下行 Outbox 投递明细\n");
                for (Map<String, Object> dl : outbox) {
                    sb.append("- Outbox #").append(str(dl.get("id")))
                        .append(" `").append(str(dl.get("messageCode"))).append("`")
                        .append(" → 渠道 ").append(str(dl.get("targetChannelCode")))
                        .append(" | 状态=").append(str(dl.get("sendStatus")))
                        .append(" | 地址=`").append(str(dl.get("endpointUrl"))).append("`");
                    if (dl.get("lastErrorMessage") != null && !String.valueOf(dl.get("lastErrorMessage")).trim().isEmpty()) {
                        sb.append(" | 错误=").append(str(dl.get("lastErrorMessage")));
                    }
                    sb.append("\n");
                }
                sb.append("\n");
            }
        }

        if (diagnosis.get("channelGateStatus") instanceof List) {
            List<Map<String, Object>> gates = (List<Map<String, Object>>) diagnosis.get("channelGateStatus");
            if (!gates.isEmpty()) {
                sb.append("## 关联外部渠道三级门禁状态\n");
                for (Map<String, Object> cg : gates) {
                    Object gs = cg.get("gateStatus");
                    boolean ready = gs instanceof Map && Boolean.TRUE.equals(((Map<?, ?>) gs).get("businessReady"));
                    sb.append("- 渠道 `").append(str(cg.get("channelCode"))).append("`（").append(str(cg.get("channelName")))
                        .append("）：").append(ready ? "就绪" : "未就绪（受门禁阻断）")
                        .append(" | 回调=`").append(str(cg.get("effectiveDownlinkUrl"))).append("`\n");
                }
                sb.append("\n");
            }
        }

        if (diagnosis.get("billSummary") instanceof Map) {
            Map<String, Object> bill = (Map<String, Object>) diagnosis.get("billSummary");
            sb.append("## 关联票据摘要\n");
            sb.append("- 票据 ID：`").append(str(bill.get("id"))).append("` | 包号：`")
                .append(str(bill.get("packageNo"))).append("` | 子票区间：`")
                .append(str(bill.get("rangeStartNo"))).append(",").append(str(bill.get("rangeEndNo"))).append("`\n");
            sb.append("- 状态：").append(str(bill.get("billStatus"))).append(" / ")
                .append(str(bill.get("circulationFlag"))).append(" | 到期日：")
                .append(str(bill.get("dueDate"))).append(" | 金额：")
                .append(str(bill.get("amount"))).append("\n");
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private String buildStepNote(Map<String, Object> step) {
        StringBuilder note = new StringBuilder();
        if (step.get("chaosEvents") instanceof List) {
            List<Map<String, Object>> events = (List<Map<String, Object>>) step.get("chaosEvents");
            if (!events.isEmpty()) {
                note.append("混沌命中(").append(events.size()).append("): ")
                    .append(str(events.get(0).get("actionSummary")));
            }
        }
        Object err = step.get("errorMessage");
        if (err != null && !String.valueOf(err).trim().isEmpty()) {
            if (note.length() > 0) {
                note.append("；");
            }
            note.append(String.valueOf(err).trim());
        }
        Object lastErr = step.get("deliveryErrorMessage");
        if (lastErr != null && !String.valueOf(lastErr).trim().isEmpty()) {
            if (note.length() > 0) {
                note.append("；");
            }
            note.append("投递异常: ").append(String.valueOf(lastErr).trim());
        }
        return note.length() == 0 ? "-" : note.toString();
    }

    private String str(Object value) {
        return value == null ? "-" : String.valueOf(value);
    }
}
