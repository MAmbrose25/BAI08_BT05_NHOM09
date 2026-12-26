package bai08.bt05;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ứng dụng Relay Console (BT05 - Nhóm 09).
 *
 * Chức năng:
 * - Tham gia nhóm Multicast LAN (239.255.9.1:5090) trên card mạng được chọn.
 * - Nhận gói từ LAN và chuyển tiếp qua UDP unicast (cổng 5091) tới các peer Relay khác.
 * - Nhận gói từ peer Relay và phát lại vào nhóm Multicast LAN (và chuyển tiếp tới peer khác).
 * - Chống vòng lặp & chống trùng bằng lastRelayId, DeduplicationCache (originId, seq) và hopTtl.
 * - Thống kê lưu lượng định kỳ mỗi 10 giây ra Console và CSV trong thư mục logs/.
 *
 * Ví dụ chạy:
 *   java -cp build\classes bai08.bt05.MulticastRelay --name RelayA --peers 100.64.0.2:5091
 *   java -cp build\classes bai08.bt05.MulticastRelay --name RelayB --peers 100.64.0.1:5091,100.64.0.3:5091
 */
public class MulticastRelay {

    private final String name;
    private final UUID relayId = UUID.randomUUID();
    private final InetAddress groupAddr;
    private final int multicastPort;
    private final int relayPort;
    private final int ipTtl;
    private final NetworkInterface nif;
    private final List<InetSocketAddress> peers;

    private final DeduplicationCache dedupCache = new DeduplicationCache();
    private final AtomicBoolean running = new AtomicBoolean(true);

    // --- Sockets ---
    private MulticastSocket lanRxSocket;
    private MulticastSocket lanTxSocket;
    private DatagramSocket wanSocket;

    // --- Stats ---
    private final AtomicLong lanRxPkts = new AtomicLong();
    private final AtomicLong lanRxBytes = new AtomicLong();
    private final AtomicLong wanTxPkts = new AtomicLong();
    private final AtomicLong wanTxBytes = new AtomicLong();
    private final AtomicLong wanRxPkts = new AtomicLong();
    private final AtomicLong wanRxBytes = new AtomicLong();
    private final AtomicLong lanTxPkts = new AtomicLong();
    private final AtomicLong lanTxBytes = new AtomicLong();
    private final AtomicLong dupDropped = new AtomicLong();
    private final AtomicLong badDropped = new AtomicLong();
    private final AtomicLong hopDropped = new AtomicLong();

    private PrintWriter csvWriter;
    private String csvPath = "";

    public MulticastRelay(String name, String groupStr, int multicastPort, int relayPort,
                          int ipTtl, NetworkInterface nif, List<InetSocketAddress> peers) throws IOException {
        this.name = name;
        this.groupAddr = InetAddress.getByName(groupStr);
        this.multicastPort = multicastPort;
        this.relayPort = relayPort;
        this.ipTtl = ipTtl;
        this.nif = nif;
        this.peers = peers;
    }

