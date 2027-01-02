(() => {
  'use strict';

  const DATA = window.KERFUS_DATA;
  const SRC_W = DATA.w; // 1920
  const SRC_H = DATA.h; // 1080
  const STORE_KEY = 'kerfus_ouo_prefs_v1';

  const THEMES = [
    {
      id: 'classic', label: '经典白黑', bg: '#000000', fg: '#fdfdfd', blush: '255,130,170',
      primary: '#7cc4ff', onPrimary: '#003258', container: 'rgba(124,196,255,0.22)', onContainer: '#e4f3ff',
      glass: 'rgba(22,25,34,0.58)', glassStrong: 'rgba(18,21,29,0.74)',
    },
    {
      id: 'charcoal', label: '深灰屏', bg: '#19191b', fg: '#f4f4f6', blush: '255,136,178',
      primary: '#a5c8ff', onPrimary: '#0d315c', container: 'rgba(165,200,255,0.20)', onContainer: '#e8f1ff',
      glass: 'rgba(34,34,40,0.60)', glassStrong: 'rgba(28,28,34,0.76)',
    },
    {
      id: 'bellabot', label: 'BellaBot 青', bg: '#040a10', fg: '#6be7ff', blush: '255,112,184',
      primary: '#6be7ff', onPrimary: '#003640', container: 'rgba(107,231,255,0.20)', onContainer: '#ddf9ff',
      glass: 'rgba(10,24,34,0.58)', glassStrong: 'rgba(8,20,30,0.74)',
    },
    {
      id: 'sakura', label: '樱花粉', bg: '#0d060a', fg: '#ffb6d5', blush: '255,88,150',
      primary: '#ffb0d1', onPrimary: '#541232', container: 'rgba(255,176,209,0.20)', onContainer: '#ffe8f1',
      glass: 'rgba(32,16,24,0.58)', glassStrong: 'rgba(26,12,20,0.74)',
    },
    {
      id: 'mint', label: '薄荷绿', bg: '#040d0a', fg: '#92ffd0', blush: '255,136,170',
      primary: '#82f5c5', onPrimary: '#003824', container: 'rgba(130,245,197,0.18)', onContainer: '#dcfff0',
      glass: 'rgba(10,28,22,0.58)', glassStrong: 'rgba(8,23,18,0.74)',
    },
    {
      id: 'amber', label: '琥珀暖', bg: '#0e0a04', fg: '#ffd478', blush: '255,120,112',
      primary: '#ffd070', onPrimary: '#422c00', container: 'rgba(255,208,112,0.20)', onContainer: '#fff1d2',
      glass: 'rgba(34,26,14,0.58)', glassStrong: 'rgba(28,20,10,0.74)',
    },
  ];

  const EXPR_LABELS = {
    idle: '待机',
    happy_1: '开心',
    happy_2: '歪头',
    happy_3: '星星眼',
    happy_4: '大笑',
    angry_1: '生气',
    angry_2: '暴怒',
    sleep: '睡觉',
    dizzy: '眩晕',
  };

  // Pre-compile Path2D objects once for silky 60/120fps Canvas rendering.
  const COMPILED_CLIPS = {};
  for (const [key, clip] of Object.entries(DATA.clips)) {
    const timeline = [];
    for (const [fi, count] of clip.seq) {
      for (let i = 0; i < count; i++) timeline.push(fi);
    }
    const frames = clip.frames.map((layers) =>
      layers.map((ly) =>
        ly.t === 'p'
          ? { t: 'p', path: new Path2D(ly.d), f: ly.f, o: ly.o }
          : { t: 'c', x: ly.x, y: ly.y, r: ly.r, f: ly.f, o: ly.o }
      )
    );
    COMPILED_CLIPS[key] = {
      fps: clip.fps,
      dur: timeline.length / clip.fps,
      frames,
      timeline,
    };
  }

  // Exact iconic peak hold frame indices (0-based into timeline) when lockEmotions is ON
  const LOCK_HOLD_RANGE = {
    happy_1: [18, 22], // > < + tongue
    happy_2: [24, 38], // wink + sparkle
    happy_3: [12, 46], // starry big eyes + open mouth
    happy_4: [10, 42], // laughing arch eyes + open mouth
    angry_1: [20, 48], // ±45.2° brows + pout
    angry_2: [12, 82], // chamfered angry eyes + pulsing 💢
  };

  const IDLE_CLIPS = Array.isArray(DATA.idleClips) ? DATA.idleClips : [];
  const SPIRAL_PTS = DATA.dizzySpiral;
  const NOSE_PATH = new Path2D(
    'M959.4 672.3C988.9 672.3 1001.2 683 1001.2 698.2C1001.2 714 983.1 728.7 959.4 728.7C935.7 728.7 917.6 714 917.6 698.2C917.6 683 929.9 672.3 959.4 672.3Z'
  );
  const DIZZY_NOSE_PATH = new Path2D(
    'M960 674.19C989.91 674.19 1002.38 684.98 1002.38 700.31C1002.38 716.21 984.01 730.97 960 730.97C935.99 730.97 917.62 716.21 917.62 700.31C917.62 684.98 930.09 674.19 960 674.19Z'
  );

  // Load persisted settings permissively
  const defaultPrefs = {
    lockEmotions: false,
    staticMood: false,
    disableMouthStretch: false,
    disableTiltWink: false,
    disableShake: false,
    allowSleep: true,
    hideCornerBtn: false,
    showToast: false,
    mood: 0,
    themeId: 'classic',
    dockVisible: true,
  };
  let prefs = { ...defaultPrefs };
  try {
    const saved = JSON.parse(localStorage.getItem(STORE_KEY) || '{}');
    if (saved && typeof saved === 'object') {
      prefs = {
        ...defaultPrefs,
        ...saved,
        mood: Math.max(0, Math.min(20, Number(saved.mood) || 0)),
      };
    }
  } catch {
    prefs = { ...defaultPrefs };
  }
  const savePrefs = () => {
    try { localStorage.setItem(STORE_KEY, JSON.stringify(prefs)); } catch { /* ignore quota */ }
  };

  // DOM handles
  const canvas = document.getElementById('face');
  const ctx = canvas.getContext('2d');
  const toastEl = document.getElementById('toast');
  const cornerBar = document.getElementById('corner-bar');
  const dockEl = document.getElementById('dock');
  const playBtn = document.getElementById('toggle-play');
  const dockBtn = document.getElementById('toggle-dock');
  const openSettingsBtn = document.getElementById('open-settings');
  const closeSettingsBtn = document.getElementById('close-settings');
  const dlg = document.getElementById('settings-dialog');
  const optLock = document.getElementById('opt-lock');
  const optStaticMood = document.getElementById('opt-static-mood');
  const optNoMouth = document.getElementById('opt-no-mouth');
  const optNoTilt = document.getElementById('opt-no-tilt');
  const optNoShake = document.getElementById('opt-no-shake');
  const optSleep = document.getElementById('opt-sleep');
  const optHideBtn = document.getElementById('opt-hide-btn');
  const optToast = document.getElementById('opt-toast');
  const optMood = document.getElementById('opt-mood');
  const moodReadout = document.getElementById('mood-readout');
  const swatchesEl = document.getElementById('swatches');
  const btnSensor = document.getElementById('btn-sensor');
  const btnShake = document.getElementById('btn-shake');
  const btnFullscreen = document.getElementById('btn-fullscreen');

  // Offscreen buffer for mathematically exact zero-dip crossfades across all themes
  const transCanvas = document.createElement('canvas');
  const transCtx = transCanvas.getContext('2d');
  const TRANSITION_STYLES = {
    snappy: { dur: 0.12, easeOut: true },
    expressive: { dur: 0.20, easeOut: false },
    calm: { dur: 0.28, easeOut: false },
    sleep: { dur: 0.36, easeOut: false },
  };

  // State machine inspired by 0u0 v1.611 event sheet
  const reduceMotionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
  const state = {
    playing: !reduceMotionQuery.matches,
    expr: 'idle',          // idle | happy_1 | happy_2 | happy_3 | angry_1 | angry_2 | sleep | dizzy
    clipTime: 0,
    prevExpr: null,
    prevClipTime: 0,
    fadeProgress: 1,
    fadeDur: TRANSITION_STYLES.calm.dur,
    fadeEaseOut: false,
    exprTimer: 0,          // seconds until returning to resting idle (when > 0)
    idleSeconds: 0,
    idleClipIdx: -1,       // active 01_idle.svg sub-clip index (-1 = none)
    idleClipTime: 0,
    idleClipCooldown: 4.5 + Math.random() * 4.5,
    blinkTimer: 2.8,
    blinkPhase: 0,         // 0=open, >0 closing/opening progress (0..1)
    winkSide: 0,           // -1 left, 0 none, +1 right
    pokeL: 0,              // spring bounce 0..1
    pokeR: 0,
    eyeScaleY: 1,
    eyeScaleVel: 0,
    gazeX: 0,
    gazeY: 0,
    targetGazeX: 0,
    targetGazeY: 0,
    patEnergy: 0,          // 0..1 head-pat eyelid drop + mood lift
    patActive: false,
    patDistAcc: 0,
    patMoodTick: 0,
    blushAlpha: 0,
    mouthPullX: 0,
    mouthPullY: 0,
    mouthVelX: 0,
    mouthVelY: 0,
    mouthDragging: false,
    cheekSide: 0,          // -1 left, +1 right
    cheekPullX: 0,
    cheekPullY: 0,
    shakeEnergy: 0,
    shakeCooldown: 0,
    shakeTargetX: 0,
    shakeTargetY: 0,
    jiggleX: 0,
    jiggleY: 0,
    dizzyTime: 0,
    tiltX: 0,              // normalized -1..1 from DeviceOrientation gamma
    moodDriftTick: 0,
    toastTimer: null,
    wakeBarTimer: null,
    pointerDown: false,
    pointerMode: 'none',   // headpat | mouth | cheekL | cheekR | shake_drag
    lastX: 0,
    lastY: 0,
    downX: 0,
    downY: 0,
    downTime: 0,
    dragSpeedAcc: 0,
  };

  let viewW = 1, viewH = 1, drawScale = 1, offX = 0, offY = 0;

  function currentTheme() {
    return THEMES.find((t) => t.id === prefs.themeId) || THEMES[0];
  }

  function applyTheme() {
    const t = currentTheme();
    const rootStyle = document.documentElement.style;
    rootStyle.setProperty('--bg', t.bg);
    rootStyle.setProperty('--md-primary', t.primary);
    rootStyle.setProperty('--md-on-primary', t.onPrimary);
    rootStyle.setProperty('--md-secondary-container', t.container);
    rootStyle.setProperty('--md-on-secondary-container', t.onContainer);
    rootStyle.setProperty('--md-glass-tint', t.glass);
    rootStyle.setProperty('--md-glass-strong', t.glassStrong);
    const metaTheme = document.querySelector('meta[name="theme-color"]');
    if (metaTheme) metaTheme.setAttribute('content', t.bg);
    Array.from(swatchesEl.children).forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.theme === t.id);
    });
  }

  function syncSliderValue() {
    optMood.style.setProperty('--attr-min', optMood.min || '0');
    optMood.style.setProperty('--attr-max', optMood.max || '20');
    optMood.style.setProperty('--control-value', optMood.value);
    optMood.setAttribute('aria-valuetext', moodLabel(Number(optMood.value)));
  }

  function syncSwitchVisual(input) {
    if (!input) return;
    input.style.setProperty('--sw-pos', input.checked ? '1' : '0');
  }

  // Enable 1:1 horizontal thumb dragging on MD3 checkboxes/switches.
  function attachSwitchDrag(input) {
    let dragging = false;
    let moved = false;
    let startX = 0;
    let startPos = 0;
    let curPos = 0;
    const travel = 20;

    input.addEventListener('pointerdown', (e) => {
      if (e.button !== 0 && e.pointerType === 'mouse') return;
      dragging = true;
      moved = false;
      startX = e.clientX;
      startPos = input.checked ? 1 : 0;
      curPos = startPos;
      input.setPointerCapture(e.pointerId);
    });
    input.addEventListener('pointermove', (e) => {
      if (!dragging) return;
      const dx = e.clientX - startX;
      if (Math.abs(dx) > 4) {
        moved = true;
        input.classList.add('dragging');
      }
      if (!moved) return;
      curPos = Math.max(0, Math.min(1, startPos + dx / travel));
      input.style.setProperty('--sw-pos', curPos.toFixed(3));
    });
    const finish = () => {
      if (!dragging) return;
      dragging = false;
      input.classList.remove('dragging');
      if (moved) {
        const next = curPos >= 0.5;
        if (input.checked !== next) {
          input.checked = next;
          input.dispatchEvent(new Event('change', { bubbles: true }));
        }
        syncSwitchVisual(input);
        // Suppress the trailing synthetic click emitted right after dragging.
        const suppress = (ev) => { ev.preventDefault(); ev.stopPropagation(); };
        input.addEventListener('click', suppress, { capture: true, once: true });
        setTimeout(() => input.removeEventListener('click', suppress, { capture: true }), 0);
      }
    };
    input.addEventListener('pointerup', finish);
    input.addEventListener('pointercancel', finish);
    input.addEventListener('change', () => syncSwitchVisual(input));
    syncSwitchVisual(input);
  }

  // Lazy discrete display-transition probe per Modern Web Guidance (guards Firefox/Safari exit).
  let supportsDisplayTransition;
  function canTransitionDisplay() {
    if (supportsDisplayTransition !== undefined) return supportsDisplayTransition;
    if (!window.CSS?.supports?.('transition-behavior', 'allow-discrete') || !document.body) {
      return false;
    }
    const probe = document.createElement('div');
    probe.style.cssText = 'transition: display 1s allow-discrete !important; display: block;';
    document.body.appendChild(probe);
    getComputedStyle(probe).display;
    probe.style.display = 'none';
    supportsDisplayTransition = getComputedStyle(probe).display === 'block';
    probe.remove();
    return supportsDisplayTransition;
  }
  function supportsTopLayerExit() {
    return window.CSS?.supports?.('overlay', 'auto') && canTransitionDisplay();
  }
  async function closeTopLayer(element) {
    if (!element.open) return;
    if (!supportsTopLayerExit()) {
      element.setAttribute('data-closing', '');
      const animations = element.getAnimations({ subtree: true });
      if (animations.length > 0) {
        await Promise.race([
          Promise.allSettled(animations.map((a) => a.finished)),
          new Promise((r) => setTimeout(r, 1200)),
        ]);
      }
      if (!element.hasAttribute('data-closing')) return;
      element.removeAttribute('data-closing');
    }
    element.close();
  }

  function resize() {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    viewW = window.innerWidth;
    viewH = window.innerHeight;
    canvas.width = Math.round(viewW * dpr);
    canvas.height = Math.round(viewH * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    transCanvas.width = canvas.width;
    transCanvas.height = canvas.height;
    transCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
    // Fit 1920x1080 comfortably with small breathing margin on tall phones
    const pad = viewW < 640 ? 0.96 : 0.94;
    drawScale = Math.min((viewW * pad) / SRC_W, (viewH * pad) / SRC_H);
    offX = (viewW - SRC_W * drawScale) * 0.5;
    offY = (viewH - SRC_H * drawScale) * 0.5;
  }

  function clientToFace(cx, cy) {
    return { x: (cx - offX) / drawScale, y: (cy - offY) / drawScale };
  }

  function showToast(msg) {
    if (!prefs.showToast) return;
    toastEl.textContent = msg;
    toastEl.classList.add('show');
    clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => toastEl.classList.remove('show'), 1400);
  }

  function wakeCornerBar() {
    cornerBar.classList.add('awake');
    clearTimeout(state.wakeBarTimer);
    state.wakeBarTimer = setTimeout(() => cornerBar.classList.remove('awake'), 2600);
  }

  function moodLabel(m) {
    if (m <= 2) return `${m} · 超级开心`;
    if (m <= 6) return `${m} · 愉快`;
    if (m <= 12) return `${m} · 平静`;
    if (m <= 17) return `${m} · 有点不高兴`;
    return `${m} · 生气`;
  }

  function setMood(val) {
    prefs.mood = Math.max(0, Math.min(20, Math.round(val)));
    optMood.value = String(prefs.mood);
    moodReadout.textContent = moodLabel(prefs.mood);
    syncSliderValue();
    savePrefs();
  }

  function setExpression(name, holdSec = 0, silent = false, styleName = 'calm') {
    const changed = state.expr !== name;
    if (changed) {
      // Cancel any running SVG idle wander cleanly on expression switch.
      state.idleClipIdx = -1;
      state.idleClipTime = 0;
      // Smoothly crossfade from the outgoing expression instead of hard-snapping.
      if (state.playing && !reduceMotionQuery.matches) {
        const st = TRANSITION_STYLES[styleName] || TRANSITION_STYLES.calm;
        state.prevExpr = state.expr;
        state.prevClipTime = state.clipTime;
        state.fadeProgress = 0;
        state.fadeDur = st.dur;
        state.fadeEaseOut = st.easeOut;
      } else {
        state.prevExpr = null;
        state.fadeProgress = 1;
      }
      state.expr = name;
      state.clipTime = 0;
    } else if (name !== 'sleep' && name !== 'dizzy' && name !== 'idle') {
      state.clipTime = 0;
    }

    const clip = COMPILED_CLIPS[name];
    if (name === 'idle' || name === 'sleep') {
      state.exprTimer = 0;
    } else if (prefs.lockEmotions) {
      state.exprTimer = 0; // stays locked smoothly
    } else if (clip) {
      // Play the exact clip duration once so there is never a frozen tail frame or cut-off blink.
      state.exprTimer = Math.max(0.5, clip.dur - 0.14);
    } else if (holdSec > 0) {
      state.exprTimer = holdSec;
    } else {
      state.exprTimer = name === 'dizzy' ? 4.0 : 3.0;
    }

    if (name === 'sleep' || name === 'idle') {
      state.shakeEnergy = 0;
    }
    Array.from(dockEl.querySelectorAll('button')).forEach((b) => {
      b.classList.toggle('active', b.dataset.expr === name);
    });
    if (changed && !silent) showToast(EXPR_LABELS[name] || name);
  }

  function updatePlayUI() {
    playBtn.textContent = state.playing ? '暂停' : '播放';
    playBtn.title = state.playing ? '暂停动画 (Space)' : '继续动画 (Space)';
  }

  function syncDockUI() {
    dockEl.classList.toggle('collapsed', !prefs.dockVisible);
    dockBtn.textContent = prefs.dockVisible ? '隐藏栏' : '表情栏';
  }

  function syncSettingsUI() {
    optLock.checked = prefs.lockEmotions;
    optStaticMood.checked = prefs.staticMood;
    optNoMouth.checked = prefs.disableMouthStretch;
    optNoTilt.checked = prefs.disableTiltWink;
    optNoShake.checked = prefs.disableShake;
    optSleep.checked = prefs.allowSleep;
    optHideBtn.checked = prefs.hideCornerBtn;
    optToast.checked = prefs.showToast;
    cornerBar.classList.toggle('hidden-btn', prefs.hideCornerBtn);
    optMood.value = String(prefs.mood);
    moodReadout.textContent = moodLabel(prefs.mood);
    syncSliderValue();
    [optLock, optStaticMood, optNoMouth, optNoTilt, optNoShake, optSleep, optHideBtn, optToast].forEach(syncSwitchVisual);
    applyTheme();
    syncDockUI();
    updatePlayUI();
  }

  [optLock, optStaticMood, optNoMouth, optNoTilt, optNoShake, optSleep, optHideBtn, optToast].forEach(attachSwitchDrag);

  // Build color swatch buttons
  for (const th of THEMES) {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'swatch';
    b.dataset.theme = th.id;
    b.title = th.label;
    b.setAttribute('aria-label', th.label);
    b.style.background = `linear-gradient(135deg, ${th.bg} 45%, ${th.fg} 55%)`;
    b.addEventListener('click', () => {
      prefs.themeId = th.id;
      savePrefs();
      applyTheme();
    });
    swatchesEl.appendChild(b);
  }

  // Wire dock buttons (snappy response on direct selection)
  dockEl.querySelectorAll('button[data-expr]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.idleSeconds = 0;
      const expr = btn.dataset.expr;
      // Clicking from dock keeps expression playing until timeout (or forever if locked)
      const dur = expr === 'idle' || expr === 'sleep' ? 0 : (expr === 'dizzy' ? 4.2 : 3.6);
      setExpression(expr, dur, false, 'snappy');
    });
  });

  playBtn.addEventListener('click', () => {
    state.playing = !state.playing;
    updatePlayUI();
  });
  dockBtn.addEventListener('click', () => {
    prefs.dockVisible = !prefs.dockVisible;
    savePrefs();
    syncDockUI();
  });

  // Fallback for browsers without Invoker Commands (`command`/`commandfor`)
  if (!('commandForElement' in HTMLButtonElement.prototype)) {
    openSettingsBtn.addEventListener('click', () => dlg.showModal());
  }
  // Fallback for browsers without <dialog closedby="any">
  if (!('closedBy' in HTMLDialogElement.prototype)) {
    let downOutside = false;
    const isOutside = (e) => {
      const r = dlg.getBoundingClientRect();
      return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
    };
    dlg.addEventListener('pointerdown', (e) => { downOutside = isOutside(e); });
    dlg.addEventListener('pointerup', (e) => { if (downOutside && isOutside(e)) closeTopLayer(dlg); });
  }
  closeSettingsBtn.addEventListener('click', () => closeTopLayer(dlg));
  dlg.addEventListener('cancel', (e) => {
    e.preventDefault();
    closeTopLayer(dlg);
  });
  dlg.addEventListener('close', () => {
    dlg.removeAttribute('data-closing');
    dlg.returnValue = '';
  });

  optLock.addEventListener('change', () => { prefs.lockEmotions = optLock.checked; savePrefs(); });
  optStaticMood.addEventListener('change', () => { prefs.staticMood = optStaticMood.checked; savePrefs(); });
  optNoMouth.addEventListener('change', () => { prefs.disableMouthStretch = optNoMouth.checked; savePrefs(); });
  optNoTilt.addEventListener('change', () => { prefs.disableTiltWink = optNoTilt.checked; savePrefs(); });
  optNoShake.addEventListener('change', () => {
    prefs.disableShake = optNoShake.checked;
    if (prefs.disableShake) {
      state.shakeEnergy = 0;
      state.shakeTargetX = 0;
      state.shakeTargetY = 0;
    }
    savePrefs();
  });
  optSleep.addEventListener('change', () => { prefs.allowSleep = optSleep.checked; savePrefs(); });
  optHideBtn.addEventListener('change', () => {
    prefs.hideCornerBtn = optHideBtn.checked;
    cornerBar.classList.toggle('hidden-btn', prefs.hideCornerBtn);
    savePrefs();
  });
  optToast.addEventListener('change', () => {
    prefs.showToast = optToast.checked;
    if (!prefs.showToast) {
      clearTimeout(state.toastTimer);
      toastEl.classList.remove('show');
    }
    savePrefs();
  });
  optMood.addEventListener('input', () => setMood(Number(optMood.value)));

  btnShake.addEventListener('click', () => {
    state.idleSeconds = 0;
    state.shakeEnergy = 20;
    setExpression('dizzy', 4.0, false, 'snappy');
    if (dlg.open) closeTopLayer(dlg);
  });

  btnFullscreen.addEventListener('click', async () => {
    try {
      if (!document.fullscreenElement) await document.documentElement.requestFullscreen();
      else await document.exitFullscreen();
    } catch { /* unsupported */ }
  });

  // Sensor integration: 0u0-style low-pass gravity separation + rate-independent shake energy
  let hasGrav = false, gravX = 0, gravY = 0, gravZ = 0, lastMotionTs = 0;
  function handleMotion(e) {
    if (!state.playing) return;
    const acc = e.accelerationIncludingGravity || e.acceleration;
    if (!acc) return;
    const isLinearOnly = !e.accelerationIncludingGravity && !!e.acceleration;
    const now = performance.now();
    const sdt = lastMotionTs > 0 ? Math.max(0.005, Math.min(0.1, (now - lastMotionTs) / 1000)) : 0.02;
    lastMotionTs = now;
    const ax = (acc.x || 0) / 9.81;
    const ay = (acc.y || 0) / 9.81;
    const az = (acc.z || 0) / 9.81;

    let lx, ly, lz;
    if (isLinearOnly) {
      lx = ax; ly = ay; lz = az;
    } else {
      if (!hasGrav) { gravX = ax; gravY = ay; gravZ = az; hasGrav = true; return; }
      const alpha = Math.exp(-sdt / 0.18);
      gravX = alpha * gravX + (1 - alpha) * ax;
      gravY = alpha * gravY + (1 - alpha) * ay;
      gravZ = alpha * gravZ + (1 - alpha) * az;
      lx = ax - gravX; ly = ay - gravY; lz = az - gravZ;
    }
    const linMag = Math.hypot(lx, ly, lz);
    if (linMag > 0.16) {
      state.idleSeconds = 0;
      if (state.expr === 'sleep') setExpression('idle', 0, false, 'snappy');
    }
    if (!prefs.disableShake) {
      if (linMag > 0.18) {
        state.shakeTargetX = Math.max(-40, Math.min(40, lx * 26));
        state.shakeTargetY = Math.max(-40, Math.min(40, -ly * 26));
      }
      if (linMag > 0.48) {
        state.shakeEnergy = Math.min(1.6, state.shakeEnergy + (linMag - 0.35) * sdt * 4.2);
      }
      if (state.shakeEnergy >= 1.0 && state.shakeCooldown <= 0) {
        state.shakeEnergy = 0;
        state.shakeCooldown = 1.1;
        setExpression('dizzy', 4.2, false, 'snappy');
      }
    } else {
      state.shakeEnergy = 0;
      state.shakeTargetX = 0;
      state.shakeTargetY = 0;
    }
  }
  function handleOrientation(e) {
    if (prefs.disableTiltWink) { state.tiltX = 0; return; }
    const g = e.gamma;
    if (typeof g === 'number') {
      state.tiltX = Math.max(-1, Math.min(1, g / 45));
      if (Math.abs(state.tiltX) >= 0.4 && state.expr === 'idle') {
        state.winkSide = state.tiltX < 0 ? -1 : 1;
      } else if (Math.abs(state.tiltX) < 0.25) {
        state.winkSide = 0;
      }
    }
  }
  if (typeof DeviceMotionEvent !== 'undefined' && typeof DeviceMotionEvent.requestPermission === 'function') {
    btnSensor.hidden = false;
    btnSensor.addEventListener('click', async () => {
      try {
        const res = await DeviceMotionEvent.requestPermission();
        if (res === 'granted') {
          window.addEventListener('devicemotion', handleMotion);
          window.addEventListener('deviceorientation', handleOrientation);
          btnSensor.hidden = true;
          showToast('传感器已启用');
        }
      } catch {
        showToast('传感器权限被拒绝');
      }
    });
  } else {
    window.addEventListener('devicemotion', handleMotion);
    window.addEventListener('deviceorientation', handleOrientation);
  }

  // Pointer interaction zones modeled directly after 0u0 v1.611 Main frame
  function hitZone(fx, fy) {
    if (fx > 430 && fx < 1490 && fy < 290) return 'headpat';
    if (fx > 820 && fx < 1100 && fy > 615 && fy < 745) return 'nose';
    if (!prefs.disableMouthStretch && fx > 720 && fx < 1200 && fy >= 745 && fy < 935) return 'mouth';
    if (fx > 140 && fx < 430 && fy > 600 && fy < 920) return 'cheekL';
    if (fx > 1490 && fx < 1780 && fy > 600 && fy < 920) return 'cheekR';
    if (fx > 200 && fx < 860 && fy > 230 && fy < 840) return 'eyeL';
    if (fx > 1060 && fx < 1720 && fy > 230 && fy < 840) return 'eyeR';
    return 'bg';
  }

  canvas.addEventListener('pointerdown', (e) => {
    canvas.setPointerCapture(e.pointerId);
    wakeCornerBar();
    state.idleSeconds = 0;
    state.pointerDown = true;
    state.downX = e.clientX;
    state.downY = e.clientY;
    state.lastX = e.clientX;
    state.lastY = e.clientY;
    state.downTime = performance.now();
    state.dragSpeedAcc = 0;
    state.patDistAcc = 0;

    // Cancel active SVG idle wander immediately on touch interaction so controls respond right away.
    state.idleClipIdx = -1;
    state.idleClipTime = 0;
    if (state.expr === 'sleep') {
      setExpression('idle', 0, false, 'snappy');
      state.eyeScaleY = 0.72;
      state.pointerMode = 'none';
      return;
    }

    const pt = clientToFace(e.clientX, e.clientY);
    const zone = hitZone(pt.x, pt.y);
    if (zone === 'headpat') {
      state.pointerMode = 'headpat';
      state.patActive = true;
    } else if (zone === 'mouth') {
      state.pointerMode = 'mouth';
      state.mouthDragging = true;
    } else if (zone === 'cheekL' || zone === 'cheekR') {
      state.pointerMode = zone;
      state.cheekSide = zone === 'cheekL' ? -1 : 1;
    } else {
      state.pointerMode = zone;
    }
  });

  canvas.addEventListener('pointermove', (e) => {
    const pt = clientToFace(e.clientX, e.clientY);
    // Gentle eye gaze tracking
    state.targetGazeX = Math.max(-1, Math.min(1, (pt.x - SRC_W * 0.5) / 680));
    state.targetGazeY = Math.max(-1, Math.min(1, (pt.y - SRC_H * 0.5) / 420));

    if (!state.pointerDown) return;
    wakeCornerBar();
    state.idleSeconds = 0;
    const dx = e.clientX - state.lastX;
    const dy = e.clientY - state.lastY;
    const dist = Math.hypot(dx, dy);
    state.lastX = e.clientX;
    state.lastY = e.clientY;

    if (state.pointerMode === 'headpat') {
      state.patDistAcc += dist;
      state.patActive = true;
      if (state.expr !== 'idle') return;
      if (state.patDistAcc > 420 && prefs.mood <= 4) {
        state.patDistAcc = 0;
        const picks = ['happy_1', 'happy_3', 'happy_4'];
        setExpression(picks[Math.floor(Math.random() * picks.length)], 2.8, false, 'expressive');
      }
    } else if (state.pointerMode === 'mouth') {
      const dptX = (e.clientX - state.downX) / drawScale;
      const dptY = (e.clientY - state.downY) / drawScale;
      state.mouthPullX = Math.max(-120, Math.min(120, dptX * 0.65));
      state.mouthPullY = Math.max(-25, Math.min(145, dptY * 0.72));
      if (state.expr !== 'idle') setExpression('idle', 0, true, 'snappy');
    } else if (state.pointerMode === 'cheekL' || state.pointerMode === 'cheekR') {
      const dptX = (e.clientX - state.downX) / drawScale;
      const dptY = (e.clientY - state.downY) / drawScale;
      state.cheekPullX = Math.max(-90, Math.min(90, dptX * 0.6));
      state.cheekPullY = Math.max(-55, Math.min(55, dptY * 0.5));
      state.blushAlpha = Math.min(0.85, state.blushAlpha + 0.04);
      if (state.expr !== 'idle') setExpression('idle', 0, true, 'snappy');
    } else if (state.pointerMode === 'bg' || state.pointerMode === 'eyeL' || state.pointerMode === 'eyeR') {
      // Desktop rapid drag-shake triggers dizzy when shake isn't disabled!
      if (!prefs.disableShake) {
        if (Math.abs(dx) > 18) state.dragSpeedAcc += dist;
        if (state.dragSpeedAcc > 950) {
          state.dragSpeedAcc = 0;
          setExpression('dizzy', 4.0, false, 'snappy');
          state.pointerMode = 'none';
        }
      }
    }
  });

  function endPointer(e) {
    if (!state.pointerDown) return;
    const elapsed = performance.now() - state.downTime;
    const moved = Math.hypot(e.clientX - state.downX, e.clientY - state.downY);
    const mode = state.pointerMode;
    state.pointerDown = false;
    state.pointerMode = 'none';
    state.patActive = false;
    state.mouthDragging = false;

    if (elapsed < 350 && moved < 22) {
      if (mode === 'eyeL' || mode === 'eyeR') {
        if (mode === 'eyeL') state.pokeL = 1;
        else state.pokeR = 1;
        state.eyeScaleY = 0.72;
        state.blushAlpha = Math.max(state.blushAlpha, 0.75);
        if (!prefs.staticMood) setMood(prefs.mood + 2);
        if (prefs.mood >= 18) setExpression('angry_2', 4.0, false, 'snappy');
        else if (prefs.mood >= 11) setExpression('angry_1', 3.4, false, 'snappy');
        else {
          setExpression('idle', 0, true, 'snappy');
          state.blinkPhase = 0.01;
          showToast('戳到眼睛啦');
        }
      } else if (mode === 'nose') {
        state.eyeScaleY = 0.78;
        state.blushAlpha = Math.max(state.blushAlpha, 0.75);
        if (prefs.mood >= 15) {
          setExpression('angry_1', 3.2, false, 'snappy');
        } else {
          const picks = ['happy_1', 'happy_2', 'happy_3', 'happy_4'];
          setExpression(picks[Math.floor(Math.random() * picks.length)], 3.0, false, 'snappy');
          if (!prefs.staticMood) setMood(prefs.mood - 1);
        }
      } else if (mode === 'bg' && state.expr === 'idle') {
        state.blinkPhase = 0.01;
      }
    }
  }
  canvas.addEventListener('pointerup', endPointer);
  canvas.addEventListener('pointercancel', endPointer);

  // Keyboard shortcuts
  document.addEventListener('keydown', (e) => {
    if (dlg.open) return;
    const exprOrder = ['idle', 'happy_1', 'happy_2', 'happy_3', 'happy_4', 'angry_1', 'angry_2', 'sleep', 'dizzy'];
    if (e.key >= '1' && e.key <= '9') {
      state.idleSeconds = 0;
      const key = exprOrder[Number(e.key) - 1];
      setExpression(key, key === 'idle' || key === 'sleep' ? 0 : 3.6);
    } else if (e.key === ' ') {
      e.preventDefault();
      state.playing = !state.playing;
      updatePlayUI();
    } else if (e.key === 'h' || e.key === 'H') {
      prefs.dockVisible = !prefs.dockVisible;
      savePrefs();
      syncDockUI();
    } else if (e.key === 'm' || e.key === 'M') {
      dlg.showModal();
    } else if (e.key === 's' || e.key === 'S') {
      state.idleSeconds = 0;
      setExpression('dizzy', 4.0);
    } else if (e.key === 'f' || e.key === 'F') {
      btnFullscreen.click();
    }
  });

  // Parametric draw helper: exact 01_idle rounded-ring geometry aligned to 03/05/06 f0 baseline
  function drawRoundedRectRing(c, cx, cy, ow, oh, orx, iw, ih, irx, fgColor) {
    c.beginPath();
    c.roundRect(cx - ow / 2, cy - oh / 2, ow, oh, Math.max(0, orx));
    if (iw > 1 && ih > 1) {
      c.roundRect(cx - iw / 2, cy - ih / 2, iw, ih, Math.max(0, irx));
    }
    c.fillStyle = fgColor;
    c.fill('evenodd');
  }

  function drawIdleClipFrame(c, clip, timeSec, theme) {
    const fg = theme.fg;
    const fi = Math.min(clip.frames.length - 1, Math.floor(Math.max(0, timeSec) * clip.fps));
    const fr = clip.frames[fi];

    // Eyebrows (quadratic curves directly from 01_idle.svg)
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 68;
    c.lineCap = 'round';
    c.beginPath();
    for (const br of fr.b) {
      c.moveTo(br[0], br[1]);
      c.quadraticCurveTo(br[2], br[3], br[4], br[5]);
    }
    c.stroke();
    c.restore();

    // Eyes (even-odd outer/inner rounded rects directly from 01_idle.svg)
    for (const [oIdx, iIdx] of [[0, 1], [2, 3]]) {
      const o = fr.r[oIdx];
      const h = fr.r[iIdx];
      c.beginPath();
      c.roundRect(o[0], o[1], o[2], o[3], Math.max(0, Math.min(o[2] * 0.5, o[3] * 0.5, o[4])));
      if (h[2] > 1 && h[3] > 1) {
        c.roundRect(h[0], h[1], h[2], h[3], Math.max(0, Math.min(h[2] * 0.5, h[3] * 0.5, h[4])));
      }
      c.fillStyle = fg;
      c.fill('evenodd');
    }

    // Cheek blush if mood is happy
    const blush = Math.max(state.blushAlpha, prefs.mood <= 1 ? 0.26 : 0);
    if (blush > 0.01) {
      c.save();
      c.fillStyle = `rgba(${theme.blush}, ${(blush * 0.48).toFixed(3)})`;
      c.beginPath();
      c.ellipse(355, 750, 86, 38, 0, 0, Math.PI * 2);
      c.ellipse(1560, 750, 86, 38, 0, 0, Math.PI * 2);
      c.fill();
      c.restore();
    }

    // Nose, mouth, whiskers share ONE exact rest baseline across drawIdleFace & drawIdleClipFrame.
    c.fillStyle = fg;
    c.fill(NOSE_PATH);
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 30;
    c.lineCap = 'round';
    c.lineJoin = 'round';
    c.beginPath();
    c.moveTo(841.5, 770);
    c.arc(900.5, 770, 59, Math.PI, 0, true);
    c.arc(1018.5, 770, 59, Math.PI, 0, true);
    c.stroke();
    c.restore();
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 23.5;
    c.lineCap = 'round';
    c.beginPath();
    c.moveTo(161.1, 783.1); c.lineTo(230.9, 783.1);
    c.moveTo(161.3, 872.2); c.lineTo(230.7, 854.8);
    c.moveTo(1687.3, 783.1); c.lineTo(1757.3, 783.1);
    c.moveTo(1687.6, 854.8); c.lineTo(1756.9, 872.2);
    c.stroke();
    c.restore();
  }

  function drawIdleFace(c, theme) {
    if (state.idleClipIdx >= 0 && state.idleClipIdx < IDLE_CLIPS.length) {
      drawIdleClipFrame(c, IDLE_CLIPS[state.idleClipIdx], state.idleClipTime, theme);
      return;
    }
    const fg = theme.fg;
    let blinkClose = 0;
    if (state.blinkPhase > 0) {
      blinkClose = state.blinkPhase < 0.5 ? state.blinkPhase * 2 : (1 - state.blinkPhase) * 2;
    }
    const grumpyBrow = prefs.mood > 10 ? Math.min(1, (prefs.mood - 10) / 10) : 0;
    const patDrop = state.patEnergy;

    // Eyebrows locked to exact 01_idle.svg rest (752,129)/(1166,129) so idleClips have 0.0px jump!
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 68;
    c.lineCap = 'round';
    const browLift = patDrop * 12 + grumpyBrow * 22;
    const browTilt = grumpyBrow * 0.42;
    c.save();
    c.translate(752, 129 + browLift);
    c.rotate(browTilt);
    c.beginPath();
    c.moveTo(-39.4, 0);
    c.lineTo(39.4, 0);
    c.stroke();
    c.restore();
    c.save();
    c.translate(1166, 129 + browLift);
    c.rotate(-browTilt);
    c.beginPath();
    c.moveTo(-39.4, 0);
    c.lineTo(39.4, 0);
    c.stroke();
    c.restore();
    c.restore();

    // Eyes locked to exact 01_idle.svg rest: L=(230,248,584,584)->(522,540), R=(1098,248,584,584)->(1390,540)
    const eyes = [
      { cx: 522, cy: 540, side: -1, poke: state.pokeL },
      { cx: 1390, cy: 540, side: 1, poke: state.pokeR },
    ];
    for (const eye of eyes) {
      const localClose = Math.max(
        blinkClose,
        state.winkSide === eye.side ? 0.96 : 0,
        eye.poke > 0.25 ? 0.95 : 0,
        patDrop * 0.85
      );
      const sy = Math.max(0.16, (1 - localClose * 0.84) * state.eyeScaleY);
      const sx = 1 + localClose * 0.14 + (1 - state.eyeScaleY) * 0.12;
      const ow = 584 * sx;
      const oh = 584 * sy;
      const orx = Math.min(ow * 0.5, oh * 0.5, 292 * (1 - localClose * 0.65));
      const holeScale = Math.max(0, 1 - localClose * 1.45);
      const iw = 404 * holeScale * sx;
      const ih = 404 * holeScale * sy;
      const irx = Math.min(iw * 0.5, ih * 0.5);

      const gx = state.gazeX * 24 * (1 - localClose);
      const gy = state.gazeY * 16 * (1 - localClose);
      drawRoundedRectRing(
        c,
        eye.cx + gx * 0.35,
        eye.cy + gy * 0.35,
        ow, oh, orx,
        iw, ih, irx,
        fg
      );
    }

    // Cheek blush (soft oval glow under eyes)
    const blush = Math.max(state.blushAlpha, prefs.mood <= 1 ? 0.26 : 0, state.patEnergy * 0.72);
    if (blush > 0.01) {
      c.save();
      c.fillStyle = `rgba(${theme.blush}, ${(blush * 0.48).toFixed(3)})`;
      c.beginPath();
      c.ellipse(355 + (state.cheekSide < 0 ? state.cheekPullX * 0.5 : 0), 750 + (state.cheekSide < 0 ? state.cheekPullY * 0.5 : 0), 86, 38, 0, 0, Math.PI * 2);
      c.ellipse(1560 + (state.cheekSide > 0 ? state.cheekPullX * 0.5 : 0), 750 + (state.cheekSide > 0 ? state.cheekPullY * 0.5 : 0), 86, 38, 0, 0, Math.PI * 2);
      c.fill();
      c.restore();
    }

    // Nose (exact 01_idle Bezier nose)
    c.fillStyle = fg;
    c.fill(NOSE_PATH);

    // Mouth locked to exact shared baseline (841.5, 770)
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 30;
    c.lineCap = 'round';
    c.lineJoin = 'round';
    const mx = state.mouthPullX;
    const my = state.mouthPullY;
    c.beginPath();
    if (prefs.mood > 13 && Math.abs(my) < 10 && Math.abs(mx) < 10) {
      c.moveTo(855.5, 815);
      c.quadraticCurveTo(959.5, 745, 1063.5, 815);
    } else if (my > 14 || Math.abs(mx) > 12) {
      const lcx = 900.5 + mx * 0.35;
      const rcx = 1018.5 + mx * 0.35;
      const bot = 829 + my;
      c.moveTo(841.5 + mx * 0.15, 770 + my * 0.08);
      c.quadraticCurveTo(lcx, bot, 959.5 + mx * 0.5, 770 + my * 0.32);
      c.quadraticCurveTo(rcx, bot, 1077.5 + mx * 0.15, 770 + my * 0.08);
    } else {
      c.moveTo(841.5, 770);
      c.arc(900.5, 770, 59, Math.PI, 0, true);
      c.arc(1018.5, 770, 59, Math.PI, 0, true);
    }
    c.stroke();
    c.restore();

    // Whiskers locked to exact 01_idle.svg coordinates
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 23.5;
    c.lineCap = 'round';
    const ldx = state.cheekSide < 0 ? state.cheekPullX : 0;
    const ldy = state.cheekSide < 0 ? state.cheekPullY : 0;
    const rdx = state.cheekSide > 0 ? state.cheekPullX : 0;
    const rdy = state.cheekSide > 0 ? state.cheekPullY : 0;
    c.beginPath();
    c.moveTo(161.1 + ldx, 783.1 + ldy); c.lineTo(230.9 + ldx * 0.5, 783.1 + ldy * 0.5);
    c.moveTo(161.3 + ldx, 872.2 + ldy); c.lineTo(230.7 + ldx * 0.5, 854.8 + ldy * 0.5);
    c.moveTo(1687.3 + rdx * 0.5, 783.1 + rdy * 0.5); c.lineTo(1757.3 + rdx, 783.1 + rdy);
    c.moveTo(1687.6 + rdx * 0.5, 854.8 + rdy * 0.5); c.lineTo(1756.9 + rdx, 872.2 + rdy);
    c.stroke();
    c.restore();
  }

  // Exact 08_dizzy Archimedean spirals (CCW, 180° offset) + 1.0 Hz traveling-wave whiskers
  function drawDizzyFace(c, theme) {
    const fg = theme.fg;
    const bg = theme.bg;
    const angL = -state.dizzyTime * 270 * (Math.PI / 180);
    const angR = angL + Math.PI;

    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 74.51;
    c.lineCap = 'round';
    c.save();
    c.translate(751.8, 130.16);
    c.rotate(-10.02 * Math.PI / 180);
    c.beginPath(); c.moveTo(-36.58, 0); c.lineTo(36.58, 0); c.stroke();
    c.restore();
    c.save();
    c.translate(1168.2, 130.16);
    c.rotate(10.02 * Math.PI / 180);
    c.beginPath(); c.moveTo(-36.58, 0); c.lineTo(36.58, 0); c.stroke();
    c.restore();
    c.restore();

    for (const [cx, cy, ang] of [[527.63, 540, angL], [1392.37, 540, angR]]) {
      c.save();
      c.beginPath();
      c.arc(cx, cy, 287.42, 0, Math.PI * 2);
      c.clip();
      c.fillStyle = fg;
      c.fillRect(cx - 295, cy - 295, 590, 590);
      c.translate(cx, cy);
      c.rotate(ang);
      c.strokeStyle = bg;
      c.lineWidth = 58.77;
      c.lineCap = 'round';
      c.lineJoin = 'round';
      c.beginPath();
      c.moveTo(SPIRAL_PTS[0][0], SPIRAL_PTS[0][1]);
      for (let i = 1; i < SPIRAL_PTS.length; i++) {
        c.lineTo(SPIRAL_PTS[i][0], SPIRAL_PTS[i][1]);
      }
      c.stroke();
      c.restore();
    }

    c.fillStyle = fg;
    c.fill(DIZZY_NOSE_PATH);
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 17.49;
    c.lineCap = 'round';
    c.lineJoin = 'round';
    c.beginPath();
    c.moveTo(960, 816.52);
    c.bezierCurveTo(957.31, 876.06, 912.57, 920.8, 865.14, 921.48);
    c.moveTo(960, 816.52);
    c.bezierCurveTo(962.69, 876.06, 1007.43, 920.8, 1054.86, 921.48);
    c.moveTo(908.04, 919.79);
    c.quadraticCurveTo(960, 965, 1011.96, 919.79);
    c.stroke();
    c.restore();

    const ph = state.dizzyTime * Math.PI * 2;
    c.save();
    c.strokeStyle = fg;
    c.lineWidth = 24.89;
    c.lineCap = 'round';
    c.lineJoin = 'round';
    const drawWave = (x0, x1, y0, y1, dir) => {
      c.beginPath();
      for (let i = 0; i <= 20; i++) {
        const u = i / 20;
        const x = x0 + (x1 - x0) * u;
        const baseY = y0 + (y1 - y0) * u;
        const y = baseY + 4.1 * Math.sin(u * 4.2 * Math.PI + dir * ph);
        if (i === 0) c.moveTo(x, y);
        else c.lineTo(x, y);
      }
      c.stroke();
    };
    drawWave(150.96, 241.79, 783.95, 783.95, 1);
    drawWave(150.96, 241.79, 872.0, 855.0, 1);
    drawWave(1678.21, 1769.04, 783.95, 783.95, -1);
    drawWave(1678.21, 1769.04, 855.0, 872.0, -1);
    c.restore();
  }

  function resolveClipFrameIndex(key, timeSec) {
    const clip = COMPILED_CLIPS[key];
    const len = clip.timeline.length;
    const rawIdx = Math.floor(Math.max(0, timeSec) * clip.fps);
    if (key === 'sleep') return rawIdx % len;
    if (prefs.lockEmotions && LOCK_HOLD_RANGE[key]) {
      const [lo, hi] = LOCK_HOLD_RANGE[key];
      if (rawIdx >= hi) {
        const span = Math.max(1, hi - lo);
        return lo + ((rawIdx - lo) % span);
      }
    }
    return Math.min(len - 1, rawIdx);
  }

  function drawClipFace(c, key, timeSec, theme) {
    const clip = COMPILED_CLIPS[key];
    if (!clip) return;
    const ti = resolveClipFrameIndex(key, timeSec);
    const layers = clip.frames[clip.timeline[ti]];
    for (const ly of layers) {
      c.save();
      c.globalAlpha = ly.o;
      if (ly.t === 'p') {
        c.fillStyle = ly.f === '#fdfdfd' ? theme.fg : ly.f;
        c.fill(ly.path, 'evenodd');
      } else {
        c.fillStyle = ly.f;
        c.beginPath();
        c.arc(ly.x, ly.y, ly.r, 0, Math.PI * 2);
        c.fill();
      }
      c.restore();
    }
  }

  function drawExprTo(c, key, timeSec, theme) {
    c.fillStyle = theme.bg;
    c.fillRect(0, 0, viewW, viewH);
    c.save();
    c.translate(offX + state.jiggleX * drawScale, offY + state.jiggleY * drawScale);
    c.scale(drawScale, drawScale);
    if (key === 'idle') drawIdleFace(c, theme);
    else if (key === 'dizzy') drawDizzyFace(c, theme);
    else drawClipFace(c, key, timeSec, theme);
    c.restore();
  }

  function tick(dt) {
    if (!state.playing) return;

    state.clipTime += dt;
    if (state.shakeCooldown > 0) state.shakeCooldown = Math.max(0, state.shakeCooldown - dt);
    state.shakeEnergy = Math.max(0, state.shakeEnergy - dt * 0.62);
    const jDecay = Math.exp(-12 * dt);
    state.shakeTargetX *= jDecay;
    state.shakeTargetY *= jDecay;
    const jRate = 1 - Math.exp(-22 * dt);
    state.jiggleX += (state.shakeTargetX - state.jiggleX) * jRate;
    state.jiggleY += (state.shakeTargetY - state.jiggleY) * jRate;
    if (Math.abs(state.jiggleX) < 0.15) state.jiggleX = 0;
    if (Math.abs(state.jiggleY) < 0.15) state.jiggleY = 0;

    if (state.prevExpr) {
      state.prevClipTime += dt;
      state.fadeProgress = Math.min(1, state.fadeProgress + dt / Math.max(0.01, state.fadeDur));
      if (state.fadeProgress >= 1) state.prevExpr = null;
    }
    if (state.expr === 'dizzy' || state.prevExpr === 'dizzy') state.dizzyTime += dt;

    // Gentle gaze easing (relaxes smoothly back to center during non-idle clips)
    const tx = state.expr === 'idle' ? state.targetGazeX : 0;
    const ty = state.expr === 'idle' ? state.targetGazeY : 0;
    const gzRate = 1 - Math.exp(-8 * dt);
    state.gazeX += (tx - state.gazeX) * gzRate;
    state.gazeY += (ty - state.gazeY) * gzRate;

    // Eye bounce spring
    const springK = 220, damp = 18;
    const accY = (1 - state.eyeScaleY) * springK - state.eyeScaleVel * damp;
    state.eyeScaleVel += accY * dt;
    state.eyeScaleY += state.eyeScaleVel * dt;

    // Mouth elastic return
    if (!state.mouthDragging) {
      state.mouthVelX += (-state.mouthPullX * 190 - state.mouthVelX * 14) * dt;
      state.mouthVelY += (-state.mouthPullY * 190 - state.mouthVelY * 14) * dt;
      state.mouthPullX += state.mouthVelX * dt;
      state.mouthPullY += state.mouthVelY * dt;
      if (Math.abs(state.mouthPullX) < 0.2) state.mouthPullX = 0;
      if (Math.abs(state.mouthPullY) < 0.2) state.mouthPullY = 0;
    }

    // Cheek elastic return
    if (state.pointerMode !== 'cheekL' && state.pointerMode !== 'cheekR') {
      const cr = Math.exp(-10 * dt);
      state.cheekPullX *= cr;
      state.cheekPullY *= cr;
      if (Math.abs(state.cheekPullX) < 0.2 && Math.abs(state.cheekPullY) < 0.2) {
        state.cheekSide = 0;
        state.cheekPullX = 0;
        state.cheekPullY = 0;
      }
    }

    // Poke & blush decay
    state.pokeL = Math.max(0, state.pokeL - dt * 3.8);
    state.pokeR = Math.max(0, state.pokeR - dt * 3.8);
    state.blushAlpha = Math.max(0, state.blushAlpha - dt * 0.45);

    // Head-pat eyelid & mood lift
    if (state.patActive) {
      state.patEnergy = Math.min(1, state.patEnergy + dt * 6);
      state.patMoodTick += dt;
      if (state.patMoodTick >= 0.35 && !prefs.staticMood) {
        state.patMoodTick = 0;
        if (prefs.mood > 0) setMood(prefs.mood - 1);
      }
    } else {
      state.patEnergy = Math.max(0, state.patEnergy - dt * 3.5);
      state.patMoodTick = 0;
    }

    // Idle random blink + occasional authentic 01_idle.svg gaze/brow-raise sub-clips
    if (state.expr === 'idle') {
      const idleBusy = state.pointerDown || state.winkSide !== 0 || state.pokeL > 0 || state.pokeR > 0 || state.mouthDragging || Math.abs(state.mouthPullY) > 1 || Math.abs(state.cheekPullX) > 1 || state.patEnergy > 0.05;
      if (idleBusy && state.idleClipIdx >= 0) {
        state.idleClipIdx = -1;
        state.idleClipTime = 0;
        state.idleClipCooldown = 4.5 + Math.random() * 5.0;
      }
      if (state.idleClipIdx >= 0) {
        const ic = IDLE_CLIPS[state.idleClipIdx];
        state.idleClipTime += dt;
        if (state.idleClipTime >= ic.frames.length / ic.fps) {
          state.idleClipIdx = -1;
          state.idleClipTime = 0;
          state.idleClipCooldown = 5.0 + Math.random() * 6.5;
          state.blinkTimer = 2.6 + Math.random() * 2.8;
        }
      } else {
        if (!idleBusy && IDLE_CLIPS.length > 0 && prefs.mood <= 10 && Math.abs(state.gazeX) < 0.08 && Math.abs(state.gazeY) < 0.08) {
          state.idleClipCooldown -= dt;
          if (state.idleClipCooldown <= 0) {
            state.idleClipIdx = Math.floor(Math.random() * IDLE_CLIPS.length);
            state.idleClipTime = 0;
            state.blinkPhase = 0;
            state.gazeX = 0;
            state.gazeY = 0;
          }
        }
        if (state.idleClipIdx < 0) {
          if (state.blinkPhase > 0) {
            state.blinkPhase += dt * 4.6;
            if (state.blinkPhase >= 1) {
              state.blinkPhase = 0;
              state.eyeScaleY = 0.86;
            }
          } else {
            state.blinkTimer -= dt;
            if (state.blinkTimer <= 0) {
              state.blinkPhase = 0.01;
              state.blinkTimer = 2.4 + Math.random() * 3.4;
            }
          }
        }
      }
    }

    // Expression countdown back to idle (smooth crossfade automatically triggered!)
    if (state.expr !== 'idle' && state.expr !== 'sleep' && state.exprTimer > 0 && !prefs.lockEmotions) {
      state.exprTimer -= dt;
      if (state.exprTimer <= 0) {
        setExpression('idle', 0, true, 'calm');
      }
    }

    // Idle timer -> auto mood drift & auto sleep
    if (state.expr === 'idle' && !state.pointerDown) {
      state.idleSeconds += dt;
      if (!prefs.staticMood && state.idleSeconds > 14) {
        state.moodDriftTick += dt;
        if (state.moodDriftTick > 3.5) {
          state.moodDriftTick = 0;
          if (prefs.mood < 14) setMood(prefs.mood + 1);
        }
      }
      if (prefs.allowSleep && !prefs.lockEmotions && state.idleSeconds > 22) {
        setExpression('sleep', 0, true, 'sleep');
      }
    }
  }

  function render() {
    const theme = currentTheme();
    if (state.prevExpr && state.fadeProgress < 1) {
      const t = state.fadeProgress;
      const e = state.fadeEaseOut
        ? 1 - (1 - t) * (1 - t) * (1 - t)
        : t * t * (3 - 2 * t);
      drawExprTo(ctx, state.prevExpr, state.prevClipTime, theme);
      drawExprTo(transCtx, state.expr, state.clipTime, theme);
      ctx.save();
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.globalAlpha = e;
      ctx.drawImage(transCanvas, 0, 0);
      ctx.restore();
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    } else {
      drawExprTo(ctx, state.expr, state.clipTime, theme);
    }
  }

  let lastTs = performance.now();
  function frame(ts) {
    const dt = Math.min(0.05, Math.max(0.001, (ts - lastTs) / 1000));
    lastTs = ts;
    tick(dt);
    render();
    requestAnimationFrame(frame);
  }

  window.addEventListener('resize', resize);
  resize();
  syncSettingsUI();
  setExpression('idle', 0, true);
  requestAnimationFrame(frame);
})();
