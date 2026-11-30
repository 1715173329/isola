'use strict';

/*
 * Isola WebUI (2.0). Edits Storage Isolation's configuration.json through the
 * root backend bin/sirm.sh, reached only via the KernelSU bridge (ksu.exec).
 * Design and rules: design/DESIGN-DRAFT.md. Every change applies by itself,
 * is verified against the server log, and can be undone.
 */

const MODULE_ID = 'storage_isolation_rule_manager';
let moduleDir = `/data/adb/modules/${MODULE_ID}`;
const MANAGERS = ['com.rifsxd.ksunext', 'me.weishu.kernelsu'];
const CRITICAL = new Set([
  'android', 'com.android.systemui', 'com.android.phone', 'com.android.shell', 'com.android.settings',
  'com.google.android.gms', 'com.google.android.gsf', 'com.android.vending',
  'com.android.providers.media', 'com.android.providers.media.module', 'com.google.android.providers.media.module',
  'com.android.providers.downloads', 'com.android.externalstorage', 'com.android.mtp',
  'com.google.android.documentsui', 'com.android.documentsui',
]);
const TILE_COLORS = ['#17803D', '#3A56C9', '#B0215A', '#B84300', '#5847B8', '#1B6FA0', '#2E7D32', '#1468C7', '#455A64', '#8A4FB8'];
const UNDO_MS = 5000;
const IC = {
  back: 'M15 18l-6-6 6-6',
  search: 'M11 18a7 7 0 1 1 0-14 7 7 0 0 1 0 14zM20 20l-4-4',
  close: 'M6 6l12 12M18 6L6 18',
  tune: 'M4 7h9M17 7h3M15 5v4M4 17h3M11 17h9M9 15v4',
  chev: 'M9 6l6 6-6 6',
  shield: 'M12 3l7 3v5c0 4.6-3 8.2-7 10-4-1.8-7-5.4-7-10V6z',
  check: 'M5 12.5l4.5 4.5L19 7',
  folder: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
  eye: 'M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z',
  eyeOff: 'M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-3.1 4.1M6.5 6.5C3.8 8.3 2 12 2 12s3.6 7 10 7c1.9 0 3.6-.6 5-1.4M9.9 9.9a3 3 0 0 0 4.2 4.2',
  lock: 'M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3',
  photo: 'M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 5M15.5 9.5h.01',
  music: 'M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z',
  download: 'M12 4v11M7 10l5 5 5-5M5 20h14',
  export: 'M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5',
  restart: 'M20 11a8 8 0 1 0-2.3 5.7M20 5v6h-6',
  warn: 'M12 4l9 16H3zM12 10v4M12 17h.01',
  plus: 'M12 5v14M5 12h14',
  layers: 'M12 3l9 5-9 5-9-5zM3 13l9 5 9-5',
  server: 'M4 5h16v6H4zM4 13h16v6H4zM8 8h.01M8 16h.01',
  history: 'M12 8v4l3 2M3.5 12a8.5 8.5 0 1 0 2.5-6M3 4v4h4',
  arrowR: 'M5 12h14M13 6l6 6-6 6',
  trash: 'M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3',
  key: 'M12 3l7 3v5c0 4.6-3 8.2-7 10-4-1.8-7-5.4-7-10V6zM9 12l2 2 4-4',
  tag: 'M4 4h7l9 9-7 7-9-9zM8 8h.01',
};
const BUILT_IN = {
  BUILT_IN_PHOTOS: { title: 'Photos', icon: 'photo' },
  BUILT_IN_MUSIC: { title: 'Music', icon: 'music' },
  BUILT_IN_DOWNLOADS: { title: 'Downloads', icon: 'download' },
};
const PERM = {
  all: ['All files', 'Can open every file in shared storage.'],
  rw: ['Read & write', 'Can read and write shared storage.'],
  read: ['Read', 'Can read shared storage.'],
  media: ['Photos & media', 'Can read photos, videos and audio.'],
  none: ['No storage access', 'Has no storage permission.'],
};
const PROV = [
  ['default', 'Default', 'Follow Storage Isolation'],
  ['on', 'Shared', 'Media Storage and Downloads see the real files'],
  ['off', 'Isolated', 'They see this app’s private storage'],
];
const SORTS = [['name', 'Name'], ['inst', 'Recently installed'], ['upd', 'Recently updated']];

/* ------------------------------------------------------------------ */
/* State                                                               */

const S = {
  phase: 'loading', // loading | ready | missing
  missingText: '',
  status: {},
  cfg: null, // what the user wants (applied in the background)
  disk: null, // { raw, sha, cfg } as last read or written
  raws: new Map(), // canonical JSON -> exact file text seen on disk (byte-exact undo)
  apps: [],
  byPkg: new Map(),
  labels: {},
  icons: {},
  screen: 'list',
  cur: null, // package of the open app page
  dir: '',
  seg: 'choose',
  query: '',
  base: new Set(), // packages shown in the Isolated group (frozen order)
  menu: false,
  sheet: null, // server | prov | editor
  editor: null,
  permInfo: false,
  pill: 'ok',
  pillTimer: null,
  banner: '',
  toast: null,
  toastTimer: null,
  applying: false,
  failure: null,
  loaded: null, // { ok, total, observers } or { unknown: true }
  live: {}, // pkg -> { pids, isolated, at }
  manage: {}, // pkg -> appop mode
  dirs: new Map(), // path|depth -> [{ path, kids }] or 'missing'
  backups: null,
  fresh: [], // packages installed since the user last dismissed them (from the watcher)
  prefs: loadPrefs(),
};

function loadPrefs() {
  const d = { sys: false, sort: 'name', restartApps: true };
  try { return Object.assign(d, JSON.parse(localStorage.getItem('isola.prefs') || '{}')); } catch (_) { return d; }
}
function savePrefs() {
  try { localStorage.setItem('isola.prefs', JSON.stringify(S.prefs)); } catch (_) { /* optional */ }
}

/* ------------------------------------------------------------------ */
/* Bridge                                                              */

