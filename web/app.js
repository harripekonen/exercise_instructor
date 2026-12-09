import {
  BODY_REGION_META,
  CATEGORY_META,
  DAY_NAMES_NARROW,
  DAY_NAMES_SHORT,
  EQUIPMENT_META,
  computeNextBreak,
  findReplacement,
  formatTimeRange,
  generateBreakPair,
  isoDayOfWeek,
  pad2,
  parseYouTubeUrl,
  resolveDailyTrainingContext,
  toLocalDateIso
} from "./engine.js";
import {
  deleteLocalClipBlob,
  getLocalClipBlob,
  listStoredClipIds,
  loadState,
  saveLocalClipBlob,
  saveState
} from "./storage.js";
import {
  acquireWakeLock,
  cueBreakReminder,
  cueComplete,
  cueCountdownTick,
  cueStart,
  cueSwitchSides,
  releaseWakeLock
} from "./audio.js";

let defaultCatalog = [];
let state = loadState();
let storedClipIds = new Set();
let activeTab = "today";
let variationSeed = 0;
let librarySearch = "";
let libraryEquipment = null;
let libraryShowHidden = false;

let activeBreak = null;
let breakTimerId = null;
let activeObjectUrls = [];
let toastTimer = null;

const mainEl = document.getElementById("main-content");
const topbarTitle = document.getElementById("topbar-title");
const topbarBadge = document.getElementById("topbar-badge");
const breakOverlay = document.getElementById("break-overlay");
const modalBackdrop = document.getElementById("modal-backdrop");
const modalSheet = document.getElementById("modal-sheet");
const toastEl = document.getElementById("toast");

