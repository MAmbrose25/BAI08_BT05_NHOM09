# BÁO CÁO BÀI TẬP NHÓM — BÀI 08: UDP MULTICAST (BT05)

**TRƯỜNG ĐẠI HỌC CÔNG NGHỆ TP.HCM (HUTECH) – KHOA CÔNG NGHỆ THÔNG TIN**

- **Mã nhóm:** `09`
- **Lớp:** `*(điền lớp học phần)*`
- **Đề được giao:** `BT05 – Cầu nối multicast giữa hai mạng (Multicast Relay)`
- **Link kho Git:** `*(điền link Git)*`
- **Link video demo:** `*(điền link Google Drive / video)*`

---

## Thành viên nhóm

| STT | Họ và tên | MSSV | Vai trò | Tỉ lệ đóng góp (%) |
|---:|---|---|---|---:|
| 01 | Mạnh *(điền họ tên đầy đủ)* | *(MSSV)* | *(vai trò / module phụ trách)* | *(...%)* |
| 02 | Trang Nhã *(điền họ tên đầy đủ)* | *(MSSV)* | *(vai trò / module phụ trách)* | *(...%)* |
| 03 | Hồng Anh *(điền họ tên đầy đủ)* | *(MSSV)* | *(vai trò / module phụ trách)* | *(...%)* |

> *(Tổng tỉ lệ đóng góp = 100%, khớp với lịch sử Git và Mục 1.4.)*

---

## Tham số riêng của nhóm

| Địa chỉ nhóm (`239.255.<mã nhóm>.k`) | Cổng multicast (`5000 + 10 × mã nhóm`) | Cổng unicast (`cổng multicast + 1`) | Mã định danh gói (`M + mã nhóm + phiên bản`) | Tỉ lệ mất gói (`5% × ((mã nhóm mod 3) + 1)`) |
|---|---|---|---|---|
| `239.255.9.1` (`239.255.9.1` – `.3`) | `5090` | `5091` | `M091` | `5%` |

---

# YÊU CẦU 1 – THIẾT KẾ VÀ TRIỂN KHAI

## 1.1. Mô hình thử nghiệm

Nhóm triển khai thử nghiệm trên **3 máy vật lý** nằm ở **3 mạng Internet khác nhau** (3 Public IP khác nhau), kết nối qua giải pháp VPN **ZeroTier One** (Network ID: `b9a18a606f31a4a1`, dải IP ảo `10.247.9.0/24`).

| Máy | Hostname / User | IP Wi-Fi (LAN) | IP ZeroTier (VPN) | Public IP | Card mạng dùng | Mạng (Nhóm) | Vai trò |
|---|---|---|---|---|---|---|---|
| Máy 1 (Trang Nhã) | `LAPTOP-CKO93HVS` / `TRANG NHA` | `192.168.1.177` | `10.247.9.117` | `125.235.233.163` | `ZeroTier Virtual Port` (`ethernet_32774`) | Mạng A (`239.255.9.1:5090`) | `ChatClient` + `RelayA` |
| Máy 2 (Mạnh) | `MAmbrose` | `192.168.1.45` | `10.247.9.76` | `2405:4803...192` | `ZeroTier Virtual Port` (`ethernet_32769`) | Mạng B (`239.255.9.2:5090`) | `ChatClient` + `RelayB` |
| Máy 3 (Hồng Anh) | `Admin-PC` / `Admin` | `192.168.1.28` | `10.247.9.205` | `42.113.113.11` | `ZeroTier Virtual Port` (`ethernet_32770`) | Mạng C (`239.255.9.3:5090`) | `ChatClient` + `RelayC` |

### Sơ đồ kiến trúc (Mesh 3 mạng)

```mermaid
flowchart LR
    subgraph A["Mạng A — Trang Nhã (10.247.9.117)"]
        CA["ChatClient (Swing)"] <-->|"Multicast 239.255.9.1:5090 (TTL=1)"| RA["RelayA (Console)"]
    end
    subgraph B["Mạng B — Mạnh (10.247.9.76)"]
        CB["ChatClient (Swing)"] <-->|"Multicast 239.255.9.2:5090 (TTL=1)"| RB["RelayB (Console)"]
    end
    subgraph C["Mạng C — Hồng Anh (10.247.9.205)"]
        CC["ChatClient (Swing)"] <-->|"Multicast 239.255.9.3:5090 (TTL=1)"| RC["RelayC (Console)"]
    end
    RA <-->|"UDP Unicast :5091 (ZeroTier)"| RB
    RB <-->|"UDP Unicast :5091 (ZeroTier)"| RC
    RA <-->|"UDP Unicast :5091 (ZeroTier)"| RC
```

