import { useEffect, useMemo, useRef, useState } from "react";
import "../styles/businessFlows.css";
import {
  BUSINESS_FLOW_CATALOG,
  FLOW_CATEGORIES,
  flowCategoryKey,
  getBusinessFlow,
} from "../constants/businessFlows";
import {
  NOTIFICATION_SCENARIOS,
  getNotificationScenario,
} from "../constants/notificationScenarios";
import { NotificationScenariosView } from "../components/NotificationScenariosView";
import { recordAchievementStep } from "../utils/achievements";

const pad = (value) => String(value).padStart(2, "0");

const NOTIFICATION_VIEW = "notifications";
const DEFAULT_SCENARIO_MESSAGE = "CIM.019.001";
const SCENARIO_MESSAGE_CODES = ["CIM.019.001", "CIM.018.001"];
const EMPTY_SCENARIO_FILTERS = {
  triggerKind: "ALL",
  status: "ALL",
  keyword: "",
};

const NES_LIFECYCLE_IDS = [
  "NES.001",
  "NES.002",
  "NES.003",
  "NES.006",
  "NES.007",
  "NES.011-AUTO",
];
const PKM_CHAIN_IDS = ["PKM.001", "PKM.003", "PKM.004"];
const PAM_CHAIN_IDS = ["PAM.001", "PAM.002", "PAM.003"];

const CCM_SUBGROUPS = [
  {
    key: "session",
    label: "会话与证书",
    ids: ["CCM.005", "CCM.007", "CCM.013-DOWN", "CCM.013-UP"],
  },
  {
    key: "broadcast",
    label: "市场广播",
    ids: ["CCM.001", "CCM.002", "CCM.004", "CCM.014"],
  },
  {
    key: "p2p",
    label: "点对点查复",
    ids: ["CCM.008", "CCM.009", "CCM.010"],
  },
];

function findCcmSubgroupKey(flowId) {
  const matched = CCM_SUBGROUPS.find((group) => group.ids.includes(flowId));
  return matched?.key ?? CCM_SUBGROUPS[0].key;
}

const NEXT_FLOW_MAP = {
  "NES.001": "NES.002",
  "NES.002": "NES.003",
  "NES.003": "NES.006",
  "NES.006": "NES.007",
  "NES.007": "NES.011-AUTO",
  "NES.009": "NES.010",
  "NES.015": "NES.006",
  "CCM.009": "CCM.010",
  "CCM.013-DOWN": "CCM.013-UP",
  "CCM.013-UP": "PKM.001",
  "PKM.001": "PKM.003",
  "PKM.003": "PKM.004",
  "MEM.001": "MEM.002",
  "MEM.002": "MEM.003",
  "MEM.003": "MEM.004",
  "MEM.004": "MEM.005",
  "MEM.005": "MEM.006",
  "MEM.006": "MEM.007",
  "PAM.001": "PAM.002",
  "PAM.002": "PAM.003",
};

const BUSINESS_INITIATION_FLOWS = new Set([
  "NES.001",
  "NES.002",
  "NES.003",
  "NES.004",
  "NES.006",
  "NES.007",
  "NES.009",
  "NES.010",
  "NES.011",
  "NES.014",
  "NES.015",
]);

const PUBLIC_CONTROL_FLOWS = new Set([
  "CCM.001",
  "CCM.002",
  "CCM.007",
  "CCM.008",
  "CCM.009",
  "CCM.010",
  "CCM.013-DOWN",
  "CCM.013-UP",
  "CCM.014",
]);

const DAY_END_FLOWS = new Set(["CCM.004", "NES.011-AUTO"]);

const readHashParam = (name) => {
  const fromSearch = new URLSearchParams(window.location.search).get(name);
  const hashQuery = window.location.hash.split("?")[1] ?? "";
  const fromHash = new URLSearchParams(hashQuery).get(name);
  return fromHash || fromSearch;
};

function readRequestedFlow() {
  const requested = readHashParam("flow");
  return (
    BUSINESS_FLOW_CATALOG.find(
      (flow) => flow.status === "available" && flow.id === requested,
    ) ?? null
  );
}

/**
 * 读取哈希里的视图与场景定位参数。
 *
 * <p>实现要点：全局搜索和页内互链都通过 `#business-flows?view=notifications&scenario=AR05`
 * 或 `?messageCode=CIM.018.001` 深链进入通知场景视图；参数缺失时保持流程图谱。
 *
 * @returns {{view:string, scenarioCode:string, messageCode:string}} 视图与场景定位参数。
 */
function readRequestedNotificationTarget() {
  const view =
    readHashParam("view") === NOTIFICATION_VIEW ? NOTIFICATION_VIEW : "flows";
  const scenarioCode = String(readHashParam("scenario") ?? "").toUpperCase();
  const messageCode = readHashParam("messageCode") ?? "";
  return { view, scenarioCode, messageCode };
}

/**
 * 按哈希参数构造通知场景的初始页签、筛选与选中项。
 *
 * <p>实现要点：`scenario` 参数优先决定报文页签（AR 场景进 CIM.019、NT 场景进 CIM.018），
 * 其次是 `messageCode`；两者都缺失时落在 CIM.019 页签。
 *
 * @param {{scenarioCode:string, messageCode:string}} target 哈希定位参数。
 * @returns {{filters:object, scenarioCode:string, messageCode:string}}
 *          初始筛选、选中场景码和当前报文页签。
 */
function initialScenarioState(target) {
  const scenario = getNotificationScenario(target.scenarioCode);
  const messageCode =
    scenario?.messageCode ??
    (SCENARIO_MESSAGE_CODES.includes(target.messageCode)
      ? target.messageCode
      : DEFAULT_SCENARIO_MESSAGE);
  return {
    filters: { ...EMPTY_SCENARIO_FILTERS },
    scenarioCode: scenario?.code ?? "",
    messageCode,
  };
}

function requestedFlow() {
  return (
    readRequestedFlow() ??
    BUSINESS_FLOW_CATALOG.find((flow) => flow.status === "available") ??
    null
  );
}

function resolveActionEntry(flow) {
  if (!flow) return null;
  if (BUSINESS_INITIATION_FLOWS.has(flow.id)) {
    return { label: "去业务发起试跑", hash: "business-initiation" };
  }
  if (PUBLIC_CONTROL_FLOWS.has(flow.id)) {
    return { label: "去公共控制发起", hash: "public-control" };
  }
  if (DAY_END_FLOWS.has(flow.id)) {
    return { label: "去日终批处理", hash: "day-end" };
  }
  const cat = flowCategoryKey(flow);
  if (cat === "PKM") {
    return { label: "去安全与密钥页", hash: "security" };
  }
  if (flow.id === "CCM.005" || cat === "MEM" || cat === "PAM") {
    return { label: "去业务主体页", hash: "subjects" };
  }
  return null;
}

function resolveNextFlow(flow) {
  if (!flow) return null;
  const nextId = NEXT_FLOW_MAP[flow.id];
  if (!nextId) return null;
  return (
    BUSINESS_FLOW_CATALOG.find(
      (item) => item.id === nextId && item.status === "available",
    ) ?? null
  );
}

function collectExtraRules(flow) {
  const top = Array.isArray(flow?.extraRules) ? flow.extraRules : [];
  const nested = Array.isArray(flow?.rules?.extraRules)
    ? flow.rules.extraRules
    : [];
  const merged = [...top];
  nested.forEach((rule) => {
    if (!merged.some((item) => item.title === rule.title)) {
      merged.push(rule);
    }
  });
  return merged;
}

function findSameOrgRule(flow) {
  return (
    collectExtraRules(flow).find((rule) =>
      String(rule.title ?? "").includes("同机构"),
    ) ?? null
  );
}

/**
 * 计算同机构分支下的暂停步骤下标。
 *
 * <p>实现要点：同机构分支通常在转发（CIM.003）和详情（CIM.025）下发后暂停，
 * 不自动生成虚拟对手方的上行 CIM.004 应答。
 */
