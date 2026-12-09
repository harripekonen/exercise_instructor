// Core Olympic Weightlifting Recovery, Pairing & Scheduling Engine
// Mirrors the Kotlin domain layer and exposes the TrainingLoadProvider seam for Iteration 2 Google Sheets sync.

export const EQUIPMENT_META = {
  STALL_BARS: { name: "Stall Bars (Puolapuut)", short: "Puolapuut" },
  PULL_UP_BAR: { name: "Pull-Up Bar", short: "Pull-Up Bar" },
  FOAM_ROLLER: { name: "Foam Roller", short: "Foam Roller" },
  MASSAGE_BALL: { name: "Massage Balls", short: "Massage Balls" },
  RESISTANCE_BAND: { name: "Resistance Bands", short: "Bands" },
  WEIGHTS: { name: "Weights (DB/KB/Plate)", short: "Weights" },
  BODYWEIGHT: { name: "Bodyweight / Desk-Side", short: "Bodyweight" }
};

export const BODY_REGION_META = {
  QUADS_HIPS: "Quads & Hips",
  LOWER_BACK: "Lower Back",
  UPPER_BACK_LATS: "Upper Back & Lats",
  SHOULDERS_THORACIC: "Shoulders & Thoracic",
  WRISTS_FOREARMS: "Wrists & Forearms",
  CALVES_FEET: "Calves & Feet"
};

export const CATEGORY_META = {
  SOFT_TISSUE: "Soft Tissue",
  DECOMPRESSION: "Decompression",
  MOBILITY: "Mobility",
  ACTIVATION: "Light Activation"
};

export const PHASE_META = {
  PRE_LIFTING: {
    title: "Pre-Lifting Prep",
    description: "Low-fatigue mobility & posture reset to stay fresh for evening OLY"
  },
  POST_LIFTING_RECOVERY: {
    title: "Post-Lifting Recovery",
    description: "Soft tissue, decompression & gentle blood flow after heavy OLY"
  },
  ACTIVE_BALANCE: {
    title: "Active Desk-Antidote",
    description: "Posture, scapular stability & balanced mobility without leg fatigue"
  },
  WEEKEND_RECOVERY: {
    title: "Weekend Recovery",
    description: "Optional recovery & decompression between lifting sessions"
  }
};

