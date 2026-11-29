package kz.tvpult;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.Closeable;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Клиент протокола LG webOS (SSAP поверх WebSocket, порты 3001/wss и 3000/ws).
 * Регистрационный манифест — тот же, что у официального приложения-пульта LG
 * (взят из библиотеки aiowebostv, Apache-2.0).
 */
final class LgTv implements Closeable {

    interface PairingListener {
        void onPrompt();
    }

    private static final String SIGNATURE =
            "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbm"
            + "ctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9.hrVRgjCwXVvE2OOSpDZ58hR"
            + "+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRy"
            + "aMOv5zWSrthlf7G128qvIlpMT0YNY+n/FaOHE73uLrS/g7swl3/qH/BGFG2Hu4"
            + "RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgvI4BNrFUKsjkcu+WD4OO2A27Pq1n"
            + "50cMchmcaXadJhGrOqH5YmHdOCj5NSHzJYrsW0HPlpuAx/ECMeIZYDh6RMqaFM"
            + "2DXzdKX9NmmyqzJ3o/0lkk/N97gfVRLW5hA29yeAwaCViZNCP8iC9aO0q9fQoj"
            + "oa7NQnAtw==";

    private static final String[] PERMISSIONS = {
            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "TEST_OPEN", "TEST_PROTECTED",
            "CONTROL_AUDIO", "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK",
            "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV",
            "CONTROL_POWER", "CONTROL_TV_SCREEN", "READ_APP_STATUS", "READ_CURRENT_CHANNEL",
            "READ_INPUT_DEVICE_LIST", "READ_NETWORK_STATE", "READ_RUNNING_APPS",
            "READ_TV_CHANNEL_LIST", "WRITE_NOTIFICATION_TOAST", "READ_POWER_STATE",
            "READ_COUNTRY_INFO", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD",
            "READ_INSTALLED_APPS", "READ_SETTINGS",
    };

    private static final String[] SIGNED_PERMISSIONS = {
            "TEST_SECURE", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD",
            "READ_INSTALLED_APPS", "READ_LGE_SDX", "READ_NOTIFICATIONS", "SEARCH",
            "WRITE_SETTINGS", "WRITE_NOTIFICATION_ALERT", "CONTROL_POWER",
            "READ_CURRENT_CHANNEL", "READ_RUNNING_APPS", "READ_UPDATE_INFO",
            "UPDATE_FROM_REMOTE_APP", "READ_LGE_TV_INPUT_EVENTS", "READ_TV_CURRENT_TIME",
    };

    static final int CONNECT_TIMEOUT = 4000;
    static final int REQUEST_TIMEOUT = 10000;
    static final int PAIRING_TIMEOUT = 90000;

    private final String host;
    private String clientKey;
    private Ws ws;
    private int nextId = 1;

    LgTv(String host, String clientKey) {
        this.host = host;
        this.clientKey = (clientKey == null || clientKey.isEmpty()) ? null : clientKey;
    }

    String clientKey() {
        return clientKey;
    }

    /** Подключиться и зарегистрироваться. Без ключа телевизор покажет запрос на подключение. */
    void connect(PairingListener listener) throws IOException, TvException {
        ws = open();
        // Новые версии webOS ждут hello и getSystemInfo до регистрации.
        ws.sendText("{\"id\":\"hello\",\"type\":\"hello\",\"payload\":{}}");
        tryRead(m -> "hello".equals(m.optString("type")) || "hello".equals(m.optString("id")), 5000);
        ws.sendText("{\"id\":\"get_sys_info\",\"type\":\"request\","
                + "\"uri\":\"ssap://system/getSystemInfo\",\"payload\":{}}");
        tryRead(m -> "get_sys_info".equals(m.optString("id")), 5000);
        register(listener);
    }

    private Ws open() throws IOException {
        try {
            return Ws.connect("wss://" + host + ":3001", CONNECT_TIMEOUT);
        } catch (IOException first) {
            try {
                return Ws.connect("ws://" + host + ":3000", CONNECT_TIMEOUT);
            } catch (IOException second) {
                throw first;
            }
        }
    }

    private void register(PairingListener listener) throws IOException, TvException {
        JSONObject resp = sendRegister(true);
        if ("error".equals(resp.optString("type"))) {
            // Новые прошивки отвергают подписанный манифест — пробуем без подписи.
            resp = sendRegister(false);
        }
        String type = resp.optString("type");
        if ("error".equals(type) && clientKey != null) {
            throw new TvException("Телевизор отклонил подключение: " + resp.optString("error")
                    + ". Если он только что включился — повторите через минуту.");
        }
        JSONObject payload = payload(resp);
        if ("response".equals(type) && "PROMPT".equals(payload.optString("pairingType"))) {
            if (listener != null) listener.onPrompt();
            resp = read(m -> "register_0".equals(m.optString("id")), PAIRING_TIMEOUT);
            type = resp.optString("type");
            payload = payload(resp);
        }
        if ("error".equals(type)) {
            throw new TvException("Подключение отклонено: " + resp.optString("error"));
        }
        if ("registered".equals(type)) {
            String key = payload.optString("client-key");
            if (!key.isEmpty()) clientKey = key;
        }
        if (clientKey == null) throw new TvException("Телевизор не выдал ключ подключения");
    }

