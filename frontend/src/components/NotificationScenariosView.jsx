import { useMemo } from "react";
import "../styles/businessFlows.css";
import {
  NOTIFICATION_SCENARIO_MESSAGES,
  NOTIFICATION_TRIGGER_KINDS,
  countNotificationScenarios,
} from "../constants/notificationScenarios";
import { FilterCombobox } from "./FilterCombobox";
import { ReturnPill } from "./ReturnNavigation";

const STATUS_LABELS = {
  triggered: "自动触发",
  capability: "仅统一能力",
};

const TAB_ORDER = ["CIM.019.001", "CIM.018.001"];

const triggerKindLabel = (key) =>
  NOTIFICATION_TRIGGER_KINDS.find((kind) => kind.key === key)?.label ?? key;

const EMPTY_VALUE = "—";

function StatusPill({ status }) {
  return (
    <span className={`notification-status ${status}`}>
      <i aria-hidden="true" />
      {STATUS_LABELS[status] ?? status}
    </span>
  );
}

function Section({ title, badge, children }) {
  return (
    <section className="notification-detail-section">
      <div className="notification-detail-head">
        <h3>{title}</h3>
        {badge && <span>{badge}</span>}
      </div>
      {children}
    </section>
  );
}

function ScenarioDetail({ scenario, onOpenFlow, onOpenPage }) {
  if (!scenario) {
    return (
      <aside className="panel notification-detail">
        <div className="notification-empty-detail">
          选择左侧任一通知场景，查看触发条件、通知对象和字段口径。
        </div>
      </aside>
    );
  }
  const message = NOTIFICATION_SCENARIO_MESSAGES[scenario.messageCode];
  return (
    <aside className="panel notification-detail">
      <div className="notification-detail-hero">
        <span className={`notification-code ${scenario.family.toLowerCase()}`}>
          {scenario.code}
        </span>
        <div>
          <h2>{scenario.officialName}</h2>
          {scenario.simulatorName && (
            <p className="notification-simulator-name">{scenario.simulatorName}</p>
          )}
        </div>
      </div>

      <div className="notification-detail-message">
        <span className="flow-msg-code down">{scenario.messageCode}</span>
        <span>{message?.label ?? "通用通知"}</span>
        <StatusPill status={scenario.status} />
      </div>

      <Section title="触发" badge={triggerKindLabel(scenario.triggerKind)}>
        <p className="notification-trigger-label">{scenario.triggerLabel}</p>
        <p className="notification-trigger-summary">{scenario.triggerSummary}</p>
        {scenario.sourceMessageCode && (
          <p className="notification-source">
            源报文：
            <code>{scenario.sourceMessageCode}</code>
          </p>
        )}
      </Section>

      {scenario.conditions.length > 0 && (
        <Section title="判定条件">
          <ul className="notification-conditions">
            {scenario.conditions.map((item) => (
              <li key={item}>{item}</li>
            ))}
          </ul>
        </Section>
      )}

      <Section title="通知对象" badge="按渠道去重">
        {scenario.targets.length > 0 ? (
          <div className="notification-targets">
            {scenario.targets.map((target) => (
              <span key={target} className="notification-target">
                {target}
              </span>
            ))}
          </div>
        ) : (
          <p className="notification-muted">当前没有业务触发器，暂无固定通知对象。</p>
        )}
        {scenario.targetNote && (
          <p className="notification-target-note">{scenario.targetNote}</p>
        )}
      </Section>

      {scenario.fields.length > 0 && (
        <Section title="字段口径">
          <dl className="notification-fields">
            {scenario.fields.map(([label, value]) => (
              <div key={label}>
                <dt>{label}</dt>
                <dd>{value}</dd>
              </div>
            ))}
          </dl>
        </Section>
      )}

      <Section title="实现与入口" badge={scenario.impl ? "已接入" : "未接入"}>
        {scenario.impl ? (
          <dl className="notification-fields">
            <div>
              <dt>实现位置</dt>
              <dd className="mono">{scenario.impl.service}</dd>
            </div>
            <div>
              <dt>触发入口</dt>
              <dd>{scenario.impl.entry}</dd>
            </div>
          </dl>
        ) : (
          <p className="notification-muted">
            统一通知服务已支持该场景码与审计，业务侧尚未接入触发器。
          </p>
        )}
      </Section>

      {(scenario.flowLinks.length > 0 || scenario.pageLinks.length > 0) && (
        <Section title="继续查看">
          <div className="notification-links">
            {scenario.flowLinks.map((flow) =>
              flow.available === false ? (
                <span
                  key={flow.id}
                  className="notification-chip disabled"
                  title="该业务流程尚未绘制流程图"
                >
                  {flow.id} {flow.label} · 未绘制
                </span>
              ) : (
                <button
                  key={flow.id}
                  type="button"
                  className="notification-chip"
                  onClick={() => onOpenFlow(flow.id)}
                >
                  {flow.id} {flow.label} →
                </button>
              ),
            )}
            {scenario.pageLinks.map((page) => (
              <button
                key={page.hash}
                type="button"
                className="notification-chip page"
                onClick={() => onOpenPage(page.hash)}
              >
                {page.label} →
              </button>
            ))}
          </div>
        </Section>
      )}

      {scenario.notes.length > 0 && (
        <div className="notification-notes">
          {scenario.notes.map((note) => (
            <p key={note}>
              <strong>口径提示</strong>
              {note}
            </p>
          ))}
        </div>
      )}
    </aside>
  );
}

