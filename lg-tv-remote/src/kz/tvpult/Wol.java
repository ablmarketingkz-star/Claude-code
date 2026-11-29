package kz.tvpult;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Включение телевизора пакетом Wake-on-LAN. */
final class Wol {
    private Wol() { }

    /** Возвращает MAC в виде aa:bb:cc:dd:ee:ff или null, если строка — не MAC. */
    static String normalize(String mac) {
        if (mac == null) return null;
        String hex = mac.replaceAll("[^0-9A-Fa-f]", "").toLowerCase(Locale.ROOT);
        if (hex.length() != 12) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i += 2) {
            if (i > 0) sb.append(':');
            sb.append(hex, i, i + 2);
        }
        return sb.toString();
    }

    static byte[] magicPacket(String mac) {
        String n = normalize(mac);
        if (n == null) throw new IllegalArgumentException("Неверный MAC-адрес: " + mac);
        byte[] m = new byte[6];
        String[] parts = n.split(":");
        for (int i = 0; i < 6; i++) m[i] = (byte) Integer.parseInt(parts[i], 16);
        byte[] packet = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xff;
        for (int i = 6; i < packet.length; i += 6) System.arraycopy(m, 0, packet, i, 6);
        return packet;
    }

    /**
     * Шлёт пакеты на общий широковещательный адрес, на адрес подсети телефона
     * (если известен) и на x.y.z.255 подсети телевизора.
     */
    static void send(List<String> macs, String tvHost, String phoneBroadcast) throws IOException {
        Set<String> targets = new LinkedHashSet<>();
        targets.add("255.255.255.255");
        if (phoneBroadcast != null) targets.add(phoneBroadcast);
        if (tvHost != null && tvHost.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
            targets.add(tvHost.substring(0, tvHost.lastIndexOf('.')) + ".255");
        }
        IOException last = null;
        int sent = 0;
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            for (int round = 0; round < 3; round++) {
                for (String mac : macs) {
                    byte[] p = magicPacket(mac);
                    for (String t : targets) {
                        for (int port : new int[]{9, 7}) {
                            try {
                                s.send(new DatagramPacket(p, p.length, InetAddress.getByName(t), port));
                                sent++;
                            } catch (IOException e) {
                                last = e;
                            }
                        }
                    }
                }
                LgTv.sleep(150);
            }
        }
        if (sent == 0 && last != null) throw last;
    }
}
