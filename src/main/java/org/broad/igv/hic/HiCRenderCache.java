package org.broad.igv.hic;

import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;

/** A frame and the scale actually used to draw it have the same lifetime. */
final class HiCRenderCache {
    record Frame(BufferedImage image, double[] limits) {
        long bytes() { return 4L * image.getWidth() * image.getHeight(); }
    }

    private final long budget;
    private long bytes;
    private final LinkedHashMap<String, Frame> entries = new LinkedHashMap<>(16, 0.75f, true);

    HiCRenderCache(long budget) { this.budget = budget; }

    synchronized Frame get(String key) { return entries.get(key); }

    synchronized void put(String key, Frame value) {
        Frame previous = entries.put(key, value);
        bytes += value.bytes() - (previous == null ? 0 : previous.bytes());
        // Retain one drawable frame even if an exceptionally large viewport exceeds the budget.
        while (entries.size() > 1 && (bytes > budget || entries.size() > 64))
            bytes -= entries.pollFirstEntry().getValue().bytes();
    }

    synchronized void clear() {
        entries.clear();
        bytes = 0;
    }

    /** A replaced request cannot publish an old image or clear the replacement's pending flag. */
    static final class Requests {
        private record Ticket(Object viewport) {}
        private final LinkedHashMap<String,Ticket> active = new LinkedHashMap<>();
        private final int limit;
        Requests(int limit) { this.limit = limit; }

        synchronized void supersede(Object viewport, String key) {
            if (viewport != null) active.entrySet().removeIf(e ->
                    e.getValue().viewport() == viewport && !e.getKey().equals(key));
        }

        synchronized Object begin(String key) { return begin(null, key); }

        synchronized Object begin(Object viewport, String key) {
            supersede(viewport, key);
            if (active.containsKey(key)) return null;
            if (active.size() >= limit) active.pollFirstEntry();
            Ticket ticket = new Ticket(viewport);
            active.put(key, ticket);
            return ticket;
        }

        synchronized boolean current(String key, Object ticket) {
            return ticket != null && active.get(key) == ticket;
        }

        synchronized boolean finish(String key, Object ticket) {
            if (!current(key,ticket)) return false;
            active.remove(key);
            return true;
        }
        synchronized void clear() { active.clear(); }
    }
}
