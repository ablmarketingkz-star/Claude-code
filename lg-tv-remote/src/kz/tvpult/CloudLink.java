package kz.tvpult;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Постоянное соединение телефона с облачным посредником (Cloudflare Worker).
 * Облако присылает команды Google Home, телефон выполняет их на телевизоре и отвечает.
 * Без зависимостей от Android — проверяется на компьютере.
 */
final class CloudLink {

    interface Handler {
        /** Выполнить команды на телевизоре. Ответ: {"ok":true,"message":...} или {"ok":false,"error":...}. */
        JSONObject execute(List<String> commands);

        /** Соединение установлено (вызывается в отдельном потоке) — можно прислать каналы и приложения. */
        void onConnected(CloudLink link);

        void onStatus(String status, boolean connected);
    }

    static final int PING_INTERVAL = 25000;
    static final int PONG_TIMEOUT = 10000;

    private final String url;
    private final int volumeStep;
    private final Handler handler;
    private final Object wakeLock = new Object();
    private volatile boolean running = true;
    private volatile boolean reconnectNow;
    private volatile Ws ws;
    private volatile long lastIncoming;

    CloudLink(String url, int volumeStep, Handler handler) {
        this.url = url;
        this.volumeStep = volumeStep;
        this.handler = handler;
    }

    /** «https://имя.workers.dev#ключ» → «wss://имя.workers.dev/phone?key=ключ», или null. */
    static String wsUrl(String code) {
        if (code == null) return null;
        String c = code.trim();
        int hash = c.indexOf('#');
        if (hash < 0) return null;
        String base = c.substring(0, hash).replaceAll("/+$", "");
        String key = c.substring(hash + 1).trim();
        if (key.isEmpty()) return null;
        if (base.startsWith("https://")) base = "wss://" + base.substring(8);
        else if (base.startsWith("http://")) base = "ws://" + base.substring(7);
        else if (!base.startsWith("ws://") && !base.startsWith("wss://")) base = "wss://" + base;
        try {
            return base + "/phone?key=" + URLEncoder.encode(key, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    void run() {
        int backoff = 2000;
        while (running) {
            try {
                handler.onStatus("Подключаюсь к облаку…", false);
                ws = Ws.connect(url, 10000);
                backoff = 2000;
                lastIncoming = System.currentTimeMillis();
                JSONObject hello = new JSONObject();
                hello.put("type", "hello");
                hello.put("volumeStep", volumeStep);
                ws.sendText(hello.toString());
                handler.onStatus("Подключено к облаку", true);
                Thread t = new Thread(() -> handler.onConnected(this), "cloud-catalog");
                t.setDaemon(true);
                t.start();
                loop();
            } catch (IOException | JSONException e) {
                // соединение потеряно — переподключимся
            }
            closeSocket();
            if (!running) break;
            if (reconnectNow) {
                reconnectNow = false;
                continue;
            }
            handler.onStatus("Нет связи с облаком, повтор через " + backoff / 1000 + " с", false);
            synchronized (wakeLock) {
                try {
                    wakeLock.wait(backoff);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            backoff = Math.min(backoff * 2, 60000);
        }
        handler.onStatus("Связь с облаком выключена", false);
    }

    private void loop() throws IOException, JSONException {
        boolean awaitingPong = false;
        while (running) {
            String msg;
            try {
                msg = ws.readText(awaitingPong ? PONG_TIMEOUT : PING_INTERVAL);
            } catch (SocketTimeoutException e) {
                if (awaitingPong) throw new IOException("облако не ответило на ping");
                ws.sendText("ping");
                awaitingPong = true;
                continue;
            }
            lastIncoming = System.currentTimeMillis();
            awaitingPong = false;
            if ("pong".equals(msg) || "ping".equals(msg)) continue; // ping — облако живо
            JSONObject m;
            try {
                m = new JSONObject(msg);
            } catch (JSONException e) {
                continue;
            }
            if (!"exec".equals(m.optString("type"))) continue;
            List<String> cmds = new ArrayList<>();
            JSONArray arr = m.optJSONArray("cmds");
            if (arr != null) for (int i = 0; i < arr.length(); i++) cmds.add(arr.optString(i));
            JSONObject r = handler.execute(cmds);
            r.put("type", "result");
            r.put("id", m.optString("id"));
            ws.sendText(r.toString());
        }
    }

    /** Отправить сообщение в облако (каналы, приложения). */
    void send(JSONObject message) {
        Ws w = ws;
        if (w == null) return;
        try {
            w.sendText(message.toString());
        } catch (IOException ignored) {
            // read-цикл заметит обрыв и переподключится
        }
    }

    /**
     * Телефон проснулся, разблокирован или сменилась сеть: сразу проверяем связь —
     * шлём ping и, если облако не ответило за 3 секунды, пересоздаём соединение.
     */
    void wakeUp() {
        final Ws w = ws;
        if (w == null) {
            synchronized (wakeLock) {
                wakeLock.notifyAll(); // не ждём паузу между попытками
            }
            return;
        }
        final long sentAt = System.currentTimeMillis();
        try {
            w.sendText("ping");
        } catch (IOException e) {
            reconnectNow = true;
            closeSocket();
            return;
        }
        Thread check = new Thread(() -> {
            LgTv.sleep(3000);
            if (lastIncoming < sentAt && ws == w) {
                reconnectNow = true;
                closeSocket();
            }
        }, "cloud-wake-check");
        check.setDaemon(true);
        check.start();
    }

    void stop() {
        running = false;
        closeSocket();
        synchronized (wakeLock) {
            wakeLock.notifyAll();
        }
    }

    private void closeSocket() {
        Ws w = ws;
        ws = null;
        if (w != null) w.close();
    }

    /** Результат выполнения для облака. */
    static JSONObject result(boolean ok, String error, String message) {
        JSONObject r = new JSONObject();
        try {
            r.put("ok", ok);
            if (error != null) r.put("error", error);
            if (message != null) r.put("message", message);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return r;
    }
}