let cbSeq = 0;
function exec(command) {
  return new Promise((resolve) => {
    const ksu = window.ksu;
    if (!ksu || typeof ksu.exec !== 'function') {
      resolve({ errno: 127, stdout: '', stderr: 'KernelSU bridge not available' });
      return;
    }
    const name = `__isola_cb_${Date.now()}_${cbSeq++}`;
    window[name] = (errno, stdout, stderr) => {
      delete window[name];
      resolve({ errno: Number(errno), stdout: stdout || '', stderr: stderr || '' });
    };
    try {
      ksu.exec(command, JSON.stringify({}), name);
    } catch (e) {
      delete window[name];
      resolve({ errno: 1, stdout: '', stderr: String(e) });
    }
  });
}
const q = (s) => `'${String(s).replace(/'/g, `'\\''`)}'`;
const sirm = (args) => exec(`sh ${moduleDir}/bin/sirm.sh ${args}`);

function parseKv(text) {
  const out = {};
  for (const line of text.split('\n')) {
    const i = line.indexOf('=');
    if (i <= 0) continue;
    const k = line.slice(0, i);
    if (!/^[A-Z_]+$/.test(k)) continue;
    (out[k] = out[k] || []).push(line.slice(i + 1));
  }
  return out;
}
const kv1 = (kv, k) => (kv[k] ? kv[k][0] : undefined);
function errOf(res, kv) {
  if (kv && kv.ERROR) return kv.ERROR.join('; ');
  if (res.errno !== 0) return (res.stderr || res.stdout || `exit ${res.errno}`).trim();
  return null;
}
async function run(args) {
  const res = await sirm(args);
  const kv = parseKv(res.stdout);
  const err = errOf(res, kv);
  if (err) { const e = new Error(err); e.conflict = kv1(kv, 'CONFLICT') === '1'; throw e; }
  return { kv, out: res.stdout };
}

/* ------------------------------------------------------------------ */
/* Loading                                                             */

async function loadAll() {
  S.phase = S.cfg ? S.phase : 'loading';
  render();
  const ksu = window.ksu;
  if (!ksu || typeof ksu.exec !== 'function') {
    S.phase = 'missing';
    S.missingText = 'Open this page from KernelSU.';
    render();
    return;
  }
  if (typeof ksu.moduleInfo === 'function') {
    try { const info = JSON.parse(ksu.moduleInfo()); if (info && info.moduleDir) moduleDir = info.moduleDir; } catch (_) { /* default */ }
  }
  const [st, rd, ap, na] = await Promise.all([sirm('status'), sirm('read'), sirm('apps'), sirm('new-apps')]);
  S.status = parseKv(st.stdout);
  if (!rd.stdout.startsWith('SHA=')) {
    S.phase = 'missing';
    S.missingText = 'Install it and open it once.';
    render();
    return;
  }
  const nl = rd.stdout.indexOf('\n');
  const raw = rd.stdout.slice(nl + 1);
  let cfg;
  try { cfg = JSON.parse(raw); } catch (e) {
    S.phase = 'missing';
    S.missingText = `Its rule file isn’t valid JSON: ${e.message}`;
    render();
    return;
  }
  S.disk = { raw, sha: rd.stdout.slice(4, nl).trim(), cfg };
  S.raws.set(JSON.stringify(cfg), raw);
  S.cfg = clone(cfg);
  S.banner = '';
  S.failure = null;
  S.apps = parseApps(ap.stdout);
  S.byPkg = new Map(S.apps.map((a) => [a.pkg, a]));
  loadLabels(S.apps.map((a) => a.pkg));
  setFresh(na.stdout);
  settle();
  S.phase = 'ready';
  S.pill = serverRunning() ? 'ok' : 'stopped';
  render();
  checkLoaded();
  startWatcher();
}

/* Re-read apps, rules and new apps without leaving the screen. Skipped while a
 * change is still applying, so nothing pending is lost. */
let refreshing = false;
async function refresh(manual) {
  if (refreshing || S.phase !== 'ready') return;
  const pending = () => S.applying || JSON.stringify(S.cfg) !== JSON.stringify(S.disk.cfg);
  if (pending()) {
    if (manual) { ptr(0); showToast('A change is still applying. Try again in a moment.'); }
    return;
  }
  refreshing = true;
  if (manual) ptrSpin(true);
  let added = 0;
  try {
    const [st, rd, ap, na] = await Promise.all([sirm('status'), sirm('read'), sirm('apps'), sirm('new-apps')]);
    if (pending()) return;
    const kv = parseKv(st.stdout);
    if (Object.keys(kv).length) S.status = kv;
    if (rd.stdout.startsWith('SHA=')) {
      const nl = rd.stdout.indexOf('\n');
      const sha = rd.stdout.slice(4, nl).trim();
      const raw = rd.stdout.slice(nl + 1);
      if (sha !== S.disk.sha) {
        try {
          const cfg = JSON.parse(raw);
          S.disk = { raw, sha, cfg };
          S.raws.set(JSON.stringify(cfg), raw);
          S.cfg = clone(cfg);
          S.banner = '';
          S.loaded = null;
        } catch (_) { /* keep what we have */ }
      }
    }
    const apps = parseApps(ap.stdout);
    if (apps.length) {
      added = apps.filter((a) => !S.byPkg.has(a.pkg)).length;
      S.apps = apps;
      S.byPkg = new Map(apps.map((a) => [a.pkg, a]));
      loadLabels(apps.filter((a) => !S.labels[a.pkg]).map((a) => a.pkg));
    }
    setFresh(na.stdout);
    if (manual) { S.dirs.clear(); S.live = {}; }
    if (S.screen === 'list') settle();
    if (manual) showToast(added ? `${added} new app${added === 1 ? '' : 's'}` : 'Up to date');
  } finally {
    refreshing = false;
    ptrSpin(false);
    render();
    checkLoaded();
  }
}

function setFresh(text) {
  S.fresh = (parseKv(text).NEW || []).filter((p) => S.byPkg.has(p));
}

function startWatcher() {
  if (kv1(S.status, 'NOTIFY') === '1' && !kv1(S.status, 'WATCH_PID')) {
    sirm('watch-start').then((r) => { const kv = parseKv(r.stdout); if (kv.WATCH_PID) S.status.WATCH_PID = kv.WATCH_PID; });
  }
}

async function setNotify(on) {
  S.status.NOTIFY = [on ? '1' : '0'];
  render();
  try {
    const { kv } = await run(`notify ${on ? 'on' : 'off'}`);
    S.status.NOTIFY = kv.NOTIFY || S.status.NOTIFY;
    S.status.WATCH_PID = kv.WATCH_PID || [''];
  } catch (e) {
    S.status.NOTIFY = [on ? '0' : '1'];
    showToast(`Couldn’t change it: ${e.message}`);
  }
  render();
}

function dismissFresh(pkgs) {
  const drop = new Set(pkgs || S.fresh);
  S.fresh = S.fresh.filter((p) => !drop.has(p));
  sirm(`new-apps-clear ${pkgs ? pkgs.map(q).join(' ') : ''}`);
}

function parseApps(text) {
  const out = [];
  for (const line of text.split('\n')) {
    const f = line.split('\t');
    if (f.length < 4 || (f[0] !== 'user' && f[0] !== 'system')) continue;
    out.push({
      pkg: f[1], system: f[0] === 'system', uid: Number(f[2]), shared: f[3] && f[3] !== '-' ? f[3] : null,
      sdk: Number(f[4]) || 0, perms: f[5] && f[5] !== '-' ? f[5] : '',
      inst: toTime(f[6]), upd: toTime(f[7]),
    });
  }
  return out;
}
const toTime = (s) => { const t = s && s !== '-' ? Date.parse(s.replace(' ', 'T')) : NaN; return Number.isFinite(t) ? t : 0; };

function loadLabels(pkgs) {
  const ksu = window.ksu;
  if (!ksu || typeof ksu.getPackagesInfo !== 'function' || !pkgs.length) return;
  for (let i = 0; i < pkgs.length; i += 100) {
    try {
      for (const it of JSON.parse(ksu.getPackagesInfo(JSON.stringify(pkgs.slice(i, i + 100))))) {
        if (it && it.packageName && it.appLabel) S.labels[it.packageName] = it.appLabel;
      }
    } catch (_) { /* labels are optional */ }
  }
}

const iconQueue = new Set();
let iconTimer = null;
function wantIcon(pkg) {
  const ksu = window.ksu;
  if (!ksu || typeof ksu.getPackagesIcons !== 'function' || pkg in S.icons) return;
  iconQueue.add(pkg);
  if (!iconTimer) iconTimer = setTimeout(flushIcons, 30);
}
function flushIcons() {
  iconTimer = null;
  const batch = [...iconQueue].slice(0, 12);
  batch.forEach((p) => iconQueue.delete(p));
  if (!batch.length) return;
  try {
    for (const it of JSON.parse(window.ksu.getPackagesIcons(JSON.stringify(batch), 96))) {
      S.icons[it.packageName] = it.icon || '';
      if (it.icon) document.querySelectorAll(`[data-icon="${CSS.escape(it.packageName)}"]`).forEach((el) => paintIcon(el, it.icon));
    }
  } catch (_) {
    batch.forEach((p) => { S.icons[p] = ''; });
  }
  if (iconQueue.size) iconTimer = setTimeout(flushIcons, 16);
}
// Icons are painted after the HTML is in place, so the list HTML doesn't change
// as icons arrive and an unchanged list is never rebuilt.
function paintIcon(el, src) {
  if (el.classList.contains('icon')) return;
  el.classList.add('icon');
  el.textContent = '';
  const img = document.createElement('img');
  img.alt = '';
  img.src = src;
  el.append(img);
}
const iconObserver = 'IntersectionObserver' in window
  ? new IntersectionObserver((entries) => {
    for (const e of entries) {
      if (e.isIntersecting) { wantIcon(e.target.dataset.icon); iconObserver.unobserve(e.target); }
    }
  }, { rootMargin: '400px' })
  : null;

async function checkLoaded() {
  if (!serverRunning()) return;
  try {
    const { kv } = await run('loaded');
    if (kv1(kv, 'CONFIG_LOADED') === '1' || (kv.BACKEND && kv1(kv, 'SERVER_PID'))) S.loaded = verify(kv, S.disk.cfg);
    // The server's log lines rotated out and sirm.sh has no cache for this server and file.
    else if (kv1(kv, 'CONFIG_LOADED') === 'unknown') S.loaded = { unknown: true };
  } catch (_) { /* best effort */ }
  if (S.sheet === 'server') render();
}

/* ------------------------------------------------------------------ */
/* Model                                                               */

const clone = (v) => JSON.parse(JSON.stringify(v));
const user0 = (cfg) => (cfg && Array.isArray(cfg.packages) ? cfg.packages.filter((r) => r && r.user_id === 0) : []);
const ruleNameOf = (app) => (app.shared ? `shared-${app.shared}` : app.pkg);
const findRule = (cfg, name) => user0(cfg).find((r) => r.package_name === name) || null;
const labelOf = (pkg) => S.labels[pkg] || pkg;
const serverRunning = () => !!kv1(S.status, 'SERVER_PID');
/* Isola Engine (isolad) instead of Storage Isolation's server; sirm.sh says BACKEND=engine. */
const engine = () => kv1(S.status, 'BACKEND') === 'engine';
const engineState = () => kv1(S.status, 'ENGINE_STATE') || 'stopped';
const svc = () => (engine() ? 'engine' : 'server');

function membersOf(name) {
  if (name.startsWith('shared-')) { const id = name.slice(7); return S.apps.filter((a) => a.shared === id); }
  return S.apps.filter((a) => a.pkg === name);
}
function ruleLabel(name) {
  const m = membersOf(name);
  if (m.length === 1) return labelOf(m[0].pkg);
  if (m.length > 1) return m.map((a) => labelOf(a.pkg)).join(' + ');
  return name;
}
function templates(cfg) {
  const list = cfg && Array.isArray(cfg.mount_dirs_templates) ? cfg.mount_dirs_templates : [];
  return list.map((t) => ({
    id: t.id, list: Array.isArray(t.list) ? t.list : [],
    title: (BUILT_IN[t.id] && BUILT_IN[t.id].title) || t.title || t.id,
    icon: (BUILT_IN[t.id] && BUILT_IN[t.id].icon) || 'folder',
  }));
}
function tplIds(rule) {
  const md = rule && rule.mount_dirs;
  return md && (md.flags & 1) && Array.isArray(md.template_ids) ? md.template_ids : [];
}
function customDirs(rule) {
  const md = rule && rule.mount_dirs;
  return md && (md.flags & 2) && Array.isArray(md.custom_dirs) ? md.custom_dirs : [];
}
function setMount(rule, ids, dirs) {
  const md = rule.mount_dirs && typeof rule.mount_dirs === 'object' ? rule.mount_dirs : {};
  md.flags = (ids.length ? 1 : 0) | (dirs.length ? 2 : 0);
  if (ids.length) md.template_ids = ids; else delete md.template_ids;
  if (dirs.length) md.custom_dirs = dirs; else delete md.custom_dirs;
  rule.mount_dirs = md;
}
const observersOf = (cfg, name) => (Array.isArray(cfg.observers) ? cfg.observers.filter((o) => o && o.package_name === name && (o.user_id || 0) === 0) : []);
function overrideOf(cfg, name) {
  const em = cfg.enhanced_mode;
  const list = em && Array.isArray(em.package_override) ? em.package_override : [];
  const o = list.find((x) => x && x.name === name && (x.user_id || 0) === 0);
  if (!o) return 'default';
  return o.app_interaction_fix ? 'off' : 'on';
}
const within = (p, root) => p === root || p.startsWith(`${root}/`);

function folderState(cfg, rule, path) {
  if (within(path, 'Android')) return { k: 'locked', text: 'Always private' };
  const ids = tplIds(rule);
  for (const t of templates(cfg)) {
    if (ids.includes(t.id) && t.list.some((r) => within(path, r))) return { k: 'via', text: `Visible via ${t.title}`, by: t.title };
  }
  const custom = customDirs(rule);
  const anc = custom.find((c) => path.startsWith(`${c}/`));
  if (anc) return { k: 'inherit', text: `Visible with ${anc}`, by: anc };
  if (custom.includes(path)) return { k: 'on', text: 'Visible' };
  const desc = custom.filter((c) => c.startsWith(`${path}/`));
  if (desc.length === 1) return { k: 'partial', text: `${desc[0].slice(path.length + 1)} inside is visible` };
  if (desc.length > 1) return { k: 'partial', text: `${desc.length} folders inside are visible` };
  return { k: 'off', text: 'Hidden' };
}

function seesText(cfg, rule) {
  const t = templates(cfg).filter((x) => tplIds(rule).includes(x.id)).map((x) => x.title);
  const c = customDirs(rule);
  let s = t.join(', ');
  if (c.length) { const cs = c.length === 1 ? c[0] : `${c.length} folders`; s = s ? `${s} + ${cs}` : cs; }
  return s;
}

function permKind(app) {
  if (!app) return 'none';
  if (S.manage[app.pkg] === 'allow' || app.perms.includes('A')) return 'all';
  const p = app.perms;
  if (p.includes('R') && (p.includes('W') || app.sdk < 30)) return 'rw';
  if (p.includes('R')) return 'read';
  if (p.includes('M')) return 'media';
  return 'none';
}

function privRoot(cfg, name) {
  const rule = findRule(cfg, name);
  const pattern = (rule && rule.redirect_target) || cfg.default_target || 'Android/data/%s/sdcard';
  return membersOf(name).map((a) => pattern.replace('%s', a.pkg));
}

/* Rows for the list: one per installed app, plus rules whose app is gone. */
function entries() {
  const cfg = S.cfg;
  const out = [];
  const used = new Set();
  for (const app of S.apps) {
    const name = ruleNameOf(app);
    const rule = findRule(cfg, name);
    if (rule) used.add(name);
    if (app.system && !S.prefs.sys && !(rule && rule.enabled)) continue;
    out.push({ pkg: app.pkg, app, name, rule, on: !!(rule && rule.enabled), label: labelOf(app.pkg) });
  }
  for (const r of user0(cfg)) {
    if (used.has(r.package_name)) continue;
    out.push({ pkg: r.package_name, app: null, name: r.package_name, rule: r, on: !!r.enabled, label: r.package_name, orphan: true });
  }
  return out;
}

function sortEntries(list) {
  const coll = new Intl.Collator(undefined, { sensitivity: 'base', numeric: true });
  const k = S.prefs.sort;
  return list.sort((a, b) => {
    if (!!a.orphan !== !!b.orphan) return a.orphan ? 1 : -1;
    if (k === 'inst' && a.app && b.app && a.app.inst !== b.app.inst) return b.app.inst - a.app.inst;
    if (k === 'upd' && a.app && b.app && a.app.upd !== b.app.upd) return b.app.upd - a.app.upd;
    return coll.compare(a.label, b.label);
  });
}

function settle() {
  S.base = new Set(entries().filter((e) => e.on || e.orphan).map((e) => e.pkg));
}

/* ------------------------------------------------------------------ */
/* Changes, apply, undo                                                */

function change(mutate, msg) {
  if (!S.cfg) return;
  const before = S.cfg;
  const next = clone(before);
  mutate(next);
  if (JSON.stringify(next) === JSON.stringify(before)) return;
  S.cfg = next;
  S.failure = null;
  const later = engine() ? 'exports resume when the engine starts' : 'applies when the server starts';
  showToast(serverRunning() ? msg : `${msg}. Saved; ${later}.`, 'Undo', () => {
    S.cfg = before;
    showToast('Change undone');
    pump();
  }, UNDO_MS);
  pump();
}

function setPill(p) {
  clearTimeout(S.pillTimer);
  S.pill = p;
  if (p === 'applied') S.pillTimer = setTimeout(() => { S.pill = 'ok'; render(); }, 2200);
  render();
}

function changedNames(a, b) {
  const names = new Set();
  const key = (r) => r.package_name;
  const ma = new Map(user0(a).map((r) => [key(r), JSON.stringify(r)]));
  const mb = new Map(user0(b).map((r) => [key(r), JSON.stringify(r)]));
  for (const [k, v] of mb) if (ma.get(k) !== v) names.add(k);
  for (const k of ma.keys()) if (!mb.has(k)) names.add(k);
  const obs = (c) => (Array.isArray(c.observers) ? c.observers : []);
  const oa = new Map(obs(a).map((o) => [o.id, JSON.stringify(o)]));
  for (const o of obs(b)) if (oa.get(o.id) !== JSON.stringify(o)) names.add(o.package_name);
  const ob = new Set(obs(b).map((o) => o.id));
  for (const o of obs(a)) if (!ob.has(o.id)) names.add(o.package_name);
  for (const r of user0(b)) if (overrideOf(a, r.package_name) !== overrideOf(b, r.package_name)) names.add(r.package_name);
  return names;
}

function utf8Base64(str) {
  const bytes = new TextEncoder().encode(str);
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  return { b64: btoa(bin), length: bytes.length };
}

async function writeText(text) {
  const { b64, length } = utf8Base64(text);
  await run('stage-begin');
  for (let i = 0; i < b64.length; i += 60000) await run(`stage-append ${b64.slice(i, i + 60000)}`);
  const { kv } = await run(`apply ${S.disk.sha} ${length}`);
  return kv1(kv, 'NEW_SHA');
}

function verify(kv, cfg) {
  if (kv.BACKEND) return verifyEngine(kv, cfg);
  const added = new Map((kv.ADDED || []).map((v) => { const [k, en] = v.split(' '); return [k, en === 'true']; }));
  const rules = (cfg.packages || []);
  let ok = 0;
  const missing = [];
  for (const r of rules) {
    const k = `${r.user_id}:${r.package_name}`;
    if (added.has(k) && added.get(k) === !!r.enabled) ok += 1; else missing.push(r.package_name);
  }
  return { ok, total: rules.length, missing, observers: (kv.OBSERVER || []).length };
}

/* Engine: "N/M loaded" is active / enabled rules. Every rule in the file must be
 * reported with the same enabled flag; an enabled rule that is not active is a
 * problem unless its app is not installed. */
function verifyEngine(kv, cfg) {
  const recs = new Map((kv.RULE || []).map((v) => { const [k, en, state, reason] = v.split(' '); return [k, { en, state, reason }]; }));
  const loaded = kv1(kv, 'CONFIG_LOADED') === '1';
  let ok = 0;
  let total = 0;
  let absent = 0;
  const missing = [];
  for (const r of cfg.packages || []) {
    const rec = recs.get(`${r.user_id}:${r.package_name}`);
    if (r.enabled) total += 1;
    if (!loaded || !rec || rec.en !== (r.enabled ? '1' : '0')) { missing.push(r.package_name); continue; }
    if (!r.enabled) continue;
    if (rec.state === 'active') ok += 1;
    else if (rec.state === 'not-installed') absent += 1;
    else missing.push(`${r.package_name} (${rec.reason && rec.reason !== '-' ? rec.reason : rec.state})`);
  }
  const rs = kv1(kv, 'RULES_STATE');
  const why = !loaded ? `Rule file not loaded (${rs || 'unknown'})` : missing.length ? `Not active: ${missing.slice(0, 3).join(', ')}${missing.length > 3 ? '…' : ''}` : '';
  return { ok, total, missing, absent, why, engine: true, observers: (kv.OBSERVER || []).length };
}
const loadErr = (L) => L.why || `Server loaded ${L.ok} of ${L.total} rules`;

async function pump() {
  if (S.applying || !S.disk) return;
  S.applying = true;
  let did = false;
  try {
    for (;;) {
      const target = S.cfg;
      const canon = JSON.stringify(target);
      if (canon === JSON.stringify(S.disk.cfg)) break;
      did = true;
      setPill('applying');
      const text = S.raws.get(canon) || canon;
      const before = S.disk.cfg;
      const sha = await writeText(text);
      S.disk = { raw: text, sha, cfg: JSON.parse(text) };
      S.raws.set(canon, text);
      const names = changedNames(before, S.disk.cfg);
      const st = parseKv((await sirm('status')).stdout);
      if (Object.keys(st).length) S.status = st;
      if (!serverRunning()) {
        S.pill = 'stopped';
        // The engine isolates at app start even while isolad is down.
        if (engine() && engineState() === 'stopped' && S.prefs.restartApps) await stopApps(names);
        continue;
      }
      const { kv } = await run(`restart ${(S.disk.cfg.packages || []).length}`);
      S.status.SERVER_PID = [kv1(kv, 'NEW_PID') || ''];
      S.loaded = verify(kv, S.disk.cfg);
      if (S.loaded.missing.length) throw new Error(loadErr(S.loaded));
      if (S.prefs.restartApps) await stopApps(names);
    }
    if (did) {
      if (serverRunning()) setPill('applied'); else setPill('stopped');
      S.live = {};
      if (S.screen === 'app') refreshLive();
    }
  } catch (e) {
    S.failure = e.message;
    if (e.conflict) {
      S.banner = 'conflict';
      S.cfg = clone(S.disk.cfg);
      setPill(serverRunning() ? 'ok' : 'stopped');
      showToast('Rules changed elsewhere. Nothing was overwritten.');
    } else {
      setPill('error');
      showToast(`Couldn’t apply: ${e.message}`, 'Retry', retry, 0);
    }
  } finally {
    S.applying = false;
  }
}

function retry() {
  S.failure = null;
  if (JSON.stringify(S.cfg) === JSON.stringify(S.disk.cfg)) restartServer(true);
  else pump();
}

async function stopApps(names) {
  const pkgs = new Set();
  for (const n of names) membersOf(n).forEach((a) => pkgs.add(a.pkg));
  MANAGERS.forEach((p) => pkgs.delete(p));
  if (pkgs.size) await sirm(`force-stop ${[...pkgs].map(q).join(' ')}`);
}

async function restartServer(quiet) {
  if (S.applying) return;
  S.applying = true;
  const was = serverRunning();
  setPill('applying');
  try {
    const { kv } = await run(`restart ${(S.disk.cfg.packages || []).length}`);
    S.status.SERVER_PID = [kv1(kv, 'NEW_PID') || ''];
    if (kv.BACKEND) { const st = parseKv((await sirm('status')).stdout); if (Object.keys(st).length) S.status = st; }
    S.loaded = verify(kv, S.disk.cfg);
    S.banner = '';
    S.failure = null;
    if (S.loaded.missing.length) throw new Error(loadErr(S.loaded));
    setPill('applied');
    const done = engine() ? (was ? 'Rules reloaded' : 'Engine started') : (was ? 'Server restarted' : 'Server started');
    if (!quiet || !was) showToast(`${done} · ${S.loaded.ok} of ${S.loaded.total} rules loaded`);
    else showToast('Rules applied');
  } catch (e) {
    S.failure = e.message;
    if (engine()) { const st = parseKv((await sirm('status')).stdout); if (Object.keys(st).length) S.status = st; }
    setPill(serverRunning() ? 'error' : 'stopped');
    showToast(e.message, 'Retry', () => restartServer(true), 0);
  } finally {
    S.applying = false;
  }
}

/* ------------------------------------------------------------------ */
/* Rule actions                                                        */

function toggleIso(pkg) {
  const e = entries().find((x) => x.pkg === pkg);
  if (!e) return;
  if (e.orphan) {
    change((c) => {
      c.packages = c.packages.filter((r) => !(r.user_id === 0 && r.package_name === e.name));
      if (Array.isArray(c.observers)) c.observers = c.observers.filter((o) => !(o.package_name === e.name && (o.user_id || 0) === 0));
      const em = c.enhanced_mode;
      if (em && Array.isArray(em.package_override)) em.package_override = em.package_override.filter((o) => !(o.name === e.name && (o.user_id || 0) === 0));
    }, `Rule for ${e.name} removed`);
    return;
  }
  const on = !e.on;
  if (on && S.fresh.includes(e.pkg)) sirm(`new-apps-clear ${q(e.pkg)}`);
  change((c) => {
    if (!Array.isArray(c.packages)) c.packages = [];
    const r = findRule(c, e.name);
    if (r) r.enabled = on;
    else c.packages.push({ mount_dirs: { flags: 0 }, package_name: e.name, enabled: true, user_id: 0 });
  }, on ? `${ruleLabel(e.name)} isolated` : `${ruleLabel(e.name)} sees all storage again`);
}

function curName() {
  const app = S.byPkg.get(S.cur);
  return app ? ruleNameOf(app) : S.cur;
}

function editRule(fn, msg) {
  const name = curName();
  change((c) => { const r = findRule(c, name); if (r) fn(r, c); }, msg);
}

function toggleTpl(id) {
  const cfg = S.cfg;
  const rule = findRule(cfg, curName());
  const t = templates(cfg).find((x) => x.id === id);
  if (!rule || !t) return;
  const on = !tplIds(rule).includes(id);
  const covered = on ? customDirs(rule).filter((p) => t.list.some((r) => within(p, r))) : [];
  const order = templates(cfg).map((x) => x.id);
  editRule((r) => {
    const ids = on ? order.filter((x) => x === id || tplIds(r).includes(x)) : tplIds(r).filter((x) => x !== id);
    setMount(r, ids, customDirs(r).filter((p) => !covered.includes(p)));
  }, `${t.title} ${on ? 'visible' : 'hidden'}${covered.length ? `. ${covered.join(', ')} ${covered.length > 1 ? 'are' : 'is'} now part of it.` : ''}`);
}

function toggleFolder(path) {
  const cfg = S.cfg;
  const rule = findRule(cfg, curName());
  if (!rule) return;
  const fs = folderState(cfg, rule, path);
  if (fs.k === 'locked') { showToast('Android stays private. It holds every app’s own data.'); return; }
  if (fs.k === 'via') { showToast(`${path} comes with ${fs.by}. Turn off ${fs.by} above to hide it.`); return; }
  if (fs.k === 'inherit') { showToast(`${path} is visible because ${fs.by} is. Hide ${fs.by} first.`); return; }
  if (fs.k === 'on') {
    editRule((r) => setMount(r, tplIds(r), customDirs(r).filter((p) => p !== path)), `${path} hidden`);
    return;
  }
  const desc = customDirs(rule).filter((p) => p.startsWith(`${path}/`));
  editRule((r) => setMount(r, tplIds(r), customDirs(r).filter((p) => !desc.includes(p)).concat(path)),
    `${path} visible${desc.length ? `. It replaces ${desc.join(', ')}.` : ''}`);
}

function setProv(v) {
  const name = curName();
  change((c) => {
    if (!c.enhanced_mode || typeof c.enhanced_mode !== 'object') c.enhanced_mode = {};
    const em = c.enhanced_mode;
    const list = Array.isArray(em.package_override) ? em.package_override.filter((o) => !(o && o.name === name && (o.user_id || 0) === 0)) : [];
    if (v !== 'default') list.push({ name, app_interaction_fix: v === 'off', user_id: 0 });
    em.package_override = list;
  }, `System providers: ${PROV.find((p) => p[0] === v)[1]}`);
}

function newId() {
  if (window.crypto && typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (ch) => {
    const r = Math.floor(Math.random() * 16);
    return (ch === 'x' ? r : (r % 4) + 8).toString(16);
  });
}

function addExport(from, to) {
  const name = curName();
  change((c) => {
    if (!Array.isArray(c.observers)) c.observers = [];
    c.observers.push({
      id: newId(), package_name: name, user_id: 0, enabled: true, title: '',
      source: from, target: to, mask: '', allow_child: true, allow_temp: false,
      call_media_scan: true, add_to_downloads: false,
    });
  }, `Export added: ${from}`);
}

function editExport(id, fn, msg) {
  change((c) => { fn(c, (c.observers || []).find((o) => o.id === id)); }, msg);
}

/* ------------------------------------------------------------------ */
/* Async data for sub-screens                                          */

async function getDirs(path, depth) {
  const key = `${path}|${depth}`;
  if (S.dirs.has(key)) return S.dirs.get(key);
  S.dirs.set(key, null);
  let val;
  try {
    const { out, kv } = await run(`dirs ${q(path)} ${depth}`);
    if (kv1(kv, 'MISSING') === '1') val = 'missing';
    else {
      val = out.split('\n').filter((l) => l && !/^[A-Z_]+=/.test(l)).map((l) => {
        const [p, kids] = l.split('\t');
        return { path: p, kids: kids === '1' };
      });
    }
  } catch (_) {
    val = 'missing';
  }
  S.dirs.set(key, val);
  render();
  return val;
}
function dirsNow(path, depth) {
  const key = `${path}|${depth}`;
  if (!S.dirs.has(key)) { getDirs(path, depth); return null; }
  return S.dirs.get(key);
}
function privDirsNow(name, depth) {
  for (const root of privRoot(S.cfg, name)) {
    const d = dirsNow(root, depth);
    if (d === null) return null;
    if (d !== 'missing') return d;
  }
  return [];
}

async function refreshLive() {
  const app = S.byPkg.get(S.cur);
  if (!app) return;
  const name = ruleNameOf(app);
  const pkgs = membersOf(name).map((a) => a.pkg);
  try {
    const { kv } = await run(`mounts ${pkgs.map(q).join(' ')}`);
    const recs = (kv.MOUNT || []).map((v) => v.split(' '));
    // MOUNT=<pkg> <pid> <root> [engine state]: the engine says whether the root is the expected one.
    const iso = (r) => (r[3] ? r[3] === 'isolated' : /\/Android\/data\//.test(r.slice(2).join(' ')));
    S.live[name] = { pids: recs.length, isolated: recs.filter(iso).length };
  } catch (_) {
    S.live[name] = { pids: -1, isolated: 0 };
  }
  try {
    const { kv } = await run(`appinfo ${pkgs.map(q).join(' ')}`);
    for (const v of kv.MANAGE || []) { const [p, m] = v.split(' '); S.manage[p] = m; }
  } catch (_) { /* optional */ }
  render();
}

async function loadBackups() {
  S.backups = 'loading';
  render();
  try {
    const { out } = await run('backups');
    const rows = out.split('\n').filter(Boolean).map((l) => l.split('\t'))
      .sort((a, b) => (backupTime(b[0]) || 0) - (backupTime(a[0]) || 0)).slice(0, 10);
    const list = [];
    let newer = S.disk.cfg;
    for (const [file, , mtime] of rows) {
      let cfg = null;
      try { const r = await run(`show-backup ${q(file)}`); cfg = JSON.parse(r.out); } catch (_) { /* unreadable */ }
      list.push({ file, when: backupTime(file) || Number(mtime) * 1000, diff: cfg ? diffText(cfg, newer) : 'Unreadable' });
      if (cfg) newer = cfg;
    }
    S.backups = list;
  } catch (e) {
    S.backups = [];
  }
  render();
}

// configuration-YYYYMMDD-HHMMSS[-n].json: when the backup was made, i.e. when that change happened.
function backupTime(file) {
  const m = /configuration-(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})/.exec(file);
  return m ? new Date(+m[1], m[2] - 1, +m[3], +m[4], +m[5], +m[6]).getTime() : 0;
}

function diffText(a, b) {
  const out = [];
  const ra = new Map(user0(a).map((r) => [r.package_name, r]));
  const rb = new Map(user0(b).map((r) => [r.package_name, r]));
  for (const [n, r] of rb) {
    const o = ra.get(n);
    if (!o || (!o.enabled && r.enabled)) out.push(`+ ${ruleLabel(n)}`);
    else if (o.enabled && !r.enabled) out.push(`− ${ruleLabel(n)}`);
    else if (JSON.stringify(o) !== JSON.stringify(r)) out.push(`${ruleLabel(n)}: folders`);
  }
  for (const n of ra.keys()) if (!rb.has(n)) out.push(`− ${ruleLabel(n)} rule`);
  const names = new Set([...ra.keys(), ...rb.keys()]);
  for (const o of [...(a.observers || []), ...(b.observers || [])]) if (o && o.package_name) names.add(o.package_name);
  for (const n of names) {
    const xa = observersOf(a, n);
    const xb = observersOf(b, n);
    if (xb.length > xa.length) out.push(`${ruleLabel(n)}: + export`);
    else if (xb.length < xa.length) out.push(`${ruleLabel(n)}: − export`);
    else if (JSON.stringify(xa) !== JSON.stringify(xb)) out.push(`${ruleLabel(n)}: exports`);
    if (overrideOf(a, n) !== overrideOf(b, n)) out.push(`${ruleLabel(n)}: providers`);
  }
  if (!out.length) return 'Settings';
  return out.length > 2 ? `${out.slice(0, 2).join(' · ')} · +${out.length - 2}` : out.join(' · ');
}

async function restoreBackup(file) {
  if (S.applying) return;
  S.applying = true;
  setPill('applying');
  try {
    await run(`restore ${q(file)} ${S.disk.sha}`);
    S.applying = false;
    S.sheet = null;
    await loadAll();
    await restartServer(true);
    showToast('Backup restored. The previous rules were backed up first.');
  } catch (e) {
    S.applying = false;
    if (e.conflict) S.banner = 'conflict';
    setPill('error');
    showToast(`Couldn’t restore: ${e.message}`);
  }
}

/* ------------------------------------------------------------------ */
/* Toast                                                               */

function showToast(msg, action, fn, ms) {
  clearTimeout(S.toastTimer);
  S.toast = { msg, action: action || '', fn: fn || null };
  const life = ms === undefined ? 4000 : ms;
  if (life) S.toastTimer = setTimeout(() => { S.toast = null; render(); }, life);
  render();
}

/* ------------------------------------------------------------------ */
/* Rendering                                                           */

const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const svg = (name, cls = '') => `<svg class="i ${cls}" viewBox="0 0 24 24" aria-hidden="true"><path d="${IC[name] || ''}"></path></svg>`;
const btn = (act, val, cls, inner, extra = '') => `<button type="button" class="${cls}" data-a="${act}" data-v="${esc(val)}" ${extra}>${inner}</button>`;

function colorOf(pkg) {
  let h = 0;
  for (const ch of pkg) h = (h * 31 + ch.charCodeAt(0)) | 0;
  return TILE_COLORS[Math.abs(h) % TILE_COLORS.length];
}
function tile(pkg, label, lg, orphan) {
  const letter = orphan ? '?' : (label.trim().charAt(0) || '?').toUpperCase();
  return `<span class="tile ${lg ? 'lg' : ''}" style="background:${colorOf(pkg)}" data-icon="${orphan ? '' : esc(pkg)}">${esc(letter)}</span>`;
}

const PILLS = {
  ok: ['Running', ''], applying: ['Applying', 'applying'], applied: ['Applied', 'applied'],
  error: ['Not applied · Retry', 'error'], stopped: ['Stopped', 'stopped'], loading: ['Loading', 'loading'],
};
function pillState() {
  if (S.phase === 'loading') return 'loading';
  if (S.pill === 'ok' && !serverRunning()) return 'stopped';
  return S.pill;
}
function pill(sm) {
  const [text, cls] = PILLS[pillState()] || PILLS.ok;
  return `<button type="button" class="pill ${sm ? 'sm' : ''} ${cls}" data-a="pill" aria-label="${engine() ? 'Engine' : 'Server'}: ${esc(text)}"><span class="pdot"></span>${svg('check', 'pchk')}<span>${esc(text)}</span></button>`;
}
const pillShown = () => pillState() !== 'ok';
function isw(on, act, val, label, lg) {
  return `<button type="button" class="isw ${lg ? 'lg' : ''} ${on ? 'on' : ''}" role="switch" aria-checked="${on}" aria-label="${esc(label)}" data-a="${act}" data-v="${esc(val)}"><span class="knob">${on ? svg('shield') : ''}</span></button>`;
}
const sw = (on, act, label, val = '') => `<button type="button" class="sw ${on ? 'on' : ''}" role="switch" aria-checked="${on}" aria-label="${esc(label)}" data-a="${act}" data-v="${esc(val)}"><span class="sw-k"></span></button>`;

let lastScreenKey = '';
let shown = null; // list parts currently in the DOM
let listParts = null; // parts built by the last viewList()
let lastLayer = null;
function renderLayer() {
  const html = viewLayer();
  if (html === lastLayer) return;
  document.getElementById('layer').innerHTML = html;
  lastLayer = html;
}
function render() {
  const root = document.getElementById('app');
  const key = S.phase === 'ready' ? `${S.screen}|${S.cur}|${S.dir}|${S.seg}` : S.phase;
  const sc = root.querySelector('.scroll');
  const keep = sc && key === lastScreenKey ? sc.scrollTop : 0;
  const active = document.activeElement;
  const searchFocused = active && active.id === 'search';
  const caret = searchFocused ? active.selectionStart : 0;
  let html;
  if (S.phase === 'missing') html = viewMissing();
  else if (S.phase === 'loading' || S.screen === 'list') html = viewList();
  else if (S.screen === 'app') html = viewApp();
  else if (S.screen === 'folders') html = viewFolders();
  else if (S.screen === 'export') html = viewExports();
  else html = viewList();
  const enter = key !== lastScreenKey && S.phase === 'ready' && lastScreenKey !== 'loading';
  if (key === lastScreenKey && S.phase === 'ready' && S.screen === 'list' && document.getElementById('search')) {
    // Patch around the search field so focus and IME composition survive, and
    // touch only the parts that changed: rebuilding the whole list is slow.
    let grew = false;
    for (const [sel, k] of [['#slot-right', 'right'], ['#slot-clear', 'clear'], ['.scroll', 'body']]) {
      if (shown && shown[k] === listParts[k]) continue;
      const a = root.querySelector(sel);
      if (a) a.innerHTML = listParts[k];
      if (k === 'body') grew = true;
    }
    shown = listParts;
    const input = document.getElementById('search');
    if (input.value !== S.query) input.value = S.query;
    const mb = root.querySelector('[data-a="menu"]');
    if (mb) mb.setAttribute('aria-expanded', String(S.menu));
    renderLayer();
    if (grew) observeIcons(root);
    return;
  }
  root.innerHTML = html.replace('class="screen"', `class="screen${enter ? ' enter' : ''}"`);
  shown = S.phase === 'ready' && S.screen === 'list' ? listParts : null;
  lastScreenKey = key;
  const sc2 = root.querySelector('.scroll');
  if (sc2 && keep) sc2.scrollTop = keep;
  if (searchFocused) {
    const s = document.getElementById('search');
    if (s) { s.focus(); s.setSelectionRange(caret, caret); }
  }
  renderLayer();
  observeIcons(root);
}

function observeIcons(root) {
  root.querySelectorAll('[data-icon]').forEach((el) => {
    const p = el.dataset.icon;
    if (!p) return;
    if (S.icons[p]) paintIcon(el, S.icons[p]);
    else if (p in S.icons) return;
    else if (iconObserver) iconObserver.observe(el); else wantIcon(p);
  });
}

function viewMissing() {
  return `<div class="screen center">
