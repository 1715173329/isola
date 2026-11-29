package app.isola.probe.p1;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** The measurements. Every result is one logcat line: "RESULT <name> n=.. median=.. p90=.. ...". */
final class Probe {
    static final String T = App.T;
    static final String ISOLAD = "/data/adb/modules/isola_engine/bin/isolad";
    static final String RULES = "/data/adb/storage-isolation/configuration.json";
    static final String SCRATCH = "/data/local/tmp/isola-p1";

    static void run(Context ctx, String mode) throws Exception {
        RootPath r = App.root;
        if (!App.connected.await(40, TimeUnit.SECONDS) || r.probe == null) {
            Log.e(T, "FAIL root process not connected: " + App.error);
            return;
        }
        IProbe p = r.probe;
        // Cold start of this process: root shell, then the root process, then its Binder.
        Log.i(T, String.format(Locale.ROOT,
                "COLD path=" + r.name() + " total_ms=%s su_shell_ms=%s launch_to_binder_ms=%s root_ctx_ms=%s"
                        + " process_start_to_binder_ms=%d oncreate_to_binder_ms=%d root_pid=%d",
                App.ms(r.connectedNs - r.startNs), App.ms(r.shellReadyNs - r.startNs),
                App.ms(r.connectedNs - r.launchNs), App.ms(r.rootCtxNs),
                App.connectedUptimeMs - App.processStartUptimeMs, App.connectedUptimeMs - App.onCreateUptimeMs,
                p.pid()));
        long t = System.nanoTime();
        p.ping(1);
        Log.i(T, "FIRST_CALL ping_ms=" + App.ms(System.nanoTime() - t));
        if (!"full".equals(mode)) return;

        String sirm = extractSirm(ctx);

        // 1b. Root process restart with the su shell already open.
        double[] rs = new double[10];
        for (int i = 0; i < rs.length; i++) rs[i] = r.restart(ctx);
        stat("root_restart_warm_shell", rs);
        p = r.probe;

        // 2. Binder round trips.
        for (int i = 0; i < 200; i++) p.ping(i); // warm-up
        stat("aidl_ping", time(1000, p, q -> q.ping(7)));
        stat("aidl_payload_2KB", time(300, p, q -> q.payload(2048)));
        stat("aidl_payload_64KB", time(300, p, q -> q.payload(65536)));
        stat("aidl_payload_512KB", time(30, p, q -> q.payload(512 * 1024)));
        // readRules() stand-in: java.io read + sha256 in the root process.
        Log.i(T, "READSHA_SAMPLE " + p.readSha(RULES).replaceAll("sha=[0-9a-f]+", "sha=<redacted>"));
        stat("aidl_readRules_sha", time(50, p, q -> q.readSha(RULES)));

        // 3. Process spawn inside the root process.
        final String[] trueArgv = {"/system/bin/true"};
        p.exec(trueArgv);
        stat("svc_exec_true", time(30, p, q -> q.exec(trueArgv)));
        boolean hasIsolad = p.canExec(ISOLAD);
        Log.i(T, "ISOLAD present=" + hasIsolad);
        if (hasIsolad) {
            String[] st = {ISOLAD, "status"};
            String first = p.exec(st);
            Log.i(T, "ISOLAD_SAMPLE " + first.split("\n")[0] + " last=" + lastLine(first)
                    + " lines=" + first.split("\n").length);
            stat("svc_isolad_status", time(30, p, q -> q.exec(st)));
            stat("svc_isolad_status_inservice", inService(30, p, st));
            String[] ver = {ISOLAD, "version"};
            stat("svc_isolad_version", time(30, p, q -> q.exec(ver)));
        }

        // 4. sirm.sh status (stand-in for sirm.sh commit, which does not exist yet).
        String[] sirmStatus = {"/system/bin/sh", sirm, "status"};
        String s0 = p.exec(sirmStatus);
        Log.i(T, "SIRM_SAMPLE " + s0.split("\n")[0] + " lines=" + (s0.split("\n").length - 1)
                + " backend=" + (s0.contains("ENGINE_STATE=") ? "engine" : "storage-isolation")
                + " engine_state=" + field(s0, "ENGINE_STATE"));
        stat("svc_sirm_status", time(20, p, q -> q.exec(sirmStatus)));
        stat("svc_sirm_status_inservice", inService(20, p, sirmStatus));

        // Comparisons: the persistent root shell (ADR fallback) and su -c per call (2.x cost model).
        r.shell("true");
        stat("mainshell_true", timeRun(30, () -> r.shell("true")));
        stat("mainshell_sirm_status", timeRun(20, () -> r.shell("sh " + sirm + " status")));
        if (hasIsolad) stat("mainshell_isolad_status", timeRun(20, () -> r.shell(ISOLAD + " status")));
        stat("su_c_true", timeRun(10, () -> suC("true")));
        stat("su_c_sirm_status", timeRun(10, () -> suC("sh " + sirm + " status")));

        // Remove the scratch DATA_DIR the copied sirm.sh may create.
        p.exec(new String[]{"/system/bin/rm", "-rf", SCRATCH});
        if ("hand".equals(r.name())) p.exit();
    }

