package app.isola.probe.p1;

import android.content.Context;

/** One way of getting a root process with a Binder (hand-rolled or libsu). */
abstract class RootPath {
    // Cold start timings, System.nanoTime().
    long startNs, shellReadyNs, launchNs, connectedNs;
    // Root side: app_process start to system Context ready (hand path only; 0 otherwise).
    long rootCtxNs;
    volatile IProbe probe;

    abstract String name();

    /** Root shell, then the root process, then its Binder. Blocks; call off the main thread. */
    abstract void start(Context ctx) throws Exception;

    /** End the root process and start a new one with the root shell already open. Returns ms to the new Binder. */
    abstract double restart(Context ctx) throws Exception;

    /** Runs a command in the persistent root shell; returns its output. */
    abstract String shell(String cmd) throws Exception;
}
