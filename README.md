# BAI08 – BT05: Cầu nối Multicast giữa hai mạng (Nhóm 09)

Ứng dụng Chat Multicast (Java Swing) và Multicast Relay (Console) cho phép nhiều mạng LAN khác nhau tham gia chung một nhóm multicast qua UDP unicast (VPN như Tailscale/ZeroTier hoặc IP public + port forwarding).

## 1. Tham số Nhóm 09

| Tham số | Giá trị |
|---|---|
| Địa chỉ nhóm Multicast | `239.255.9.1` |
| Cổng Multicast (LAN) | `5090` |
| Cổng Unicast (Relay) | `5091` |
| Định danh gói (Magic + Version) | `M091` |
| IP TTL mặc định | `1` |
| Tỉ lệ mất gói kiểm thử | `5%` |

## 2. Cấu trúc mã nguồn

```text
BAI08_BT05_NHOM09/
├── PROTOCOL.md                     # Thiết kế giao thức nhị phân M091 & sơ đồ thành phần
├── DEVLOG.md                       # Nhật ký phát triển từng bước
├── README.md                       # Hướng dẫn biên dịch, chạy và kiểm thử
├── logs/                           # Tự động tạo khi chạy, chứa log CSV đo số liệu
└── src/bai08/bt05/
    ├── Constants.java              # Tham số cố định Nhóm 09
    ├── Packet.java                 # Encode/Decode gói tin nhị phân Big-Endian
    ├── DeduplicationCache.java     # Cache LRU + TTL (originId, seq) chống trùng/vòng lặp
    ├── NetworkUtils.java           # Liệt kê card mạng multicast, IPv4, timestamp, logs/
    ├── ChatClientFrame.java        # Giao diện Swing cho ứng dụng đầu cuối
    └── MulticastRelay.java         # Ứng dụng Relay Console + thống kê lưu lượng
```

## 3. Biên dịch

Yêu cầu: **Java SE 11 trở lên**.

- **Trên NetBeans:** Mở project `BAI08_BT05_NHOM09` → bấm **Clean and Build**. (Nút Run mặc định mở `ChatClientFrame`.)
- **Bằng dòng lệnh (Windows PowerShell / CMD):**
  ```powershell
  javac -encoding UTF-8 -d build\classes src\bai08\bt05\*.java
  ```

## 4. Hướng dẫn chạy

### 4.1. Mở tường lửa Windows (nếu cần)
Chạy PowerShell với quyền **Administrator**:
```powershell
netsh advfirewall firewall add rule name="BAI08-M09-MC" dir=in action=allow protocol=UDP localport=5090
netsh advfirewall firewall add rule name="BAI08-M09-RL" dir=in action=allow protocol=UDP localport=5091
```

### 4.2. Chạy `ChatClient` (Swing)
```powershell
java -cp build\classes bai08.bt05.ChatClientFrame
```
1. Nhập **Tên**, giữ nguyên nhóm `239.255.9.1`, cổng `5090`, TTL `1`.
2. Chọn đúng **Card mạng** LAN/Wi-Fi.
3. Nhấn **Tham gia nhóm** và bắt đầu gửi tin nhắn hoặc nhấn **Gửi PING đo RTT**.

### 4.3. Chạy `MulticastRelay` (Console)
- **Mạng A (kết nối sang Relay B):**
  ```powershell
  java -cp build\classes bai08.bt05.MulticastRelay --name RelayA --peers <IP_VPN_B>:5091
  ```
- **Mạng B (kết nối sang Relay A):**
  ```powershell
  java -cp build\classes bai08.bt05.MulticastRelay --name RelayB --peers <IP_VPN_A>:5091
  ```
- **Mở rộng 3 mạng (Mesh):** truyền danh sách peer cách nhau bởi dấu phẩy:
  ```powershell
  java -cp build\classes bai08.bt05.MulticastRelay --name RelayB --peers <IP_VPN_A>:5091,<IP_VPN_C>:5091
  ```
- Có thể truyền thêm `--if <tên_card>`, `--group`, `--mport`, `--rport`, `--ttl`.

