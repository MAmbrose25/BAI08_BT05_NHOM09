package bai08.bt05;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Giao diện Swing cho ứng dụng đầu cuối Chat Multicast (BT05 - Nhóm 09).
 */
public class ChatClientFrame extends JFrame {

    private static class InterfaceItem {
        final NetworkInterface nif;

        InterfaceItem(NetworkInterface nif) {
            this.nif = nif;
        }

        @Override
        public String toString() {
            return NetworkUtils.formatInterface(nif);
        }
    }

    // --- UI components ---
    private JTextField txtName;
    private JTextField txtGroup;
    private JTextField txtPort;
    private JSpinner spinTtl;
    private JComboBox<InterfaceItem> cmbInterface;
    private JButton btnRefreshIf;
    private JButton btnJoin;

    private JTextPane txtChat;
    private StyledDocument chatDoc;

    private JTextField txtMessage;
    private JButton btnSend;
    private JButton btnPing;
    private JButton btnSendBad;
    private JButton btnClear;

    private JLabel lblSession;
    private JLabel lblSent;
    private JLabel lblRecv;
    private JLabel lblLost;
    private JLabel lblDup;
    private JLabel lblBad;
    private JLabel lblRttLast;
    private JLabel lblRttAvg;
    private JLabel lblStatus;

    // --- Networking & state ---
    private final UUID sessionId = UUID.randomUUID();
    private final AtomicInteger seqGen = new AtomicInteger(0);
    private final AtomicInteger pingGen = new AtomicInteger(0);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final DeduplicationCache dedupCache = new DeduplicationCache();
    private final Map<UUID, Integer> lastSeqByOrigin = new HashMap<>();

    private MulticastSocket rxSocket;
    private MulticastSocket txSocket;
    private InetAddress groupAddr;
    private int groupPort;
    private NetworkInterface selectedNif;
    private Thread rxThread;

    // --- Stats & CSV log ---
    private int sentCount = 0;
    private int recvCount = 0;
    private int lostCount = 0;
    private int dupCount = 0;
    private int badCount = 0;
    private long rttSumMs = 0;
    private int rttCount = 0;
    private PrintWriter csvWriter;
    private String csvPath = "";

    // --- Text styles ---
    private final SimpleAttributeSet styleTime = makeStyle(new Color(120, 130, 145), false);
    private final SimpleAttributeSet styleSystem = makeStyle(new Color(90, 100, 115), true);
    private final SimpleAttributeSet styleSelf = makeStyle(new Color(18, 102, 204), false);
    private final SimpleAttributeSet styleLan = makeStyle(new Color(22, 130, 72), false);
    private final SimpleAttributeSet styleRelay = makeStyle(new Color(142, 68, 173), false);
    private final SimpleAttributeSet styleRtt = makeStyle(new Color(196, 110, 10), false);
    private final SimpleAttributeSet styleError = makeStyle(new Color(192, 48, 48), true);

    public ChatClientFrame() {
        super("BT05 Nhóm 09 - Multicast Chat Client (M091)");
        initUi();
        loadNetworkInterfaces();
        attachEvents();
        setSize(960, 620);
        setMinimumSize(new Dimension(800, 500));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
    }