    public void start() throws IOException {
        if (!groupAddr.isMulticastAddress()) {
            throw new IllegalArgumentException("Địa chỉ không phải multicast: " + groupAddr.getHostAddress());
        }

        lanRxSocket = new MulticastSocket(multicastPort);
        lanRxSocket.joinGroup(new InetSocketAddress(groupAddr, multicastPort), nif);

        lanTxSocket = new MulticastSocket();
        lanTxSocket.setNetworkInterface(nif);
        lanTxSocket.setTimeToLive(ipTtl);

        wanSocket = new DatagramSocket(relayPort);

        openCsvLog();
        printBanner();

        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "RelayShutdownHook"));

        Thread lanThread = new Thread(this::lanReceiveLoop, "LanReceiverThread");
        Thread wanThread = new Thread(this::wanReceiveLoop, "WanReceiverThread");
        Thread statsThread = new Thread(this::statsLoop, "StatsReporterThread");

        lanThread.start();
        wanThread.start();
        statsThread.start();

        try {
            lanThread.join();
            wanThread.join();
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        System.out.println("\n[" + NetworkUtils.nowTime() + "] [" + name + "] Đang dừng Relay...");
        printAndLogStats();

        if (lanRxSocket != null) {
            try {
                lanRxSocket.leaveGroup(new InetSocketAddress(groupAddr, multicastPort), nif);
            } catch (IOException ignored) {
            }
            lanRxSocket.close();
        }
        if (lanTxSocket != null) {
            lanTxSocket.close();
        }
        if (wanSocket != null) {
            wanSocket.close();
        }
        synchronized (this) {
            if (csvWriter != null) {
                csvWriter.close();
                csvWriter = null;
            }
        }
        System.out.println("[" + NetworkUtils.nowTime() + "] [" + name + "] Đã dừng sạch sẽ.");
    }

    private void printBanner() {
        System.out.println("==========================================================");
        System.out.println("  BT05 NHÓM 09 - MULTICAST RELAY (" + Constants.MAGIC + ")");
        System.out.println("  Tên Relay     : " + name);
        System.out.println("  Relay ID      : " + relayId);
        System.out.println("  Card mạng     : " + NetworkUtils.formatInterface(nif));
        System.out.println("  Multicast LAN : " + groupAddr.getHostAddress() + ":" + multicastPort + " (IP TTL=" + ipTtl + ")");
        System.out.println("  Unicast WAN   : 0.0.0.0:" + relayPort);
        System.out.println("  Peers (" + peers.size() + ")     : " + formatPeers());
        System.out.println("  CSV Log       : " + csvPath);
        System.out.println("  (Nhấn Ctrl+C để dừng)");
        System.out.println("==========================================================");
    }

    private String formatPeers() {
        if (peers.isEmpty()) {
            return "(chưa cấu hình)";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < peers.size(); i++) {
            if (i > 0) sb.append(", ");
            InetSocketAddress p = peers.get(i);
            sb.append(p.getAddress().getHostAddress()).append(":").append(p.getPort());
        }
        return sb.toString();
    }

    private void lanReceiveLoop() {
        byte[] buf = new byte[Constants.MAX_PACKET_BYTES];
        while (running.get()) {
            try {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                lanRxSocket.receive(dp);
                String src = dp.getAddress().getHostAddress() + ":" + dp.getPort();

                Packet pkt;
                try {
                    pkt = Packet.decode(dp.getData(), dp.getOffset(), dp.getLength());
                } catch (Packet.PacketFormatException ex) {
                    badDropped.incrementAndGet();
                    System.out.println("[" + NetworkUtils.nowTime() + "] [DROP][LAN][" + ex.getReason()
                            + "] từ " + src + " - " + ex.getMessage());
                    continue;
                }

                // Bỏ qua gói do chính Relay này vừa phát ra LAN
                if (relayId.equals(pkt.getLastRelayId())) {
                    continue;
                }

                // Chống trùng & chống vòng lặp (originId, seq)
                if (!dedupCache.markIfNew(pkt.getOriginId(), pkt.getSeq())) {
                    dupDropped.incrementAndGet();
                    continue;
                }

                lanRxPkts.incrementAndGet();
                lanRxBytes.addAndGet(dp.getLength());

                if (pkt.getHopTtl() <= 0) {
                    hopDropped.incrementAndGet();
                    System.out.println("[" + NetworkUtils.nowTime() + "] [DROP][HOP_TTL] LAN "
                            + pkt.getType() + " #" + pkt.getSeq() + " origin=" + pkt.shortOriginId());
                    continue;
                }

                Packet fwd = pkt.forwardedBy(relayId);
                byte[] out = fwd.encode();
                int forwardedTo = 0;
                for (InetSocketAddress peer : peers) {
                    try {
                        wanSocket.send(new DatagramPacket(out, out.length, peer));
                        wanTxPkts.incrementAndGet();
                        wanTxBytes.addAndGet(out.length);
                        forwardedTo++;
                    } catch (IOException ex) {
                        System.out.println("[" + NetworkUtils.nowTime() + "] [WARN] Gửi tới peer "
                                + peer + " lỗi: " + ex.getMessage());
                    }
                }

                System.out.println("[" + NetworkUtils.nowTime() + "] [LAN->WAN] " + pkt.getType()
                        + " #" + pkt.getSeq() + " origin=" + pkt.shortOriginId()
                        + " hopTtl=" + fwd.getHopTtl() + " -> " + forwardedTo + " peer(s)");
            } catch (IOException ex) {
                if (running.get()) {
                    System.out.println("[" + NetworkUtils.nowTime() + "] [ERR][LAN] " + ex.getMessage());
                }
            }
        }
    }

    private void wanReceiveLoop() {
        byte[] buf = new byte[Constants.MAX_PACKET_BYTES];
        while (running.get()) {
            try {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                wanSocket.receive(dp);
                InetSocketAddress senderPeer = (InetSocketAddress) dp.getSocketAddress();
                String src = dp.getAddress().getHostAddress() + ":" + dp.getPort();

                Packet pkt;
                try {
                    pkt = Packet.decode(dp.getData(), dp.getOffset(), dp.getLength());
                } catch (Packet.PacketFormatException ex) {
                    badDropped.incrementAndGet();
                    System.out.println("[" + NetworkUtils.nowTime() + "] [DROP][WAN][" + ex.getReason()
                            + "] từ " + src + " - " + ex.getMessage());
                    continue;
                }

                if (relayId.equals(pkt.getLastRelayId())) {
                    continue;
                }

                if (!dedupCache.markIfNew(pkt.getOriginId(), pkt.getSeq())) {
                    dupDropped.incrementAndGet();
                    continue;
                }

                wanRxPkts.incrementAndGet();
                wanRxBytes.addAndGet(dp.getLength());

                if (pkt.getHopTtl() <= 0) {
                    hopDropped.incrementAndGet();
                    System.out.println("[" + NetworkUtils.nowTime() + "] [DROP][HOP_TTL] WAN "
                            + pkt.getType() + " #" + pkt.getSeq() + " origin=" + pkt.shortOriginId());
                    continue;
                }

                Packet fwd = pkt.forwardedBy(relayId);
                byte[] out = fwd.encode();

                // 1. Phát lại vào nhóm Multicast LAN nội bộ
                lanTxSocket.send(new DatagramPacket(out, out.length, groupAddr, multicastPort));
                lanTxPkts.incrementAndGet();
                lanTxBytes.addAndGet(out.length);

                // 2. Chuyển tiếp tới các peer còn lại (hỗ trợ mô hình 3 mạng)
                int otherPeers = 0;
                for (InetSocketAddress peer : peers) {
                    if (isSamePeer(peer, senderPeer)) {
                        continue;
                    }
                    try {
                        wanSocket.send(new DatagramPacket(out, out.length, peer));
                        wanTxPkts.incrementAndGet();
                        wanTxBytes.addAndGet(out.length);
                        otherPeers++;
                    } catch (IOException ex) {
                        System.out.println("[" + NetworkUtils.nowTime() + "] [WARN] Chuyển tiếp peer "
                                + peer + " lỗi: " + ex.getMessage());
                    }
                }

                System.out.println("[" + NetworkUtils.nowTime() + "] [WAN->LAN] " + pkt.getType()
                        + " #" + pkt.getSeq() + " origin=" + pkt.shortOriginId()
                        + " từ " + src + " hopTtl=" + fwd.getHopTtl()
                        + (otherPeers > 0 ? " (+relay " + otherPeers + " peer)" : ""));
            } catch (IOException ex) {
                if (running.get()) {
                    System.out.println("[" + NetworkUtils.nowTime() + "] [ERR][WAN] " + ex.getMessage());
                }
            }
        }
    }

    private boolean isSamePeer(InetSocketAddress a, InetSocketAddress b) {
        if (a == null || b == null || a.getAddress() == null || b.getAddress() == null) {
            return false;
        }
        return a.getAddress().equals(b.getAddress()) && a.getPort() == b.getPort();
    }

    private void statsLoop() {
        while (running.get()) {
            try {
                Thread.sleep(10_000L);
            } catch (InterruptedException ignored) {
                break;
            }
            if (running.get()) {
                printAndLogStats();
            }
        }
    }

    private synchronized void printAndLogStats() {
        long now = System.currentTimeMillis();
        long lrxP = lanRxPkts.get(), lrxB = lanRxBytes.get();
        long wtxP = wanTxPkts.get(), wtxB = wanTxBytes.get();
        long wrxP = wanRxPkts.get(), wrxB = wanRxBytes.get();
        long ltxP = lanTxPkts.get(), ltxB = lanTxBytes.get();
        long dup = dupDropped.get(), bad = badDropped.get();

        System.out.printf("[%s] [STATS] LAN_RX=%dp(%dB) WAN_TX=%dp(%dB) | WAN_RX=%dp(%dB) LAN_TX=%dp(%dB) | DUP=%d BAD=%d HOP=%d%n",
                NetworkUtils.nowTime(), lrxP, lrxB, wtxP, wtxB, wrxP, wrxB, ltxP, ltxB, dup, bad, hopDropped.get());

        if (csvWriter != null) {
            csvWriter.println(now + "," + lrxP + "," + lrxB + "," + wtxP + "," + wtxB
                    + "," + wrxP + "," + wrxB + "," + ltxP + "," + ltxB + "," + dup + "," + bad);
            csvWriter.flush();
        }
    }

    private void openCsvLog() {
        try {
            File dir = NetworkUtils.ensureLogDir();
            String safeName = name.replaceAll("[^a-zA-Z0-9_-]", "_");
            File file = new File(dir, "relay-" + safeName + "-" + NetworkUtils.fileTimestamp() + ".csv");
            csvWriter = new PrintWriter(new FileWriter(file, true));
            csvWriter.println("time_ms,lan_rx_pkts,lan_rx_bytes,wan_tx_pkts,wan_tx_bytes,wan_rx_pkts,wan_rx_bytes,lan_tx_pkts,lan_tx_bytes,dup_dropped,bad_dropped");
            csvWriter.flush();
            csvPath = file.getPath();
        } catch (IOException ex) {
            csvWriter = null;
            csvPath = "(không ghi được)";
        }
    }

    private static List<InetSocketAddress> parsePeers(String raw, int defaultPort) throws IOException {
        List<InetSocketAddress> list = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return list;
        }
        String[] tokens = raw.split(",");
        for (String t : tokens) {
            String item = t.trim();
            if (item.isEmpty()) continue;
            String host = item;
            int port = defaultPort;
            int colon = item.lastIndexOf(':');
            if (colon > 0 && colon < item.length() - 1) {
                host = item.substring(0, colon).trim();
                port = Integer.parseInt(item.substring(colon + 1).trim());
            }
            list.add(new InetSocketAddress(InetAddress.getByName(host), port));
        }
        return list;
    }

    private static NetworkInterface chooseInterface(String requestedName) throws SocketException {
        List<NetworkInterface> list = NetworkUtils.listMulticastInterfaces();
        if (list.isEmpty()) {
            throw new SocketException("Không tìm thấy card mạng nào hỗ trợ multicast.");
        }
        if (requestedName != null && !requestedName.isEmpty()) {
            for (NetworkInterface ni : list) {
                if (ni.getName().equalsIgnoreCase(requestedName)) {
                    return ni;
                }
            }
            throw new SocketException("Không tìm thấy card mạng tên: " + requestedName);
        }

        System.out.println("Chọn card mạng multicast cho Relay:");
        for (int i = 0; i < list.size(); i++) {
            System.out.println("  [" + i + "] " + NetworkUtils.formatInterface(list.get(i)));
        }
        System.out.print("Nhập số thứ tự [0]: ");
        Scanner sc = new Scanner(System.in);
        String line = sc.nextLine().trim();
        int idx = 0;
        if (!line.isEmpty()) {
            idx = Integer.parseInt(line);
        }
        if (idx < 0 || idx >= list.size()) {
            throw new IllegalArgumentException("Chỉ số card mạng không hợp lệ: " + idx);
        }
        return list.get(idx);
    }

    public static void main(String[] args) {
        String name = defaultRelayName();
        String group = Constants.DEFAULT_MULTICAST_GROUP;
        int mport = Constants.DEFAULT_MULTICAST_PORT;
        int rport = Constants.DEFAULT_RELAY_PORT;
        int ttl = Constants.DEFAULT_IP_TTL;
        String ifName = null;
        String peersRaw = "";

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if ("--name".equals(a) && i + 1 < args.length) {
                name = args[++i];
            } else if ("--group".equals(a) && i + 1 < args.length) {
                group = args[++i];
            } else if ("--mport".equals(a) && i + 1 < args.length) {
                mport = Integer.parseInt(args[++i]);
            } else if ("--rport".equals(a) && i + 1 < args.length) {
                rport = Integer.parseInt(args[++i]);
            } else if ("--ttl".equals(a) && i + 1 < args.length) {
                ttl = Integer.parseInt(args[++i]);
            } else if ("--if".equals(a) && i + 1 < args.length) {
                ifName = args[++i];
            } else if ("--peers".equals(a) && i + 1 < args.length) {
                peersRaw = args[++i];
            } else if ("--help".equals(a) || "-h".equals(a)) {
                printUsage();
                return;
            }
        }

        try {
            NetworkInterface nif = chooseInterface(ifName);
            List<InetSocketAddress> peers = parsePeers(peersRaw, Constants.DEFAULT_RELAY_PORT);
            MulticastRelay relay = new MulticastRelay(name, group, mport, rport, ttl, nif, peers);
            relay.start();
        } catch (Exception ex) {
            System.err.println("[LỖI] Không thể khởi động Relay: " + ex.getMessage());
            System.exit(1);
        }
    }

    private static String defaultRelayName() {
        try {
            return "Relay-" + InetAddress.getLocalHost().getHostName();
        } catch (Exception ex) {
            return "Relay-" + UUID.randomUUID().toString().substring(0, 4);
        }
    }

    private static void printUsage() {
        System.out.println("Cách dùng: java -cp build\\classes bai08.bt05.MulticastRelay [tùy chọn]");
        System.out.println("  --name  <tên>          Tên hiển thị Relay (mặc định: Relay-<hostname>)");
        System.out.println("  --group <IP>           Nhóm multicast (mặc định: " + Constants.DEFAULT_MULTICAST_GROUP + ")");
        System.out.println("  --mport <port>         Cổng multicast LAN (mặc định: " + Constants.DEFAULT_MULTICAST_PORT + ")");
        System.out.println("  --rport <port>         Cổng unicast Relay (mặc định: " + Constants.DEFAULT_RELAY_PORT + ")");
        System.out.println("  --ttl   <int>          IP TTL mặc định (mặc định: " + Constants.DEFAULT_IP_TTL + ")");
        System.out.println("  --if    <tên card>     Tên card mạng (bỏ qua sẽ hiện menu chọn)");
        System.out.println("  --peers <ip:port,...>  Danh sách peer Relay cách nhau bởi dấu phẩy");
    }
}
