package kz.tvpult;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Поиск телевизоров LG webOS в локальной сети (SSDP). */
final class Discovery {
    private Discovery() { }

    static List<String> scan(int timeoutMs) throws IOException {
        String msg = "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: 239.255.255.250:1900\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 2\r\n"
                + "ST: urn:lge-com:service:webos-second-screen:1\r\n\r\n";
        byte[] data = msg.getBytes(StandardCharsets.US_ASCII);
        List<String> found = new ArrayList<>();
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(500);
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (int i = 0; i < 2; i++) s.send(new DatagramPacket(data, data.length, group, 1900));
            long end = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String text = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8)
                        .toLowerCase(Locale.ROOT);
                String ip = p.getAddress().getHostAddress();
                if ((text.contains("webos") || text.contains("lge")) && !found.contains(ip)) found.add(ip);
            }
        }
        return found;
    }
}
