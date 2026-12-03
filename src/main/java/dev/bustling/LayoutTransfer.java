package dev.bustling;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Ordered UTF-8 fragments small enough for a single custom payload in either direction. */
final class LayoutTransfer {
    static final int PART_BYTES = 24 * 1024;
    static final int SYNC_BYTES = 32 * 1024 * 1024;
    static final int EDIT_BYTES = 4 * 1024 * 1024;
    static final int LEGACY_CHARACTERS = 1_048_576;
    static final long TIMEOUT = 10_000_000_000L;

    record Part(int index, int total, byte[] bytes) {}

    private LayoutTransfer() {}

    static List<Part> split(String json, int limit) {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        if (data.length == 0 || data.length > limit) throw new IllegalArgumentException("Layout data exceeds the transfer limit");
        int total = (data.length + PART_BYTES - 1) / PART_BYTES;
        var parts = new ArrayList<Part>(total);
        for (int offset = 0; offset < data.length; offset += PART_BYTES) {
            parts.add(new Part(parts.size(), total, Arrays.copyOfRange(data, offset, Math.min(data.length, offset + PART_BYTES))));
        }
        return parts;
    }

    static final class Assembly {
        private ByteArrayOutputStream bytes;
        private int next, total;
        private long expiresAt;

        String append(Part part, long now, int limit) {
            if (part.index() == 0) {
                clear();
                if (part.total() < 1 || part.total() > (limit + PART_BYTES - 1) / PART_BYTES) return null;
                total = part.total();
                bytes = new ByteArrayOutputStream();
            }
            if (bytes == null || part.index() != next || part.total() != total
                    || next > 0 && now - expiresAt >= 0 || part.bytes().length == 0
                    || part.bytes().length > PART_BYTES || part.index() < total - 1 && part.bytes().length != PART_BYTES
                    || bytes.size() + part.bytes().length > limit) {
                clear();
                return null;
            }
            bytes.writeBytes(part.bytes());
            expiresAt = now + TIMEOUT;
            if (++next != total) return null;
            String result = bytes.toString(StandardCharsets.UTF_8);
            clear();
            return result;
        }

        boolean expired(long now) { return bytes == null || now - expiresAt >= 0; }

        void clear() {
            bytes = null;
            next = total = 0;
            expiresAt = 0;
        }
    }
}