<svg viewBox="0 0 48 48" aria-hidden="true" style="width:72px;height:72px"><rect x="5" y="5" width="38" height="38" rx="12" class="mk-o"></rect><rect x="21" y="21" width="15" height="15" rx="5" class="mk-i"></rect></svg>
<h2 class="h2" style="margin-top:8px">Storage Isolation not found</h2>
<p class="hint" style="margin:0">${esc(S.missingText)}</p>
${btn('reload', '', 'tonal', `${svg('restart', 's')}Check again`)}
</div>`;
}

function rowHtml(e) {
  let sub = '';
  let subCls = '';
  if (e.orphan) { sub = 'Not installed · rule kept'; subCls = 'dim'; }
  else if (e.on) {
    const s = seesText(S.cfg, e.rule);
    const n = observersOf(S.cfg, e.name).length;
    sub = (s || 'Own storage only') + (n ? ` · ${n} export${n === 1 ? '' : 's'}` : '');
  } else if (e.app && CRITICAL.has(e.pkg)) { sub = 'Core system app'; subCls = 'warn'; }
  else if (e.app && !e.app.system && permKind(e.app) === 'none') { sub = 'No storage permission'; subCls = 'dim'; }
  return `<div class="row ${e.orphan ? 'orphan' : ''}">
${btn('open', e.pkg, 'row-main', `${tile(e.pkg, e.label, false, e.orphan)}<span class="rt"><span class="rn">${esc(e.label)}</span>${sub ? `<span class="rs ${subCls}">${esc(sub)}</span>` : ''}</span>`)}
${isw(e.on, 'iso', e.pkg, `Isolate ${e.label}`)}
</div>`;
}

function viewList() {
  const loading = S.phase === 'loading';
  const qy = S.query.trim().toLowerCase();
  let body = '';
  if (S.banner === 'conflict') {
    body += `<section class="banner warn">${svg('warn')}<div class="rt"><span class="rn">Rules changed elsewhere</span><span class="rs">Nothing was overwritten.</span></div>${btn('reload', '', 'tbtn', 'Reload')}</section>`;
  }
  if (!loading && !serverRunning()) body += stoppedBanner();
  if (!loading && serverRunning()) body += sideBanner();
  if (loading) {
    const w = [['58%', '38%'], ['44%', '52%'], ['66%', '30%'], ['40%', '46%'], ['52%', '34%'], ['48%', '40%']];
    body += `<span class="glabel">Isolated</span><div class="group">${w.map(([a, b]) => `<div class="skr"><span class="skb" style="width:40px;height:40px;border-radius:12px"></span><span style="display:flex;flex-direction:column;gap:8px;flex:1"><span class="skb" style="width:${a};height:14px"></span><span class="skb" style="width:${b};height:10px"></span></span><span class="skb" style="width:56px;height:32px;border-radius:16px"></span></div>`).join('')}</div>`;
  } else if (qy) {
    const res = sortEntries(entries().filter((e) => e.label.toLowerCase().includes(qy) || e.pkg.toLowerCase().includes(qy)));
    body += `<span class="glabel">${res.length === 1 ? '1 app' : `${res.length} apps`}</span>`;
    body += res.length ? `<div class="group">${res.map(rowHtml).join('')}</div>` : `<p class="hint center">No app matches “${esc(S.query.trim())}”.</p>`;
  } else {
    const all = sortEntries(entries());
    const iso = all.filter((e) => S.base.has(e.pkg));
    const isNew = new Set(S.fresh.filter((p) => !S.base.has(p)));
    const fresh = all.filter((e) => isNew.has(e.pkg));
    const rest = all.filter((e) => !S.base.has(e.pkg) && !isNew.has(e.pkg));
    const count = new Set(all.filter((e) => e.on).map((e) => e.name)).size;
    if (fresh.length) body += `<div class="ghead"><span class="glabel">New · ${fresh.length}</span>${btn('dismiss-new', '', 'tbtn', 'Dismiss')}</div><div class="group">${fresh.map(rowHtml).join('')}</div>`;
    if (!count && !iso.length && !fresh.length) body += `<section class="banner acc">${svg('shield')}<div class="rt"><span class="rn">Flip a switch to isolate an app</span></div></section>`;
    if (iso.length) body += `<span class="glabel">Isolated · ${count}</span><div class="group">${iso.map(rowHtml).join('')}</div>`;
    body += `<span class="glabel">Apps</span><div class="group">${rest.map(rowHtml).join('')}</div>`;
  }
  const right = pillShown()
    ? pill(false)
    : btn('server', '', 'ib', svg('server'), `style="margin-right:-12px" aria-label="${engine() ? 'Engine' : 'Server'} and backups"`);
  const clear = S.query ? btn('clearq', '', 'ib sm', svg('close', 's'), 'aria-label="Clear search"') : '';
  listParts = { right, clear, body };
  return `<div class="screen">
