import { memo, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  ACHIEVEMENT_BADGES,
  ACHIEVEMENT_CATEGORIES,
  resolveAchievementRank,
} from "../constants/achievements";
import { AchievementIcon } from "./AchievementIcon";
import {
  fetchAchievementLeaderboard,
  readAchievementContexts,
  readAchievementProgress,
  readAchievements,
  resetAchievements,
  syncAchievementsWithServer,
  syncMessageAchievement,
} from "../utils/achievements";
import { APP_EVENTS, onAppEvent } from "../utils/eventBus";

function formatUnlockedAt(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "已解锁";
  return date.toLocaleString("zh-CN", {
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  });
}

function resolveBadgePresentation(badge, { unlockedAt, messageTotal, progressSteps }) {
  const hiddenLocked = Boolean(badge.hidden) && !unlockedAt;
  const progress = badge.progress;

  if (hiddenLocked) {
    return {
      displayName: badge.name,
      displayIconKey: "mystery",
      displayAccent: badge.accent,
      displayDescription: "？？？？？",
      stateLabel: "✦ 隐藏封印",
      tierClass: "",
      progressInfo: null,
    };
  }

  // 1. 计数型双阶徽章（如报文高手 1,000 -> 报文大师 10,000）
  if (progress?.mode === "count") {
    const totalKnown =
      messageTotal !== null &&
      Number.isFinite(Number(messageTotal)) &&
      Number(messageTotal) >= 0;
    const total = totalKnown ? Number(messageTotal) : 0;
    const isMaster = total >= progress.masterTarget;
    const target = unlockedAt ? progress.masterTarget : progress.target;
    const percent =
      totalKnown && target > 0 ? Math.min(100, Math.round((total / target) * 100)) : 0;
    const label = !totalKnown
      ? "正在统计报文总量…"
      : isMaster
        ? `已达成 · ${total.toLocaleString("zh-CN")} 条`
        : unlockedAt
          ? `当前 ${total.toLocaleString("zh-CN")} / ${progress.masterTarget.toLocaleString("zh-CN")} 条`
          : `当前 ${total.toLocaleString("zh-CN")} / ${progress.target.toLocaleString("zh-CN")} 条`;
    return {
      displayName: isMaster ? badge.masterName : badge.name,
      displayIconKey: isMaster ? badge.masterIconKey : badge.iconKey,
      displayAccent: isMaster ? badge.masterAccent : badge.accent,
      displayDescription: isMaster ? badge.masterDescription : badge.description,
      stateLabel: isMaster ? "✦ 大师进阶" : unlockedAt ? "已解锁" : "未解锁",
      tierClass: isMaster ? "is-tier-master" : "",
      progressInfo: {
        percent,
        label,
        stepChips: null,
      },
    };
  }

  // 2. 步骤集合型徽章（支持单阶 3/3、5/5、2/2 与多阶 5/10/16）
  if (progress?.mode === "steps") {
    const steps = Array.isArray(progressSteps) ? progressSteps : [];
    const count = steps.length;
    const tiers = progress.tiers ?? null;
    let displayName = badge.name;
    let displayAccent = badge.accent;
    let displayDescription = badge.description;
    let stateLabel = unlockedAt ? "已解锁" : "进行中";
    let tierClass = "";
    let nextTarget = progress.target;

    if (tiers && tiers.length > 0) {
      let currentTier = null;
      let upcomingTier = tiers[0];
      for (const tier of tiers) {
        if (count >= tier.min) {
          currentTier = tier;
        } else {
          upcomingTier = tier;
          break;
        }
      }
      if (currentTier) {
        displayName = currentTier.name;
        displayAccent = currentTier.accent;
        displayDescription = currentTier.description;
        if (currentTier.tier >= 3) {
          stateLabel = "✦ 大师进阶";
          tierClass = "is-tier-master";
          nextTarget = progress.maxTarget;
        } else if (currentTier.tier === 2) {
          stateLabel = "✦ 高阶进阶";
          tierClass = "is-tier-silver";
          nextTarget = upcomingTier.min;
        } else {
          stateLabel = "已解锁";
          nextTarget = upcomingTier.min;
        }
      } else {
        stateLabel = count > 0 ? "进行中" : "未解锁";
        nextTarget = tiers[0].min;
      }
    } else {
      const isRadiantGold = Boolean(badge.radiantGold) && Boolean(unlockedAt);
      stateLabel = isRadiantGold
        ? "✦ 荣耀达成"
        : unlockedAt
          ? "已解锁"
          : count > 0
            ? "进行中"
            : "未解锁";
      tierClass = isRadiantGold ? "is-tier-master" : "";
      nextTarget = progress.target;
    }

    const percent =
      nextTarget > 0 ? Math.min(100, Math.round((count / nextTarget) * 100)) : 0;
    const unit = progress.unit ?? "项";
    const label =
      count >= (progress.maxTarget ?? progress.target)
        ? `已全部达成 · ${count}/${progress.maxTarget ?? progress.target} ${unit}`
        : `已完成 ${count} / ${nextTarget} ${unit}`;

    const stepChips = progress.stepLabels
      ? Object.entries(progress.stepLabels).map(([key, text]) => ({
          key,
          text,
          done: steps.includes(key),
        }))
      : null;

    return {
      displayName,
      displayIconKey: badge.iconKey,
      displayAccent,
      displayDescription,
      stateLabel,
      tierClass,
      progressInfo: {
        percent,
        label,
        stepChips,
      },
    };
  }

  const isSecretUnlocked = Boolean(badge.hidden) && Boolean(unlockedAt);
  const isRadiantGold =
    !isSecretUnlocked && Boolean(badge.radiantGold) && Boolean(unlockedAt);
  return {
    displayName: badge.name,
    displayIconKey: badge.iconKey,
    displayAccent: isRadiantGold ? "#d97706" : badge.accent,
    displayDescription: badge.description,
    stateLabel: isSecretUnlocked
      ? "✦ 隐藏彩蛋"
      : isRadiantGold
        ? "✦ 荣耀达成"
        : unlockedAt
          ? "已解锁"
          : "未解锁",
    tierClass: isSecretUnlocked
      ? "is-secret-unlocked"
      : isRadiantGold
        ? "is-tier-master"
        : "",
    progressInfo: null,
  };
}

