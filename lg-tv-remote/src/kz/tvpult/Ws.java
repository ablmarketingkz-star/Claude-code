package kz.tvpult;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Минимальный WebSocket-клиент (RFC 6455) для связи с телевизором в домашней сети.
 * Телевизор LG использует самоподписанный сертификат, поэтому для wss:// проверка
 * сертификата отключена — соединение идёт только на IP телевизора в локальной сети.
 */
final class Ws implements Closeable {
    private static final int MAX_FRAME = 32 * 1024 * 1024;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom rnd = new SecureRandom();

    private Ws(Socket s) throws IOException {
        socket = s;
        in = new BufferedInputStream(s.getInputStream());
        out = new BufferedOutputStream(s.getOutputStream());
    }

    static Ws connect(String url, int timeoutMs) throws IOException {
        URI u = URI.create(url);
        boolean tls = "wss".equalsIgnoreCase(u.getScheme());
        String host = u.getHost();
        if (host == null) throw new IOException("Bad URL: " + url);
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String path = u.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (u.getRawQuery() != null) path += "?" + u.getRawQuery();

        Socket raw = new Socket();
        Socket s = raw;
        try {
            raw.connect(new InetSocketAddress(host, port), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            raw.setTcpNoDelay(true);
            if (tls) {
                SSLSocket ssl = (SSLSocket) trustAll().createSocket(raw, host, port, true);
                ssl.startHandshake();
                s = ssl;
            }
            Ws ws = new Ws(s);
            ws.handshake(host, port, path);
            return ws;
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
    }

    private static SSLSocketFactory trustAll() throws IOException {
        try {
            TrustManager[] tm = {new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String a) { }
                @Override public void checkServerTrusted(X509Certificate[] c, String a) { }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tm, new SecureRandom());
            return ctx.getSocketFactory();
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private void handshake(String host, int port, String path) throws IOException {
        byte[] k = new byte[16];
        rnd.nextBytes(k);
        String req = "GET " + path + " HTTP/1.1\r\n"
                + "Host: " + host + ":" + port + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + base64(k) + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n\r\n";
        out.write(req.getBytes(StandardCharsets.US_ASCII));
        out.flush();
        String status = readLine();
        if (status == null || !status.contains(" 101")) {
            throw new IOException("WebSocket handshake failed: " + status);
        }
        String line;
        do {
            line = readLine();
            if (line == null) throw new EOFException("handshake: connection closed");
        } while (!line.isEmpty());
    }

    private String readLine() throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                int n = sb.length();
                if (n > 0 && sb.charAt(n - 1) == '\r') sb.setLength(n - 1);
                return sb.toString();
            }
            sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("header line too long");
        }
        return null;
    }

    void sendText(String text) throws IOException {
        sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private synchronized void sendFrame(int opcode, byte[] data) throws IOException {
        int len = data.length;
        out.write(0x80 | opcode);
        if (len < 126) {
            out.write(0x80 | len);
        } else if (len < 65536) {
            out.write(0x80 | 126);
            out.write(len >>> 8);
            out.write(len & 0xff);
        } else {
            out.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) out.write(i >= 4 ? 0 : (len >>> (8 * i)) & 0xff);
        }
        byte[] mask = new byte[4];
        rnd.nextBytes(mask);
        out.write(mask);
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) masked[i] = (byte) (data[i] ^ mask[i & 3]);
        out.write(masked);
        out.flush();
    }

    /** Читает следующее текстовое сообщение. Ping/pong обрабатываются сами. */
    String readText(int timeoutMs) throws IOException {
        socket.setSoTimeout(Math.max(1, timeoutMs));
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        boolean inMessage = false;
        while (true) {
            int b0 = readByte();
            int b1 = readByte();
            boolean fin = (b0 & 0x80) != 0;
            int op = b0 & 0x0f;
            long len = b1 & 0x7f;
            if (len == 126) {
                len = (readByte() << 8) | readByte();
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | readByte();
            }
            if (len < 0 || len > MAX_FRAME) throw new IOException("frame too large: " + len);
            byte[] mask = null;
            if ((b1 & 0x80) != 0) {
                mask = new byte[4];
                readFully(mask);
            }
            byte[] data = new byte[(int) len];
            readFully(data);
            if (mask != null) for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];

            switch (op) {
                case 0x9: sendFrame(0xA, data); continue;   // ping -> pong
                case 0xA: continue;                         // pong
                case 0x8: throw new EOFException("connection closed by TV");
                case 0x1:
                case 0x2:
                    msg.reset();
                    msg.write(data, 0, data.length);
                    inMessage = true;
                    break;
                case 0x0:
                    if (!inMessage) continue;
                    msg.write(data, 0, data.length);
                    break;
                default:
                    continue;
            }
            if (fin) return new String(msg.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private int readByte() throws IOException {
        int c = in.read();
        if (c < 0) throw new EOFException("connection closed");
        return c;
    }

    private void readFully(byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new EOFException("connection closed");
            off += n;
        }
    }

    @Override
    public void close() {
        try { sendFrame(0x8, new byte[0]); } catch (IOException ignored) { }
        try { socket.close(); } catch (IOException ignored) { }
    }

    private static final char[] B64 =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String base64(byte[] d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int b = (d[i] & 0xff) << 16;
            if (i + 1 < d.length) b |= (d[i + 1] & 0xff) << 8;
            if (i + 2 < d.length) b |= d[i + 2] & 0xff;
            sb.append(B64[(b >> 18) & 63]).append(B64[(b >> 12) & 63]);
            sb.append(i + 1 < d.length ? B64[(b >> 6) & 63] : '=');
            sb.append(i + 2 < d.length ? B64[b & 63] : '=');
        }
        return sb.toString();
    }
}
