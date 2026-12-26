# PROTOCOL.md — Giao thức Cầu nối Multicast (BT05 – Nhóm 09)

> Tài liệu này được thống nhất **trước khi viết code** theo yêu cầu của Bài 08 – Lập trình UDP Multicast (BT05: Multicast Relay).

---

## 1. Tham số bắt buộc của Nhóm 09

| Tham số | Giá trị | Ghi chú |
|---|---|---|
| Mã nhóm | `09` | `(09 % 5) + 1 = 5 → BT05` |
| Địa chỉ nhóm Multicast | `239.255.9.1` | Có thể mở rộng `239.255.9.k` nếu cần |
| Cổng Multicast (LAN) | `5090` | `5000 + 10 × 9` |
| Cổng Unicast (Relay-to-Relay) | `5091` | `5090 + 1` |
| Định danh gói tin (Magic + Version) | `M091` | 4 byte ASCII; gói sai định danh phải loại bỏ & ghi log |
| IP TTL mặc định (Multicast) | `1` | Giới hạn trong cùng một mạng LAN |
| Tỉ lệ mất gói giả lập kiểm thử | `5%` | `5% × ((9 mod 3) + 1) = 5%` |
| Giao thức giữa các Relay | `UDP Unicast` | Nhẹ, không giữ kết nối, dễ đo RTT & test mất gói |
| Mô hình mở rộng 3 mạng | `Mesh` | Mỗi Relay cấu hình danh sách peer Relay (`IP:5091`) |

---

## 2. Định dạng gói tin (Binary – Big-Endian)

Mọi gói tin (cả Multicast LAN và Unicast giữa các Relay) dùng chung **một định dạng nhị phân** đóng gói bằng `java.nio.ByteBuffer` (thứ tự byte mặc định: **Big-Endian**).

**Phần đầu cố định (Header): `52 byte`**

| STT | Trường | Số byte | Kiểu | Offset | Ý nghĩa |
|---:|---|---:|---|---:|---|
| 1 | `magic` | 4 | ASCII | 0 | Định danh nhóm + phiên bản, luôn là `"M091"` |
| 2 | `type` | 1 | `byte` | 4 | Loại thông điệp: `1 = MSG`, `2 = PING`, `3 = PONG` |
| 3 | `originId` | 16 | `UUID` | 5 | Định danh duy nhất của `ChatClient` gửi gói gốc (128-bit: `msb` 8B + `lsb` 8B) |
| 4 | `seq` | 4 | `int` | 21 | Số thứ tự tăng dần theo từng `originId` (bắt đầu từ 1), dùng để phát hiện mất/trùng |
| 5 | `timestampMs` | 8 | `long` | 25 | Thời điểm gửi gốc (`System.currentTimeMillis()`), dùng tính RTT và log CSV |
| 6 | `lastRelayId` | 16 | `UUID` | 33 | UUID của Relay gần nhất phát lại gói (`0000...0000` nếu chưa qua Relay nào) |
| 7 | `hopTtl` | 1 | `byte` | 49 | Số hop tối đa ở tầng ứng dụng (mặc định `3`); mỗi Relay giảm `1` trước khi chuyển tiếp |
| 8 | `payloadLen` | 2 | `short` (unsigned) | 50 | Độ dài phần dữ liệu `payload` (byte), tối đa `1400` byte để tránh phân mảnh IP |
| 9 | `payload` | `n` | UTF-8 | 52 | Dữ liệu thông điệp (tùy theo `type`) |

### Quy ước `payload` theo loại thông điệp

| `type` | Tên | Cấu trúc `payload` (UTF-8) | Mục đích |
|---:|---|---|---|
| `1` | `MSG` | `<senderName>\n<message>` | Tin nhắn chat (hỗ trợ tiếng Việt có dấu, có thể chứa dấu cách/`\|`) |
| `2` | `PING` | `<senderName>\n<pingId>` | Yêu cầu đo độ trễ khứ hồi (RTT) trong LAN hoặc xuyên qua Relay |
| `3` | `PONG` | `<responderName>\n<pingId>` | Phản hồi lại `PING` tương ứng (kèm `originId` và `timestampMs` gốc để bên gửi tự tính RTT) |

> **Lưu ý về `PING` / `PONG`:**
> - Khi `ChatClient A` gửi `PING`, gói mang `originId = A`, `timestampMs = t0`, `seq = s`.
> - Khi `ChatClient B` (cùng LAN hoặc khác LAN qua Relay) nhận được `PING` từ `A`, `B` trả về `PONG` có `seq` mới của `B`, `payload` mang `<nameB>\n<targetOriginId>:<origTimestampMs>:<pingId>`.
> - Nhờ vậy `A` nhận được `PONG` và tính chính xác `RTT = now - origTimestampMs` (không bị lệch đồng hồ giữa 2 máy khác nhau).
> - Khi 2 mạng dùng chung kênh `239.255.9.1:5090`, chỉ cần có ít nhất 1 `ChatClient` khác ở mạng đích đang chạy là đo được RTT xuyên Relay.

---

## 3. Sơ đồ thành phần và luồng gói tin

