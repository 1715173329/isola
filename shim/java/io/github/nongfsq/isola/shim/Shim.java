package io.github.nongfsq.isola.shim;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * Java half of the Isola shim (ADR-0004), loaded into system_server from memory. The native
 * hook calls {@link #handle} for every Binder.execTransact with code 0x5F5F5352. It answers
 * only the package-list request (action 7) from uid 0, with Android 17's own
 * getInstalledPackages, and returns false (pass through) for anything else or on any error.
 * The filter itself is the native table ({@link #accept}), which the host test covers.
 */
public final class Shim {
    static final String TAG = "IsolaShim";
    static final String DESCRIPTOR = "android.app.IActivityManager";
    /** Same as SHIM_ANY in policy.h: a field not read yet. */
    static final int ANY = Integer.MIN_VALUE;

    private static Method sObtain;        // Parcel.obtain(long), hidden
    private static Method sGetService;    // ServiceManager.getService(String), hidden
    private static Method sAsInterface;   // IPackageManager.Stub.asInterface(IBinder), hidden
    private static Method sGetInstalled;  // IPackageManager.getInstalledPackages(long, int), hidden
    private static Method sGetList;       // the returned list type's getList()

    private Shim() {}

    /** shim_filter(0x5F5F5352, action, uid) in policy.c; registered by shim.c. */
    private static native boolean accept(int action, int uid);

    public static boolean init() {
        try {
            for (Method m : Parcel.class.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (Modifier.isStatic(m.getModifiers()) && m.getName().equals("obtain")
                        && p.length == 1 && p[0] == long.class && m.getReturnType() == Parcel.class) {
                    m.setAccessible(true);
                    sObtain = m;
                }
            }
            if (sObtain == null) throw new NoSuchMethodException("Parcel.obtain(long)");
            sGetService = Class.forName("android.os.ServiceManager").getDeclaredMethod("getService", String.class);
            Class<?> ipm = Class.forName("android.content.pm.IPackageManager");
            sAsInterface = Class.forName("android.content.pm.IPackageManager$Stub")
                    .getDeclaredMethod("asInterface", IBinder.class);
            sGetInstalled = ipm.getMethod("getInstalledPackages", long.class, int.class);
            sGetList = sGetInstalled.getReturnType().getMethod("getList");
            Log.i(TAG, "init: getInstalledPackages returns " + sGetInstalled.getReturnType().getName());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "init failed", t);
            return false;
        }
    }

    public static boolean handle(long dataPtr, long replyPtr, int txFlags) {
        // A oneway call's reply is thrown away: don't build one (security review S6).
        if (replyPtr == 0 || dataPtr == 0 || (txFlags & IBinder.FLAG_ONEWAY) != 0) return false;
        final int uid = Binder.getCallingUid();
        if (!accept(ANY, uid)) return false;
        Parcel data;
        Parcel reply;
        int dataStart;
        int replyStart;
        try {
            data = (Parcel) sObtain.invoke(null, dataPtr);
            reply = (Parcel) sObtain.invoke(null, replyPtr);
            dataStart = data.dataPosition();
            replyStart = reply.dataPosition();
        } catch (Throwable t) {
            Log.w(TAG, "handle: wrap failed", t);
            return false;
        }
        try {
            // Request layout: interface token, int action; for action 7, long flags, int userId.
            try {
                data.enforceInterface(DESCRIPTOR);
            } catch (SecurityException e) {
                data.setDataPosition(dataStart);
                return false;
            }
            int action = data.readInt();
            if (!accept(action, uid)) {
                data.setDataPosition(dataStart);
                return false;
            }
            long flags = data.readLong();
            int userId = data.readInt();
            if (userId < 0) {
                // USER_ALL and the like: not a request SI sends (security review S10).
                data.setDataPosition(dataStart);
                return false;
            }
            long t0 = SystemClock.elapsedRealtimeNanos();
            List<?> list = fetch(flags, userId);
            if (list == null) {
                data.setDataPosition(dataStart);
                return false;
            }
            ListSlice.writeReply(new ParcelSink(reply), list);
            long us = (SystemClock.elapsedRealtimeNanos() - t0) / 1000;
            Log.i(TAG, "answered action 7: flags=0x" + Long.toHexString(flags) + " user=" + userId
                    + " packages=" + list.size() + " replyBytes=" + reply.dataSize() + " in " + us + " us");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "handle failed; passing through", t);
            try {
                reply.setDataSize(replyStart);
                reply.setDataPosition(replyStart);
                data.setDataPosition(dataStart);
            } catch (Throwable ignored) {
                // nothing else to undo
            }
            return false;
        }
    }

    private static List<?> fetch(long flags, int userId) throws Exception {
        IBinder b = (IBinder) sGetService.invoke(null, "package");
        if (b == null) return null;
        Object pm = sAsInterface.invoke(null, b);
        long id = Binder.clearCallingIdentity();
        try {
            Object slice = sGetInstalled.invoke(pm, flags, userId);
            return slice == null ? null : (List<?>) sGetList.invoke(slice);
        } finally {
            Binder.restoreCallingIdentity(id);
        }
    }

    /** A real parcel as a {@link ListSlice.Sink}. */
    private static final class ParcelSink implements ListSlice.Sink {
        private final Parcel p;

        ParcelSink(Parcel p) {
            this.p = p;
        }

        @Override public void writeNoException() { p.writeNoException(); }
        @Override public void writeInt(int v) { p.writeInt(v); }
        @Override public void writeItem(Object item) { p.writeParcelable((Parcelable) item, 0); }
        @Override public int dataSize() { return p.dataSize(); }
        @Override public int dataPosition() { return p.dataPosition(); }
        @Override public void setDataPosition(int pos) { p.setDataPosition(pos); }

        @Override
        public void writeCallback(final ListSlice.Callback next) {
            p.writeStrongBinder(new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel data, Parcel r, int flags) {
                    // Only root pages the list, and nothing thrown here may reach JavaBBinder,
                    // which aborts system_server on an uncaught Error (security review S5).
                    if (code != IBinder.FIRST_CALL_TRANSACTION || r == null) return false;
                    if (Binder.getCallingUid() != 0) return false;
                    int start = r.dataPosition();
                    try {
                        next.next(new ParcelSink(r));
                        return true;
                    } catch (Throwable t) {
                        Log.w(TAG, "next slice failed", t);
                        try {
                            r.setDataSize(start);
                            r.setDataPosition(start);
                        } catch (Throwable ignored) {
                            // nothing else to undo
                        }
                        return false;
                    }
                }
            });
        }
    }
}
