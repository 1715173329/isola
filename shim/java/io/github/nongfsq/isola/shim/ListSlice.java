package io.github.nongfsq.isola.shim;

import java.util.Iterator;
import java.util.List;

/**
 * The reply's list in the list-slice wire format of RikkaX parcelablelist 2.0.1 (MIT,
 * Copyright (c) 2017 Rikka; notice in NOTICE), reimplemented here:
 *
 * <ol>
 *   <li>the exception header ({@code writeNoException});
 *   <li>the total count;
 *   <li>one slice: its item count, then each item ({@code writeParcelable}, flags 0), until
 *       the parcel holds 64 KiB or more;
 *   <li>only when items remain: a binder whose {@code FIRST_CALL_TRANSACTION} replies with the
 *       next slice (count and items, no header).
 * </ol>
 *
 * <p>It has no Android dependency, so the host wire-format test runs it on the JVM against a
 * fake parcel. {@link Shim} adapts a real {@code android.os.Parcel} to {@link Sink}.
 */
final class ListSlice {
    static final int MAX_SLICE = 64 * 1024;

    private ListSlice() {}

    /** The parcel operations the format needs. */
    interface Sink {
        void writeNoException();

        void writeInt(int v);

        /** {@code writeParcelable(item, 0)}. */
        void writeItem(Object item);

        int dataSize();

        int dataPosition();

        void setDataPosition(int pos);

        /** {@code writeStrongBinder} of a binder that calls {@code next} for each slice. */
        void writeCallback(Callback next);
    }

    /** Fills {@code reply} with the next slice. */
    interface Callback {
        void next(Sink reply);
    }

    static void writeReply(Sink reply, List<?> list) {
        reply.writeNoException();
        reply.writeInt(list.size());
        Iterator<?> it = list.iterator();
        writeSlice(reply, it);
        if (!it.hasNext()) return;
        reply.writeCallback(new Pager(it));
    }

    /**
     * The callback's state. It lets go of the list after the last slice, so a client that
     * holds the binder doesn't keep the list in system_server (security review S5); a later
     * call gets an empty slice.
     */
    static final class Pager implements Callback {
        private Iterator<?> it;

        Pager(Iterator<?> it) {
            this.it = it;
        }

        @Override
        public synchronized void next(Sink reply) {
            if (it == null) {
                reply.writeInt(0);
                return;
            }
            writeSlice(reply, it);
            if (!it.hasNext()) it = null;
        }

        synchronized boolean done() {
            return it == null;
        }
    }

    static void writeSlice(Sink dest, Iterator<?> it) {
        int countPos = dest.dataPosition();
        dest.writeInt(0);
        int n = 0;
        while (it.hasNext() && dest.dataSize() < MAX_SLICE) {
            dest.writeItem(it.next());
            n++;
        }
        int end = dest.dataPosition();
        dest.setDataPosition(countPos);
        dest.writeInt(n);
        dest.setDataPosition(end);
    }
}