<header class="top">
<div class="top-row"><h1 class="h1">Storage isolation</h1><span id="slot-right" style="display:flex;align-items:center;flex:none">${right}</span></div>
<div class="search">${svg('search')}<input id="search" value="${esc(S.query)}" placeholder="Search apps" aria-label="Search apps" autocomplete="off" spellcheck="false">
<span id="slot-clear" style="display:contents">${clear}</span>
${btn('menu', '', 'ib sm', svg('tune', 's'), `aria-label="Filter, sort and refresh" aria-expanded="${S.menu}"`)}</div>
</header>
<main class="scroll">${body}</main>
</div>`;
}

function bar(title, sub) {
  return `<header class="bar">${btn('back', '', 'ib', svg('back'), 'aria-label="Back"')}<span class="bar-t">${title ? `<span class="bar-title">${esc(title)}</span>` : ''}${sub ? `<span class="bar-sub">${esc(sub)}</span>` : ''}</span>${pillShown() ? pill(true) : ''}</header>`;
}

function viewApp() {
  const app = S.byPkg.get(S.cur);
  if (!app) { S.screen = 'list'; return viewList(); }
  const name = ruleNameOf(app);
  const rule = findRule(S.cfg, name);
  const on = !!(rule && rule.enabled);
  const label = labelOf(app.pkg);
  const members = membersOf(name);
  const pk = permKind(app);
  const [permL, permT] = PERM[pk];
  let notes = '';
  if (pk === 'none') notes += `<div class="note info">${svg('warn', 's')}<span>No storage permission. Isolating changes little.</span></div>`;
  if (CRITICAL.has(app.pkg) || (app.system && app.uid < 10000)) notes += `<div class="note warn">${svg('warn', 's')}<span>Core system app. Isolating it may break things.</span></div>`;
  let live = '';
  if (on) {
    const L = S.live[name];
    if (!L) live = 'Checking…';
    else if (L.pids < 0) live = 'Couldn’t check';
    else if (!L.pids) live = 'Applies on next start';
    else if (L.isolated === L.pids) live = `Active in ${L.pids} process${L.pids === 1 ? '' : 'es'}`;
    else live = 'Running unisolated · restart the app';
  }
  const obs = observersOf(S.cfg, name);
  const sees = on ? seesText(S.cfg, rule) : '';
  const prov = PROV.find((p) => p[0] === overrideOf(S.cfg, name));
  return `<div class="screen">${bar('', '')}