> *(Chèn ảnh `ipconfig` của 3 máy và ảnh danh sách thiết bị ZeroTier tại đây: Hình 1, Hình 2, Hình 3, Hình 4.)*

---

## 1.2. Thiết kế giao thức ứng dụng (định dạng gói tin)

Cả gói **Multicast** (`239.255.9.k:5090`) và gói **Unicast** giữa các Relay (cổng `5091`) dùng chung một định dạng nhị phân **Big-Endian** (đóng gói bằng `java.nio.ByteBuffer`), phần header cố định **52 byte**:

### Gói tin multicast (`239.255.9.k:5090`) & unicast relay (`:5091`)

| Trường | Kích thước (byte) | Kiểu dữ liệu | Ý nghĩa |
|---|---:|---|---|
| Mã định danh (`magic`) | 4 | ASCII | `M091` (nhóm 09, phiên bản 1); gói sai bị loại bỏ và ghi log |
| Loại gói (`type`) | 1 | `byte` | `1 = MSG`, `2 = PING`, `3 = PONG` |
| ID nguồn (`originId`) | 16 | `UUID` | Định danh duy nhất của phiên `ChatClient` gửi gốc |
| Số thứ tự (`seq`) | 4 | `int` | Tăng dần theo từng `originId`, dùng phát hiện mất/trùng |
| Thời điểm gửi (`timestampMs`) | 8 | `long` | `System.currentTimeMillis()`, dùng tính RTT và ghi CSV |
| ID Relay gần nhất (`lastRelayId`) | 16 | `UUID` | `0000...0000` nếu chưa qua Relay; dùng chống vòng lặp |
| `hopTtl` | 1 | `byte` | Số hop tối đa tầng ứng dụng (mặc định `3`), giảm `1` qua mỗi Relay |
| Độ dài payload (`payloadLen`) | 2 | `short` (unsigned) | Số byte phần nội dung (tối đa `1400` byte) |
| Nội dung (`payload`) | `n` | UTF-8 | `MSG`: `<tên>\n<tin nhắn>`; `PING`/`PONG`: `<tên>\n<thông tin đo RTT>` |

**Cơ chế chống vòng lặp và chống trùng:**
- Kiểm tra kích thước tối thiểu `52 byte` và 4 byte đầu phải đúng `"M091"` (sai → loại bỏ & ghi log `[DROP][TOO_SHORT]` / `[DROP][BAD_MAGIC]`).
- `ChatClient` bỏ qua gói có `originId == sessionId` (tránh lặp tin chính mình).
- `Relay` bỏ qua gói có `lastRelayId == myRelayId` và không chuyển tiếp nếu `hopTtl <= 0`.
- Lưu cache LRU + TTL (`DeduplicationCache`, tối đa `2048` khóa, hết hạn `60s`) các cặp `(originId, seq)` đã thấy để loại bỏ gói trùng và ngăn vòng lặp khi 2 Relay chạy cùng một mạng.

---

## 1.3. Kết quả các chức năng

| Chức năng | Cơ bản / Nâng cao | Hoàn thành (Có / Một phần / Không) | Minh chứng |
|---|---|---|---|
| Ứng dụng đầu cuối `ChatClient` (Swing): chọn card mạng, gửi/nhận tin tiếng Việt, đếm mất/trùng/sai định danh | Cơ bản | **Có** | Ảnh 3 cửa sổ `ChatClient` chạy trên 3 máy qua ZeroTier |
| `Relay` (Console) cấu hình Mesh qua UDP unicast `:5091` (`Peers (2)`) | Cơ bản | **Một phần** *(đã cấu hình & chạy đủ 3 Relay `Peers (2)`; chưa chụp log `[RELAY]`/`[LAN->WAN]`)* | Ảnh 3 cửa sổ CMD Relay (`Nha`, `HongAnh`, `Mạnh`) |
| Chống vòng lặp & chống trùng bằng `lastRelayId`, `(originId, seq)`, `hopTtl` | Cơ bản | **Có** *(đã cài đặt trong `DeduplicationCache` & `MulticastRelay`; chưa chụp kịch bản 2 Relay chung 1 mạng)* | Mã nguồn `DeduplicationCache.java`, `MulticastRelay.java` |
| Mở rộng 3 mạng (Mesh 3 Relay) + thống kê lưu lượng định kỳ 10s ra CSV | Nâng cao | **Một phần** *(đã cấu hình 3 Relay `.1/.2/.3`, có dòng `[STATS]` CSV)* | Ảnh 3 cửa sổ Relay `Peers (2)` |
| Thử gửi multicast trực tiếp qua VPN (ZeroTier) không dùng Relay | Nâng cao | **Có** | 3 ảnh `ChatClient` cùng nhóm `239.255.9.1` hiện `[LAN]`, RTT & `DROP` |
| Đo độ trễ khứ hồi (RTT) bằng `PING`/`PONG` | Nâng cao | **Có** *(đã đo trực tiếp qua ZeroTier; chưa đo riêng xuyên Relay)* | RTT thực tế trên cả 3 ảnh `ChatClient` |