    private void initUi() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(10, 10, 8, 10));
        root.setBackground(new Color(245, 247, 250));
        setContentPane(root);

        // --- TOP: Connection panel ---
        JPanel topPanel = new JPanel(new GridBagLayout());
        topPanel.setBackground(Color.WHITE);
        topPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(218, 224, 232)),
                new EmptyBorder(8, 10, 8, 10)
        ));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 5, 3, 5);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        txtName = new JTextField("", 12);
        txtName.setToolTipText("Nhập tên hiển thị của bạn");
        txtGroup = new JTextField(Constants.DEFAULT_MULTICAST_GROUP, 12);
        txtPort = new JTextField(String.valueOf(Constants.DEFAULT_MULTICAST_PORT), 6);
        spinTtl = new JSpinner(new SpinnerNumberModel(Constants.DEFAULT_IP_TTL, 0, 16, 1));
        cmbInterface = new JComboBox<>();
        btnRefreshIf = new JButton("↻");
        btnRefreshIf.setToolTipText("Tải lại danh sách card mạng");
        btnJoin = new JButton("Tham gia nhóm");
        btnJoin.setUI(new javax.swing.plaf.basic.BasicButtonUI());
        btnJoin.setBackground(new Color(25, 118, 210));
        btnJoin.setForeground(Color.WHITE);
        btnJoin.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btnJoin.setOpaque(true);
        btnJoin.setBorderPainted(false);
        btnJoin.setFocusPainted(false);
        btnJoin.setBorder(new EmptyBorder(6, 14, 6, 14));

        // Row 0
        gbc.gridy = 0; gbc.gridx = 0; gbc.weightx = 0;
        topPanel.add(new JLabel("Tên:"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.25;
        topPanel.add(txtName, gbc);

        gbc.gridx = 2; gbc.weightx = 0;
        topPanel.add(new JLabel("Nhóm:"), gbc);
        gbc.gridx = 3; gbc.weightx = 0.25;
        topPanel.add(txtGroup, gbc);

        gbc.gridx = 4; gbc.weightx = 0;
        topPanel.add(new JLabel("Cổng:"), gbc);
        gbc.gridx = 5; gbc.weightx = 0.1;
        topPanel.add(txtPort, gbc);

        gbc.gridx = 6; gbc.weightx = 0;
        topPanel.add(new JLabel("TTL:"), gbc);
        gbc.gridx = 7; gbc.weightx = 0.05;
        topPanel.add(spinTtl, gbc);

        // Row 1
        gbc.gridy = 1; gbc.gridx = 0; gbc.weightx = 0;
        topPanel.add(new JLabel("Card mạng:"), gbc);
        gbc.gridx = 1; gbc.gridwidth = 5; gbc.weightx = 1.0;
        topPanel.add(cmbInterface, gbc);
        gbc.gridwidth = 1;

        gbc.gridx = 6; gbc.weightx = 0;
        topPanel.add(btnRefreshIf, gbc);
        gbc.gridx = 7; gbc.weightx = 0;
        topPanel.add(btnJoin, gbc);

        root.add(topPanel, BorderLayout.NORTH);

        // --- CENTER: Chat log (left) + Stats & Tools (right) ---
        txtChat = new JTextPane();
        txtChat.setEditable(false);
        txtChat.setFont(new Font("Consolas", Font.PLAIN, 13));
        txtChat.setBackground(Color.WHITE);
        chatDoc = txtChat.getStyledDocument();
        JScrollPane chatScroll = new JScrollPane(txtChat);
        chatScroll.setBorder(BorderFactory.createTitledBorder("Nhật ký tin nhắn & gói tin"));

        JPanel sidePanel = buildSidePanel();

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, chatScroll, sidePanel);
        splitPane.setResizeWeight(0.75);
        splitPane.setBorder(null);
        root.add(splitPane, BorderLayout.CENTER);

        // --- BOTTOM: Input + Status bar ---
        JPanel bottomWrap = new JPanel(new BorderLayout(0, 6));
        bottomWrap.setOpaque(false);

        JPanel sendPanel = new JPanel(new BorderLayout(8, 0));
        sendPanel.setOpaque(false);
        txtMessage = new JTextField();
        txtMessage.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        txtMessage.setEnabled(false);

        btnSend = new JButton("Gửi");
        btnSend.setPreferredSize(new Dimension(100, 34));
        btnSend.setEnabled(false);
        btnSend.setFocusPainted(false);

        sendPanel.add(txtMessage, BorderLayout.CENTER);
        sendPanel.add(btnSend, BorderLayout.EAST);

        lblStatus = new JLabel("Chưa tham gia nhóm. Chọn card mạng và nhấn 'Tham gia nhóm'.");
        lblStatus.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblStatus.setForeground(new Color(85, 95, 110));

        bottomWrap.add(sendPanel, BorderLayout.CENTER);
        bottomWrap.add(lblStatus, BorderLayout.SOUTH);

        root.add(bottomWrap, BorderLayout.SOUTH);
    }

    private JPanel buildSidePanel() {
        JPanel side = new JPanel(new BorderLayout(0, 8));
        side.setPreferredSize(new Dimension(245, 0));
        side.setOpaque(false);

        JPanel stats = new JPanel(new GridLayout(0, 2, 6, 6));
        stats.setBackground(Color.WHITE);
        stats.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Thống kê phiên"),
                new EmptyBorder(4, 8, 8, 8)
        ));

        lblSession = new JLabel(sessionId.toString().substring(0, 8));
        lblSent = new JLabel("0");
        lblRecv = new JLabel("0");
        lblLost = new JLabel("0");
        lblDup = new JLabel("0");
        lblBad = new JLabel("0");
        lblRttLast = new JLabel("-");
        lblRttAvg = new JLabel("-");

        stats.add(new JLabel("Session ID:")); stats.add(lblSession);
        stats.add(new JLabel("Đã gửi:")); stats.add(lblSent);
        stats.add(new JLabel("Đã nhận:")); stats.add(lblRecv);
        stats.add(new JLabel("Phát hiện mất:")); stats.add(lblLost);
        stats.add(new JLabel("Bỏ gói trùng:")); stats.add(lblDup);
        stats.add(new JLabel("Sai định danh:")); stats.add(lblBad);
        stats.add(new JLabel("RTT gần nhất:")); stats.add(lblRttLast);
        stats.add(new JLabel("RTT trung bình:")); stats.add(lblRttAvg);

        JPanel actions = new JPanel(new GridLayout(0, 1, 6, 6));
        actions.setBackground(Color.WHITE);
        actions.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Công cụ kiểm thử"),
                new EmptyBorder(6, 8, 8, 8)
        ));

        btnPing = new JButton("Gửi PING đo RTT");
        btnSendBad = new JButton("Gửi thử gói sai M091");
        btnClear = new JButton("Xóa khung chat");

        btnPing.setEnabled(false);
        btnSendBad.setEnabled(false);
        btnPing.setFocusPainted(false);
        btnSendBad.setFocusPainted(false);
        btnClear.setFocusPainted(false);

        actions.add(btnPing);
        actions.add(btnSendBad);
        actions.add(btnClear);

        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        legend.setOpaque(false);
        legend.setBorder(BorderFactory.createTitledBorder("Chú thích màu"));
        legend.add(makeLegendLabel("■ Tin mình", styleSelf));
        legend.add(makeLegendLabel("■ [LAN]", styleLan));
        legend.add(makeLegendLabel("■ [RELAY]", styleRelay));
        legend.add(makeLegendLabel("■ [RTT]", styleRtt));
        legend.add(makeLegendLabel("■ [DROP/LỖI]", styleError));

        JPanel topStack = new JPanel(new BorderLayout(0, 8));
        topStack.setOpaque(false);
        topStack.add(stats, BorderLayout.NORTH);
        topStack.add(actions, BorderLayout.CENTER);

        side.add(topStack, BorderLayout.NORTH);
        side.add(legend, BorderLayout.SOUTH);
        return side;
    }

    private JLabel makeLegendLabel(String text, SimpleAttributeSet attr) {
        JLabel lbl = new JLabel(text);
        lbl.setForeground(StyleConstants.getForeground(attr));
        lbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        return lbl;
    }

    private void attachEvents() {
        btnRefreshIf.addActionListener(e -> loadNetworkInterfaces());
        btnJoin.addActionListener(e -> {
            if (running.get()) {
                leaveGroup();
            } else {
                joinGroup();
            }
        });
        btnSend.addActionListener(e -> sendChatMessage());
        txtMessage.addActionListener(e -> sendChatMessage());
        btnPing.addActionListener(e -> sendPing());
        btnSendBad.addActionListener(e -> sendBadMagicPacket());
        btnClear.addActionListener(e -> txtChat.setText(""));

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                leaveGroup();
                dispose();
                System.exit(0);
            }
        });
    }

    private void loadNetworkInterfaces() {
        cmbInterface.removeAllItems();
        try {
            List<NetworkInterface> list = NetworkUtils.listMulticastInterfaces();
            for (NetworkInterface ni : list) {
                cmbInterface.addItem(new InterfaceItem(ni));
            }
            if (list.isEmpty()) {
                appendLog("[CẢNH BÁO] Không tìm thấy card mạng hỗ trợ multicast.", styleError);
            }
        } catch (SocketException ex) {
            appendLog("[LỖI] Không thể liệt kê card mạng: " + ex.getMessage(), styleError);
        }
    }

    private void joinGroup() {
        String nameStr = txtName.getText().trim();
        if (nameStr.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Vui lòng nhập tên hiển thị của bạn trước khi tham gia nhóm.",
                    "Thiếu tên", JOptionPane.WARNING_MESSAGE);
            txtName.requestFocusInWindow();
            return;
        }

        InterfaceItem item = (InterfaceItem) cmbInterface.getSelectedItem();
        if (item == null) {
            JOptionPane.showMessageDialog(this, "Vui lòng chọn một card mạng hợp lệ.",
                    "Thiếu card mạng", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String groupStr = txtGroup.getText().trim();
        String portStr = txtPort.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portStr);
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Cổng phải là số từ 1 đến 65535.",
                    "Sai cổng", JOptionPane.WARNING_MESSAGE);
            return;
        }

        try {
            groupAddr = InetAddress.getByName(groupStr);
            if (!groupAddr.isMulticastAddress()) {
                JOptionPane.showMessageDialog(this, "Địa chỉ phải thuộc dải multicast (224.0.0.0 – 239.255.255.255).",
                        "Sai địa chỉ nhóm", JOptionPane.WARNING_MESSAGE);
                return;
            }
            groupPort = port;
            selectedNif = item.nif;
            int ttl = (Integer) spinTtl.getValue();

            rxSocket = new MulticastSocket(groupPort);
            rxSocket.joinGroup(new InetSocketAddress(groupAddr, groupPort), selectedNif);

            txSocket = new MulticastSocket();
            txSocket.setNetworkInterface(selectedNif);
            txSocket.setTimeToLive(ttl);

            openCsvLog();
            running.set(true);
            setJoinedUiState(true);

            appendLog("Đã tham gia nhóm " + groupStr + ":" + groupPort
                    + " trên " + selectedNif.getName()
                    + " (" + NetworkUtils.getFirstIpv4(selectedNif) + "), TTL=" + ttl, styleSystem);

            rxThread = new Thread(this::receiveLoop, "MulticastReceiverThread");
            rxThread.setDaemon(true);
            rxThread.start();
        } catch (IOException ex) {
            appendLog("[LỖI] Không thể tham gia nhóm: " + ex.getMessage(), styleError);
            closeSocketsQuietly();
        }
    }

    private void leaveGroup() {
        running.set(false);
        closeSocketsQuietly();
        closeCsvLog();
        setJoinedUiState(false);
        appendLog("Đã rời nhóm multicast.", styleSystem);
    }

    private void closeSocketsQuietly() {
        if (rxSocket != null) {
            try {
                if (groupAddr != null && selectedNif != null) {
                    rxSocket.leaveGroup(new InetSocketAddress(groupAddr, groupPort), selectedNif);
                }
            } catch (IOException ignored) {
            }
            rxSocket.close();
            rxSocket = null;
        }
        if (txSocket != null) {
            txSocket.close();
            txSocket = null;
        }
    }

    private void setJoinedUiState(boolean joined) {
        txtName.setEnabled(!joined);
        txtGroup.setEnabled(!joined);
        txtPort.setEnabled(!joined);
        cmbInterface.setEnabled(!joined);
        btnRefreshIf.setEnabled(!joined);
        btnJoin.setText(joined ? "Rời nhóm" : "Tham gia nhóm");
        btnJoin.setBackground(joined ? new Color(198, 40, 40) : new Color(25, 118, 210));

        txtMessage.setEnabled(joined);
        btnSend.setEnabled(joined);
        btnPing.setEnabled(joined);
        btnSendBad.setEnabled(joined);

        if (joined) {
            lblStatus.setText("Đang hoạt động: " + groupAddr.getHostAddress() + ":" + groupPort
                    + " | TTL=" + spinTtl.getValue() + " | Log: " + csvPath);
            txtMessage.requestFocusInWindow();
        } else {
            lblStatus.setText("Đã rời nhóm. Sẵn sàng kết nối lại.");
        }
    }

    private void sendChatMessage() {
        if (!running.get() || txSocket == null) {
            return;
        }
        String text = txtMessage.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        String name = getSenderName();
        int seq = seqGen.incrementAndGet();
        Packet pkt = Packet.createUtf8(Packet.Type.MSG, sessionId, seq, name + "\n" + text);
        sendPacket(pkt);
        txtMessage.setText("");

        sentCount++;
        updateStatsLabels();
        appendLog("[TÔI] #" + seq + " " + name + ": " + text, styleSelf);
        logCsv("SEND_MSG", seq, sessionId.toString(), pkt.getTimestampMs(), 0, -1, 0);
    }

    private void sendPing() {
        if (!running.get() || txSocket == null) {
            return;
        }
        int pingId = pingGen.incrementAndGet();
        int seq = seqGen.incrementAndGet();
        String name = getSenderName();
        Packet pkt = Packet.createUtf8(Packet.Type.PING, sessionId, seq, name + "\n" + pingId);
        sendPacket(pkt);

        sentCount++;
        updateStatsLabels();
        appendLog("[PING] #" + seq + " pingId=" + pingId + " đang chờ phản hồi PONG...", styleRtt);
        logCsv("SEND_PING", seq, sessionId.toString(), pkt.getTimestampMs(), 0, -1, 0);
    }

    private void sendBadMagicPacket() {
        if (!running.get() || txSocket == null) {
            return;
        }
        try {
            txSocket.setTimeToLive((Integer) spinTtl.getValue());
            byte[] bad = "XXXX_INVALID_PACKET_TEST".getBytes(StandardCharsets.UTF_8);
            txSocket.send(new DatagramPacket(bad, bad.length, groupAddr, groupPort));
            appendLog("[TEST] Đã gửi gói sai định danh 'XXXX' lên "
                    + groupAddr.getHostAddress() + ":" + groupPort, styleSystem);
        } catch (IOException ex) {
            appendLog("[LỖI] Gửi gói thử thất bại: " + ex.getMessage(), styleError);
        }
    }

    private void sendPacket(Packet pkt) {
        try {
            int ttl = (Integer) spinTtl.getValue();
            txSocket.setTimeToLive(ttl);
            byte[] bytes = pkt.encode();
            DatagramPacket dp = new DatagramPacket(bytes, bytes.length, groupAddr, groupPort);
            txSocket.send(dp);
        } catch (IOException ex) {
            appendLog("[LỖI] Gửi gói thất bại: " + ex.getMessage(), styleError);
        }
    }

    private void receiveLoop() {
        byte[] buf = new byte[Constants.MAX_PACKET_BYTES];
        while (running.get()) {
            try {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                rxSocket.receive(dp);
                long recvMs = System.currentTimeMillis();
                String srcIp = dp.getAddress().getHostAddress();

                Packet pkt;
                try {
                    pkt = Packet.decode(dp.getData(), dp.getOffset(), dp.getLength());
                } catch (Packet.PacketFormatException ex) {
                    SwingUtilities.invokeLater(() -> {
                        badCount++;
                        updateStatsLabels();
                        appendLog("[DROP][" + ex.getReason() + "] từ " + srcIp + " - " + ex.getMessage(), styleError);
                    });
                    continue;
                }

                // Bỏ qua gói do chính phiên này phát ra
                if (pkt.getOriginId().equals(sessionId)) {
                    continue;
                }

                // Chống trùng
                if (!dedupCache.markIfNew(pkt.getOriginId(), pkt.getSeq())) {
                    SwingUtilities.invokeLater(() -> {
                        dupCount++;
                        updateStatsLabels();
                    });
                    continue;
                }

                // Đếm gói mất theo từng originId
                int detectedLost = 0;
                synchronized (lastSeqByOrigin) {
                    Integer prev = lastSeqByOrigin.get(pkt.getOriginId());
                    if (prev != null && pkt.getSeq() > prev + 1) {
                        detectedLost = pkt.getSeq() - prev - 1;
                    }
                    if (prev == null || pkt.getSeq() > prev) {
                        lastSeqByOrigin.put(pkt.getOriginId(), pkt.getSeq());
                    }
                }

                final int lostDelta = detectedLost;
                final boolean viaRelay = !Constants.ZERO_UUID.equals(pkt.getLastRelayId());
                final Packet received = pkt;

                if (pkt.getType() == Packet.Type.PING) {
                    handlePing(received, srcIp, recvMs, viaRelay, lostDelta);
                } else if (pkt.getType() == Packet.Type.PONG) {
                    handlePong(received, srcIp, recvMs, viaRelay, lostDelta);
                } else {
                    handleMsg(received, srcIp, recvMs, viaRelay, lostDelta);
                }
            } catch (IOException ex) {
                if (running.get()) {
                    SwingUtilities.invokeLater(() ->
                            appendLog("[LỖI] Luồng nhận gặp sự cố: " + ex.getMessage(), styleError));
                }
            }
        }
    }

    private void handleMsg(Packet pkt, String srcIp, long recvMs, boolean viaRelay, int lostDelta) {
        String[] parts = pkt.getPayloadAsUtf8().split("\n", 2);
        String sender = parts.length > 0 ? parts[0] : "unknown";
        String body = parts.length > 1 ? parts[1] : "";
        String tag = viaRelay ? "[RELAY]" : "[LAN]";
        SimpleAttributeSet style = viaRelay ? styleRelay : styleLan;

        SwingUtilities.invokeLater(() -> {
            recvCount++;
            lostCount += lostDelta;
            updateStatsLabels();
            appendLog(tag + " #" + pkt.getSeq() + " " + sender + " (" + srcIp + "): " + body, style);
            if (lostDelta > 0) {
                appendLog("   ↳ [CẢNH BÁO] Phát hiện mất " + lostDelta + " gói từ " + pkt.shortOriginId(), styleError);
            }
            logCsv("RECV_MSG", pkt.getSeq(), pkt.getOriginId().toString(), pkt.getTimestampMs(), recvMs, -1, lostDelta);
        });
    }

    private void handlePing(Packet pkt, String srcIp, long recvMs, boolean viaRelay, int lostDelta) {
        String[] parts = pkt.getPayloadAsUtf8().split("\n", 2);
        String sender = parts.length > 0 ? parts[0] : "unknown";
        String pingId = parts.length > 1 ? parts[1] : "0";

        // Tự động phản hồi PONG mang thông tin originId + timestamp gốc để bên gửi tự tính RTT
        int pongSeq = seqGen.incrementAndGet();
        String pongPayload = getSenderName() + "\n"
                + pkt.getOriginId().toString() + ":" + pkt.getTimestampMs() + ":" + pingId;
        Packet pong = Packet.createUtf8(Packet.Type.PONG, sessionId, pongSeq, pongPayload);
        sendPacket(pong);

        String tag = viaRelay ? "[RELAY]" : "[LAN]";
        SwingUtilities.invokeLater(() -> {
            sentCount++;
            recvCount++;
            lostCount += lostDelta;
            updateStatsLabels();
            appendLog(tag + " Nhận PING #" + pkt.getSeq() + " từ " + sender + " (" + srcIp
                    + ") → đã trả PONG #" + pongSeq, styleRtt);
        });
    }

    private void handlePong(Packet pkt, String srcIp, long recvMs, boolean viaRelay, int lostDelta) {
        String[] parts = pkt.getPayloadAsUtf8().split("\n", 2);
        String responder = parts.length > 0 ? parts[0] : "unknown";
        String meta = parts.length > 1 ? parts[1] : "";
        String[] metaParts = meta.split(":");

        long rttMs = -1;
        String pingId = "?";
        boolean isMine = false;
        if (metaParts.length == 3) {
            isMine = sessionId.toString().equals(metaParts[0]);
            try {
                long origTs = Long.parseLong(metaParts[1]);
                rttMs = Math.max(0, recvMs - origTs);
            } catch (NumberFormatException ignored) {
            }
            pingId = metaParts[2];
        }

        final long finalRtt = rttMs;
        final String finalPingId = pingId;
        final boolean finalIsMine = isMine;
        String tag = viaRelay ? "[RELAY]" : "[LAN]";

        SwingUtilities.invokeLater(() -> {
            recvCount++;
            lostCount += lostDelta;
            if (finalIsMine && finalRtt >= 0) {
                rttSumMs += finalRtt;
                rttCount++;
                lblRttLast.setText(finalRtt + " ms");
                lblRttAvg.setText(String.format("%.1f ms", (double) rttSumMs / rttCount));
                appendLog(tag + " [PONG] pingId=" + finalPingId + " từ " + responder
                        + " (" + srcIp + ") → RTT = " + finalRtt + " ms", styleRtt);
                logCsv("RECV_PONG", pkt.getSeq(), pkt.getOriginId().toString(),
                        pkt.getTimestampMs(), recvMs, finalRtt, lostDelta);
            }
            updateStatsLabels();
        });
    }

    private void updateStatsLabels() {
        lblSent.setText(String.valueOf(sentCount));
        lblRecv.setText(String.valueOf(recvCount));
        lblLost.setText(String.valueOf(lostCount));
        lblDup.setText(String.valueOf(dupCount));
        lblBad.setText(String.valueOf(badCount));
    }

    private void appendLog(String message, SimpleAttributeSet style) {
        try {
            chatDoc.insertString(chatDoc.getLength(), "[" + NetworkUtils.nowTime() + "] ", styleTime);
            chatDoc.insertString(chatDoc.getLength(), message + "\n", style);
            txtChat.setCaretPosition(chatDoc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    private void openCsvLog() {
        try {
            File dir = NetworkUtils.ensureLogDir();
            String safeName = getSenderName().replaceAll("[^a-zA-Z0-9_-]", "_");
            File file = new File(dir, "client-" + safeName + "-" + NetworkUtils.fileTimestamp() + ".csv");
            csvWriter = new PrintWriter(new FileWriter(file, true));
            csvWriter.println("event,seq,origin_id,send_ms,recv_ms,rtt_ms,lost_detected");
            csvWriter.flush();
            csvPath = file.getPath();
        } catch (IOException ex) {
            csvWriter = null;
            csvPath = "(không ghi được)";
        }
    }

    private synchronized void logCsv(String event, int seq, String originId,
                                     long sendMs, long recvMs, long rttMs, int lost) {
        if (csvWriter != null) {
            csvWriter.println(event + "," + seq + "," + originId + "," + sendMs + "," + recvMs + "," + rttMs + "," + lost);
            csvWriter.flush();
        }
    }

    private synchronized void closeCsvLog() {
        if (csvWriter != null) {
            csvWriter.close();
            csvWriter = null;
        }
    }

    private String getSenderName() {
        String name = txtName.getText().trim();
        return name.isEmpty() ? getDefaultUserName() : name;
    }

    private static String getDefaultUserName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception ex) {
            return "User-" + UUID.randomUUID().toString().substring(0, 4);
        }
    }

    private static SimpleAttributeSet makeStyle(Color color, boolean bold) {
        SimpleAttributeSet s = new SimpleAttributeSet();
        StyleConstants.setForeground(s, color);
        StyleConstants.setBold(s, bold);
        return s;
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new ChatClientFrame().setVisible(true));
    }
}