function esc(str) {
  return String(str ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function showToast(msg) {
  toastEl.textContent = msg;
  toastEl.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toastEl.classList.remove("show"), 2800);
}

function revokeObjectUrls() {
  activeObjectUrls.forEach((u) => URL.revokeObjectURL(u));
  activeObjectUrls = [];
}

function getAllResolvedExercises() {
  const allRaw = [...defaultCatalog, ...(state.customExercises || [])];
  return allRaw.map((ex) => {
    const pref = state.preferences?.[ex.id] || {};
    return {
      exercise: ex,
      isFavorite: !!pref.isFavorite,
      isHidden: !!pref.isHidden,
      effectiveYoutubeId: pref.customYoutubeVideoId ?? ex.youtubeVideoId ?? null,
      effectiveYoutubeStartSeconds: pref.customYoutubeStartSeconds ?? ex.youtubeStartSeconds ?? 0,
      hasLocalClip: storedClipIds.has(ex.id)
    };
  });
}

function getTodaySoreRegions() {
  const todayIso = toLocalDateIso(new Date());
  if (state.sorenessCheckIn?.dateIso === todayIso) {
    return state.sorenessCheckIn.soreRegions || [];
  }
  return [];
}

function getTodayCompletedBreaks() {
  const todayIso = toLocalDateIso(new Date());
  return (state.completedBreaks || []).filter((b) => b.dateIso === todayIso);
}

function getCurrentContextAndUpcoming() {
  const now = new Date();
  const context = resolveDailyTrainingContext(now, state.settings, getTodaySoreRegions());
  const completedTodayIds = getTodayCompletedBreaks().flatMap((b) => b.exerciseIds);
  const catalog = getAllResolvedExercises();
  const upcoming = generateBreakPair(
    catalog,
    context,
    state.settings.enabledEquipment,
    completedTodayIds,
    false,
    variationSeed
  );
  return { context, catalog, upcoming, completedTodayIds };
}

function persistAndSchedule(recomputeNext = false, minimumDate = null, explicitReason = null) {
  if (recomputeNext) {
    if (!state.settings.notificationsEnabled) {
      state.nextScheduledBreakMs = null;
      state.deferredReason = null;
    } else {
      const decision = computeNextBreak(new Date(), state.settings, minimumDate, explicitReason);
      state.nextScheduledBreakMs = decision ? decision.triggerAt.getTime() : null;
      state.deferredReason = decision ? decision.deferredReason : null;
    }
  }
  saveState(state);
}

function formatScheduledTime(ms) {
  if (!ms) return state.settings.notificationsEnabled ? "Scheduled" : "Reminders paused";
  const d = new Date(ms);
  const todayIso = toLocalDateIso(new Date());
  const targetIso = toLocalDateIso(d);
  const hhmm = `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
  if (targetIso === todayIso) {
    const diffMin = Math.max(0, Math.round((ms - Date.now()) / 60000));
    return diffMin <= 1 ? `Due now (${hhmm})` : `Today at ${hhmm} (in ${diffMin}m)`;
  }
  return `${DAY_NAMES_SHORT[isoDayOfWeek(d)]} at ${hhmm}`;
}

function formatTimer(seconds) {
  const s = Math.max(0, seconds);
  return `${Math.floor(s / 60)}:${pad2(s % 60)}`;
}

// --- Web Notifications & Live Workday Scheduler ---

function fireBrowserNotification(plannedBreak, isTest = false) {
  const mins = Math.max(1, Math.round(plannedBreak.totalSeconds / 60));
  const names = plannedBreak.exercises.map((e) => e.exercise.name).join(" + ");
  const title = `${isTest ? "Test Break • " : ""}${plannedBreak.phase.replaceAll("_", " ")} (~${mins}m)`;

  cueBreakReminder(state.settings.soundEnabled, state.settings.vibrationEnabled);

  if ("Notification" in window && Notification.permission === "granted") {
    try {
      const n = new Notification(title, {
        body: `${names}\n${plannedBreak.rationale}`,
        icon: "./icon.svg",
        tag: "exercise-instructor-break"
      });
      n.onclick = () => {
        window.focus();
        startUpcomingBreak();
        n.close();
      };
      return true;
    } catch {
      // Fallback to toast
    }
  }
  showToast(`Time for a micro-break: ${names}`);
  return false;
}

function checkReminderTick() {
  if (!state.settings.notificationsEnabled || !state.nextScheduledBreakMs) return;
  if (activeBreak) return;

  const now = Date.now();
  if (now >= state.nextScheduledBreakMs) {
    const { upcoming } = getCurrentContextAndUpcoming();
    if (upcoming.exercises.length > 0) {
      fireBrowserNotification(upcoming, false);
    }
    persistAndSchedule(true);
    if (activeTab === "today") render();
  } else if (activeTab === "today") {
    const labelEl = document.getElementById("next-break-label");
    if (labelEl) labelEl.textContent = formatScheduledTime(state.nextScheduledBreakMs);
  }
}

// --- Rendering: Tabs ---

function render() {
  document.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === activeTab);
  });

  if (activeTab === "today") {
    topbarTitle.textContent = "Exercise Instructor";
    renderToday();
  } else if (activeTab === "library") {
    topbarTitle.textContent = "Exercise Library";
    renderLibrary();
  } else {
    topbarTitle.textContent = "Schedule & Settings";
    renderSettings();
  }
}

function renderToday() {
  const { context, upcoming } = getCurrentContextAndUpcoming();
  const todayBreaks = getTodayCompletedBreaks();
  const goal = Math.max(1, state.settings.dailyBreakGoal || 4);
  const pct = Math.min(100, Math.round((todayBreaks.length / goal) * 100));
  const isRecovery = context.phase === "POST_LIFTING_RECOVERY" || context.phase === "WEEKEND_RECOVERY";
  topbarBadge.textContent = `${todayBreaks.length}/${goal} done`;

  // Weekly consistency Mon..Sun
  const now = new Date();
  const dow = isoDayOfWeek(now);
  const monday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - (dow - 1));
  const liftingDays = new Set((state.settings.liftingSchedule || []).map((s) => s.dayOfWeek));
  const todayIso = toLocalDateIso(now);

  const weekCols = Array.from({ length: 7 }, (_, idx) => {
    const d = new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + idx);
    const iso = toLocalDateIso(d);
    const count = (state.completedBreaks || []).filter((b) => b.dateIso === iso).length;
    const dayNum = idx + 1;
    const isToday = iso === todayIso;
    const isLifting = liftingDays.has(dayNum);
    const dotClass = count >= goal ? "goal" : count > 0 ? "partial" : "";
    return `
      <div class="day-col">
        <div class="day-dot ${dotClass} ${isToday ? "today" : ""}">${count > 0 ? count : DAY_NAMES_NARROW[dayNum]}</div>
        <span class="day-tag ${isLifting ? "oly" : ""}">${isLifting ? "OLY" : DAY_NAMES_NARROW[dayNum]}</span>
      </div>
    `;
  }).join("");

  const soreChips = Object.entries(BODY_REGION_META).map(([key, label]) => {
    const active = context.activeSoreRegions.includes(key);
    return `<button class="chip ${active ? "sore-selected" : ""}" data-sore="${key}">${esc(label)}</button>`;
  }).join("");

  const previewHtml = upcoming.exercises.map((item, i) => `
    <div class="move-preview">
      <div>
        <div class="move-title">${i + 1}. ${esc(item.exercise.name)}</div>
        <div class="muted small">${esc(EQUIPMENT_META[item.exercise.equipment]?.name || item.exercise.equipment)} • ${esc(CATEGORY_META[item.exercise.category] || item.exercise.category)}</div>
      </div>
      <span class="pill pill-muted">${item.exercise.durationSeconds}s</span>
    </div>
  `).join("");

  const mins = Math.max(1, Math.round(upcoming.totalSeconds / 60));

  mainEl.innerHTML = `
    <section class="card ${isRecovery ? "phase-recovery" : "phase-prep"}">
      <div class="phase-label">🏋️ ${esc(context.headline)}</div>
      <div style="font-size:0.94rem; line-height:1.45;">${esc(context.subtitle)}</div>
    </section>

    <section class="card">
      <div class="card-title-row">
        <h2>Today's Micro-Breaks</h2>
        <strong style="color:var(--primary)">${todayBreaks.length} / ${goal} done</strong>
      </div>
      <div class="progress-track"><div class="progress-fill" style="width:${pct}%"></div></div>
      <div class="week-strip">${weekCols}</div>
    </section>

    <section class="card">
      <h2>Anything sore or tight today?</h2>
      <div class="muted small" style="margin-top:4px;">Tap any sore area to bias today's breaks toward gentle release & decompression.</div>
      <div class="chip-row">${soreChips}</div>
    </section>

    <section class="card">
      <div class="card-title-row">
        <div>
          <h2>Next Paired Micro-Break</h2>
          <div id="next-break-label" class="small" style="color:var(--primary); font-weight:600; margin-top:2px;">
            ⏰ ${esc(formatScheduledTime(state.nextScheduledBreakMs))}
          </div>
        </div>
        <button id="btn-shuffle" class="btn btn-ghost" title="Shuffle pair">↻ Shuffle</button>
      </div>

      ${state.deferredReason ? `<div style="margin-top:8px;"><span class="pill pill-amber">${esc(state.deferredReason)}</span></div>` : ""}

      <div class="muted small" style="margin-top:8px;">${esc(upcoming.rationale)}</div>
      <div style="margin-top:8px;">${previewHtml || `<div class="muted">No matching exercises enabled.</div>`}</div>

      <div class="btn-row">
        <button id="btn-start-break" class="btn btn-primary btn-grow" ${upcoming.exercises.length === 0 ? "disabled" : ""}>
          ▶ Start Break (~${mins}m)
        </button>
        <button id="btn-snooze-15" class="btn btn-secondary">💤 15m</button>
        <button id="btn-meeting-hold" class="btn btn-secondary">📅 Meeting</button>
      </div>
    </section>
  `;

  mainEl.querySelectorAll("[data-sore]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const region = btn.dataset.sore;
      const today = toLocalDateIso(new Date());
      const existing = state.sorenessCheckIn?.dateIso === today ? state.sorenessCheckIn.soreRegions : [];
      const next = existing.includes(region) ? existing.filter((r) => r !== region) : [...existing, region];
      state.sorenessCheckIn = { dateIso: today, soreRegions: next };
      persistAndSchedule(false);
      render();
    });
  });

  document.getElementById("btn-shuffle")?.addEventListener("click", () => {
    variationSeed += 1;
    render();
  });

  document.getElementById("btn-start-break")?.addEventListener("click", startUpcomingBreak);
  document.getElementById("btn-snooze-15")?.addEventListener("click", () => snoozeMinutes(15, "Snoozed 15 min"));
  document.getElementById("btn-meeting-hold")?.addEventListener("click", openMeetingHoldModal);
}

function renderLibrary() {
  const catalog = getAllResolvedExercises();
  const visibleCount = catalog.filter((i) => libraryShowHidden || !i.isHidden).length;
  topbarBadge.textContent = `${visibleCount} moves`;

  const q = librarySearch.trim().toLowerCase();
  const filtered = catalog
    .filter((item) => {
      if (!libraryShowHidden && item.isHidden) return false;
      if (libraryEquipment && item.exercise.equipment !== libraryEquipment) return false;
      if (!q) return true;
      return (
        item.exercise.name.toLowerCase().includes(q) ||
        (EQUIPMENT_META[item.exercise.equipment]?.name || "").toLowerCase().includes(q) ||
        item.exercise.targetRegions.some((r) => (BODY_REGION_META[r] || "").toLowerCase().includes(q))
      );
    })
    .sort((a, b) => Number(b.isFavorite) - Number(a.isFavorite) || a.exercise.name.localeCompare(b.exercise.name));

  const eqChips = [
    `<button class="chip ${!libraryEquipment ? "selected" : ""}" data-eq="">All (${visibleCount})</button>`,
    ...Object.entries(EQUIPMENT_META).map(([key, meta]) =>
      `<button class="chip ${libraryEquipment === key ? "selected" : ""}" data-eq="${key}">${esc(meta.short)}</button>`
    ),
    `<button class="chip ${libraryShowHidden ? "selected" : ""}" id="chip-show-hidden">Show Hidden</button>`
  ].join("");

  const cardsHtml = filtered.map((item) => {
    const mediaBadge = item.hasLocalClip
      ? "Local Clip (Offline)"
      : item.effectiveYoutubeId
        ? "YouTube Embedded"
        : "Cues + YouTube Search";
    return `
      <div class="card" style="cursor:pointer; padding:14px 16px;" data-open-ex="${esc(item.exercise.id)}">
        <div class="card-title-row">
          <div style="flex:1;">
            <div class="move-title">${esc(item.exercise.name)}</div>
            <div class="muted small" style="margin-top:2px;">
              ${esc(EQUIPMENT_META[item.exercise.equipment]?.name)} • ${esc(CATEGORY_META[item.exercise.category])} • ${item.exercise.durationSeconds}s
            </div>
            <div style="margin-top:7px; display:flex; gap:6px; flex-wrap:wrap;">
              <span class="pill">${mediaBadge}</span>
              ${item.isHidden ? `<span class="pill pill-amber">Hidden</span>` : ""}
            </div>
          </div>
          <button class="btn btn-ghost" data-fav="${esc(item.exercise.id)}" title="Favorite" style="font-size:1.2rem;">
            ${item.isFavorite ? "❤️" : "🤍"}
          </button>
        </div>
      </div>
    `;
  }).join("");

  mainEl.innerHTML = `
    <div style="display:flex; gap:8px;">
      <input id="lib-search" class="search-input" type="search" placeholder="Search puolapuut, foam roller, hips..." value="${esc(librarySearch)}" />
      <button id="btn-add-custom" class="btn btn-primary" style="white-space:nowrap;">+ Add</button>
    </div>
    <div class="chip-scroll">${eqChips}</div>
    ${cardsHtml || `<div class="card muted">No exercises match that filter.</div>`}
  `;

  const searchInput = document.getElementById("lib-search");
  searchInput?.addEventListener("input", (e) => {
    librarySearch = e.target.value;
    renderLibrary();
    const el = document.getElementById("lib-search");
    if (el) {
      el.focus();
      el.setSelectionRange(el.value.length, el.value.length);
    }
  });

  document.getElementById("btn-add-custom")?.addEventListener("click", openAddCustomExerciseModal);

  mainEl.querySelectorAll("[data-eq]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const eq = btn.dataset.eq || null;
      libraryEquipment = libraryEquipment === eq ? null : eq;
      renderLibrary();
    });
  });

  document.getElementById("chip-show-hidden")?.addEventListener("click", () => {
    libraryShowHidden = !libraryShowHidden;
    renderLibrary();
  });

  mainEl.querySelectorAll("[data-fav]").forEach((btn) => {
    btn.addEventListener("click", (e) => {
      e.stopPropagation();
      toggleFavorite(btn.dataset.fav);
      renderLibrary();
    });
  });

  mainEl.querySelectorAll("[data-open-ex]").forEach((card) => {
    card.addEventListener("click", () => openExerciseDetailModal(card.dataset.openEx));
  });
}

function renderSettings() {
  const s = state.settings;
  const notifPermission = "Notification" in window ? Notification.permission : "unsupported";
  topbarBadge.textContent = s.notificationsEnabled ? "Active" : "Paused";

  const dayChips = [1, 2, 3, 4, 5, 6, 7].map((d) =>
    `<button class="chip ${s.workDays.includes(d) ? "selected" : ""}" data-workday="${d}">${DAY_NAMES_SHORT[d]}</button>`
  ).join("");

  const intervalChips = [45, 60, 75, 90, 120].map((m) =>
    `<button class="chip ${s.intervalMinutes === m ? "selected" : ""}" data-interval="${m}">${m}m</button>`
  ).join("");

  const goalChips = [2, 3, 4, 5, 6].map((g) =>
    `<button class="chip ${s.dailyBreakGoal === g ? "selected" : ""}" data-goal="${g}">${g} / day</button>`
  ).join("");

  const eqChips = Object.entries(EQUIPMENT_META).map(([key, meta]) =>
    `<button class="chip ${s.enabledEquipment.includes(key) ? "selected" : ""}" data-eq-toggle="${key}">${esc(meta.name)}</button>`
  ).join("");

  const olyRows = [...(s.liftingSchedule || [])]
    .sort((a, b) => a.dayOfWeek - b.dayOfWeek)
    .map((sess) => `
      <div class="setting-row">
        <div>
          <div class="move-title">${DAY_NAMES_SHORT[sess.dayOfWeek]} ${formatTimeRange(sess)}</div>
          <div class="muted small">${esc(sess.label)}</div>
        </div>
        <button class="btn btn-danger" data-del-oly="${esc(sess.id)}" style="padding:7px 10px;">Remove</button>
      </div>
    `).join("");

  mainEl.innerHTML = `
    <section class="card">
      <div class="setting-row">
        <div>
          <h2>Workday Break Reminders</h2>
          <div class="small" style="color:var(--primary); font-weight:600;">${esc(formatScheduledTime(state.nextScheduledBreakMs))}</div>
        </div>
        <input id="toggle-notifs" class="toggle" type="checkbox" ${s.notificationsEnabled ? "checked" : ""} />
      </div>
      <div class="muted small">
        Keep this app open in a Mac browser tab while working from home for desktop notifications & chimes.
        Notification permission: <strong>${esc(notifPermission)}</strong>.
      </div>
      <div class="btn-row">
        ${notifPermission !== "granted" && notifPermission !== "unsupported" ? `<button id="btn-req-notif" class="btn btn-primary">Enable Notifications</button>` : ""}
        <button id="btn-test-notif" class="btn btn-secondary">🔔 Test Notification</button>
        <button id="btn-export-ics" class="btn btn-secondary">📅 Export .ics</button>
      </div>
      <hr class="divider" />
      <div class="setting-row">
        <span>Timer & reminder audio chimes</span>
        <input id="toggle-sound" class="toggle" type="checkbox" ${s.soundEnabled ? "checked" : ""} />
      </div>
      <div class="setting-row">
        <span>Vibration / haptic cues (Android)</span>
        <input id="toggle-vib" class="toggle" type="checkbox" ${s.vibrationEnabled ? "checked" : ""} />
      </div>
    </section>

    <section class="card">
      <h2>Workday Schedule</h2>
      <div class="muted small" style="margin-top:8px;">Active Workdays</div>
      <div class="chip-row">${dayChips}</div>

      <div class="setting-row" style="margin-top:10px;">
        <span>Start: <strong>${pad2(s.startHour)}:${pad2(s.startMinute)}</strong></span>
        <div style="display:flex; gap:6px;">
          <button class="btn btn-secondary" data-shift="start:-30">-30m</button>
          <button class="btn btn-secondary" data-shift="start:30">+30m</button>
        </div>
      </div>
      <div class="setting-row">
        <span>End: <strong>${pad2(s.endHour)}:${pad2(s.endMinute)}</strong></span>
        <div style="display:flex; gap:6px;">
          <button class="btn btn-secondary" data-shift="end:-30">-30m</button>
          <button class="btn btn-secondary" data-shift="end:30">+30m</button>
        </div>
      </div>

      <div class="muted small" style="margin-top:8px;">Break Interval</div>
      <div class="chip-row">${intervalChips}</div>

      <div class="muted small" style="margin-top:10px;">Daily Break Goal</div>
      <div class="chip-row">${goalChips}</div>
    </section>

    <section class="card">
      <div class="card-title-row">
        <div>
          <h2>Olympic Weightlifting Schedule</h2>
          <div class="muted small">Drives Pre-Lifting & Post-Lifting Recovery days automatically.</div>
        </div>
        <button id="btn-add-oly" class="btn btn-secondary">+ Add</button>
      </div>
      <div style="margin-top:8px;">${olyRows || `<div class="muted small">No sessions configured.</div>`}</div>
      <hr class="divider" />
      <div class="muted small">
        <strong>Planned for Iteration 2:</strong> Google Sheets sync to parse your Finnish training logs (e.g. <em>Harjoitus 19</em>, Tempaus / Rinnalleveto % peaks) directly into recovery priorities.
      </div>
    </section>

    <section class="card">
      <h2>My Home Equipment</h2>
      <div class="muted small" style="margin-top:4px;">Breaks only pick moves matching your enabled gear.</div>
      <div class="chip-row">${eqChips}</div>
    </section>

    <section class="card">
      <h2>Backup & Sync Between Mac & Phone</h2>
      <div class="muted small" style="margin-top:4px;">Export your settings, lifting schedule, favorites & custom YouTube links to JSON and import on another device.</div>
      <div class="btn-row">
        <button id="btn-export-json" class="btn btn-secondary">Export Backup</button>
        <label class="btn btn-secondary" style="cursor:pointer;">
          Import Backup
          <input id="input-import-json" type="file" accept="application/json" style="display:none;" />
        </label>
      </div>
    </section>
  `;

  document.getElementById("toggle-notifs")?.addEventListener("change", (e) => {
    state.settings.notificationsEnabled = e.target.checked;
    persistAndSchedule(true);
    renderSettings();
  });
  document.getElementById("toggle-sound")?.addEventListener("change", (e) => {
    state.settings.soundEnabled = e.target.checked;
    persistAndSchedule(false);
  });
  document.getElementById("toggle-vib")?.addEventListener("change", (e) => {
    state.settings.vibrationEnabled = e.target.checked;
    persistAndSchedule(false);
  });

  document.getElementById("btn-req-notif")?.addEventListener("click", async () => {
    if ("Notification" in window) {
      const res = await Notification.requestPermission();
      showToast(res === "granted" ? "Notifications enabled!" : `Permission: ${res}`);
      renderSettings();
    }
  });

  document.getElementById("btn-test-notif")?.addEventListener("click", async () => {
    if ("Notification" in window && Notification.permission === "default") {
      await Notification.requestPermission();
    }
    const { upcoming } = getCurrentContextAndUpcoming();
    fireBrowserNotification(upcoming, true);
    renderSettings();
  });

  document.getElementById("btn-export-ics")?.addEventListener("click", exportWorkdayIcs);

  mainEl.querySelectorAll("[data-workday]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const d = Number(btn.dataset.workday);
      const cur = state.settings.workDays;
      state.settings.workDays = cur.includes(d) ? cur.filter((x) => x !== d) : [...cur, d].sort();
      persistAndSchedule(true);
      renderSettings();
    });
  });

  mainEl.querySelectorAll("[data-shift]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const [field, deltaStr] = btn.dataset.shift.split(":");
      const delta = Number(deltaStr);
      if (field === "start") {
        const mins = Math.max(5 * 60, Math.min(12 * 60, state.settings.startHour * 60 + state.settings.startMinute + delta));
        state.settings.startHour = Math.floor(mins / 60);
        state.settings.startMinute = mins % 60;
      } else {
        const mins = Math.max(12 * 60, Math.min(21 * 60, state.settings.endHour * 60 + state.settings.endMinute + delta));
        state.settings.endHour = Math.floor(mins / 60);
        state.settings.endMinute = mins % 60;
      }
      persistAndSchedule(true);
      renderSettings();
    });
  });

  mainEl.querySelectorAll("[data-interval]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.settings.intervalMinutes = Number(btn.dataset.interval);
      persistAndSchedule(true);
      renderSettings();
    });
  });

  mainEl.querySelectorAll("[data-goal]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.settings.dailyBreakGoal = Number(btn.dataset.goal);
      persistAndSchedule(false);
      renderSettings();
    });
  });

  mainEl.querySelectorAll("[data-eq-toggle]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const eq = btn.dataset.eqToggle;
      const cur = state.settings.enabledEquipment;
      state.settings.enabledEquipment = cur.includes(eq) ? cur.filter((x) => x !== eq) : [...cur, eq];
      persistAndSchedule(false);
      renderSettings();
    });
  });

  mainEl.querySelectorAll("[data-del-oly]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const id = btn.dataset.delOly;
      state.settings.liftingSchedule = state.settings.liftingSchedule.filter((x) => x.id !== id);
      persistAndSchedule(false);
      renderSettings();
    });
  });

  document.getElementById("btn-add-oly")?.addEventListener("click", openAddLiftingSessionModal);

  document.getElementById("btn-export-json")?.addEventListener("click", () => {
    const blob = new Blob([JSON.stringify(state, null, 2)], { type: "application/json" });
    downloadBlob(blob, "exercise-instructor-backup.json");
    showToast("Backup exported");
  });

  document.getElementById("input-import-json")?.addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const imported = JSON.parse(await file.text());
      if (!imported || !imported.settings) throw new Error("Invalid");
      state = { ...state, ...imported, settings: { ...state.settings, ...imported.settings } };
      persistAndSchedule(true);
      showToast("Backup imported!");
      render();
    } catch {
      showToast("Invalid backup JSON file");
    }
  });
}

// --- Guided Break Player ---

function startUpcomingBreak() {
  const { upcoming } = getCurrentContextAndUpcoming();
  if (!upcoming.exercises.length) return;
  launchBreakSession(upcoming.exercises, upcoming.phase);
}

function startSingleExercise(exerciseId) {
  const resolved = getAllResolvedExercises().find((r) => r.exercise.id === exerciseId);
  if (!resolved) return;
  const { context } = getCurrentContextAndUpcoming();
  launchBreakSession([resolved], context.phase);
}

function launchBreakSession(exercises, phase) {
  activeBreak = {
    exercises,
    phase,
    currentIndex: 0,
    remainingSeconds: exercises[0].exercise.durationSeconds,
    isRunning: true,
    switchedSidesNotified: false,
    isCompleted: false,
    swappedOutIds: []
  };
  cueStart(state.settings.soundEnabled, state.settings.vibrationEnabled);
  acquireWakeLock();
  startBreakInterval();
  renderBreakPlayer();
}

function startBreakInterval() {
  clearInterval(breakTimerId);
  breakTimerId = setInterval(() => {
    if (!activeBreak || !activeBreak.isRunning || activeBreak.isCompleted) return;
    const current = activeBreak.exercises[activeBreak.currentIndex];
    if (!current) return;

    activeBreak.remainingSeconds -= 1;
    const halfway = Math.floor(current.exercise.durationSeconds / 2);

    if (current.exercise.isUnilateral && !activeBreak.switchedSidesNotified && activeBreak.remainingSeconds === halfway && activeBreak.remainingSeconds > 0) {
      activeBreak.switchedSidesNotified = true;
      cueSwitchSides(state.settings.soundEnabled, state.settings.vibrationEnabled);
      renderBreakPlayer();
      return;
    }

    if (activeBreak.remainingSeconds >= 1 && activeBreak.remainingSeconds <= 3) {
      cueCountdownTick(state.settings.soundEnabled, state.settings.vibrationEnabled);
    }

    if (activeBreak.remainingSeconds <= 0) {
      advanceBreakExercise(true);
    } else {
      updateTimerDomOnly();
    }
  }, 1000);
}

function updateTimerDomOnly() {
  if (!activeBreak) return;
  const current = activeBreak.exercises[activeBreak.currentIndex];
  const readout = document.getElementById("player-timer-readout");
  const fill = document.getElementById("player-progress-fill");
  if (readout) readout.textContent = formatTimer(activeBreak.remainingSeconds);
  if (fill && current) {
    const pct = Math.min(100, Math.round((1 - activeBreak.remainingSeconds / Math.max(1, current.exercise.durationSeconds)) * 100));
    fill.style.width = `${pct}%`;
  }
}

function advanceBreakExercise(playCue = false) {
  if (!activeBreak) return;
  if (playCue) cueComplete(state.settings.soundEnabled, state.settings.vibrationEnabled);

  if (activeBreak.currentIndex + 1 < activeBreak.exercises.length) {
    activeBreak.currentIndex += 1;
    activeBreak.remainingSeconds = activeBreak.exercises[activeBreak.currentIndex].exercise.durationSeconds;
    activeBreak.switchedSidesNotified = false;
    activeBreak.isRunning = true;
    renderBreakPlayer();
  } else {
    activeBreak.isCompleted = true;
    activeBreak.isRunning = false;
    activeBreak.remainingSeconds = 0;
    clearInterval(breakTimerId);
    releaseWakeLock();

    const entry = {
      id: `brk_${Date.now()}`,
      dateIso: toLocalDateIso(new Date()),
      completedAtEpochMillis: Date.now(),
      exerciseIds: activeBreak.exercises.map((e) => e.exercise.id),
      totalSeconds: activeBreak.exercises.reduce((s, e) => s + e.exercise.durationSeconds, 0),
      phase: activeBreak.phase
    };
    state.completedBreaks = [...(state.completedBreaks || []), entry].slice(-500);
    variationSeed += 1;
    persistAndSchedule(true);
    renderBreakPlayer();
    render();
  }
}

function swapActiveExercise(standingOnly = false) {
  if (!activeBreak) return;
  const { context, catalog, completedTodayIds } = getCurrentContextAndUpcoming();
  const current = activeBreak.exercises[activeBreak.currentIndex];
  const replacement = findReplacement(
    activeBreak.exercises,
    activeBreak.currentIndex,
    catalog,
    context,
    state.settings.enabledEquipment,
    completedTodayIds,
    standingOnly,
    activeBreak.swappedOutIds
  );
  if (!replacement) {
    showToast("No other matching exercises available for this filter.");
    return;
  }
  activeBreak.swappedOutIds.push(current.exercise.id);
  activeBreak.exercises[activeBreak.currentIndex] = replacement;
  activeBreak.remainingSeconds = replacement.exercise.durationSeconds;
  activeBreak.switchedSidesNotified = false;
  renderBreakPlayer();
}

function closeBreakPlayer() {
  clearInterval(breakTimerId);
  releaseWakeLock();
  revokeObjectUrls();
  activeBreak = null;
  breakOverlay.classList.remove("open");
  breakOverlay.innerHTML = "";
  render();
}

async function mountVideoIntoStage(stageEl, resolved, onAttachClick) {
  revokeObjectUrls();
  if (resolved.hasLocalClip) {
    const blob = await getLocalClipBlob(resolved.exercise.id);
    if (blob) {
      const url = URL.createObjectURL(blob);
      activeObjectUrls.push(url);
      stageEl.innerHTML = `<video src="${url}" controls autoplay loop muted playsinline></video>`;
      return;
    }
  }

  if (resolved.effectiveYoutubeId) {
    const start = resolved.effectiveYoutubeStartSeconds > 0 ? `&start=${resolved.effectiveYoutubeStartSeconds}` : "";
    const src = `https://www.youtube-nocookie.com/embed/${encodeURIComponent(resolved.effectiveYoutubeId)}?rel=0&modestbranding=1${start}`;
    stageEl.innerHTML = `<iframe src="${src}" allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture" allowfullscreen></iframe>`;
    return;
  }

  const ytSearchUrl = `https://www.youtube.com/results?search_query=${encodeURIComponent(resolved.exercise.youtubeSearchQuery)}`;
  stageEl.innerHTML = `
    <div class="video-placeholder">
      <div style="font-size:1.8rem;">▶️</div>
      <div style="color:#2dd4bf; font-weight:700; font-size:0.86rem;">${esc(EQUIPMENT_META[resolved.exercise.equipment]?.name)}</div>
      <div style="font-size:0.8rem; color:#cbd5e1; max-width:360px;">
        Follow the form cues below, open a quick YouTube demo, or attach your own URL / local clip.
      </div>
      <div style="display:flex; gap:8px; flex-wrap:wrap; justify-content:center; margin-top:4px;">
        <a href="${ytSearchUrl}" target="_blank" rel="noopener noreferrer" class="btn btn-primary" style="text-decoration:none; padding:8px 12px; font-size:0.82rem;">↗ YouTube Demo</a>
        ${onAttachClick ? `<button type="button" class="btn btn-secondary" data-attach-video style="padding:8px 12px; font-size:0.82rem;">🎬 Add Clip / URL</button>` : ""}
      </div>
    </div>
  `;
  if (onAttachClick) {
    stageEl.querySelector("[data-attach-video]")?.addEventListener("click", onAttachClick);
  }
}

