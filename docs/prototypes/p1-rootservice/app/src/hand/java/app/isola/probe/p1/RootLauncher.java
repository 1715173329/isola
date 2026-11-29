package app.isola.probe.p1;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;

import java.security.SecureRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Starts RootMain through a root shell and waits for its Binder. Stand-in for RootService.bind. */
final class RootLauncher {
    static final class Conn {
        IProbe probe;
        long launchNs;    // command written to the shell
        long receivedNs;  // broadcast with the Binder received
        long ctxNs;       // root side: app_process start to system Context ready
    }

    static Conn launch(Context ctx, RootShell shell, long timeoutMs) throws Exception {
        byte[] r = new byte[12];
        new SecureRandom().nextBytes(r);
        StringBuilder tok = new StringBuilder();
        for (byte x : r) tok.append(String.format("%02x", x));
        final String token = tok.toString();
        final Conn c = new Conn();
        final CountDownLatch up = new CountDownLatch(1);
        BroadcastReceiver rx = new BroadcastReceiver() {
            @Override public void onReceive(Context cx, Intent i) {
                Bundle b = i.getBundleExtra("data");
                if (b == null || !token.equals(b.getString("token"))) return;
                c.receivedNs = System.nanoTime();
                c.ctxNs = b.getLong("ctx_ns");
                c.probe = IProbe.Stub.asInterface(b.getBinder("binder"));
                up.countDown();
            }
        };
        IntentFilter f = new IntentFilter(RootMain.ACTION);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(rx, f);
        String apk = ctx.getApplicationInfo().sourceDir;
        String cmd = "(CLASSPATH=" + apk + " /system/bin/app_process /system/bin --nice-name=isola_p1_root "
                + RootMain.class.getName() + " " + token + " " + ctx.getPackageName() + " " + Process.myPid()
                + " </dev/null >/dev/null 2>&1 &)";
        c.launchNs = System.nanoTime();
        shell.run(cmd);
        boolean ok = up.await(timeoutMs, TimeUnit.MILLISECONDS);
        ctx.unregisterReceiver(rx);
        if (!ok) throw new IllegalStateException("root process did not report within " + timeoutMs + " ms");
        return c;
    }

    private RootLauncher() { }
}
