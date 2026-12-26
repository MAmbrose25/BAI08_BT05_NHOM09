package bai08.bt05;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/**
 * Gói tin nhị phân Big-Endian dùng chung giữa ChatClient và Relay (BT05 - Nhóm 09).
 *
 * Header cố định 52 byte:
 * [0..3]   magic       (4B ASCII "M091")
 * [4]      type        (1B: 1=MSG, 2=PING, 3=PONG)
 * [5..20]  originId    (16B UUID)
 * [21..24] seq         (4B int)
 * [25..32] timestampMs (8B long)
 * [33..48] lastRelayId (16B UUID, ZERO_UUID nếu chưa qua relay)
 * [49]     hopTtl      (1B)
 * [50..51] payloadLen  (2B unsigned short)
 * [52..]   payload     (nB UTF-8)
 */
public class Packet {

    public enum Type {
        MSG((byte) 1),
        PING((byte) 2),
        PONG((byte) 3);

        private final byte code;

        Type(byte code) {
            this.code = code;
        }

        public byte getCode() {
            return code;
        }

        public static Type fromCode(byte code) {
            for (Type t : values()) {
                if (t.code == code) {
                    return t;
                }
            }
            return null;
        }
    }

    public static class PacketFormatException extends Exception {
        private final String reason;

        public PacketFormatException(String reason, String message) {
            super(message);
            this.reason = reason;
        }

        public String getReason() {
            return reason;
        }
    }

    private final Type type;
    private final UUID originId;
    private final int seq;
    private final long timestampMs;
    private final UUID lastRelayId;
    private final byte hopTtl;
    private final byte[] payload;

    public Packet(Type type, UUID originId, int seq, long timestampMs,
                  UUID lastRelayId, byte hopTtl, byte[] payload) {
        this.type = type;
        this.originId = originId;
        this.seq = seq;
        this.timestampMs = timestampMs;
        this.lastRelayId = (lastRelayId == null) ? Constants.ZERO_UUID : lastRelayId;
        this.hopTtl = hopTtl;
        this.payload = (payload == null) ? new byte[0] : payload;
    }

    public static Packet createUtf8(Type type, UUID originId, int seq, String text) {
        byte[] data = (text == null) ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
        if (data.length > Constants.MAX_PAYLOAD_BYTES) {
            data = Arrays.copyOf(data, Constants.MAX_PAYLOAD_BYTES);
        }
        return new Packet(
                type,
                originId,
                seq,
                System.currentTimeMillis(),
                Constants.ZERO_UUID,
                Constants.DEFAULT_HOP_TTL,
                data
        );
    }

    /**
     * Tạo bản sao của gói khi Relay chuyển tiếp: cập nhật lastRelayId và giảm hopTtl đi 1.
     */
    public Packet forwardedBy(UUID relayId) {
        return new Packet(
                this.type,
                this.originId,
                this.seq,
                this.timestampMs,
                relayId,
                (byte) Math.max(0, this.hopTtl - 1),
                this.payload
        );
    }

    public byte[] encode() {
        if (payload.length > Constants.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException(
                    "Payload vượt giới hạn " + Constants.MAX_PAYLOAD_BYTES + " byte: " + payload.length);
        }
        ByteBuffer buf = ByteBuffer.allocate(Constants.HEADER_SIZE + payload.length);
        buf.put(Constants.MAGIC_BYTES);
        buf.put(type.getCode());
        buf.putLong(originId.getMostSignificantBits());
        buf.putLong(originId.getLeastSignificantBits());
        buf.putInt(seq);
        buf.putLong(timestampMs);
        buf.putLong(lastRelayId.getMostSignificantBits());
        buf.putLong(lastRelayId.getLeastSignificantBits());
        buf.put(hopTtl);
        buf.putShort((short) payload.length);
        buf.put(payload);
        return buf.array();
    }

    public static Packet decode(byte[] raw, int offset, int length) throws PacketFormatException {
        if (raw == null || length < Constants.HEADER_SIZE) {
            throw new PacketFormatException("TOO_SHORT",
                    "Gói quá ngắn: " + length + " byte (tối thiểu " + Constants.HEADER_SIZE + ")");
        }

        ByteBuffer buf = ByteBuffer.wrap(raw, offset, length);
        byte[] magic = new byte[4];
        buf.get(magic);
        if (!Arrays.equals(magic, Constants.MAGIC_BYTES)) {
            String found = new String(magic, StandardCharsets.US_ASCII);
            throw new PacketFormatException("BAD_MAGIC",
                    "Sai định danh: '" + found + "' (cần '" + Constants.MAGIC + "')");
        }

        byte typeCode = buf.get();
        Type type = Type.fromCode(typeCode);
        if (type == null) {
            throw new PacketFormatException("BAD_TYPE", "Loại gói không hợp lệ: " + typeCode);
        }

        UUID originId = new UUID(buf.getLong(), buf.getLong());
        int seq = buf.getInt();
        long timestampMs = buf.getLong();
        UUID lastRelayId = new UUID(buf.getLong(), buf.getLong());
        byte hopTtl = buf.get();
        int payloadLen = Short.toUnsignedInt(buf.getShort());

        if (payloadLen > Constants.MAX_PAYLOAD_BYTES || payloadLen != length - Constants.HEADER_SIZE) {
            throw new PacketFormatException("BAD_LENGTH",
                    "Độ dài payload không khớp: header=" + payloadLen
                            + ", thực tế=" + (length - Constants.HEADER_SIZE));
        }

        byte[] payload = new byte[payloadLen];
        if (payloadLen > 0) {
            buf.get(payload);
        }

        return new Packet(type, originId, seq, timestampMs, lastRelayId, hopTtl, payload);
    }

    public Type getType() {
        return type;
    }

    public UUID getOriginId() {
        return originId;
    }

    public int getSeq() {
        return seq;
    }

    public long getTimestampMs() {
        return timestampMs;
    }

    public UUID getLastRelayId() {
        return lastRelayId;
    }

    public byte getHopTtl() {
        return hopTtl;
    }

    public byte[] getPayload() {
        return payload;
    }

    public String getPayloadAsUtf8() {
        return new String(payload, StandardCharsets.UTF_8);
    }

    public String shortOriginId() {
        return originId.toString().substring(0, 8);
    }
}