<main class="scroll">
<div class="ahead">${tile(app.pkg, label, true)}<div class="rt"><h2 class="h2">${esc(label)}</h2><span class="mono">${esc(app.pkg)}</span></div></div>
<div class="chips">${btn('perm', '', 'chip', `${svg('key', 'xs')}${esc(permL)} · API ${app.sdk || '?'}`, `aria-expanded="${S.permInfo}"`)}${members.length > 1 ? `<span class="chip">Shared rule · ${members.length} apps</span>` : ''}</div>
${S.permInfo ? `<p class="hint">${esc(permT)}</p>` : ''}
${notes}
<section class="hero ${on ? 'on' : ''}">
<div class="hero-top"><span class="hero-t">${on ? 'Isolated' : 'Not isolated'}</span>${isw(on, 'iso', app.pkg, `Isolate ${label}`, true)}</div>
${members.length > 1 ? `<p class="hero-s">Covers ${esc(members.map((m) => labelOf(m.pkg)).join(' and '))}</p>` : ''}
${on ? `<p class="live">${esc(live)}</p>` : ''}
</section>
${on ? `<span class="glabel">Access</span><div class="group">
${btn('go', 'folders', 'row nav', `<span class="ficon acc">${svg('eye', 's')}</span><span class="rt"><span class="rn">Shared folders</span><span class="rs">${esc(sees || 'None')}</span></span>${svg('chev', 'chev')}`)}
${btn('go', 'export', 'row nav', `<span class="ficon">${svg('export', 's')}</span><span class="rt"><span class="rn">Exports</span><span class="rs">${esc(obs.length ? (obs.length === 1 ? `1 · ${obs[0].source}` : `${obs.length} rules`) : 'None')}</span></span>${svg('chev', 'chev')}`)}
${btn('sheet', 'prov', 'row nav', `<span class="ficon">${svg('layers', 's')}</span><span class="rt"><span class="rn">System providers</span><span class="rs">${esc(prov[1])}</span></span>${svg('chev', 'chev')}`)}
</div>` : ''}
</main></div>`;
}

function viewFolders() {
  const app = S.byPkg.get(S.cur);
  if (!app) { S.screen = 'list'; return viewList(); }
  const name = ruleNameOf(app);
  const rule = findRule(S.cfg, name);
  if (!rule || !rule.enabled) { S.screen = 'app'; return viewApp(); }
  let body = '';
  if (S.seg !== 'preview') {
    body += '<span class="glabel">Quick picks</span><div class="tiles">';
    for (const t of templates(S.cfg)) {
      const on = tplIds(rule).includes(t.id);
      body += btn('tpl', t.id, `qt ${on ? 'on' : ''}`, `<span class="qt-ic">${svg(t.icon, 's')}</span><span class="qt-t">${esc(t.title)}</span>`, `aria-pressed="${on}"`);
    }
    body += '</div>';
    body += S.dir
      ? `<nav class="crumbs" aria-label="Folder path">${btn('up', '', 'crumb', 'Real storage')}${svg('chev', 'xs')}<span class="crumb-cur">${esc(S.dir)}</span></nav>`
      : '<span class="glabel">Real storage</span>';
    const list = dirsNow(S.dir, 1);
    if (list === null) body += '<div class="group"><p class="row-msg">Loading…</p></div>';
    else if (list === 'missing' || !list.length) body += '<div class="group"><p class="row-msg">No folders here.</p></div>';
    else {
      body += '<div class="group">';
      for (const d0 of list) {
        const d = { path: S.dir ? `${S.dir}/${d0.path}` : d0.path, kids: d0.kids };
        const fs = folderState(S.cfg, rule, d.path);
        const icon = { on: 'eye', via: 'eye', inherit: 'eye', partial: 'eyeOff', off: 'eyeOff', locked: 'lock' }[fs.k];
        const nm = d.path.split('/').pop();
        const sub = fs.k !== 'on' && fs.k !== 'off' ? `<span class="rs ${fs.k}">${esc(fs.text)}</span>` : '';
        body += `<div class="row fold">${btn('folder', d.path, 'row-main', `<span class="ficon ${fs.k}">${svg(icon, 's')}</span><span class="rt"><span class="rn">${esc(nm)}</span>${sub}</span>`, `aria-label="${esc(`${nm}: ${fs.text}`)}"`)}${d.kids && fs.k !== 'locked' ? btn('drill', d.path, 'ib sm', svg('chev', 'chev'), `aria-label="Open ${esc(nm)}"`) : ''}</div>`;
      }
      body += '</div>';
    }
  } else {
    const real = dirsNow('', 1);
    const priv = privDirsNow(name, 1);
    if (real === null || priv === null) body += '<div class="group" style="margin-top:24px"><p class="row-msg">Loading…</p></div>';
    else {
      const realTop = (real === 'missing' ? [] : real).map((d) => d.path).filter((n) => n !== 'Android');
      const pv = new Map();
      for (const n of realTop) {
        const fs = folderState(S.cfg, rule, n);
        if (fs.k === 'on' || fs.k === 'via') pv.set(n, { tag: 'Real', cls: 'real', sub: '' });
        else if (fs.k === 'partial') {
          const inside = customDirs(rule).filter((x) => x.startsWith(`${n}/`)).map((x) => x.slice(n.length + 1));
          pv.set(n, { tag: 'Mixed', cls: 'mixed', sub: `Real: ${inside.join(', ')}` });
        }
      }
      for (const d of priv) if (!pv.has(d.path) && d.path !== 'Android') pv.set(d.path, { tag: 'Private', cls: 'private', sub: '' });
      const names = [...pv.keys()].sort((a, b) => a.localeCompare(b, undefined, { sensitivity: 'base' }));
      body += `<span class="glabel">${esc(labelOf(app.pkg))} sees</span>`;
      body += names.length
        ? `<div class="group">${names.map((n) => { const p = pv.get(n); return `<div class="row static"><span class="ficon ${p.cls}">${svg('folder', 's')}</span><span class="rt"><span class="rn">${esc(n)}</span>${p.sub ? `<span class="rs">${esc(p.sub)}</span>` : ''}</span><span class="tag ${p.cls}">${p.tag}</span></div>`; }).join('')}</div>`
        : '<div class="group"><p class="row-msg">Nothing yet.</p></div>';
      const hidden = realTop.filter((n) => folderState(S.cfg, rule, n).k === 'off');
      body += `<span class="glabel">Hidden · ${hidden.length} real folders</span><p class="hint" style="margin-top:0;padding:0 12px">${esc(hidden.join(', '))}</p>`;
    }
  }
  return `<div class="screen">${bar('Shared folders', '')}
