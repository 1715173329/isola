package app.isola.probe.p1;

import android.app.Application;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.CountDownLatch;

/** Starts the root process at Application.onCreate, off the main thread, as ADR-0001 plans. */
public class App extends Application {
    static final String T = "P1";
    static final RootPath root = RootPaths.create();
    static volatile Throwable error;
    static final CountDownLatch connected = new CountDownLatch(1);
    static long processStartUptimeMs, onCreateUptimeMs, connectedUptimeMs;

    @Override
    public void onCreate() {
        super.onCreate();
        processStartUptimeMs = Process.getStartUptimeMillis();
        onCreateUptimeMs = SystemClock.uptimeMillis();
        new Thread(() -> {
            try {
                root.start(this);
                connectedUptimeMs = SystemClock.uptimeMillis();
            } catch (Throwable t) {
                error = t;
                Log.e(T, "FAIL root start: " + Log.getStackTraceString(t));
            }
            connected.countDown();
        }, "p1-root-start").start();
    }

    static String ms(long ns) { return String.format(java.util.Locale.ROOT, "%.2f", ns / 1e6); }
}