function renderBreakPlayer() {
  if (!activeBreak) return;
  breakOverlay.classList.add("open");

  // Refresh exercise metadata (e.g. if user just attached a video or favorited)
  const freshCatalog = getAllResolvedExercises();
  activeBreak.exercises = activeBreak.exercises.map(
    (item) => freshCatalog.find((x) => x.exercise.id === item.exercise.id) || item
  );

  if (activeBreak.isCompleted) {
    const itemsHtml = activeBreak.exercises.map((item) => `
      <div class="card" style="padding:14px 16px;">
        <div class="card-title-row">
          <div>
            <div class="move-title">${esc(item.exercise.name)}</div>
            <div class="muted small">${esc(EQUIPMENT_META[item.exercise.equipment]?.name)}</div>
          </div>
          <div style="display:flex; gap:4px;">
            <button class="btn btn-ghost" data-done-fav="${esc(item.exercise.id)}">${item.isFavorite ? "❤️" : "🤍"}</button>
            <button class="btn btn-ghost" data-done-hide="${esc(item.exercise.id)}">${item.isHidden ? "🙈" : "👁️"}</button>
          </div>
        </div>
      </div>
    `).join("");

    breakOverlay.innerHTML = `
      <div class="player-inner" style="padding-top:32px; text-align:center;">
        <div style="font-size:3.2rem;">✅</div>
        <h2 style="margin:0; font-size:1.45rem;">Micro-Break Complete!</h2>
        <div class="muted">Great job stepping away from the laptop. Rate these moves to fine-tune future breaks:</div>
        <div style="display:flex; flex-direction:column; gap:10px; text-align:left;">${itemsHtml}</div>
        <button id="btn-break-done" class="btn btn-primary" style="width:100%; margin-top:8px;">Back to Today</button>
      </div>
    `;

    document.getElementById("btn-break-done")?.addEventListener("click", closeBreakPlayer);
    breakOverlay.querySelectorAll("[data-done-fav]").forEach((b) => {
      b.addEventListener("click", () => { toggleFavorite(b.dataset.doneFav); renderBreakPlayer(); });
    });
    breakOverlay.querySelectorAll("[data-done-hide]").forEach((b) => {
      b.addEventListener("click", () => { toggleHidden(b.dataset.doneHide); renderBreakPlayer(); });
    });
    return;
  }

  const current = activeBreak.exercises[activeBreak.currentIndex];
  const pct = Math.min(100, Math.round((1 - activeBreak.remainingSeconds / Math.max(1, current.exercise.durationSeconds)) * 100));
  const isLast = activeBreak.currentIndex + 1 >= activeBreak.exercises.length;

  breakOverlay.innerHTML = `
    <div class="topbar" style="max-width:680px; width:100%; margin:0 auto;">
      <h1>Exercise ${activeBreak.currentIndex + 1} of ${activeBreak.exercises.length}</h1>
      <button id="btn-close-break" class="btn btn-ghost">✕ Close</button>
    </div>
    <div class="player-inner">
      <div id="player-video-stage" class="video-stage"></div>

      <div>
        <h2 style="margin:0; font-size:1.3rem;">${esc(current.exercise.name)}</h2>
        <div class="small" style="color:var(--primary); font-weight:700; margin-top:4px;">
          ${esc(EQUIPMENT_META[current.exercise.equipment]?.name)} • ${esc(CATEGORY_META[current.exercise.category])}${current.exercise.isUnilateral ? " • Left & Right" : ""}
        </div>
      </div>

      ${current.exercise.isUnilateral && activeBreak.switchedSidesNotified ? `<div class="switch-banner">🔔 Halfway! Switch to the other side now.</div>` : ""}

      <div class="card">
        <div id="player-timer-readout" class="timer-readout">${formatTimer(activeBreak.remainingSeconds)}</div>
        <div class="progress-track"><div id="player-progress-fill" class="progress-fill" style="width:${pct}%"></div></div>
        <div class="btn-row">
          <button id="btn-pause" class="btn btn-primary btn-grow">${activeBreak.isRunning ? "⏸ Pause" : "▶ Resume"}</button>
          <button id="btn-next" class="btn btn-secondary">${isLast ? "✓ Finish" : "⏭ Next"}</button>
        </div>
        <div class="btn-row" style="margin-top:8px;">
          <button id="btn-swap-any" class="btn btn-secondary btn-grow">⇄ Swap Move</button>
          <button id="btn-swap-standing" class="btn btn-secondary btn-grow">🧍 Standing Only</button>
        </div>
      </div>

      <div class="card">
        <h2>Setup</h2>
        <div class="muted" style="margin-top:4px;">${esc(current.exercise.setupNote)}</div>
        <h2 style="margin-top:12px;">Form Cues</h2>
        <ul class="cue-list">
          ${current.exercise.cues.map((c) => `<li>${esc(c)}</li>`).join("")}
        </ul>
      </div>
    </div>
  `;

  mountVideoIntoStage(
    document.getElementById("player-video-stage"),
    current,
    () => openExerciseDetailModal(current.exercise.id, true)
  );

  document.getElementById("btn-close-break")?.addEventListener("click", closeBreakPlayer);
  document.getElementById("btn-pause")?.addEventListener("click", () => {
    activeBreak.isRunning = !activeBreak.isRunning;
    renderBreakPlayer();
  });
  document.getElementById("btn-next")?.addEventListener("click", () => advanceBreakExercise(false));
  document.getElementById("btn-swap-any")?.addEventListener("click", () => swapActiveExercise(false));
  document.getElementById("btn-swap-standing")?.addEventListener("click", () => swapActiveExercise(true));
}