<div class="tabs" role="tablist">${btn('seg', 'choose', `tab ${S.seg !== 'preview' ? 'on' : ''}`, 'Choose', `role="tab" aria-selected="${S.seg !== 'preview'}"`)}${btn('seg', 'preview', `tab ${S.seg === 'preview' ? 'on' : ''}`, 'Preview', `role="tab" aria-selected="${S.seg === 'preview'}"`)}</div>
<main class="scroll">${body}</main></div>`;
}

function viewExports() {
  const app = S.byPkg.get(S.cur);
  if (!app) { S.screen = 'list'; return viewList(); }
  const name = ruleNameOf(app);
  const obs = observersOf(S.cfg, name);
  let body = `<span class="glabel">Private → real · ${obs.length}</span>`;
  if (obs.length) {
    body += `<div class="group">${obs.map((o) => `<div class="row erow"><div class="ex"><span class="mono">${esc(o.source)}</span><span class="ex-to">${svg('arrowR', 'xs')}<span class="mono">${esc(o.target)}</span></span></div>
${sw(!!o.enabled, 'exp-toggle', `Export ${o.source}`, o.id)}
${btn('exp-del', o.id, 'ib sm', svg('trash', 's'), `aria-label="Delete export ${esc(o.source)}"`)}</div>`).join('')}</div>`;
  } else {
    body += '<p class="hint" style="margin-top:0;padding:0 12px">No exports yet.</p>';
  }
  body += btn('sheet', 'editor', 'tonal wide', `${svg('plus', 's')}New export`);
  return `<div class="screen">${bar('Exports', '')}<main class="scroll">${body}</main></div>`;
}

function viewLayer() {
  let html = '';
  if (S.phase === 'ready') {
    if (S.sheet === 'server') html += viewServer();
    else if (S.sheet === 'prov') html += viewProv();
    else if (S.sheet === 'editor') html += viewEditor();
    if (S.menu) {
      html += `<div class="ovl">${btn('menu', '', 'scrim clear', '', 'aria-label="Close menu"')}<div class="menu" role="menu">
