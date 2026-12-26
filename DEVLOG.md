# DEVLOG.md — Nhật ký phát triển (BT05 – Nhóm 09)

## 2026-12-25
1. **Đọc yêu cầu & thống nhất tham số Nhóm 09:**
   - Đề tài: BT05 – Cầu nối Multicast giữa hai mạng (Multicast Relay).
   - Tham số: `239.255.9.1`, cổng multicast `5090`, cổng unicast relay `5091`, định danh `M091`, TTL mặc định `1`, tỉ lệ mất gói kiểm thử `5%`.
2. **Thiết kế giao thức (`PROTOCOL.md`):**
   - Thống nhất `ChatClient` dùng Java Swing, `Relay` dùng Console, truyền giữa các Relay bằng UDP unicast cổng `5091`, mô hình mở rộng 3 mạng kiểu Mesh.
   - Thiết kế khung gói tin nhị phân Big-Endian `52 byte` header + payload UTF-8 (`MSG`, `PING`, `PONG`).
   - Thiết kế cơ chế chống vòng lặp & chống trùng bằng `lastRelayId`, cache `(originId, seq)` và `hopTtl`.
3. **Cài đặt lớp nền tảng (`src/bai08/bt05/`):**
   - `Constants.java`, `Packet.java`, `DeduplicationCache.java`, `NetworkUtils.java`.
4. **Cài đặt giao diện đầu cuối (`ChatClientFrame.java`):**
   - Giao diện Java Swing có chọn card mạng, chỉnh TTL trực tiếp, khung chat phân màu (`[LAN]`, `[RELAY]`, `[PING]/[PONG]`, `[DROP]`), thống kê mất/trùng/sai định danh, nút test gói sai `M091` và ghi log CSV.
5. **Cài đặt `MulticastRelay.java`:**
   - Relay Console đa luồng (`LanReceiverThread`, `WanReceiverThread`, `StatsReporterThread`), hỗ trợ Mesh 3 mạng, chống vòng lặp/trùng, thống kê mỗi 10s ra Console và CSV.
6. **Hoàn thiện tài liệu & cấu hình NetBeans:**
   - Cập nhật `main.class=bai08.bt05.ChatClientFrame` trong `nbproject/project.properties`.
   - Viết `README.md` kèm hướng dẫn chạy, tường lửa, Wireshark, clumsy 5% và bảng 8 kịch bản kiểm thử.