// --- Modals ---

function closeModal() {
  modalBackdrop.classList.remove("open");
  modalSheet.innerHTML = "";
}

modalBackdrop.addEventListener("click", (e) => {
  if (e.target === modalBackdrop) closeModal();
});

function openMeetingHoldModal() {
  modalBackdrop.classList.add("open");
  modalSheet.innerHTML = `
    <div class="card-title-row">
      <h2>In a Meeting? Pause Reminders</h2>
      <button class="btn btn-ghost" id="m-close">✕</button>
    </div>
    <div class="muted small">Defer your next micro-break cleanly so reminders never interrupt a call.</div>
    <div class="btn-row">
      <button class="btn btn-secondary btn-grow" data-hold="30">30 min</button>
      <button class="btn btn-secondary btn-grow" data-hold="60">60 min</button>
      <button class="btn btn-secondary btn-grow" data-hold="90">90 min</button>
    </div>
  `;
  document.getElementById("m-close")?.addEventListener("click", closeModal);
  modalSheet.querySelectorAll("[data-hold]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const m = Number(btn.dataset.hold);
      snoozeMinutes(m, `Paused ${m}m — in a meeting`);
      closeModal();
    });
  });
}

function openExerciseDetailModal(exerciseId, fromBreakPlayer = false) {
  const resolved = getAllResolvedExercises().find((r) => r.exercise.id === exerciseId);
  if (!resolved) return;

  modalBackdrop.classList.add("open");
  modalSheet.innerHTML = `
    <div class="card-title-row">
      <h2 style="font-size:1.08rem;">${esc(resolved.exercise.name)}</h2>
      <button class="btn btn-ghost" id="m-close">✕</button>
    </div>
    <div id="modal-video-stage" class="video-stage"></div>
    <div class="muted small">${esc(resolved.exercise.setupNote)}</div>
    <ul class="cue-list" style="margin-top:0;">
      ${resolved.exercise.cues.map((c) => `<li>${esc(c)}</li>`).join("")}
    </ul>

    <div class="btn-row" style="margin-top:2px;">
      <button id="m-fav" class="btn btn-secondary btn-grow">${resolved.isFavorite ? "❤️ Favorited" : "🤍 Favorite"}</button>
      <button id="m-hide" class="btn btn-secondary btn-grow">${resolved.isHidden ? "👁️ Unhide" : "🙈 Hide"}</button>
    </div>

    <hr class="divider" />
    <strong class="small">Embed YouTube Demo</strong>
    <input id="m-yt-url" class="text-input" placeholder="Paste YouTube / Shorts URL or 11-char ID" value="${esc(resolved.effectiveYoutubeId || "")}" />
    <div style="display:flex; gap:8px;">
      <input id="m-yt-start" class="text-input" type="number" min="0" placeholder="Start sec (optional)" value="${resolved.effectiveYoutubeStartSeconds || ""}" style="flex:1;" />
      <button id="m-save-yt" class="btn btn-primary">Save URL</button>
    </div>

    <strong class="small" style="margin-top:4px;">Offline Local Video Clip (Saved on Device)</strong>
    <div class="btn-row" style="margin-top:0;">
      <label class="btn btn-secondary btn-grow" style="cursor:pointer;">
        🎥 Record Clip
        <input id="m-record-clip" type="file" accept="video/*" capture="environment" style="display:none;" />
      </label>
      <label class="btn btn-secondary btn-grow" style="cursor:pointer;">
        📁 Pick Video
        <input id="m-pick-clip" type="file" accept="video/*" style="display:none;" />
      </label>
    </div>
    ${resolved.hasLocalClip ? `<button id="m-del-clip" class="btn btn-danger">Remove Local Clip</button>` : ""}

    ${!fromBreakPlayer ? `<button id="m-do-now" class="btn btn-primary" style="width:100%; margin-top:4px;">▶ Do This Exercise Now</button>` : ""}
  `;

  mountVideoIntoStage(document.getElementById("modal-video-stage"), resolved, null);

  document.getElementById("m-close")?.addEventListener("click", closeModal);
  document.getElementById("m-fav")?.addEventListener("click", () => {
    toggleFavorite(exerciseId);
    openExerciseDetailModal(exerciseId, fromBreakPlayer);
    render();
  });
  document.getElementById("m-hide")?.addEventListener("click", () => {
    toggleHidden(exerciseId);
    openExerciseDetailModal(exerciseId, fromBreakPlayer);
    render();
  });

  document.getElementById("m-save-yt")?.addEventListener("click", () => {
    const raw = document.getElementById("m-yt-url").value.trim();
    const manualStart = parseInt(document.getElementById("m-yt-start").value, 10);
    const pref = state.preferences[exerciseId] || {};
    if (!raw) {
      pref.customYoutubeVideoId = null;
      pref.customYoutubeStartSeconds = 0;
      state.preferences[exerciseId] = pref;
      persistAndSchedule(false);
      showToast("Cleared YouTube link");
    } else {
      const parsed = parseYouTubeUrl(raw);
      if (!parsed) {
        showToast("Couldn't read that YouTube link");
        return;
      }
      pref.customYoutubeVideoId = parsed.videoId;
      pref.customYoutubeStartSeconds = Number.isFinite(manualStart) && manualStart >= 0 ? manualStart : parsed.startSeconds;
      state.preferences[exerciseId] = pref;
      persistAndSchedule(false);
      showToast("Saved embedded YouTube demo");
    }
    openExerciseDetailModal(exerciseId, fromBreakPlayer);
    if (fromBreakPlayer) renderBreakPlayer();
    render();
  });

  const handleClipUpload = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      await saveLocalClipBlob(exerciseId, file);
      storedClipIds.add(exerciseId);
      showToast("Saved local video clip offline");
      openExerciseDetailModal(exerciseId, fromBreakPlayer);
      if (fromBreakPlayer) renderBreakPlayer();
      render();
    } catch {
      showToast("Could not store video clip");
    }
  };
  document.getElementById("m-record-clip")?.addEventListener("change", handleClipUpload);
  document.getElementById("m-pick-clip")?.addEventListener("change", handleClipUpload);

  document.getElementById("m-del-clip")?.addEventListener("click", async () => {
    await deleteLocalClipBlob(exerciseId);
    storedClipIds.delete(exerciseId);
    showToast("Removed local clip");
    openExerciseDetailModal(exerciseId, fromBreakPlayer);
    if (fromBreakPlayer) renderBreakPlayer();
    render();
  });

  document.getElementById("m-do-now")?.addEventListener("click", () => {
    closeModal();
    startSingleExercise(exerciseId);
  });
}