    private JSONObject sendRegister(boolean signed) throws IOException, TvException {
        ws.sendText(registrationMessage(signed).toString());
        return read(m -> "register_0".equals(m.optString("id")), REQUEST_TIMEOUT);
    }

    JSONObject registrationMessage(boolean signed) {
        try {
            JSONObject manifest = new JSONObject();
            manifest.put("appVersion", "1.1");
            manifest.put("manifestVersion", 1);
            if (signed) {
                manifest.put("permissions", new JSONArray(PERMISSIONS));
                JSONObject sig = new JSONObject();
                sig.put("signature", SIGNATURE);
                sig.put("signatureVersion", 1);
                manifest.put("signatures", new JSONArray().put(sig));
                JSONObject names = new JSONObject();
                names.put("", "LG Remote App");
                names.put("ko-KR", "리모컨 앱");
                names.put("zxx-XX", "ЛГ Rэмotэ AПП");
                JSONObject vendor = new JSONObject();
                vendor.put("", "LG Electronics");
                JSONObject s = new JSONObject();
                s.put("appId", "com.lge.test");
                s.put("created", "20140509");
                s.put("localizedAppNames", names);
                s.put("localizedVendorNames", vendor);
                s.put("permissions", new JSONArray(SIGNED_PERMISSIONS));
                s.put("serial", "2f930e2d2cfe083771f68e4fe7bb07");
                s.put("vendorId", "com.lge");
                manifest.put("signed", s);
            } else {
                java.util.TreeSet<String> all = new java.util.TreeSet<>();
                for (String p : PERMISSIONS) all.add(p);
                for (String p : SIGNED_PERMISSIONS) all.add(p);
                manifest.put("permissions", new JSONArray(all));
            }
            JSONObject payload = new JSONObject();
            payload.put("forcePairing", false);
            payload.put("pairingType", "PROMPT");
            payload.put("manifest", manifest);
            if (clientKey != null) payload.put("client-key", clientKey);
            JSONObject msg = new JSONObject();
            msg.put("type", "register");
            msg.put("id", "register_0");
            msg.put("payload", payload);
            return msg;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Отправить запрос ssap://uri и дождаться ответа. */
    JSONObject request(String uri, JSONObject body) throws IOException, TvException {
        final String id = "r" + (nextId++);
        JSONObject msg = new JSONObject();
        try {
            msg.put("type", "request");
            msg.put("id", id);
            msg.put("uri", "ssap://" + uri);
            msg.put("payload", body != null ? body : new JSONObject());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        ws.sendText(msg.toString());
        JSONObject resp = read(m -> id.equals(m.optString("id")), REQUEST_TIMEOUT);
        if ("error".equals(resp.optString("type"))) {
            throw new TvException("Телевизор ответил ошибкой: " + resp.optString("error"));
        }
        JSONObject p = payload(resp);
        if (p.has("returnValue") && !p.optBoolean("returnValue")) {
            String err = p.optString("errorText", p.optString("errorCode", "команда не выполнена"));
            throw new TvException("Телевизор не выполнил команду: " + err);
        }
        return p;
    }

    /** Нажать кнопки пульта (HOME, BACK, ENTER, цифры 0-9 и т.д.). */
    void buttons(String... names) throws IOException, TvException {
        JSONObject p = request("com.webos.service.networkinput/getPointerInputSocket", null);
        String path = p.optString("socketPath");
        if (path.isEmpty()) throw new TvException("Телевизор не дал доступ к кнопкам пульта");
        Ws input = Ws.connect(path, CONNECT_TIMEOUT);
        try {
            for (String n : names) {
                input.sendText("type:button\nname:" + n + "\n\n");
                sleep(300);
            }
        } finally {
            input.close();
        }
    }

    /** MAC-адреса телевизора (проводной и Wi-Fi) для включения по Wake-on-LAN. */
    List<String> macAddresses() {
        List<String> macs = new ArrayList<>();
        try {
            JSONObject p = request("com.webos.service.connectionmanager/getinfo", null);
            for (String k : new String[]{"wiredInfo", "wifiInfo"}) {
                JSONObject i = p.optJSONObject(k);
                if (i == null) continue;
                String mac = Wol.normalize(i.optString("macAddress"));
                if (mac != null && !macs.contains(mac)) macs.add(mac);
            }
        } catch (IOException | TvException ignored) {
            // Старые телевизоры не отдают MAC — его можно ввести вручную.
        }
        return macs;
    }

    private JSONObject read(Predicate<JSONObject> match, int timeoutMs) throws IOException, TvException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) throw new TvException("Телевизор не ответил вовремя");
            String text;
            try {
                text = ws.readText((int) left);
            } catch (SocketTimeoutException e) {
                throw new TvException("Телевизор не ответил вовремя");
            }
            JSONObject m;
            try {
                m = new JSONObject(text);
            } catch (JSONException e) {
                continue;
            }
            if (match.test(m)) return m;
        }
    }

    private void tryRead(Predicate<JSONObject> match, int timeoutMs) throws IOException {
        try {
            read(match, timeoutMs);
        } catch (TvException ignored) {
            // Не все прошивки отвечают — это не ошибка.
        }
    }

    private static JSONObject payload(JSONObject m) {
        JSONObject p = m.optJSONObject("payload");
        return p != null ? p : new JSONObject();
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        if (ws != null) ws.close();
    }
}