---

## 1.4. Giải thích mã nguồn

| Lớp / phương thức | Chức năng | Thành viên viết |
|---|---|---|
| `Constants.java` | Khai báo tham số cố định của Nhóm 09 (`M091`, `239.255.9.1`, `5090`, `5091`, TTL `1`, `hopTtl` `3`) | *(điền tên)* |
| `Packet.java` (`encode`, `decode`, `forwardedBy`) | Đóng gói/giải mã gói tin nhị phân Big-Endian, kiểm tra `magic`/độ dài/loại gói, giảm `hopTtl` và gắn `lastRelayId` khi Relay chuyển tiếp | *(điền tên)* |
| `DeduplicationCache.java` (`markIfNew`) | Cache LRU + TTL thread-safe lưu `(originId, seq)` để loại bỏ gói trùng và chống vòng lặp | *(điền tên)* |
| `NetworkUtils.java` (`listMulticastInterfaces`, `getFirstIpv4`) | Liệt kê các card mạng đang bật, hỗ trợ multicast, có IPv4 (lọc bỏ card filter ảo của Windows) | *(điền tên)* |
| `ChatClientFrame.java` (`joinGroup`, `receiveLoop`, `sendChatMessage`, `sendPing`, `handlePong`) | Giao diện Swing, luồng nhận `MulticastSocket.receive()`, cập nhật UI qua `SwingUtilities.invokeLater()`, đo RTT, test gói sai `M091`, ghi log CSV | *(điền tên)* |
| `MulticastRelay.java` (`lanReceiveLoop`, `wanReceiveLoop`, `statsLoop`, `stop`) | Relay Console 3 luồng: nghe multicast LAN chuyển unicast `:5091`, nghe unicast phát lại vào LAN & peer khác (Mesh), thống kê lưu lượng 10s/lần và ghi CSV | *(điền tên)* |

---

# YÊU CẦU 2 – KIỂM THỬ VÀ ĐÁNH GIÁ

## 2.1. Bảng kiểm thử

| Mã | Mô tả | Các bước | Kết quả mong đợi | Kết quả thực tế | Đạt | Người chạy / minh chứng |
|---|---|---|---|---|---|---|
| TC01 | Giao tiếp 3 máy qua ZeroTier (multicast trực tiếp) | 3 máy (`Mạnh`, `Nhã`, `Hồng Anh`) mở `ChatClient` chọn card ZeroTier, cùng vào nhóm `239.255.9.1:5090`, gửi tin tiếng Việt | Cả 3 máy nhận đủ tin, hiển thị `[LAN]`, không mất/trùng | Nhận đủ 100%, mất `0`, trùng `0`, tiếng Việt chuẩn | **Đạt** | 3 máy / Ảnh `ChatClient` nhóm `.1` |
| TC02 | Tắt Relay 10 giây rồi bật lại | `Ctrl+C` trên 1 Relay, gửi tin từ `ChatClient`, chờ 10s rồi bật lại Relay | `ChatClient` không bị treo; bật lại tiếp tục chuyển tiếp `[RELAY]` | *(Chưa thực hiện / bổ sung sau)* | — | — |
| TC03 | Cố ý chạy 2 Relay cùng trong 1 mạng | Chạy 2 tiến trình Relay cùng nhóm multicast trên cùng 1 mạng, gửi tin | Không xảy ra vòng lặp gói; bộ đếm `DUP` tăng đúng | *(Chưa thực hiện / bổ sung sau)* | — | — |
| TC04 | Mở rộng 3 mạng Mesh (`.1`, `.2`, `.3`) qua Relay | Chạy 3 Relay (`Nha`, `Mạnh`, `HongAnh`) với `Peers (2)` ở 3 nhóm riêng, gửi tin & PING | 2 máy còn lại nhận `[RELAY]` không trùng; console hiện `[LAN->WAN]`, `[WAN->LAN]` | Đã cấu hình & khởi chạy thành công cả 3 Relay với `Peers (2)` *(chưa chụp log chat xuyên Relay)* | **Một phần** | 3 máy / Ảnh 3 cửa sổ CMD Relay |
| TC05 | Gửi gói sai định danh (`M091`) | Nhấn nút **Gửi thử gói sai M091** trên cả 3 máy | Tất cả máy loại bỏ gói, tăng `Sai định danh` và ghi log `[DROP]` | Cả 3 máy đều chặn đúng `[DROP][TOO_SHORT]` (24 byte < 52 byte); đếm `Sai định danh`: Mạnh `4`, Nhã `3`, Hồng Anh `3` | **Đạt** | 3 máy / Ảnh `ChatClient` |
| TC06 | Đặt `TTL = 0` | Chỉnh spinner `TTL = 0` trên `ChatClient` rồi gửi tin | Gói không đi ra máy khác (đối chiếu Wireshark) | *(Chưa thực hiện / bổ sung sau)* | — | — |
| TC07 | Tạo mất gói giả lập `5%` (`clumsy`) | Bật `clumsy` (filter `udp.DstPort == 5090`, Drop `5.0%`), gửi ≥ 100 gói | Tỉ lệ mất gói thực tế ≈ `5%` | *(Chưa thực hiện / bổ sung sau)* | — | — |
| TC08 | Đo RTT (`PING`/`PONG`) qua ZeroTier | Nhấn **Gửi PING đo RTT** trên cả 3 máy khi cùng nhóm `239.255.9.1` | Hiển thị RTT và RTT trung bình, ghi CSV | Mạnh: `20 ms` / `371 ms` (TB **`195.5 ms`**); Nhã: `28 ms` / `474 ms` (TB **`251.0 ms`**); Hồng Anh: `33 ms` / `44 ms` (TB **`38.5 ms`**) | **Đạt** | 3 máy / Ảnh `ChatClient` + `logs/client-*.csv` |

