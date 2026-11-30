package io.github.nongfsq.isola.shim;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host wire-format test for {@link ListSlice} (ADR-0004, SH1). The shim's encoder writes
 * into a fake parcel, and a reader ported from RikkaX parcelablelist 2.0.1 (MIT, Copyright
 * (c) 2017 Rikka; BaseParcelableListSlice's Parcel constructor) reads it back, the way
 * SI's server does. Run by tests/shim/run.sh on the plain JVM; no Android needed.
 */
public final class WireFormatTest {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL " + what);
        }
    }

    /** A fictional parcelable: writeParcelable writes a length-prefixed, 4-aligned blob. */
    static final class Item {
        final String name;

        Item(String name) {
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Item && ((Item) o).name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }
    }

    /**
     * A parcel as Android lays it out for these calls: 4-byte little-endian ints, a growing
     * buffer with a position and a size, and binders kept in a side table by handle.
     */
    static final class FakeParcel implements ListSlice.Sink {
        private byte[] buf = new byte[256];
        private int size;
        private int pos;
        final List<ListSlice.Callback> binders;

        FakeParcel(List<ListSlice.Callback> binders) {
            this.binders = binders;
        }

        private void ensure(int n) {
            if (pos + n > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, pos + n));
        }

        @Override
        public void writeInt(int v) {
            ensure(4);
            buf[pos] = (byte) v;
            buf[pos + 1] = (byte) (v >>> 8);
            buf[pos + 2] = (byte) (v >>> 16);
            buf[pos + 3] = (byte) (v >>> 24);
            pos += 4;
            size = Math.max(size, pos);
        }

        int readInt() {
            if (pos + 4 > size) throw new IllegalStateException("read past the end at " + pos);
            int v = (buf[pos] & 0xff) | (buf[pos + 1] & 0xff) << 8 | (buf[pos + 2] & 0xff) << 16
                    | (buf[pos + 3] & 0xff) << 24;
            pos += 4;
            return v;
        }

        @Override
        public void writeNoException() {
            writeInt(0);
        }

        @Override
        public void writeItem(Object item) {
            byte[] b = ((Item) item).name.getBytes(StandardCharsets.UTF_8);
            writeInt(b.length);
            int padded = (b.length + 3) & ~3;
            ensure(padded);
            System.arraycopy(b, 0, buf, pos, b.length);
            for (int i = b.length; i < padded; i++) buf[pos + i] = 0;
            pos += padded;
            size = Math.max(size, pos);
        }

        Item readItem() {
            int n = readInt();
            if (n < 0 || pos + n > size) throw new IllegalStateException("bad item length " + n);
            Item it = new Item(new String(buf, pos, n, StandardCharsets.UTF_8));
            pos += (n + 3) & ~3;
            return it;
        }

        @Override
        public int dataSize() {
            return size;
        }

        @Override
        public int dataPosition() {
            return pos;
        }

        @Override
        public void setDataPosition(int p) {
            pos = p;
        }

        @Override
        public void writeCallback(ListSlice.Callback next) {
            binders.add(next);
            writeInt(binders.size() - 1);
        }

        ListSlice.Callback readStrongBinder() {
            return binders.get(readInt());
        }

        /** binder.transact(FIRST_CALL_TRANSACTION, data, reply, 0) on a local binder. */
        FakeParcel transact(ListSlice.Callback binder) {
            FakeParcel reply = new FakeParcel(binders);
            binder.next(reply);
            reply.setDataPosition(0);
            return reply;
        }
    }

    /** What the reader saw, for the assertions. */
    static final class Read {
        List<Item> list;
        int total;
        List<Integer> sliceSizes = new ArrayList<>();
        List<Integer> sliceBytes = new ArrayList<>();
        boolean binderPresent;
    }

    /** The reader: readException, then the list slice the way parcelablelist reads it. */
    static Read read(FakeParcel in) {
        Read r = new Read();
        int ex = in.readInt();
        if (ex != 0) throw new IllegalStateException("exception header " + ex);
        int size = in.readInt();
        r.total = size;
        if (size == -1) return r;
        r.list = new ArrayList<>(size);
        readSlice(r, in);
        if (r.list.size() >= size) {
            r.binderPresent = in.dataPosition() < in.dataSize();
            return r;
        }
        r.binderPresent = true;
        ListSlice.Callback binder = in.readStrongBinder();
        do {
            int before = r.list.size();
            FakeParcel reply = in.transact(binder);
            readSlice(r, reply);
            if (r.list.size() == before) throw new IllegalStateException("empty callback slice");
        } while (r.list.size() < size);
        return r;
    }

    private static void readSlice(Read r, FakeParcel in) {
        int start = in.dataSize();
        int n = in.readInt();
        for (int i = 0; i < n; i++) r.list.add(in.readItem());
        r.sliceSizes.add(n);
        r.sliceBytes.add(start);
    }

    static List<Item> items(int n, int nameLen) {
        List<Item> l = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            StringBuilder b = new StringBuilder("dev.isola.fictional.app").append(i).append('.');
            while (b.length() < nameLen) b.append('x');
            l.add(new Item(b.toString()));
        }
        return l;
    }

    static Read roundTrip(List<Item> list) {
        FakeParcel reply = new FakeParcel(new ArrayList<>());
        ListSlice.writeReply(reply, list);
        reply.setDataPosition(0);
        Read r = read(reply);
        check(reply.dataPosition() == reply.dataSize(), "the reader consumed the whole reply");
        return r;
    }

    static void testEmpty() {
        Read r = roundTrip(new ArrayList<>());
        check(r.total == 0, "empty: total 0");
        check(r.list != null && r.list.isEmpty(), "empty: an empty list, not null");
        check(r.sliceSizes.equals(List.of(0)), "empty: one slice of 0");
        check(!r.binderPresent, "empty: no callback binder");
    }

    static void testOneSlice() {
        List<Item> in = items(20, 40);
        Read r = roundTrip(in);
        check(r.total == 20, "one slice: total 20");
        check(in.equals(r.list), "one slice: same items, same order");
        check(r.sliceSizes.equals(List.of(20)), "one slice: a single slice, " + r.sliceSizes);
        check(!r.binderPresent, "one slice: no callback binder");
    }

    static void testOverSixtyFourKiB() {
        // 400 fictional packages of ~600 bytes: about 240 KiB, like a real phone's list.
        List<Item> in = items(400, 600);
        FakeParcel reply = new FakeParcel(new ArrayList<>());
        ListSlice.writeReply(reply, in);
        int firstBytes = reply.dataSize();
        reply.setDataPosition(0);
        Read r = read(reply);
        check(r.total == 400, "large: total 400");
        check(in.equals(r.list), "large: same items, same order across slices");
        check(r.binderPresent, "large: the callback binder follows the first slice");
        check(reply.binders.size() == 1, "large: exactly one callback binder");
        check(r.sliceSizes.size() >= 4, "large: four or more slices, got " + r.sliceSizes);
        int one = 4 + 604;
        check(firstBytes >= ListSlice.MAX_SLICE && firstBytes < ListSlice.MAX_SLICE + one + 4,
                "large: the first parcel stops just past 64 KiB, got " + firstBytes);
        int sum = 0;
        for (int n : r.sliceSizes) sum += n;
        check(sum == 400, "large: slice counts add up to the total");
    }

    static void testBoundary() {
        // Just under and just over what one slice holds.
        for (int n = 95; n <= 115; n++) {
            List<Item> in = items(n, 600);
            Read r = roundTrip(in);
            check(in.equals(r.list), "boundary " + n + ": same items");
            int sum = 0;
            for (int s : r.sliceSizes) sum += s;
            check(sum == n, "boundary " + n + ": counts add up");
            check(r.binderPresent == (r.sliceSizes.size() > 1),
                    "boundary " + n + ": a binder only when more than one slice");
        }
    }

    static void testPagerLetsGo() {
        // Security review S5: after the last slice the callback lets go of the list, and a
        // later call gets an empty slice instead of more items.
        List<Item> in = items(400, 600);
        FakeParcel reply = new FakeParcel(new ArrayList<>());
        ListSlice.writeReply(reply, in);
        reply.setDataPosition(0);
        read(reply);
        ListSlice.Pager pager = (ListSlice.Pager) reply.binders.get(0);
        check(pager.done(), "pager: done after the last slice");
        FakeParcel again = reply.transact(pager);
        check(again.readInt() == 0, "pager: a call after the end gets an empty slice");
        check(again.dataPosition() == again.dataSize(), "pager: and nothing else");
    }

    public static void main(String[] args) {
        testEmpty();
        testPagerLetsGo();
        testOneSlice();
        testOverSixtyFourKiB();
        testBoundary();
        System.out.println("shim wire-format test: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