${btn('sys', '', 'mi', `${S.prefs.sys ? svg('check', 'mchk') : '<span class="mchk"></span>'}Show system apps`, `role="menuitemcheckbox" aria-checked="${S.prefs.sys}"`)}
<span class="mlabel">Sort by</span>
${SORTS.map(([k, l]) => btn('sort', k, 'mi', `${S.prefs.sort === k ? svg('check', 'mchk') : '<span class="mchk"></span>'}${l}`, `role="menuitemradio" aria-checked="${S.prefs.sort === k}"`)).join('')}
<span class="msep"></span>
${btn('refresh', '', 'mi', `${svg('restart', 'mchk')}Refresh list`, 'role="menuitem"')}
</div></div>`;
    }
  }
  if (S.toast) {
    html += `<div class="snack" role="status"><span class="snack-t">${esc(S.toast.msg)}</span>${S.toast.action ? btn('toast', '', 'snack-b', esc(S.toast.action)) : ''}</div>`;
  }
  return html;
}

function sheet(label, inner) {
  return `<div class="ovl">${btn('close', '', 'scrim', '', 'aria-label="Close"')}<section class="sheet" role="dialog" aria-label="${esc(label)}"><span class="grab"></span>${inner}</section></div>`;
}

function stoppedBanner() {
  const card = (t, sub, b) => `<section class="banner warn">${svg('warn')}<div class="rt"><span class="rn">${t}</span><span class="rs">${sub}</span></div>${b}</section>`;
  if (!engine()) return card('Server stopped', 'Rules apply when it starts.', btn('start', '', 'tbtn', 'Start'));
  const st = engineState();
  if (st === 'stopped') return card('Engine stopped', 'Isolation applies. Exports are paused.', btn('start', '', 'tbtn', 'Start'));
  if (st === 'refused') return card('Engine refused to start', 'Storage Isolation is still active.', btn('server', '', 'tbtn', 'Details'));
  if (st === 'unsupported') return card('Engine version not supported', 'Update Isola.', btn('server', '', 'tbtn', 'Details'));
  return card('Engine not responding', 'Rules may not apply.', btn('server', '', 'tbtn', 'Details'));
}

// Storage Isolation's own server next to the engine: engine P8 standby, or both running (owner: "加警告").
function sideBanner() {
  if (!engine()) return '';
  const details = btn('server', '', 'tbtn', 'Details');
  if (engineState() === 'standby') return `<section class="banner acc">${svg('shield')}<div class="rt"><span class="rn">Storage Isolation is running</span><span class="rs">Isola Engine has stepped aside until the next reboot. New apps start with normal storage.</span></div>${details}</section>`;
  if (kv1(S.status, 'SI_SERVER_PID')) return `<section class="banner warn">${svg('warn')}<div class="rt"><span class="rn">Storage Isolation is also running</span><span class="rs">Both apply rules when an app starts. Use one.</span></div>${details}</section>`;
  return '';
}

const ROOTS = { magisk: 'Magisk', kernelsu: 'KernelSU', apatch: 'APatch' };
const ZYGISKS = { magisk: 'built-in Zygisk', neozygisk: 'NeoZygisk', 'zygisk-next': 'Zygisk Next', zygisksu: 'ZygiskSU', none: 'no Zygisk' };

function rulesText(pid) {
  const L = S.loaded;
  if (!pid) return 'Not loaded';
  if (!L) return 'Not checked';
  if (L.unknown) return 'Unknown · restart to check';
  return `${L.ok}/${L.total} loaded${L.absent ? ` · ${L.absent} not installed` : ''}`;
}

function viewEngine() {
  const pid = kv1(S.status, 'SERVER_PID');
  const ver = kv1(S.status, 'ENGINE_VERSION');
  const st = engineState();
  const root = kv1(S.status, 'HOST_ROOT');
  const zy = kv1(S.status, 'HOST_ZYGISK');
  const state = { running: `PID ${pid}`, standby: 'standing by', stopped: 'not running', refused: 'refused', unsupported: `unsupported API ${kv1(S.status, 'ENGINE_API') || '?'}` }[st] || 'not responding';
  const host = root ? `${ROOTS[root] || root} · ${ZYGISKS[zy] || zy || '?'}` : '';
  const detail = kv1(S.status, 'ENGINE_DETAIL');
  let hint = S.failure || '';
  const pending = kv1(S.status, 'ENGINE_PENDING');
  if (!hint && (pending === 'disable' || pending === 'remove')) hint = 'Engine turns off at reboot.';
  else if (!hint && st === 'running' && kv1(S.status, 'SI_SERVER_PID')) hint = 'Storage Isolation is also running. Both apply rules when an app starts; use one.';
  else if (!hint && st === 'standby') hint = "Isola Engine has stepped aside until the next reboot. To use it, turn off Storage Isolation's root in your root manager or uninstall it, then reboot.";
  else if (!hint && st === 'refused') hint = `Storage Isolation is active${detail ? `: ${detail}` : ''}`;
  else if (!hint && st === 'error' && detail) hint = detail;
  else if (!hint && zy === 'none') hint = 'No Zygisk: nothing is isolated.';
  else if (!hint && kv1(S.status, 'HOST_DENYLIST') === 'enforced') hint = 'DenyList is on: listed apps aren’t isolated.';
  const action = pid ? 'Reload rules' : 'Start engine';
  return `<div class="card">
<div class="kv"><span class="kv-k">Engine</span><span class="kv-v">${esc(`${ver ? `v${ver}` : '?'} · ${state}`)}</span></div>
${host ? `<div class="kv"><span class="kv-k">Host</span><span class="kv-v">${esc(host)}</span></div>` : ''}
<div class="kv"><span class="kv-k">Rules</span><span class="kv-v">${esc(rulesText(pid))}</span></div>
${hint ? `<p class="hint amber" style="margin:0">${esc(hint)}</p>` : ''}
${btn('start', '', 'tonal wide', `${svg('restart', 's')}${action}`, `style="margin-top:4px" ${S.applying || st === 'unsupported' ? 'disabled' : ''}`)}
</div>
<span class="glabel">Protections</span>
<div class="group"><div class="row static"><span class="ficon acc">${svg('check', 's')}</span><span class="rt"><span class="rn">Always on</span><span class="rs wrap">Isolated at launch · Remount repair · Locked until unlock</span></span></div></div>`;
}

function viewServer() {
  const pid = kv1(S.status, 'SERVER_PID');
  const ver = kv1(S.status, 'SERVER_VERSION');
  const em = kv1(S.status, 'ZYGISK_MODULE') === '1';
  const zv = kv1(S.status, 'ZYGISK_VERSION');
  const rules = rulesText(pid);
  let backups = '';
  if (!Array.isArray(S.backups)) backups = '<div class="group"><p class="row-msg">Loading…</p></div>';
  else if (!S.backups.length) backups = '<div class="group"><p class="row-msg">No backups yet.</p></div>';
  else {
    const fmt = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' });
    backups = `<div class="group">${S.backups.map((b) => `<div class="row static" style="padding-right:4px"><span class="ficon">${svg('history', 's')}</span><span class="rt"><span class="rn">${esc(fmt.format(new Date(b.when)))}</span><span class="rs">${esc(b.diff)}</span></span>${btn('restore', b.file, 'tbtn', 'Restore')}</div>`).join('')}</div>`;
  }
  const name = engine() ? 'Engine' : 'Server';
  return sheet(name, `<div class="sv-head"><h2 class="h2">${name}</h2>${pillShown() ? pill(true) : ''}</div>
${engine() ? viewEngine() : `<div class="card">
<div class="kv"><span class="kv-k">Mode</span><span class="kv-v">${esc(em ? `Enhanced${zv ? ` · ${zv}` : ''}` : 'Limited')}</span></div>
<div class="kv"><span class="kv-k">Core service</span><span class="kv-v">${esc(`${ver ? `v${ver}` : '?'} · ${pid ? `PID ${pid}` : 'not running'}`)}</span></div>
<div class="kv"><span class="kv-k">Rules</span><span class="kv-v">${esc(rules)}</span></div>
${S.failure ? `<p class="hint amber" style="margin:0">${esc(S.failure)}</p>` : ''}
${btn('start', '', 'tonal wide', `${svg('restart', 's')}${pid ? 'Restart server' : 'Start server'}`, `style="margin-top:4px" ${S.applying ? 'disabled' : ''}`)}
</div>
<span class="glabel">Protections</span>
<div class="group"><div class="row static"><span class="ficon acc">${svg('check', 's')}</span><span class="rt"><span class="rn">Always on</span><span class="rs wrap">Early start · Remount block · Preemption</span></span></div></div>`}
<span class="glabel">Settings</span>
<div class="group">
<div class="row static"><span class="rt"><span class="rn">Ask about new apps</span><span class="rs wrap">${esc(notifyText())}</span></span>${sw(kv1(S.status, 'NOTIFY') === '1', 'notify', 'Ask about new apps')}</div>
<div class="row static"><span class="rt"><span class="rn">Show system apps</span></span>${sw(S.prefs.sys, 'sys', 'Show system apps')}</div>
<div class="row static"><span class="rt"><span class="rn">Restart apps after a change</span></span>${sw(S.prefs.restartApps, 'restartapps', 'Restart apps after a change')}</div>
</div>
<span class="glabel">Backups</span>
${backups}
<p class="foot">Made before every change · newest 30 kept</p>`);
}

function notifyText() {
  if (kv1(S.status, 'NOTIFY') !== '1') return 'Off';
  return kv1(S.status, 'WATCH_PID') ? 'A notification when an app is installed' : 'Starting…';
}

function viewProv() {
  const cur = overrideOf(S.cfg, curName());
  return sheet('System providers', `<h2 class="h2" style="padding:0 4px 8px">System providers</h2>