```mermaid
flowchart LR
    subgraph LAN_A["Mạng A (LAN 1)"]
        A1["ChatClient A1 (Swing)"]
        A2["ChatClient A2 (Swing)"]
        RA["Relay A (Console)"]
        A1 <-->|"Multicast UDP\n239.255.9.1:5090 (TTL=1)"| RA
        A2 <-->|"Multicast UDP\n239.255.9.1:5090 (TTL=1)"| RA
    end

    subgraph LAN_B["Mạng B (LAN 2)"]
        RB["Relay B (Console)"]
        B1["ChatClient B1 (Swing)"]
        RB <-->|"Multicast UDP\n239.255.9.1:5090 (TTL=1)"| B1
    end

    subgraph LAN_C["Mạng C (Mở rộng - 3 mạng)"]
        RC["Relay C (Console)"]
        C1["ChatClient C1 (Swing)"]
        RC <-->|"Multicast UDP\n239.255.9.1:5090 (TTL=1)"| C1
    end

    RA <-->|"Unicast UDP :5091\n(VPN / Public IP)"| RB
    RB <-->|"Unicast UDP :5091\n(VPN / Public IP)"| RC
    RA <-->|"Unicast UDP :5091\n(VPN / Public IP)"| RC
```

---

## 4. Quy tắc kiểm tra gói, chống vòng lặp và chống trùng

Cả `ChatClient` và `Relay` đều áp dụng các bước kiểm tra theo đúng thứ tự:

1. **Kiểm tra kích thước & định danh (`magic`):**
   - Nếu `length < 52` hoặc 4 byte đầu khác `"M091"` → **loại bỏ** và **ghi log cảnh báo** (`[DROP][BAD_MAGIC]`).
   - Nếu `payloadLen` không khớp với `length - 52` → **loại bỏ** và ghi log.
2. **Kiểm tra `type` hợp lệ:** Chỉ chấp nhận `1`, `2`, `3`; loại khác → loại bỏ & ghi log.
3. **Bỏ gói của chính mình:**
   - `ChatClient`: nếu `originId == mySessionId` → bỏ qua (tránh hiển thị lặp khi loopback bật).
   - `Relay`: nếu `lastRelayId == myRelayId` → bỏ qua ngay (tránh tự nhận lại gói mình vừa phát ra LAN).
4. **Kiểm tra bộ nhớ chống trùng `(originId, seq)` (Deduplication Cache):**
   - Lưu tối đa `2048` khóa gần nhất, hết hạn sau `60 giây`.
   - Nếu `(originId, seq)` đã có trong cache → **loại bỏ** và tăng bộ đếm `duplicateDropped`.
   - Ngược lại → ghi `(originId, seq)` vào cache và tiếp tục xử lý.
5. **Kiểm tra `hopTtl` (riêng Relay):**
   - Nếu `hopTtl <= 0` → **không chuyển tiếp nữa** và ghi log (`[DROP][HOP_TTL]`).
   - Khi chuyển tiếp (sang peer Relay hoặc phát lại vào LAN), Relay đặt `lastRelayId = myRelayId` và `hopTtl = hopTtl - 1`.

> **Tại sao hai Relay cùng chạy trong một mạng KHÔNG gây vòng lặp?**
> - Khi `A1` gửi gói `(A1, seq=1)`: cả `Relay1` và `Relay2` đều thấy `(A1, seq=1)` và thêm vào cache của riêng mình.
> - `Relay1` đổi `lastRelayId = Relay1` và phát sang mạng B; nếu `Relay2` có nghe thấy lại `(A1, seq=1)` qua LAN hoặc từ Relay B gửi ngược về, cặp `(A1, seq=1)` **đã nằm trong cache** nên bị loại bỏ ngay lập tức.

---

## 5. Kiến trúc luồng (Threads)

### 5.1. `ChatClient` (Swing)
- **EDT (Swing Event Dispatch Thread):** vẽ giao diện, nhận sự kiện nút Gửi / Ping / Chọn card mạng / Vào-Rời nhóm.
- **MulticastReceiverThread:** lặp vô hạn `multicastSocket.receive(dp)`, giải mã gói, kiểm tra chống trùng, đếm gói mất theo `(originId, lastSeq)`, sau đó cập nhật UI qua `SwingUtilities.invokeLater(...)`.

### 5.2. `Relay` (Console)
- **LanReceiverThread:** lắng nghe `239.255.9.1:5090` trên `NetworkInterface` đã chọn. Khi có gói hợp lệ chưa thấy trong cache → đặt `lastRelayId = myRelayId`, `hopTtl--`, gửi **UDP unicast** tới tất cả peer Relay trong danh sách (`IP:5091`).
- **WanReceiverThread:** lắng nghe UDP unicast cổng `5091`. Khi có gói hợp lệ chưa thấy trong cache → đặt `lastRelayId = myRelayId`, `hopTtl--`, phát lại vào nhóm Multicast LAN (`239.255.9.1:5090`) **và** chuyển tiếp tới các peer Relay còn lại (trừ địa chỉ IP:port vừa gửi tới — hỗ trợ topology 3 mạng).
- **StatsReporterThread:** định kỳ mỗi `10 giây` in thống kê lưu lượng (số gói/byte LAN→WAN, WAN→LAN, số gói trùng/sai định danh bị loại) và ghi ra file CSV trong `logs/`.
- **ShutdownHook:** rời nhóm multicast và đóng socket sạch sẽ khi `Ctrl+C`.

---

## 6. Định dạng Log CSV (`logs/`)

- **Relay stats (`logs/relay-<ten>-<timestamp>.csv`):**
  `time_ms,lan_rx_pkts,lan_rx_bytes,wan_tx_pkts,wan_tx_bytes,wan_rx_pkts,wan_rx_bytes,lan_tx_pkts,lan_tx_bytes,dup_dropped,bad_dropped`
- **Client RTT / mất gói (`logs/client-<ten>-<timestamp>.csv`):**
  `event,seq,origin_id,send_ms,recv_ms,rtt_ms,lost_detected`
