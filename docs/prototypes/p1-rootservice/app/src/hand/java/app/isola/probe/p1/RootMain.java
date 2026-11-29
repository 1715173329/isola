package app.isola.probe.p1;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;

import java.io.File;

/**
 * Entry point of the root process, started as
 * CLASSPATH=<apk> app_process /system/bin --nice-name=isola_p1_root app.isola.probe.p1.RootMain <token> <pkg> <app pid>.
 * It hands its Binder to the app in an explicit broadcast (the mechanism libsu's RootService
 * also relies on), then serves calls until the app dies or calls exit().
 */
public final class RootMain {
    static final String ACTION = "app.isola.probe.p1.ROOT_UP";

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        String token = args[0], pkg = args[1];
        final int appPid = Integer.parseInt(args[2]);
        Looper.prepareMainLooper();
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        Context sys = (Context) at.getMethod("getSystemContext").invoke(thread);
        long tCtx = System.nanoTime();

        IProbe.Stub stub = new RootImpl();
        Bundle b = new Bundle();
        b.putBinder("binder", stub);
        b.putString("token", token);
        b.putLong("ctx_ns", tCtx - t0);
        Intent i = new Intent(ACTION).setPackage(pkg).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        i.putExtra("data", b);
        sys.sendBroadcast(i);

        // Exit when the app process is gone (libsu uses linkToDeath; polling is enough here).
        Thread w = new Thread(() -> {
            File f = new File("/proc/" + appPid);
            while (f.exists()) {
                try { Thread.sleep(200); } catch (InterruptedException e) { return; }
            }
            System.exit(0);
        }, "p1-watch");
        w.setDaemon(true);
        w.start();
        Looper.loop();
    }

    private RootMain() { }
}
