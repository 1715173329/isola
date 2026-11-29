package app.isola.probe.p1;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.topjohnwu.superuser.Shell;
import com.topjohnwu.superuser.ipc.RootService;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** libsu path: libsu's main shell, then RootService.bind. */
final class RootPaths {
    static {
        Shell.enableVerboseLogging = false;
        Shell.setDefaultBuilder(Shell.Builder.create().setFlags(Shell.FLAG_MOUNT_MASTER).setTimeout(20));
    }

    static RootPath create() { return new Libsu(); }

    static final class Libsu extends RootPath {
        final Handler main = new Handler(Looper.getMainLooper());
        ServiceConnection conn;

        @Override String name() { return "libsu"; }

        @Override void start(Context ctx) throws Exception {
            startNs = System.nanoTime();
            Shell sh = Shell.getShell();
            if (!sh.isRoot()) throw new IllegalStateException("libsu main shell is not root");
            shellReadyNs = System.nanoTime();
            bind(ctx);
        }

        /** RootService.bind on the main thread (libsu requires it); returns ms to onServiceConnected. */
        double bind(Context ctx) throws Exception {
            CountDownLatch up = new CountDownLatch(1);
            final long[] t = new long[2];
            ServiceConnection c = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) {
                    t[1] = System.nanoTime();
                    probe = IProbe.Stub.asInterface(b);
                    up.countDown();
                }
                @Override public void onServiceDisconnected(ComponentName n) { }
            };
            Intent intent = new Intent(ctx, ProbeService.class);
            main.post(() -> {
                t[0] = System.nanoTime();
                RootService.bind(intent, c);
            });
            if (!up.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("RootService did not connect in 20 s");
            conn = c;
            launchNs = t[0];
            connectedNs = t[1];
            return (t[1] - t[0]) / 1e6;
        }

        @Override double restart(Context ctx) throws Exception {
            int oldPid = probe.pid();
            Intent intent = new Intent(ctx, ProbeService.class);
            CountDownLatch done = new CountDownLatch(1);
            final ServiceConnection old = conn;
            main.post(() -> {
                RootService.unbind(old);
                RootService.stop(intent);
                done.countDown();
            });
            done.await();
            for (int k = 0; k < 300; k++) {
                if (!shell("[ -d /proc/" + oldPid + " ] && echo alive").contains("alive")) break;
                Thread.sleep(10);
            }
            long keepStart = startNs, keepShell = shellReadyNs, keepLaunch = launchNs, keepConn = connectedNs;
            double ms = bind(ctx);
            startNs = keepStart; shellReadyNs = keepShell; launchNs = keepLaunch; connectedNs = keepConn;
            if (probe.pid() == oldPid) Log.w(App.T, "restart reused pid " + oldPid);
            return ms;
        }

        @Override String shell(String cmd) {
            return String.join("\n", Shell.cmd(cmd).exec().getOut()) + "\n";
        }
    }

    private RootPaths() { }
}
