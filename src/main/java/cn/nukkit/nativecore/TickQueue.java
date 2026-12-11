package cn.nukkit.nativecore;

import java.lang.ref.Cleaner;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * Ordered queue of ids sorted by (time, priority, id). Lives in C++ when the native core is available
 * (off the Java heap, no GC pressure from big redstone clocks), otherwise the same ordering runs in Java.
 * Thread safe.
 */
public final class TickQueue {

    private static final Cleaner CLEANER = Cleaner.create();

    private record Entry(long time, int priority, long id) implements Comparable<Entry> {
        @Override
        public int compareTo(Entry o) {
            if (time != o.time) {
                return Long.compare(time, o.time);
            }
            if (priority != o.priority) {
                return Integer.compare(priority, o.priority);
            }
            return Long.compare(id, o.id);
        }
    }

    private final long handle;
    // Java fallback
    private final TreeSet<Entry> ordered;
    private final Map<Long, Entry> byId;

    public TickQueue() {
        long created = 0;
        if (RuppimNative.isAvailable()) {
            try {
                created = RuppimNative.queueCreate0();
            } catch (UnsatisfiedLinkError | RuntimeException e) {
                created = 0; // older library without the queue: use Java
            }
        }
        this.handle = created;
        if (created != 0) {
            final long toFree = created;
            CLEANER.register(this, () -> RuppimNative.queueDestroy0(toFree));
            this.ordered = null;
            this.byId = null;
        } else {
            this.ordered = new TreeSet<>();
            this.byId = new HashMap<>();
        }
    }

    public boolean isNative() {
        return handle != 0;
    }

    /** Adds the id, or moves it when it is already queued. */
    public void add(long id, long time, int priority) {
        if (handle != 0) {
            RuppimNative.queueAdd0(handle, id, time, priority);
            return;
        }
        synchronized (this) {
            Entry old = byId.remove(id);
            if (old != null) {
                ordered.remove(old);
            }
            Entry entry = new Entry(time, priority, id);
            ordered.add(entry);
            byId.put(id, entry);
        }
    }

    public boolean remove(long id) {
        if (handle != 0) {
            return RuppimNative.queueRemove0(handle, id);
        }
        synchronized (this) {
            Entry old = byId.remove(id);
            return old != null && ordered.remove(old);
        }
    }

    /** Time of the first entry, Long.MAX_VALUE when empty. */
    public long nextTime() {
        if (handle != 0) {
            return RuppimNative.queueNextTime0(handle);
        }
        synchronized (this) {
            return ordered.isEmpty() ? Long.MAX_VALUE : ordered.first().time();
        }
    }

    /**
     * Removes up to out.length entries with time <= upTo, in order, and writes their ids to out.
     *
     * @return how many were written
     */
    public int pop(long upTo, long[] out) {
        if (handle != 0) {
            return RuppimNative.queuePop0(handle, upTo, out);
        }
        synchronized (this) {
            int count = 0;
            while (count < out.length && !ordered.isEmpty() && ordered.first().time() <= upTo) {
                Entry first = ordered.pollFirst();
                byId.remove(first.id());
                out[count++] = first.id();
            }
            return count;
        }
    }

    public int size() {
        if (handle != 0) {
            return RuppimNative.queueSize0(handle);
        }
        synchronized (this) {
            return ordered.size();
        }
    }
}
