package app.isola.probe.p1;

import android.content.Context;
import android.util.Log;

/** Hand-rolled path: a persistent `su` shell starts app_process, which sends its Binder back. */
final class RootPaths {
    static RootPath create() { return new Hand(); }

    static final class Hand extends RootPath {
        RootShell sh;

        @Override String name() { return "hand"; }

        @Override void start(Context ctx) throws Exception {
            startNs = System.nanoTime();
            sh = new RootShell();
            shellReadyNs = System.nanoTime();
            RootLauncher.Conn c = RootLauncher.launch(ctx, sh, 20000);
            launchNs = c.launchNs;
            connectedNs = c.receivedNs;
            rootCtxNs = c.ctxNs;
            probe = c.probe;
        }

        @Override double restart(Context ctx) throws Exception {
            int oldPid = probe.pid();
            probe.exit();
            for (int k = 0; k < 300; k++) {
                if (!sh.run("[ -d /proc/" + oldPid + " ] && echo alive").contains("alive")) break;
                Thread.sleep(10);
            }
            RootLauncher.Conn c = RootLauncher.launch(ctx, sh, 20000);
            probe = c.probe;
            if (probe.pid() == oldPid) Log.w(App.T, "restart reused pid " + oldPid);
            return (c.receivedNs - c.launchNs) / 1e6;
        }

        @Override String shell(String cmd) throws Exception { return sh.run(cmd); }
    }

    private RootPaths() { }
}
