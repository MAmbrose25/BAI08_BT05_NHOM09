package bai08.bt05;

import java.io.File;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * Tiện ích liệt kê card mạng hỗ trợ multicast, lấy IPv4 và hỗ trợ ghi log.
 */
public final class NetworkUtils {

    private NetworkUtils() {
    }

    public static List<NetworkInterface> listMulticastInterfaces() throws SocketException {
        List<NetworkInterface> result = new ArrayList<>();
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || !ni.supportsMulticast() || ni.isLoopback()) {
                continue;
            }
            if (getFirstIpv4(ni).equals("no-ipv4")) {
                continue;
            }
            result.add(ni);
        }
        return result;
    }

    public static String getFirstIpv4(NetworkInterface ni) {
        if (ni == null) {
            return "unknown";
        }
        for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
            if (addr instanceof Inet4Address) {
                return addr.getHostAddress();
            }
        }
        return "no-ipv4";
    }

    public static String formatInterface(NetworkInterface ni) {
        return ni.getName() + " (" + getFirstIpv4(ni) + ") - " + ni.getDisplayName();
    }

    public static String nowTime() {
        return new SimpleDateFormat("HH:mm:ss.SSS").format(new Date());
    }

    public static String fileTimestamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
    }

    public static File ensureLogDir() {
        File dir = new File(Constants.LOG_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }
}