function findSameOrgStopIndex(flow) {
  if (!findSameOrgRule(flow)) return -1;
  const receiverReplyIndex = flow.steps.findIndex(
    (step) =>
      step.kind === "message" &&
      step.tone === "up" &&
      step.from === "receiver" &&
      step.messageCode === "CIM.004.002",
  );
  if (receiverReplyIndex > 0) {
    return receiverReplyIndex - 1;
  }
  return -1;
}

/**
 * 计算当前选中步骤对应的流程状态下标，用于顶部实时状态条和底部状态卡片联动高亮。
 */
function computeStepStateIndex(flow, stepIndex) {
  const states = flow?.states ?? [];
  if (states.length <= 1) return 0;
  const usableIndices = states
    .map((state, idx) => (state.tone === "planned" ? -1 : idx))
    .filter((idx) => idx >= 0);
  if (usableIndices.length <= 1) return usableIndices[0] ?? 0;

  const steps = flow.steps ?? [];
  const step = steps[stepIndex];
  if (!step) return usableIndices[0];

  const firstState = states[usableIndices[0]];
  const lastUsable = usableIndices[usableIndices.length - 1];

  if (stepIndex === 0 && firstState.tone === "before" && steps.length > 1) {
    return usableIndices[0];
  }

  if (
    stepIndex === steps.length - 1 ||
    step.messageCode === "CAS.001.002" ||
    (step.messageCode === "CIM.004.002" &&
      step.tone === "down" &&
      step.to === "initiator") ||
    step.messageCode === "PKM.002.001" ||
    step.messageCode === "PKM.004.001" ||
    step.messageCode === "CCM.006.002" ||
    step.messageCode === "PAM.004.001"
  ) {
    return lastUsable;
  }

  // 若存在条件通知步骤排在最终结果之后，仍视为已达到最终状态
  const finalResultIndex = steps.findIndex(
    (item) =>
      item.messageCode === "CAS.001.002" ||
      (item.messageCode === "CIM.004.002" &&
        item.tone === "down" &&
        item.to === "initiator"),
  );
  if (finalResultIndex >= 0 && stepIndex >= finalResultIndex) {
    return lastUsable;
  }

  if (usableIndices.length >= 3) {
    return usableIndices[1];
  }
  return stepIndex === 0 ? usableIndices[0] : lastUsable;
}

/**
 * 点击状态节点时反定位到首次进入该状态的步骤下标。
 */
function findFirstStepForState(flow, targetStateIndex) {
  const steps = flow?.steps ?? [];
  for (let i = 0; i < steps.length; i += 1) {
    if (computeStepStateIndex(flow, i) === targetStateIndex) {
      return i;
    }
  }
  return 0;
}

function resolveNotificationScenarioForStep(flow, step) {
  if (!step || !SCENARIO_MESSAGE_CODES.includes(step.messageCode)) {
    return null;
  }
  const byFlow = NOTIFICATION_SCENARIOS.find(
    (scenario) =>
      scenario.messageCode === step.messageCode &&
      scenario.flowLinks.some((link) => link.id === flow.id),
  );
  return byFlow?.code ?? "";
}

const PARTY_ORDER = {
  initiator: 0,
  simulator: 1,
  receiver: 2,
  drawer: 3,
  guarantor: 3,
};