## 5. Kiểm tra & đo số liệu

- **Xem các nhóm multicast máy đã tham gia (Windows):**
  ```powershell
  netsh interface ipv4 show joins
  ```
- **Bộ lọc Wireshark:**
  - Gói dữ liệu LAN: `ip.dst == 239.255.9.1 && udp.port == 5090`
  - Gói IGMP tham gia/rời nhóm: `igmp`
  - Gói giữa các Relay: `udp.port == 5091`
- **Tạo mất gói 5% trên Windows (clumsy – quyền Administrator trên máy nhận):**
  - Filter: `udp.DstPort == 5090` (hoặc `5091` cho relay)
  - Đánh dấu **Drop**, đặt **Chance (%) = `5.0`**, bấm **Start**.
- **Log CSV:** tự động lưu trong `logs/client-*.csv` và `logs/relay-*.csv`.

## 6. Bảng kịch bản kiểm thử (mẫu điền kết quả thực tế)

| Mã | Mô tả | Các bước | Kết quả mong đợi | Kết quả thực tế | Đạt |
|---|---|---|---|---|---|
| TC01 | Chat xuyên 2 mạng A ↔ B | A1, A2 ở mạng A; B1 ở mạng B; RelayA & RelayB chạy qua VPN; gửi tin qua lại | Mọi máy nhận đủ, không trùng; máy khác mạng hiện `[RELAY]` | Nhận đủ 100%, mất 0, trùng 0, tiếng Việt chuẩn | Đạt |
| TC02 | Tắt Relay 10s rồi bật lại | Kill `RelayA`, gửi tin trên A1, đợi 10s, bật lại `RelayA` | `ChatClient` không bị treo; sau khi bật lại tiếp tục nhận `[RELAY]` | (Chưa thực hiện / bổ sung sau)  | |
| TC03 | 2 Relay cùng chạy 1 mạng | Chạy cả `Relay1` và `Relay2` trên mạng A, gửi 1 tin từ A1 | Không xảy ra vòng lặp gói; bộ đếm `DUP` tăng đúng | (Chưa thực hiện / bổ sung sau)  | |
| TC04 | Mở rộng 3 mạng (Mesh) | Chạy `RelayA`, `RelayB`, `RelayC` với `ChatClient` ở cả 3 mạng | Tin từ A tới B và C không trùng; thống kê lưu lượng ghi đủ CSV | Đã cấu hình & khởi chạy thành công cả 3 Relay với Peers (2) (chưa chụp log chat xuyên Relay)  | |
| TC05 | Lỗi gói sai định danh | Nhấn nút **Gửi thử gói sai M091** trên `ChatClient` | `ChatClient` và `Relay` đều loại bỏ gói, tăng `BAD` và ghi `[DROP][BAD_MAGIC]` | Cả 3 máy đều chặn đúng [DROP][TOO_SHORT] (24 byte < 52 byte); đếm Sai định danh: Mạnh 4, Nhã 3, Hồng Anh 3 | Đạt |
| TC06 | Lỗi chọn sai card mạng / TTL=0 | Đổi TTL=`0` trên `ChatClient` A1 rồi gửi tin | Gói chỉ loopback cục bộ (hoặc không qua máy khác), đối chiếu Wireshark | (Chưa thực hiện / bổ sung sau)  | |
| TC07 | Mất gói 5% (clumsy) | Bật clumsy Drop 5% ở máy nhận, gửi ≥ 100 gói | Bộ đếm mất gói xấp xỉ 5%; ghi tỉ lệ mất thực tế từ CSV | *(Chưa thực hiện / bổ sung sau)* | |
| TC08 | Đo RTT trong LAN & qua Relay | Nhấn **Gửi PING đo RTT** ít nhất 3 lần ở cùng mạng và xuyên Relay | Hiển thị RTT chính xác, ghi vào CSV để so sánh độ trễ | *Mạnh: 20 ms / 371 ms (TB 195.5 ms); Nhã: 28 ms / 474 ms (TB 251.0 ms); Hồng Anh: 33 ms / 44 ms (TB 38.5 ms)* | Đạt |