/**
 * CIM.018 / CIM.019 通知场景：按报文分两个页签，各自的场景矩阵与详情。
 *
 * <p>实现要点：两个通用通知报文的场景码含义不同（CIM.019 用 AR、CIM.018 用 NT），
 * 因此先按报文分页签，再在页签内用触发类型、接入状态和关键字筛选；组件只做展示与
 * 筛选，场景数据来自 `notificationScenarios.js` 常量，选中态由父组件维护以便深链复用。
 */
export function NotificationScenariosView({
  scenarios,
  activeCode,
  onSelect,
  messageCode,
  onMessageCodeChange,
  filters,
  onFiltersChange,
  onOpenFlow,
  onOpenPage,
  returnFlow = null,
  onReturnToFlow,
  onDismissReturnFlow,
}) {
  const stats = useMemo(() => countNotificationScenarios(), []);
  const tabs = useMemo(
    () =>
      TAB_ORDER.map((code) => {
        const rows = scenarios.filter((scenario) => scenario.messageCode === code);
        return {
          code,
          family: NOTIFICATION_SCENARIO_MESSAGES[code].family,
          short: NOTIFICATION_SCENARIO_MESSAGES[code].short,
          label: NOTIFICATION_SCENARIO_MESSAGES[code].label,
          total: rows.length,
          triggered: rows.filter((row) => row.status === "triggered").length,
        };
      }),
    [scenarios],
  );
  const activeTab = tabs.find((tab) => tab.code === messageCode) ?? tabs[0];

  const tabScenarios = useMemo(
    () => scenarios.filter((scenario) => scenario.messageCode === activeTab.code),
    [scenarios, activeTab.code],
  );

  const visible = useMemo(() => {
    const keyword = String(filters.keyword ?? "").trim().toUpperCase();
    return tabScenarios.filter((scenario) => {
      if (filters.status !== "ALL" && scenario.status !== filters.status) {
        return false;
      }
      if (
        filters.triggerKind !== "ALL" &&
        scenario.triggerKind !== filters.triggerKind
      ) {
        return false;
      }
      if (!keyword) return true;
      const haystack = [
        scenario.code,
        scenario.officialName,
        scenario.simulatorName ?? "",
        scenario.triggerLabel,
        scenario.triggerSummary,
        ...scenario.targets,
      ]
        .join(" ")
        .toUpperCase();
      return haystack.includes(keyword);
    });
  }, [tabScenarios, filters]);

  const active =
    visible.find((item) => item.code === activeCode) ?? visible[0] ?? null;

  const updateFilter = (name, value) => {
    onFiltersChange({ ...filters, [name]: value });
  };

  const resetFilters = () => {
    onFiltersChange({ status: "ALL", triggerKind: "ALL", keyword: "" });
  };

  return (
    <>
      <section className="panel notification-hero">
        <div className="panel-title">
          <div>
            <h2>CIM.018 / CIM.019 通知场景</h2>
            <p>
              两个通用通知报文分开查看：CIM.019 用 AR 变更原因（票据信息变更），CIM.018
              用 NT 通知类型（业务结果与清退）。切换页签后按场景查看触发点、通知对象和字段口径。
            </p>
          </div>
          {returnFlow && (
            <div className="notification-hero-actions">
              <ReturnPill
                label={`返回「${returnFlow.shortCode} ${returnFlow.label}」`}
                title={`返回流程图「${returnFlow.shortCode} ${returnFlow.label}」`}
                onReturn={() => onReturnToFlow?.(returnFlow.id)}
                onDismiss={onDismissReturnFlow}
              />
            </div>
          )}
        </div>

        <div
          className="notification-tabs"
          role="tablist"
          aria-label="通知报文"
        >
          {tabs.map((tab) => (
            <button
              key={tab.code}
              type="button"
              role="tab"
              aria-selected={activeTab.code === tab.code}
              className={`notification-tab ${tab.family.toLowerCase()} ${
                activeTab.code === tab.code ? "active" : ""
              }`}
              onClick={() => onMessageCodeChange(tab.code)}
            >
              <span className="notification-tab-code">{tab.short}</span>
              <strong>{tab.label}</strong>
              <small>
                已接入 {tab.triggered} / 共 {tab.total} 个场景
              </small>
            </button>
          ))}
          <span className="notification-tabs-note">
            两报文共 {stats.total} 个规范场景，其中仅统一能力 {stats.capability} 个
          </span>
        </div>

        <div className="notification-filters">
          <div className="notification-filter-field">
            <span className="notification-filter-label">触发类型</span>
            <FilterCombobox
              value={filters.triggerKind}
              onChange={(value) => updateFilter("triggerKind", value || "ALL")}
              includeEmpty={false}
              placeholder="全部类型"
              ariaLabel="触发类型"
              options={[
                { value: "ALL", label: "全部类型" },
                ...NOTIFICATION_TRIGGER_KINDS.map((kind) => ({
                  value: kind.key,
                  label: kind.label,
                })),
              ]}
            />
          </div>
          <div className="notification-filter-field">
            <span className="notification-filter-label">接入状态</span>
            <FilterCombobox
              value={filters.status}
              onChange={(value) => updateFilter("status", value || "ALL")}
              includeEmpty={false}
              placeholder="全部状态"
              ariaLabel="接入状态"
              options={[
                { value: "ALL", label: "全部状态" },
                { value: "triggered", label: "自动触发" },
                { value: "capability", label: "仅统一能力" },
              ]}
            />
          </div>
          <label className="grow">
            <span>关键字</span>
            <input
              type="text"
              value={filters.keyword}
              placeholder="场景码 / 名称 / 触发点 / 通知对象，如 AR05、清算、持票人"
              onChange={(event) => updateFilter("keyword", event.target.value)}
            />
          </label>
          <button type="button" className="ghost" onClick={resetFilters}>
            重置筛选
          </button>
        </div>
      </section>

      <div className="notification-workspace">
        <section className="panel notification-table-panel">
          <div className="panel-title">
            <div>
              <h2>
                {activeTab.short} 场景矩阵
                <span className="notification-table-count">
                  {visible.length} / {activeTab.total}
                </span>
              </h2>
              <p>
                当前页签为 {activeTab.short} {activeTab.label}；点击一行查看详情。
              </p>
            </div>
          </div>
          <div className="table-wrap" data-scroll-key="notification-scenarios">
            <table>
              <thead>
                <tr>
                  <th>场景</th>
                  <th>名称</th>
                  <th>触发点</th>
                  <th>通知对象</th>
                  <th>状态</th>
                </tr>
              </thead>
              <tbody>
                {visible.map((scenario) => (
                  <tr
                    key={scenario.code}
                    data-row-key={scenario.code}
                    className={active?.code === scenario.code ? "selected" : ""}
                    onClick={() => onSelect(scenario.code)}
                  >
                    <td className="mono">
                      <span
                        className={`notification-code ${scenario.family.toLowerCase()}`}
                      >
                        {scenario.code}
                      </span>
                    </td>
                    <td>
                      <strong className="notification-name">
                        {scenario.officialName}
                      </strong>
                    </td>
                    <td>
                      <span className="notification-trigger">
                        {scenario.triggerLabel}
                      </span>
                    </td>
                    <td className="notification-target-cell">
                      {scenario.targets.length > 0
                        ? scenario.targets.join("、")
                        : EMPTY_VALUE}
                    </td>
                    <td>
                      <StatusPill status={scenario.status} />
                    </td>
                  </tr>
                ))}
                {visible.length === 0 && (
                  <tr className="notification-empty-row">
                    <td colSpan={5}>
                      当前筛选条件下没有匹配的通知场景，调整筛选或点“重置筛选”。
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </section>

        <ScenarioDetail
          scenario={active}
          onOpenFlow={onOpenFlow}
          onOpenPage={onOpenPage}
        />
      </div>
    </>
  );
}