export const DAY_NAMES_FULL = ["", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
export const DAY_NAMES_SHORT = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
export const DAY_NAMES_NARROW = ["", "M", "T", "W", "T", "F", "S", "S"];

export function defaultSettings() {
  return {
    workDays: [1, 2, 3, 4, 5],
    startHour: 8,
    startMinute: 30,
    endHour: 16,
    endMinute: 30,
    intervalMinutes: 75,
    dailyBreakGoal: 4,
    notificationsEnabled: true,
    soundEnabled: true,
    vibrationEnabled: true,
    enabledEquipment: Object.keys(EQUIPMENT_META),
    liftingSchedule: [
      { id: "oly_mon", dayOfWeek: 1, startHour: 18, startMinute: 0, endHour: 20, endMinute: 0, label: "Olympic Weightlifting" },
      { id: "oly_wed", dayOfWeek: 3, startHour: 17, startMinute: 0, endHour: 19, endMinute: 0, label: "Olympic Weightlifting" },
      { id: "oly_sat", dayOfWeek: 6, startHour: 9, startMinute: 0, endHour: 11, endMinute: 0, label: "Olympic Weightlifting" }
    ]
  };
}

export function isoDayOfWeek(date) {
  const d = date.getDay(); // 0=Sun..6=Sat
  return d === 0 ? 7 : d;  // 1=Mon..7=Sun
}

export function toLocalDateIso(date) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function pad2(n) {
  return String(n).padStart(2, "0");
}

export function formatTimeRange(session) {
  return `${pad2(session.startHour)}:${pad2(session.startMinute)}–${pad2(session.endHour)}:${pad2(session.endMinute)}`;
}

/**
 * Iteration 1 TrainingLoadProvider (schedule + soreness check-in).
 * Iteration 2 will plug a Google Sheets Finnish OLY log parser into this exact return shape.
 */
export function resolveDailyTrainingContext(date, settings, soreRegions = []) {
  const todayDow = isoDayOfWeek(date);
  const yesterdayDow = todayDow === 1 ? 7 : todayDow - 1;
  const tomorrowDow = todayDow === 7 ? 1 : todayDow + 1;

  const schedule = settings.liftingSchedule || [];
  const todaySession = schedule.find((s) => s.dayOfWeek === todayDow);
  const yesterdaySession = schedule.find((s) => s.dayOfWeek === yesterdayDow);
  const tomorrowSession = schedule.find((s) => s.dayOfWeek === tomorrowDow);
  const isWorkday = (settings.workDays || []).includes(todayDow);

  const weights = {};
  Object.keys(BODY_REGION_META).forEach((k) => { weights[k] = 0.25; });

  const boost = (regions, val) => {
    regions.forEach((r) => { weights[r] = Math.max(weights[r] || 0, val); });
  };

  let phase, headline, subtitle, cnsFatigueHigh = false;

  if (!isWorkday) {
    phase = "WEEKEND_RECOVERY";
    headline = PHASE_META[phase].title;
    if (todaySession) {
      subtitle = `${DAY_NAMES_FULL[todayDow]} ${todaySession.label} (${formatTimeRange(todaySession)}) — post-session recovery ready`;
      cnsFatigueHigh = true;
    } else if (yesterdaySession) {
      subtitle = `Recovering from ${DAY_NAMES_FULL[yesterdayDow]} ${yesterdaySession.label}`;
      cnsFatigueHigh = true;
    } else {
      subtitle = "Optional mobility & decompression anytime";
    }
    boost(["QUADS_HIPS", "LOWER_BACK", "SHOULDERS_THORACIC"], 0.55);
  } else if (todaySession) {
    phase = "PRE_LIFTING";
    headline = PHASE_META[phase].title;
    subtitle = `${todaySession.label} tonight (${formatTimeRange(todaySession)}) — keeping legs & CNS fresh`;
    boost(["SHOULDERS_THORACIC", "QUADS_HIPS", "WRISTS_FOREARMS", "CALVES_FEET"], 0.50);
  } else if (yesterdaySession) {
    phase = "POST_LIFTING_RECOVERY";
    headline = PHASE_META[phase].title;
    subtitle = `Recovering from ${DAY_NAMES_FULL[yesterdayDow]} ${yesterdaySession.label} (${formatTimeRange(yesterdaySession)})`;
    cnsFatigueHigh = true;
    boost(["QUADS_HIPS", "LOWER_BACK", "UPPER_BACK_LATS", "SHOULDERS_THORACIC"], 0.65);
  } else {
    phase = "ACTIVE_BALANCE";
    headline = PHASE_META[phase].title;
    if (tomorrowSession && tomorrowSession.startHour <= 12) {
      subtitle = `Desk antidote & upper posture — keeping legs fresh for ${DAY_NAMES_FULL[tomorrowDow]} ${formatTimeRange(tomorrowSession)}`;
    } else {
      subtitle = PHASE_META[phase].description;
    }
    boost(["SHOULDERS_THORACIC", "UPPER_BACK_LATS", "QUADS_HIPS"], 0.45);
  }

  const soreSet = new Set(soreRegions);
  soreSet.forEach((r) => { weights[r] = 1.0; });

  return {
    dateIso: toLocalDateIso(date),
    dayOfYear: Math.floor((date - new Date(date.getFullYear(), 0, 0)) / 86400000),
    phase,
    headline,
    subtitle,
    cnsFatigueHigh,
    regionLoadWeights: weights,
    activeSoreRegions: Array.from(soreSet),
    sourceLabel: "Schedule & Check-In"
  };
}

function hashString(str) {
  let h = 0;
  for (let i = 0; i < str.length; i++) {
    h = ((h << 5) - h + str.charCodeAt(i)) | 0;
  }
  return Math.abs(h);
}

function filterEligible(catalog, enabledEquipment, standingOnly) {
  const enabledSet = new Set(enabledEquipment);
  const visible = catalog.filter((item) => !item.isHidden);
  let base = visible.filter((item) => enabledSet.has(item.exercise.equipment));
  if (base.length === 0) base = visible.filter((item) => item.exercise.equipment === "BODYWEIGHT");
  if (base.length === 0) base = visible;

  if (standingOnly) {
    const standing = base.filter((item) => !item.exercise.requiresFloor);
    return standing.length > 0 ? standing : base;
  }
  return base;
}

export function scoreExercise(item, context, completedTodaySet, variationSeed = 0) {
  const ex = item.exercise;
  let score = 10.0;

  score += ex.suitablePhases.includes(context.phase) ? 12.0 : -6.0;

  if (context.phase === "POST_LIFTING_RECOVERY" || context.phase === "WEEKEND_RECOVERY") {
    const map = { SOFT_TISSUE: 10, DECOMPRESSION: 9, MOBILITY: 5, ACTIVATION: -12 };
    score += map[ex.category] ?? 0;
  } else if (context.phase === "PRE_LIFTING") {
    const map = { MOBILITY: 10, DECOMPRESSION: 7, SOFT_TISSUE: 5, ACTIVATION: 2 };
    score += map[ex.category] ?? 0;
  } else {
    const map = { MOBILITY: 8, ACTIVATION: 7, DECOMPRESSION: 6, SOFT_TISSUE: 3 };
    score += map[ex.category] ?? 0;
  }

  const regionWeights = ex.targetRegions.map((r) => context.regionLoadWeights[r] ?? 0.2);
  if (regionWeights.length > 0) {
    const maxW = Math.max(...regionWeights);
    const avgW = regionWeights.reduce((a, b) => a + b, 0) / regionWeights.length;
    score += maxW * 18.0 + avgW * 6.0;
  }

  const soreSet = new Set(context.activeSoreRegions);
  const hitsSore = ex.targetRegions.some((r) => soreSet.has(r));
  if (hitsSore) {
    score += 14.0;
    if (ex.category === "SOFT_TISSUE" || ex.category === "DECOMPRESSION") score += 6.0;
    else if (ex.category === "ACTIVATION") score -= 10.0;
  }

  if (completedTodaySet.has(ex.id)) score -= 24.0;
  if (item.isFavorite) score += 7.0;

  const tie = (hashString(ex.id) * 31 + context.dayOfYear + variationSeed * 17) % 100;
  score += (tie / 100.0) * 2.5;

  return score;
}

function complementarityBonus(first, second, context) {
  let bonus = 0;
  const c1 = first.exercise.category;
  const c2 = second.exercise.category;

  if (c1 === "SOFT_TISSUE" && c2 === "MOBILITY") bonus += 10;
  else if (c1 === "DECOMPRESSION" && c2 === "MOBILITY") bonus += 9;
  else if (c1 === "SOFT_TISSUE" && c2 === "DECOMPRESSION") bonus += 7;
  else if (c1 === "MOBILITY" && c2 === "DECOMPRESSION") bonus += 8;
  else if (c1 === "MOBILITY" && c2 === "ACTIVATION" && !context.cnsFatigueHigh && context.activeSoreRegions.length === 0) bonus += 9;
  else if (c1 !== c2) bonus += 5;
  else bonus -= 3;

  if (first.exercise.equipment !== second.exercise.equipment) bonus += 3;

  const sore = context.activeSoreRegions;
  if (sore.length >= 2) {
    const covered = new Set(first.exercise.targetRegions);
    const uncovered = sore.filter((r) => !covered.has(r));
    if (second.exercise.targetRegions.some((r) => uncovered.includes(r))) bonus += 10;
  } else if (sore.length === 1) {
    if (second.exercise.targetRegions.includes(sore[0])) bonus += 5;
  }

  return bonus;
}

export function generateBreakPair(catalog, context, enabledEquipment, completedTodayIds = [], standingOnly = false, variationSeed = 0) {
  const eligible = filterEligible(catalog, enabledEquipment, standingOnly);
  if (eligible.length === 0) {
    return {
      exercises: [],
      phase: context.phase,
      rationale: "Enable at least one equipment category in Schedule & Settings.",
      totalSeconds: 0
    };
  }

  const completedSet = new Set(completedTodayIds);
  const scored = eligible
    .map((item) => ({ item, score: scoreExercise(item, context, completedSet, variationSeed) }))
    .sort((a, b) => b.score - a.score);

  const prefersReleaseFirst = context.phase === "POST_LIFTING_RECOVERY" || context.activeSoreRegions.length > 0;
  let first = scored[0].item;
  if (prefersReleaseFirst) {
    const topRelease = scored.slice(0, 8).find((s) =>
      s.item.exercise.category === "SOFT_TISSUE" || s.item.exercise.category === "DECOMPRESSION"
    );
    if (topRelease) first = topRelease.item;
  }

  const remaining = scored.filter((s) => s.item.exercise.id !== first.exercise.id);
  let second = null;
  if (remaining.length > 0) {
    second = remaining.reduce((best, curr) => {
      const bestVal = best.score + complementarityBonus(first, best.item, context);
      const currVal = curr.score + complementarityBonus(first, curr.item, context);
      return currVal > bestVal ? curr : best;
    }).item;
  }

  const pair = second ? [first, second] : [first];
  let rationale;
  if (context.activeSoreRegions.length > 0) {
    const areas = context.activeSoreRegions.map((r) => BODY_REGION_META[r]).join(" & ");
    rationale = `Targeting your sore ${areas} with gentle release & mobility.`;
  } else if (context.phase === "PRE_LIFTING") {
    rationale = "Low-fatigue mobility to stay loose and fresh before evening lifting.";
  } else if (context.phase === "POST_LIFTING_RECOVERY") {
    rationale = "Decompression and tissue work to clear soreness after heavy OLY.";
  } else if (context.phase === "ACTIVE_BALANCE") {
    rationale = "Desk posture reset with balanced mobility and light activation.";
  } else {
    rationale = "Easy recovery pair to restore joints between lifting sessions.";
  }

  return {
    exercises: pair,
    phase: context.phase,
    rationale,
    totalSeconds: pair.reduce((sum, x) => sum + x.exercise.durationSeconds, 0)
  };
}

export function findReplacement(currentExercises, slotIndex, catalog, context, enabledEquipment, completedTodayIds = [], standingOnly = false, excludedIds = []) {
  const excluded = new Set([...currentExercises.map((e) => e.exercise.id), ...excludedIds]);
  const eligible = filterEligible(catalog, enabledEquipment, standingOnly).filter((item) => !excluded.has(item.exercise.id));
  if (eligible.length === 0) return null;

  const partner = currentExercises[slotIndex === 0 ? 1 : 0] || null;
  const completedSet = new Set(completedTodayIds);

  const scored = eligible
    .map((candidate) => {
      let score = scoreExercise(candidate, context, completedSet, excludedIds.length + 1);
      if (partner) score += complementarityBonus(partner, candidate, context);
      return { candidate, score };
    })
    .sort((a, b) => b.score - a.score);

  return scored[0]?.candidate ?? null;
}

export function computeNextBreak(now, settings, minimumDate = null, explicitReason = null) {
  if (!settings.workDays || settings.workDays.length === 0) return null;

  const intervalMs = Math.max(15, settings.intervalMinutes || 75) * 60 * 1000;
  let candidate = minimumDate && minimumDate.getTime() > now.getTime()
    ? new Date(minimumDate.getTime())
    : new Date(now.getTime() + intervalMs);
  let reason = explicitReason;

  const aligned = alignToWorkdayWindow(candidate, settings);
  if (toLocalDateIso(aligned) !== toLocalDateIso(now)) {
    reason = null;
  }
  return { triggerAt: aligned, deferredReason: reason };
}

function alignToWorkdayWindow(target, settings) {
  let current = new Date(target.getTime());
  for (let i = 0; i < 14; i++) {
    const dow = isoDayOfWeek(current);
    const startOfDay = new Date(current.getFullYear(), current.getMonth(), current.getDate(), settings.startHour, settings.startMinute, 0, 0);
    const endOfDay = new Date(current.getFullYear(), current.getMonth(), current.getDate(), settings.endHour, settings.endMinute, 0, 0);

    if (settings.workDays.includes(dow) && endOfDay > startOfDay) {
      if (current < startOfDay) {
        const firstBreak = new Date(startOfDay.getTime() + 15 * 60 * 1000);
        return firstBreak < endOfDay ? firstBreak : startOfDay;
      }
      if (current <= endOfDay) {
        return current;
      }
    }
    current = new Date(current.getFullYear(), current.getMonth(), current.getDate() + 1, 0, 0, 0, 0);
  }
  return current;
}

export function parseYouTubeUrl(input) {
  if (!input) return null;
  const trimmed = input.trim();
  if (!trimmed) return null;
  if (/^[a-zA-Z0-9_-]{11}$/.test(trimmed)) {
    return { videoId: trimmed, startSeconds: 0 };
  }

  const patterns = [
    /(?:youtube\.com\/watch\?.*v=)([a-zA-Z0-9_-]{11})/,
    /(?:youtu\.be\/)([a-zA-Z0-9_-]{11})/,
    /(?:youtube\.com\/shorts\/)([a-zA-Z0-9_-]{11})/,
    /(?:youtube\.com\/embed\/)([a-zA-Z0-9_-]{11})/
  ];
  let videoId = null;
  for (const re of patterns) {
    const m = trimmed.match(re);
    if (m && m[1]) {
      videoId = m[1];
      break;
    }
  }
  if (!videoId) return null;

  let startSeconds = 0;
  const tMatch = trimmed.match(/[?&](?:t|start)=([0-9hms]+)/i);
  if (tMatch && tMatch[1]) {
    const raw = tMatch[1].toLowerCase();
    if (/^\d+$/.test(raw)) {
      startSeconds = parseInt(raw, 10);
    } else {
      for (const m of raw.matchAll(/(\d+)([hms])/g)) {
        const val = parseInt(m[1], 10);
        if (m[2] === "h") startSeconds += val * 3600;
        if (m[2] === "m") startSeconds += val * 60;
        if (m[2] === "s") startSeconds += val;
      }
    }
  }
  return { videoId, startSeconds };
}