---

## 2.2. Số liệu đo

**Điều kiện đo:** 3 máy vật lý ở 3 mạng Internet khác nhau (`10.247.9.76`, `10.247.9.117`, `10.247.9.205`), kết nối qua **ZeroTier One** (`b9a18a606f31a4a1`), nhóm `239.255.9.1:5090`, TTL = `1`, định dạng gói `M091`.

| Chỉ số (đơn vị) | `0%` mất gói (thực tế) | `5%` mất gói (`clumsy`) | Ghi chú / tệp log |
|---|---:|---:|---|
| Số gói gửi / nhận — Mạnh | `8 / 10` | *(chưa đo)* | `logs\client-M_nh-20261226-184150.csv` |
| Số gói gửi / nhận — Nhã | `6 / 8` | *(chưa đo)* | `logs\client-Nha-20261226-184148.csv` |
| Số gói gửi / nhận — Hồng Anh | `6 / 9` | *(chưa đo)* | `logs\client-kh__ng_h_ng_anh-20261226-184133.csv` |
| Tỉ lệ mất gói thực tế (%) | `0%` (`0` gói mất trên cả 3 máy) | *(chưa đo)* | Theo bộ đếm `Phát hiện mất` trên `ChatClient` |
| Số gói trùng bị loại (`DUP`) | `0` | *(chưa đo)* | Theo bộ đếm `Bỏ gói trùng` trên `ChatClient` |
| Số gói sai định danh bị loại (`BAD`) | Mạnh: `4`, Nhã: `3`, Hồng Anh: `3` | *(chưa đo)* | Log `[DROP][TOO_SHORT]` (24 byte) |
| RTT trung bình — Mạnh (ms) | **`195.5 ms`** (`20 ms` đến Hồng Anh, `371 ms` đến Nhã) | *(chưa đo)* | 2 mẫu `PONG` qua ZeroTier |
| RTT trung bình — Nhã (ms) | **`251.0 ms`** (`28 ms` đến Hồng Anh, `474 ms` đến Mạnh) | *(chưa đo)* | 2 mẫu `PONG` qua ZeroTier |
| RTT trung bình — Hồng Anh (ms) | **`38.5 ms`** (`33 ms` đến Mạnh, `44 ms` đến Nhã) | *(chưa đo)* | 2 mẫu `PONG` qua ZeroTier |

> **Nhận xét về RTT:** Cặp `Mạnh ↔ Hồng Anh` (`20–33 ms`) và `Nhã ↔ Hồng Anh` (`28–44 ms`) có độ trễ thấp, ổn định; riêng cặp `Mạnh ↔ Nhã` có RTT cao hơn (`371–474 ms`) do khác tuyến định tuyến / độ trễ đường truyền giữa hai ISP hoặc ZeroTier đi qua máy chủ trung gian (relay) thay vì kết nối P2P trực tiếp.

---