    interface Call { void call(IProbe p) throws Exception; }
    interface Run { void run() throws Exception; }

    static double[] time(int n, IProbe p, Call c) throws Exception {
        double[] r = new double[n];
        for (int i = 0; i < n; i++) {
            long t = System.nanoTime();
            c.call(p);
            r[i] = (System.nanoTime() - t) / 1e6;
        }
        return r;
    }

    static double[] timeRun(int n, Run c) throws Exception {
        double[] r = new double[n];
        for (int i = 0; i < n; i++) {
            long t = System.nanoTime();
            c.run();
            r[i] = (System.nanoTime() - t) / 1e6;
        }
        return r;
    }

    static double[] inService(int n, IProbe p, String[] argv) throws Exception {
        double[] r = new double[n];
        for (int i = 0; i < n; i++) {
            String head = p.exec(argv).split("\n")[0];
            for (String kv : head.split(" ")) if (kv.startsWith("ns=")) r[i] = Long.parseLong(kv.substring(3)) / 1e6;
        }
        return r;
    }

    static void suC(String cmd) throws Exception {
        java.lang.Process pr = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
        pr.getOutputStream().close();
        RootImpl.readAll(pr.getInputStream());
        pr.waitFor();
    }

    static String lastLine(String s) {
        String[] l = s.trim().split("\n");
        return l[l.length - 1];
    }

    static String field(String s, String key) {
        for (String l : s.split("\n")) if (l.startsWith(key + "=")) return l.substring(key.length() + 1);
        return "-";
    }

    static String extractSirm(Context ctx) throws Exception {
        String src;
        try (InputStream in = ctx.getAssets().open("sirm.sh")) {
            src = new String(RootImpl.readAll(in), StandardCharsets.UTF_8);
        }
        // Never let the probe's copy write under /data/adb.
        String patched = src.replaceFirst("(?m)^DATA_DIR=.*$", "DATA_DIR=" + SCRATCH);
        if (patched.equals(src)) throw new IllegalStateException("DATA_DIR line not found in sirm.sh");
        File f = new File(ctx.getFilesDir(), "sirm-p1.sh");
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(patched.getBytes(StandardCharsets.UTF_8));
        }
        return f.getAbsolutePath();
    }

    static void stat(String name, double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        double sum = 0;
        for (double x : s) sum += x;
        Log.i(T, String.format(Locale.ROOT,
                "RESULT %s n=%d min=%.3f median=%.3f p90=%.3f p99=%.3f max=%.3f mean=%.3f",
                name, s.length, s[0], pct(s, 50), pct(s, 90), pct(s, 99), s[s.length - 1], sum / s.length));
    }

    /** Nearest-rank percentile. */
    static double pct(double[] sorted, int p) {
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }

    private Probe() { }
}