function StepDetail({
  flow,
  step,
  index,
  nextFlow,
  onPrevious,
  onNext,
  onOpenScenarios,
  onSelectFlow,
}) {
  const partyMap = useMemo(
    () => Object.fromEntries(flow.parties.map((party) => [party.key, party])),
    [flow.parties],
  );
  const isInternal = step.kind === "internal";
  const fromName = isInternal
    ? "票据模拟器"
    : partyMap[step.from]?.shortName ?? step.from;
  const toName = isInternal
    ? "票据主档 / 状态事件"
    : partyMap[step.to]?.shortName ?? step.to;
  const matchedScenarioCode = resolveNotificationScenarioForStep(flow, step);

  return (
    <aside className="panel flow-detail-panel">
      <div className="flow-detail-topbar">
        <span className="flow-detail-eyebrow">
          第 {pad(index + 1)} / {pad(flow.steps.length)} 步
        </span>
        <div className="flow-detail-step-buttons">
          <button
            type="button"
            className="ghost"
            disabled={index === 0}
            onClick={onPrevious}
            title="上一步（快捷键 ↑ / ←）"
          >
            ← 上一步
          </button>
          <button
            type="button"
            className="flow-detail-next-btn"
            disabled={index === flow.steps.length - 1}
            onClick={onNext}
            title="下一步（快捷键 ↓ / →）"
          >
            下一步 →
          </button>
        </div>
      </div>

      <div className="flow-detail-body">
        <div className="flow-detail-head">
          <h3>{step.title}</h3>
          <span className={`flow-direction-pill ${step.tone}`}>
            {step.direction}
          </span>
        </div>

        <div className="flow-route">
          <strong>{fromName}</strong>
          <i aria-hidden="true">→</i>
          <strong>{toName}</strong>
        </div>

        {step.messageCode && (
          <div className="flow-detail-message">
            <span className={`flow-msg-code ${step.tone}`}>
              {step.messageCode}
            </span>
            <span>{step.messageName}</span>
          </div>
        )}

        <p>{step.summary}</p>

        <ul className="flow-bullets">
          {step.bullets.map((bullet) => (
            <li key={bullet}>{bullet}</li>
          ))}
        </ul>

        <dl className="flow-field-list">
          {step.fields.map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>

        {SCENARIO_MESSAGE_CODES.includes(step.messageCode) && (
          <button
            type="button"
            className="flow-scenario-link"
            onClick={() =>
              onOpenScenarios?.(step.messageCode, matchedScenarioCode)
            }
          >
            {matchedScenarioCode
              ? `查看 ${step.messageCode}（${matchedScenarioCode}）通知场景 →`
              : `${step.messageCode} 的全部通知场景 →`}
          </button>
        )}

        {nextFlow && (
          <div className="flow-detail-next-flow">
            <span>推荐下一流程</span>
            <button
              type="button"
              className="flow-next-flow-btn"
              onClick={() => onSelectFlow?.(nextFlow.id)}
            >
              {nextFlow.shortCode} {nextFlow.label} →
            </button>
          </div>
        )}

        <small className="flow-detail-hint">
          {isInternal
            ? "该步骤为模拟器内部处理；支持键盘 ↑ / ↓ 快速切步。"
            : "点击左侧步骤或按键盘 ↑ / ↓ 切换字段与规则说明。"}
        </small>
      </div>
    </aside>
  );
}

function StatePanel({ flow, activeStateIndex, onSelectState }) {
  const hasPlannedState = flow.states.some((state) => state.tone === "planned");
  const isMasterDataFlow = Boolean(flow.stateTitle);
  return (
    <section className="panel flow-state-panel">
      <div className="panel-title">
        <div>
          <h2>{flow.stateTitle ?? "票据状态变化"}</h2>
          <p>
            {flow.stateDescription ??
              (isMasterDataFlow
                ? "按业务顺序展示本流程实际写入的主数据状态和变更事件；点击状态卡可定位对应步骤。"
                : hasPlannedState
                  ? "高亮节点与当前步骤实时同步，灰色虚线节点属于后续流程。"
                  : "按业务顺序展示本流程实际写入的票据状态和流通标志；点击状态卡可定位对应步骤。")}
          </p>
        </div>
      </div>
      <div className="flow-state-body">
        <div className="flow-state-track">
          {flow.states.map((state, index) => {
            const isStepActive = index === activeStateIndex;
            const clickable = state.tone !== "planned";
            return (
              <div className="flow-state-item" key={state.key}>
                {index > 0 && (
                  <span
                    className={`flow-state-connector ${
                      state.tone === "planned" ? "planned" : ""
                    }`}
                  >
                    <i aria-hidden="true" />
                    {state.connector ?? "后续"}
                  </span>
                )}
                <article
                  className={`flow-state-card ${state.tone} ${
                    isStepActive ? "is-step-active" : ""
                  } ${clickable ? "is-clickable" : ""}`}
                  role={clickable ? "button" : undefined}
                  tabIndex={clickable ? 0 : undefined}
                  onClick={
                    clickable ? () => onSelectState?.(index) : undefined
                  }
                  onKeyDown={
                    clickable
                      ? (event) => {
                          if (event.key === "Enter" || event.key === " ") {
                            event.preventDefault();
                            onSelectState?.(index);
                          }
                        }
                      : undefined
                  }
                >
                  <span className="flow-state-card-role">
                    {state.role}
                    {isStepActive && (
                      <em className="flow-state-live-tag">当前步骤</em>
                    )}
                  </span>
                  <h4>{state.status}</h4>
                  <dl>
                    {state.circulation !== null && (
                      <div>
                        <dt>流通标志</dt>
                        <dd>{state.circulation}</dd>
                      </div>
                    )}
                    <div>
                      <dt>状态事件</dt>
                      <dd>{state.event}</dd>
                    </div>
                    <div>
                      <dt>触发报文</dt>
                      <dd>{state.message}</dd>
                    </div>
                  </dl>
                  <small>{state.note}</small>
                </article>
              </div>
            );
          })}
        </div>
        <p className="flow-state-note">{flow.stateNote}</p>
      </div>
    </section>
  );
}

function RulesPanel({ flow, nextFlow, onSelectFlow }) {
  const { rules } = flow;
  const extraRules = useMemo(() => collectExtraRules(flow), [flow]);

  return (
    <section className="panel flow-rules-panel">
      <div className="panel-title">
        <div>
          <h2>关键规则</h2>
          <p>
            {rules.description ??
              "包号、子票区间、失败分支、同机构分支和报文触达边界。"}
          </p>
        </div>
      </div>
      <div className="flow-rules-body">
        {rules.packageSegments && (
          <div className="flow-rule">
            <div className="flow-rule-head">
              <strong>30 位票据（包）号</strong>
              <small>1 + 12 + 8 + 8 + 1</small>
            </div>
            <div
              className="flow-package-bar"
              role="img"
              aria-label="30 位票据包号由种类标识、支付系统行号、登记日期、当天流水和校验码组成"
            >
              {rules.packageSegments.map((segment) => (
                <span
                  key={segment.key}
                  className={`flow-package-segment ${segment.key}`}
                  style={{ flex: segment.length }}
                  title={`${segment.label}：${segment.hint}`}
                >
                  {segment.value}
                </span>
              ))}
            </div>
            <div className="flow-package-legend">
              {rules.packageSegments.map((segment) => (
                <span key={segment.key}>
                  <b>{segment.label}</b>
                  <small>
                    {segment.length} 位 · {segment.hint}
                  </small>
                </span>
              ))}
            </div>
          </div>
        )}

        {rules.subrange && (
          <div className="flow-rule">
            <div className="flow-rule-head">
              <strong>子票区间换算</strong>
              <small>标准金额 0.01 CNY</small>
            </div>
            <div className="flow-formula">
              <code>{rules.subrange.formula}</code>
              <code>{rules.subrange.example}</code>
              <span>
                结果：<b>{rules.subrange.result}</b>
              </span>
            </div>
            <p>{rules.subrange.note}</p>
          </div>
        )}

        <div className="flow-rule">
          <div className="flow-rule-head">
            <strong>{rules.failure.title}</strong>
            <small>
              {rules.failure.small ??
                (flow.id === "NES.001"
                  ? "不创建票据主档"
                  : flow.id === "NES.011-AUTO"
                    ? "恢复票据状态"
                    : "不改变票据状态")}
            </small>
          </div>
          <div className="flow-failure-chain">
            {rules.failure.chain.map((item) => (
              <span key={item}>{item}</span>
            ))}
          </div>
          <p>{rules.failure.examples}</p>
        </div>

        <div className="flow-rule boundary">
          <div className="flow-rule-head">
            <strong>{rules.boundary.title}</strong>
            <small>报文触达边界</small>
          </div>
          <p>{rules.boundary.text}</p>
          {nextFlow ? (
            <button
              type="button"
              className="flow-next-link is-clickable"
              onClick={() => onSelectFlow?.(nextFlow.id)}
            >
              {rules.boundary.next} →
            </button>
          ) : (
            <span className="flow-next-link">{rules.boundary.next}</span>
          )}
        </div>

        {extraRules.map((rule) => (
          <div
            className={`flow-rule ${rule.tone ?? "extra"}`}
            key={rule.title}
          >
            <div className="flow-rule-head">
              <strong>{rule.title}</strong>
              <small>{rule.badge}</small>
            </div>
            <p>{rule.text}</p>
          </div>
        ))}
      </div>
    </section>
  );
}

export function BusinessFlowsPage() {
  const [activeFlowId, setActiveFlowId] = useState(
    () => requestedFlow()?.id ?? "NES.001",
  );
  const [activeCategoryKey, setActiveCategoryKey] = useState(() => {
    const flow = requestedFlow();
    return flow ? flowCategoryKey(flow) : FLOW_CATEGORIES[0].key;
  });
  const [view, setView] = useState(
    () => readRequestedNotificationTarget().view,
  );
  useEffect(() => {
    recordAchievementStep(
      "flow-scholar",
      view === NOTIFICATION_VIEW ? "notifications" : "atlas",
      "已浏览流程图谱与 AR/NT 通知场景",
    );
  }, [view]);
  const [scenarioFilters, setScenarioFilters] = useState(
    () => initialScenarioState(readRequestedNotificationTarget()).filters,
  );
  const [scenarioMessageCode, setScenarioMessageCode] = useState(
    () => initialScenarioState(readRequestedNotificationTarget()).messageCode,
  );
  const [activeScenarioCode, setActiveScenarioCode] = useState(
    () => initialScenarioState(readRequestedNotificationTarget()).scenarioCode,
  );
  const [returnFlowContext, setReturnFlowContext] = useState(null);
  const [selectedStepIndex, setSelectedStepIndex] = useState(0);
  const [pathMode, setPathMode] = useState("success");
  const [focusedPartyKey, setFocusedPartyKey] = useState(null);
  const [playing, setPlaying] = useState(false);
  const [ccmSubGroup, setCcmSubGroup] = useState(() => {
    const flow = requestedFlow();
    return flow && flowCategoryKey(flow) === "CCM"
      ? findCcmSubgroupKey(flow.id)
      : CCM_SUBGROUPS[0].key;
  });
  const [nesMoreOpen, setNesMoreOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState("");
  const [motionEnabled, setMotionEnabled] = useState(() => {
    try {
      return window.localStorage.getItem("business-flow-motion") !== "off";
    } catch (error) {
      return true;
    }
  });

  const searchPopoverRef = useRef(null);
  const searchInputRef = useRef(null);
  const nesMorePopoverRef = useRef(null);
  const stepRowRefs = useRef([]);

  const allAvailableFlows = useMemo(
    () => BUSINESS_FLOW_CATALOG.filter((flow) => flow.status === "available"),
    [],
  );
  const allPlannedFlows = useMemo(
    () => BUSINESS_FLOW_CATALOG.filter((flow) => flow.status !== "available"),
    [],
  );
  const categoryTabs = useMemo(
    () =>
      FLOW_CATEGORIES.map((category) => ({
        ...category,
        availableCount: allAvailableFlows.filter(
          (flow) => flowCategoryKey(flow) === category.key,
        ).length,
        plannedCount: allPlannedFlows.filter(
          (flow) => flowCategoryKey(flow) === category.key,
        ).length,
      })),
    [allAvailableFlows, allPlannedFlows],
  );
  const activeCategory =
    categoryTabs.find((category) => category.key === activeCategoryKey) ??
    categoryTabs[0];
  const availableFlows = useMemo(
    () =>
      allAvailableFlows.filter(
        (flow) => flowCategoryKey(flow) === activeCategoryKey,
      ),
    [allAvailableFlows, activeCategoryKey],
  );
  const plannedFlows = useMemo(
    () =>
      allPlannedFlows.filter(
        (flow) => flowCategoryKey(flow) === activeCategoryKey,
      ),
    [allPlannedFlows, activeCategoryKey],
  );
  const activeFlow = useMemo(
    () => getBusinessFlow(activeFlowId),
    [activeFlowId],
  );
  const selectedStep =
    activeFlow.steps[
      Math.min(selectedStepIndex, activeFlow.steps.length - 1)
    ];
  const selectedIndex = activeFlow.steps.findIndex(
    (step) => step.id === selectedStep.id,
  );
  const activeStateIndex = useMemo(
    () => computeStepStateIndex(activeFlow, selectedIndex),
    [activeFlow, selectedIndex],
  );
  const nextFlow = useMemo(() => resolveNextFlow(activeFlow), [activeFlow]);
  const actionEntry = useMemo(
    () => resolveActionEntry(activeFlow),
    [activeFlow],
  );
  const sameOrgRule = useMemo(
    () => findSameOrgRule(activeFlow),
    [activeFlow],
  );
  const sameOrgStopIndex = useMemo(
    () => findSameOrgStopIndex(activeFlow),
    [activeFlow],
  );
  const hasSameOrgBranch = Boolean(sameOrgRule) && sameOrgStopIndex >= 0;

  const compact = activeFlow.steps.length > 5;
  const isTwoParty = activeFlow.parties.length === 2;
  const isFourParty = activeFlow.parties.length === 4;
  const simulatorFirst = activeFlow.parties[0]?.key === "simulator";
  const layoutClass = isTwoParty
    ? "two-party"
    : isFourParty
      ? "four-party"
      : "";

  const searchResults = useMemo(() => {
    const keyword = searchQuery.trim().toLowerCase();
    if (!keyword) return allAvailableFlows;
    const compactKeyword = keyword.replace(/\./g, "");
    return allAvailableFlows.filter((flow) => {
      const haystack = [
        flow.id,
        flow.code,
        flow.shortCode,
        flow.label,
        flow.summary,
        ...(flow.relatedCodes ?? []),
        ...(flow.steps ?? []).map(
          (step) =>
            `${step.messageCode ?? ""} ${step.messageName ?? ""} ${step.title ?? ""} ${(step.chips ?? []).join(" ")}`,
        ),
      ]
        .join(" ")
        .toLowerCase();
      return (
        haystack.includes(keyword) ||
        (compactKeyword && haystack.replace(/\./g, "").includes(compactKeyword))
      );
    });
  }, [allAvailableFlows, searchQuery]);

  const nesLifecycleFlows = useMemo(
    () =>
      NES_LIFECYCLE_IDS.map((id) =>
        allAvailableFlows.find((flow) => flow.id === id),
      ).filter(Boolean),
    [allAvailableFlows],
  );
  const nesBranchFlows = useMemo(
    () =>
      allAvailableFlows.filter(
        (flow) =>
          flowCategoryKey(flow) === "NES" && !NES_LIFECYCLE_IDS.includes(flow.id),
      ),
    [allAvailableFlows],
  );
  const pkmOrderedFlows = useMemo(() => {
    const ordered = PKM_CHAIN_IDS.map((id) =>
      allAvailableFlows.find((flow) => flow.id === id),
    ).filter(Boolean);
    const extras = allAvailableFlows.filter(
      (flow) =>
        flowCategoryKey(flow) === "PKM" && !PKM_CHAIN_IDS.includes(flow.id),
    );
    return [...ordered, ...extras];
  }, [allAvailableFlows]);
  const pamOrderedFlows = useMemo(() => {
    const ordered = PAM_CHAIN_IDS.map((id) =>
      allAvailableFlows.find((flow) => flow.id === id),
    ).filter(Boolean);
    const extras = allAvailableFlows.filter(
      (flow) =>
        flowCategoryKey(flow) === "PAM" && !PAM_CHAIN_IDS.includes(flow.id),
    );
    return [...ordered, ...extras];
  }, [allAvailableFlows]);

  const visibleCcmFlows = useMemo(() => {
    const ccmFlows = allAvailableFlows.filter(
      (flow) => flowCategoryKey(flow) === "CCM",
    );
    const subgroup =
      CCM_SUBGROUPS.find((item) => item.key === ccmSubGroup) ??
      CCM_SUBGROUPS[0];
    return subgroup.ids
      .map((id) => ccmFlows.find((flow) => flow.id === id))
      .filter(Boolean);
  }, [allAvailableFlows, ccmSubGroup]);

  const toggleMotion = () => {
    setMotionEnabled((current) => {
      const next = !current;
      try {
        window.localStorage.setItem(
          "business-flow-motion",
          next ? "on" : "off",
        );
      } catch (error) {
        // 本地存储不可用时只影响记忆，不影响当前页面切换。
      }
      return next;
    });
  };

  const selectFlowById = (flowId, stepIdx = 0) => {
    const flow = getBusinessFlow(flowId);
    if (!flow || flow.status !== "available") return;
    setPlaying(false);
    setView("flows");
    setActiveCategoryKey(flowCategoryKey(flow));
    setActiveFlowId(flow.id);
    setSelectedStepIndex(
      Math.max(0, Math.min(stepIdx, flow.steps.length - 1)),
    );
    setPathMode("success");
    setFocusedPartyKey(null);
    setSearchOpen(false);
    setNesMoreOpen(false);
    if (flowCategoryKey(flow) === "CCM") {
      setCcmSubGroup(findCcmSubgroupKey(flow.id));
    }
    const nextHash = `#business-flows?flow=${encodeURIComponent(flow.id)}`;
    if (window.location.hash !== nextHash) {
      window.history.replaceState(null, "", nextHash);
    }
  };

  const selectCategory = (categoryKey) => {
    if (categoryKey === activeCategoryKey && view !== NOTIFICATION_VIEW) return;
    const preferred =
      categoryKey === "NES"
        ? allAvailableFlows.find((flow) => flow.id === "NES.001")
        : categoryKey === "CCM"
          ? allAvailableFlows.find((flow) => flow.id === "CCM.005") ??
            allAvailableFlows.find(
              (flow) => flowCategoryKey(flow) === categoryKey,
            )
          : allAvailableFlows.find(
              (flow) => flowCategoryKey(flow) === categoryKey,
            );
    if (!preferred) return;
    selectFlowById(preferred.id, 0);
  };

  const selectCcmSubGroup = (groupKey) => {
    const subgroup = CCM_SUBGROUPS.find((item) => item.key === groupKey);
    if (!subgroup) return;
    setCcmSubGroup(subgroup.key);
    if (!subgroup.ids.includes(activeFlow.id)) {
      const firstFlow = subgroup.ids
        .map((id) => allAvailableFlows.find((flow) => flow.id === id))
        .find(Boolean);
      if (firstFlow) {
        selectFlowById(firstFlow.id, 0);
      }
    }
  };

  const syncNotificationHash = (messageCode, scenarioCode = "") => {
    const params = new URLSearchParams();
    params.set("view", NOTIFICATION_VIEW);
    if (messageCode) params.set("messageCode", messageCode);
    if (scenarioCode) params.set("scenario", scenarioCode);
    const nextHash = `#business-flows?${params.toString()}`;
    if (window.location.hash !== nextHash) {
      window.history.replaceState(null, "", nextHash);
    }
  };

  /**
   * 从流程图步骤跳到通知场景视图，优先定位到具体场景码，并保留返回原流程的上下文。
   */
  const openNotificationScenarios = (messageCode, scenarioCode = "") => {
    const nextMessageCode = SCENARIO_MESSAGE_CODES.includes(messageCode)
      ? messageCode
      : DEFAULT_SCENARIO_MESSAGE;
    setPlaying(false);
    setReturnFlowContext({
      id: activeFlow.id,
      shortCode: activeFlow.shortCode,
      label: activeFlow.label,
      stepIndex: selectedIndex,
    });
    setView(NOTIFICATION_VIEW);
    setScenarioMessageCode(nextMessageCode);
    setScenarioFilters({ ...EMPTY_SCENARIO_FILTERS });
    setActiveScenarioCode(scenarioCode || "");
    syncNotificationHash(nextMessageCode, scenarioCode || "");
    window.scrollTo(0, 0);
  };

  const switchScenarioMessage = (messageCode) => {
    if (!SCENARIO_MESSAGE_CODES.includes(messageCode)) return;
    setScenarioMessageCode(messageCode);
    setActiveScenarioCode("");
    syncNotificationHash(messageCode, "");
  };

  const openScenarioFlow = (flowId) => {
    setReturnFlowContext(null);
    selectFlowById(flowId, 0);
    window.scrollTo(0, 0);
  };

  const handleReturnToFlow = () => {
    if (!returnFlowContext) {
      setView("flows");
      const nextHash = `#business-flows?flow=${encodeURIComponent(activeFlow.id)}`;
      if (window.location.hash !== nextHash) {
        window.history.replaceState(null, "", nextHash);
      }
      return;
    }
    const target = returnFlowContext;
    setReturnFlowContext(null);
    selectFlowById(target.id, target.stepIndex ?? 0);
  };

  const openScenarioPage = (hash) => {
    if (!hash) return;
    window.location.hash = hash;
  };

  const togglePlay = () => {
    if (playing) {
      setPlaying(false);
      return;
    }
    if (selectedIndex >= activeFlow.steps.length - 1) {
      setSelectedStepIndex(0);
    }
    setPlaying(true);
  };

  const stepSegments = useMemo(() => {
    const groups = activeFlow.groups ?? [];
    const ranges = groups
      .map((group) => ({
        ...group,
        start: activeFlow.steps.findIndex(
          (step) => step.id === group.startStepId,
        ),
        end: activeFlow.steps.findIndex(
          (step) => step.id === group.endStepId,
        ),
      }))
      .filter((group) => group.start >= 0 && group.end >= group.start);
    const segments = [];
    activeFlow.steps.forEach((step, index) => {
      const group = ranges.find(
        (item) => index >= item.start && index <= item.end,
      );
      const last = segments[segments.length - 1];
      if (group && last?.group?.id === group.id) {
        last.items.push({ step, index });
      } else {
        segments.push({
          group: group ?? null,
          items: [{ step, index }],
        });
      }
    });
    return segments;
  }, [activeFlow]);

  // 切换流程时重置路径视角、角色聚焦与演示态
  useEffect(() => {
    setSelectedStepIndex(0);
    setPathMode("success");
    setFocusedPartyKey(null);
    setPlaying(false);
    stepRowRefs.current = [];
  }, [activeFlowId]);

  // 逐步演示定时器（纯状态更新 + 副作用分离）
  useEffect(() => {
    if (!playing || view === NOTIFICATION_VIEW) return undefined;
    const timer = window.setInterval(() => {
      setSelectedStepIndex((current) =>
        current >= activeFlow.steps.length - 1 ? current : current + 1,
      );
    }, 1600);
    return () => window.clearInterval(timer);
  }, [playing, view, activeFlow.steps.length]);

  useEffect(() => {
    if (!playing || view === NOTIFICATION_VIEW) return;
    stepRowRefs.current[selectedStepIndex]?.scrollIntoView({
      block: "nearest",
      behavior: "smooth",
    });
    if (selectedStepIndex >= activeFlow.steps.length - 1) {
      setPlaying(false);
    }
  }, [playing, view, selectedStepIndex, activeFlow.steps.length]);

  // 键盘 ↑/↓/←/→ 切步与 Esc 关闭弹层
  useEffect(() => {
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        setSearchOpen(false);
        setNesMoreOpen(false);
        return;
      }
      if (view === NOTIFICATION_VIEW) return;
      const tag = event.target?.tagName;
      if (
        tag === "INPUT" ||
        tag === "TEXTAREA" ||
        tag === "SELECT" ||
        event.target?.isContentEditable
      ) {
        return;
      }
      if (event.key === "ArrowDown" || event.key === "ArrowRight") {
        event.preventDefault();
        setPlaying(false);
        setSelectedStepIndex((current) => {
          const next = Math.min(activeFlow.steps.length - 1, current + 1);
          stepRowRefs.current[next]?.scrollIntoView({
            block: "nearest",
            behavior: "smooth",
          });
          return next;
        });
      } else if (event.key === "ArrowUp" || event.key === "ArrowLeft") {
        event.preventDefault();
        setPlaying(false);
        setSelectedStepIndex((current) => {
          const prev = Math.max(0, current - 1);
          stepRowRefs.current[prev]?.scrollIntoView({
            block: "nearest",
            behavior: "smooth",
          });
          return prev;
        });
      }
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [view, activeFlow.steps.length]);

  // 点击弹层外部关闭跨族搜索和 NES 更多支线浮层
  useEffect(() => {
    if (!searchOpen && !nesMoreOpen) return undefined;
    const handlePointerDown = (event) => {
      if (
        searchOpen &&
        searchPopoverRef.current &&
        !searchPopoverRef.current.contains(event.target)
      ) {
        setSearchOpen(false);
      }
      if (
        nesMoreOpen &&
        nesMorePopoverRef.current &&
        !nesMorePopoverRef.current.contains(event.target)
      ) {
        setNesMoreOpen(false);
      }
    };
    window.addEventListener("mousedown", handlePointerDown);
    return () => window.removeEventListener("mousedown", handlePointerDown);
  }, [searchOpen, nesMoreOpen]);

  useEffect(() => {
    if (searchOpen) {
      window.setTimeout(() => searchInputRef.current?.focus(), 0);
    }
  }, [searchOpen]);

  // 同一页面内通过全局搜索切换流程或通知场景时，hash 只改查询串不会重建组件，需要监听后同步。
  useEffect(() => {
    const handleHashChange = () => {
      const target = readRequestedNotificationTarget();
      if (target.view === NOTIFICATION_VIEW) {
        const initial = initialScenarioState(target);
        setPlaying(false);
        setReturnFlowContext(null);
        setView(NOTIFICATION_VIEW);
        setScenarioFilters(initial.filters);
        setScenarioMessageCode(initial.messageCode);
        setActiveScenarioCode(initial.scenarioCode);
        return;
      }
      const flow = readRequestedFlow();
      if (flow) {
        setPlaying(false);
        setView("flows");
        setActiveCategoryKey(flowCategoryKey(flow));
        setActiveFlowId(flow.id);
        if (flowCategoryKey(flow) === "CCM") {
          setCcmSubGroup(findCcmSubgroupKey(flow.id));
        }
        return;
      }
      if (window.location.hash.replace(/^#/, "").split("?")[0] === "business-flows") {
        setPlaying(false);
        setReturnFlowContext(null);
        setView("flows");
      }
    };
    window.addEventListener("hashchange", handleHashChange);
    return () => window.removeEventListener("hashchange", handleHashChange);
  }, []);

  const isStepTouchingFocusedParty = (step) => {
    if (!focusedPartyKey) return true;
    return step.from === focusedPartyKey || step.to === focusedPartyKey;
  };

  const renderStepRow = (step, index) => {
    const selected = index === selectedIndex;
    const isPast = index < selectedIndex;
    const isInternal = step.kind === "internal";
    const reverse = PARTY_ORDER[step.to] < PARTY_ORDER[step.from];
    const partyDimmed = !isStepTouchingFocusedParty(step);
    const sameOrgPause =
      pathMode === "sameOrg" && hasSameOrgBranch && index === sameOrgStopIndex;
    const sameOrgSkipped =
      pathMode === "sameOrg" && hasSameOrgBranch && index > sameOrgStopIndex;
    const isFailureDivergence =
      pathMode === "fail" &&
      (index === 0 ||
        (step.kind === "message" &&
          step.tone === "up" &&
          step.from === "receiver" &&
          step.messageCode === "CIM.004.002"));

    return (
      <button
        key={step.id}
        ref={(el) => {
          stepRowRefs.current[index] = el;
        }}
        type="button"
        className={`flow-step-row ${step.kind} ${
          step.tone !== step.kind ? step.tone : ""
        } from-${step.from} to-${step.to} ${reverse ? "reverse" : ""} ${
          selected ? "selected" : ""
        } ${isPast ? "is-past" : ""} ${partyDimmed ? "is-party-dimmed" : ""} ${
          sameOrgSkipped ? "is-path-skipped" : ""
        } ${isFailureDivergence ? "is-fail-branch" : ""}`}
        aria-pressed={selected}
        onClick={() => {
          setPlaying(false);
          setSelectedStepIndex(index);
        }}
      >
        <span className="flow-step-index">{pad(index + 1)}</span>
        {sameOrgPause && (
          <span className="flow-step-branch-tag pause">
            ⏸ 同机构在此暂停待人工签收
          </span>
        )}
        {sameOrgSkipped && (
          <span className="flow-step-branch-tag skipped">同机构不自动生成</span>
        )}
        {isFailureDivergence && (
          <span className="flow-step-branch-tag fail">
            ⚠ {index === 0 ? "校验失败分叉点" : "拒签/拒付分叉点"}
          </span>
        )}

        {isInternal ? (
          <>
            <span className="flow-step-label self">
              <span className="flow-msg-code internal">内部处理</span>
              <strong>{step.title}</strong>
              <small>{step.badge}</small>
            </span>
            <span className="flow-self-box" aria-hidden="true">
              {step.internalChips.map((chip) => (
                <i key={chip}>{chip}</i>
              ))}
            </span>
          </>
        ) : (
          <>
            <span
              className={`flow-step-label from-${step.from} to-${step.to}`}
            >
              <span className={`flow-msg-code ${step.tone}`}>
                {step.messageCode}
              </span>
              <strong>{step.messageName}</strong>
              <small>
                {step.direction} · {step.badge}
              </small>
            </span>
            <span className={`flow-arrow ${step.tone}`} aria-hidden="true">
              <i className="flow-arrow-pulse" />
              <i className="flow-arrow-pulse flow-arrow-pulse-secondary" />
            </span>
          </>
        )}
      </button>
    );
  };

  const renderFamilyRail = () => {
    if (activeCategoryKey === "NES") {
      const activeInBranch = nesBranchFlows.some(
        (flow) => flow.id === activeFlow.id,
      );
      return (
        <div
          className="flow-tabs flow-rail nes-rail"
          role="tablist"
          aria-label="票据业务生命周期主链"
        >
          <span className="flow-rail-label">主链</span>
          <div className="flow-rail-chain">
            {nesLifecycleFlows.map((flow, idx) => (
              <span className="flow-rail-chain-item" key={flow.id}>
                {idx > 0 && (
                  <span className="flow-rail-arrow" aria-hidden="true">
                    ─
                  </span>
                )}
                <button
                  type="button"
                  role="tab"
                  aria-selected={activeFlow.id === flow.id}
                  className={`flow-rail-pill ${
                    activeFlow.id === flow.id ? "active" : ""
                  }`}
                  onClick={() => selectFlowById(flow.id)}
                  title={`${flow.code} · ${flow.summary}`}
                >
                  <span className="flow-rail-step-no">{idx + 1}.</span>
                  <strong>{flow.label}</strong>
                  <small>{flow.shortCode}</small>
                </button>
              </span>
            ))}
          </div>

          <div className="flow-more-wrap" ref={nesMorePopoverRef}>
            <button
              type="button"
              className={`flow-more-trigger ${
                activeInBranch ? "active" : ""
              } ${nesMoreOpen ? "open" : ""}`}
              aria-expanded={nesMoreOpen}
              onClick={() => setNesMoreOpen((open) => !open)}
            >
              {activeInBranch
                ? `支线 · ${activeFlow.label}`
                : `更多支线 (${nesBranchFlows.length})`}
              <span aria-hidden="true">▾</span>
            </button>

            {nesMoreOpen && (
              <div className="flow-popover flow-more-popover" role="dialog">
                <div className="flow-popover-section">
                  <div className="flow-popover-heading">
                    其他票据业务（{nesBranchFlows.length} 条可用）
                  </div>
                  <div className="flow-branch-grid">
                    {nesBranchFlows.map((flow) => (
                      <button
                        key={flow.id}
                        type="button"
                        className={`flow-branch-card ${
                          activeFlow.id === flow.id ? "active" : ""
                        }`}
                        onClick={() => selectFlowById(flow.id)}
                        title={flow.summary}
                      >
                        <span className="flow-tab-code">{flow.shortCode}</span>
                        <strong>{flow.label}</strong>
                        <small>
                          {flow.partyCount} 方 · {flow.messageCount} 条报文
                        </small>
                      </button>
                    ))}
                  </div>
                </div>
                {plannedFlows.length > 0 && (
                  <div className="flow-popover-section planned">
                    <div className="flow-popover-heading">
                      规划中流程（{plannedFlows.length} 条待绘制）
                    </div>
                    <div className="flow-planned-inline">
                      {plannedFlows.map((flow) => (
                        <span
                          key={flow.id}
                          className="flow-planned-chip"
                          title={flow.summary}
                        >
                          <b>{flow.shortCode}</b>
                          {flow.label}
                        </span>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            )}
          </div>
        </div>
      );
    }

    if (activeCategoryKey === "CCM") {
      return (
        <div
          className="flow-tabs flow-rail ccm-rail"
          role="tablist"
          aria-label="CCM 公共控制类流程"
        >
          <div
            className="flow-ccm-segment"
            role="group"
            aria-label="CCM 场景分组"
          >
            {CCM_SUBGROUPS.map((group) => {
              const count = availableFlows.filter((flow) =>
                group.ids.includes(flow.id),
              ).length;
              return (
                <button
                  key={group.key}
                  type="button"
                  className={ccmSubGroup === group.key ? "active" : ""}
                  onClick={() => selectCcmSubGroup(group.key)}
                >
                  <span>{group.label}</span>
                  <small>{count}</small>
                </button>
              );
            })}
          </div>
          <span className="flow-rail-divider" aria-hidden="true" />
          <div className="flow-rail-chips">
            {visibleCcmFlows.map((flow) => (
              <button
                key={flow.id}
                type="button"
                role="tab"
                aria-selected={activeFlow.id === flow.id}
                className={`flow-rail-chip ${
                  activeFlow.id === flow.id ? "active" : ""
                }`}
                onClick={() => selectFlowById(flow.id)}
                title={flow.summary}
              >
                <span className="flow-tab-code">{flow.shortCode}</span>
                <strong>{flow.label}</strong>
              </button>
            ))}
          </div>
        </div>
      );
    }

    if (activeCategoryKey === "PKM") {
      return (
        <div
          className="flow-tabs flow-rail pkm-rail"
          role="tablist"
          aria-label="PKM 安全控制类流程"
        >
          <span className="flow-rail-label">引导顺序</span>
          <div className="flow-rail-chain">
            <button
              type="button"
              className="flow-rail-prereq"
              onClick={() => selectFlowById("CCM.013-UP")}
              title="点击查看 CCM.013 上行绑证流程"
            >
              前置：CCM013 上行绑证
            </button>
            {pkmOrderedFlows.map((flow, idx) => (
              <span className="flow-rail-chain-item" key={flow.id}>
                <span className="flow-rail-arrow" aria-hidden="true">
                  →
                </span>
                <button
                  type="button"
                  role="tab"
                  aria-selected={activeFlow.id === flow.id}
                  className={`flow-rail-pill ${
                    activeFlow.id === flow.id ? "active" : ""
                  }`}
                  onClick={() => selectFlowById(flow.id)}
                  title={flow.summary}
                >
                  <span className="flow-rail-step-no">{idx + 1}.</span>
                  <strong>{flow.label}</strong>
                  <small>{flow.shortCode}</small>
                </button>
              </span>
            ))}
          </div>
        </div>
      );
    }

    if (activeCategoryKey === "PAM") {
      return (
        <div
          className="flow-tabs flow-rail pam-rail"
          role="tablist"
          aria-label="PAM 主动管理类流程"
        >
          <span className="flow-rail-label">管理链路</span>
          <div className="flow-rail-chain">
            {pamOrderedFlows.map((flow, idx) => (
              <span className="flow-rail-chain-item" key={flow.id}>
                {idx > 0 && (
                  <span className="flow-rail-arrow" aria-hidden="true">
                    →
                  </span>
                )}
                <button
                  type="button"
                  role="tab"
                  aria-selected={activeFlow.id === flow.id}
                  className={`flow-rail-pill ${
                    activeFlow.id === flow.id ? "active" : ""
                  }`}
                  onClick={() => selectFlowById(flow.id)}
                  title={flow.summary}
                >
                  <span className="flow-rail-step-no">{idx + 1}.</span>
                  <strong>{flow.label}</strong>
                  <small>{flow.shortCode}</small>
                </button>
              </span>
            ))}
          </div>
          <span className="flow-rail-tail-note">
            均同步下发 <code>PAM.004.001</code> 通知
          </span>
        </div>
      );
    }

    // MEM 及其他扩展分类
    return (
      <div
        className="flow-tabs flow-rail mem-rail"
        role="tablist"
        aria-label={`${activeCategory.label}流程`}
      >
        <span className="flow-rail-label">流程</span>
        <div className="flow-rail-chips">
          {availableFlows.map((flow) => (
            <button
              key={flow.id}
              type="button"
              role="tab"
              aria-selected={activeFlow.id === flow.id}
              className={`flow-rail-chip ${
                activeFlow.id === flow.id ? "active" : ""
              }`}
              onClick={() => selectFlowById(flow.id)}
              title={flow.summary}
            >
              <span className="flow-tab-code">{flow.shortCode}</span>
              <strong>{flow.label}</strong>
            </button>
          ))}
        </div>
      </div>
    );
  };

  return (
    <>
      <section className="flow-hero flow-hero-light">
        <div className="flow-nav-row">
          <div
            className="flow-view-switch flow-underline-tabs"
            role="tablist"
            aria-label="票交所接口规范分册与通知场景"
          >
            {categoryTabs.map((category) => {
              const isSelected =
                view !== NOTIFICATION_VIEW &&
                activeCategoryKey === category.key;
              const compactLabel = String(
                category.shortLabel ?? category.label,
              ).replace(/分册$/, "");
              return (
                <button
                  key={category.key}
                  type="button"
                  role="tab"
                  aria-selected={isSelected}
                  className={`flow-underline-tab ${isSelected ? "active" : ""}`}
                  onClick={() => selectCategory(category.key)}
                  disabled={category.availableCount === 0}
                  title={category.description}
                >
                  <span className="flow-underline-code">{category.key}</span>
                  <span>{compactLabel}</span>
                  <sup className="flow-underline-count">
                    {category.availableCount}
                  </sup>
                </button>
              );
            })}

            <span className="flow-nav-divider" aria-hidden="true" />

            <button
              type="button"
              role="tab"
              aria-selected={view === NOTIFICATION_VIEW}
              className={`flow-underline-tab flow-underline-tab-notice ${
                view === NOTIFICATION_VIEW ? "active" : ""
              }`}
              onClick={() => {
                setPlaying(false);
                setView(NOTIFICATION_VIEW);
                syncNotificationHash(scenarioMessageCode, activeScenarioCode);
              }}
              title="CIM.018 / CIM.019 横切通用通知场景矩阵"
            >
              <span>通知场景 AR/NT</span>
              <sup className="flow-underline-count">
                {NOTIFICATION_SCENARIOS.length}
              </sup>
            </button>
          </div>

          {view !== NOTIFICATION_VIEW ? (
            <div className="flow-search-wrap" ref={searchPopoverRef}>
              <div className="flow-inline-search-box">
                <input
                  ref={searchInputRef}
                  type="text"
                  className="flow-inline-search-input"
                  value={searchQuery}
                  aria-label="搜索全部业务流程"
                  onFocus={() => setSearchOpen(true)}
                  onChange={(event) => {
                    setSearchQuery(event.target.value);
                    setSearchOpen(true);
                  }}
                  placeholder="搜流程 / 报文码..."
                />
                {searchQuery && (
                  <button
                    type="button"
                    className="flow-inline-search-clear"
                    aria-label="清空流程搜索"
                    onClick={() => {
                      setSearchQuery("");
                      searchInputRef.current?.focus();
                    }}
                  >
                    ×
                  </button>
                )}
              </div>
              {searchOpen && (
                <div
                  className="flow-popover flow-search-popover"
                  role="dialog"
                  aria-label="搜索结果"
                >
                  <div className="flow-search-list">
                    {searchResults.map((flow) => (
                      <button
                        key={flow.id}
                        type="button"
                        className={`flow-search-item ${
                          flow.id === activeFlow.id ? "active" : ""
                        }`}
                        onClick={() => {
                          setSearchQuery("");
                          selectFlowById(flow.id);
                        }}
                      >
                        <span className="flow-search-item-main">
                          <span className="flow-tab-code">
                            {flow.shortCode}
                          </span>
                          <strong>{flow.label}</strong>
                        </span>
                        <small>
                          {flowCategoryKey(flow)} · {flow.steps.length} 步
                        </small>
                      </button>
                    ))}
                    {searchResults.length === 0 && (
                      <div className="flow-search-empty">
                        没有匹配的流程，试试报文号或业务关键词。
                      </div>
                    )}
                  </div>
                </div>
              )}
            </div>
          ) : (
            <span className="flow-view-switch-hint">
              CIM.018 / CIM.019 横切通知场景口径
            </span>
          )}
        </div>

        {view !== NOTIFICATION_VIEW && renderFamilyRail()}
      </section>

      {view === NOTIFICATION_VIEW ? (
        <NotificationScenariosView
          scenarios={NOTIFICATION_SCENARIOS}
          activeCode={activeScenarioCode}
          onSelect={setActiveScenarioCode}
          messageCode={scenarioMessageCode}
          onMessageCodeChange={switchScenarioMessage}
          filters={scenarioFilters}
          onFiltersChange={setScenarioFilters}
          onOpenFlow={openScenarioFlow}
          onOpenPage={openScenarioPage}
          returnFlow={returnFlowContext}
          onReturnToFlow={handleReturnToFlow}
          onDismissReturnFlow={() => setReturnFlowContext(null)}
        />
      ) : (
        <>
          <div className="flow-workspace">
            <section className="panel flow-canvas-panel">
              <div className="flow-canvas-header">
                <div className="flow-canvas-top-row">
                  <div className="flow-canvas-title-row">
                    <h2>{activeFlow.label}</h2>
                    <span className="flow-code-plain">{activeFlow.code}</span>
                    <span className="flow-meta-plain">
                      · {activeFlow.level} · {activeFlow.partyCount} 方{" "}
                      {activeFlow.steps.length} 步
                    </span>
                  </div>
                  <div className="flow-control-actions">
                    {actionEntry && (
                      <button
                        type="button"
                        className="flow-action-primary"
                        onClick={() => {
                          window.location.hash = actionEntry.hash;
                        }}
                      >
                        {actionEntry.label}
                      </button>
                    )}
                    <button
                      type="button"
                      className="flow-real-link"
                      onClick={() => {
                        const rawCode = String(activeFlow.code ?? "").replace(
                          /-(UP|DOWN)$/i,
                          "",
                        );
                        const matchedCode =
                          rawCode.match(/[A-Z]{3}\.\d{3}(?:\.\d{3})?/i)?.[0] ??
                          "";
                        const baseCode =
                          matchedCode ||
                          activeFlow.steps?.find((step) => step.messageCode)
                            ?.messageCode ||
                          "";
                        window.location.hash = baseCode
                          ? `messages?messageCode=${encodeURIComponent(baseCode)}`
                          : "messages";
                      }}
                    >
                      真实报文 →
                    </button>
                  </div>
                </div>

                <div className="flow-canvas-sub-row">
                  <p className="flow-canvas-summary">{activeFlow.summary}</p>
                  <div className="flow-canvas-toolbar">
                    <div
                      className="flow-path-switch"
                      role="group"
                      aria-label="时序路径视角"
                    >
                      <button
                        type="button"
                        className={pathMode === "success" ? "active" : ""}
                        onClick={() => setPathMode("success")}
                      >
                        成功
                      </button>
                      <button
                        type="button"
                        className={pathMode === "fail" ? "active" : ""}
                        onClick={() => setPathMode("fail")}
                      >
                        失败
                      </button>
                      {hasSameOrgBranch && (
                        <button
                          type="button"
                          className={pathMode === "sameOrg" ? "active" : ""}
                          onClick={() => setPathMode("sameOrg")}
                        >
                          同机构
                        </button>
                      )}
                    </div>

                    <div className="flow-canvas-actions">
                      {focusedPartyKey && (
                        <button
                          type="button"
                          className="flow-party-clear"
                          onClick={() => setFocusedPartyKey(null)}
                        >
                          聚焦：
                          {activeFlow.parties.find(
                            (party) => party.key === focusedPartyKey,
                          )?.shortName ?? focusedPartyKey}{" "}
                          ×
                        </button>
                      )}
                      <button
                        type="button"
                        className={`flow-play-toggle ${playing ? "playing" : ""}`}
                        onClick={togglePlay}
                        title="自动按步播放当前流程"
                      >
                        {playing ? "■ 停止" : "▶ 演示"}
                      </button>
                      <button
                        type="button"
                        className={`flow-motion-toggle ${
                          motionEnabled ? "on" : ""
                        }`}
                        aria-pressed={motionEnabled}
                        title="开启或关闭当前步骤的箭头流向动效"
                        onClick={toggleMotion}
                      >
                        <span className="flow-motion-led" aria-hidden="true" />
                        动效
                      </button>
                    </div>
                  </div>
                </div>
              </div>

              {pathMode === "fail" && activeFlow.rules?.failure && (
                <div className="flow-path-banner fail">
                  <strong>{activeFlow.rules.failure.title}：</strong>
                  <span>{activeFlow.rules.failure.chain.join(" → ")}</span>
                </div>
              )}

              {pathMode === "sameOrg" && sameOrgRule && (
                <div className="flow-path-banner same-org">
                  <strong>同机构分支（{sameOrgRule.badge}）：</strong>
                  <span>{sameOrgRule.text}</span>
                </div>
              )}

              {activeFlow.states?.length > 0 && (
                <div className="flow-live-state-bar">
                  <span className="flow-live-state-label">
                    {activeFlow.stateTitle ? "状态演进" : "状态演进"}
                  </span>
                  <div className="flow-live-state-track">
                    {activeFlow.states.map((state, idx) => {
                      const isCurrent = idx === activeStateIndex;
                      const isPast =
                        idx < activeStateIndex && state.tone !== "planned";
                      const isPlanned = state.tone === "planned";
                      return (
                        <span
                          className="flow-live-state-node-wrap"
                          key={state.key}
                        >
                          {idx > 0 && (
                            <span
                              className="flow-live-state-arrow"
                              aria-hidden="true"
                            >
                              ──
                            </span>
                          )}
                          <button
                            type="button"
                            disabled={isPlanned}
                            className={`flow-live-state-pill ${
                              isCurrent
                                ? "active"
                                : isPast
                                  ? "past"
                                  : isPlanned
                                    ? "planned"
                                    : ""
                            }`}
                            onClick={() => {
                              setPlaying(false);
                              setSelectedStepIndex(
                                findFirstStepForState(activeFlow, idx),
                              );
                            }}
                            title={`${state.role}：${state.note}`}
                          >
                            <i aria-hidden="true" />
                            <strong>{state.status}</strong>
                            {state.circulation && (
                              <span>· {state.circulation}</span>
                            )}
                          </button>
                        </span>
                      );
                    })}
                  </div>
                </div>
              )}

              <div
                className={`flow-canvas ${
                  motionEnabled ? "" : "flow-motion-off"
                }`}
              >
                <div className="flow-party-sticky">
                  <div className={`flow-party-grid ${layoutClass}`}>
                    {activeFlow.parties.map((party) => {
                      const isFocused = focusedPartyKey === party.key;
                      const isDimmed =
                        Boolean(focusedPartyKey) && !isFocused;
                      return (
                        <button
                          key={party.key}
                          type="button"
                          className={`flow-party ${party.tone} ${
                            isFocused ? "is-focused" : ""
                          } ${isDimmed ? "is-dimmed" : ""}`}
                          aria-pressed={isFocused}
                          title={`${party.tag} · 点击仅高亮涉及该角色的报文步骤`}
                          onClick={() =>
                            setFocusedPartyKey((current) =>
                              current === party.key ? null : party.key,
                            )
                          }
                        >
                          <span
                            className="flow-party-glyph"
                            aria-hidden="true"
                          >
                            {party.glyph}
                          </span>
                          <span className="flow-party-role">{party.role}</span>
                          <strong>{party.name}</strong>
                          <small>{party.sub}</small>
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div
                  className={`flow-sequence ${compact ? "compact" : ""} ${
                    layoutClass
                  } ${simulatorFirst ? "simulator-first" : ""}`}
                >
                  {activeFlow.parties.map((party, index) => (
                    <span
                      key={party.key}
                      className={`flow-lifeline line-${index + 1}`}
                      aria-hidden="true"
                    />
                  ))}

                  {stepSegments.map((segment) => {
                    const rows = segment.items.map(({ step, index }) =>
                      renderStepRow(step, index),
                    );
                    if (!segment.group) {
                      return rows;
                    }
                    return (
                      <div
                        className={`flow-step-group ${
                          segment.group.tone ?? ""
                        }`}
                        key={segment.group.id}
                      >
                        <span className="flow-group-label">
                          <strong>{segment.group.label}</strong>
                          {segment.group.note && (
                            <small>{segment.group.note}</small>
                          )}
                        </span>
                        {rows}
                      </div>
                    );
                  })}
                </div>

                {/* 窄屏（≤760px）步骤列表降级视图，不再隐藏整个流程图 */}
                <div className="flow-mobile-steps" aria-label="步骤列表">
                  {activeFlow.steps.map((step, index) => (
                    <button
                      key={step.id}
                      type="button"
                      className={`flow-mobile-step ${
                        index === selectedIndex ? "selected" : ""
                      }`}
                      onClick={() => {
                        setPlaying(false);
                        setSelectedStepIndex(index);
                      }}
                    >
                      <span className="flow-step-index">{pad(index + 1)}</span>
                      <span className="flow-mobile-step-body">
                        <span className={`flow-msg-code ${step.tone}`}>
                          {step.messageCode ?? "内部处理"}
                        </span>
                        <strong>{step.title}</strong>
                      </span>
                    </button>
                  ))}
                </div>

                <div className="flow-canvas-foot">
                  <span>
                    <i className="up" aria-hidden="true" />
                    上行报文
                  </span>
                  <span>
                    <i className="down" aria-hidden="true" />
                    下行报文
                  </span>
                  <span>
                    <i className="internal" aria-hidden="true" />
                    模拟器内部处理
                  </span>
                  <span className="flow-foot-note">
                    点击角色卡片可聚焦该方报文 · 仅当前焦点步骤播放流向动效 ·
                    支持 ↑ / ↓ 切步
                  </span>
                </div>
              </div>
            </section>

            <StepDetail
              flow={activeFlow}
              step={selectedStep}
              index={selectedIndex}
              nextFlow={nextFlow}
              onPrevious={() => {
                setPlaying(false);
                setSelectedStepIndex((current) => Math.max(0, current - 1));
              }}
              onNext={() => {
                setPlaying(false);
                setSelectedStepIndex((current) =>
                  Math.min(activeFlow.steps.length - 1, current + 1),
                );
              }}
              onOpenScenarios={openNotificationScenarios}
              onSelectFlow={(flowId) => selectFlowById(flowId, 0)}
            />
          </div>

          <div className="flow-bottom-grid">
            <StatePanel
              flow={activeFlow}
              activeStateIndex={activeStateIndex}
              onSelectState={(idx) => {
                setPlaying(false);
                setSelectedStepIndex(findFirstStepForState(activeFlow, idx));
              }}
            />
            <RulesPanel
              flow={activeFlow}
              nextFlow={nextFlow}
              onSelectFlow={(flowId) => selectFlowById(flowId, 0)}
            />
          </div>

          <p className="flow-page-note">{activeFlow.note}</p>
        </>
      )}
    </>
  );
}