function openAddCustomExerciseModal() {
  modalBackdrop.classList.add("open");
  const eqOptions = Object.entries(EQUIPMENT_META).map(([k, m]) => `<option value="${k}">${esc(m.name)}</option>`).join("");
  const catOptions = Object.entries(CATEGORY_META).map(([k, label]) => `<option value="${k}">${esc(label)}</option>`).join("");
  const regionChecks = Object.entries(BODY_REGION_META).map(([k, label]) =>
    `<label style="display:inline-flex; align-items:center; gap:5px; font-size:0.84rem;"><input type="checkbox" name="c-reg" value="${k}" ${k === "SHOULDERS_THORACIC" ? "checked" : ""} /> ${esc(label)}</label>`
  ).join("");

  modalSheet.innerHTML = `
    <div class="card-title-row">
      <h2>Add Custom Exercise</h2>
      <button class="btn btn-ghost" id="m-close">✕</button>
    </div>
    <input id="c-name" class="text-input" placeholder="Exercise name (e.g. Puolapuut L-Sit Hang)" />
    <div style="display:flex; gap:8px;">
      <select id="c-eq" class="text-input">${eqOptions}</select>
      <select id="c-cat" class="text-input">${catOptions}</select>
    </div>
    <div style="display:flex; flex-wrap:wrap; gap:10px;">${regionChecks}</div>
    <div style="display:flex; gap:8px; align-items:center;">
      <input id="c-dur" class="text-input" type="number" value="90" min="30" max="300" style="width:110px;" />
      <label class="small"><input id="c-uni" type="checkbox" /> Left & Right</label>
      <label class="small"><input id="c-floor" type="checkbox" /> Floor/mat</label>
    </div>
    <input id="c-setup" class="text-input" placeholder="Setup note" />
    <textarea id="c-cues" class="text-input" rows="3" placeholder="Form cues (one per line)"></textarea>
    <input id="c-yt" class="text-input" placeholder="YouTube URL (optional)" />
    <button id="c-save" class="btn btn-primary" style="width:100%;">Add Exercise</button>
  `;

  document.getElementById("m-close")?.addEventListener("click", closeModal);
  document.getElementById("c-save")?.addEventListener("click", () => {
    const name = document.getElementById("c-name").value.trim();
    if (!name) { showToast("Enter an exercise name"); return; }
    const equipment = document.getElementById("c-eq").value;
    const category = document.getElementById("c-cat").value;
    const targetRegions = [...modalSheet.querySelectorAll('input[name="c-reg"]:checked')].map((i) => i.value);
    const durationSeconds = Math.max(30, Math.min(300, parseInt(document.getElementById("c-dur").value, 10) || 90));
    const isUnilateral = document.getElementById("c-uni").checked;
    const requiresFloor = document.getElementById("c-floor").checked;
    const setupNote = document.getElementById("c-setup").value.trim() || "Set up comfortably near your workspace.";
    const cues = document.getElementById("c-cues").value.split("\n").map((s) => s.trim()).filter(Boolean);
    const parsedYt = parseYouTubeUrl(document.getElementById("c-yt").value);

    const newEx = {
      id: `custom_${Date.now().toString(36)}`,
      name,
      equipment,
      category,
      targetRegions: targetRegions.length ? targetRegions : ["SHOULDERS_THORACIC"],
      suitablePhases: ["PRE_LIFTING", "POST_LIFTING_RECOVERY", "ACTIVE_BALANCE", "WEEKEND_RECOVERY"],
      durationSeconds,
      isUnilateral,
      requiresFloor,
      setupNote,
      cues: cues.length ? cues : ["Move smoothly and breathe calmly throughout."],
      youtubeVideoId: parsedYt?.videoId ?? null,
      youtubeStartSeconds: parsedYt?.startSeconds ?? 0,
      youtubeSearchQuery: `${name} ${EQUIPMENT_META[equipment]?.short || ""} mobility`,
      isCustom: true
    };
    state.customExercises = [...(state.customExercises || []), newEx];
    persistAndSchedule(false);
    closeModal();
    showToast(`Added "${name}"`);
    render();
  });
}