function LeaderboardRow({ item, totalCount }) {
  const rank = Number(item?.rank ?? 0);
  const count = Number(item?.unlockedCount ?? 0);
  const workstationName = String(item?.workstationName ?? "").trim();
  const fullLabel = workstationName
    ? `${workstationName}（${item.clientIp}）`
    : item.clientIp;
  const pct =
    totalCount > 0 ? Math.max(6, Math.min(100, Math.round((count / totalCount) * 100))) : 0;
  const rankTone =
    rank === 1
      ? "is-rank-1"
      : rank === 2
        ? "is-rank-2"
        : rank === 3
          ? "is-rank-3"
          : "";
  return (
    <li className={`achievement-lb-row ${item.self ? "is-self" : ""}`}>
      <span className={`achievement-lb-rank ${rankTone}`}>{rank}</span>
      <div className="achievement-lb-main">
        <div className="achievement-lb-ip-row">
          {workstationName ? (
            <span className="achievement-lb-name" title={fullLabel}>
              {workstationName}
            </span>
          ) : (
            <span className="achievement-lb-ip mono" title={item.clientIp}>
              {item.clientIp}
            </span>
          )}
          {item.self && <span className="achievement-lb-self-tag">我</span>}
        </div>
        {workstationName && (
          <span className="achievement-lb-sub-ip mono" title={fullLabel}>
            {item.clientIp}
          </span>
        )}
        <span className="achievement-lb-bar" aria-hidden="true">
          <i
            className={rank === 1 ? "is-gold" : item.self ? "is-self" : ""}
            style={{ width: `${pct}%` }}
          />
        </span>
      </div>
      <div className="achievement-lb-count">
        <strong>{count}</strong>
        <span>/{totalCount}</span>
      </div>
    </li>
  );
}

