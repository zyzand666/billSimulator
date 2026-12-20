import { lazy, memo } from "react";

function lazyPage(importer, exportName) {
  return () => importer().then((mod) => ({ default: memo(mod[exportName]) }));
}

const PAGE_LOADERS = {
  "day-end": lazyPage(() => import("./DayEndPage"), "DayEndPage"),
  reconciliation: lazyPage(() => import("./ReconciliationPage"), "ReconciliationPage"),
  subjects: lazyPage(() => import("./SubjectsPage"), "SubjectsPage"),
  cancellations: lazyPage(() => import("./CancellationsPage"), "CancellationsPage"),
  "trade-info": lazyPage(() => import("./TradeInfoPage"), "TradeInfoPage"),
  downlinks: lazyPage(() => import("./DownlinksPage"), "DownlinksPage"),
  "command-center": lazyPage(() => import("./CommandCenterPage"), "CommandCenterPage"),
  exceptions: lazyPage(() => import("./ExceptionsPage"), "ExceptionsPage"),
  messages: lazyPage(() => import("./MessagesPage"), "MessagesPage"),
  bills: lazyPage(() => import("./BillsPage"), "BillsPage"),
  "business-flows": lazyPage(() => import("./BusinessFlowsPage"), "BusinessFlowsPage"),
  "business-initiation": lazyPage(
    () => import("./BusinessInitiationPage"),
    "BusinessInitiationPage",
  ),
  "parameter-config": lazyPage(
    () => import("./ParameterConfigPage"),
    "ParameterConfigPage",
  ),
  security: lazyPage(() => import("./SecurityPage"), "SecurityPage"),
  "public-control": lazyPage(() => import("./PublicControlPage"), "PublicControlPage"),
  "response-policies": lazyPage(
    () => import("./ResponsePoliciesPage"),
    "ResponsePoliciesPage",
  ),
  "trade-transfer": lazyPage(() => import("./TradeTransferPage"), "TradeTransferPage"),
  rediscount: lazyPage(() => import("./RediscountPage"), "RediscountPage"),
  "scenario-factory": lazyPage(
    () => import("./ScenarioFactoryPage"),
    "ScenarioFactoryPage",
  ),
  "load-test": lazyPage(() => import("./LoadTestPage"), "LoadTestPage"),
  "chaos-studio": lazyPage(() => import("./ChaosStudioPage"), "ChaosStudioPage"),
  "ai-hub": lazyPage(() => import("./AiHubPage"), "AiHubPage"),
};

const prefetchedPages = new Set();

/**
 * 侧栏导航悬停/聚焦时预取目标页面 chunk，实现首屏按需减负且点击切页近乎零延迟。
 */
export function prefetchPage(pageId) {
  if (!pageId || prefetchedPages.has(pageId)) return;
  const loader = PAGE_LOADERS[pageId];
  if (!loader) return;
  prefetchedPages.add(pageId);
  loader().catch(() => {
    prefetchedPages.delete(pageId);
  });
}

export const DayEndPage = lazy(PAGE_LOADERS["day-end"]);
export const ReconciliationPage = lazy(PAGE_LOADERS.reconciliation);
export const SubjectsPage = lazy(PAGE_LOADERS.subjects);
export const CancellationsPage = lazy(PAGE_LOADERS.cancellations);
export const TradeInfoPage = lazy(PAGE_LOADERS["trade-info"]);
export const DownlinksPage = lazy(PAGE_LOADERS.downlinks);
export const CommandCenterPage = lazy(PAGE_LOADERS["command-center"]);
export const ExceptionsPage = lazy(PAGE_LOADERS.exceptions);
export const MessagesPage = lazy(PAGE_LOADERS.messages);
export const BillsPage = lazy(PAGE_LOADERS.bills);
export const BusinessFlowsPage = lazy(PAGE_LOADERS["business-flows"]);
export const BusinessInitiationPage = lazy(PAGE_LOADERS["business-initiation"]);
export const ParameterConfigPage = lazy(PAGE_LOADERS["parameter-config"]);
export const SecurityPage = lazy(PAGE_LOADERS.security);
export const PublicControlPage = lazy(PAGE_LOADERS["public-control"]);
export const ResponsePoliciesPage = lazy(PAGE_LOADERS["response-policies"]);
export const TradeTransferPage = lazy(PAGE_LOADERS["trade-transfer"]);
export const RediscountPage = lazy(PAGE_LOADERS.rediscount);
export const ScenarioFactoryPage = lazy(PAGE_LOADERS["scenario-factory"]);
export const LoadTestPage = lazy(PAGE_LOADERS["load-test"]);
export const ChaosStudioPage = lazy(PAGE_LOADERS["chaos-studio"]);
export const AiHubPage = lazy(PAGE_LOADERS["ai-hub"]);
