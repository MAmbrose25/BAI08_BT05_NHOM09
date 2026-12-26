package bai08.bt05;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Bộ nhớ đệm LRU + TTL lưu cặp (originId, seq) đã thấy để chống trùng và chống vòng lặp.
 */
public class DeduplicationCache {

    private static final class PacketKey {
        final UUID originId;
        final int seq;

        PacketKey(UUID originId, int seq) {
            this.originId = originId;
            this.seq = seq;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PacketKey)) return false;
            PacketKey other = (PacketKey) o;
            return seq == other.seq && Objects.equals(originId, other.originId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(originId, seq);
        }
    }

    private final int maxSize;
    private final long ttlMs;
    private final LinkedHashMap<PacketKey, Long> seen;

    public DeduplicationCache() {
        this(Constants.DEDUP_MAX_SIZE, Constants.DEDUP_TTL_MS);
    }

    public DeduplicationCache(int maxSize, long ttlMs) {
        this.maxSize = maxSize;
        this.ttlMs = ttlMs;
        this.seen = new LinkedHashMap<>(128, 0.75f, true);
    }

    /**
     * Đánh dấu gói đã thấy.
     *
     * @return true nếu đây là gói MỚI (chưa từng thấy trong ttlMs), false nếu là gói TRÙNG.
     */
    public synchronized boolean markIfNew(UUID originId, int seq) {
        long now = System.currentTimeMillis();
        evictExpired(now);

        PacketKey key = new PacketKey(originId, seq);
        Long prev = seen.get(key);
        if (prev != null && (now - prev) < ttlMs) {
            return false;
        }

        seen.put(key, now);
        while (seen.size() > maxSize) {
            Iterator<Map.Entry<PacketKey, Long>> it = seen.entrySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        return true;
    }

    private void evictExpired(long now) {
        Iterator<Map.Entry<PacketKey, Long>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<PacketKey, Long> entry = it.next();
            if ((now - entry.getValue()) >= ttlMs) {
                it.remove();
            } else {
                // LinkedHashMap theo access-order: phần tử đầu là cũ nhất
                break;
            }
        }
    }
}