function VaultParticlesCanvas() {
  const canvasRef = useRef(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return undefined;
    if (window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches) {
      return undefined;
    }
    const ctx = canvas.getContext("2d");
    if (!ctx) return undefined;

    let rafId = 0;
    let width = 0;
    let height = 0;
    let particles = [];

    const initParticles = () => {
      const rect = canvas.getBoundingClientRect();
      width = Math.max(1, Math.floor(rect.width));
      height = Math.max(1, Math.floor(rect.height));
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.floor(width * dpr);
      canvas.height = Math.floor(height * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

      const count = Math.min(36, Math.max(18, Math.floor((width * height) / 26000)));
      particles = Array.from({ length: count }, () => ({
        x: Math.random() * width,
        y: Math.random() * height,
        vx: (Math.random() - 0.5) * 0.32,
        vy: (Math.random() - 0.5) * 0.32,
        r: Math.random() * 1.5 + 0.7,
        gold: Math.random() > 0.72,
      }));
    };

    initParticles();
    const observer =
      typeof ResizeObserver !== "undefined"
        ? new ResizeObserver(() => initParticles())
        : null;
    observer?.observe(canvas);

    const draw = () => {
      ctx.clearRect(0, 0, width, height);
      for (let i = 0; i < particles.length; i += 1) {
        const p = particles[i];
        p.x = (p.x + p.vx + width) % width;
        p.y = (p.y + p.vy + height) % height;

        ctx.beginPath();
        ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
        ctx.fillStyle = p.gold
          ? "rgba(245, 196, 81, 0.52)"
          : "rgba(56, 189, 248, 0.44)";
        ctx.fill();

        for (let j = i + 1; j < particles.length; j += 1) {
          const q = particles[j];
          const dx = p.x - q.x;
          const dy = p.y - q.y;
          const dist = Math.hypot(dx, dy);
          if (dist < 118) {
            ctx.beginPath();
            ctx.moveTo(p.x, p.y);
            ctx.lineTo(q.x, q.y);
            ctx.strokeStyle = `rgba(56, 189, 248, ${(1 - dist / 118) * 0.13})`;
            ctx.lineWidth = 0.8;
            ctx.stroke();
          }
        }
      }
      rafId = window.requestAnimationFrame(draw);
    };

    rafId = window.requestAnimationFrame(draw);
    return () => {
      window.cancelAnimationFrame(rafId);
      observer?.disconnect();
    };
  }, []);

  return <canvas ref={canvasRef} className="achievement-vault-particles" aria-hidden="true" />;
}

function handleVaultCardMove(event) {
  if (window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches) return;
  const card = event.currentTarget;
  const rect = card.getBoundingClientRect();
  if (!rect.width || !rect.height) return;
  const px = (event.clientX - rect.left) / rect.width;
  const py = (event.clientY - rect.top) / rect.height;
  const rotY = (px - 0.5) * 11;
  const rotX = (0.5 - py) * 9;
  card.style.transform = `perspective(900px) rotateX(${rotX.toFixed(2)}deg) rotateY(${rotY.toFixed(2)}deg) translateY(-3px)`;
  card.style.setProperty("--mx", `${(px * 100).toFixed(1)}%`);
  card.style.setProperty("--my", `${(py * 100).toFixed(1)}%`);
  card.style.setProperty("--angle", `${Math.round(px * 180 + py * 90)}deg`);
}

function handleVaultCardLeave(event) {
  const card = event.currentTarget;
  card.style.transform = "";
}

/**
 * 成就徽章墙弹层（深海金库全息风格）。
 */