## 2.3. Trả lời câu hỏi phân tích của đề

**Câu 1: Vì sao multicast không đi qua Internet và (theo thử nghiệm) có đi qua VPN nhóm dùng không? Relay của nhóm giống và khác gì giải pháp CDN, overlay?**

- **Vì sao multicast không đi qua Internet?**
  - Các địa chỉ multicast cục bộ như `239.255.x.x` (Administratively Scoped) chỉ có phạm vi trong một mạng LAN. Các router trên Internet mặc định không duy trì bảng định tuyến multicast toàn cầu (IP Multicast đòi hỏi hạ tầng PIM/DVMRP phức tạp, tốn bộ nhớ và dễ bị lạm dụng khuếch đại lưu lượng/DDoS).
- **Có đi qua VPN nhóm dùng (ZeroTier) không?**
  - **CÓ.** Trong thử nghiệm thực tế trên 3 máy ở 3 mạng Internet khác nhau (`10.247.9.76`, `10.247.9.117`, `10.247.9.205`) cùng tham gia nhóm `239.255.9.1:5090`, cả 3 máy đều nhận trực tiếp tin nhắn `[LAN]`, phản hồi `PING`/`PONG` (RTT `20–474 ms`) và gói lỗi mà không cần Relay. Lý do là **ZeroTier là VPN Layer 2**, giả lập một switch Ethernet ảo nên chuyển tiếp được cả gói broadcast/multicast giữa các thành viên trong cùng mạng ảo.
  - Để kiểm chứng cơ chế chuyển tiếp qua Relay ngay trên ZeroTier, nhóm tách thành 3 nhóm multicast logic riêng (`239.255.9.1`, `.2`, `.3`) để `RelayA`, `RelayB`, `RelayC` cầu nối qua UDP unicast cổng `5091`.
- **So sánh Relay của nhóm với CDN và overlay:**
  - *Giống nhau:* đều là mô hình chuyển tiếp ở tầng ứng dụng (**application-layer overlay**) chạy trên nền hạ tầng IP/unicast sẵn có để vượt qua giới hạn định tuyến mạng.
  - *Khác nhau:* Relay của nhóm chỉ có quy mô nhỏ, cấu hình thủ công danh sách peer (`--peers`), không lưu trữ cache nội dung và không có định tuyến tối ưu/cân bằng tải; trong khi **CDN** là mạng máy chủ phân tán lớn có bộ nhớ đệm gần người dùng và định tuyến thông minh, còn **overlay network** (như ZeroTier, BitTorrent, Chord) thường có cơ chế tự khám phá node và chịu lỗi tự động.

**Câu 2: Với *M* máy ở mạng B, lưu lượng qua Internet khi dùng relay so với khi mỗi máy ở B nhận unicast trực tiếp từ nguồn là bao nhiêu?**

Giả sử mỗi gói tin có kích thước `S` byte:
- **Khi mỗi máy ở mạng B nhận unicast trực tiếp từ nguồn (mạng A):** máy gửi phải truyền **`M`** bản sao riêng biệt qua Internet → tổng lưu lượng WAN từ A sang B là **`M × S` byte** (tăng tuyến tính theo *M*).
- **Khi dùng Multicast Relay:** `RelayA` chỉ gửi **đúng `1` bản sao** qua Internet (unicast cổng `5091`) tới `RelayB`, sau đó `RelayB` phát lại bằng **1 gói multicast LAN** tới cả `M` máy trong mạng B → tổng lưu lượng qua Internet chỉ là **`1 × S` byte** (không phụ thuộc vào *M*), tiết kiệm được **`(M - 1) × S` byte** (tức gấp **`M` lần**).

---

# TỰ ĐÁNH GIÁ CỦA NHÓM

| Thành phần | Điểm tối đa | Nhóm tự chấm | Giải thích ngắn |
|---|---:|---:|---|
| Sản phẩm | 5,0 | *(nhóm tự điền)* | Đã hoàn thiện `ChatClient` (Swing), `MulticastRelay` (Console Mesh 3 mạng), giao thức `M091`, chống trùng/vòng lặp, đo RTT và ghi CSV |
| Kiểm thử | 2,0 | *(nhóm tự điền)* | Đã chạy thực tế trên 3 máy thật qua ZeroTier, đo RTT, test gói sai `M091`; còn thiếu ảnh `clumsy` 5%, `TTL=0`, kill Relay 10s, 2 Relay chung mạng |
| Video demo / trình bày tại lớp | 3,0 | *(nhóm tự điền)* | *(ghi theo thực tế)* |
| **TỔNG** | **10,0** | *(tổng)* | |

HẾT
