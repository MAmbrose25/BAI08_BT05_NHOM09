package bai08.bt05;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Các tham số cố định của Nhóm 09 cho bài BT05 (Multicast Relay).
 */
public final class Constants {

    public static final String GROUP_CODE = "09";
    public static final String MAGIC = "M091";
    public static final byte[] MAGIC_BYTES = MAGIC.getBytes(StandardCharsets.US_ASCII);

    public static final String DEFAULT_MULTICAST_GROUP = "239.255.9.1";
    public static final int DEFAULT_MULTICAST_PORT = 5090; // 5000 + 10 * 9
    public static final int DEFAULT_RELAY_PORT = 5091;     // 5090 + 1

    public static final int DEFAULT_IP_TTL = 1;
    public static final byte DEFAULT_HOP_TTL = 3;

    public static final int HEADER_SIZE = 52;
    public static final int MAX_PAYLOAD_BYTES = 1400;
    public static final int MAX_PACKET_BYTES = 1500;

    public static final int DEDUP_MAX_SIZE = 2048;
    public static final long DEDUP_TTL_MS = 60_000L;

    public static final UUID ZERO_UUID = new UUID(0L, 0L);

    public static final String LOG_DIR = "logs";

    private Constants() {
    }
}