function openAddLiftingSessionModal() {
  modalBackdrop.classList.add("open");
  const dayOptions = [1, 2, 3, 4, 5, 6, 7].map((d) => `<option value="${d}">${DAY_NAMES_SHORT[d]}</option>`).join("");
  modalSheet.innerHTML = `
    <div class="card-title-row">
      <h2>Add Lifting Session</h2>
      <button class="btn btn-ghost" id="m-close">✕</button>
    </div>
    <select id="o-day" class="text-input">${dayOptions}</select>
    <div style="display:flex; gap:8px;">
      <input id="o-sh" class="text-input" type="number" min="0" max="23" value="18" placeholder="Start hour" />
      <input id="o-eh" class="text-input" type="number" min="0" max="23" value="20" placeholder="End hour" />
    </div>
    <input id="o-label" class="text-input" value="Olympic Weightlifting" placeholder="Session label" />
    <button id="o-save" class="btn btn-primary" style="width:100%;">Save Session</button>
  `;
  document.getElementById("m-close")?.addEventListener("click", closeModal);
  document.getElementById("o-save")?.addEventListener("click", () => {
    const dayOfWeek = Number(document.getElementById("o-day").value);
    const startHour = Math.max(0, Math.min(23, parseInt(document.getElementById("o-sh").value, 10) || 18));
    const endHour = Math.max(0, Math.min(23, parseInt(document.getElementById("o-eh").value, 10) || 20));
    const label = document.getElementById("o-label").value.trim() || "Olympic Weightlifting";
    const sess = { id: `oly_${Date.now().toString(36)}`, dayOfWeek, startHour, startMinute: 0, endHour, endMinute: 0, label };
    state.settings.liftingSchedule = [
      ...state.settings.liftingSchedule.filter((x) => x.dayOfWeek !== dayOfWeek),
      sess
    ].sort((a, b) => a.dayOfWeek - b.dayOfWeek);
    persistAndSchedule(false);
    closeModal();
    showToast("Updated lifting schedule");
    render();
  });
}