function AchievementWall({
  achievements,
  contexts,
  progress,
  messageTotal,
  workstationIp,
  syncState,
  leaderboard,
  leaderboardLoading,
  resetFeedback,
  onClose,
  onReset,
}) {
  const closeRef = useRef(null);
  const [confirmReset, setConfirmReset] = useState(false);
  const [confirmCountdown, setConfirmCountdown] = useState(0);
  const [statusFilter, setStatusFilter] = useState("all");
  const [categoryFilter, setCategoryFilter] = useState("all");
  const [expandedId, setExpandedId] = useState(null);

  useEffect(() => {
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onClose();
      }
    };
    document.addEventListener("keydown", handleKeyDown);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    closeRef.current?.focus();
    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = previousOverflow;
    };
  }, [onClose]);

  // 重置确认 5 秒自动复原，防止误触
  useEffect(() => {
    if (!confirmReset) {
      setConfirmCountdown(0);
      return undefined;
    }
    setConfirmCountdown(5);
    const interval = window.setInterval(() => {
      setConfirmCountdown((prev) => {
        if (prev <= 1) {
          setConfirmReset(false);
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => window.clearInterval(interval);
  }, [confirmReset]);

  const unlockedCount = Object.keys(achievements).length;
  const totalCount = ACHIEVEMENT_BADGES.length;
  const lockedCount = totalCount - unlockedCount;
  const percent = Math.round((unlockedCount / totalCount) * 100);
  const rank = resolveAchievementRank(unlockedCount);

  const categoryCounts = useMemo(() => {
    const counts = { all: totalCount };
    for (const badge of ACHIEVEMENT_BADGES) {
      counts[badge.category] = (counts[badge.category] ?? 0) + 1;
    }
    return counts;
  }, [totalCount]);

  const visibleBadges = useMemo(() => {
    return ACHIEVEMENT_BADGES.map((badge, index) => ({ badge, index })).filter(
      ({ badge }) => {
        const isUnlocked = Boolean(achievements[badge.id]);
        if (statusFilter === "unlocked" && !isUnlocked) return false;
        if (statusFilter === "locked" && isUnlocked) return false;
        if (categoryFilter !== "all" && badge.category !== categoryFilter) {
          return false;
        }
        return true;
      },
    );
  }, [achievements, statusFilter, categoryFilter]);

  return createPortal(
    <div
      className="achievement-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section
        className="achievement-wall"
        role="dialog"
        aria-modal="true"
        aria-labelledby="achievement-wall-title"
      >
        <div className="achievement-vault-grid" aria-hidden="true" />
        <VaultParticlesCanvas />

        <header className="achievement-wall-head">
          <div className="achievement-wall-title">
            <span className="achievement-wall-emblem" aria-hidden="true">
              <AchievementIcon iconKey="trophy" size={26} />
            </span>
            <div>
              <div className="achievement-wall-title-row">
                <h2 id="achievement-wall-title">成就徽章墙</h2>
                <span className={`achievement-rank-pill is-${rank.tone}`}>
                  ★ {rank.title}
                </span>
              </div>
              <p>把日常联调走成一条全链路收集路线，徽章与多步进度均按工位 IP 保存。</p>
            </div>
          </div>
          <div className="achievement-wall-head-actions">
            <div className="achievement-head-kpi">
              <span>当前收集率</span>
              <strong className="mono">
                {unlockedCount}
                <small>
                  /{totalCount}（{percent}%）
                </small>
              </strong>
            </div>
            <button
              ref={closeRef}
              type="button"
              className="ghost achievement-wall-close"
              onClick={onClose}
            >
              关闭
            </button>
          </div>
        </header>

        <div className="achievement-wall-scroll">
          <div className="achievement-wall-body">
            <div className="achievement-wall-main">
              <div className="achievement-summary">
                <div className="achievement-summary-count">
                  <strong className="mono">{unlockedCount}</strong>
                  <span>/ {totalCount} 已点亮（{percent}%）</span>
                </div>
                <div className="achievement-summary-meter" aria-hidden="true">
                  <i style={{ width: `${percent}%` }} />
                </div>
                <span className="achievement-summary-note">{rank.hint}</span>
              </div>

              {/* 状态筛选 + 业务分组筛选 */}
              <div className="achievement-filters" role="region" aria-label="徽章筛选">
                <div className="achievement-status-tabs" role="tablist" aria-label="按解锁状态筛选">
                  {[
                    { id: "all", label: "全部", count: totalCount },
                    { id: "unlocked", label: "已解锁", count: unlockedCount },
                    { id: "locked", label: "未解锁", count: lockedCount },
                  ].map((tab) => (
                    <button
                      key={tab.id}
                      type="button"
                      role="tab"
                      aria-selected={statusFilter === tab.id}
                      className={statusFilter === tab.id ? "is-active" : ""}
                      onClick={() => setStatusFilter(tab.id)}
                    >
                      {tab.label} ({tab.count})
                    </button>
                  ))}
                </div>
                <div className="achievement-category-pills" role="group" aria-label="按业务域筛选">
                  {ACHIEVEMENT_CATEGORIES.map((category) => (
                    <button
                      key={category.id}
                      type="button"
                      className={categoryFilter === category.id ? "is-active" : ""}
                      onClick={() => setCategoryFilter(category.id)}
                    >
                      {category.label}
                      <span>{categoryCounts[category.id] ?? 0}</span>
                    </button>
                  ))}
                </div>
              </div>

              {visibleBadges.length === 0 ? (
                <div className="achievement-empty">
                  <span>当前筛选条件下暂无徽章</span>
                  <button
                    type="button"
                    className="link-button"
                    onClick={() => {
                      setStatusFilter("all");
                      setCategoryFilter("all");
                    }}
                  >
                    查看全部徽章
                  </button>
                </div>
              ) : (
                <div className="achievement-grid">
                  {visibleBadges.map(({ badge, index }) => {
                    const unlockedAt = achievements[badge.id];
                    const unlockContext = contexts[badge.id] ?? "";
                    const hiddenLocked = Boolean(badge.hidden) && !unlockedAt;
                    const isExpanded = expandedId === badge.id;
                    const {
                      displayName,
                      displayIconKey,
                      displayAccent,
                      displayDescription,
                      stateLabel,
                      tierClass,
                      progressInfo,
                    } = resolveBadgePresentation(badge, {
                      unlockedAt,
                      messageTotal,
                      progressSteps: progress[badge.id],
                    });

                    const isMasterCard = tierClass === "is-tier-master";
                    const isSilverCard = tierClass === "is-tier-silver";
                    const isSecretUnlocked = tierClass === "is-secret-unlocked";
                    const hasRareBeam =
                      isMasterCard ||
                      isSilverCard ||
                      isSecretUnlocked ||
                      hiddenLocked;
                    const hasRareAura =
                      isMasterCard || isSilverCard || isSecretUnlocked;

                    return (
                      <article
                        key={badge.id}
                        className={`achievement-badge ${
                          unlockedAt ? "is-unlocked" : "is-locked"
                        } ${tierClass} ${hiddenLocked ? "is-hidden" : ""} ${
                          unlockContext && unlockedAt ? "has-context" : ""
                        } ${isExpanded ? "is-expanded" : ""}`}
                        style={{ "--achievement-accent": displayAccent }}
                        onMouseMove={unlockedAt ? handleVaultCardMove : undefined}
                        onMouseLeave={unlockedAt ? handleVaultCardLeave : undefined}
                        onClick={() => {
                          if (unlockedAt && unlockContext) {
                            setExpandedId((prev) =>
                              prev === badge.id ? null : badge.id,
                            );
                          }
                        }}
                        title={
                          unlockedAt && unlockContext
                            ? `解锁明细：${unlockContext}`
                            : undefined
                        }
                      >
                        {hasRareBeam && (
                          <div
                            className="achievement-badge-beam"
                            aria-hidden="true"
                          />
                        )}
                        <div className="achievement-badge-inner">
                          {hasRareAura && (
                            <>
                              <div
                                className="achievement-badge-sheen"
                                aria-hidden="true"
                              />
                              <span
                                className="achievement-badge-mote is-mote-1"
                                aria-hidden="true"
                              />
                              <span
                                className="achievement-badge-mote is-mote-2"
                                aria-hidden="true"
                              />
                              <span
                                className="achievement-badge-mote is-mote-3"
                                aria-hidden="true"
                              />
                              <span
                                className="achievement-badge-mote is-mote-4"
                                aria-hidden="true"
                              />
                            </>
                          )}
                          {hiddenLocked && (
                            <div
                              className="achievement-secret-scanline"
                              aria-hidden="true"
                            />
                          )}
                          {unlockedAt && (
                            <div className="achievement-badge-holo" aria-hidden="true" />
                          )}
                          <span className="achievement-badge-icon" aria-hidden="true">
                            <AchievementIcon iconKey={displayIconKey} size={22} />
                          </span>
                          <div className="achievement-badge-copy">
                            <div className="achievement-badge-name">
                              <h3>{displayName}</h3>
                              <span className="achievement-badge-state">
                                {stateLabel}
                              </span>
                            </div>
                            <p>{displayDescription}</p>
                            {progressInfo ? (
                              <div className="achievement-badge-progress">
                                <span
                                  className="achievement-badge-progress-track"
                                  aria-hidden="true"
                                >
                                  <i style={{ width: `${progressInfo.percent}%` }} />
                                </span>
                                <small>{progressInfo.label}</small>
                                {progressInfo.stepChips && (
                                  <div className="achievement-step-chips">
                                    {progressInfo.stepChips.map((chip) => (
                                      <span
                                        key={chip.key}
                                        className={`achievement-step-chip ${
                                          chip.done ? "is-done" : ""
                                        }`}
                                      >
                                        {chip.done ? "✓ " : ""}
                                        {chip.text}
                                      </span>
                                    ))}
                                  </div>
                                )}
                              </div>
                            ) : (
                              <small>
                                {hiddenLocked
                                  ? "解锁条件：？？？？？"
                                  : unlockedAt
                                    ? `${formatUnlockedAt(unlockedAt)} 解锁`
                                    : `解锁条件：${badge.hint}`}
                              </small>
                            )}
                            {unlockedAt && progressInfo && (
                              <small className="achievement-badge-time">
                                {formatUnlockedAt(unlockedAt)} 首次解锁
                              </small>
                            )}
                            {unlockedAt && unlockContext && (
                              <small
                                className={`achievement-badge-context ${
                                  isExpanded ? "is-expanded" : ""
                                }`}
                              >
                                {unlockContext}
                              </small>
                            )}
                          </div>
                          <span className="achievement-badge-index mono" aria-hidden="true">
                            #{String(index + 1).padStart(2, "0")}
                          </span>
                        </div>
                      </article>
                    );
                  })}
                </div>
              )}
            </div>

            <aside className="achievement-leaderboard" aria-label="工位成就排行榜">
              <div className="achievement-lb-head">
                <div className="achievement-lb-title">
                  <span className="achievement-lb-crown" aria-hidden="true">
                    <AchievementIcon iconKey="crown" size={16} />
                  </span>
                  <div>
                    <h3>工位荣誉榜</h3>
                    <p>前五名 · 按点亮卡片数</p>
                  </div>
                </div>
                <span className="achievement-lb-tag">前五</span>
              </div>

              {leaderboardLoading && !leaderboard ? (
                <p className="achievement-lb-empty">正在加载排行榜…</p>
              ) : !leaderboard || leaderboard.top.length === 0 ? (
                <p className="achievement-lb-empty">暂无工位点亮徽章</p>
              ) : (
                <>
                  <ol className="achievement-lb-list">
                    {leaderboard.top.map((item) => (
                      <LeaderboardRow
                        key={`${item.rank}-${item.clientIp}`}
                        item={item}
                        totalCount={totalCount}
                      />
                    ))}
                  </ol>
                  {!leaderboard.inTop && leaderboard.myRank && (
                    <div className="achievement-lb-outside">
                      <span className="achievement-lb-outside-label">
                        我的当前排名
                      </span>
                      <ul className="achievement-lb-list">
                        <LeaderboardRow
                          item={leaderboard.myRank}
                          totalCount={totalCount}
                        />
                      </ul>
                    </div>
                  )}
                </>
              )}

              <div className="achievement-lb-meta">
                <div>
                  <span>上榜工位</span>
                  <strong>{leaderboard?.totalRanked ?? 0} 个</strong>
                </div>
                <div>
                  <span>同数排序</span>
                  <strong>更早达成靠前</strong>
                </div>
              </div>
            </aside>
          </div>
        </div>

        <footer className="achievement-wall-foot">
          <span>
            {resetFeedback
              ? resetFeedback
              : syncState === "synced" && workstationIp
                ? `已保存到工位 ${workstationIp}（含未解锁进度与上下文），清缓存或换浏览器可恢复。`
                : syncState === "offline"
                  ? "工位同步暂不可用，当前仅保留本机缓存。"
                  : "正在同步工位成就…"}
          </span>
          <button
            type="button"
            className={`link-button achievement-reset ${
              confirmReset ? "is-confirming" : ""
            }`}
            onClick={() => {
              if (confirmReset) {
                onReset();
                setConfirmReset(false);
              } else {
                setConfirmReset(true);
              }
            }}
          >
            {confirmReset
              ? `再次点击确认清空 (${confirmCountdown}s)`
              : "重置收集进度"}
          </button>
        </footer>
      </section>
    </div>,
    document.body,
  );
}

/**
 * 左侧栏成就入口、徽章墙和全局解锁/进阶提示。
 */
export const AchievementDock = memo(function AchievementDock({ autoRefresh = true }) {
  const [achievements, setAchievements] = useState(() => readAchievements());
  const [contexts, setContexts] = useState(() => readAchievementContexts());
  const [progress, setProgress] = useState(() => readAchievementProgress());
  const [messageTotal, setMessageTotal] = useState(null);
  const [workstationIp, setWorkstationIp] = useState("");
  const [syncState, setSyncState] = useState("loading");
  const [leaderboard, setLeaderboard] = useState(null);
  const [leaderboardLoading, setLeaderboardLoading] = useState(false);
  const [resetFeedback, setResetFeedback] = useState("");
  const [wallOpen, setWallOpen] = useState(false);
  const [toasts, setToasts] = useState([]);
  const toastTimers = useRef(new Map());

  const loadLeaderboard = useCallback(async () => {
    setLeaderboardLoading(true);
    try {
      const board = await fetchAchievementLeaderboard();
      if (board) setLeaderboard(board);
    } finally {
      setLeaderboardLoading(false);
    }
  }, []);

  const applyServerSync = useCallback(async () => {
    const result = await syncAchievementsWithServer();
    if (!result) {
      setSyncState("offline");
      return null;
    }
    setWorkstationIp(result.clientIp ?? "");
    setSyncState("synced");
    setAchievements(result.achievements ?? readAchievements());
    setContexts(result.contexts ?? readAchievementContexts());
    setProgress(result.progress ?? readAchievementProgress());
    return result;
  }, []);

  useEffect(() => {
    let cancelled = false;
    syncAchievementsWithServer().then((result) => {
      if (cancelled) return;
      if (!result) {
        setSyncState("offline");
        return;
      }
      setWorkstationIp(result.clientIp ?? "");
      setSyncState("synced");
      setAchievements(result.achievements ?? readAchievements());
      setContexts(result.contexts ?? readAchievementContexts());
      setProgress(result.progress ?? readAchievementProgress());
    });
    return () => {
      cancelled = true;
    };
  }, []);

  // 按需刷新报文总量（仅在打开徽章墙时主动拉取一次；常规后台总量由 /api/system/sidebar-summary 事件总线同步）
  const refreshMessageTotal = useCallback(async () => {
    try {
      const response = await fetch("/api/system/sidebar-summary");
      if (!response.ok) return;
      const body = await response.json();
      const total = Number(body.messageTotal);
      if (!Number.isFinite(total) || total < 0) return;
      setMessageTotal((prev) => (prev === total ? prev : total));
      syncMessageAchievement(total);
    } catch {
      // 忽略成就墙统计拉取失败
    }
  }, []);

  // 报文总量由全局 /api/system/sidebar-summary 聚合轮询通过事件总线同步，不再单独每 60s 重复请求 /api/messages/page。
  useEffect(() => {
    return onAppEvent(APP_EVENTS.MESSAGE_TOTAL_SYNC, (total) => {
      const numeric = Number(total);
      if (!Number.isFinite(numeric) || numeric < 0) return;
      setMessageTotal((prev) => (prev === numeric ? prev : numeric));
      syncMessageAchievement(numeric);
    });
  }, []);

  useEffect(() => {
    const syncLocal = () => {
      setAchievements(readAchievements());
      setContexts(readAchievementContexts());
      setProgress(readAchievementProgress());
    };
    const handleStorage = (event) => {
      if (
        !event.key ||
        event.key === "bill-sim-achievements-v1" ||
        event.key === "bill-sim-achievement-contexts-v1" ||
        event.key === "bill-sim-achievement-progress-v1"
      ) {
        syncLocal();
      }
    };
    const handleUnlocked = (event) => {
      const badge = event.detail?.badge;
      if (!badge) return;
      const isTierUp = Boolean(event.detail?.isTierUp);
      const displayBadge = event.detail?.presentation
        ? { ...badge, ...event.detail.presentation }
        : badge;
      const key = `${badge.id}-${isTierUp ? "tier" : "unlock"}-${Date.now()}`;
      setToasts((current) => [
        ...current,
        { key, badge: displayBadge, isTierUp },
      ]);
      const timer = window.setTimeout(() => {
        setToasts((current) => current.filter((item) => item.key !== key));
        toastTimers.current.delete(key);
      }, 4500);
      toastTimers.current.set(key, timer);
    };
    window.addEventListener("achievements:changed", syncLocal);
    window.addEventListener("storage", handleStorage);
    window.addEventListener("achievement:unlocked", handleUnlocked);
    return () => {
      window.removeEventListener("achievements:changed", syncLocal);
      window.removeEventListener("storage", handleStorage);
      window.removeEventListener("achievement:unlocked", handleUnlocked);
      for (const timer of toastTimers.current.values()) {
        window.clearTimeout(timer);
      }
      toastTimers.current.clear();
    };
  }, []);

  const dismissToast = (key) => {
    setToasts((current) => current.filter((item) => item.key !== key));
    const timer = toastTimers.current.get(key);
    if (timer) {
      window.clearTimeout(timer);
      toastTimers.current.delete(key);
    }
  };

  const handleReset = useCallback(async () => {
    setResetFeedback("正在清空当前工位成就…");
    const { serverCleared } = await resetAchievements();
    setAchievements({});
    setContexts({});
    setProgress({});
    if (serverCleared) {
      setSyncState("synced");
      setResetFeedback("已清空当前工位的全部徽章与进度。");
      loadLeaderboard();
    } else {
      setSyncState("offline");
      setResetFeedback("服务端暂不可用，仅清空本机缓存；恢复连接后请再次重置。");
    }
  }, [loadLeaderboard]);

  const closeWall = useCallback(() => {
    setWallOpen(false);
    setResetFeedback("");
  }, []);

  const openWall = useCallback(() => {
    setWallOpen(true);
    setResetFeedback("");
    refreshMessageTotal();
    applyServerSync().finally(() => {
      loadLeaderboard();
    });
  }, [applyServerSync, loadLeaderboard, refreshMessageTotal]);

  const unlockedCount = Object.keys(achievements).length;
  const percent = Math.round(
    (unlockedCount / ACHIEVEMENT_BADGES.length) * 100,
  );
  const allUnlocked = unlockedCount >= ACHIEVEMENT_BADGES.length;

  return (
    <>
      <button
        type="button"
        className={`sidebar-achievements${allUnlocked ? " is-complete" : ""}`}
        onClick={openWall}
        aria-haspopup="dialog"
        aria-label={`成就徽章，已解锁 ${unlockedCount}/${ACHIEVEMENT_BADGES.length}`}
        title={`成就徽章：已解锁 ${unlockedCount}/${ACHIEVEMENT_BADGES.length}（${percent}%），点击查看徽章墙`}
      >
        <span className="sidebar-achievements-icon" aria-hidden="true">
          <AchievementIcon iconKey="trophy" size={15} />
        </span>
        <span className="sidebar-achievements-count">
          {unlockedCount}/{ACHIEVEMENT_BADGES.length}
        </span>
        <span className="sidebar-achievements-meter" aria-hidden="true">
          <i style={{ width: `${percent}%` }} />
        </span>
      </button>

      {wallOpen && (
        <AchievementWall
          achievements={achievements}
          contexts={contexts}
          progress={progress}
          messageTotal={messageTotal}
          workstationIp={workstationIp}
          syncState={syncState}
          leaderboard={leaderboard}
          leaderboardLoading={leaderboardLoading}
          resetFeedback={resetFeedback}
          onClose={closeWall}
          onReset={handleReset}
        />
      )}

      {createPortal(
        <div className="achievement-toasts" aria-live="polite">
          {toasts.map(({ key, badge, isTierUp }) => (
            <button
              key={key}
              type="button"
              className={`achievement-toast ${isTierUp ? "is-tier-up" : ""}`}
              style={{ "--toast-accent": badge.accent || "#1e5aa8" }}
              onClick={() => {
                openWall();
                dismissToast(key);
              }}
            >
              <span className="achievement-toast-icon" aria-hidden="true">
                <AchievementIcon
                  iconKey={badge.iconKey || (isTierUp ? "crown" : "trophy")}
                  size={20}
                />
              </span>
              <span className="achievement-toast-copy">
                <small>{isTierUp ? "成就进阶" : "成就解锁"}</small>
                <strong>{badge.name}</strong>
              </span>
              <span className="achievement-toast-spark" aria-hidden="true">
                ✦
              </span>
            </button>
          ))}
        </div>,
        document.body,
      )}
    </>
  );
});
