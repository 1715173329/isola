// Fake KernelSU bridge + sirm.sh for desktop testing (dev/index.html). Fictional data only.
// Backend: Storage Isolation by default; `#engine` (running), `#engine=stopped`,
// `#engine=refused` or `#engine=unsupported` in the URL fakes Isola Engine instead.
// `#engine=pending` is a running engine 0.2.0 whose module turns off at reboot.
// `#engine=both` is a running engine with Storage Isolation's own server up too;
// `#engine=standby` is engine P8, stepped aside while that server runs.
// `#loaded=unknown` fakes a rotated logcat with no cache (Rules: Unknown until a restart);
// `#loaded=cache` answers from sirm.sh's cache.
(() => {
  const hash = new URLSearchParams(location.hash.slice(1));
  const fs = { config: window.__SAMPLE__, stageB64: '', backups: [], pid: 4242, notify: '1', watch: '777', fresh: ['org.example.notes'],
    engine: hash.has('engine') ? (hash.get('engine') || 'running') : null, loaded: hash.get('loaded') || 'logcat' };
  if (fs.engine === 'pending') { fs.engine = 'running'; fs.pending = 'disable'; }
  if (fs.engine === 'both') { fs.engine = 'running'; fs.siPid = 2345; }
  if (fs.engine === 'standby') { fs.engine = 'running'; fs.siPid = 2345; fs.standby = true; }
  if (fs.engine && fs.engine !== 'running') fs.pid = 0;
  const apps = [
    ['user', 'com.tencent.mm', 10391, '-', 'WeChat', 35, 'RM'], ['user', 'com.quark.clouddrive', 10370, '-', 'Quark', 30, 'RWM'],
    ['user', 'com.qianyan.eudic', 10380, 'com.eusoft', 'Eudic', 34, 'R'], ['user', 'com.eusoft.dict', 10381, 'com.eusoft', 'Eudic Dictionary', 34, 'R'],
    ['user', 'com.alicloud.databox', 10363, '-', 'Aliyun Drive', 33, 'RW'], ['user', 'tv.danmaku.bili', 10390, '-', 'bilibili', 35, 'M'],
    ['user', 'com.tencent.mobileqq', 10392, '-', 'QQ', 34, 'RW'], ['user', 'org.telegram.messenger', 10399, '-', 'Telegram', 35, 'M'],
    ['user', 'pl.solidexplorer2', 10401, '-', 'Solid Explorer', 35, 'A'], ['user', 'org.example.notes', 10410, '-', 'Notes', 36, 'RW'],
    ['system', 'com.android.settings', 1000, 'android.uid.system', 'Settings', 37, ''], ['system', 'com.google.android.gms', 10140, '-', 'Google Play services', 36, 'RM'],
  ];
  const real = ['Alarms', 'Android', 'Audiobooks', 'Books', 'DCIM', 'DCIM/Camera', 'Documents', 'Documents/Eudic', 'Download', 'Download/Quark',
    'Download/WeiXin', 'Movies', 'Music', 'Notifications', 'Pictures', 'Pictures/Screenshots', 'Pictures/WeiXin', 'Podcasts', 'Recordings', 'Ringtones'];
  const priv = {
    'com.tencent.mm': ['Download', 'Download/WeiXin', 'Movies', 'Movies/WeiXin', 'tencent', 'tencent/MicroMsg'],
    'com.quark.clouddrive': ['Download', 'Download/Quark', 'Quark', 'Quark/cache'],
  };
  const sha = (s) => { let h = 0; for (const c of s) h = (h * 31 + c.charCodeAt(0)) | 0; return (h >>> 0).toString(16); };
  function listDirs(paths, rel, depth) {
    const pre = rel ? `${rel}/` : '';
    const under = paths.filter((p) => p.startsWith(pre)).map((p) => p.slice(pre.length));
    return under.filter((p) => p.split('/').length <= depth)
      .map((p) => `${p}\t${under.some((x) => x.startsWith(`${p}/`)) ? 1 : 0}`).sort().join('\n');
  }
  function dirs(rel, depth) {
    const m = rel.match(/^Android\/data\/([^/]+)\/sdcard(?:\/(.*))?$/);
    if (m) return priv[m[1]] ? listDirs(priv[m[1]], m[2] || '', depth) : 'MISSING=1';
    if (rel && !real.includes(rel)) return 'MISSING=1';
    return listDirs(real, rel, depth);
  }
  function serverLog() {
    const c = JSON.parse(fs.config);
    return [
      'CONFIG_LOADED=1',
      ...c.packages.map((p) => `ADDED=${p.user_id}:${p.package_name} ${p.enabled}`),
      ...(c.observers || []).map((o) => `OBSERVER=${o.user_id}:${o.package_name} ${o.source}`),
    ].join('\n');
  }
  // Isola Engine: what isolad would report for the current file (sirm.sh keys).
  function engineRecs() {
    const installed = (name) => apps.some((x) => x[1] === name || (name.startsWith('shared-') && x[3] === name.slice(7)));
    return JSON.parse(fs.config).packages.map((p) => {
      const state = !p.enabled ? 'disabled' : p.user_id !== 0 ? 'unsupported' : installed(p.package_name) ? 'active' : 'not-installed';
      return [`${p.user_id}:${p.package_name}`, p.enabled ? 1 : 0, state, state === 'unsupported' ? 'only-user-0' : '-'];
    });
  }
  function engineLog() {
    const c = JSON.parse(fs.config);
    const recs = engineRecs();
    const active = new Set(recs.filter((r) => r[2] === 'active').map((r) => r[0]));
    const obs = (c.observers || []).filter((o) => o.enabled && active.has(`${o.user_id}:${o.package_name}`));
    return [
      ...engineSummary(), 'CONFIG_LOADED=1',
      ...recs.flatMap((r) => [`RULE=${r.join(' ')}`, ...(r[2] === 'active' ? [`ADDED=${r[0]} true`] : [])]),
      ...obs.map((o) => `OBSERVER=${o.user_id}:${o.package_name} ${encodeURI(o.source)}`),
    ].join('\n');
  }
  function engineSummary() {
    const c = JSON.parse(fs.config);
    const en = c.packages.filter((p) => p.enabled);
    return [`SERVER_PID=${fs.pid || ''}`, 'RULES_STATE=ok', `RULES_TOTAL=${c.packages.length}`, `RULES_ENABLED=${en.length}`,
      `RULES_ACTIVE=${engineRecs().filter((r) => r[2] === 'active').length}`, 'HOST_ROOT=kernelsu', 'HOST_ZYGISK=neozygisk', 'HOST_DENYLIST=-'];
  }
  function engineStatus() {
    const head = `CONFIG_EXISTS=1\nCONFIG_SHA=${sha(fs.config)}\nBACKEND=engine\n`;
    const tail = `SDK=37\nNOTIFY=${fs.notify}\nWATCH_PID=${fs.watch}\n`;
    if (fs.engine === 'unsupported') return `${head}ENGINE_STATE=unsupported\nENGINE_API=2\nENGINE_VERSION=0.9.0\nSERVER_PID=\n${tail}`;
    const ver = 'ENGINE_API=1\nENGINE_VERSION=0.1.0\n';
    if (fs.engine === 'stopped') return `${head}${ver}ENGINE_STATE=stopped\nSERVER_PID=\n${tail}`;
    if (fs.engine === 'refused') return `${head}${ver}ENGINE_STATE=refused\nENGINE_DETAIL=module zygisk-storage-isolation\nSERVER_PID=\n${tail}`;
    const state = fs.standby ? 'ENGINE_STATE=standby\nENGINE_REASON=storage-isolation-running\nENGINE_DETAIL=server pid 2345' : 'ENGINE_STATE=running';
    return `${head}${ver}${state}\n${engineSummary().join('\n')}\n${fs.pending ? `ENGINE_PENDING=${fs.pending}\n` : ''}SI_SERVER_PID=${fs.siPid || ''}\n${tail}`;
  }
  function engineRun(c, args) {
    switch (c) {
      case 'status': return engineStatus();
      case 'loaded': return fs.engine === 'running' ? `BACKEND=engine\n${engineLog()}\n` : 'BACKEND=engine\nSERVER_PID=\n';
      case 'restart': {
        if (fs.engine === 'unsupported') return 'BACKEND=engine\nERROR=Isola Engine API 2 is not supported by this Isola\n';
        if (fs.engine === 'refused') return 'BACKEND=engine\nOLD_PID=\nERROR=Isola Engine refused to start: module zygisk-storage-isolation\n';
        const old = fs.pid;
        if (fs.engine === 'stopped') { fs.engine = 'running'; fs.pid = 5150; }
        return `BACKEND=engine\nOLD_PID=${old || ''}\nNEW_PID=${fs.pid}\n${engineLog()}\nOK=1\n`;
      }
      case 'mounts': return args.flatMap((p) => (p === 'com.tencent.mm' ? [`MOUNT=${p} 999 /0/Android/data/${p}/sdcard isolated`, `MOUNT=${p} 1001 /0/Android/data/${p}/sdcard isolated`] : [])).join('\n') + '\n';
      default: return null;
    }
  }
  function run(cmd) {
    const a = cmd.replace(/^sh \S+sirm\.sh /, '').match(/'[^']*'|\S+/g).map((x) => x.replace(/^'|'$/g, ''));
    const [c, ...args] = a;
    if (fs.engine) { const out = engineRun(c, args); if (out !== null) return out; }
    switch (c) {
      case 'status': return `CONFIG_EXISTS=1\nCONFIG_SHA=${sha(fs.config)}\nSERVER_PID=${fs.pid || ''}\nSERVER_VERSION=355\nSDK=37\nZYGISK_MODULE=1\nZYGISK_VERSION=v29.0.1\nNOTIFY=${fs.notify}\nWATCH_PID=${fs.watch}\n`;
      case 'read': return `SHA=${sha(fs.config)}\n${fs.config}`;
      case 'apps': return apps.map((x) => [x[0], x[1], x[2], x[3], x[5], x[6] || '-', '2026-11-0' + (x[2] % 9 + 1) + ' 10:00:00', '2026-11-2' + (x[2] % 7) + ' 12:00:00'].join('\t')).join('\n') + '\n';
      case 'appinfo': return args.map((p) => `MANAGE=${p} ${p === 'pl.solidexplorer2' ? 'allow' : 'default'}`).join('\n') + '\n';
      case 'dirs': return dirs(args[0] || '', Number(args[1] || 1)) + '\n';
      case 'loaded': {
        if (!fs.pid) return 'SERVER_PID=\n';
        if (fs.loaded === 'unknown') return `SERVER_PID=${fs.pid}\nCONFIG_LOADED=unknown\nLOADED_SOURCE=none\n`;
        return `SERVER_PID=${fs.pid}\n${serverLog()}\nLOADED_SOURCE=${fs.loaded}\n`;
      }
      case 'stage-begin': fs.stageB64 = ''; return 'OK=1\n';
      case 'stage-append': fs.stageB64 += args[0]; return 'OK=1\n';
      case 'apply': {
        if (args[0] !== sha(fs.config)) return 'CONFLICT=1\nERROR=changed on disk\n';
        const txt = new TextDecoder().decode(Uint8Array.from(atob(fs.stageB64), (ch) => ch.charCodeAt(0)));
        if (String(new TextEncoder().encode(txt).length) !== args[1]) return 'ERROR=size mismatch\n';
        if (window.__FAIL_WRITE__) return 'ERROR=read-only file system\n';
        const b = `/data/adb/storage_isolation_rule_manager/backups/configuration-${Date.now()}.json`;
        fs.backups.unshift([b, fs.config, Date.now()]); fs.config = txt; window.__WRITTEN__ = txt;
        return `BACKUP=${b}\nNEW_SHA=${sha(txt)}\nOK=1\n`;
      }
      case 'restart': {
        const old = fs.pid; fs.pid = (fs.pid || 4242) + 101;
        if (fs.loaded === 'unknown') fs.loaded = 'cache'; // restart caches what the new server logged
        return `OLD_PID=${old || ''}\nNEW_PID=${fs.pid}\n${serverLog()}\nOK=1\n`;
      }
      case 'force-stop': return args.map((p) => `STOPPED=${p}`).join('\n') + '\n';
      case 'mounts': return args.flatMap((p) => (p === 'com.tencent.mm' ? [`MOUNT=${p} 999 /0/Android/data/${p}/sdcard`, `MOUNT=${p} 1001 /0/Android/data/${p}/sdcard`] : [])).join('\n') + '\n';
      case 'backups': return fs.backups.map(([f, t, at]) => `${f}\t${t.length}\t${Math.floor(at / 1000)}`).join('\n') + '\n';
      case 'show-backup': { const b = fs.backups.find(([f]) => f === args[0]); return b ? b[1] : 'ERROR=no such backup\n'; }
      case 'restore': {
        const b = fs.backups.find(([f]) => f === args[0]);
        if (args[1] && args[1] !== sha(fs.config)) return 'CONFLICT=1\nERROR=changed\n';
        fs.backups.unshift([`/data/adb/storage_isolation_rule_manager/backups/configuration-r${Date.now()}.json`, fs.config, Date.now()]);
        fs.config = b[1]; return 'OK=1\n';
      }
      case 'new-apps': return fs.fresh.map((p) => `NEW=${p}`).join('\n') + '\n';
      case 'new-apps-clear': fs.fresh = args.length ? fs.fresh.filter((p) => !args.includes(p)) : []; return 'OK=1\n';
      case 'notify': fs.notify = args[0] === 'on' ? '1' : '0'; fs.watch = fs.notify === '1' ? '777' : ''; return `NOTIFY=${fs.notify}\nWATCH_PID=${fs.watch}\n`;
      case 'watch-start': fs.watch = fs.notify === '1' ? '777' : ''; return `WATCH_PID=${fs.watch}\n`;
      default: return `ERROR=unknown ${c}\n`;
    }
  }
  // __mock.install('com.example.app', 'Label') simulates an install seen by the watcher.
  fs.install = (pkg, label) => { apps.push(['user', pkg, 10500 + apps.length, '-', label, 36, 'RW']); fs.fresh.push(pkg); };
  window.__mock = fs;
  window.ksu = {
    exec(cmd, opts, cb) { setTimeout(() => { const out = run(cmd); window[cb](out.includes('ERROR=') ? 1 : 0, out, ''); }, cmd.includes('restart') ? 400 : 40); },
    moduleInfo: () => JSON.stringify({ moduleDir: '/data/adb/modules/storage_isolation_rule_manager' }),
    getPackagesInfo: (j) => JSON.stringify(JSON.parse(j).map((p) => { const x = apps.find((y) => y[1] === p); return x ? { packageName: p, appLabel: x[4] } : { packageName: p, error: 'x' }; })),
    getPackagesIcons: (j) => JSON.stringify(JSON.parse(j).map((p) => ({ packageName: p, icon: '' }))),
    toast: (m) => console.log('toast', m),
  };
})();