<div class="group" role="radiogroup" aria-label="System providers">${PROV.map(([k, l, s]) => btn('prov', k, 'row opt-r', `<span class="rt"><span class="rn">${esc(l)}</span><span class="rs wrap">${esc(s)}</span></span>${cur === k ? svg('check', 'mchk') : '<span class="mchk"></span>'}`, `role="radio" aria-checked="${cur === k}"`)).join('')}</div>`);
}

function viewEditor() {
  const ed = S.editor;
  const name = curName();
  const rule = findRule(S.cfg, name);
  const opts = (list, sel, act) => {
    if (list === null) return '<div class="opts"><p class="row-msg">Loading…</p></div>';
    if (!list.length) return '<div class="opts"><p class="row-msg">No folders.</p></div>';
    return `<div class="opts">${list.map((p) => btn(act, p, `opt ${sel === p ? 'on' : ''}`, `${svg('folder', 's')}<span class="mono">${esc(p)}</span>`)).join('')}</div>`;
  };
  let fromList = null;
  let toList = null;
  if (ed.pick === 'from') { const d = privDirsNow(name, 2); fromList = d === null ? null : d.map((x) => x.path).filter((p) => !within(p, 'Android')); }
  if (ed.pick === 'to') { const d = dirsNow('', 2); toList = d === null ? null : (d === 'missing' ? [] : d.map((x) => x.path).filter((p) => !within(p, 'Android'))); }
  const toK = ed.to && rule ? folderState(S.cfg, rule, ed.to).k : '';
  const visible = toK === 'on' || toK === 'via' || toK === 'inherit';
  const dup = !!ed.from && observersOf(S.cfg, name).some((o) => o.source === ed.from);
  return sheet('New export', `<h2 class="h2" style="padding:0 4px 8px">New export</h2>
${btn('pick', 'from', `field ${ed.from ? '' : 'empty'} ${ed.pick === 'from' ? 'open' : ''}`, `<span class="ex-l">From (private)</span><span class="fv">${esc(ed.from || 'Choose a folder')}</span>`, `aria-expanded="${ed.pick === 'from'}"`)}
${ed.pick === 'from' ? opts(fromList, ed.from, 'pick-from') : ''}
${btn('pick', 'to', `field ${ed.to ? '' : 'empty'} ${ed.pick === 'to' ? 'open' : ''}`, `<span class="ex-l">To (real)</span><span class="fv">${esc(ed.to || 'Choose a folder')}</span>`, `aria-expanded="${ed.pick === 'to'}"`)}
${ed.pick === 'to' ? opts(toList, ed.to, 'pick-to') : ''}
${dup ? `<p class="hint amber">${esc(ed.from)} is already exported.</p>` : visible ? `<p class="hint amber">${esc(ruleLabel(name))} already sees the real ${esc(ed.to)}. Not needed.</p>` : ''}
<div class="acts">${btn('close', '', 'tonal', 'Cancel')}${btn('save-export', '', 'fbtn', 'Save', ed.from && ed.to && !dup ? '' : 'disabled')}</div>`);
}

/* ------------------------------------------------------------------ */
/* Navigation and events                                               */

function go(screen, extra) {
  Object.assign(S, { screen, menu: false, sheet: null }, extra || {});
  history.pushState({ screen: S.screen, cur: S.cur, dir: S.dir, seg: S.seg }, '');
  render();
}
function back() {
  if (S.sheet || S.menu) { S.sheet = null; S.menu = false; render(); return; }
  history.back();
}
window.addEventListener('popstate', (ev) => {
  const st = ev.state || { screen: 'list' };
  if (S.sheet || S.menu) { S.sheet = null; S.menu = false; }
  if (st.screen === 'list') settle();
  Object.assign(S, { screen: st.screen, cur: st.cur || S.cur, dir: st.dir || '', seg: st.seg || 'choose' });
  render();
  if (S.screen === 'app') refreshLive();
});

function openServer() {
  S.sheet = 'server';
  S.menu = false;
  loadBackups();
  checkLoaded();
}

const ACT = {
  reload: () => { S.dirs.clear(); S.backups = null; loadAll(); },
  server: () => openServer(),
  pill: () => { if (pillState() === 'error') retry(); else openServer(); },
  start: () => restartServer(false),
  menu: () => { S.menu = !S.menu; render(); },
  sys: () => { S.prefs.sys = !S.prefs.sys; savePrefs(); settle(); render(); },
  restartapps: () => { S.prefs.restartApps = !S.prefs.restartApps; savePrefs(); render(); },
  sort: (v) => { S.prefs.sort = v; S.menu = false; savePrefs(); render(); },
  refresh: () => { S.menu = false; render(); refresh(true); },
  notify: () => setNotify(kv1(S.status, 'NOTIFY') !== '1'),
  'dismiss-new': () => { dismissFresh(); settle(); render(); },
  clearq: () => { S.query = ''; settle(); render(); },
  iso: (v) => toggleIso(v),
  open: (v) => {
    if (!S.byPkg.has(v)) { showToast('This app isn’t installed. Turn its switch off to remove the rule.'); return; }
    S.permInfo = false;
    go('app', { cur: v });
    refreshLive();
  },
  back: () => back(),
  perm: () => { S.permInfo = !S.permInfo; render(); },
  go: (v) => go(v, { dir: '', seg: 'choose' }),
  sheet: (v) => {
    S.sheet = v;
    if (v === 'editor') S.editor = { from: '', to: '', pick: 'from' };
    render();
  },
  close: () => { S.sheet = null; render(); },
  seg: (v) => { S.seg = v; render(); },
  tpl: (v) => toggleTpl(v),
  folder: (v) => toggleFolder(v),
  drill: (v) => go('folders', { dir: v }),
  up: () => back(),
  prov: (v) => { S.sheet = null; if (v !== overrideOf(S.cfg, curName())) setProv(v); else render(); },
  'exp-toggle': (v) => {
    const o = observersOf(S.cfg, curName()).find((x) => x.id === v);
    if (o) editExport(v, (c, x) => { x.enabled = !x.enabled; }, `Export ${o.enabled ? 'off' : 'on'}: ${o.source}`);
  },
  'exp-del': (v) => {
    const o = observersOf(S.cfg, curName()).find((x) => x.id === v);
    if (o) change((c) => { c.observers = c.observers.filter((x) => x.id !== v); }, `Export removed: ${o.source}`);
  },
  pick: (v) => { S.editor.pick = S.editor.pick === v ? '' : v; render(); },
  'pick-from': (v) => { S.editor.from = v; if (!S.editor.to) S.editor.to = v; S.editor.pick = ''; render(); },
  'pick-to': (v) => { S.editor.to = v; S.editor.pick = ''; render(); },
  'save-export': () => { const e = S.editor; S.sheet = null; S.editor = null; addExport(e.from, e.to); },
  restore: (v) => restoreBackup(v),
  toast: () => { const t = S.toast; S.toast = null; clearTimeout(S.toastTimer); render(); if (t && t.fn) t.fn(); },
};

document.addEventListener('click', (ev) => {
  const el = ev.target.closest('[data-a]');
  if (!el || el.disabled) return;
  const fn = ACT[el.dataset.a];
  if (fn) fn(el.dataset.v || '', el);
});
let composing = false;
document.addEventListener('compositionstart', () => { composing = true; });
document.addEventListener('compositionend', (ev) => {
  composing = false;
  if (ev.target.id === 'search') { S.query = ev.target.value; render(); }
});
document.addEventListener('input', (ev) => {
  if (ev.target.id !== 'search' || composing) return;
  const was = S.query;
  S.query = ev.target.value;
  if (!S.query && was) settle();
  render();
});
document.addEventListener('keydown', (ev) => {
  if (ev.key === 'Escape' && (S.sheet || S.menu)) { S.sheet = null; S.menu = false; render(); }
});

/* Pull down at the top of the list to refresh. */
const PULL = 64;
let pull = null;
function ptr(d) {
  const el = document.getElementById('ptr');
  if (!el) return;
  el.classList.toggle('ready', d >= PULL);
  el.style.opacity = String(Math.min(1, d / PULL));
  el.style.transform = `translate(-50%, ${d - 40}px) rotate(${d * 4}deg)`;
}
function ptrSpin(on) {
  const el = document.getElementById('ptr');
  if (!el) return;
  el.classList.toggle('spin', on);
  if (on) { el.style.opacity = '1'; el.style.transform = 'translate(-50%, 24px)'; } else ptr(0);
}
document.addEventListener('touchstart', (ev) => {
  pull = null;
  if (S.phase !== 'ready' || S.screen !== 'list' || S.sheet || S.menu || refreshing || ev.touches.length !== 1) return;
  const sc = ev.target.closest('.scroll');
  if (sc && sc.scrollTop <= 0) pull = { y: ev.touches[0].clientY, d: 0 };
}, { passive: true });
document.addEventListener('touchmove', (ev) => {
  if (!pull) return;
  const dy = ev.touches[0].clientY - pull.y;
  if (dy <= 0) { if (pull.d) ptr(0); pull = null; return; }
  ev.preventDefault();
  pull.d = Math.min(dy * 0.5, PULL * 1.5);
  ptr(pull.d);
}, { passive: false });
document.addEventListener('touchend', () => {
  if (!pull) return;
  const d = pull.d;
  pull = null;
  if (d >= PULL) refresh(true); else ptr(0);
});
document.addEventListener('touchcancel', () => { if (pull) { pull = null; ptr(0); } });

/* Coming back to the page (for example after installing an app): refresh quietly. */
let hiddenAt = 0;
document.addEventListener('visibilitychange', () => {
  if (document.hidden) hiddenAt = Date.now();
  else if (hiddenAt && Date.now() - hiddenAt > 1500) refresh(false);
});

history.replaceState({ screen: 'list' }, '');
render();
loadAll();