// --- Helpers ---

function toggleFavorite(id) {
  const pref = state.preferences[id] || {};
  pref.isFavorite = !pref.isFavorite;
  if (pref.isFavorite) pref.isHidden = false;
  state.preferences[id] = pref;
  persistAndSchedule(false);
}

function toggleHidden(id) {
  const pref = state.preferences[id] || {};
  pref.isHidden = !pref.isHidden;
  if (pref.isHidden) pref.isFavorite = false;
  state.preferences[id] = pref;
  persistAndSchedule(false);
}

function snoozeMinutes(mins, reason) {
  const minDate = new Date(Date.now() + mins * 60 * 1000);
  persistAndSchedule(true, minDate, reason);
  showToast(reason);
  render();
}

function exportWorkdayIcs() {
  const s = state.settings;
  const byDay = s.workDays.map((d) => ["", "MO", "TU", "WE", "TH", "FR", "SA", "SU"][d]).join(",");
  const now = new Date();
  const ymd = `${now.getFullYear()}${pad2(now.getMonth() + 1)}${pad2(now.getDate())}`;

  const events = [];
  const startMin = s.startHour * 60 + s.startMinute + 15;
  const endMin = s.endHour * 60 + s.endMinute;
  const step = Math.max(30, s.intervalMinutes || 75);

  let idx = 1;
  for (let m = startMin; m <= endMin - 10 && idx <= 8; m += step, idx++) {
    const sh = Math.floor(m / 60), sm = m % 60;
    const em = m + 5;
    const eh = Math.floor(em / 60), emin = em % 60;
    events.push([
      "BEGIN:VEVENT",
      `UID:exercise-instructor-slot-${idx}@local`,
      `DTSTART:${ymd}T${pad2(sh)}${pad2(sm)}00`,
      `DTEND:${ymd}T${pad2(eh)}${pad2(emin)}00`,
      `RRULE:FREQ=WEEKLY;BYDAY=${byDay}`,
      "SUMMARY:Micro-Break: OLY Mobility & Recovery (3–5m)",
      "DESCRIPTION:Open Exercise Instructor to run today's paired recovery micro-break.",
      "BEGIN:VALARM",
      "TRIGGER:-PT0M",
      "ACTION:DISPLAY",
      "DESCRIPTION:Time for a 3–5 min mobility break!",
      "END:VALARM",
      "END:VEVENT"
    ].join("\r\n"));
  }

  const ics = [
    "BEGIN:VCALENDAR",
    "VERSION:2.0",
    "PRODID:-//Exercise Instructor//OLY Micro-Breaks//EN",
    ...events,
    "END:VCALENDAR"
  ].join("\r\n");

  downloadBlob(new Blob([ics], { type: "text/calendar" }), "exercise-instructor-breaks.ics");
  showToast("Exported calendar reminders (.ics)");
}

function downloadBlob(blob, filename) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// --- Boot ---

async function init() {
  document.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      activeTab = btn.dataset.tab;
      render();
    });
  });

  try {
    const res = await fetch("./exercises.json");
    defaultCatalog = await res.json();
  } catch (err) {
    console.error("Failed to load exercises.json", err);
    defaultCatalog = [];
  }

  storedClipIds = await listStoredClipIds();

  if (state.settings.notificationsEnabled && (!state.nextScheduledBreakMs || state.nextScheduledBreakMs < Date.now())) {
    persistAndSchedule(true);
  }

  render();
  setInterval(checkReminderTick, 15000);

  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
}

init();
