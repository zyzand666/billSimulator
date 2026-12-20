import { MESSAGE_LABELS } from "../constants/labels";

/**
 * 交易链路的业务名称。优先使用业务申请报文的 NES 编号，避免把
 * CIM.001/CIM.004 这类确认报文当成一笔独立交易。
 */
const TRANSACTION_LABELS = {
  "NES.001.001": "出票登记",
  "NES.002.001": "提示承兑",
  "NES.003.001": "提示收票",
  "NES.004.001": "保证申请",
  "NES.005.001": "增信及状态维护",
  "NES.006.001": "背书申请",
  "NES.007.001": "贴现申请",
  "NES.008.001": "回购式贴现赎回",
  "NES.009.001": "质押申请",
  "NES.010.001": "解质押申请",
  "NES.011.001": "提示付款",
  "NES.012.001": "追索通知",
  "NES.013.001": "追索同意清偿",
  "NES.014.001": "撤票申请",
  "NES.015.001": "不得转让撤销",
  "NES.016.001": "主动付款",
};

function isApplicationMessage(message) {
  return String(message?.messageCode ?? "").startsWith("NES.");
}

function transactionLabel(message) {
  const code = message?.messageCode ?? "";
  return TRANSACTION_LABELS[code] ?? MESSAGE_LABELS[code] ?? code ?? "未知交易";
}

/**
 * 根据同笔交易下的全部明细报文，推导交易的真实业务终态结果。
 *
 * <p>单纯使用申请报文的 `processingStatus` 容易把“模拟器已受理申请但后续被拒签/清算失败”
 * 误展示为绿色“已完成”。这里按 CPES 终态报文优先级识别：
 * 1. `CAS.001.002`（结算结果：清算成功 / 清算失败）
 * 2. `CIM.004.002`（通用业务应答：SU00 已签收 / SU01 已拒签 / SU02 清分失败）
 * 3. `CIM.002.002`（已撤回）
 * 4. `CIM.001.002`（确认失败 → 已拒绝）
 * 5. 申请报文自身被拒绝/失败/取消。
 *
 * @param {Array<object>} messages 同一业务案例下的报文列表（时间升序）。
 * @param {object|null} application 该笔交易的主申请报文。
 * @returns {{label: string, tone: "success"|"failure"|"warning"|"neutral", detail: string}|null}
 */
function resolveTransactionOutcome(messages, application) {
  const list = Array.isArray(messages) ? messages : [];

  for (let i = list.length - 1; i >= 0; i -= 1) {
    const msg = list[i];
    if (msg.messageCode === "CAS.001.002") {
      if (msg.businessResultStatus === "SUCCESS") {
        return {
          label: "清算成功",
          tone: "success",
          detail: "CAS.001.002 结算成功（R20）",
        };
      }
      if (msg.businessResultStatus === "FAILURE") {
        return {
          label: "清算失败",
          tone: "failure",
          detail: "CAS.001.002 结算失败（R21）",
        };
      }
    }
  }

  for (let i = list.length - 1; i >= 0; i -= 1) {
    const msg = list[i];
    if (msg.messageCode === "CIM.004.002" && msg.businessSubtype) {
      if (msg.businessSubtype === "SU00") {
        return {
          label: "已签收",
          tone: "success",
          detail: "CIM.004.002 同意签收（SU00）",
        };
      }
      if (msg.businessSubtype === "SU01") {
        return {
          label: "已拒签",
          tone: "failure",
          detail: "CIM.004.002 拒绝签收（SU01）",
        };
      }
      if (msg.businessSubtype === "SU02") {
        return {
          label: "清分失败",
          tone: "warning",
          detail: "CIM.004.002 清分失败（SU02）",
        };
      }
    }
  }

  for (let i = list.length - 1; i >= 0; i -= 1) {
    const msg = list[i];
    if (
      msg.messageCode === "CIM.002.002" &&
      msg.processingStatus !== "REJECTED" &&
      msg.processingStatus !== "FAILED"
    ) {
      return {
        label: "已撤回",
        tone: "warning",
        detail: "CIM.002.002 业务申请已撤回",
      };
    }
  }

  for (let i = list.length - 1; i >= 0; i -= 1) {
    const msg = list[i];
    if (
      msg.messageCode === "CIM.001.002" &&
      msg.businessResultStatus === "FAILURE"
    ) {
      return {
        label: "已拒绝",
        tone: "failure",
        detail: "CIM.001.002 业务确认拒绝",
      };
    }
  }

  if (application?.processingStatus === "REJECTED") {
    return {
      label: "已拒绝",
      tone: "failure",
      detail: "申请报文被业务规则拒绝",
    };
  }
  if (application?.processingStatus === "FAILED") {
    return {
      label: "处理失败",
      tone: "failure",
      detail: "申请报文处理失败",
    };
  }
  if (application?.processingStatus === "CANCELED") {
    return {
      label: "已取消",
      tone: "warning",
      detail: "申请报文已取消",
    };
  }
  return null;
}

/**
 * 把票据对话链按业务案例聚合为交易。
 *
 * <p>一个业务案例通常包含一笔 NES 业务申请，以及 CIM.001、CIM.003、
 * CIM.025、CIM.004、CAS.001 等确认、转发、详情和清算报文。交易链路只展示
 * 业务案例层；进入某笔交易后再展示该案例下的全部明细报文。
 *
 * @param messages 票据对话链报文，按时间升序。
 * @param splitSteps 以报文主键为键的拆票步骤 Map。
 * @returns 交易数组，每项包含业务名称、申请报文、明细报文、真实业务终态和拆票标记。
 */
export function buildTransactionGroups(messages, splitSteps) {
  const groups = new Map();
  for (const message of messages ?? []) {
    const key =
      message.businessCaseId != null
        ? `case-${message.businessCaseId}`
        : `message-${message.rootMessageId ?? message.id}`;
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        messages: [],
        application: null,
      });
    }
    const group = groups.get(key);
    group.messages.push(message);
    if (!group.application && isApplicationMessage(message)) {
      group.application = message;
    }
  }

  return Array.from(groups.values()).map((group) => {
    const application = group.application ?? group.messages[0];
    const splitKinds = new Set(
      group.messages
        .map((message) => splitSteps?.get?.(message.id)?.kind)
        .filter(Boolean),
    );
    const splitKind =
      splitKinds.has("in") && splitKinds.has("out")
        ? "both"
        : splitKinds.has("in")
          ? "in"
          : splitKinds.has("out")
            ? "out"
            : null;
    return {
      key: group.key,
      application,
      messages: group.messages,
      messageCount: group.messages.length,
      label: transactionLabel(application),
      code: application?.messageCode ?? "",
      status: application?.processingStatus ?? "COMPLETED",
      outcome: resolveTransactionOutcome(group.messages, application),
      time:
        application?.receivedAt ??
        application?.createdAt ??
        group.messages[0]?.receivedAt ??
        group.messages[0]?.createdAt,
      subrange:
        application?.businessSubrange ??
        group.messages[0]?.businessSubrange,
      split: splitKind != null,
      splitKind,
    };
  });
}
